package com.chipmullins.tablewhere.ui.spin

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.data.CityFilter
import com.chipmullins.tablewhere.data.HomeRecipe
import com.chipmullins.tablewhere.data.Metro
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.data.UndoCenter
import com.chipmullins.tablewhere.data.filtered
import com.chipmullins.tablewhere.group.UsageStats
import com.chipmullins.tablewhere.maps.MapKitMap
import com.chipmullins.tablewhere.maps.MapPin
import com.chipmullins.tablewhere.maps.MapRegion
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.Hint
import com.chipmullins.tablewhere.ui.common.HintCard
import com.chipmullins.tablewhere.ui.common.LocationPickerSheet
import com.chipmullins.tablewhere.ui.common.SearchFiltersSheet
import com.chipmullins.tablewhere.ui.components.Badge
import com.chipmullins.tablewhere.ui.components.CapTextScale
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.FloatingPill
import com.chipmullins.tablewhere.ui.components.SheetGrabber
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.lists.CityMenu
import com.chipmullins.tablewhere.ui.lists.RecipeForm
import com.chipmullins.tablewhere.ui.theme.Outfit
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.ui.theme.display
import com.chipmullins.tablewhere.widget.WidgetUpdater
import java.time.LocalTime
import org.json.JSONObject

/** A pick that landed. `spunFrom`: how many were on the wheel. */
data class SpinResult(val place: Place, val spunFrom: Int, val isHome: Boolean, val isPickedWheel: Boolean = false,
    /** What the wheel was set to when it landed. Changing any of it closes the pick. */
    val wheelKey: String = "") {
    companion object {
        val Saver: Saver<SpinResult?, String> = Saver(
            save = { r ->
                r?.let {
                    JSONObject().put("place", Prefs.placeJson(it.place)).put("from", it.spunFrom).put("home", it.isHome)
                        .put("picked", it.isPickedWheel).put("key", it.wheelKey).toString()
                }
            },
            restore = { s ->
                runCatching {
                    val o = JSONObject(s)
                    SpinResult(Prefs.placeFrom(o.getJSONObject("place")), o.getInt("from"), o.getBoolean("home"), o.getBoolean("picked"), o.getString("key"))
                }.getOrNull()
            },
        )
    }
}

/**
 * Spin's home (SpinView.swift): the map on the top half with floating pills,
 * and a sheet with "Tonight?", Eat out / Eat in, the source, and the big
 * Spin button. A pick takes over the screen (SpinResultScreen).
 */
