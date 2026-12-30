package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.SelectableDates
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.data.ChosenLocation
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.maps.Geocoding
import com.chipmullins.tablewhere.ui.common.Radii
import com.chipmullins.tablewhere.ui.common.RadiusSlider
import com.chipmullins.tablewhere.ui.common.ToggleRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupArea
import com.chipmullins.tablewhere.core.GroupFilters
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.data.ListActions
import com.chipmullins.tablewhere.data.Geo
import com.chipmullins.tablewhere.maps.MapKitMap
import com.chipmullins.tablewhere.maps.MapPin
import com.chipmullins.tablewhere.maps.MapRegion
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.PlaceRow
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.components.groupedRow
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.detail.DetailPick
import com.chipmullins.tablewhere.ui.detail.PlaceDetailDialog
import com.chipmullins.tablewhere.ui.theme.DialogSystemBars
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.launch

/**
 * Picks places for a group (GroupPlacePicker.swift): search by name or
 * craving, Nearby (with a map; tap a pin, then Add), or your Favorites and To
 * try. Where to look starts at the group area and can be any city or map spot. Places
 * that break the group's filters, or are already in, can't be added. Tap a
 * place to open it; the plus or check on the right picks it in one tap.
 * [pickTitle] is the restaurant screen's button for a one-pick picker.
 */
