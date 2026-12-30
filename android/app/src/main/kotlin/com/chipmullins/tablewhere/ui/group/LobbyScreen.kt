package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.chipmullins.tablewhere.ui.components.AvatarStack
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.code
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
import com.chipmullins.tablewhere.core.PickReasons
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
    var nameDraft by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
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
    // The leave-by reminder (live traffic) is set by LeaveByCard, once the plan is decided with a time.

    fun act(block: suspend () -> Unit) = scope.launch {
        error = null
        try { block() } catch (e: Exception) {
            // Logcat (filter "TablewhereGroup") shows what Firebase refused and why.
            android.util.Log.w("TablewhereGroup", "plan action failed in $sessionId", e)
            error = GroupService.message(e)
        }
    }

    // A potluck has its own screen (PotluckView.swift).
    state.session?.takeIf { it.isPotluck }?.let { potluck ->
        PotluckScreen(model, nav, live, state, potluck)
        return
    }
    // So does an order (OrderView.swift).
    state.session?.takeIf { it.isOrder }?.let { order ->
        OrderScreen(model, nav, state, order)
        return
    }

    Box(Modifier.fillMaxSize().background(p.night)) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = TabBarClearance + 110.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val s = state.session
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton("Back to Group", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }
                Spacer(Modifier.weight(1f))
                if (s != null) {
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
                    LobbyHeader(s, state)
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
                        onFilters = { f -> act { GroupService.setGroupFilters(sessionId, f, state.session?.area) } },
                        onExpected = { n -> act { GroupService.setExpectedCount(sessionId, n) } })
                    else DecidedPlan(model, s, state, autoOnMyWay, onCustomTime = { pickingTime = true },
                        onSetTime = { t -> act { GroupService.setMeetTime(sessionId, t) } },
                        onSaveNote = { n -> act { GroupService.setNote(sessionId, n) } },
                        onChangePlace = { picking = true },
                        onRsvp = { going, guests -> act { GroupService.rsvp(sessionId, going, guests, myName ?: "Someone") } })
                    if (s.status == GroupStatus.OPEN && (s.meetTime == null || state.isOwner)) {
                        SleekRow(Icons.Rounded.Event,
                            s.meetTime?.let { "Meet ${MeetTimes.phrase(it)}" } ?: "Set a time",
                            subtitle = if (state.isOwner) "Change the time" else null, showsChevron = state.isOwner,
                            onClick = if (state.isOwner) ({ pickingTime = true }) else null)
                    }
                    error?.let { Text(it, style = body(14), color = p.danger) }
                }
            }
        }
        // "Send everyone the plan" stays above the tab bar, like iOS.
        // It steps aside for the keyboard, so the note has room.
        state.session?.takeIf { it.status == GroupStatus.DECIDED && it.winner != null && !WindowInsets.isImeVisible }?.let { ds ->
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(p.night.copy(alpha = 0f), p.night, p.night)))
                .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = TabBarClearance + 4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SleekButton("Send everyone the plan", Modifier.weight(1f), kind = SleekKind.SAFFRON, height = 56.dp, icon = Icons.Rounded.Send) {
                        PlaceLinks.sharePlan(context, ds)
                    }
                    // The same news as a picture, for group chats and stories.
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(20.dp)).background(p.surfaceHigh).pressable {
                        ds.winner?.let { w ->
                            com.chipmullins.tablewhere.util.ShareCard.start(context, w.place,
                                com.chipmullins.tablewhere.util.ShareCard.Kind.Group(ds.meetTime, ds.trimmedNote))
                        }
                    }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Image, "Share as image", tint = p.text, modifier = Modifier.size(22.dp))
                    }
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
            s.area, s.groupFilters, taken,
            maxMiles = s.groupFilters?.maxMiles?.takeIf { s.mode != GroupMode.PLAN && s.limitsDistance(GroupService.currentUserId ?: "") },
            pickTitle = when {
                s.mode == GroupMode.PLAN -> "Move the plan here"
                // Your one pick is in, so this swaps it (a vote's organizer just adds more).
                s.pickOf(GroupService.currentUserId ?: "") != null &&
                    !(s.mode == GroupMode.VOTE && s.isOwnedBy(GroupService.currentUserId ?: "")) -> "Make this my pick"
                s.mode == GroupMode.SPIN -> "Add as my pick"
                else -> "Suggest this place"
            },
            onPick = { place ->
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
                            // Shared once the wheel lands, even if you leave the plan first.
                            if (winner != null) GroupService.appScope.launch {
                                delay(3_500)
                                runCatching { GroupService.announce(sessionId) }
                            }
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
                ToggleRow("Local spots only", f.localOnly) { onFilters(f.copy(localOnly = it)) }
                ToggleRow("No coffee & sweets", f.noCoffeeSweets) { onFilters(f.copy(noCoffeeSweets = it)) }
                ToggleRow("Show bars", f.allowBars, "Bars are hidden unless this is on.") { onFilters(f.copy(allowBars = it)) }
                if (s.area != null) {
                    SectionLabel("Keep picks within")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("No limit", f.maxMiles == null) { onFilters(f.copy(maxMiles = null)) }
                        GroupFilters.DISTANCE_CHOICES.forEach { m -> Chip("$m mi", f.maxMiles == m) { onFilters(f.copy(maxMiles = m)) } }
                    }
                }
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
private fun DecidedPlan(model: AppViewModel, s: GroupSession, state: LiveSession.State, autoOnMyWay: Boolean,
                        onCustomTime: () -> Unit, onSetTime: (Instant) -> Unit, onSaveNote: (String) -> Unit,
                        onChangePlace: () -> Unit, onRsvp: (Boolean, Int) -> Unit) {
    val p = T
    val context = LocalContext.current
    val w = s.winner ?: return
    val how = when (s.mode) {
        GroupMode.VOTE -> "${state.tally.count(w.id)} of ${plural(state.tally.totalVotes, "vote")}"
        GroupMode.SPIN -> "Picked by the spin"
        else -> "Picked by ${s.createdByName}"
    }
    // Why it was picked ("3 of 4 votes", "Sam’s pick"), as pills. How it was decided
    // only stays in the line under the name when there are no pills saying so.
    val reasons = PickReasons.group(s, w, state.tally.count(w.id), state.tally.totalVotes)
    WinnerCard(s, state,
        if (reasons.isEmpty()) s.meetTime?.let { "Meet ${MeetTimes.phrase(it)} · $how" } ?: "$how · ${w.category}"
        else s.meetTime?.let { "Meet ${MeetTimes.phrase(it)} · ${w.category}" } ?: w.category,
        reasons)
    OnMyWayCard(s.id, s, state, autoOnMyWay)
    state.arrivalLine?.let { Text(it, style = body(13), color = p.muted) }
    DirectionsRow(w)

    if (s.mode == GroupMode.PLAN) {
        if (state.isOwner) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlanButton(s.meetTime?.let { MeetTimes.label(it) } ?: "Set a time", Icons.Rounded.Schedule, Modifier.weight(1f), onCustomTime)
            PlanButton("Change place", Icons.Rounded.SwapHoriz, Modifier.weight(1f), onChangePlace)
        }
    } else MeetAtSection(s, state.isOwner, onSetTime, onCustomTime)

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

    s.meetTime?.takeIf { it.isAfter(Instant.now().minusSeconds(15 * 60)) }?.let { meet ->
        var added by remember(s.id, meet) { mutableStateOf(false) }
        val shape = RoundedCornerShape(Radius.button)
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(p.surface).border(1.dp, p.hairline, shape)
            .pressable { PlaceLinks.addToCalendar(context, s.title, w.place, meet, s.trimmedNote); added = true },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(if (added) Icons.Rounded.CheckCircle else Icons.Rounded.EventAvailable, null, tint = if (added) p.muted else p.text, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(if (added) "Added to your calendar" else "Add to calendar", style = body(16, FontWeight.SemiBold), color = if (added) p.muted else p.text)
        }
        // "Leave by 6:38 PM · 17 min drive", and the reminder.
        if (meet.isAfter(Instant.now())) LeaveByCard(model, s.id, w, meet)
    }

    if (state.isOwner) NoteSection(s, onSaveNote)

    if (s.mode == GroupMode.VOTE) {
        val voted = state.votes.map { it.voterId }.toSet()
        VoteBreakdown(s.options, state.tally, s.winnerId, state.members.filter { it.id !in voted }.map { it.name })
    }
}

