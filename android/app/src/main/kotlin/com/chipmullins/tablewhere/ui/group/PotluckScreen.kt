package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.core.PotluckBoard
import com.chipmullins.tablewhere.core.PotluckItem
import com.chipmullins.tablewhere.core.PotluckReminder
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.group.LivePotluck
import com.chipmullins.tablewhere.group.LiveSession
import com.chipmullins.tablewhere.group.PotluckError
import com.chipmullins.tablewhere.group.PotluckService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.AvatarStack
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.PersonDot
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekProgressBar
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.code
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a text prompt is for (one AlertDialog with a field). */
private sealed interface Prompt {
    /** Taking a spot in a category: "What are you bringing?" (optional). */
    data class TakeSpot(val category: PotluckItem) : Prompt
    /** Changing what's in your spot. */
    data class EditSpot(val spot: PotluckItem) : Prompt
    data class Rename(val item: PotluckItem) : Prompt
    data class NotNeeded(val item: PotluckItem) : Prompt
    /** Hosts: add to what's needed (with spots). */
    data object AddToList : Prompt
}

/**
 * A potluck (PotluckView.swift): when and where, what's still needed, who's
 * bringing what, and for hosts and planners: the list, the details, who's coming.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PotluckScreen(model: AppViewModel, nav: Navigator, live: LiveSession, state: LiveSession.State, s: GroupSession) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sessionId = s.id
    val potluck = remember(sessionId) { LivePotluck(sessionId) }
    val rawItems by potluck.items.collectAsState()
    val myName by model.prefs.displayName.state.collectAsState()
    val recipes by model.recipes.collectAsState()
    val me = GroupService.currentUserId
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(setOf<String>()) }
    var menu by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var spotsFor by remember { mutableStateOf<PotluckItem?>(null) }
    var showExtra by rememberSaveable { mutableStateOf(false) }
    var showPeople by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf("") }
    var afterName by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(sessionId) { potluck.start() }
    DisposableEffect(sessionId) { onDispose { potluck.stop() } }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }

    val names = state.members.associate { it.id to it.name }
    val board = PotluckBoard(rawItems).withCurrentNames(names)
    val isHost = me != null && s.isHost(me)
    val isOwner = state.isOwner
    val locked = s.potluckStarted(Instant.ofEpochMilli(now))
    val isOpen = board.listed.isEmpty()
    val creatorName = names[s.createdBy] ?: s.createdByName

    fun act(key: String, block: suspend () -> Unit) = scope.launch {
        error = null
        working = working + key
        try { block() } catch (e: Exception) {
            android.util.Log.w("TablewhereGroup", "potluck action failed in $sessionId", e)
            error = GroupService.message(e)
        } finally { working = working - key }
    }

    /** Things that need your name first (claiming, adding). */
    fun withName(block: () -> Unit) {
        if (myName.isNullOrBlank()) afterName = block else block()
    }

    /** True (and says so) when it has started and you're a guest. */
    fun lockedNow(forGuestsOnly: Boolean = false): Boolean {
        if (!locked || (forGuestsOnly && isHost)) return false
        error = PotluckError.Started().message
        return true
    }

    fun claim(item: PotluckItem) = withName {
        if (lockedNow()) return@withName
        if (item.isCategory) prompt = Prompt.TakeSpot(item)
        else act(item.id) { PotluckService.claim(item, sessionId) }
    }

    Box(Modifier.fillMaxSize().background(p.night)) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = TabBarClearance + 110.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Top bar
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
                Spacer(Modifier.weight(1f))
                Box {
                    RoundIconButton("Potluck options", Icons.Rounded.MoreVert) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Who’s coming") }, { menu = false; showPeople = true })
                        DropdownMenuItem({ Text("Open on your computer") }, { menu = false; showLink = true })
                        if (isHost) DropdownMenuItem({ Text("Edit details") }, { menu = false; showDetails = true })
                        if (isOwner) DropdownMenuItem({ Text("End potluck for everyone", color = p.danger) }, { menu = false; confirmEnd = true })
                        else DropdownMenuItem({ Text("Leave potluck", color = p.danger) }, { menu = false; confirmLeave = true })
                    }
                }
            }

            PotluckHeader(s, state, creatorName, onPeople = { showPeople = true })

            if (myName.isNullOrBlank() && afterName != null) Card {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Your name, so ${creatorName} knows who’s bringing what", style = body(15, FontWeight.Bold), color = p.text)
                    SleekField(nameDraft, { nameDraft = it.take(30) }, "Your name", icon = null)
                    SleekButton("Continue", height = 48.dp, enabled = nameDraft.isNotBlank()) {
                        model.prefs.displayName.value = nameDraft.trim()
                        val next = afterName
                        afterName = null
                        next?.invoke()
                    }
                }
            }

            PotluckHero(s, board, now)

            // Directions and calendar
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val address = s.trimmedAddress
                SleekButton("Directions", Modifier.weight(1f), height = 54.dp, icon = Icons.Rounded.Navigation, enabled = address != null) {
                    address?.let { PlaceLinks.directionsTo(context, it) }
                }
                val meet = s.meetTime
                if (meet != null && meet.toEpochMilli() - now > -15 * 60_000L) {
                    SleekButton("Calendar", Modifier.weight(1f), kind = SleekKind.PLAIN, height = 54.dp, icon = Icons.Rounded.EventAvailable) {
                        PlaceLinks.addPotluckToCalendar(context, s, meet, me?.let { id -> board.mine(id).map { board.label(it) } } ?: emptyList())
                    }
                }
            }

            // You're bringing: what you claimed, your spot, and your reminders.
            val mine = me?.let { board.mine(it) }.orEmpty()
            if (mine.isNotEmpty()) {
                val reminder = state.members.firstOrNull { it.id == me }?.reminder ?: PotluckReminder.BOTH
                MineCard(mine, board, locked, reminder,
                    onSayWhich = { prompt = Prompt.EditSpot(it) },
                    onReminder = { choice -> act("remind") { PotluckService.setReminder(choice, sessionId) } })
            }

            if (isOwner && s.coHosts.isEmpty() && !locked) {
                PlannersCard(state.members.size > 1) { showPeople = true }
            }

            error?.let { Text(it, style = body(14), color = p.danger) }

            // Suggestions: organizers see all of them; guests see their own until it's decided.
            val organizers = setOf(s.createdBy) + s.coHosts
            val suggestions = board.suggested.filter { isHost || it.addedById == me }
            if (suggestions.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel(if (isHost) "Suggestions · ${suggestions.size}" else "Your suggestions")
                ListCard {
                    suggestions.forEachIndexed { i, item ->
                        if (i > 0) Divider()
                        SuggestionRow(item, names[item.addedById] ?: item.addedBy, isHost, locked, busy = item.id in working,
                            onAccept = { act(item.id) { PotluckService.acceptSuggestion(item, sessionId) } },
                            onDecline = { act(item.id) { PotluckService.declineSuggestion(item, sessionId) } })
                    }
                }
            }

            // Still needed
            val needed = board.stillNeeded
            if (!(isOpen && !isHost && !locked) || needed.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Still needed", Modifier.weight(1f))
                        if (isHost) Row(Modifier.clip(RoundedCornerShape(10.dp)).pressable { prompt = Prompt.AddToList }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Add, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            Text(" Add item", style = body(14, FontWeight.Bold), color = p.accentText)
                        }
                    }
                    if (locked) NoteRow(Icons.Rounded.Lock, "The potluck has started, so the list is locked.")
                    if (needed.isEmpty() && !locked) NoteRow(null, if (board.listed.isEmpty())
                        "No list, so everyone just says what they’re bringing. Want specific dishes? Add them here, or a category like “Desserts × 3”."
                        else "Everything’s claimed. Nice.")
                    else if (needed.isNotEmpty()) ListCard {
                        needed.forEachIndexed { i, item ->
                            if (i > 0) Divider()
                            NeededRow(item, board, locked, isHost, busy = item.id in working, suggester = board.suggester(item, organizers),
                                onClaim = { claim(item) },
                                onMenu = { action -> hostAction(action, item, { prompt = it }, { spotsFor = it }, { k, b -> act(k, b) }, sessionId, ::claim) })
                        }
                    }
                }
            }

            // Bring something / say what you're bringing / suggest something
            if ((s.takesExtras || isHost) && !locked) {
                if (isOpen) {
                    SleekButton(if (mine.isEmpty()) "Say what you’re bringing" else "Bring something else too", kind = SleekKind.SAFFRON,
                        height = 54.dp, icon = Icons.Rounded.Add) { withName { showExtra = true } }
                } else DashedButton(if (isHost) "Bring something else" else "Add to the potluck") { withName { showExtra = true } }
            } else if (!locked && !isHost) {
                // Extras off: guests can still suggest something for the organizers to add.
                DashedButton("Suggest something we need") { withName { showExtra = true } }
            }
            if (isOpen && !s.takesExtras && !isHost && !locked) NoteRow(Icons.Rounded.Schedule, "The organizer hasn’t added what’s needed yet. Check back soon.")

            // Who's bringing what
            val bringing = board.bringing
            if (bringing.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Who’s bringing what")
                ListCard {
                    bringing.forEachIndexed { i, item ->
                        if (i > 0) Divider(start = 64.dp)
                        BringingRow(item, board, s, me, isHost, locked, isOpen,
                            onAction = { action ->
                                when (action) {
                                    ItemAction.SAY_WHAT -> prompt = Prompt.EditSpot(item)
                                    ItemAction.GIVE_BACK -> if (!lockedNow(forGuestsOnly = true)) act(item.id) { PotluckService.giveBack(item, sessionId) }
                                    else -> hostAction(action, item, { prompt = it }, { spotsFor = it }, { k, b -> act(k, b) }, sessionId, ::claim)
                                }
                            })
                    }
                }
            }

            // Not needed anymore
            val off = board.notNeeded
            if (off.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Not needed anymore")
                ListCard {
                    off.forEachIndexed { i, item ->
                        if (i > 0) Divider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = body(15, FontWeight.SemiBold).copy(textDecoration = TextDecoration.LineThrough), color = p.muted)
                                val bits = listOfNotNull(item.trimmedReason?.let { "“$it”" },
                                    item.claimedBy?.let { if (item.claimedById == me) "You were bringing it" else "$it was bringing it" })
                                Text(bits.joinToString(" · ").ifEmpty { "Taken off the list" }, style = body(13), color = p.muted)
                            }
                            if (isHost) TextButton({ act(item.id) { PotluckService.markNeeded(item, sessionId) } }) {
                                Text("Put back", style = body(14, FontWeight.Bold), color = p.accentText)
                            }
                        }
                    }
                }
            }

            s.trimmedNote?.let { note ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(p.accentSoft).padding(16.dp)) {
                    Text("💬", style = body(16))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(note, style = body(15, FontWeight.SemiBold), color = p.text)
                        Text("— $creatorName", style = body(13), color = p.muted)
                    }
                }
            }
        }

        // "Send everyone the plan" stays above the tab bar, and steps aside for the keyboard.
        if (!WindowInsets.isImeVisible) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(p.night.copy(alpha = 0f), p.night, p.night)))
            .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = TabBarClearance + 4.dp)) {
            SleekButton("Send everyone the plan", kind = SleekKind.SAFFRON, height = 56.dp, icon = Icons.Rounded.Send) {
                val stillNeeded = board.stillNeeded.map { if (it.isCategory) "${it.name} (${board.openSpots(it)} more)" else it.name }
                PlaceLinks.share(context, PlaceLinks.potluckPlanText(s, stillNeeded))
            }
        }
    }

    // MARK: Dialogs and sheets

    prompt?.let { pr -> PromptDialog(pr, board, onDismiss = { prompt = null }) { text, spots ->
        prompt = null
        when (pr) {
            is Prompt.TakeSpot -> {
                if (board.openSpots(pr.category) <= 0) error = PotluckError.Full(pr.category.name).message
                else act(pr.category.id) { PotluckService.claimSpot(pr.category, text, sessionId) }
            }
            is Prompt.EditSpot -> act(pr.spot.id) {
                PotluckService.editSpot(pr.spot, text, board.category(pr.spot)?.name ?: pr.spot.name, sessionId)
            }
            is Prompt.Rename -> act(pr.item.id) { PotluckService.rename(pr.item, text, sessionId) }
            is Prompt.NotNeeded -> act(pr.item.id) { PotluckService.markNotNeeded(pr.item, text, sessionId) }
            Prompt.AddToList -> act("add") {
                PotluckService.addItem(text, sessionId, asHost = true, claim = false, count = rawItems.size, spots = spots)
            }
        }
    } }

    spotsFor?.let { item ->
        val taken = board.spots(item).size
        AlertDialog(onDismissRequest = { spotsFor = null }, containerColor = p.surface,
            title = { Text("How many people bring ${item.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("With more than one, each person takes a spot and says what they’re bringing, like “Desserts × 3”.", style = body(14), color = p.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 4, 5, 6, 8, 10).forEach { n ->
                            val ok = n == 1 && taken == 0 || n > 1 && n >= taken
                            com.chipmullins.tablewhere.ui.components.Chip(if (n == 1) "Just one" else "$n people", (item.spots ?: 1) == n) {
                                if (!ok) error = "People already have spots in ${item.name}. Open their spots back up first."
                                else act(item.id) { PotluckService.setSpots(item, n, sessionId) }
                                spotsFor = null
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ spotsFor = null }) { Text("Cancel") } })
    }

    if (showExtra) PotluckExtraSheet(board, asHost = isHost, open = isOpen, recipes = recipes.map { it.name }, onDismiss = { showExtra = false },
        canBring = s.takesExtras || isHost, canSuggest = !isHost,
        onSuggest = { name, note ->
            showExtra = false
            if (!lockedNow()) act("extra") { PotluckService.suggest(name, note, sessionId, rawItems.size) }
        }) { name ->
        showExtra = false
        if (!lockedNow()) act("extra") {
            // Always an extra (even a host's): something you offered to bring.
            PotluckService.addItem(name, sessionId, asHost = false, claim = true, count = rawItems.size)
        }
    }
    if (showPeople) PotluckPeopleSheet(s, state.members, board, me, isOwner, isHost, onDismiss = { showPeople = false },
        onPlanner = { id, on -> act("hosts") { PotluckService.setPlanner(sessionId, id, on) } },
        onMerge = { from, into -> act("merge") { PotluckService.mergeMember(sessionId, from, into) } })
    if (showDetails) PotluckDetailsSheet(s, onDismiss = { showDetails = false }) { meet, address, note, extras ->
        showDetails = false
        act("details") { PotluckService.updateDetails(sessionId, meet, address, note, extras) }
    }
    if (showLink) PersonalLinkSheet(sessionId, s.title) { showLink = false }

    if (confirmEnd || confirmLeave) AlertDialog(
        onDismissRequest = { confirmEnd = false; confirmLeave = false }, containerColor = p.surface,
        title = { Text(if (confirmEnd) "End this potluck?" else "Leave this potluck?") },
        text = { Text(if (confirmEnd) "The list and the join code are deleted for everyone." else "What you’re bringing goes back on the list. You can rejoin with the code.") },
        dismissButton = { TextButton({ confirmEnd = false; confirmLeave = false }) { Text("Cancel") } },
        confirmButton = { TextButton({
            val ending = confirmEnd
            confirmEnd = false; confirmLeave = false
            act("end") {
                if (ending) { potluck.stop(); GroupService.endSession(s) } else GroupService.leaveSession(sessionId)
                nav.pop()
            }
        }) { Text(if (confirmEnd) "End for everyone" else "Leave", color = p.danger) } },
    )
}