@Composable
fun SpinScreen(model: AppViewModel, nav: Navigator) {
    val context = LocalContext.current
    val saved by model.saved.collectAsState()
    val areas by model.areas.collectAsState()
    val recipes by model.recipes.collectAsState()
    val recent by model.recentSpins.collectAsState()
    val blocked by model.blockedPlaces.collectAsState()
    val blockedCats by model.blockedCategories.collectAsState()
    val noFast by model.prefs.excludeFastFood.state.collectAsState()
    val noSweets by model.prefs.excludeCoffeeAndSweets.state.collectAsState()
    val localOnly by model.prefs.localOnly.state.collectAsState()
    val bars by model.prefs.includeBars.state.collectAsState()
    val useReveal by model.prefs.spinReveal.state.collectAsState()

    var showFilters by remember { mutableStateOf(false) }
    var showLocation by remember { mutableStateOf(false) }
    var showAddRecipe by remember { mutableStateOf(false) }
    var showWheelEditor by remember { mutableStateOf(false) }
    // Kept while details or another tab is open, so Back returns to the pick.
    var result by rememberSaveable(stateSaver = SpinResult.Saver) { mutableStateOf<SpinResult?>(null) }
    // Picked, but the reel or reveal is still playing.
    var landing by rememberSaveable(stateSaver = SpinResult.Saver) { mutableStateOf<SpinResult?>(null) }
    var reveal by remember { mutableStateOf<List<String>?>(null) }
    var spinning by remember { mutableStateOf(false) }
    var reelName by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val (cLat, cLon) = model.center
    val rules = remember(blocked, blockedCats, recent, noFast, noSweets, localOnly, bars, model.spinSource, model.radiusMiles) {
        model.rules(recent.toSet(), if (model.spinSource == SpinSource.NEARBY) model.radiusMeters else null)
            // A coffee shop you saved yourself still spins.
            .let { if (model.spinSource != SpinSource.NEARBY) it.copy(excludeCoffeeAndSweets = false, includeBars = true) else it }
    }
    val pool: List<Place> = run {
        val skipped = model.skippedForNowIds
        if (model.eatIn) return@run recipes.map { it.asSpinItem }.filter { it.id !in skipped }
        val source = when (model.spinSource) {
            SpinSource.NEARBY -> model.places
            SpinSource.PICKED -> return@run model.pickedWheel
            else -> saved.filter { it.list == model.spinSource.savedList && !it.skipInSpins }
                .filtered(model.listCity, cLat, cLon, areas).map { it.asPlace(cLat, cLon) }
        }
        Randomizer.eligible(source, rules).filter { it.id !in skipped }
    }
    val isPickedWheel = !model.eatIn && model.spinSource == SpinSource.PICKED
    val minimum = if (isPickedWheel) 2 else 1

    // Where you are counts only if you chose the place: walking around doesn't close your pick.
    val wheelKey = listOf(model.eatIn, model.spinSource, model.listCity, model.chosenLocation?.id ?: "here", model.radiusMiles,
        model.pickedWheel.joinToString(",") { it.id }).joinToString("|")

    /** The reel or reveal is done: show the pick. */
    fun land() {
        val landed = landing ?: return
        landing = null
        val pick = landed.place
        if (!pick.id.startsWith("typed|") && !HomeRecipe.isRecipe(pick)) model.actions.recordSpin(pick)
        UsageStats.record(context, if (landed.isHome) UsageStats.Stat.EAT_IN_SPINS else UsageStats.Stat.SPINS)
        if (!landed.isHome && !pick.id.startsWith("typed|")) { model.prefs.tonightsPick = pick; WidgetUpdater.refresh(context) }
        result = landed
    }

    fun spin(from: List<Place> = pool) {
        message = null
        if (from.size < minimum) { message = "Nothing to spin. Try a bigger radius or fewer filters."; return }
        val pick = if (isPickedWheel || model.eatIn) from.random() else Randomizer.pick(from, rules) ?: from.random()
        landing = SpinResult(pick, from.size, model.eatIn, isPickedWheel, wheelKey)
        if (useReveal) reveal = from.map { it.name }.shuffled().take(14) else spinning = true
    }

    // Rotated or left while it was spinning: the pick is already made, so show it.
    LaunchedEffect(Unit) { if (landing != null && reveal == null && !spinning) land() }
    // Changing where or what you spin closes an old pick.
    LaunchedEffect(wheelKey) { if (result != null && result?.wheelKey != wheelKey) result = null }
    // Back closes the pick (or stops the reveal) before it leaves Spin.
    BackHandler(result != null) { result = null }
    BackHandler(reveal != null) { reveal = null; landing = null }

    // "Spin for it" / widget / shortcut.
    LaunchedEffect(model.pendingSpin, pool.size, model.hasSearched) {
        if (model.pendingSpin) result = null
        if (model.pendingSpin && (pool.size >= minimum || (model.spinSource != SpinSource.NEARBY || model.hasSearched))) {
            model.pendingSpin = false
            if (pool.size >= minimum) spin()
        }
    }

    // The quick reel (Full-screen spin off).
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        val names = pool.map { it.name }.shuffled().ifEmpty { listOf("…") }
        var wait = 50L
        var i = 0
        while (wait < 260) { reelName = names[i % names.size]; i++; kotlinx.coroutines.delay(wait); wait = (wait * 1.18).toLong() }
        spinning = false
        reelName = null
        land()
    }

    Box(Modifier.fillMaxSize().background(T.night)) {
        AnimatedContent(result, label = "spin", transitionSpec = { (fadeIn() + slideInVertically { it / 8 }) togetherWith fadeOut() }) { r ->
            if (r != null) {
                SpinResultScreen(model, nav, r,
                    onClose = { result = null },
                    onSpinAgain = { result = null; spin() },
                    onNotTonight = {
                        model.skipForNow(r.place)
                        UndoCenter.show("Skipping ${r.place.name} tonight") { model.unskipForNow(r.place) }
                        val rest = pool.filter { it.id != r.place.id }
                        result = null
                        if (rest.isEmpty()) message = if (model.eatIn) "That was the last one. Maybe it’s a takeout night: switch to Eat out."
                            else "That was the last one. Try a bigger radius or another list."
                        else spin(rest)
                    },
                    onBlacklist = {
                        val place = r.place
                        if (isPickedWheel) model.togglePicked(place)
                        model.actions.block(place) { if (isPickedWheel && model.pickedWheel.none { it.id == place.id }) model.togglePicked(place) }
                        result = null
                    },
                )
            } else {
                Home(model, nav, pool, minimum, spinning, reelName, message,
                    onSpin = { spin() }, onFilters = { showFilters = true }, onLocation = { showLocation = true },
                    onAddRecipe = { showAddRecipe = true }, onEditWheel = { showWheelEditor = true }, saved = saved.map { it })
            }
        }
        reveal?.let { names -> SpinReveal(names, landing?.place?.name ?: "") { reveal = null; land() } }
    }
    if (showFilters) SearchFiltersSheet(model, onChangeLocation = { showFilters = false; showLocation = true }) { showFilters = false }
    if (showLocation) LocationPickerSheet(model) { showLocation = false }
    if (showAddRecipe) RecipeForm(model, null) { showAddRecipe = false }
    if (showWheelEditor) WheelEditorSheet(model) { showWheelEditor = false }
}

