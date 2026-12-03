package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupFilters
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupRsvp
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.GroupStatus
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.group.LiveSession
import com.chipmullins.tablewhere.push.LeaveBy
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.spin.SpinReveal
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** The live plan (GroupLobbyView.swift): voting, picks, the result, On my way, RSVPs, owner actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LobbyScreen(model: AppViewModel, nav: Navigator, sessionId: String) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live = remember(sessionId) { LiveSession(sessionId) }
    val state by live.state.collectAsState()
    val myName by model.prefs.displayName.state.collectAsState()
    var nameDraft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var reveal by remember { mutableStateOf<Pair<List<String>, String>?>(null) }
    var lastStatus by remember { mutableStateOf<GroupStatus?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val autoOnMyWay = model.pendingOnMyWay == sessionId

    LaunchedEffect(sessionId) { live.start() }
    DisposableEffect(sessionId) { onDispose { live.stop() } }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    // Joins with your name (so you get pushes); re-shares your blacklist.
    LaunchedEffect(state.isLoaded, myName) {
        if (state.isLoaded && state.session != null && myName != null) runCatching { GroupService.joinIfNeeded(sessionId) }
    }
    // A spin that just landed plays the wheel for everyone watching.
    LaunchedEffect(state.session?.status, state.session?.winnerId) {
        val s = state.session ?: return@LaunchedEffect
        if (lastStatus == GroupStatus.OPEN && s.status == GroupStatus.DECIDED && s.mode == GroupMode.SPIN) {
            s.winner?.let { w -> reveal = s.options.map { it.name }.shuffled() to w.name }
        }
        lastStatus = s.status
    }
    // Leave-by reminder with live traffic, once the plan is decided with a time.
    LaunchedEffect(state.session?.winnerId, state.session?.meetTime) {
        val s = state.session ?: return@LaunchedEffect
        val w = s.winner ?: return@LaunchedEffect
        val meet = s.meetTime ?: return@LaunchedEffect
        if (s.status != GroupStatus.DECIDED || meet.isBefore(Instant.now())) return@LaunchedEffect
        val from = model.location.current() ?: return@LaunchedEffect
        LeaveBy.schedule(context, sessionId, w, meet, from)
    }

    fun act(block: suspend () -> Unit) = scope.launch { error = null; try { block() } catch (e: Exception) { error = GroupService.message(e) } }

    Box(Modifier.fillMaxSize().background(p.night)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 24.dp).padding(top = 8.dp, bottom = TabBarClearance + 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val s = state.session
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
                Spacer(Modifier.weight(1f))
                if (s != null) {
                    RoundIconButton("Invite friends", Icons.Rounded.PersonAdd) { PlaceLinks.shareInvite(context, s.id, s.title, s.joinCode) }
                    Box {
                        RoundIconButton("Group options", Icons.Rounded.MoreVert) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            if (state.isOwner) {
                                if (s.status == GroupStatus.DECIDED && s.mode != GroupMode.PLAN) DropdownMenuItem({ Text("Reopen voting") }, { menu = false; act { GroupService.reopen(s) } })
                                DropdownMenuItem({ Text("End for everyone") }, { menu = false; confirm = Confirm.END })
                            } else DropdownMenuItem({ Text("Leave group") }, { menu = false; confirm = Confirm.LEAVE })
                        }
                    }
                }
            }
            when {
                !state.isLoaded -> Text("Loading…", style = body(15), color = p.muted)
                state.isGone -> EmptyState("This group plan has ended", "The person who started it ended it, or it no longer exists.",
                    primary = "Back to Group" to { model.prefs.forgetSession(sessionId); nav.pop() })
                s == null -> EmptyState("Can’t reach this group", state.error ?: "Something went wrong", primary = "Try again" to { scope.launch { live.retry() } })
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(when (s.mode) { GroupMode.VOTE -> "LIVE VOTE"; GroupMode.SPIN -> if (s.isSurprise) "SURPRISE US" else "GROUP SPIN"; GroupMode.PLAN -> "THE PLAN" },
                            style = body(12, FontWeight.Bold), color = p.accentText)
                        Text(s.title, style = display(30), color = p.text)
                        Text("${if (s.mode == GroupMode.PLAN) "Planned" else "Started"} by ${s.createdByName} · code ${JoinCode.display(s.joinCode)}", style = body(13), color = p.muted)
                    }
                    if (myName.isNullOrBlank()) Card {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("What should friends call you?", style = body(15, FontWeight.Bold), color = p.text)
                            SleekField(nameDraft, { nameDraft = it.take(30) }, "Your name", icon = null)
                            SleekButton("Continue", height = 48.dp, enabled = nameDraft.isNotBlank()) { model.prefs.displayName.value = nameDraft.trim() }
                        }
                    }
                    if (s.status == GroupStatus.OPEN) OpenPlan(model, s, state, now, onAdd = { picking = true },
                        onVote = { id -> act { if (state.myVote == id) GroupService.removeVote(sessionId) else GroupService.vote(sessionId, id, myName ?: "Someone") } },
                        onRemove = { id -> confirm = Confirm.Remove(id) },
                        onDecide = { confirm = if (s.mode == GroupMode.VOTE) Confirm.LOCK else Confirm.SPIN },
                        onFilters = { f -> act { GroupService.setGroupFilters(sessionId, f) } },
                        onExpected = { n -> act { GroupService.setExpectedCount(sessionId, n) } })
                    else DecidedPlan(model, s, state, autoOnMyWay, onChangeTime = if (state.isOwner) ({ pickingTime = true }) else null,
                        onChangePlace = { picking = true },
                        onRsvp = { going, guests -> act { GroupService.rsvp(sessionId, going, guests, myName ?: "Someone") } })
                    if (s.meetTime == null || state.isOwner) {
                        if (s.status == GroupStatus.OPEN || state.isOwner) SleekRow(Icons.Rounded.Event,
                            s.meetTime?.let { "Meet ${MeetTimes.phrase(it)}" } ?: "Set a time",
                            subtitle = if (state.isOwner) "Change the time" else null, showsChevron = state.isOwner,
                            onClick = if (state.isOwner) ({ pickingTime = true }) else null)
                    }
                    error?.let { Text(it, style = body(14), color = p.danger) }
                }
            }
        }
        reveal?.let { (names, winner) -> SpinReveal(names, winner) { reveal = null } }
    }
    LaunchedEffect(autoOnMyWay) { if (autoOnMyWay) { delay(1500); model.pendingOnMyWay = null } }

    val s = state.session
    if (picking && s != null) {
        val taken = s.options.filter { s.mode != GroupMode.PLAN && it.id != s.pickOf(GroupService.currentUserId ?: "")?.id }.map { it.id }.toSet()
        GroupPlacePicker(model, if (s.mode == GroupMode.PLAN) "Change the place" else if (s.pickOf(GroupService.currentUserId ?: "") != null) "Change your pick" else "Add your pick",
            s.area, s.groupFilters, taken, onPick = { place ->
                picking = false
                act {
                    if (s.mode == GroupMode.PLAN) GroupService.changePlanPlace(sessionId, place, myName ?: s.createdByName)
                    else GroupService.addOption(sessionId, GroupOption(place, myName ?: "Someone"))
                }
            }, onDismiss = { picking = false })
    }
    if (pickingTime && s != null) MeetTimePicker(s.meetTime, { t -> if (t != null) act { GroupService.setMeetTime(sessionId, t) } }, { pickingTime = false }, allowClear = false)

    confirm?.let { c ->
        val (title, text, button) = when (c) {
            Confirm.END -> Triple("End this group plan?", "Votes and the join code are deleted, and everyone’s told it has ended.", "End group for everyone")
            Confirm.LEAVE -> Triple("Leave this group plan?", "You won’t get updates. You can join again with the link.", "Leave group")
            Confirm.LOCK -> Triple("Lock it in?", lockText(state), "Lock it in")
            Confirm.SPIN -> Triple("Spin now?", spinText(state), "Spin it")
            is Confirm.Remove -> Triple("Remove ${s?.options?.firstOrNull { it.id == c.id }?.name ?: "this place"}?",
                "Its votes are cleared, and whoever added it can add a different place.", "Remove")
        }
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(title) }, text = { Text(text) }, containerColor = p.surface,
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
            confirmButton = { TextButton({
                confirm = null
                val session = s ?: return@TextButton
                act {
                    when (c) {
                        Confirm.END -> { GroupService.endSession(session); nav.pop() }
                        Confirm.LEAVE -> { GroupService.leaveSession(sessionId); nav.pop() }
                        Confirm.LOCK -> GroupService.decide(session, state.votes, state.ruledOutIds)
                        Confirm.SPIN -> {
                            // Hold "It's decided!" while the wheel plays, then share it.
                            val winner = GroupService.decide(session, state.votes, state.ruledOutIds, announce = false)
                            delay(3_500)
                            if (winner != null) GroupService.announce(sessionId)
                        }
                        is Confirm.Remove -> GroupService.removeOption(c.id, session)
                    }
                }
            }) { Text(button, color = if (c == Confirm.END || c == Confirm.LEAVE) p.danger else p.accentText) } })
    }
}