// MARK: You're bringing (1.4)

@Composable
private fun MineCard(mine: List<PotluckItem>, board: PotluckBoard, locked: Boolean, reminder: PotluckReminder,
                     onSayWhich: (PotluckItem) -> Unit, onReminder: (PotluckReminder) -> Unit) {
    val p = T
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(p.ink).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("YOU’RE BRINGING", style = body(11, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = p.saffron, modifier = Modifier.weight(1f))
            Text(if (mine.size == 1) "1 thing" else "${mine.size} things", style = body(13), color = p.onInkMuted)
        }
        mine.forEach { item ->
            val category = board.category(item)
            val detail = when {
                category != null -> board.spotPosition(item)?.let { (i, n) -> "${category.name} · spot $i of $n" } ?: category.name
                item.extra -> "Your own addition"
                else -> "From the list"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (item.isTbd) "${category?.name ?: item.name} · TBD" else item.name, style = body(16, FontWeight.SemiBold), color = p.onInk)
                    Text(detail, style = body(13), color = p.onInkMuted)
                }
                if (item.isTbd && !locked) Box(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(p.saffron)
                    .pressable { onSayWhich(item) }.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text("Say which", style = body(14, FontWeight.Bold), color = p.onSaffron)
                }
            }
        }
        if (!locked) {
            Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(Color.White.copy(alpha = 0.1f)))
            Box {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).pressable { menu = true }, verticalAlignment = Alignment.CenterVertically) {
                    Text(reminder.line, style = body(14, FontWeight.Medium), color = p.onInk, modifier = Modifier.weight(1f))
                    Text("Change", style = body(14, FontWeight.Bold), color = p.saffron)
                }
                DropdownMenu(menu, { menu = false }) {
                    PotluckReminder.entries.forEach { choice ->
                        DropdownMenuItem({ Text((if (choice == reminder) "✓ " else "") + choice.label) }, { menu = false; onReminder(choice) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(item: PotluckItem, who: String, isHost: Boolean, locked: Boolean, busy: Boolean,
                          onAccept: () -> Unit, onDecline: () -> Unit) {
    val p = T
    val note = item.trimmedReason?.let { "“$it”" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            Text(item.name, style = body(16, FontWeight.Bold), color = p.text)
            Text(if (isHost) listOfNotNull(who, note).joinToString(": ") else listOfNotNull("Waiting for an organizer", note).joinToString(" · "),
                style = body(13), color = p.muted)
        }
        if (isHost) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SleekButton(if (busy) "…" else "Add to the list", Modifier.weight(1f), kind = SleekKind.SAFFRON, height = 44.dp, enabled = !busy) { onAccept() }
            SleekButton("Not needed", Modifier.weight(1f), kind = SleekKind.PLAIN, height = 44.dp, enabled = !busy) { onDecline() }
        } else if (!locked) TextButton(onDecline, enabled = !busy) {
            Text("Take back", style = body(14, FontWeight.Bold), color = p.accentText)
        }
    }
}

// MARK: Item actions

internal enum class ItemAction { CLAIM, SAY_WHAT, GIVE_BACK, CLEAR, RENAME, SPOTS, NOT_NEEDED, REMOVE }

private fun hostAction(action: ItemAction, item: PotluckItem, prompt: (Prompt) -> Unit, spots: (PotluckItem) -> Unit,
                       act: (String, suspend () -> Unit) -> Unit, sessionId: String, claim: (PotluckItem) -> Unit) {
    when (action) {
        ItemAction.CLAIM -> claim(item)
        ItemAction.RENAME -> prompt(Prompt.Rename(item))
        ItemAction.NOT_NEEDED -> prompt(Prompt.NotNeeded(item))
        ItemAction.SPOTS -> spots(item)
        ItemAction.CLEAR -> act(item.id) { PotluckService.giveBack(item, sessionId) }
        ItemAction.REMOVE -> act(item.id) { PotluckService.remove(item, sessionId) }
        else -> {}
    }
}

@Composable
private fun NeededRow(item: PotluckItem, board: PotluckBoard, locked: Boolean, isHost: Boolean, busy: Boolean, suggester: String?,
                      onClaim: () -> Unit, onMenu: (ItemAction) -> Unit) {
    val p = T
    val detail = if (item.isCategory) {
        val total = item.spots ?: 1
        val open = board.openSpots(item)
        val spots = if (open == 1) "1 spot open" else "$open spots open"
        if (locked) "$open ${if (open == 1) "spot" else "spots"} nobody took" else if (total - open == 0) spots else "${total - open} of $total · $spots"
    } else (if (locked) "Nobody claimed it" else "Up for grabs") + (suggester?.let { " · suggested by $it" } ?: "")
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = if (isHost) 4.dp else 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.name, style = body(16, FontWeight.Bold), color = p.text)
            Text(detail, style = body(13), color = p.muted)
        }
        if (!locked) Box(Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(12.dp)).background(p.saffron)
            .pressable(!busy, onClick = onClaim).padding(horizontal = 16.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(if (busy) "…" else "Claim", style = body(14, FontWeight.Bold), color = p.onSaffron)
        }
        if (isHost) ItemMenu(item.name, buildList {
            if (!locked) add((if (item.isCategory) "Take a spot" else "I’ll bring it") to ItemAction.CLAIM)
            add("Edit name" to ItemAction.RENAME)
            add((if (item.isCategory) "Change how many" else "Let several people bring one") to ItemAction.SPOTS)
            if (!item.isCategory) add("Not needed anymore" to ItemAction.NOT_NEEDED)
            add("Remove from the list" to ItemAction.REMOVE)
        }, onMenu)
    }
}

