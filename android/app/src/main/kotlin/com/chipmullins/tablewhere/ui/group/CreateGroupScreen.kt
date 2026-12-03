package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupArea
import com.chipmullins.tablewhere.core.GroupFilters
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.common.PlaceRow
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.PlaceLinks
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * New group plan (CreateGroupView.swift): Vote, Spin our picks, Surprise us,
 * I'll pick. Group filters, how many are eating, a date & time, a note, and
 * for I'll pick: who's coming and a reply-by time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateGroupScreen(model: AppViewModel, nav: Navigator, startPlace: Place?) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(if (startPlace != null) SetupMode.PLAN else CreateDefaults.mode) }
    var title by remember { mutableStateOf("") }
    val places = remember { mutableStateListOf<Place>().apply { startPlace?.let { add(it) } } }
    var meetTime by remember { mutableStateOf<Instant?>(null) }
    var note by remember { mutableStateOf("") }
    var closes by remember { mutableStateOf<Int?>(null) }
    var noFast by remember { mutableStateOf(false) }
    var noSweets by remember { mutableStateOf(false) }
    var expected by remember { mutableStateOf<Int?>(null) }
    var asksRsvp by remember { mutableStateOf(false) }
    var rsvpBy by remember { mutableStateOf<Instant?>(null) }
    var picking by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    var pickingRsvp by remember { mutableStateOf(false) }
    var surprise by remember { mutableStateOf<List<Place>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf(model.prefs.displayName.value ?: "") }
    val area = GroupArea(model.locationName, model.center.first, model.center.second)

    // Surprise us: up to 12 random places nearby.
    LaunchedEffect(mode) {
        if (mode != SetupMode.SURPRISE || surprise != null) return@LaunchedEffect
        val near = runCatching { model.search.nearby(area.latitude, area.longitude, maxOf(model.radiusMeters, 2 * Place.METERS_PER_MILE), emptySet(), com.chipmullins.tablewhere.core.DietFilter.NONE) }
            .getOrDefault(emptyList())
        surprise = Randomizer.eligible(near, model.rules()).shuffled().take(GroupSession.MAX_OPTIONS)
    }

    val maxPlaces = when (mode) { SetupMode.VOTE -> GroupMode.MAX_STARTING_VOTE_OPTIONS; SetupMode.SURPRISE -> 0; else -> 1 }
    val filters = GroupFilters(noFast, noSweets).takeIf { mode == SetupMode.VOTE || mode == SetupMode.SPIN }
    val ready = name.isNotBlank() && when (mode) {
        SetupMode.VOTE -> places.size >= 2
        SetupMode.SPIN -> places.size == 1
        SetupMode.SURPRISE -> (surprise?.size ?: 0) >= 2
        SetupMode.PLAN -> places.size == 1 && meetTime != null
    }

    Column(Modifier.fillMaxSize().background(p.night).verticalScroll(rememberScrollState()).statusBarsPadding().imePadding()
        .padding(horizontal = 24.dp).padding(top = 8.dp, bottom = TabBarClearance + 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
        ScreenTitle("New group plan", eyebrow = "How do you want to decide?")
        SleekSegmented("Mode", SetupMode.entries.map { it.title to it }, mode, height = 36.dp) {
            mode = it
            while (places.size > (if (it == SetupMode.VOTE) GroupMode.MAX_STARTING_VOTE_OPTIONS else if (it == SetupMode.SURPRISE) 0 else 1)) places.removeAt(places.lastIndex)
        }
        Text(mode.subtitle, style = body(14), color = p.muted)

        if (model.prefs.displayName.value.isNullOrBlank()) {
            SectionLabel("What should friends call you?")
            SleekField(name, { name = it.take(30) }, "Your name", icon = null)
        }
        SleekField(title, { title = it.take(60) }, mode.mode.defaultTitle, icon = null)
        SleekRow(Icons.Rounded.Place, "Group area: ${area.name}", subtitle = "Everyone’s picker starts here", showsChevron = false)

        // Places
        when (mode) {
            SetupMode.SURPRISE -> {
                SectionLabel("The wheel")
                val list = surprise
                if (list == null) Text("Finding places nearby…", style = body(14), color = p.muted)
                else if (list.size < 2) Text("Need 2+ places nearby. Try a bigger radius.", style = body(14), color = p.danger)
                else {
                    Text("${list.size} places nearby: ${list.take(4).joinToString(", ") { it.name }}${if (list.size > 4) "…" else ""}", style = body(14), color = p.text)
                    Row(Modifier.clickable { surprise = null; mode = SetupMode.SURPRISE }.padding(vertical = 6.dp)) {
                        Icon(Icons.Rounded.Shuffle, null, tint = p.accentText); Text("  Shuffle", style = body(14, FontWeight.Bold), color = p.accentText)
                    }
                }
            }
            else -> {
                SectionLabel(when (mode) { SetupMode.VOTE -> "Places (${places.size} of $maxPlaces)"; SetupMode.SPIN -> "Your pick"; else -> "The place" })
                places.forEach { place ->
                    PlaceRow(place, onClick = {}) {
                        Icon(Icons.Rounded.RemoveCircleOutline, "Remove ${place.name}", tint = p.danger, modifier = Modifier.clickable { places.remove(place) }.padding(10.dp))
                    }
                }
                if (places.size < maxPlaces) SleekRow(Icons.Rounded.Add, when (mode) {
                    SetupMode.VOTE -> if (places.isEmpty()) "Add places" else "Add more"
                    SetupMode.SPIN -> "Choose your pick"
                    else -> "Choose the place"
                }) { picking = true }
                if (mode == SetupMode.VOTE && places.size < 2) Text("Add at least 2 places", style = body(13), color = p.muted)
            }
        }

        // When
        SectionLabel("Date & time")
        SleekRow(Icons.Rounded.Event, meetTime?.let { "Meet ${MeetTimes.phrase(it)}" } ?: if (mode == SetupMode.PLAN) "Set a date & time" else "Set a date & time (optional)",
            subtitle = if (mode == SetupMode.PLAN) null else "Skip it to set the time after you decide.") { pickingTime = true }

        if (mode == SetupMode.VOTE) {
            SectionLabel("Voting closes")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf<Pair<String, Int?>>("When I lock it in" to null, "In 5 min" to 5, "In 15 min" to 15, "In 30 min" to 30)
                    .forEach { (label, m) -> Chip(label, closes == m) { closes = m } }
            }
        }
        if (filters != null) {
            SectionLabel("Group filters")
            Card {
                Column {
                    ToggleRow("No fast food", noFast) { noFast = it }
                    ToggleRow("No coffee & sweets", noSweets) { noSweets = it }
                    Text("Friends can’t add places that break these. You can change them while it’s open.", style = body(13), color = p.muted)
                }
            }
            SectionLabel("How many are eating?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Not sure", expected == null) { expected = null }
                (2..8).forEach { n -> Chip("$n", expected == n) { expected = n } }
            }
        }
        if (mode == SetupMode.PLAN) {
            Card {
                Column {
                    ToggleRow("Ask who’s coming", asksRsvp, "Just sends the plan. Turn this on if you need a headcount.") { asksRsvp = it }
                    if (asksRsvp) Text(rsvpBy?.let { "Reply by ${MeetTimes.label(it)}" } ?: "Set a reply-by time", style = body(15, FontWeight.SemiBold),
                        color = p.accentText, modifier = Modifier.clickable { pickingRsvp = true }.padding(vertical = 8.dp))
                }
            }
        }
        SectionLabel("Note for the group")
        SleekField(note, { note = it.take(GroupSession.MAX_NOTE_LENGTH) }, "Optional, like “Bring a gift!”", icon = null)

        error?.let { Text(it, style = body(14), color = p.danger) }
        SleekButton(if (busy) "Starting…" else when (mode) {
            SetupMode.VOTE -> "Start the vote"; SetupMode.SPIN -> "Start the spin"; SetupMode.SURPRISE -> "Start the wheel"; SetupMode.PLAN -> "Send the plan"
        }, kind = SleekKind.SAFFRON, enabled = ready && !busy) {
            busy = true; error = null
            val display = name.trim()
            model.prefs.displayName.value = display
            scope.launch {
                try {
                    val opts = (if (mode == SetupMode.SURPRISE) surprise.orEmpty() else places).map { GroupOption(it, display) }
                    val s = GroupService.createSession(
                        title = title.trim().ifEmpty { mode.mode.defaultTitle }, mode = mode.mode, options = opts,
                        closesInMinutes = if (mode == SetupMode.VOTE) closes else null, displayName = display, area = area,
                        meetTime = meetTime, note = note, asksRsvp = asksRsvp, rsvpBy = rsvpBy, surprise = mode.surprise,
                        expectedCount = expected, groupFilters = filters,
                    )
                    nav.replace(Route.Lobby(s.id))
                    PlaceLinks.shareInvite(context, s.id, s.title, s.joinCode)
                } catch (e: Exception) { error = GroupService.message(e); busy = false }
            }
        }
    }

    if (picking) GroupPlacePicker(model, when (mode) { SetupMode.VOTE -> "Add places"; SetupMode.SPIN -> "Choose your pick"; else -> "Choose the place" },
        area, filters, taken = emptySet(), selected = places.map { it.id }.toSet(), multi = mode == SetupMode.VOTE, limit = maxPlaces,
        onPick = { place ->
            if (places.any { it.id == place.id }) places.removeAll { it.id == place.id }
            else if (places.size < maxPlaces) places.add(place) else if (maxPlaces == 1) { places.clear(); places.add(place) }
            if (mode != SetupMode.VOTE) picking = false
        }, onDismiss = { picking = false })
    if (pickingTime) MeetTimePicker(meetTime, { meetTime = it }, { pickingTime = false })
    if (pickingRsvp) MeetTimePicker(rsvpBy, { rsvpBy = it }, { pickingRsvp = false })
}