/** "MEET AT": the next five quarter hours and Custom… for the creator; the time for everyone else. */
@Composable
private fun MeetAtSection(s: GroupSession, isOwner: Boolean, onSetTime: (Instant) -> Unit, onCustom: () -> Unit) {
    val p = T
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(if (isOwner) "Meet at" else "Meeting time")
        if (isOwner) {
            val slots = remember(s.meetTime) { MeetTimes.slots() }
            fun isSlot(t: Instant) = s.meetTime?.let { kotlin.math.abs(it.epochSecond - t.epochSecond) < 60 } ?: false
            val isCustom = s.meetTime != null && slots.none(::isSlot)
            // Five slots and Custom…, three to a row.
            val count = slots.size + 1
            (0 until count).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { i ->
                        if (i < slots.size) {
                            val slot = slots[i]
                            MeetButton(MeetTimes.time(slot), null, isSlot(slot), Modifier.weight(1f)) { onSetTime(slot) }
                        } else {
                            MeetButton(if (isCustom) MeetTimes.label(s.meetTime!!) else "Custom…", Icons.Rounded.Schedule, isCustom,
                                Modifier.weight(1f), onCustom)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            Text(s.meetTime?.let { MeetTimes.label(it) } ?: "${s.createdByName} hasn’t set a time yet", style = display(22), color = p.text)
        }
    }
}

@Composable
private fun MeetButton(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = T
    Row(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.small)).background(if (on) p.text else p.surface).pressable(onClick = onClick)
        .padding(horizontal = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = if (on) p.night else p.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
        Text(title, style = body(14, FontWeight.Bold), color = if (on) p.night else p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PlanButton(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val p = T
    Row(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.small)).background(p.surface).pressable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = p.accentText, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(title, style = body(14, FontWeight.Bold), color = p.accentText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "NOTE FOR THE GROUP": the creator's note, saved with Save or Done. */
@Composable
private fun NoteSection(s: GroupSession, onSave: (String) -> Unit) {
    val p = T
    val focus = LocalFocusManager.current
    var draft by rememberSaveable(s.id) { mutableStateOf(s.trimmedNote ?: "") }
    val dirty = draft.trim() != (s.trimmedNote ?: "")
    fun save() { focus.clearFocus(); onSave(draft) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Note for the group")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(Radius.small)).background(p.surface).padding(horizontal = 14.dp, vertical = 13.dp)) {
                if (draft.isEmpty()) Text("Optional, like “Bring a gift!”", style = body(15, FontWeight.Medium), color = p.muted.copy(alpha = 0.6f))
                BasicTextField(draft, { draft = it.take(GroupSession.MAX_NOTE_LENGTH) }, Modifier.fillMaxWidth(),
                    textStyle = body(15, FontWeight.Medium).copy(color = p.text), cursorBrush = SolidColor(p.saffron), maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
            }
            if (dirty) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.small)).background(p.saffron).pressable { save() }
                .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("Save", style = body(14, FontWeight.Bold), color = p.onSaffron)
            }
        }
        Text("Everyone sees it with the plan. ${draft.length}/${GroupSession.MAX_NOTE_LENGTH}", style = body(12), color = p.muted)
    }
}