@Composable
fun GroupPlacePicker(
    model: AppViewModel,
    title: String,
    area: GroupArea?,
    filters: GroupFilters?,
    taken: Set<String>,
    selected: Set<String> = emptySet(),
    multi: Boolean = false,
    limit: Int = 1,
    pickTitle: String = "Choose this place",
    /** The organizer's "Keep picks within" (miles from [area]), when it applies to you. */
    maxMiles: Int? = null,
    /** Somewhere else you chose to look, and what to do when you choose (null: back to [area]). */
    startArea: GroupArea? = null,
    onAreaChange: (GroupArea?) -> Unit = {},
    onPick: (Place) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = T
    val saved by model.saved.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var nearby by remember { mutableStateOf<List<Place>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Place?>(null) }
    // The picker's own cuisines, diet and distance (Discover keeps its own).
    var cuisines by remember { mutableStateOf(emptySet<CuisineFilter>()) }
    var diet by remember { mutableStateOf(DietFilter.NONE) }
    var radiusMiles by remember { mutableStateOf(maxOf(model.radiusMiles, 3.0)) }
    var showFilters by remember { mutableStateOf(false) }
    var showWhere by remember { mutableStateOf(false) }
    var showAreaSearch by remember { mutableStateOf(false) }
    var showAreaMap by remember { mutableStateOf(false) }
    var pickedArea by remember { mutableStateOf(startArea) }
    fun look(at: GroupArea?) { pickedArea = at; onAreaChange(at) }
    val sourceId by model.prefs.pickerSource.state.collectAsState()
    val source = PickerSource.entries.firstOrNull { it.id == sourceId } ?: PickerSource.NEARBY
    // A distance limit is measured from the group area, so that's where you look.
    val lookAt = if (maxMiles == null) pickedArea ?: area else area
    val lat = lookAt?.latitude ?: model.center.first
    val lon = lookAt?.longitude ?: model.center.second
    // With a distance limit, search exactly that far.
    val miles = maxMiles?.toDouble() ?: radiusMiles
    val nearbyMeters = miles * Place.METERS_PER_MILE
    LaunchedEffect(lat, lon, nearbyMeters, cuisines, diet) {
        nearby = null
        failed = false
        nearby = runCatching { model.search.nearby(lat, lon, nearbyMeters, cuisines, diet) }
            .getOrElse { failed = true; emptyList() }
    }
    LaunchedEffect(query, lat, lon) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        // A name search looks 15 mi out (or just past the limit, so a place over it shows greyed).
        val miles = maxMiles?.let { it + 2.0 } ?: 15.0
        results = runCatching { model.search.text(query.trim(), lat, lon, miles * Place.METERS_PER_MILE) }.getOrDefault(emptyList())
    }
    // The organizer's "Show bars" shows them in everyone's picker.
    val rules = model.rules().let { if (filters?.allowBars == true) it.copy(includeBars = true) else it }
    val area0 = area ?: GroupArea("", lat, lon)
    // Group filters, then the distance limit.
    fun ruleFor(place: Place): String? = filters?.rule(place.name, place.category)
        ?: maxMiles?.let { GroupFilters(maxMiles = it).distanceRule(place.latitude, place.longitude, area0) }
    val searching = query.trim().length >= 2
    // Your own lists: a coffee shop or a bar is there on purpose.
    val chosenRules = rules.copy(excludeCoffeeAndSweets = false, includeBars = true)
    val yours = saved.filter { it.list == source.list && it.isShareable }.map { it.asPlace(lat, lon) }
    val list = when {
        searching -> results
        source == PickerSource.NEARBY -> Randomizer.eligible(nearby ?: emptyList(), rules)
        else -> Randomizer.eligible(yours, chosenRules).filter { ruleFor(it) == null }.sortedBy { it.distanceMeters }
    }.distinctBy { it.id }.filter { it.id !in taken }.take(40)

    Sheet(title, onDismiss, full = true) {
        filters?.summary?.let { Text(it, style = body(13), color = p.muted) }
        SleekField(query, { query = it }, "Search restaurants or cravings")
        if (!searching) SleekSegmented("Show", PickerSource.entries.map { it.label to it }, source) { model.prefs.pickerSource.value = it.id }
        if (!searching && source == PickerSource.NEARBY) {
            // Where and how far, in one row (it opens Where to look).
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(p.surface)
                .clickable(role = Role.Button) { showWhere = true }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (pickedArea != null && maxMiles == null) Icons.Rounded.Place else Icons.Rounded.NearMe, null, tint = p.accentText, modifier = Modifier.padding(end = 10.dp))
                Text("${lookAt?.name ?: "Near you"} · within ${Radii.label(miles)}",
                    style = body(15, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, "Where to look", tint = p.muted)
            }
            // One row of chips: Filters (diet, leave out, bars), then cuisines.
            val noFast by model.prefs.excludeFastFood.state.collectAsState()
            val noSweets by model.prefs.excludeCoffeeAndSweets.state.collectAsState()
            val localOnly by model.prefs.localOnly.state.collectAsState()
            val bars by model.prefs.includeBars.state.collectAsState()
            val on = listOf(diet != DietFilter.NONE, noFast, noSweets, localOnly, bars).count { it }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(if (on > 0) "Filters · $on" else "Filters", on > 0, icon = Icons.Rounded.Tune) { showFilters = true }
                Chip("All", cuisines.isEmpty()) { cuisines = emptySet() }
                CuisineFilter.specific.forEach { c ->
                    Chip(c.label, c in cuisines) {
                        cuisines = if (c in cuisines) cuisines - c else if (cuisines.size < CuisineFilter.MAX_SELECTION) cuisines + c else cuisines
                    }
                }
            }
        }
        if (multi) Text("${selected.size} of $limit", style = body(13), color = p.muted)
        if (!searching && source == PickerSource.NEARBY && list.isNotEmpty()) {
            MapKitMap(Modifier.fillMaxWidth().height(200.dp), MapRegion(lat, lon, 3.0),
                list.filter { ruleFor(it) == null }.take(15).map { MapPin(it.id, it.name, it.latitude, it.longitude,
                    "${it.category} · ${String.format(java.util.Locale.US, "%.1f", Geo.miles(lat, lon, it.latitude, it.longitude))} mi",
                    action = if (it.id in selected) "Remove" else "Add") },
                fitKey = listOf(list.size, lat, lon),
                onPinAction = { id -> list.firstOrNull { it.id == id }?.let(onPick) })
            SectionLabel("Within ${Radii.label(miles)} of ${lookAt?.name ?: "you"}")
        }
        when {
            searching || list.isNotEmpty() -> {}
            source != PickerSource.NEARBY -> Text(when {
                yours.isNotEmpty() -> if (source == PickerSource.FAVORITES) "None of your favorites can be added here." else "None of your places to try can be added here."
                source == PickerSource.FAVORITES -> "Tap the heart on a restaurant to see it here."
                else -> "Curious about a place? Bookmark it and it shows up here."
            }, style = body(14), color = p.muted)
            nearby == null -> Text("Finding places nearby…", style = body(14), color = p.muted)
            failed -> Text("Couldn’t load places nearby. Search by name above.", style = body(14), color = p.muted)
            else -> Text("Nothing matches. Try a bigger radius, fewer filters, or search above.", style = body(14), color = p.muted)
        }
        list.forEach { place ->
            val rule = ruleFor(place)
            val miles = Geo.miles(lat, lon, place.latitude, place.longitude)
            val isOn = place.id in selected
            PlaceRow(place, subtitle = rule?.let { "Not allowed in this group ($it)" }
                ?: "${place.category} · ${if (miles < 10) String.format(java.util.Locale.US, "%.1f", miles) else miles.toInt().toString()} mi",
                onClick = { detail = place }) {
                // The quick pick, its own 44 dp target (the rest of the row opens the place).
                if (rule == null) Box(Modifier.size(44.dp).clip(CircleShape)
                    .clickable(role = if (multi) Role.Checkbox else Role.Button) { onPick(place) },
                    contentAlignment = Alignment.Center) {
                    Icon(when { isOn -> Icons.Rounded.CheckCircle; multi -> Icons.Rounded.RadioButtonUnchecked; else -> Icons.Rounded.AddCircle },
                        when { isOn -> "Remove ${place.name}"; multi -> "Choose ${place.name}"; else -> "Add ${place.name}" },
                        tint = if (isOn || !multi) p.accentText else p.muted)
                }
            }
        }
        if (multi) SleekButton("Done · ${selected.size} of $limit", onClick = onDismiss)
    }
    if (showFilters) Sheet("Filters", { showFilters = false }) {
        val noFast by model.prefs.excludeFastFood.state.collectAsState()
        val noSweets by model.prefs.excludeCoffeeAndSweets.state.collectAsState()
        val localOnly by model.prefs.localOnly.state.collectAsState()
        val bars by model.prefs.includeBars.state.collectAsState()
        SectionLabel("Diet")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Any", diet == DietFilter.NONE) { diet = DietFilter.NONE }
            DietFilter.specific.forEach { d -> Chip(d.label, diet == d) { diet = if (diet == d) DietFilter.NONE else d } }
        }
        SectionLabel("Leave out")
        ToggleRow("No fast food", noFast) { model.prefs.excludeFastFood.value = it }
        ToggleRow("Local spots only", localOnly, "No chains, like Olive Garden") { model.prefs.localOnly.value = it }
        ToggleRow("No coffee & sweets", noSweets, "Coffee shops, donuts, ice cream. Your saved places still show.") { model.prefs.excludeCoffeeAndSweets.value = it }
        SectionLabel("Also show")
        ToggleRow("Bars", bars, "Hidden until you turn this on. Searching a bar by name always finds it.") { model.prefs.includeBars.value = it }
        SleekButton("Done") { showFilters = false }
    }
    if (showWhere) Sheet("Where to look", { showWhere = false }) {
        SectionLabel("Area")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (pickedArea != null && maxMiles == null) Icons.Rounded.Place else Icons.Rounded.NearMe, null, tint = p.accentText, modifier = Modifier.padding(end = 10.dp))
            Text(lookAt?.name ?: "Near you", style = body(17, FontWeight.Bold), color = p.text)
        }
        if (maxMiles != null) {
            Text("The organizer kept picks within $maxMiles mi of ${area?.name ?: "the group area"}.", style = body(14), color = p.muted)
        } else {
            Column(Modifier.clip(RoundedCornerShape(Radius.card))) {
                AreaRow(Icons.Rounded.Search, "Search another city or neighborhood", first = true, last = false) { showAreaSearch = true }
                AreaRow(Icons.Rounded.Map, "Choose on map", first = false, last = pickedArea == null) { showAreaMap = true }
                if (pickedArea != null) AreaRow(Icons.AutoMirrored.Rounded.Undo, "Back to ${area?.name ?: "near you"}", first = false, last = true) { look(null) }
            }
            RadiusSlider(radiusMiles) { radiusMiles = it }
        }
        SleekButton("Done") { showWhere = false }
    }
    if (showAreaSearch) AreaSearchSheet(lat, lon, onPick = { look(it); showAreaSearch = false; showWhere = false }) { showAreaSearch = false }
    if (showAreaMap) AreaMapDialog(model, lat, lon, miles, onPick = { look(it); showAreaMap = false; showWhere = false }) { showAreaMap = false }
    detail?.let { place ->
        val isOn = place.id in selected
        PlaceDetailDialog(model, place, DetailPick(
            title = when { isOn -> "Take it off"; multi -> "Add to the plan"; else -> pickTitle },
            blockedReason = ruleFor(place)?.let { "Not allowed in this group ($it)" },
            enabled = isOn || !multi || selected.size < limit,
            onPick = { onPick(place) },
        ), onClose = { detail = null })
    }
}

