package com.chipmullins.tablewhere.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.data.CityFilter
import com.chipmullins.tablewhere.data.HomeRecipe
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.filtered
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.PlaceRow
import com.chipmullins.tablewhere.ui.common.enumSaver
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.TabBarClearance
import com.chipmullins.tablewhere.ui.theme.body

private enum class ListTab(val title: String) { FAVORITES("Favorites"), INTERESTED("To try"), HOME("Home"), BLACKLIST("Blacklist") }

/** Lists (ListsView.swift): Favorites, To try, Home meals, Blacklist, with metro areas. */
@Composable
fun ListsScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val saved by model.saved.collectAsState()
    val areas by model.areas.collectAsState()
    val recipes by model.recipes.collectAsState()
    val blocked by model.blockedPlaces.collectAsState()
    val blockedCats by model.blockedCategories.collectAsState()
    var tab by rememberSaveable(stateSaver = enumSaver()) { mutableStateOf(ListTab.FAVORITES) }
    var addPlace by remember { mutableStateOf(false) }
    var editRecipe by remember { mutableStateOf<HomeRecipe?>(null) }
    var addRecipe by remember { mutableStateOf(false) }
    LaunchedEffect(model.showHomeList) { if (model.showHomeList) { tab = ListTab.HOME; model.showHomeList = false } }

    val (cLat, cLon) = model.center
    val favorites = saved.filter { it.list == SavedList.FAVORITES }
    val toTry = saved.filter { it.list == SavedList.INTERESTED }
    fun counts(t: ListTab) = when (t) {
        ListTab.FAVORITES -> favorites.size; ListTab.INTERESTED -> toTry.size; ListTab.HOME -> recipes.size
        ListTab.BLACKLIST -> blocked.size + blockedCats.size
    }

    LazyColumn(Modifier.fillMaxSize().background(p.night), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = TabBarClearance + 32.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ScreenTitle("Your lists")
                SleekSegmented("Lists", ListTab.entries.map { "${it.title} ${counts(it)}" to it }, tab, height = 36.dp) { tab = it }
                Spacer(Modifier.height(4.dp))
            }
        }
        when (tab) {
            ListTab.FAVORITES, ListTab.INTERESTED -> {
                val list = if (tab == ListTab.FAVORITES) SavedList.FAVORITES else SavedList.INTERESTED
                val items = if (tab == ListTab.FAVORITES) favorites else toTry
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        CityMenu(model, items)
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.clip(RoundedCornerShape(Radius.small)).clickable { addPlace = true }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Add, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            Text(" Add a place", style = body(14, FontWeight.Bold), color = p.accentText)
                        }
                    }
                }
                val shown = items.filtered(model.listCity, cLat, cLon, areas)
                if (items.isEmpty()) item {
                    EmptyState(
                        if (tab == ListTab.FAVORITES) "No favorites yet" else "Nothing to try yet",
                        if (tab == ListTab.FAVORITES) "Tap the heart on any place to keep it here. Then spin just your favorites."
                        else "Bookmark places you want to try. Spin them when you can’t decide.",
                        icon = if (tab == ListTab.FAVORITES) Icons.Rounded.Favorite else Icons.Rounded.Bookmark,
                    )
                } else if (shown.isEmpty()) item {
                    EmptyState("Nothing around here", "Your ${list.title} are in other areas.", primary = "Show all areas" to { model.listCity = CityFilter.All })
                } else {
                    item {
                        SleekButton("Spin my ${list.title.lowercase()}", kind = SleekKind.SAFFRON, height = 52.dp, icon = Icons.Rounded.AutoAwesome) {
                            model.eatIn = false
                            model.spinSource = if (list == SavedList.FAVORITES) SpinSource.FAVORITES else SpinSource.INTERESTED
                            model.pendingSpin = true
                            model.select(AppTab.SPIN)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    items(shown, key = { it.placeId }) { item ->
                        val place = item.asPlace(cLat, cLon)
                        PlaceRow(place, subtitle = buildString {
                            append(place.category)
                            if (!item.isCustom || item.hasExactLocation) append(" · ${place.distanceLabel}")
                            if (item.city.isNotEmpty()) append(" · ${item.city}")
                            if (item.isCustom) append(" · added by you")
                        }, onClick = { nav.push(Route.Detail(place)) }) {
                            if (item.skipInSpins) Icon(Icons.Rounded.VisibilityOff, "Left out of spins", tint = p.muted, modifier = Modifier.padding(8.dp))
                            Icon(Icons.Rounded.Delete, "Remove ${item.name}", tint = p.muted,
                                modifier = Modifier.clickable { model.actions.removeLater(item) }.padding(10.dp))
                        }
                    }
                }
            }
            ListTab.HOME -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                        SectionLabel("What you make", Modifier.weight(1f))
                        Row(Modifier.clickable { addRecipe = true }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Add, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            Text(" Add a meal", style = body(14, FontWeight.Bold), color = p.accentText)
                        }
                    }
                }
                if (recipes.isEmpty()) item {
                    EmptyState("Cooking tonight?", "Add the meals you make at home. Then switch Spin to Eat in and let the wheel pick dinner.",
                        icon = Icons.Rounded.Kitchen, primary = "Add a meal" to { addRecipe = true })
                } else {
                    item {
                        SleekButton("Spin what to make", kind = SleekKind.SAFFRON, height = 52.dp, icon = Icons.Rounded.AutoAwesome) {
                            model.eatIn = true; model.pendingSpin = true; model.select(AppTab.SPIN)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    items(recipes, key = { it.recipeId }) { r ->
                        Row(Modifier.fillMaxWidth().clickable { editRecipe = r }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, style = body(16, FontWeight.Bold), color = p.text)
                                if (r.note.isNotEmpty()) Text(r.note, style = body(13), color = p.muted, maxLines = 1)
                            }
                            if (r.link != null) Icon(Icons.Rounded.Link, "Has a recipe link", tint = p.muted, modifier = Modifier.padding(8.dp))
                            Icon(Icons.Rounded.Delete, "Delete ${r.name}", tint = p.muted, modifier = Modifier.clickable { model.actions.deleteRecipe(r) }.padding(10.dp))
                        }
                    }
                    item { Text("Tap a meal to edit it.", style = body(13), color = p.muted, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
            ListTab.BLACKLIST -> {
                if (blocked.isEmpty() && blockedCats.isEmpty()) item {
                    EmptyState("A dead end, for now", "Nothing blacklisted. Blacklisted places and categories never come up in Discover or spins.", icon = Icons.Rounded.Block)
                } else {
                    if (blockedCats.isNotEmpty()) {
                        item { SectionLabel("Categories", Modifier.padding(vertical = 8.dp)) }
                        items(blockedCats, key = { "c" + it.name }) { c -> BlockedRow("All ${c.name}") { model.actions.unblock(c) } }
                    }
                    if (blocked.isNotEmpty()) {
                        item { SectionLabel("Places", Modifier.padding(vertical = 8.dp)) }
                        items(blocked, key = { "p" + it.placeId }) { b -> BlockedRow(b.name) { model.actions.unblock(b) } }
                    }
                }
            }
        }
    }
    if (addPlace) CustomPlaceForm(model, if (tab == ListTab.INTERESTED) SavedList.INTERESTED else SavedList.FAVORITES) { addPlace = false }
    if (addRecipe) RecipeForm(model, null) { addRecipe = false }
    editRecipe?.let { r -> RecipeForm(model, r) { editRecipe = null } }
}

@Composable
private fun BlockedRow(title: String, onRestore: () -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.surfaceHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Block, null, tint = p.muted, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(title, style = body(16, FontWeight.SemiBold), color = p.text, modifier = Modifier.weight(1f))
        Row(Modifier.clickable(onClick = onRestore).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Undo, null, tint = p.accentText, modifier = Modifier.size(16.dp))
            Text(" Bring back", style = body(14, FontWeight.Bold), color = p.accentText)
        }
    }
}
