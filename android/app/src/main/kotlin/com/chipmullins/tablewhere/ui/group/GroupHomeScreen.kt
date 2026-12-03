package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.GroupStatus
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.group.GroupError
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Group home (GroupHomeView.swift): "Decide together" cards, Got a code?, and
 * Recent plans. Finished plans clear from Recent on their own: 12 h after
 * the meet time, 3 days after creation, or once ended.
 */
@Composable
fun GroupHomeScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val scope = rememberCoroutineScope()
    var recent by remember { mutableStateOf<List<GroupSession>?>(null) }
    var joining by remember { mutableStateOf(model.pendingJoinCode != null) }
    var code by remember { mutableStateOf(model.pendingJoinCode ?: "") }
    var joinError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        model.pendingJoinCode = null
        if (!GroupService.isConfigured) { recent = emptyList(); return@LaunchedEffect }
        val out = mutableListOf<GroupSession>()
        for (id in model.prefs.recentSessionIds) {
            val s = runCatching { GroupService.fetchSession(id) }.getOrNull()
            if (s == null || isFinished(s)) { model.prefs.forgetSession(id); continue }
            out += s
        }
        recent = out
    }

    LazyColumn(Modifier.fillMaxSize().background(p.night), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = TabBarClearance + 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ScreenTitle("Decide together", eyebrow = "Group plan")
                Text("Vote or spin, then send everyone the plan", style = body(15), color = p.muted)
            }
        }
        if (!GroupService.isConfigured) {
            item { EmptyState("Group plans aren’t available right now", "You can still discover, spin, and save places. Check back soon.", icon = Icons.Rounded.Group) }
            return@LazyColumn
        }
        item { SleekRow(Icons.Rounded.HowToVote, "Vote", subtitle = "Everyone votes on a few places") { nav.push(Route.CreateGroup()); CreateDefaults.mode = SetupMode.VOTE } }
        item { SleekRow(Icons.Rounded.Group, "Spin our picks", subtitle = "Everyone adds one place, then the wheel picks") { CreateDefaults.mode = SetupMode.SPIN; nav.push(Route.CreateGroup()) } }
        item { SleekRow(Icons.Rounded.Shuffle, "Surprise us", subtitle = "The wheel picks from places nearby") { CreateDefaults.mode = SetupMode.SURPRISE; nav.push(Route.CreateGroup()) } }
        item { SleekRow(Icons.Rounded.TaskAlt, "I’ll pick", subtitle = "You choose where and when") { CreateDefaults.mode = SetupMode.PLAN; nav.push(Route.CreateGroup()) } }
        item { SleekRow(Icons.Rounded.Tag, "Got a code?", subtitle = "Join a friend’s plan") { joining = true } }
        val list = recent
        if (list != null && list.isNotEmpty()) {
            item { SectionLabel("Recent", Modifier.padding(top = 12.dp)) }
            items(list, key = { it.id }) { s -> RecentRow(s, onOpen = { nav.push(Route.Lobby(s.id)) }) {
                model.prefs.forgetSession(s.id); recent = list.filter { it.id != s.id }
            } }
        }
    }

    if (joining) Sheet("Join a plan", { joining = false; joinError = null }) {
        SleekField(code, { code = JoinCode.normalize(it).take(6); joinError = null }, "Join code, like K7Q·4MZ", icon = null)
        joinError?.let { Text(it, style = body(13), color = p.danger) }
        SleekButton("Join", enabled = code.length == 6) {
            scope.launch {
                try {
                    val s = GroupService.findSession(code)
                    joining = false
                    nav.push(Route.Lobby(s.id))
                } catch (e: Exception) { joinError = if (e is GroupError) e.message else GroupService.message(e) }
            }
        }
    }
}

/** 12 h after the meet time, 3 days after creation (with no meet time ahead), or ended. */
fun isFinished(s: GroupSession, now: Instant = Instant.now()): Boolean {
    s.meetTime?.let { if (now.isAfter(it.plusSeconds(12 * 3600))) return true; if (it.isAfter(now)) return false }
    return now.isAfter(s.createdAt.plusSeconds(3 * 86_400))
}

@Composable
private fun RecentRow(s: GroupSession, onOpen: () -> Unit, onRemove: () -> Unit) {
    val p = T
    val winner = s.winner
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).background(p.surface).clickable(onClick = onOpen).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        InitialTile(winner?.name ?: s.title, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = body(15, FontWeight.Bold), color = p.text, maxLines = 1)
            Text(when {
                s.status == GroupStatus.DECIDED && winner != null -> winner.name + (s.meetTime?.let { " · ${MeetTimes.label(it)}" } ?: "")
                s.mode == GroupMode.VOTE -> "Voting · ${s.options.size} places"
                s.isSurprise -> "Surprise us · ${s.options.size} places"
                else -> "Spin · ${s.options.size} picks"
            }, style = body(13), color = p.muted, maxLines = 1)
        }
        Icon(Icons.Rounded.Close, "Remove from Recent", tint = p.muted, modifier = Modifier.clickable(onClick = onRemove).padding(8.dp))
    }
    Spacer(Modifier.height(0.dp))
}