@Composable
private fun Home(
    model: AppViewModel, nav: Navigator, pool: List<Place>, minimum: Int, spinning: Boolean, reelName: String?, message: String?,
    onSpin: () -> Unit, onFilters: () -> Unit, onLocation: () -> Unit, onAddRecipe: () -> Unit, onEditWheel: () -> Unit,
    saved: List<com.chipmullins.tablewhere.data.SavedPlace>,
) {
    val p = T
    val (cLat, cLon) = model.center
    val opensFullMap = !model.eatIn && model.spinSource == SpinSource.NEARBY
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mapHeight = maxOf(260.dp, maxHeight * 0.5f)
        // Hero: the map with your places, or (Eat in) a warm kitchen card.
        Box(Modifier.fillMaxWidth().height(mapHeight)) {
            if (model.eatIn) {
                Box(Modifier.fillMaxSize().background(p.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Kitchen, null, tint = p.accentText.copy(alpha = 0.35f), modifier = Modifier.size(64.dp).offset(y = (-10).dp))
                }
            } else {
                MapKitMap(Modifier.fillMaxSize(), MapRegion(cLat, cLon, maxOf(1.0, model.radiusMiles * 2.4)),
                    pins = pool.filter { !it.id.startsWith("typed|") }.take(40).map { MapPin.of(it) },
                    radiusMeters = if (model.spinSource == SpinSource.NEARBY) model.radiusMeters else null,
                    interactive = false, fitKey = if (model.spinSource != SpinSource.NEARBY) model.spinSource to pool.size else null,
                    paddingBottom = 40)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(mapHeight - 40.dp).then(if (opensFullMap) Modifier.clickable { nav.push(Route.FullMap) } else Modifier))
            SpinSheet(model, pool, minimum, spinning, reelName, message, onSpin, onAddRecipe, onEditWheel, saved)
        }
        if (!model.eatIn) Pills(model, onFilters, onLocation, Modifier.statusBarsPadding().padding(top = 8.dp))
    }
}

