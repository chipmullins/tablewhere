package com.chipmullins.tablewhere.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.data.UndoCenter
import com.chipmullins.tablewhere.data.Visit
import com.chipmullins.tablewhere.ui.components.CapTextScale
import com.chipmullins.tablewhere.ui.components.pressable
import com.chipmullins.tablewhere.ui.detail.PlaceDetailScreen
import com.chipmullins.tablewhere.ui.discover.DiscoverScreen
import com.chipmullins.tablewhere.ui.discover.FullMapScreen
import com.chipmullins.tablewhere.ui.group.CreateGroupScreen
import com.chipmullins.tablewhere.ui.group.GroupHomeScreen
import com.chipmullins.tablewhere.ui.group.LobbyScreen
import com.chipmullins.tablewhere.ui.lists.ListsScreen
import com.chipmullins.tablewhere.ui.onboarding.OnboardingScreen
import com.chipmullins.tablewhere.ui.settings.SettingsScreen
import com.chipmullins.tablewhere.ui.spin.SpinScreen
import com.chipmullins.tablewhere.ui.theme.Saffron
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.VisitFollowUp
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Screens pushed over a tab (iOS NavigationStack destinations and full-screen covers). */
sealed interface Route {
    data class Detail(val place: Place) : Route
    data object Settings : Route
    data object FullMap : Route
    data class Lobby(val sessionId: String) : Route
    data class CreateGroup(val place: Place? = null) : Route
}

/** Lets any screen push a route or go back. */
class Navigator {
    /** A pushed screen. [key] names its saved state: the same place opened twice is two screens. */
    data class Entry(val route: Route, val key: String = UUID.randomUUID().toString())

    val stack = mutableStateListOf<Entry>()
    /** Which way the next change slides: back comes from the left. */
    var goingBack = false
        private set
    fun push(r: Route) { goingBack = false; stack.add(Entry(r)) }
    fun pop() { goingBack = true; if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    /** Back to the tab itself. */
    fun clear() { goingBack = true; stack.clear() }
    fun replace(r: Route) { pop(); push(r) }

    companion object {
        /** Keeps the open screens through a rotation, or Android closing the app in the background. */
        val Saver = listSaver<Navigator, String>(
            save = { nav -> nav.stack.map { encode(it).toString() } },
            restore = { saved -> Navigator().apply { saved.forEach { s -> runCatching { decode(JSONObject(s)) }.getOrNull()?.let(stack::add) } } },
        )

        private fun encode(e: Entry): JSONObject {
            val o = JSONObject().put("key", e.key)
            when (val r = e.route) {
                is Route.Detail -> o.put("type", "detail").put("place", Prefs.placeJson(r.place))
                Route.Settings -> o.put("type", "settings")
                Route.FullMap -> o.put("type", "map")
                is Route.Lobby -> o.put("type", "lobby").put("id", r.sessionId)
                is Route.CreateGroup -> o.put("type", "create").putOpt("place", r.place?.let(Prefs::placeJson))
            }
            return o
        }

        private fun decode(o: JSONObject): Entry? {
            val route = when (o.getString("type")) {
                "detail" -> Route.Detail(Prefs.placeFrom(o.getJSONObject("place")))
                "settings" -> Route.Settings
                "map" -> Route.FullMap
                "lobby" -> Route.Lobby(o.getString("id"))
                "create" -> Route.CreateGroup(o.optJSONObject("place")?.let(Prefs::placeFrom))
                else -> return null
            }
            return Entry(route, o.getString("key"))
        }
    }
}

@Composable
fun RootScreen(model: AppViewModel) {
    val context = LocalContext.current
    val onboarded by model.prefs.didOnboard.state.collectAsState()
    val nav = rememberSaveable(saver = Navigator.Saver) { Navigator() }
    // Holds each tab's and screen's state (search, scroll, a half-filled plan) while another one is showing.
    val screens = rememberSaveableStateHolder()
    var visit by remember { mutableStateOf<Visit?>(null) }

    LaunchedEffect(Unit) { model.start() }

    // Hand-offs from links, notifications, the widget and spin results.
    LaunchedEffect(model.pendingGroupSessionId) {
        model.pendingGroupSessionId?.let { nav.clear(); nav.push(Route.Lobby(it)); model.pendingGroupSessionId = null }
    }
    LaunchedEffect(model.pendingPlanPlace) {
        model.pendingPlanPlace?.let { nav.push(Route.CreateGroup(it)); model.pendingPlanPlace = null }
    }
    LaunchedEffect(model.pendingNewPlan) {
        if (model.pendingNewPlan) { nav.push(Route.CreateGroup()); model.pendingNewPlan = false }
    }
    LaunchedEffect(model.pendingPlace) {
        model.pendingPlace?.let { nav.push(Route.Detail(it)); model.pendingPlace = null }
    }
    LaunchedEffect(model.checkVisit, onboarded) {
        if (model.checkVisit && onboarded) { visit = VisitFollowUp.due(context); model.checkVisit = false }
    }

    Box(Modifier.fillMaxSize().background(T.night)) {
        val top = nav.stack.lastOrNull()
        AnimatedContent(top, label = "route", transitionSpec = {
            val way = if (nav.goingBack) -1 else 1
            (slideInHorizontally { way * it / 6 } + fadeIn()) togetherWith (slideOutHorizontally { -way * it / 8 } + fadeOut())
        }) { entry ->
            if (entry == null) {
                val tab = model.selectedTab
                key(tab) { screens.SaveableStateProvider("tab-${tab.raw}") { TabContent(tab, model, nav) } }
            } else screens.SaveableStateProvider(entry.key) {
                when (val route = entry.route) {
                    is Route.Detail -> PlaceDetailScreen(model, nav, route.place)
                    Route.Settings -> SettingsScreen(model, nav)
                    Route.FullMap -> FullMapScreen(model, nav)
                    is Route.Lobby -> LobbyScreen(model, nav, route.sessionId)
                    is Route.CreateGroup -> CreateGroupScreen(model, nav, route.place)
                }
            }
        }
        // A closed screen's state goes with it.
        val open = nav.stack.map { it.key }
        val known = remember { mutableSetOf<String>() }
        LaunchedEffect(open) {
            (known - open.toSet()).forEach { screens.removeState(it) }
            known.clear()
            known.addAll(open)
        }
        BackHandler(enabled = nav.stack.isNotEmpty()) { nav.pop() }

        val route = top?.route
        val showsBar = route == null || route is Route.Detail || route is Route.Lobby
        UndoToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (showsBar) TabBarClearance + 8.dp else 16.dp))
        AnimatedVisibility(showsBar, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            // Capped like the system's own bar: very large text would push it off screen.
            CapTextScale(1.25f) {
                FloatingTabBar(model.selectedTab, Modifier.navigationBarsPadding().padding(bottom = 10.dp)) { tab ->
                    UndoCenter.dismiss()
                    nav.clear()
                    model.select(tab)
                }
            }
        }

