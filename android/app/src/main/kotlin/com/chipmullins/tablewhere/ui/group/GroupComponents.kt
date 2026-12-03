package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.core.GroupEta
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.group.LiveSession
import com.chipmullins.tablewhere.push.OnMyWay
import com.chipmullins.tablewhere.ui.components.AvatarStack
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.PersonDot
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekProgressBar
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.util.PlaceLinks
import com.chipmullins.tablewhere.util.VisitFollowUp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * The decided plan (GroupComponents.swift WinnerCard): a dark hero with the
 * meet time, an avatar stack, "2/4 here", and a countdown. Directions is
 * the primary action; Call and Website are icon buttons.
 */
@Composable
fun WinnerCard(session: GroupSession, state: LiveSession.State, onChangeTime: (() -> Unit)?) {
    val p = T
    val context = LocalContext.current
    val w = session.winner ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val eyebrow = when {
        session.mode == GroupMode.PLAN -> "THE PLAN"
        session.mode == GroupMode.SPIN -> "THE WHEEL PICKED"
        else -> "THE GROUP PICKED"
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(p.ink).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(eyebrow, style = body(12, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = p.saffron)
        Text(w.name, style = display(32, (-0.8).sp), color = p.onInk, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(w.category, w.address).joinToString(" · "), style = body(14), color = p.onInkMuted, maxLines = 2)
        session.meetTime?.let { meet ->
            val left = (meet.toEpochMilli() - now) / 1000
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (left > 0) "MEET IN" else "MEET TIME", style = body(11, FontWeight.Bold).copy(letterSpacing = 1.4.sp), color = p.onInkMuted)
                    Text(if (left in 1..(6 * 3600)) countdown(left) else if (left > 0) MeetTimes.label(meet) else "It’s meet time",
                        style = display(26), color = p.onInk)
                    if (left in 1..(6 * 3600)) Text(MeetTimes.label(meet), style = body(13), color = p.onInkMuted)
                }
                val names = state.comingMembers.map { it.name }
                if (names.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
                    AvatarStack(names, size = 34.dp, ring = p.ink)
                    if (state.etas.isNotEmpty()) Text("${state.arrivedCount}/${state.expectedAtTable} here", style = body(12, FontWeight.SemiBold), color = p.onInkMuted,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        } ?: onChangeTime?.let { change ->
            Text("Set a time", style = body(15, FontWeight.Bold), color = p.saffron, modifier = Modifier.clickable(onClick = change).padding(vertical = 4.dp))
        }
        session.trimmedNote?.let { Text("Note from ${session.createdByName}: $it", style = body(14), color = p.onInk) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SleekButton("Directions", Modifier.weight(1f), kind = SleekKind.SAFFRON, height = 52.dp, icon = Icons.Rounded.Navigation) {
                PlaceLinks.directions(context, w.place); VisitFollowUp.record(context, w.place)
            }
            InkIcon("Call", Icons.Rounded.Phone, enabled = w.phoneNumber != null) { PlaceLinks.call(context, w.place) }
            InkIcon("Website", Icons.Rounded.Language, enabled = w.websiteUrl != null) { w.websiteUrl?.let { PlaceLinks.open(context, it) } }
        }
    }
}

private fun countdown(seconds: Long): String {
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun InkIcon(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val p = T
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(Radius.button)).background(Color.White.copy(alpha = 0.1f)).pressable(enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) p.onInk else p.onInk.copy(alpha = 0.35f))
    }
}

/**
 * On my way (OnMyWayCard.swift): per-person rows with ETA progress bars,
 * "I'm on my way", and a "Late +10" menu. Shares arrival times, never locations.
 */