@Composable
private fun BringingRow(item: PotluckItem, board: PotluckBoard, s: GroupSession, me: String?, isHost: Boolean, locked: Boolean,
                        isOpen: Boolean, onAction: (ItemAction) -> Unit) {
    val p = T
    val who = item.claimedBy ?: "Someone"
    val mine = item.claimedById != null && item.claimedById == me
    val parts = mutableListOf(if (mine) "You" else who)
    item.claimedById?.let { if (it == s.createdBy) parts += "Organizer" else if (it in s.coHosts) parts += "Co-organizer" }
    if (item.extra && !isOpen) parts += "Extra"
    board.category(item)?.takeIf { !item.isTbd }?.let { parts += it.name }
    val actions = buildList {
        if (item.isSpot && mine && !locked) add((if (item.isTbd) "Say what you’re bringing" else "Change what you’re bringing") to ItemAction.SAY_WHAT)
        if (mine && !locked) add("Not bringing it" to ItemAction.GIVE_BACK)
        else if (isHost && !mine) add((if (item.isSpot) "Open this spot back up" else "Clear who’s bringing it") to ItemAction.CLEAR)
        if ((isHost && !item.isSpot) || (item.extra && item.addedById == me && !locked)) add("Edit name" to ItemAction.RENAME)
        if (isHost && !item.isSpot) {
            add("Not needed anymore" to ItemAction.NOT_NEEDED)
            add("Remove from the list" to ItemAction.REMOVE)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = if (actions.isEmpty()) 16.dp else 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PersonDot(who, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(board.label(item), style = body(15, FontWeight.SemiBold), color = p.text)
            Text(parts.joinToString(" · "), style = body(13), color = p.muted)
        }
        if (actions.isNotEmpty()) ItemMenu(item.name, actions, onAction)
    }
}

@Composable
private fun ItemMenu(name: String, actions: List<Pair<String, ItemAction>>, onAction: (ItemAction) -> Unit) {
    val p = T
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(40.dp, 44.dp).pressable { open = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MoreHoriz, "Options for $name", tint = p.muted)
        }
        DropdownMenu(open, { open = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem({ Text(label, color = if (action == ItemAction.REMOVE) p.danger else p.text) }, { open = false; onAction(action) })
            }
        }
    }
}