        AnimatedVisibility(!onboarded, enter = fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            OnboardingScreen(model)
        }
        visit?.let { v -> HowWasItSheet(v) { visit = null } }
    }
}

@Composable
private fun TabContent(tab: AppTab, model: AppViewModel, nav: Navigator) {
    when (tab) {
        AppTab.DISCOVER -> DiscoverScreen(model, nav)
        AppTab.SPIN -> SpinScreen(model, nav)
        AppTab.LISTS -> ListsScreen(model, nav)
        AppTab.GROUP -> GroupHomeScreen(model, nav)
    }
}

/**
 * The floating dark pill tab bar (FloatingTabBar.swift): only the active tab
 * shows its name, on a saffron capsule.
 */
@Composable
fun FloatingTabBar(selection: AppTab, modifier: Modifier = Modifier, onSelect: (AppTab) -> Unit) {
    val p = T
    val haptics = LocalHapticFeedback.current
    data class Item(val tab: AppTab, val title: String, val icon: ImageVector, val active: ImageVector)
    val items = listOf(
        Item(AppTab.DISCOVER, "Discover", Icons.Outlined.Explore, Icons.Rounded.Explore),
        Item(AppTab.SPIN, "Spin", Icons.Rounded.AutoAwesome, Icons.Rounded.AutoAwesome),
        Item(AppTab.LISTS, "Lists", Icons.Outlined.FavoriteBorder, Icons.Rounded.Favorite),
        Item(AppTab.GROUP, "Group", Icons.Outlined.Group, Icons.Rounded.Group),
    )
    // Shapes are drawn directly (background(color, shape)), not through clip
    // layers: on some phones the clipped saffron capsule stopped drawing after
    // a tab switch, leaving the selected tab black.
    Row(
        modifier.shadow(17.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f))
            .background(p.ink, CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape).padding(6.dp)
            .semantics { contentDescription = "Tabs" },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val on = selection == item.tab
            key(item.tab) {
            Row(
                Modifier
                    .pressable {
                        if (!on) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(item.tab) }
                    }
                    .heightIn(min = 48.dp).widthIn(min = 48.dp)
                    .drawBehind { if (on) drawRoundRect(Saffron, cornerRadius = CornerRadius(size.height / 2)) }
                    .semantics { contentDescription = item.title; selected = on }
                    .padding(horizontal = if (on) 18.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(if (on) item.active else item.icon, null, tint = if (on) p.onSaffron else p.onInk, modifier = Modifier.size(22.dp))
                if (on) {
                    Spacer(Modifier.width(8.dp))
                    Text(item.title, style = body(14, FontWeight.Bold), color = p.onSaffron, maxLines = 1)
                }
            }
            }
        }
    }
}

/** "Blacklisted Sora · Undo", above the tab bar, for a few seconds. */
@Composable
fun UndoToastHost(modifier: Modifier = Modifier) {
    val toast by UndoCenter.toast.collectAsState()
    val scope = rememberCoroutineScope()
    val p = T
    LaunchedEffect(toast?.id) {
        val id = toast?.id ?: return@LaunchedEffect
        delay(5_000)
        UndoCenter.dismiss(id)
    }
    AnimatedVisibility(toast != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
        val t = toast ?: return@AnimatedVisibility
        Row(
            Modifier.padding(horizontal = 24.dp).clip(CircleShape).background(p.ink).padding(start = 18.dp, end = 6.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t.message, style = body(14, FontWeight.SemiBold), color = p.onInk, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
            if (t.undo != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.clip(CircleShape).pressable {
                    val undo = t.undo
                    UndoCenter.dismiss(t.id)
                    scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { undo() } }
                }.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text("Undo", style = body(14, FontWeight.Bold), color = p.saffron)
                }
            }
        }
    }
}