/** Where the picker's list comes from (PickerSource). */
private enum class PickerSource(val id: String, val label: String, val list: SavedList?) {
    NEARBY("nearby", "Nearby", null), FAVORITES("favorites", "Favorites", SavedList.FAVORITES), INTERESTED("interested", "To try", SavedList.INTERESTED)
}

@Composable
private fun AreaRow(icon: ImageVector, title: String, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().groupedRow(first, last).pressable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = p.accentText, modifier = Modifier.size(20.dp))
        Text(title, style = body(16, FontWeight.SemiBold), color = p.text, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Another city, neighborhood or address to look around (PickerAreaSheet.swift). */
@Composable
private fun AreaSearchSheet(lat: Double, lon: Double, onPick: (GroupArea) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val p = T
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChosenLocation>?>(null) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = null; return@LaunchedEffect }
        delay(350)
        results = runCatching { Geocoding.searchCities(context, query.trim(), lat to lon) }.getOrDefault(emptyList())
    }
    Sheet("Search near", onDismiss, full = true) {
        SleekField(query, { query = it }, "City, neighborhood, or address")
        results?.let { found ->
            if (found.isEmpty()) Text("Couldn’t find that place.", style = body(14), color = p.muted)
            found.forEach { loc ->
                SleekRow(Icons.Rounded.Place, loc.name, subtitle = loc.subtitle.ifEmpty { null }, showsChevron = false) { onPick(GroupArea(loc.name, loc.latitude, loc.longitude)) }
            }
        }
    }
}

