package com.chipmullins.tablewhere.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.group.UsageStats
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.LocationPickerSheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.Card
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display

/**
 * The onboarding tour (OnboardingView.swift + TourMockups.swift): pages with
 * mockup cards, then location explained before asking (or pick a city), then
 * notifications, then your name.
 */
@Composable
fun OnboardingScreen(model: AppViewModel) {
    val p = T
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(model.prefs.displayName.value ?: "") }
    var pickCity by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    val tourPages = 3
    fun finish(skipped: Boolean) {
        name.trim().takeIf { it.isNotEmpty() }?.let { model.prefs.displayName.value = it }
        UsageStats.record(context, if (skipped) UsageStats.Stat.TOUR_SKIPPED else UsageStats.Stat.TOUR_FINISHED)
        model.prefs.didOnboard.value = true
        if (model.chosenLocation == null) model.location.start()
        model.select(AppTab.SPIN)
        model.start()
    }
    val locationAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { g ->
        val ok = g.values.any { it }
        model.location.permissionChanged(!ok)
        if (ok) { model.useCurrentLocation(); step++ } else pickCity = true
    }
    val notifyAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { step++ }

    Column(Modifier.fillMaxSize().background(p.night).statusBarsPadding().navigationBarsPadding().imePadding().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Wordmark()
            Spacer(Modifier.weight(1f))
            if (step < tourPages) Text("Skip", style = body(15, FontWeight.SemiBold), color = p.muted, modifier = Modifier.clickable { skipped = true; step = tourPages }.padding(8.dp))
        }
        Spacer(Modifier.height(24.dp))
        AnimatedContent(step, Modifier.weight(1f), label = "tour") { s ->
            // Scrolls when a page is taller than a small phone (or with large text).
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when (s) {
                    0 -> Page("Let’s eat", "Spin when you can’t decide where to eat out, or what to cook in. Filter by cuisine, diet, or local spots only, and turn on bars if you want them.") { SpinMock() }
                    1 -> Page("Keep your places", "Find what’s around, then save it: favorites you love, places to try, meals you make at home, and a blacklist the spin always skips.") { ListsMock() }
                    2 -> Page("Plan it with friends", "Send a link to the group chat. No app needed: friends can vote, add a pick, put in an order, or claim a potluck dish in any browser. Then see who’s coming and when to leave.") { GroupMock() }
                    3 -> Page("Find food near you", "Tablewhere uses your location to find places around you and work out when to leave for group plans. Searches go to Apple Maps. If you tap On my way, your group sees when you’ll arrive, never where you are.") {
                        Big(Icons.Rounded.LocationOn)
                    }
                    4 -> Page("Know when it’s decided", "Get a ping when friends vote, when it’s decided, and when it’s time to leave.") { Big(Icons.Rounded.Notifications) }
                    else -> Page("What should friends call you?", "Shown to friends when you vote on group plans.") {
                        SleekField(name, { name = it.take(30) }, "Your name", icon = null) { finish(skipped) }
                        Text("Tablewhere counts anonymous daily totals (like spins) to get better. Turn it off anytime in Settings.", style = body(13), color = p.muted)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                in 0 until tourPages -> {
                    Dots(step, tourPages)
                    SleekButton("Continue") { step++ }
                }
                3 -> {
                    SleekButton("Use my location") {
                        locationAsk.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }
                    SleekButton("Pick a city instead", kind = SleekKind.PLAIN, height = 52.dp) { pickCity = true }
                }
                4 -> {
                    SleekButton("Turn on alerts") {
                        if (Build.VERSION.SDK_INT >= 33) notifyAsk.launch(Manifest.permission.POST_NOTIFICATIONS) else step++
                    }
                    SleekButton("Not now", kind = SleekKind.PLAIN, height = 52.dp) { step++ }
                }
                else -> SleekButton("Let’s eat", kind = SleekKind.SAFFRON) { finish(skipped) }
            }
        }
    }
    if (pickCity) LocationPickerSheet(model) { pickCity = false; if (model.chosenLocation != null || model.location.hasPermission) step = 4 }
}