private sealed interface Confirm {
    data object END : Confirm
    data object LEAVE : Confirm
    data object LOCK : Confirm
    data object SPIN : Confirm
    data class Remove(val id: String) : Confirm
}

private fun lockText(state: LiveSession.State): String {
    val waiting = state.waitingNames
    return when {
        state.tally.totalVotes == 0 -> "Nobody has voted yet. The app will pick at random from all ${state.session?.options?.size ?: 0} places."
        waiting.isNotEmpty() -> "Waiting on ${waiting.take(3).joinToString(", ")}${if (waiting.size > 3) " + ${waiting.size - 3} more" else ""}. Lock it in anyway?"
        state.tally.isTie -> "If it ends in a tie, the app picks fairly between the tied places."
        else -> "Everyone has voted."
    }
}

private fun spinText(state: LiveSession.State): String {
    val waiting = state.waitingOnPicks.map { it.name }
    return if (waiting.isNotEmpty()) "Waiting on picks from ${waiting.joinToString(", ")}. Spin anyway?" else "Everyone’s pick is in. Ready to spin!"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenPlan(model: AppViewModel, s: GroupSession, state: LiveSession.State, now: Long, onAdd: () -> Unit, onVote: (String) -> Unit,
                     onRemove: (String) -> Unit, onDecide: () -> Unit, onFilters: (GroupFilters) -> Unit, onExpected: (Int?) -> Unit) {
    val p = T
    val me = GroupService.currentUserId ?: ""
    val tally = state.tally
    val ruledOut = state.ruledOutIds
    val leader = s.eligibleLeader(state.votes, ruledOut)
    val closesIn = s.closesAt?.let { (it.toEpochMilli() - now) / 1000 }

    if (s.mode == GroupMode.VOTE) {
        Text(when {
            s.isTimeUp() -> if (state.isOwner) "Time’s up! Lock it in to see what won." else "Time’s up! ${s.createdByName} will lock it in."
            state.myVote == null -> "Tap a place to cast your vote"
            else -> "Tap another place to change your vote"
        }, style = body(15, FontWeight.SemiBold), color = p.text)
        if (closesIn != null && closesIn > 0) Text("Closes in ${closesIn / 60}:${"%02d".format(closesIn % 60)}", style = body(13, FontWeight.Bold), color = p.accentText)
        s.options.forEach { o ->
            VoteRow(o, tally.count(o.id), tally.totalVotes, leader == o.id && tally.totalVotes > 0, state.myVote == o.id,
                state.ruledOutReason(o.id) ?: if (o.id in ruledOut) "Someone in the group blacklisted it" else null,
                canRemove = state.isOwner && s.options.size > 1, enabled = s.acceptsChanges(), onVote = { onVote(o.id) }, onRemove = { onRemove(o.id) },
                voters = tally.votersByOption[o.id] ?: emptyList())
        }
        if (state.everythingRuledOut) Text("Every place here is ruled out (a blacklist or the group’s filters), so they’re all back in.", style = body(13), color = p.muted)
        val waiting = state.waitingNames
        Text(if (waiting.isEmpty()) "Everyone has voted" else "Waiting on ${waiting.take(3).joinToString(", ")}${if (waiting.size > 3) " + ${waiting.size - 3} more" else ""}",
            style = body(13), color = p.muted)
    } else {
        // Spin: everyone's picks (or Surprise us: places nearby).
        Text(if (s.isSurprise) "The wheel" else "${state.picksIn} of ${state.headcount ?: maxOf(state.members.size, 1)} picks in", style = body(15, FontWeight.SemiBold), color = p.text)
        s.options.forEach { o ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).background(p.surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                InitialTile(o.name, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(o.name, style = body(15, FontWeight.Bold), color = if (o.id in ruledOut) p.muted else p.text, maxLines = 1)
                    Text(state.ruledOutReason(o.id) ?: if (o.id in ruledOut) "Someone in the group blacklisted it" else if (s.isSurprise) o.category else "${o.addedBy}’s pick",
                        style = body(12), color = p.muted)
                }
                if (state.isOwner && !s.isSurprise && s.options.size > 1) Text("Remove", style = body(13, FontWeight.SemiBold), color = p.muted,
                    modifier = Modifier.clickable { onRemove(o.id) }.padding(6.dp))
            }
        }
        val waiting = state.waitingOnPicks.map { if (it.id == me) "you" else it.name }
        if (waiting.isNotEmpty()) Text("Waiting on picks from ${waiting.joinToString(", ")}", style = body(13), color = p.muted)
        else if (!s.isSurprise) Text("Everyone’s pick is in. Ready to spin!", style = body(13, FontWeight.SemiBold), color = p.accentText)
        if (s.notJoinedYet(state.members.size) > 0) Text("${plural(s.notJoinedYet(state.members.size), "person")} hasn’t opened the link yet", style = body(13), color = p.muted)
    }

    if (s.canAdd(me)) SleekRow(Icons.Rounded.Add, when {
        s.mode == GroupMode.VOTE && state.isOwner -> "Add another place"
        s.mode == GroupMode.VOTE -> "Suggest a place (one each)"
        s.pickOf(me) != null -> "Change my pick"
        else -> "Add your pick to the wheel"
    }, onClick = onAdd)
    else if (s.mode == GroupMode.SPIN && !s.isSurprise && s.pickOf(me) != null && s.acceptsChanges()) SleekRow(Icons.Rounded.Add, "Change my pick", onClick = onAdd)
    else if (s.options.size >= GroupSession.MAX_OPTIONS) Text("Full (12 places)", style = body(13), color = p.muted)

    s.groupFilters?.summary?.let { Text(it, style = body(13), color = p.muted) }
    if (state.isOwner) {
        if (s.mode == GroupMode.VOTE || !s.isSurprise) Card {
            Column {
                SectionLabel("Group filters")
                val f = s.groupFilters ?: GroupFilters()
                ToggleRow("No fast food", f.noFastFood) { onFilters(f.copy(noFastFood = it)) }
                ToggleRow("No coffee & sweets", f.noCoffeeSweets) { onFilters(f.copy(noCoffeeSweets = it)) }
                SectionLabel("How many are eating?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Not sure", s.expectedCount == null) { onExpected(null) }
                    (2..8).forEach { n -> Chip("$n", s.expectedCount == n) { onExpected(n) } }
                }
            }
        }
        SleekButton(if (s.mode == GroupMode.VOTE) "Lock it in" else "Spin it", kind = SleekKind.SAFFRON, icon = Icons.Rounded.AutoAwesome,
            enabled = s.options.isNotEmpty(), onClick = onDecide)
    } else Text(if (s.mode == GroupMode.VOTE) "${s.createdByName} locks it in when everyone’s voted." else "We’ll let you know when the wheel spins.",
        style = body(13), color = p.muted)
}