// MARK: Pieces

@Composable
private fun PotluckHeader(s: GroupSession, state: LiveSession.State, creatorName: String, onPeople: () -> Unit) {
    val p = T
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Potluck")
                Text(s.title, style = display(32), color = p.text)
            }
            Spacer(Modifier.width(8.dp))
            val dashed = p.muted.copy(alpha = 0.5f)
            Column(Modifier.drawBehind {
                drawRoundRect(dashed, cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
            }.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("CODE", style = body(10, FontWeight.Bold), color = p.muted)
                Text(JoinCode.display(s.joinCode), style = code(17), color = p.text)
            }
        }
        Card(radius = Radius.card, padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).pressable(onClick = onPeople), verticalAlignment = Alignment.CenterVertically) {
                    if (state.members.isNotEmpty()) {
                        AvatarStack(state.members.map { it.name }, size = 38.dp, ring = p.surface)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (state.members.size == 1) "1 in the potluck" else "${state.members.size} in the potluck",
                            style = body(15, FontWeight.SemiBold), color = p.text)
                        val planners = s.coHosts.mapNotNull { id -> state.members.firstOrNull { it.id == id }?.name }
                        Text("Organized by $creatorName" + if (planners.isEmpty()) "" else ", with ${joinNames(planners)}",
                            style = body(13), color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(p.surfaceHigh)
                    .pressable { PlaceLinks.sharePotluckInvite(context, s) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.IosShare, "Invite friends", tint = p.text, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/** "Chip", "Chip & Sam", "Chip, Sam & Jo". */
internal fun joinNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    else -> names.dropLast(1).joinToString(", ") + " & " + names.last()
}

/** "18d 6h", "5h 20m", "42 min", "Now". */
internal fun potluckCountdown(meet: Instant, nowMs: Long): String {
    val left = (meet.toEpochMilli() - nowMs) / 1000
    return when {
        left <= 0 -> "Now"
        left >= 86_400 -> "${left / 86_400}d ${(left % 86_400) / 3600}h"
        left >= 3600 -> "${left / 3600}h ${(left % 3600) / 60}m"
        else -> "${maxOf(1, left / 60)} min"
    }
}

@Composable
private fun PotluckHero(s: GroupSession, board: PotluckBoard, now: Long) {
    val p = T
    val shape = RoundedCornerShape(Radius.hero)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.ink).border(1.dp, Color.White.copy(alpha = 0.06f), shape).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        s.meetTime?.let { meet ->
            val zone = ZoneId.systemDefault()
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (meet.toEpochMilli() > now) "STARTS IN" else "STARTED", style = body(11, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = p.saffron)
                    Text(potluckCountdown(meet, now), style = display(46, (-2).sp), color = p.onInk, maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(DateTimeFormatter.ofPattern("EEE, MMM d").format(meet.atZone(zone)), style = display(19), color = p.onInk)
                    Text(com.chipmullins.tablewhere.core.MeetTimes.time(meet), style = body(13, FontWeight.Medium), color = p.onInkMuted)
                }
            }
        }
        s.trimmedAddress?.let { address ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Home, null, tint = p.saffron, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(address, style = body(14, FontWeight.Medium), color = p.onInkMuted)
            }
        }
        val line = board.progressLine
        if (line != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text(line, style = body(13, FontWeight.SemiBold), color = p.onInk, modifier = Modifier.weight(1f))
                board.neededLine?.let { Text(it, style = body(13, FontWeight.SemiBold), color = p.onInkMuted) }
            }
            SleekProgressBar(board.progress.toFloat(), height = 8.dp)
        } else {
            // No list: count what people are bringing instead.
            val people = board.bringing.mapNotNull { it.claimedById }.toSet().size
            Text(when (people) {
                0 -> "No list. Everyone brings what they like."
                1 -> "1 person is bringing something"
                else -> "$people people are bringing something"
            }, style = body(13, FontWeight.SemiBold), color = p.onInk)
        }
    }
}