/**
 * The top of the plan (GroupLobbyView header): "DECIDED", the title, and the
 * dashed CODE box; then who's in, with everyone's avatars and an invite button.
 */
@Composable
private fun LobbyHeader(s: GroupSession, state: LiveSession.State) {
    val p = T
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel(when {
                    s.mode == GroupMode.PLAN -> "The plan"
                    s.status == GroupStatus.DECIDED -> "Decided"
                    s.mode == GroupMode.VOTE -> "Live vote"
                    s.isSurprise -> "Surprise us"
                    else -> "Group spin"
                })
                Text(s.title, style = display(32), color = p.text)
                if (s.status == GroupStatus.OPEN) s.meetTime?.let {
                    Text(MeetTimes.label(it), style = body(15, FontWeight.SemiBold), color = p.accentText)
                }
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
                if (state.members.isNotEmpty()) {
                    AvatarStack(state.members.map { it.name }, size = 38.dp, ring = p.surface)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val joined = state.members.size
                    Text(state.headcount?.let { "$joined of $it in the group" } ?: "$joined in the group",
                        style = body(15, FontWeight.SemiBold), color = p.text)
                    Text(statusLine(s, state), style = body(13), color = p.muted, maxLines = 2)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(p.surfaceHigh)
                    .pressable { PlaceLinks.shareInvite(context, s.id, s.title, s.joinCode) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.IosShare, "Invite friends", tint = p.text, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private fun statusLine(s: GroupSession, state: LiveSession.State): String = when {
    s.status == GroupStatus.DECIDED -> when (s.mode) {
        GroupMode.SPIN -> "Spun by ${s.createdByName}"
        GroupMode.PLAN -> "Planned by ${s.createdByName}"
        GroupMode.ORDER -> "Ordered by ${s.createdByName}"
        else -> "Locked in by ${s.createdByName}"
    }
    s.mode == GroupMode.VOTE -> state.waitingNames.let { w ->
        if (w.isEmpty()) "Everyone has voted" else "${state.votedCount} voted · waiting on ${w.take(2).joinToString(", ")}${if (w.size > 2) " + ${w.size - 2}" else ""}"
    }
    s.isSurprise -> "Started by ${s.createdByName}"
    else -> "${state.picksIn} of ${state.headcount ?: maxOf(state.members.size, 1)} picks in"
}
