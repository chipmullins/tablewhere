package com.chipmullins.tablewhere.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.ui.common.Hint
import com.chipmullins.tablewhere.ui.common.HintCard
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.theme.code
import com.chipmullins.tablewhere.ui.theme.display
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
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
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.group.GroupError
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Group home (GroupHomeView.swift): the "Start a group plan" hero card (ink in
 * light mode, saffron in dark), "Got a code?" with the code field and Join,
 * then Recent. Finished plans clear from Recent on their own: 12 h after the
 * meet time, 3 days after creation, or once ended.
 */
@Composable
fun GroupHomeScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var recent by remember { mutableStateOf<List<GroupSession>?>(null) }
    var code by remember { mutableStateOf(model.pendingJoinCode?.let { JoinCode.normalize(it).take(6) } ?: "") }
    var isJoining by remember { mutableStateOf(false) }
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

    fun join() {
        if (code.length != 6 || isJoining) return
        focus.clearFocus()
        isJoining = true
        joinError = null
        scope.launch {
            try {
                val s = GroupService.findSession(code)
                code = ""
                nav.push(Route.Lobby(s.id))
            } catch (e: Exception) {
                joinError = if (e is GroupError) e.message else GroupService.message(e)
            } finally { isJoining = false }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().background(p.night).imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = TabBarClearance + 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { ScreenTitle("Decide together", Modifier.statusBarsPadding().padding(top = 12.dp, start = 4.dp), eyebrow = "Group plan") }
        if (!GroupService.isConfigured) {
            item { EmptyState("Group plans aren’t available right now", "You can still discover, spin, and save places. Check back soon.", icon = Icons.Rounded.Group) }
            return@LazyColumn
        }
        if (recent?.isEmpty() == true) item { HintCard(Hint.GROUP_START) }
        item { StartCard { nav.push(Route.CreateGroup()) } }
        item {
            JoinCard(code, isJoining, onCode = { code = JoinCode.normalize(it).take(6); joinError = null }, onJoin = ::join)
        }
        joinError?.let { e -> item { Text(e, style = body(14), color = p.danger, modifier = Modifier.padding(horizontal = 4.dp)) } }
        val list = recent
        if (!list.isNullOrEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Recent", Modifier.padding(start = 4.dp))
                    list.forEach { s ->
                        RecentRow(s, onOpen = { nav.push(Route.Lobby(s.id)) }) {
                            model.prefs.forgetSession(s.id); recent = list.filter { it.id != s.id }
                        }
                    }
                }
            }
        }
    }
}

/** The one primary action here: a hero card that starts a plan. Ink in light mode, saffron in dark. */
@Composable
private fun StartCard(onClick: () -> Unit) {
    val p = T
    val bg = if (p.isDark) p.saffron else p.ink
    val title = if (p.isDark) p.onSaffron else p.onInk
    val sub = if (p.isDark) p.onSaffron.copy(alpha = 0.72f) else p.onInkMuted
    val eyebrow = if (p.isDark) p.onSaffron.copy(alpha = 0.8f) else p.saffron
    val buttonBg = if (p.isDark) p.onSaffron else p.saffron
    val buttonFg = if (p.isDark) p.saffron else p.onSaffron
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(bg).pressable(onClick = onClick).padding(22.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("NEW PLAN", style = body(11, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = eyebrow, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.Group, null, tint = sub, modifier = Modifier.size(22.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Start a group plan", style = display(28, (-0.5).sp), color = title)
            Text("Vote or spin, then send everyone the plan", style = body(14, FontWeight.Medium), color = sub)
        }
        Row(
            Modifier.clip(CircleShape).background(buttonBg).heightIn(min = 44.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Start", style = display(16), color = buttonFg)
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = buttonFg, modifier = Modifier.size(18.dp))
        }
    }
}

/** Shows "K7QMZ4" as "K7Q·MZ4" (the dot isn't part of the code). */
private val CodeDot = VisualTransformation { text ->
    val raw = text.text
    val shown = if (raw.length > 3) raw.take(3) + "·" + raw.drop(3) else raw
    TransformedText(AnnotatedString(shown), object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = if (offset > 3) offset + 1 else offset
        override fun transformedToOriginal(offset: Int) = if (offset > 3) offset - 1 else offset
    })
}

/** "Got a code?": the code field (K7Q·4MZ) and a Join button side by side. */
@Composable
private fun JoinCard(value: String, isJoining: Boolean, onCode: (String) -> Unit, onJoin: () -> Unit) {
    val p = T
    val shape = RoundedCornerShape(Radius.button)
    Card(radius = Radius.card, padding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Got a code?", style = display(18), color = p.text)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(52.dp).clip(shape).background(p.surfaceHigh).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text("K7Q·4MZ", style = code(20), color = p.muted.copy(alpha = 0.6f))
                    BasicTextField(
                        value = value,
                        onValueChange = onCode,
                        visualTransformation = CodeDot,
                        singleLine = true,
                        textStyle = code(20).copy(color = p.text),
                        cursorBrush = SolidColor(p.saffron),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { onJoin() }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Join code" },
                    )
                }
                val enabled = value.length == 6 && !isJoining
                Box(
                    Modifier.size(width = 80.dp, height = 52.dp).clip(shape).background(p.text.copy(alpha = if (enabled || isJoining) 1f else 0.35f))
                        .pressable(enabled, onClick = onJoin),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isJoining) CircularProgressIndicator(Modifier.size(20.dp), color = p.night, strokeWidth = 2.dp)
                    else Text("Join", style = body(15, FontWeight.Bold), color = p.night)
                }
            }
        }
    }
}

/** 12 h after the meet time, 3 days after creation (with no meet time ahead), or ended. */
fun isFinished(s: GroupSession, now: Instant = Instant.now()): Boolean {
    s.meetTime?.let { if (now.isAfter(it.plusSeconds(12 * 3600))) return true; if (it.isAfter(now)) return false }
    // A potluck is planned ahead: it stays until after its date.
    if (s.isPotluck) return false
    return now.isAfter(s.createdAt.plusSeconds(3 * 86_400))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentRow(s: GroupSession, onOpen: () -> Unit, onRemove: () -> Unit) {
    val p = T
    val winner = s.winner
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button + 2.dp)).background(p.surface)
                .border(1.dp, p.hairline, RoundedCornerShape(Radius.button + 2.dp))
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true }).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.title, style = body(16, FontWeight.SemiBold), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (s.isPotluck) s.meetTime?.let { "Potluck · ${com.chipmullins.tablewhere.core.MeetTimes.label(it)}" } ?: "Potluck"
                    else if (s.isOrder) (s.orderPlace?.name ?: "Group order") + when (s.orderStage) {
                        com.chipmullins.tablewhere.core.OrderStage.COLLECTING -> " · ${s.order?.orderedCount ?: 0} in"
                        com.chipmullins.tablewhere.core.OrderStage.PLACED -> " · ordered"
                        com.chipmullins.tablewhere.core.OrderStage.ARRIVED -> " · food’s here"
                    }
                    else if (winner != null) "Picked ${winner.name}" else plural(s.options.size, "option"),
                    style = body(13), color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = p.muted.copy(alpha = 0.6f))
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Remove from Recent", color = p.danger) }, onClick = { menu = false; onRemove() },
                leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = p.danger) })
        }
    }
}
