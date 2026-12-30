package com.chipmullins.tablewhere.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chipmullins.tablewhere.BuildConfig
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.data.CountdownRemoval
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.Radii
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.theme.Appearance
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.PlaceLinks
import kotlinx.coroutines.launch

/**
 * Settings (SettingsView.swift): name, search defaults, spin, group plan
 * countdown (on/off, lead time 1–8 h, when to remove it), appearance,
 * notifications, anonymous stats, clear spin history, take the tour.
 */
@Composable
fun SettingsScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = model.prefs
    val storedName by prefs.displayName.state.collectAsState()
    var name by rememberSaveable { mutableStateOf(storedName ?: "") }
    val noFast by prefs.excludeFastFood.state.collectAsState()
    val localOnly by prefs.localOnly.state.collectAsState()
    val bars by prefs.includeBars.state.collectAsState()
    val noSweets by prefs.excludeCoffeeAndSweets.state.collectAsState()
    val reveal by prefs.spinReveal.state.collectAsState()
    val countdown by prefs.countdownOn.state.collectAsState()
    val lead by prefs.leadHours.state.collectAsState()
    val removal by prefs.removal.state.collectAsState()
    val appearance by prefs.appearance.state.collectAsState()
    val visits by prefs.visitReminders.state.collectAsState()
    val stats by prefs.shareStats.state.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var cleared by rememberSaveable { mutableStateOf(false) }
    var tipsReset by rememberSaveable { mutableStateOf(false) }
    // Checked again when you come back from Android's settings.
    var alertsOn by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) { alertsOn = NotificationManagerCompat.from(context).areNotificationsEnabled(); onPauseOrDispose {} }
    // Your name before this visit: a change is used in your open potlucks when you leave.
    val startName = remember { prefs.displayName.value?.trim() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            val now = prefs.displayName.value?.trim()
            if (!now.isNullOrEmpty() && now != startName) GroupService.appScope.launch {
                com.chipmullins.tablewhere.group.PotluckService.renameInPotlucks(now, prefs)
            }
        }
    }
    fun deviceChanged() = scope.launch { GroupService.saveDeviceEverywhere() }

    Column(Modifier.fillMaxSize().background(p.night).imePadding().verticalScroll(rememberScrollState()).statusBarsPadding()
        .padding(horizontal = 24.dp).padding(top = 8.dp, bottom = TabBarClearance + 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        RoundIconButton("Back", Icons.AutoMirrored.Rounded.ArrowBack) { name.trim().ifEmpty { null }?.let { prefs.displayName.value = it }; nav.pop() }
        ScreenTitle("Settings")

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Your name")
            SleekField(name, { name = it.take(30); it.trim().ifEmpty { null }?.let { n -> prefs.displayName.value = n } }, "Your name", icon = null)
            Text("Shown to friends when you vote on group plans.", style = body(13), color = p.muted)
        }
        Section("Searching") {
            Choice("Search radius", RADII.toMutableList().apply { if (model.radiusMiles !in this) add(model.radiusMiles) }, model.radiusMiles, { Radii.label(it) }) { model.setRadius(it) }
            Divider()
            ToggleRow("No fast food", noFast) { prefs.excludeFastFood.value = it }
            Divider()
            ToggleRow("Local spots only", localOnly) { prefs.localOnly.value = it }
            Divider()
            ToggleRow("No coffee & sweets", noSweets) { prefs.excludeCoffeeAndSweets.value = it }
            Divider()
            ToggleRow("Show bars", bars) { prefs.includeBars.value = it }
            Divider()
            Choice("Diet", DietFilter.entries, model.diet, { it.label }) { model.setDietFilter(it) }
        }
        Section("Spin", "Spins play the same big reveal as group spins. Turn off for the quicker reel.") {
            ToggleRow("Full-screen spin", reveal) { prefs.spinReveal.value = it }
        }
        Section("Group plans", "A countdown notification before a plan’s meet time, with who’s on the way and +10 / +15 / I’m here. Times only, never locations.") {
            ToggleRow("Countdown & leave-by reminders", countdown) { prefs.countdownOn.value = it; deviceChanged() }
            if (countdown) {
                Divider()
                Choice("Countdown starts", (1..8).toList(), lead, { if (it == 1) "1 hour before" else "$it hours before" }) { prefs.leadHours.value = it; deviceChanged() }
                Divider()
                Choice("Remove it", CountdownRemoval.entries, CountdownRemoval.entries.firstOrNull { it.raw == removal } ?: CountdownRemoval.AFTER30, { it.title }) {
                    prefs.removal.value = it.raw; deviceChanged()
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Appearance")
            SleekSegmented("Appearance", Appearance.entries.map { it.title to it.id }, appearance ?: Appearance.SYSTEM.id) { prefs.appearance.value = it }
        }
        Section("Notifications", "Alerts remind you when it’s time to leave for a group plan and keep you posted as friends vote and add places. After you get directions somewhere, Tablewhere also asks how it went: Loved it adds it to Favorites, Never again blacklists it.") {
            ToggleRow("Ask “How was it?”", visits) { prefs.visitReminders.value = it }
            Divider()
            ValueRow("Alerts", if (alertsOn) "On" else "Off") {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        Section("Privacy", "Daily totals only, like how many spins happened today. Nothing about you, your places, or your location is included.") {
            ToggleRow("Share anonymous usage counts", stats) { prefs.shareStats.value = it }
        }
        Section("Your data") {
            Link(if (cleared) "Spin history cleared" else "Clear spin history", if (cleared) p.muted else p.danger, enabled = !cleared) { confirmClear = true }
            Divider()
            Link("Take the tour") { prefs.resetHints(); prefs.didOnboard.value = false; nav.pop() }
            Divider()
            Link(if (tipsReset) "Tips are back" else "Show tips again", if (tipsReset) p.muted else p.text, enabled = !tipsReset) { prefs.resetHints(); tipsReset = true }
        }
        Section("About") {
            ValueRow("Version", BuildConfig.VERSION_NAME)
            Divider()
            ValueRow("Restaurant data", "Apple Maps")
            Divider()
            // Foursquare's Apache 2.0 license and notice, published with the tiles (tools/fsq/build-tiles.mjs).
            Link("Cuisine data: Foursquare Open Source Places", opens = true) { PlaceLinks.open(context, "https://tablewhere-cuisine.web.app/fsq/v1/LICENSE.txt") }
            Divider()
            Link("Privacy Policy", opens = true) { PlaceLinks.open(context, "https://forkroad-app.web.app/privacy") }
            Divider()
            Link("Support", opens = true) { PlaceLinks.open(context, "https://forkroad-app.web.app/support") }
        }
        Text("Created by Chip Mullins\nMade with ♥ in Lexington, KY.", style = body(13), color = p.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear spin history?") },
        text = { Text("Spins will be able to repeat places you picked this week.") },
        confirmButton = { TextButton({ model.actions.clearSpinHistory(); confirmClear = false; cleared = true }) { Text("Clear", color = p.danger) } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
        containerColor = p.surface,
    )
}

private val RADII = listOf(0.5, 1.0, 2.0, 3.0, 5.0, 10.0)

@Composable
private fun Section(title: String, footer: String? = null, content: @Composable () -> Unit) {
    val p = T
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title)
        Card(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) { Column { content() } }
        if (footer != null) Text(footer, style = body(13), color = p.muted)
    }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(T.hairline))

/** A setting with a list of choices: its name, what it's on, and a menu. */
@Composable
private fun <V> Choice(title: String, options: List<V>, selection: V, label: (V) -> String, onPick: (V) -> Unit) {
    val p = T
    var open by remember { mutableStateOf(false) }
    Box {
        ValueRow(title, label(selection), menu = true) { open = true }
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(open, { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem({ Text(label(o), style = body(15, if (o == selection) FontWeight.Bold else FontWeight.Normal)) }, { open = false; onPick(o) },
                        trailingIcon = if (o == selection) { { Icon(Icons.Rounded.Check, "On", tint = p.accentText, modifier = Modifier.size(18.dp)) } } else null)
                }
            }
        }
    }
}

/** "Version · 1.5". With [onClick], it opens something. */
@Composable
private fun ValueRow(title: String, value: String, menu: Boolean = false, onClick: (() -> Unit)? = null) {
    val p = T
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = if (menu) Role.DropdownList else Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = body(16, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, style = body(15), color = if (menu) p.accentText else p.muted)
        if (menu) Icon(Icons.Rounded.UnfoldMore, null, tint = p.accentText, modifier = Modifier.padding(start = 4.dp).size(18.dp))
        else if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = p.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Link(text: String, color: Color = T.text, enabled: Boolean = true, opens: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = body(16, FontWeight.SemiBold), color = color, modifier = Modifier.weight(1f))
        if (opens) Icon(Icons.Rounded.ArrowOutward, null, tint = T.muted, modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}