@Composable
private fun DecidedPlan(model: AppViewModel, s: GroupSession, state: LiveSession.State, autoOnMyWay: Boolean, onChangeTime: (() -> Unit)?,
                        onChangePlace: () -> Unit, onRsvp: (Boolean, Int) -> Unit) {
    val p = T
    val context = LocalContext.current
    WinnerCard(s, state, onChangeTime)
    OnMyWayCard(s.id, s, state, autoOnMyWay)
    state.arrivalLine?.let { Text(it, style = body(13), color = p.muted) }
    if (s.hasRsvp) Card {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.rsvpCount.summary, style = body(15, FontWeight.Bold), color = p.text)
            s.rsvpBy?.let { Text(if (s.rsvpOpen()) "Reply by ${MeetTimes.label(it)}" else "Replies are closed", style = body(13), color = p.muted) }
            if (!state.isOwner && s.rsvpOpen()) {
                val mine = state.myRsvp
                var guests by remember(mine?.guests) { mutableStateOf(mine?.guests ?: 0) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SleekButton("I’m in", Modifier.weight(1f), kind = if (mine?.going == true) SleekKind.SAFFRON else SleekKind.PLAIN, height = 48.dp) { onRsvp(true, guests) }
                    SleekButton("Can’t make it", Modifier.weight(1f), kind = if (mine?.going == false) SleekKind.INK else SleekKind.PLAIN, height = 48.dp) { onRsvp(false, 0) }
                }
                if (mine?.going == true) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Bringing", style = body(14), color = p.text)
                    (0..GroupRsvp.MAX_GUESTS).forEach { g -> Chip(if (g == 0) "Just me" else "+$g", guests == g) { guests = g; onRsvp(true, g) } }
                }
            }
            if (state.noRsvpYet.isNotEmpty()) Text("No reply yet: ${state.noRsvpYet.joinToString(", ")}", style = body(13), color = p.muted)
        }
    }
    s.winner?.let { w ->
        s.meetTime?.let { meet -> SleekRow(Icons.Rounded.EventAvailable, "Add to calendar", subtitle = MeetTimes.label(meet)) {
            PlaceLinks.addToCalendar(context, s.title, w.place, meet, s.trimmedNote)
        } }
        SleekRow(Icons.Rounded.Send, "Send everyone the plan", subtitle = "Share the link in the group chat") {
            PlaceLinks.shareInvite(context, s.id, s.title, s.joinCode)
        }
    }
    if (state.isOwner && s.mode == GroupMode.PLAN) SleekRow(Icons.Rounded.Add, "Change the place", onClick = onChangePlace)
    Text(when (s.mode) { GroupMode.PLAN -> "Planned by ${s.createdByName}"; GroupMode.SPIN -> "Spun by ${s.createdByName}"; else -> "Locked in by ${s.createdByName}" },
        style = body(13), color = p.muted)
}