@Composable
private fun PlannersCard(hasOthers: Boolean, onClick: () -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(p.surface).border(1.dp, p.hairline, RoundedCornerShape(Radius.card))
        .pressable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(p.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Groups, null, tint = p.accentText, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Want a co-organizer?", style = body(15, FontWeight.SemiBold), color = p.text)
            Text(if (hasOthers) "Make up to ${GroupSession.MAX_CO_HOSTS} people co-organizers. They can change the list, time, and address."
                else "Once friends join, make up to ${GroupSession.MAX_CO_HOSTS} of them co-organizers to help with the list.",
                style = body(13), color = p.muted)
        }
    }
}

@Composable
private fun ListCard(content: @Composable () -> Unit) {
    val p = T
    val shape = RoundedCornerShape(Radius.card)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.hairline, shape).padding(vertical = 4.dp)) { content() }
}

@Composable
private fun Divider(start: androidx.compose.ui.unit.Dp = 16.dp) {
    Box(Modifier.padding(start = start).fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(T.hairline))
}

@Composable
private fun NoteRow(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String) {
    val p = T
    Card(padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, tint = p.muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)) }
            Text(text, style = body(14, FontWeight.Medium), color = p.muted)
        }
    }
}

@Composable
private fun DashedButton(text: String, onClick: () -> Unit) {
    val p = T
    val dashed = p.muted.copy(alpha = 0.35f)
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).drawBehind {
        drawRoundRect(dashed, cornerRadius = CornerRadius(16.dp.toPx()),
            style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))))
    }.clip(RoundedCornerShape(16.dp)).pressable(onClick = onClick), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Add, null, tint = p.accentText, modifier = Modifier.size(18.dp))
        Text(" $text", style = body(15, FontWeight.Bold), color = p.accentText)
    }
}