@Composable
fun OnMyWayCard(sessionId: String, session: GroupSession, state: LiveSession.State, autoStart: Boolean) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val w = session.winner ?: return
    val meet = session.meetTime ?: return
    if (!OnMyWay.isRelevant(meet)) return
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lateMenu by remember { mutableStateOf(false) }
    val mine = state.myEta
    fun go() { busy = true; error = null; scope.launch {
        runCatching { OnMyWay.start(context, sessionId, w.latitude, w.longitude, meet) }.onFailure { error = "That didn’t go through. Try again." }
        busy = false
    } }
    LaunchedEffect(autoStart) { if (autoStart && mine == null) go() }
    val now = Instant.now()

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(p.surface).border(1.dp, p.hairline, RoundedCornerShape(Radius.card))
        .padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.DirectionsCar, null, tint = p.accentText)
            Text("  On my way", style = body(16, FontWeight.Bold), color = p.text, modifier = Modifier.weight(1f))
            Text("Times only, never locations", style = body(12), color = p.muted)
        }
        state.comingMembers.forEach { m ->
            val eta = state.etas.firstOrNull { it.userId == m.id }
            val isMe = m.id == com.chipmullins.tablewhere.group.GroupService.currentUserId
            Row(verticalAlignment = Alignment.CenterVertically) {
                PersonDot(m.name, size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text(if (isMe) "You" else m.name, style = body(14, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
                        Text(when {
                            eta == null -> "Not left"
                            eta.status == GroupEta.Status.ARRIVED -> "Here"
                            eta.status == GroupEta.Status.LATE -> eta.lateMinutes?.let { "About $it min late" } ?: eta.eta?.let { "Late, ~${MeetTimes.time(it)}" } ?: "Running late"
                            eta.eta != null -> "~${MeetTimes.time(eta.eta!!)}"
                            else -> "On the way"
                        }, style = body(13), color = if (eta?.status == GroupEta.Status.LATE) p.danger else p.muted)
                    }
                    if (eta != null) {
                        val progress = when {
                            eta.status == GroupEta.Status.ARRIVED -> 1f
                            eta.eta != null && eta.leftAt != null -> {
                                val total = (eta.eta!!.epochSecond - eta.leftAt!!.epochSecond).coerceAtLeast(60)
                                ((now.epochSecond - eta.leftAt!!.epochSecond).toFloat() / total).coerceIn(0.05f, 0.95f)
                            }
                            else -> 0.1f
                        }
                        SleekProgressBar(progress, tint = if (eta.status == GroupEta.Status.ARRIVED) p.open else p.saffron)
                    }
                }
            }
        }
        error?.let { Text(it, style = body(13), color = p.danger) }
        when {
            mine == null -> SleekButton(if (busy) "One sec…" else "I’m on my way", height = 52.dp, enabled = !busy) { go() }
            mine.status != GroupEta.Status.ARRIVED -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SleekButton("I’m here", Modifier.weight(1f), height = 48.dp, icon = Icons.Rounded.CheckCircle) {
                    scope.launch { runCatching { OnMyWay.arrived(context, sessionId) } }
                }
                Box(Modifier.weight(1f)) {
                    SleekButton("Late +10", kind = SleekKind.PLAIN, height = 48.dp, icon = Icons.Rounded.Schedule) { lateMenu = true }
                    DropdownMenu(lateMenu, { lateMenu = false }) {
                        GroupEta.LATE_CHOICES.forEach { m -> DropdownMenuItem({ Text("+$m minutes") }, {
                            lateMenu = false; scope.launch { runCatching { OnMyWay.runningLate(context, sessionId, m, meet) } }
                        }) }
                        DropdownMenuItem({ Text("I’ll text you") }, { lateMenu = false; scope.launch { runCatching { OnMyWay.runningLate(context, sessionId, null, meet) } } })
                    }
                }
            }
            else -> {}
        }
        if (mine != null) Row(Modifier.clickable { scope.launch { OnMyWay.stop(context, sessionId) } }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Close, null, tint = p.muted, modifier = Modifier.size(16.dp))
            Text(" Stop sharing", style = body(13, FontWeight.SemiBold), color = p.muted)
        }
        Text("Shares when you’ll get there, never where you are. Updates as you drive until you arrive.", style = body(12), color = p.muted)
    }
}

/** One place in a vote: tally bar, LEADING, your vote, ruled out. */
@Composable
fun VoteRow(option: GroupOption, count: Int, total: Int, leading: Boolean, mine: Boolean, ruledOut: String?, canRemove: Boolean,
            enabled: Boolean, onVote: () -> Unit, onRemove: () -> Unit, voters: List<String>) {
    val p = T
    val shape = RoundedCornerShape(Radius.button)
    Column(Modifier.fillMaxWidth().clip(shape).background(if (mine) p.accentSoft else p.surface)
        .border(if (mine) 2.dp else 1.dp, if (mine) p.saffron else p.hairline, shape)
        .clickable(enabled = enabled && ruledOut == null, onClick = onVote).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InitialTile(option.name, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(option.name, style = body(15, FontWeight.Bold), color = if (ruledOut != null) p.muted else p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ruledOut ?: "${option.category} · added by ${option.addedBy}", style = body(12), color = p.muted, maxLines = 1)
            }
            when {
                ruledOut != null -> Tag("RULED OUT", p.muted)
                leading -> Tag("LEADING", p.accentText)
            }
            Text("$count", style = display(20), color = p.text, modifier = Modifier.padding(start = 10.dp))
            if (canRemove) Icon(Icons.Rounded.Close, "Remove ${option.name}", tint = p.muted, modifier = Modifier.clickable(onClick = onRemove).padding(6.dp))
        }
        SleekProgressBar(if (total == 0) 0f else count.toFloat() / total, tint = if (leading) p.saffron else p.trackFill)
        if (voters.isNotEmpty()) Text(voters.joinToString(", "), style = body(12), color = p.muted, maxLines = 1)
    }
}

@Composable
fun Tag(text: String, color: Color) {
    Text(text, style = body(10, FontWeight.Bold).copy(letterSpacing = 1.2.sp), color = color,
        modifier = Modifier.clip(CircleShape).border(1.dp, color.copy(alpha = 0.4f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
}

