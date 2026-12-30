package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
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
import androidx.compose.material.icons.rounded.Groups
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
import androidx.compose.ui.Alignment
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
    var localOnly by remember { mutableStateOf(false) }
    var bars by remember { mutableStateOf(false) }
    var maxMiles by remember { mutableStateOf<Int?>(null) }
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
    // Potluck: the list (name to spots), where, and extras.
    val potluckItems = remember { mutableStateListOf<Pair<String, Int>>() }
    var newItem by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var allowsExtras by remember { mutableStateOf(true) }
    val isPotluck = mode == SetupMode.POTLUCK
    // Order together: when orders close, pickup or delivery, and how friends pay you back.
    val isOrder = mode == SetupMode.ORDER
    var orderBy by remember { mutableStateOf<Instant?>(Instant.now().plusSeconds(45 * 60)) }
    var pickingOrderBy by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(com.chipmullins.tablewhere.core.PickupKind.PICKUP) }
    var covered by remember { mutableStateOf(false) }
    var venmo by remember { mutableStateOf(model.prefs.orderVenmo.value ?: "") }
    var cashApp by remember { mutableStateOf(model.prefs.orderCashApp.value ?: "") }
    val badHandle = !covered && (venmo.isNotBlank() && com.chipmullins.tablewhere.core.PayLinks.cleanHandle(venmo, '@') == null) ||
        (cashApp.isNotBlank() && com.chipmullins.tablewhere.core.PayLinks.cleanHandle(cashApp, '$') == null)
    fun addPotluckItem(text: String) {
        val clean = com.chipmullins.tablewhere.core.PotluckItem.cleanName(text)
        newItem = ""
        if (clean.isEmpty() || potluckItems.size >= com.chipmullins.tablewhere.core.PotluckItem.MAX_ITEMS) return
        val key = com.chipmullins.tablewhere.core.PotluckBoard.matchKey(clean)
        if (potluckItems.none { com.chipmullins.tablewhere.core.PotluckBoard.matchKey(it.first) == key }) potluckItems.add(clean to 1)
    }
    val area = GroupArea(model.locationName, model.center.first, model.center.second)

    // Surprise us: up to 12 random places nearby.
    LaunchedEffect(mode) {
        if (mode != SetupMode.SURPRISE || surprise != null) return@LaunchedEffect
        val near = runCatching { model.search.nearby(area.latitude, area.longitude, maxOf(model.radiusMeters, 2 * Place.METERS_PER_MILE), emptySet(), com.chipmullins.tablewhere.core.DietFilter.NONE) }
            .getOrDefault(emptyList())
        surprise = Randomizer.eligible(near, model.rules()).shuffled().take(GroupSession.MAX_OPTIONS)
    }

    val maxPlaces = when (mode) { SetupMode.VOTE -> GroupMode.MAX_STARTING_VOTE_OPTIONS; SetupMode.SURPRISE, SetupMode.POTLUCK -> 0; else -> 1 }
    val filters = GroupFilters(noFast, noSweets, localOnly, bars, maxMiles).takeIf { mode == SetupMode.VOTE || mode == SetupMode.SPIN }
    val ready = name.isNotBlank() && when (mode) {
        SetupMode.VOTE -> places.size >= 2
        SetupMode.SPIN -> places.size == 1
        SetupMode.SURPRISE -> (surprise?.size ?: 0) >= 2
        SetupMode.PLAN -> places.size == 1 && meetTime != null
        SetupMode.POTLUCK -> meetTime != null
        SetupMode.ORDER -> places.size == 1 && !badHandle && (orderBy?.isAfter(Instant.now().plusSeconds(60)) ?: true)
    }

    Column(Modifier.fillMaxSize().background(p.night).verticalScroll(rememberScrollState()).statusBarsPadding().imePadding()
        .padding(horizontal = 24.dp).padding(top = 8.dp, bottom = TabBarClearance + 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
        ScreenTitle("New group plan", eyebrow = "How do you want to decide?")
        // Five ways to plan: chips that wrap (a segmented control can't fit them).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SetupMode.entries.forEach { m ->
                Chip(m.title, mode == m) {
                    mode = m
                    val keep = when (m) { SetupMode.VOTE -> GroupMode.MAX_STARTING_VOTE_OPTIONS; SetupMode.SURPRISE, SetupMode.POTLUCK -> 0; else -> 1 }
                    while (places.size > keep) places.removeAt(places.lastIndex)
                }
            }
        }
        Text(mode.subtitle, style = body(14), color = p.muted)

        if (model.prefs.displayName.value.isNullOrBlank()) {
            SectionLabel("What should friends call you?")
            SleekField(name, { name = it.take(30) }, "Your name", icon = null)
        }
        SleekField(title, { title = it.take(60) }, mode.mode.defaultTitle, icon = null)
        if (!isPotluck && !isOrder) SleekRow(Icons.Rounded.Place, "Group area: ${area.name}", subtitle = "Everyone’s picker starts here", showsChevron = false)

        // Places
        when (mode) {
            SetupMode.POTLUCK -> {
                SectionLabel("When & where")
                SleekRow(Icons.Rounded.Event, meetTime?.let { "Starts ${MeetTimes.phrase(it)}" } ?: "Set a date & time") { pickingTime = true }
                SleekField(address, { address = it.take(GroupSession.MAX_ADDRESS_LENGTH) }, "Address, or a spot like “Break room”", icon = null)
                Text("Everyone in the potluck sees the address.", style = body(13), color = p.muted)

                SectionLabel(if (potluckItems.isEmpty()) "What’s needed (optional)" else "What’s needed (${potluckItems.size})")
                potluckItems.forEachIndexed { index, (item, spots) ->
                    PotluckDraftRow(item, spots, onSpots = { n -> potluckItems[index] = item to n }, onRemove = { potluckItems.removeAt(index) })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SleekField(newItem, { newItem = it.take(com.chipmullins.tablewhere.core.PotluckItem.MAX_NAME_LENGTH) }, "Add a dish or item…",
                        Modifier.weight(1f), icon = null, onDone = { addPotluckItem(newItem) })
                    Text("Add", style = body(15, FontWeight.Bold), color = if (newItem.isBlank()) p.muted else p.accentText,
                        modifier = Modifier.clickable(enabled = newItem.isNotBlank()) { addPotluckItem(newItem) }.padding(10.dp))
                }
                val suggestions = com.chipmullins.tablewhere.core.PotluckBoard(potluckItems.map {
                    com.chipmullins.tablewhere.core.PotluckItem(it.first, it.first, "", "")
                }).suggestions(10)
                if (suggestions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { dish -> Chip(dish, false) { addPotluckItem(dish) } }
                }
                Text("Friends claim these. Name the dish (“Mashed potatoes”), or keep it loose (“A dessert”). Need more than one? Tap ×1 to make it “Desserts × 3”, and each person says what they’re bringing. You can add more later.",
                    style = body(13), color = p.muted)
                Card {
                    Column {
                        ToggleRow("Guests can add their own", allowsExtras || potluckItems.isEmpty(),
                            if (potluckItems.isEmpty()) "No list? That’s fine. Everyone just says what they’re bringing, and you’ll see it all in one place."
                            else "Like “I’m bringing deviled eggs”. Extras show up apart from your list.") { if (potluckItems.isNotEmpty()) allowsExtras = it }
                    }
                }
            }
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
                SectionLabel(when (mode) { SetupMode.VOTE -> "Places (${places.size} of $maxPlaces)"; SetupMode.SPIN -> "Your pick"
                    SetupMode.ORDER -> "Ordering from"; else -> "The place" })
                places.forEach { place ->
                    PlaceRow(place, onClick = {}) {
                        Icon(Icons.Rounded.RemoveCircleOutline, "Remove ${place.name}", tint = p.danger, modifier = Modifier.clickable { places.remove(place) }.padding(10.dp))
                    }
                }
                if (places.size < maxPlaces) SleekRow(Icons.Rounded.Add, when (mode) {
                    SetupMode.VOTE -> if (places.isEmpty()) "Add places" else "Add more"
                    SetupMode.SPIN -> "Choose your pick"
                    SetupMode.ORDER -> "Choose the restaurant"
                    else -> "Choose the place"
                }) { picking = true }
                if (mode == SetupMode.VOTE && places.size < 2) Text("Add at least 2 places", style = body(13), color = p.muted)
            }
        }

        if (isOrder) {
            SectionLabel("The order")
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow("Order by a time", orderBy != null,
                        "Friends who haven’t ordered get a reminder 15 minutes before. You place it when you’re ready.") {
                        orderBy = if (it) Instant.now().plusSeconds(45 * 60) else null
                    }
                    orderBy?.let { t ->
                        Text("Orders close ${MeetTimes.label(t)}", style = body(15, FontWeight.SemiBold), color = p.accentText,
                            modifier = Modifier.clickable { pickingOrderBy = true }.padding(vertical = 6.dp))
                        if (!t.isAfter(Instant.now().plusSeconds(60))) Text("Pick a time that hasn’t passed", style = body(13), color = p.danger)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.chipmullins.tablewhere.core.PickupKind.entries.forEach { k -> Chip(k.label, kind == k) { kind = k } }
                    }
                }
            }
            SectionLabel("Who’s paying?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Split it", !covered) { covered = false }
                Chip("It’s covered", covered) { covered = true }
            }
            Text(if (covered) "Nobody pays anyone back, like when the company’s buying. You can change this later."
                else "Everyone pays back their share once you scan the receipt. You can change this later.",
                style = body(13), color = p.muted)
            if (!covered) {
                SectionLabel("Getting paid back (optional)")
                SleekField(venmo, { venmo = it.take(31) }, "Venmo @username", icon = null)
                SleekField(cashApp, { cashApp = it.take(31) }, "Cash App \$cashtag", icon = null)
                Text(if (badHandle) "Check that username: it has characters Venmo and Cash App don’t allow."
                    else "Once you scan the receipt, friends see what they owe with a button to pay you.",
                    style = body(13), color = if (badHandle) p.danger else p.muted)
            }
        }

        // When
        if (!isPotluck && !isOrder) SectionLabel("Date & time")
        if (!isPotluck && !isOrder) SleekRow(Icons.Rounded.Event, meetTime?.let { "Meet ${MeetTimes.phrase(it)}" } ?: if (mode == SetupMode.PLAN) "Set a date & time" else "Set a date & time (optional)",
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
                    ToggleRow("Local spots only", localOnly) { localOnly = it }
                    ToggleRow("No coffee & sweets", noSweets) { noSweets = it }
                    ToggleRow("Show bars", bars, "Bars are hidden unless this is on.") { bars = it }
                    SectionLabel("Keep picks within")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("No limit", maxMiles == null) { maxMiles = null }
                        GroupFilters.DISTANCE_CHOICES.forEach { m -> Chip("$m mi", maxMiles == m) { maxMiles = m } }
                    }
                    Text(if (mode == SetupMode.SPIN) "Of ${area.name}, for everyone’s pick." else "Of ${area.name}, for friends’ suggestions.",
                        style = body(13), color = p.muted)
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
        SleekField(note, { note = it.take(GroupSession.MAX_NOTE_LENGTH) }, if (isPotluck) "Optional, like “Bring a container for leftovers”" else "Optional, like “Bring a gift!”", icon = null)
        if (isPotluck) SleekRow(Icons.Rounded.Groups, "Add a co-organizer",
            subtitle = "Once friends join, you can make up to ${GroupSession.MAX_CO_HOSTS} of them co-organizers from Who’s coming.", showsChevron = false)

        error?.let { Text(it, style = body(14), color = p.danger) }
        SleekButton(if (busy) "Starting…" else when (mode) {
            SetupMode.VOTE -> "Start the vote"; SetupMode.SPIN -> "Start the spin"; SetupMode.SURPRISE -> "Start the wheel"; SetupMode.PLAN -> "Send the plan"
            SetupMode.POTLUCK -> "Start the potluck"; SetupMode.ORDER -> "Create & invite"
        }, kind = SleekKind.SAFFRON, enabled = ready && !busy) {
            busy = true; error = null
            val display = name.trim()
            model.prefs.displayName.value = display
            scope.launch {
                if (isOrder) {
                    try {
                        model.prefs.orderVenmo.value = venmo.trim().ifEmpty { null }
                        model.prefs.orderCashApp.value = cashApp.trim().ifEmpty { null }
                        val s = com.chipmullins.tablewhere.group.OrderService.create(
                            title = title.trim().ifEmpty { GroupMode.ORDER.defaultTitle },
                            option = GroupOption(places.first(), display), orderBy = orderBy, kind = kind, covered = covered,
                            venmo = venmo, cashApp = cashApp, note = note, displayName = display,
                        )
                        nav.replace(Route.Lobby(s.id))
                        PlaceLinks.share(context, "Ordering from ${places.first().name}! Add what you want here, or in Tablewhere with code ${com.chipmullins.tablewhere.core.JoinCode.display(s.joinCode)}.\n${GroupService.link(s.id)}")
                    } catch (e: Exception) { error = GroupService.message(e); busy = false }
                    return@launch
                }
                if (isPotluck) {
                    // Something typed but not added yet still counts.
                    if (newItem.isNotBlank()) addPotluckItem(newItem)
                    try {
                        val s = GroupService.createPotluck(
                            title = title.trim().ifEmpty { GroupMode.POTLUCK.defaultTitle }, meetTime = meetTime ?: return@launch,
                            address = address, note = note, allowsExtras = allowsExtras || potluckItems.isEmpty(),
                            items = potluckItems.toList(), displayName = display,
                        )
                        nav.replace(Route.Lobby(s.id))
                        PlaceLinks.sharePotluckInvite(context, s)
                    } catch (e: Exception) { error = GroupService.message(e); busy = false }
                    return@launch
                }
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
        area, filters, taken = emptySet(), maxMiles = filters?.maxMiles?.takeIf { mode == SetupMode.SPIN }, selected = places.map { it.id }.toSet(), multi = mode == SetupMode.VOTE, limit = maxPlaces,
        onPick = { place ->
            if (places.any { it.id == place.id }) places.removeAll { it.id == place.id }
            else if (places.size < maxPlaces) places.add(place) else if (maxPlaces == 1) { places.clear(); places.add(place) }
            if (mode != SetupMode.VOTE) picking = false
        }, onDismiss = { picking = false })
    if (pickingTime) MeetTimePicker(meetTime, { meetTime = it }, { pickingTime = false })
    if (pickingOrderBy) MeetTimePicker(orderBy, { orderBy = it }, { pickingOrderBy = false })
    if (pickingRsvp) MeetTimePicker(rsvpBy, { rsvpBy = it }, { pickingRsvp = false })
}

/** A line on a new potluck's list, with the tucked-away ×1 (tap it to let several people each bring one). */
@Composable
private fun PotluckDraftRow(name: String, spots: Int, onSpots: (Int) -> Unit, onRemove: () -> Unit) {
    val p = T
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(p.surface, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = body(16, FontWeight.SemiBold), color = p.text)
            if (spots > 1) Text("$spots people each bring one", style = body(12), color = p.muted)
        }
        androidx.compose.foundation.layout.Box {
            Text("×$spots", style = body(14, FontWeight.Bold), color = if (spots > 1) p.onSaffron else p.muted,
                modifier = Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(if (spots > 1) p.saffron else p.surfaceHigh)
                    .clickable { menu = true }.padding(horizontal = 12.dp, vertical = 6.dp))
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                (1..10).forEach { n ->
                    androidx.compose.material3.DropdownMenuItem({ Text(if (n == 1) "Just one" else "$n people") }, { menu = false; onSpots(n) })
                }
            }
        }
        Icon(Icons.Rounded.RemoveCircleOutline, "Remove $name", tint = p.muted, modifier = Modifier.clickable(onClick = onRemove).padding(10.dp))
    }
}