@Composable
private fun Pills(model: AppViewModel, onFilters: () -> Unit, onLocation: () -> Unit, modifier: Modifier) {
    val p = T
    val noFast by model.prefs.excludeFastFood.state.collectAsState()
    val localOnly by model.prefs.localOnly.state.collectAsState()
    val active = (if (model.cuisines.isEmpty()) 0 else 1) + (if (model.diet == com.chipmullins.tablewhere.core.DietFilter.NONE) 0 else 1) +
        (if (noFast) 1 else 0) + (if (localOnly) 1 else 0)
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FloatingPill(Modifier.weight(1f), onClick = onLocation) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (model.isUsingCurrentLocation) Icons.Rounded.MyLocation else Icons.Rounded.LocationOn, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (model.spinSource == SpinSource.NEARBY) "${model.locationName} · ${com.chipmullins.tablewhere.ui.common.Radii.label(model.radiusMiles)}" else model.locationName,
                    style = body(14, FontWeight.SemiBold), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (model.spinSource == SpinSource.NEARBY) {
            Box {
                Box(Modifier.size(48.dp).shadow(9.dp, CircleShape).clip(CircleShape).background(p.floating).pressable(onClick = onFilters), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tune, "Filters", tint = p.text)
                }
                if (active > 0) Badge(active, Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

@Composable
private fun SpinSheet(
    model: AppViewModel, pool: List<Place>, minimum: Int, spinning: Boolean, reelName: String?, message: String?,
    onSpin: () -> Unit, onAddRecipe: () -> Unit, onEditWheel: () -> Unit, saved: List<com.chipmullins.tablewhere.data.SavedPlace>,
) {
    val p = T
    val recipes by model.recipes.collectAsState()
    val noFast by model.prefs.excludeFastFood.state.collectAsState()
    Column(
        Modifier.fillMaxWidth().heightIn(min = 600.dp)
            .shadow(15.dp, RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
            .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet)).background(p.night)
            .padding(horizontal = 24.dp).padding(top = 12.dp, bottom = TabBarClearance + 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        SheetGrabber(Modifier.align(Alignment.CenterHorizontally))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Tonight?", style = display(28, (-0.5).sp), color = p.text, modifier = Modifier.weight(1f))
            Text(countLine(model, pool.size), style = body(13, FontWeight.Medium), color = p.muted)
        }
        SleekSegmented("Eat out or in", listOf("Eat out" to false, "Eat in" to true), model.eatIn) { model.eatIn = it }
        if (model.eatIn) {
            if (recipes.isEmpty()) EmptyState("What do you make at home?", "Add a few go-to meals, like tacos or spaghetti. Then spin to pick tonight’s.",
                primary = "Add a meal" to onAddRecipe)
            else Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).background(p.surface).padding(horizontal = 16.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Kitchen, null, tint = p.accentText)
                Spacer(Modifier.width(10.dp))
                Text(plural(recipes.size, "home meal"), style = body(15, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
                Row(Modifier.clickable(onClick = onAddRecipe).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Add, null, tint = p.accentText, modifier = Modifier.size(18.dp)); Text("Add", style = body(14, FontWeight.Bold), color = p.accentText)
                }
                Text("Edit", style = body(14, FontWeight.Bold), color = p.accentText,
                    modifier = Modifier.clickable { model.showHomeList = true; model.select(AppTab.LISTS) }.padding(10.dp))
            }
        } else {
            SleekSegmented("Pick from", SpinSource.entries.map { it.label to it }, model.spinSource, height = 36.dp) { model.spinSource = it }
            when (model.spinSource) {
                SpinSource.NEARBY -> {}
                SpinSource.PICKED -> PickedWheelSummary(model, onEditWheel)
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CityMenu(model, saved.filter { it.list == model.spinSource.savedList })
                    Chip("No fast food", noFast) { model.prefs.excludeFastFood.value = !noFast }
                }
            }
            if (LocalTime.now().hour >= 22 || LocalTime.now().hour < 4) {
                Text("It’s late: many places may be closed. Check hours before you go.", style = body(13), color = p.muted)
            }
        }

        CapTextScale(1.3f) { SpinButton(enabled = pool.size >= minimum && !spinning, spinning = spinning, reelName = reelName, onClick = onSpin) }
        Text(message ?: if (pool.size < minimum) emptyText(model) else footnote(model, pool.size),
            style = body(13), color = p.muted, modifier = Modifier.align(Alignment.CenterHorizontally))
        if (!model.eatIn) { HintCard(Hint.SPIN_FIRST); HintCard(Hint.MY_WHEEL); HintCard(Hint.EAT_IN) }
    }
}

