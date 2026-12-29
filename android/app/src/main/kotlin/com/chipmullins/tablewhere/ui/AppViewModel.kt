package com.chipmullins.tablewhere.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.data.BlockedCategory
import com.chipmullins.tablewhere.data.BlockedPlace
import com.chipmullins.tablewhere.data.ChosenLocation
import com.chipmullins.tablewhere.data.CityFilter
import com.chipmullins.tablewhere.data.Geo
import com.chipmullins.tablewhere.data.HomeRecipe
import com.chipmullins.tablewhere.data.ListActions
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.data.SavedArea
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.SavedPlace
import com.chipmullins.tablewhere.data.TablewhereDb
import com.chipmullins.tablewhere.data.filtered
import com.chipmullins.tablewhere.location.LocationProvider
import com.chipmullins.tablewhere.maps.Geocoding
import com.chipmullins.tablewhere.maps.MapKitEngine
import com.chipmullins.tablewhere.maps.PlaceSearch
import com.chipmullins.tablewhere.maps.SearchBusyError
import com.chipmullins.tablewhere.maps.SearchCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppTab(val raw: String) {
    DISCOVER("discover"), SPIN("spin"), LISTS("lists"), GROUP("group");
    companion object { fun fromRaw(raw: String?) = entries.firstOrNull { it.raw == raw } ?: DISCOVER }
}

/** Where Spin picks from. Labels match iOS (Nearby, Custom, Favorites, To try). */
enum class SpinSource(val label: String, val savedList: SavedList?) {
    NEARBY("Nearby", null), PICKED("Custom", null), FAVORITES("Favorites", SavedList.FAVORITES), INTERESTED("To try", SavedList.INTERESTED)
}

