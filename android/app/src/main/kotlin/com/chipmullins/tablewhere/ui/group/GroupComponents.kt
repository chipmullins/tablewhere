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
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Explore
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
import com.chipmullins.tablewhere.core.PickReason
import com.chipmullins.tablewhere.ui.components.ReasonPills
import com.chipmullins.tablewhere.group.LiveSession
import com.chipmullins.tablewhere.push.OnMyWay
import com.chipmullins.tablewhere.ui.components.AvatarStack
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.PersonDot
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekProgressBar
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.Outfit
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
 * The decided plan (GroupComponents.swift WinnerCard). With a meet time still
 * ahead: the dark hero counting down ("MEET IN 15h 32m"), the place and time
 * on the right, who's coming, and how it was decided. Otherwise a saffron card
 * with the place. Directions, Call and Website sit under it (DirectionsRow).
 */
@Composable
fun WinnerCard(session: GroupSession, state: LiveSession.State, detail: String, reasons: List<PickReason> = emptyList()) {
    val p = T
    val w = session.winner ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val eyebrow = when (session.mode) {
        GroupMode.PLAN -> "THE PLAN"
        GroupMode.SPIN -> "THE WHEEL PICKED"
        else -> "THE GROUP PICKED"
    }
    val meet = session.meetTime
    if (meet != null && meet.toEpochMilli() - now > -45 * 60_000L) {
        val left = (meet.toEpochMilli() - now) / 1000
        val people = state.comingMembers.map { it.name }
        val showsArrivals = state.etas.isNotEmpty()
        val shape = RoundedCornerShape(Radius.hero)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(p.ink).border(1.dp, Color.White.copy(alpha = 0.06f), shape).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (left > 0) "MEET IN" else "MEET TIME", style = body(11, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = p.saffron)
                    Text(countdown(left, meet), maxLines = 1, color = p.onInk,
                        style = androidx.compose.ui.text.TextStyle(fontFamily = Outfit, fontWeight = FontWeight.ExtraBold, fontSize = 48.sp, letterSpacing = (-2).sp))
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(0.9f)) {
                    Text(w.name, style = display(20), color = p.onInk, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    Text(MeetTimes.time(meet), style = body(13, FontWeight.Medium), color = p.onInkMuted)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarStack(people, ring = p.ink)
                Spacer(Modifier.weight(1f))
                Text(if (showsArrivals) "${state.arrivedCount} of ${maxOf(people.size, state.arrivedCount)} here" else plural(people.size, "person", "people"),
                    style = body(13, FontWeight.SemiBold), color = p.onInkMuted)
            }
            Text(detail, style = body(13, FontWeight.Medium), color = p.onInkMuted)
            ReasonPills(reasons, onDark = true)
            session.trimmedNote?.let { Text("Note from ${session.createdByName}: $it", style = body(14), color = p.onInk) }
        }
    } else {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(p.saffron).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(eyebrow, style = body(12, FontWeight.ExtraBold).copy(letterSpacing = 1.2.sp), color = p.onSaffron)
            Text(w.name, style = display(34, (-1).sp), color = p.onSaffron, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = body(14, FontWeight.SemiBold), color = p.onSaffron)
            ReasonPills(reasons, Modifier.padding(top = 2.dp))
            session.trimmedNote?.let { Text("Note from ${session.createdByName}: $it", style = body(14), color = p.onSaffron) }
        }
    }
}

/** One primary (Directions, ink), with Call and Website as icon buttons. */
@Composable
fun DirectionsRow(w: GroupOption) {
    val p = T
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        SleekButton("Directions", Modifier.weight(1f), kind = SleekKind.INK, height = 56.dp, icon = Icons.Rounded.Navigation) {
            PlaceLinks.directions(context, w.place); VisitFollowUp.record(context, w.place)
        }
        SurfaceIcon("Call", Icons.Rounded.Phone, enabled = w.phoneNumber != null) { PlaceLinks.call(context, w.place) }
        SurfaceIcon("Website", Icons.Rounded.Explore, enabled = w.websiteUrl != null) { w.websiteUrl?.let { PlaceLinks.open(context, it) } }
    }
}

/** "42:10" under an hour, "3h 20m" under a day, then "Fri 7:00 PM". */
private fun countdown(seconds: Long, meet: java.time.Instant): String = when {
    seconds <= 0 -> "Now"
    seconds < 3600 -> "%d:%02d".format(seconds / 60, seconds % 60)
    seconds < 24 * 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    else -> java.time.format.DateTimeFormatter.ofPattern("EEE h:mm a").format(meet.atZone(java.time.ZoneId.systemDefault()))
}

@Composable
private fun SurfaceIcon(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val p = T
    val shape = RoundedCornerShape(Radius.button)
    Box(Modifier.size(56.dp).clip(shape).background(p.surface).border(1.dp, p.hairline, shape).pressable(enabled, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (enabled) p.text else p.text.copy(alpha = 0.3f))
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
    // Fetch the Maps token now, so the drive time after a tap doesn't wait for it.
    LaunchedEffect(Unit) { if (mine == null) com.chipmullins.tablewhere.maps.DriveTimes.warmUp() }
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


/**
 * "How everyone voted" (VoteBreakdown in GroupComponents.swift): each place
 * with its votes and who cast them, the winner first, then who didn't vote.
 */
@Composable
fun VoteBreakdown(options: List<com.chipmullins.tablewhere.core.GroupOption>, tally: com.chipmullins.tablewhere.core.Tally,
                  winnerId: String?, nonVoters: List<String>) {
    val p = T
    // Winner first, then most votes, then the original order.
    val position = HashMap<String, Int>().also { m -> options.forEachIndexed { i, o -> m.putIfAbsent(o.id, i) } }
    val ordered = options.distinctBy { it.id }.sortedWith(compareBy<com.chipmullins.tablewhere.core.GroupOption>(
        { if (it.id == winnerId) 0 else 1 }, { -tally.count(it.id) }, { position[it.id] ?: 0 }))
    androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        SectionLabel("How everyone voted")
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().clip(shape).background(p.surface)
            .border(1.dp, p.hairline, shape).padding(horizontal = 14.dp)) {
            ordered.forEachIndexed { i, option ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
                val count = tally.count(option.id)
                val voters = tally.votersByOption[option.id].orEmpty()
                val isWinner = option.id == winnerId
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    InitialTile(option.name, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(option.name, style = body(15, FontWeight.SemiBold), color = p.text, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (isWinner) Icon(androidx.compose.material.icons.Icons.Rounded.EmojiEvents, "Winner",
                                tint = p.accentText, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                        }
                        Text(if (voters.isEmpty()) "No votes" else voters.joinToString(", "), style = body(12), color = p.muted)
                    }
                    Text("$count", style = display(20), color = if (isWinner) p.accentText else p.text)
                }
            }
            if (nonVoters.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(androidx.compose.material.icons.Icons.Rounded.Bedtime, null, tint = p.muted, modifier = Modifier.size(16.dp))
                    Text("  Didn’t vote: ${nonVoters.joinToString(", ")}", style = body(13), color = p.muted)
                }
            }
        }
    }
}
