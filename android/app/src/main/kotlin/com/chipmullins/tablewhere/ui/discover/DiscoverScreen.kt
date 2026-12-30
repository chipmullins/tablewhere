package com.chipmullins.tablewhere.ui.discover

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.HeartButton
import com.chipmullins.tablewhere.ui.common.Hint
import com.chipmullins.tablewhere.ui.common.HintCard
import com.chipmullins.tablewhere.ui.common.LocationPickerSheet
import com.chipmullins.tablewhere.ui.common.PlaceRow
import com.chipmullins.tablewhere.ui.common.PlacesSaver
import com.chipmullins.tablewhere.ui.common.Radii
import com.chipmullins.tablewhere.ui.common.SearchFiltersSheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay

/**
 * Discover, "Find a place" (DiscoverView.swift): search first, cuisine chips,
 * location and Filters pills, a "Spin for it" row, and clean rows with a heart.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val context = LocalContext.current
    val saved by model.saved.collectAsState()
    val blocked by model.blockedPlaces.collectAsState()
    val blockedCats by model.blockedCategories.collectAsState()
    val noFast by model.prefs.excludeFastFood.state.collectAsState()
    val noSweets by model.prefs.excludeCoffeeAndSweets.state.collectAsState()
    val localOnly by model.prefs.localOnly.state.collectAsState()
    val bars by model.prefs.includeBars.state.collectAsState()
    val denied by model.location.isDenied.collectAsState()
    // The search, its results and how far you scrolled are there when you come back from a place.
    var query by rememberSaveable { mutableStateOf("") }
    var results by rememberSaveable(stateSaver = PlacesSaver) { mutableStateOf<List<Place>?>(null) }
    var resultsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var shown by rememberSaveable { mutableIntStateOf(25) }
    var showFilters by remember { mutableStateOf(false) }
    var showLocation by remember { mutableStateOf(false) }
    // The plan that's coming up or waiting on you (PlanCards.kt); checked each time Discover opens.
    var planSpot by remember { mutableStateOf<PlanSpot?>(null) }
    LaunchedEffect(Unit) { planSpot = runCatching { loadPlanSpot(model) }.getOrNull() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { g ->
        val ok = g.values.any { it }
        model.location.permissionChanged(!ok)
        if (ok) model.useCurrentLocation()
    }

    // Search by name or craving (2+ characters), debounced.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) { results = null; resultsFor = null; searchError = null; return@LaunchedEffect }
        if (q == resultsFor && results != null) return@LaunchedEffect
        resultsFor = null
        delay(350)
        searching = true
        searchError = null
        results = try { model.searchRestaurants(q) } catch (e: com.chipmullins.tablewhere.maps.SearchBusyError) {
            searchError = "Apple Maps is busy right now. Try again in a minute."; emptyList()
        } catch (e: Exception) { searchError = "Couldn’t search right now. Check your connection."; emptyList() }
        searching = false
        if (searchError == null) resultsFor = q
    }

    val rules = remember(blocked, blockedCats, noFast, noSweets, localOnly, bars) { model.rules() }
    val visible = remember(model.places, rules, model.cuisines) { Randomizer.eligible(model.places, rules) }
    val favIds = saved.filter { it.list == SavedList.FAVORITES }.map { it.placeId }.toSet()

    PullToRefreshBox(model.isLoading && model.hasSearched, onRefresh = { model.refresh() }, Modifier.fillMaxSize().background(p.night)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = TabBarClearance + 32.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScreenTitle("Find a place", Modifier.weight(1f))
                        RoundIconButton("Settings", Icons.Rounded.Settings) { nav.push(Route.Settings) }
                    }
                    SleekField(query, { query = it }, "Search by name or craving")
                    if (results == null) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(if (model.isUsingCurrentLocation) Icons.Rounded.MyLocation else Icons.Rounded.LocationOn,
                                "${model.locationName} · ${Radii.label(model.radiusMiles)}") { showLocation = true }
                            Pill(Icons.Rounded.Tune, "Filters") { showFilters = true }
                            Pill(Icons.Rounded.Map, "Map") { nav.push(Route.FullMap) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CuisineFilter.specific.forEach { c -> Chip(c.label, c in model.cuisines) { model.toggleCuisine(c) } }
                        }
                        if (model.cuisines.size > 1) Text("Mixing ${model.cuisineSummary}", style = body(13), color = p.muted)
                    }
                }
            }
            val spot = planSpot
            if (results == null && spot != null) item(key = "planSpot") {
                Column(Modifier.padding(top = 14.dp)) { PlanSpotlightCard(spot, nav) }
            }
            val r = results
            if (r != null) {
                item { SectionLabel(if (searching) "Searching…" else "Results", Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                if (!searching && r.isEmpty()) item {
                    EmptyState(searchError?.let { "Couldn’t search" } ?: "Nothing found",
                        searchError ?: "No restaurants found for “${query.trim()}”. Try a broader word like “pizza.”")
                }
                items(r, key = { "r" + it.id }) { place ->
                    PlaceRow(place, onClick = { nav.push(Route.Detail(place)) }) {
                        HeartButton(place.id in favIds, place.name) { model.actions.toggle(place, SavedList.FAVORITES) }
                    }
                }
                return@LazyColumn
            }
            when {
                !model.hasLocation && (denied || !model.location.hasPermission) -> item {
                    EmptyState(if (denied) "Location is off" else "Where should we look?",
                        "Pick a city to search, or turn on location for Tablewhere.", icon = Icons.Rounded.LocationOff,
                        primary = "Use my location" to {
                            permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                        },
                        secondary = "Pick a city" to { showLocation = true })
                }
                model.errorMessage != null && visible.isEmpty() -> item {
                    EmptyState("Can’t reach Apple Maps", model.errorMessage ?: "Check your connection and try again.",
                        icon = Icons.Rounded.WifiOff, primary = "Try again" to { model.refresh() })
                }
                (model.isLoading || !model.hasSearched) && visible.isEmpty() -> items(5) { SkeletonRow() }
                visible.isEmpty() -> item {
                    val bigger = Radii.presets.firstOrNull { it > model.radiusMiles }
                    EmptyState("No places in range", "Nothing matches nearby.",
                        primary = bigger?.let { "Search ${Radii.label(it)} instead" to { model.setRadius(it) } },
                        secondary = if (model.cuisines.isNotEmpty() || model.diet != com.chipmullins.tablewhere.core.DietFilter.NONE)
                            "Clear filters" to { model.setCuisineSet(emptySet()); model.setDietFilter(com.chipmullins.tablewhere.core.DietFilter.NONE) } else null)
                }
                else -> {
                    item {
                        SpinForIt(visible.size, model.cuisineSummary, noFast, localOnly) {
                            model.eatIn = false; model.spinSource = SpinSource.NEARBY; model.pendingSpin = true; model.select(AppTab.SPIN)
                        }
                    }
                    item { HintCard(Hint.DISCOVER_MAP, Modifier.padding(top = 12.dp, bottom = 8.dp)) }
                    item { SectionLabel("Nearby", Modifier.padding(top = 8.dp, bottom = 4.dp)) }
                    val rows = visible.take(shown)
                    itemsIndexed(rows, key = { _, it -> it.id }) { index, place ->
                        Column {
                            PlaceRow(place, onClick = { nav.push(Route.Detail(place)) }) {
                                HeartButton(place.id in favIds, place.name) { model.actions.toggle(place, SavedList.FAVORITES) }
                            }
                            // A couple of rows in, so the restaurants still lead.
                            if (index == minOf(1, rows.size - 1)) PlanWithFriendsCard(model, nav)
                        }
                    }
                    if (visible.size > shown) item {
                        Text("Show more · ${visible.size - shown} left", style = body(15, FontWeight.SemiBold), color = p.accentText,
                            modifier = Modifier.fillMaxWidth().clickable { shown += 25 }.padding(16.dp))
                    }
                }
            }
        }
    }
    if (showFilters) SearchFiltersSheet(model, onChangeLocation = { showFilters = false; showLocation = true }) { showFilters = false }
    if (showLocation) LocationPickerSheet(model) { showLocation = false }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val p = T
    Row(Modifier.clip(RoundedCornerShape(50)).background(p.surface).pressable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = p.accentText, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = body(14, FontWeight.SemiBold), color = p.text, maxLines = 1)
    }
}

@Composable
private fun SpinForIt(count: Int, cuisines: String, noFast: Boolean, localOnly: Boolean, onClick: () -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(Radius.button)).background(p.accentSoft).pressable(onClick = onClick)
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = p.accentText)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Spin for it", style = body(15, FontWeight.Bold), color = p.text)
            Text("${plural(count, "place")} · ${if (cuisines == "all") "all cuisines" else cuisines}${if (noFast) " · no fast food" else ""}${if (localOnly) " · local spots only" else ""}",
                style = body(13), color = p.muted)
        }
    }
}

@Composable
private fun SkeletonRow() {
    val p = T
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(p.segmentTrack))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(160.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(p.segmentTrack))
            Box(Modifier.width(100.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(p.segmentTrack))
        }
    }
}