/** One text prompt: take a spot, change your spot, rename, not needed (with a reason), or add to the list (with ×N). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptDialog(prompt: Prompt, board: PotluckBoard, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    val p = T
    val start = when (prompt) {
        is Prompt.EditSpot -> if (prompt.spot.isTbd) "" else prompt.spot.name
        is Prompt.Rename -> prompt.item.name
        else -> ""
    }
    var text by remember { mutableStateOf(start) }
    var spots by remember { mutableStateOf(1) }
    val (title, placeholder, button, help) = when (prompt) {
        is Prompt.TakeSpot -> listOf(prompt.category.name, "Like “Brownies” (optional)", "Claim",
            "${PotluckBoard.claimPrompt(prompt.category.name)} ${board.spots(prompt.category).size} of ${prompt.category.spots ?: 1} claimed.\n\n" +
                "Not sure yet? Leave it blank. It shows as TBD and you can say later.")
        is Prompt.EditSpot -> listOf("What are you bringing?", "Like “Brownies” (optional)", "Save", "Leave it blank to show it as TBD.")
        is Prompt.Rename -> listOf("Edit name", "Name", "Save", "")
        is Prompt.NotNeeded -> listOf("Not needed anymore?", "Why? Optional, like “Rob has a cooler”", "Mark not needed",
            prompt.item.claimedBy?.let { "$it will hear they don’t need to bring it." } ?: "It moves to Not needed anymore. You can put it back.")
        Prompt.AddToList -> listOf("Add to what’s needed", "Like “Cranberry sauce” or “Desserts”", "Add", "Everyone in the potluck can claim it.")
    }
    val limit = if (prompt is Prompt.NotNeeded) PotluckItem.MAX_REASON_LENGTH else PotluckItem.MAX_NAME_LENGTH
    val required = prompt is Prompt.Rename || prompt is Prompt.AddToList
    val dup = if (prompt is Prompt.AddToList) board.duplicate(text) else null
    AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it.take(limit) }, singleLine = true, placeholder = { Text(placeholder, color = p.muted) },
                    shape = RoundedCornerShape(Radius.button), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.saffron,
                        unfocusedBorderColor = p.hairline, cursorColor = p.accentText, focusedTextColor = p.text, unfocusedTextColor = p.text))
                if (prompt is Prompt.AddToList) {
                    Text("How many people bring one?", style = body(13, FontWeight.SemiBold), color = p.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3, 4, 5, 6).forEach { n ->
                            com.chipmullins.tablewhere.ui.components.Chip("×$n", spots == n) { spots = n }
                        }
                    }
                    dup?.let { Text(it.claimedBy?.let { who -> "$who is already bringing ${dup.name}." } ?: "${dup.name} is already on the list.",
                        style = body(13), color = p.accentText) }
                }
                if (help.isNotEmpty()) Text(help, style = body(13), color = p.muted)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        confirmButton = { TextButton({ onSave(text, spots) }, enabled = !required || text.isNotBlank()) { Text(button, color = p.accentText) } })
}