/**
 * SpinView.spinButton: a 150 dp saffron circle with sparkles over "Spin",
 * a soft saffron ring around it and a warm glow. While the quick reel runs,
 * the names roll by in big type above it (reelLine).
 */
@Composable
private fun SpinButton(enabled: Boolean, spinning: Boolean, reelName: String?, onClick: () -> Unit) {
    val p = T
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (reelName != null) {
            Text(reelName, style = display(26), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(min = 56.dp).padding(bottom = 12.dp))
        }
        Box(
            Modifier.padding(vertical = 18.dp).size(174.dp).background(p.accentSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(150.dp)
                    .shadow(if (enabled) 20.dp else 0.dp, CircleShape, ambientColor = p.saffron, spotColor = p.saffron)
                    .clip(CircleShape).background(p.saffron)
                    .then(if (enabled || spinning) Modifier else Modifier.alpha(0.4f))
                    .pressable(enabled, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = p.onSaffron, modifier = Modifier.size(32.dp))
                    Text(if (spinning) "Spinning" else "Spin", color = p.onSaffron, maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(fontFamily = Outfit, fontWeight = FontWeight.ExtraBold,
                            fontSize = if (spinning) 22.sp else 30.sp))
                }
            }
        }
    }
}

private fun countLine(model: AppViewModel, count: Int): String = when {
    model.eatIn -> plural(count, "meal")
    model.spinSource == SpinSource.NEARBY -> if (!model.hasSearched || (model.isLoading && count == 0)) "Looking nearby…" else "${plural(count, "place")} nearby"
    model.spinSource == SpinSource.PICKED -> "$count on your wheel"
    model.spinSource == SpinSource.FAVORITES -> plural(count, "favorite")
    else -> "$count to try"
}

private fun footnote(model: AppViewModel, count: Int): String {
    if (model.eatIn) {
        val skipped = model.skippedForNowIds.count { it.startsWith(HomeRecipe.ID_PREFIX) }
        return if (skipped > 0) "$skipped not tonight · Picks any of your meals" else "Picks any of your home meals"
    }
    if (model.spinSource == SpinSource.PICKED) return if (count < 2) "Add at least 2 to spin" else "Spins exactly what’s on your wheel"
    val parts = mutableListOf<String>()
    if (model.excludeFastFood) parts += "No fast food"
    if (model.localOnly) parts += "Local spots only"
    val skipped = model.skippedForNowIds.size
    if (skipped > 0) parts += "$skipped left out"
    parts += "Skips places you’ve had lately"
    return parts.joinToString(" · ")
}

private fun emptyText(model: AppViewModel): String {
    if (model.eatIn) return if (model.recipes.value.isEmpty()) "Add a few meals first" else "Nothing left for tonight"
    return when (model.spinSource) {
        SpinSource.NEARBY -> when {
            model.location.isDenied.value && model.isUsingCurrentLocation -> "Location is off. Pick a city above"
            !model.hasLocation -> "Pick a location above"
            model.errorMessage != null -> "Can’t reach Apple Maps. Check your connection"
            model.isLoading || !model.hasSearched -> "Finding places nearby…"
            else -> "No places in range. Try a bigger radius"
        }
        SpinSource.PICKED -> "Add a few places to your wheel"
        SpinSource.FAVORITES -> if (model.listCity == CityFilter.All) "Heart some favorites first" else "No favorites around here yet"
        SpinSource.INTERESTED -> if (model.listCity == CityFilter.All) "Bookmark places to try first" else "Nothing saved around here yet"
    }
}

