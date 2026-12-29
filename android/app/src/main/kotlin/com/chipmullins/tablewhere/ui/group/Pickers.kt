package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.foundation.layout.Box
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
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.detail.DetailPick
import com.chipmullins.tablewhere.ui.detail.PlaceDetailDialog
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Picks places for a group (GroupPlacePicker.swift): search by name or
 * craving, or Nearby the group area (with a map; tap a pin, then Add). Places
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
    onPick: (Place) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = T
    val saved by model.saved.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var nearby by remember { mutableStateOf<List<Place>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Place?>(null) }
    val lat = area?.latitude ?: model.center.first
    val lon = area?.longitude ?: model.center.second
    // With a distance limit, search exactly that far; otherwise at least 3 mi.
    val nearbyMeters = maxMiles?.let { it * Place.METERS_PER_MILE } ?: maxOf(model.radiusMeters, 3 * Place.METERS_PER_MILE)
    LaunchedEffect(lat, lon, nearbyMeters) {
        nearby = runCatching {
            model.search.nearby(lat, lon, nearbyMeters, emptySet(), com.chipmullins.tablewhere.core.DietFilter.NONE)
        }.getOrElse { failed = true; emptyList() }
    }
    LaunchedEffect(query) {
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
    val savedPlaces = saved.filter { it.isShareable }.map { it.asPlace(lat, lon) }.filter { it.distanceMiles < 25 }
    val list = (if (query.trim().length >= 2) results else (savedPlaces + Randomizer.eligible(nearby ?: emptyList(), rules)).distinctBy { it.id })
        .filter { it.id !in taken }.take(30)

    Sheet(title, onDismiss, full = true) {
        if (multi) Text("${selected.size} of $limit", style = body(13), color = p.muted)
        filters?.summary?.let { Text(it, style = body(13), color = p.muted) }
        maxMiles?.let { Text("The organizer kept picks within $it mi of ${area?.name ?: "the group area"}.", style = body(13), color = p.muted) }
        SleekField(query, { query = it }, "Search restaurants or cravings")
        if (query.trim().length < 2 && list.isNotEmpty()) {
            MapKitMap(Modifier.fillMaxWidth().height(200.dp), MapRegion(lat, lon, 3.0),
                list.filter { ruleFor(it) == null }.take(15).map { MapPin(it.id, it.name, it.latitude, it.longitude,
                    "${it.category} · ${String.format(java.util.Locale.US, "%.1f", Geo.miles(lat, lon, it.latitude, it.longitude))} mi",
                    action = if (it.id in selected) "Remove" else "Add") },
                fitKey = list.size,
                onPinAction = { id -> list.firstOrNull { it.id == id }?.let(onPick) })
            SectionLabel(if (nearby == null) "Finding places nearby…" else area?.name?.let { "Near $it" } ?: "Nearby")
        }
        if (failed && list.isEmpty()) Text("Couldn’t load places nearby. Search by name above.", style = body(14), color = p.muted)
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

/** Meet time: quick quarter-hour slots, or a custom date & time (MeetTimePickerSheet.swift). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeetTimePicker(current: Instant?, onPick: (Instant?) -> Unit, onDismiss: () -> Unit, allowClear: Boolean = true) {
    val p = T
    var showDate by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(current?.atZone(ZoneId.systemDefault())?.toLocalDate() ?: LocalDate.now()) }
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
            Chip(if (day.isAfter(LocalDate.now().plusDays(1))) day.toString() else "Another day…", day.isAfter(LocalDate.now().plusDays(1))) { showDate = true }
        }
        TimePicker(time)
        error?.let { Text(it, style = body(13), color = p.danger) }
        SleekButton("Set the time") {
            val at = day.atTime(LocalTime.of(time.hour, time.minute)).atZone(ZoneId.systemDefault()).toInstant()
            if (at.isBefore(Instant.now())) error = "Pick a time that hasn’t passed" else { onPick(at); onDismiss() }
        }
        if (allowClear && current != null) SleekButton("No time yet", kind = SleekKind.PLAIN, height = 48.dp) { onPick(null); onDismiss() }
    }
    if (showDate) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { showDate = false }, confirmButton = {
            TextButton({ state.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; showDate = false }) { Text("OK") }
        }) { DatePicker(state) }
    }
}