/** Full-screen map: tap a spot, then "Search here" (PickerMapView). The circle shows how far it will look. */
@Composable
private fun AreaMapDialog(model: AppViewModel, lat: Double, lon: Double, miles: Double, onPick: (GroupArea) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = T
    var spot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var naming by remember { mutableStateOf(false) }
    // Restaurants around the spot you tapped, so you can see what's there first.
    var around by remember { mutableStateOf<List<Place>>(emptyList()) }
    LaunchedEffect(spot) {
        around = emptyList()
        val (la, lo) = spot ?: return@LaunchedEffect
        delay(600)
        around = runCatching { model.search.nearby(la, lo, miles * Place.METERS_PER_MILE, emptySet(), DietFilter.NONE) }.getOrDefault(emptyList())
    }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        Column(Modifier.fillMaxSize().background(p.night).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton("Cancel", Icons.Rounded.Close, onClick = onDismiss)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Choose on map", style = display(20), color = p.text)
                    Text("Tap the spot to search around", style = body(13), color = p.muted)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                MapKitMap(Modifier.fillMaxSize(), spot?.let { MapRegion(it.first, it.second, miles * 2.4) } ?: MapRegion(lat, lon, maxOf(5.0, miles * 2.4)),
                    pins = spot?.let { (la, lo) ->
                        around.take(40).map { MapPin.of(it).copy(color = "#8E8B94", priority = 500) } + MapPin("spot", "Search here", la, lo, glyph = "📍")
                    } ?: emptyList(),
                    radiusMeters = if (spot != null) miles * Place.METERS_PER_MILE else null,
                    onMapTap = { la, lo -> if (!naming) spot = la to lo })
                spot?.let { (la, lo) ->
                    SleekButton("Search here", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), kind = SleekKind.SAFFRON, height = 54.dp, enabled = !naming) {
                        naming = true
                        scope.launch { onPick(GroupArea(runCatching { Geocoding.spotName(context, la, lo) }.getOrNull() ?: "Pinned spot", la, lo)) }
                    }
                }
            }
        }
    }
}

/** "Tue, Jan 5". */
private val DAY = java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", java.util.Locale.US)

/** Meet time: quick quarter-hour slots, or a custom date & time (MeetTimePickerSheet.swift). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeetTimePicker(current: Instant?, onPick: (Instant?) -> Unit, onDismiss: () -> Unit, allowClear: Boolean = true) {
    val p = T
    var showDate by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(current?.atZone(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()) }
    val zoneNow = current?.atZone(ZoneId.systemDefault()) ?: MeetTimes.slots().first().atZone(ZoneId.systemDefault())
    val time = rememberTimePickerState(zoneNow.hour, zoneNow.minute - zoneNow.minute % 5, false)
    var error by remember { mutableStateOf<String?>(null) }
    Sheet("Date & time", onDismiss) {
        SectionLabel("Soon")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MeetTimes.slots().forEach { slot -> Chip(MeetTimes.label(slot), false) { onPick(slot); onDismiss() } }
        }
        SectionLabel("Or pick a day and time")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Today", day == LocalDate.now()) { day = LocalDate.now() }
            Chip("Tomorrow", day == LocalDate.now().plusDays(1)) { day = LocalDate.now().plusDays(1) }
            Chip(if (day.isAfter(LocalDate.now().plusDays(1))) day.format(DAY) else "Another day…", day.isAfter(LocalDate.now().plusDays(1))) { showDate = true }
        }
        TimePicker(time, Modifier.align(Alignment.CenterHorizontally))
        error?.let { Text(it, style = body(13), color = p.danger) }
        SleekButton("Set the time") {
            val at = day.atTime(LocalTime.of(time.hour, time.minute)).atZone(ZoneId.systemDefault()).toInstant()
            if (at.isBefore(Instant.now())) error = "Pick a time that hasn’t passed" else { onPick(at); onDismiss() }
        }
        if (allowClear && current != null) SleekButton("No time yet", kind = SleekKind.PLAIN, height = 48.dp) { onPick(null); onDismiss() }
    }
    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = remember {
                val today = LocalDate.now()
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)
                    override fun isSelectableYear(year: Int) = year >= today.year
                }
            })
        DatePickerDialog(onDismissRequest = { showDate = false }, confirmButton = {
            TextButton({ state.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; showDate = false }) { Text("OK") }
        }) { DatePicker(state) }
    }
}

