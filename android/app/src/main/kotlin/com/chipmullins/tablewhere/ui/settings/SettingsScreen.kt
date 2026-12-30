package com.chipmullins.tablewhere.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.data.CountdownRemoval
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.common.Radii
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.common.ToggleRow
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = model.prefs
    val storedName by prefs.displayName.state.collectAsState()
    var name by remember { mutableStateOf(storedName ?: "") }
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

        Section("Your name", "Shown to friends when you vote on group plans.") {
            SleekField(name, { name = it.take(30); it.trim().ifEmpty { null }?.let { n -> prefs.displayName.value = n } }, "Your name", icon = null)
        }
        Section("Searching") {
            Text("Search radius", style = body(15, FontWeight.SemiBold), color = p.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Radii.presets.forEach { m -> Chip(Radii.label(m), model.radiusMiles == m) { model.setRadius(m) } }
            }
            ToggleRow("No fast food", noFast) { prefs.excludeFastFood.value = it }
            ToggleRow("Local spots only", localOnly) { prefs.localOnly.value = it }
            ToggleRow("Show bars", bars) { prefs.includeBars.value = it }
            ToggleRow("No coffee & sweets", noSweets) { prefs.excludeCoffeeAndSweets.value = it }
            Text("Diet", style = body(15, FontWeight.SemiBold), color = p.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DietFilter.entries.forEach { d -> Chip(d.label, model.diet == d) { model.setDietFilter(d) } }
            }
        }
        Section("Spin", "Spins play the same big reveal as group spins. Turn off for the quicker reel.") {
            ToggleRow("Full-screen spin", reveal) { prefs.spinReveal.value = it }
        }
        Section("Group plans", "A countdown notification before a plan’s meet time, with who’s on the way and +10 / +15 / I’m here. Times only, never locations.") {
            ToggleRow("Countdown & leave-by reminders", countdown) { prefs.countdownOn.value = it; deviceChanged() }
            if (countdown) {
                Text("Countdown starts", style = body(15, FontWeight.SemiBold), color = p.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..8).forEach { h -> Chip("$h h before", lead == h) { prefs.leadHours.value = h; deviceChanged() } }
                }
                Text("Remove it", style = body(15, FontWeight.SemiBold), color = p.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CountdownRemoval.entries.forEach { r -> Chip(r.title, removal == r.raw) { prefs.removal.value = r.raw; deviceChanged() } }
                }
            }
        }
        Section("Appearance") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Appearance.entries.forEach { a -> Chip(a.title, appearance == a.id) { prefs.appearance.value = a.id } }
            }
        }
        Section("Notifications", "Alerts remind you when it’s time to leave for a group plan and keep you posted as friends vote and add places. After you get directions somewhere, Tablewhere also asks how it went: Loved it adds it to Favorites, Never again blacklists it.") {
            ToggleRow("Ask “How was it?”", visits) { prefs.visitReminders.value = it }
            Text("Open Android notification settings", style = body(15, FontWeight.SemiBold), color = p.accentText,
                modifier = Modifier.clickable {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.padding(vertical = 8.dp))
        }
        Section("Privacy", "Daily totals only, like how many spins happened today. Nothing about you, your places, or your location is included.") {
            ToggleRow("Share anonymous usage counts", stats) { prefs.shareStats.value = it }
        }
        Section("Your data") {
            Link("Clear spin history") { confirmClear = true }
            Link("Take the tour") { prefs.resetHints(); prefs.didOnboard.value = false; nav.pop() }
            Link("Privacy Policy") { PlaceLinks.open(context, "https://forkroad-app.web.app/privacy") }
            Link("Support") { PlaceLinks.open(context, "https://forkroad-app.web.app/support") }
            // Foursquare's Apache 2.0 license and notice, published with the tiles (tools/fsq/build-tiles.mjs).
            Link("Cuisine data: Foursquare Open Source Places") { PlaceLinks.open(context, "https://tablewhere-cuisine.web.app/fsq/v1/LICENSE.txt") }
        }
        Text("Created by Chip Mullins\nMade with ♥ in Lexington, KY.", style = body(13), color = p.muted)
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear spin history?") },
        text = { Text("Spins will be able to repeat places you picked this week.") },
        confirmButton = { TextButton({ model.actions.clearSpinHistory(); confirmClear = false }) { Text("Clear", color = p.danger) } },
        dismissButton = { TextButton({ confirmClear = false }) { Text("Cancel") } },
        containerColor = p.surface,
    )
}

@Composable
private fun Section(title: String, footer: String? = null, content: @Composable () -> Unit) {
    val p = T
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title)
        Card { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }
        if (footer != null) Text(footer, style = body(13), color = p.muted)
    }
}

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = body(16, FontWeight.SemiBold), color = T.text)
    }
}