/**
 * App-wide state shared by every tab: where we're searching, how far, which
 * cuisines, and the latest results (AppModel.swift).
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs.get(app)
    val actions = ListActions(app)
    val location = LocationProvider.get(app)
    val search = PlaceSearch(app)
    private val dao = TablewhereDb.get(app).lists()

    var selectedTab by mutableStateOf(AppTab.fromRaw(prefs.lastTab.value))
        private set
    fun select(tab: AppTab) { selectedTab = tab; prefs.lastTab.value = tab.raw }

    var spinSource by mutableStateOf(SpinSource.NEARBY)
    var eatIn by mutableStateOf(false)
    var showHomeList by mutableStateOf(false)
    /** "Spin for it" / widget / shortcut: Spin starts as soon as it opens. */
    var pendingSpin by mutableStateOf(false)
    var pendingGroupSessionId by mutableStateOf<String?>(null)
    var pendingJoinCode by mutableStateOf<String?>(null)
    var pendingNewPlan by mutableStateOf(false)
    /** "I'm on my way" from a leave-by notification: the lobby shares right away. */
    var pendingOnMyWay by mutableStateOf<String?>(null)
    /** Check for a "How was it?" now (notification tap, foreground). */
    var checkVisit by mutableStateOf(true)
    var pendingPlace by mutableStateOf<Place?>(null)
    var pendingPlanPlace by mutableStateOf<Place?>(null)
    var listCity by mutableStateOf<CityFilter>(CityFilter.Here)

    fun startPlan(place: Place) { pendingPlanPlace = place; select(AppTab.GROUP) }

    // "Not tonight": out of spins for 6 hours (unlike Blacklist, which is forever).
    var skippedForNow by mutableStateOf(prefs.skippedForNow)
        private set
    val skippedForNowIds: Set<String>
        get() = skippedForNow.filter { System.currentTimeMillis() - it.value < 6 * 3600_000 }.keys
    fun skipForNow(p: Place) { skippedForNow = skippedForNow + (p.id to System.currentTimeMillis()); prefs.skippedForNow = skippedForNow }
    fun unskipForNow(p: Place) { skippedForNow = skippedForNow - p.id; prefs.skippedForNow = skippedForNow }

    // The hand-picked wheel
    var pickedWheel by mutableStateOf(prefs.pickedWheel)
        private set
    private fun saveWheel(list: List<Place>) { pickedWheel = list; prefs.pickedWheel = list }
    fun togglePicked(p: Place) {
        if (pickedWheel.any { it.id == p.id }) saveWheel(pickedWheel.filter { it.id != p.id })
        else if (pickedWheel.size < MAX_PICKED) saveWheel(pickedWheel + p)
    }
    fun addTypedPick(name: String) {
        val t = name.trim()
        if (t.isEmpty() || pickedWheel.size >= MAX_PICKED || pickedWheel.any { it.name.equals(t, true) }) return
        saveWheel(pickedWheel + Place(t, "Your pick", center.first, center.second, 0.0, id = "typed|" + UUID.randomUUID()))
    }
    fun clearWheel() = saveWheel(emptyList())

    // Search filters (remembered)
    var radiusMiles by mutableStateOf(prefs.radiusMiles.value.toDouble().coerceAtLeast(0.5))
        private set
    fun setRadius(miles: Double) { if (miles != radiusMiles) { radiusMiles = miles; prefs.radiusMiles.value = miles.toFloat(); scheduleSearch() } }
    var diet by mutableStateOf(DietFilter.fromId(prefs.diet.value))
        private set
    fun setDietFilter(d: DietFilter) { if (d != diet) { diet = d; prefs.diet.value = d.id; scheduleSearch() } }
    var cuisines by mutableStateOf(prefs.cuisines)
        private set
    fun setCuisineSet(set: Set<CuisineFilter>) {
        if (set != cuisines) { cuisines = set; prefs.cuisinesRaw.value = set.joinToString(",") { it.id }; scheduleSearch() }
    }
    fun toggleCuisine(c: CuisineFilter) {
        val next = if (c in cuisines) cuisines - c else if (cuisines.size < CuisineFilter.MAX_SELECTION) cuisines + c else cuisines
        setCuisineSet(next)
    }
    val excludeFastFood: Boolean get() = prefs.excludeFastFood.value
    val localOnly: Boolean get() = prefs.localOnly.value
    val includeBars: Boolean get() = prefs.includeBars.value
    val excludeCoffeeAndSweets: Boolean get() = prefs.excludeCoffeeAndSweets.value

    // Results
    var places by mutableStateOf<List<Place>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var hasSearched by mutableStateOf(false)
        private set
    var currentCity by mutableStateOf<String?>(null)
        private set

    var chosenLocation by mutableStateOf(prefs.chosenLocation)
        private set
    val hasLocation: Boolean get() = chosenLocation != null || location.coordinate.value != null
    val center: Pair<Double, Double>
        get() = chosenLocation?.let { it.latitude to it.longitude } ?: location.coordinate.value ?: LocationProvider.FALLBACK
    val isUsingCurrentLocation: Boolean get() = chosenLocation == null
    val locationName: String get() = chosenLocation?.name ?: currentCity ?: "Near you"
    val radiusMeters: Double get() = radiusMiles * Place.METERS_PER_MILE
    val cuisineSummary: String get() = CuisineFilter.summary(cuisines)

    // Lists from Room
    private fun <T> flow(f: kotlinx.coroutines.flow.Flow<List<T>>): StateFlow<List<T>> =
        f.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val saved: StateFlow<List<SavedPlace>> = flow(dao.saved())
    val areas: StateFlow<List<SavedArea>> = flow(dao.areas())
    val blockedPlaces: StateFlow<List<BlockedPlace>> = flow(dao.blockedPlaces())
    val blockedCategories: StateFlow<List<BlockedCategory>> = flow(dao.blockedCategories())
    val recipes: StateFlow<List<HomeRecipe>> = flow(dao.recipes())
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val recentSpins: StateFlow<List<String>> = flowOf(Unit).flatMapLatest {
        dao.recentSpins(System.currentTimeMillis() - 7 * 86_400_000L)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The block / fast-food rules every screen applies. */
    fun rules(recent: Set<String> = emptySet(), maxDistance: Double? = null) = Randomizer.Rules(
        blockedPlaceIds = blockedPlaces.value.map { it.placeId }.toSet(),
        blockedCategories = blockedCategories.value.map { it.name }.toSet(),
        recentPlaceIds = recent,
        maxDistanceMeters = maxDistance,
        excludeFastFood = excludeFastFood,
        excludeCoffeeAndSweets = excludeCoffeeAndSweets,
        localOnly = localOnly,
        includeBars = includeBars,
    )

    private var searchJob: Job? = null
    private var generation = 0

    init {
        location.onUpdate = { if (chosenLocation == null) scheduleSearch() }
        MapKitEngine.get(app).warmUp()
    }

    /** Call once when the app appears. Before onboarding, don't trigger the permission prompt. */
    fun start() {
        if (prefs.didOnboard.value && chosenLocation == null) location.start()
        showCachedResults()
        if (hasLocation) scheduleSearch()
    }

    private fun areaKey() = "${"%.3f".format(center.first)}|${"%.3f".format(center.second)}|$radiusMiles|${cuisines.joinToString(",") { it.id }}|${diet.id}"

    /** Opens on the last results when they fit, so launch never shows an empty screen. */
    private fun showCachedResults() {
        if (places.isNotEmpty() || !hasLocation || prefs.cachedArea != areaKey()) return
        val cached = prefs.cachedNearby
        if (cached.isEmpty()) return
        places = cached
        hasSearched = true
    }

    fun choose(place: ChosenLocation, remember: Boolean = true, persist: Boolean = true) {
        chosenLocation = place
        prefs.chosenLocation = if (persist) place else null
        if (remember) prefs.rememberLocation(place)
        scheduleSearch()
    }

    /** Searches around a map spot ("Pinned spot", then the neighborhood once looked up). */
    fun searchHere(lat: Double, lon: Double) {
        val pin = ChosenLocation("Pinned spot", "From the map", lat, lon)
        val persist = location.isDenied.value || location.coordinate.value == null
        choose(pin, remember = false, persist = persist)
        viewModelScope.launch {
            val name = Geocoding.spotName(getApplication(), lat, lon) ?: return@launch
            if (chosenLocation?.id != pin.id) return@launch
            val named = pin.copy(name = name)
            chosenLocation = named
            if (persist) prefs.chosenLocation = named
        }
    }

    fun useCurrentLocation() {
        chosenLocation = null
        prefs.chosenLocation = null
        location.start()
        scheduleSearch()
    }

    /** Debounced (350 ms), so dragging the radius slider doesn't search per pixel. */
    fun scheduleSearch() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350)
            runSearch()
        }
    }

    fun refresh() {
        SearchCache.clear()
        searchJob?.cancel()
        searchJob = viewModelScope.launch { runSearch() }
    }

    private suspend fun runSearch() {
        if (!hasLocation) { places = emptyList(); hasSearched = true; return }
        val gen = ++generation
        isLoading = true
        errorMessage = null
        val (lat, lon) = center
        try {
            val results = search.nearby(lat, lon, radiusMeters, cuisines, diet)
            if (gen != generation) return
            places = results
            prefs.cachedNearby = results
            prefs.cachedArea = areaKey()
            viewModelScope.launch { Geocoding.city(getApplication(), lat, lon)?.let { currentCity = it } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SearchBusyError) {
            if (gen == generation) errorMessage = "Apple Maps is busy. Try again in a minute."
        } catch (e: Exception) {
            if (gen == generation) errorMessage = "Couldn’t load restaurants. Check your connection and try again."
        } finally {
            if (gen == generation) { isLoading = false; hasSearched = true }
        }
    }

    /** Name or craving, at least 15 miles out so a name finds places just outside your radius. */
    suspend fun searchRestaurants(text: String): List<Place> =
        search.text(text, center.first, center.second, maxOf(radiusMeters, 15 * Place.METERS_PER_MILE))

    /** Saved places on a list, as Places measured from the search center. */
    fun savedPlaces(list: SavedList, filter: CityFilter = listCity): List<Place> {
        val (lat, lon) = center
        return saved.value.filter { it.list == list }
            .filtered(filter, lat, lon, areas.value)
            .map { it.asPlace(lat, lon) }
    }

    fun distanceMiles(p: Place): Double = Geo.miles(center.first, center.second, p.latitude, p.longitude)

    companion object { const val MAX_PICKED = 20 }
}