@Composable
fun Wordmark() {
    val p = T
    Text(buildAnnotatedString {
        append("Table")
        withStyle(SpanStyle(color = p.brandOrange)) { append("where") }
    }, style = display(24, (-0.5).sp), color = p.text)
}

@Composable
private fun Page(title: String, message: String, mock: @Composable () -> Unit) {
    val p = T
    Text(title, style = display(34, (-0.8).sp), color = p.text)
    Text(message, style = body(16), color = p.muted)
    Spacer(Modifier.height(8.dp))
    mock()
}

@Composable
private fun Big(icon: ImageVector) {
    val p = T
    Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(Radius.hero)).background(p.accentSoft), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = p.accentText, modifier = Modifier.size(72.dp))
    }
}

@Composable
private fun Dots(index: Int, count: Int) {
    val p = T
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            Box(Modifier.padding(3.dp).size(if (i == index) 18.dp else 7.dp, 7.dp).clip(CircleShape).background(if (i == index) p.saffron else p.segmentTrack))
        }
    }
}

// Tour mockup cards (TourMockups.swift)

@Composable
private fun SpinMock() {
    val p = T
    Card(radius = Radius.hero) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tonight?", style = display(22), color = p.text)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.segmentTrack).padding(4.dp)) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(p.segmentThumb).padding(8.dp), contentAlignment = Alignment.Center) { Text("Eat out", style = body(13, FontWeight.Bold), color = p.text) }
                Box(Modifier.weight(1f).padding(8.dp), contentAlignment = Alignment.Center) { Text("Eat in", style = body(13, FontWeight.SemiBold), color = p.muted) }
            }
            Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(Radius.card)).background(p.saffron), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = p.onSaffron); Text("  Tap to spin", style = display(20), color = p.onSaffron)
                }
            }
            Text("No fast food · Skips places you’ve had lately", style = body(12), color = p.muted)
        }
    }
}

@Composable
private fun ListsMock() {
    val p = T
    Card(radius = Radius.hero) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MockRow("Sora Ramen", "Favorite · 1.2 mi", Icons.Rounded.Favorite)
            MockRow("Tatsu Sushi", "To try · 0.8 mi", Icons.Rounded.Bookmark)
            MockRow("Taco night", "Home meal", Icons.Rounded.Kitchen)
            MockRow("Goodfellas Pizzeria", "Blacklisted places never come up", Icons.Rounded.Block)
        }
    }
}

@Composable
private fun MockRow(name: String, sub: String, icon: ImageVector) {
    val p = T
    Row(verticalAlignment = Alignment.CenterVertically) {
        InitialTile(name, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(name, style = body(15, FontWeight.Bold), color = p.text); Text(sub, style = body(12), color = p.muted) }
        Icon(icon, null, tint = p.accentText, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun GroupMock() {
    val p = T
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(radius = Radius.hero) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Six ways to plan together", style = body(15, FontWeight.Bold), color = p.text)
                listOf(
                    listOf(Icons.Rounded.HowToVote to "Vote", Icons.Rounded.Group to "Spin our picks", Icons.Rounded.Shuffle to "Surprise us"),
                    listOf(Icons.Rounded.TaskAlt to "I’ll pick", Icons.Rounded.ShoppingBag to "Order together", Icons.Rounded.Restaurant to "Potluck"),
                ).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { (i, t) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Icon(i, null, tint = p.accentText); Text(t, style = body(11, FontWeight.SemiBold), color = p.muted)
                        }
                    }
                } }
            }
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.hero)).background(p.ink).padding(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Sora Ramen · 7:00 PM", style = display(20), color = p.onInk)
                Text("Leave by 6:42 · Sam ~7:05 · Alex ~7:12 · Jo hasn’t left", style = body(13), color = p.onInkMuted)
            }
        }
    }
}
