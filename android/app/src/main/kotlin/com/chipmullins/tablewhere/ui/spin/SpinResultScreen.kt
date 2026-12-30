package com.chipmullins.tablewhere.ui.spin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.maps.DriveTimes
import com.chipmullins.tablewhere.maps.MapKitMap
import com.chipmullins.tablewhere.maps.MapRegion
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.core.PickReasons
import com.chipmullins.tablewhere.ui.components.IconAction
import com.chipmullins.tablewhere.ui.components.ReasonPills
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.components.plural
import com.chipmullins.tablewhere.ui.theme.Outfit
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.SaffronStatusBar
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.PlaceLinks
import com.chipmullins.tablewhere.util.VisitFollowUp
import kotlin.math.roundToInt

/**
 * The pick, full screen (SpinResultView.swift): saffron header "THE WHEEL
 * PICKED", icon actions, "Let's go · N min drive", "Make it a group plan",
 * "See details", and "Not tonight · spin again". Eat in shows the meal.
 */
@Composable
fun SpinResultScreen(
    model: AppViewModel, nav: Navigator, result: SpinResult,
    onClose: () -> Unit, onSpinAgain: () -> Unit, onNotTonight: () -> Unit, onBlacklist: () -> Unit,
) {
    val context = LocalContext.current
    val p = T
    val place = result.place
    val isTyped = place.id.startsWith("typed|")
    val saved by model.saved.collectAsState()
    val recipes by model.recipes.collectAsState()
    val onList = saved.firstOrNull { it.placeId == place.id }?.list
    var driveMinutes by remember(place.id) { mutableStateOf<Int?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var appeared by remember { mutableStateOf(false) }
    val appear by animateFloatAsState(if (appeared) 1f else 0f, label = "appear")

    LaunchedEffect(place.id) {
        appeared = true
        if (result.isHome || isTyped) return@LaunchedEffect
        val from = model.location.coordinate.value ?: model.center
        driveMinutes = DriveTimes.minutes(context, from.first, from.second, place.latitude, place.longitude)
    }

    // Why it was picked: your lists, your filters, how many were on the wheel.
    // Only for nearby spins (your own wheel spins exactly what you chose).
    val reasons = if (result.isHome || isTyped || result.isPickedWheel) emptyList() else PickReasons.solo(
        place.name, place.category, onFavorites = onList == SavedList.FAVORITES, onToTry = onList == SavedList.INTERESTED,
        cuisines = model.cuisines, diet = model.diet, noFastFood = model.excludeFastFood,
        localOnly = model.localOnly, poolSize = result.spunFrom)
    val subtitle = when {
        result.isHome -> recipes.firstOrNull { it.asSpinItem.id == place.id }?.note?.ifEmpty { null } ?: "Picked from ${plural(result.spunFrom, "meal")}"
        isTyped -> "From your wheel · picked from ${result.spunFrom}"
        // "Out of 24 places" is one of the reasons, so it isn't repeated here.
        reasons.isNotEmpty() -> "${place.category} · ${place.distanceLabel}"
        else -> "${place.category} · ${place.distanceLabel} · picked from ${plural(result.spunFrom, "place")}"
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(p.night)) {
        val screenHeight = maxHeight
        val headerHeight = (screenHeight * 0.44f).coerceIn(300.dp, 380.dp) + 40.dp
        val scroll = rememberScrollState()
        val headerBottom = with(LocalDensity.current) { (headerHeight - 60.dp).toPx() }
        val headerShows by remember(headerBottom) { derivedStateOf { scroll.value < headerBottom } }
        SaffronStatusBar(headerShows)
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            // Header
            Box(Modifier.fillMaxWidth().height(headerHeight).background(p.saffron)) {
                if (!result.isHome && !isTyped) {
                    MapKitMap(Modifier.fillMaxSize().alpha(0.18f), MapRegion(place.latitude, place.longitude, 1.0), interactive = false)
                }
                Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 24.dp)) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = p.onSaffron, modifier = Modifier.size(14.dp))
                        Text(if (result.isHome) "  TONIGHT YOU’RE MAKING" else "  THE WHEEL PICKED",
                            style = body(12, FontWeight.Bold).copy(letterSpacing = 1.8.sp), color = p.onSaffron, modifier = Modifier.weight(1f))
                        val chip = Color.White.copy(alpha = 0.6f)
                        if (!result.isHome && !isTyped) RoundIconButton("Share your pick", Icons.Rounded.Share, background = chip, bordered = false, tint = p.onSaffron) {
                            com.chipmullins.tablewhere.util.ShareCard.start(context, place, com.chipmullins.tablewhere.util.ShareCard.Kind.Spin)
                        }
                        RoundIconButton("Spin again", Icons.Rounded.Refresh, background = chip, bordered = false, tint = p.onSaffron, onClick = onSpinAgain)
                        RoundIconButton("Back to Spin", Icons.Rounded.Close, background = chip, bordered = false, tint = p.onSaffron, onClick = onClose)
                    }
                    Spacer(Modifier.weight(1f))
                    Column(
                        Modifier.offset { IntOffset(dragX.roundToInt(), ((1 - appear) * 14 * density).roundToInt()) }.alpha(appear)
                            .then(if (!result.isHome && !isTyped) Modifier.clickable { nav.push(Route.Detail(place)) } else Modifier)
                            .then(if (result.isHome) Modifier.pointerInput(place.id) {
                                detectHorizontalDragGestures(onDragEnd = {
                                    val skip = dragX < -100 * density
                                    dragX = 0f
                                    if (skip) onNotTonight()
                                }) { _, amount -> dragX = minOf(0f, dragX + amount) }
                            } else Modifier)
                            .padding(bottom = 56.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(place.name, color = p.onSaffron, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(fontFamily = Outfit, fontWeight = FontWeight.ExtraBold, fontSize = if (place.name.length > 22) 40.sp else 52.sp,
                                letterSpacing = (-2).sp, lineHeight = if (place.name.length > 22) 42.sp else 52.sp))
                        Text(subtitle, style = body(15, FontWeight.Medium), color = p.onSaffron)
                        ReasonPills(reasons, Modifier.padding(top = 2.dp))
                    }
                }
                if (dragX < -24 * LocalDensity.current.density) {
                    Text("Not tonight", style = body(13, FontWeight.Bold), color = p.onSaffron,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp))
                }
            }
            // Actions sheet
            Column(
                Modifier.fillMaxWidth().offset(y = (-32).dp).heightIn(min = screenHeight - headerHeight + 32.dp)
                    .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet)).background(p.night)
                    .padding(horizontal = 24.dp).padding(top = 28.dp, bottom = TabBarClearance + 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                when {
                    result.isHome -> {
                        val link = place.websiteUrl
                        if (link != null) SleekButton("Open the recipe", icon = Icons.Rounded.MenuBook) { PlaceLinks.open(context, link) }
                        SleekButton("Sounds good", kind = if (link == null) SleekKind.INK else SleekKind.PLAIN, height = if (link == null) 60.dp else 52.dp, onClick = onClose)
                    }
                    isTyped -> SleekButton("Spin again", onClick = onSpinAgain)
                    else -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            IconAction("Call", Icons.Rounded.Phone, enabled = place.phoneNumber != null) { PlaceLinks.call(context, place) }
                            IconAction("Favorite", if (onList == SavedList.FAVORITES) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                isOn = onList == SavedList.FAVORITES) { model.actions.toggle(place, SavedList.FAVORITES) }
                            IconAction("Try later", if (onList == SavedList.INTERESTED) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                isOn = onList == SavedList.INTERESTED) { model.actions.toggle(place, SavedList.INTERESTED) }
                            IconAction("Blacklist", Icons.Rounded.Block, onClick = onBlacklist)
                        }
                        SleekButton(driveMinutes?.let { "Let’s go · $it min drive" } ?: "Let’s go", icon = Icons.Rounded.Navigation) {
                            PlaceLinks.directions(context, place)
                            VisitFollowUp.record(context, place)
                        }
                        if (GroupService.isConfigured) SleekRow(Icons.Rounded.Group, "Make it a group plan", subtitle = "Send the link, pick a time") {
                            model.startPlan(place)
                        }
                        Text("See details", style = body(14, FontWeight.SemiBold), color = p.muted,
                            modifier = Modifier.align(Alignment.CenterHorizontally).clickable { nav.push(Route.Detail(place)) }.padding(12.dp))
                    }
                }
                Text(if (result.isHome) "Missing something? Not tonight · spin again" else "Not tonight · spin again",
                    style = body(15, FontWeight.SemiBold).copy(textDecoration = TextDecoration.Underline), color = p.accentText, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onNotTonight).padding(12.dp))
            }
        }
    }
}
