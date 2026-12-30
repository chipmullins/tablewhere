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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OutdoorGrill
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.data.CityFilter
import com.chipmullins.tablewhere.data.HomeRecipe
import com.chipmullins.tablewhere.data.Metro
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.SavedPlace
import com.chipmullins.tablewhere.data.filtered
import com.chipmullins.tablewhere.ui.AppTab
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.SpinSource
import com.chipmullins.tablewhere.ui.common.EmptyState
import com.chipmullins.tablewhere.ui.common.enumSaver
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.ScreenTitle
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.components.SleekSegmented
import com.chipmullins.tablewhere.ui.components.groupedRow
import com.chipmullins.tablewhere.ui.components.largeText
import com.chipmullins.tablewhere.ui.components.pressable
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
        ListTab.FAVORITES -> favorites.filtered(model.listCity, cLat, cLon, areas).size
        ListTab.INTERESTED -> toTry.filtered(model.listCity, cLat, cLon, areas).size; ListTab.HOME -> recipes.size
        ListTab.BLACKLIST -> blocked.size + blockedCats.size
    }

    LazyColumn(Modifier.fillMaxSize().background(p.night), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = TabBarClearance + 32.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ScreenTitle("Your lists", Modifier.weight(1f))
                    // Adds to the list you're on.
                    if (tab != ListTab.BLACKLIST) RoundIconButton(if (tab == ListTab.HOME) "Add a meal" else "Add a place", Icons.Rounded.Add, size = 44.dp) {
                        if (tab == ListTab.HOME) addRecipe = true else addPlace = true
                    }
                }
                SleekSegmented("Lists", ListTab.entries.map { "${it.title} ${counts(it)}" to it }, tab, height = 36.dp) { tab = it }
                Spacer(Modifier.height(4.dp))
            }
        }
        when (tab) {
            ListTab.FAVORITES, ListTab.INTERESTED -> {
                val list = if (tab == ListTab.FAVORITES) SavedList.FAVORITES else SavedList.INTERESTED
                val items = if (tab == ListTab.FAVORITES) favorites else toTry
                val areaName = when (val f = model.listCity) {
                    CityFilter.All -> null
                    CityFilter.Here -> model.currentCity
                    is CityFilter.InMetro -> f.name
                    is CityFilter.InArea -> f.name
                }
                val shown = items.filtered(model.listCity, cLat, cLon, areas)
                item { Box(Modifier.padding(bottom = 12.dp)) { CityMenu(model, items) } }
                if (items.isEmpty()) item {
                    EmptyState(
                        if (tab == ListTab.FAVORITES) "Your plate’s empty" else "Nothing on deck yet",
                        if (tab == ListTab.FAVORITES) "Tap the heart on a place you love and it lands here. Then spin just your favorites when you can’t decide."
                        else "Curious about a place? Eager to finally try it? Tap the bookmark and it lands here. Then spin something new.",
                        icon = if (tab == ListTab.FAVORITES) Icons.Rounded.Favorite else Icons.Rounded.Bookmark,
                        primary = "Find places nearby" to { model.select(AppTab.DISCOVER) },
                        secondary = "Or add one that’s not on the map" to { addPlace = true },
                    )
                } else if (shown.isEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("No ${if (tab == ListTab.FAVORITES) "favorites" else "saved places"} ${areaName?.let { "in $it" } ?: "around here"} yet.", style = body(15), color = p.muted)
                        SleekButton("Show all areas", kind = SleekKind.PLAIN, height = 50.dp) { model.listCity = CityFilter.All }
                    }
                } else {
                    item {
                        val base = if (tab == ListTab.FAVORITES) "Spin my favorites" else "Spin something new"
                        SleekButton(base + (areaName?.let { " in ${it.substringBefore(',')}" } ?: ""), kind = SleekKind.SAFFRON, height = 52.dp, icon = Icons.Rounded.AutoAwesome) {
                            model.eatIn = false
                            model.spinSource = if (list == SavedList.FAVORITES) SpinSource.FAVORITES else SpinSource.INTERESTED
                            model.pendingSpin = true
                            model.select(AppTab.SPIN)
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    fun rows(places: List<SavedPlace>) = itemsIndexed(places, key = { _, it -> it.placeId }) { i, item ->
                        val place = item.asPlace(cLat, cLon)
                        SavedRow(model, item, list, Modifier.groupedRow(i == 0, i == places.lastIndex)) { nav.push(Route.Detail(place)) }
                    }
                    // All areas: one card per metro area.
                    if (model.listCity == CityFilter.All) Metro.sections(shown).forEach { (metro, places) ->
                        item(key = "metro-${metro.name}-${metro.latitude}") { SectionLabel("${metro.label} · ${metro.count}", Modifier.padding(top = 8.dp, bottom = 8.dp)) }
                        rows(places)
                        item { Spacer(Modifier.height(12.dp)) }
                    } else rows(shown)
                    item {
                        Text(if (tab == ListTab.INTERESTED) "Tried one and loved it? Tap ⋮ to move it to Favorites, leave it out of spins, or remove it. Missing a place? Tap + to add it."
                            else "Tap ⋮ to leave a favorite out of spins (it stays on your list), move it to To try, or remove it.",
                            style = body(13), color = p.muted, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            ListTab.HOME -> {
                if (recipes.isEmpty()) item {
                    EmptyState("Cooking tonight?", "Add the meals you make at home. Then switch Spin to Eat in and let the wheel pick dinner.",
                        icon = Icons.Rounded.Kitchen, primary = "Add a meal" to { addRecipe = true })
                } else {
                    item {
                        SleekButton("Spin what to make", kind = SleekKind.SAFFRON, height = 52.dp, icon = Icons.Rounded.AutoAwesome) {
                            model.eatIn = true; model.pendingSpin = true; model.select(AppTab.SPIN)
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    itemsIndexed(recipes, key = { _, it -> it.recipeId }) { i, r ->
                        Row(Modifier.fillMaxWidth().groupedRow(i == 0, i == recipes.lastIndex).pressable { editRecipe = r }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.small)).background(p.accentSoft), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.OutdoorGrill, null, tint = p.accentText, modifier = Modifier.size(22.dp))
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(r.name, style = body(16, FontWeight.Bold), color = p.text)
                                if (r.note.isNotEmpty()) Text(r.note, style = body(13), color = p.muted, maxLines = if (largeText) 3 else 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (r.link != null) Icon(Icons.Rounded.Link, "Has a recipe link", tint = p.muted, modifier = Modifier.padding(8.dp))
                            RowMenu(r.name) { close ->
                                DropdownMenuItem({ Text("Edit") }, { close(); editRecipe = r }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                                DropdownMenuItem({ Text("Delete", color = p.danger) }, { close(); model.actions.deleteRecipe(r) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = p.danger) })
                            }
                        }
                    }
                    item { Text("Tap a meal to edit it. Tap ⋮ to delete it.", style = body(13), color = p.muted, modifier = Modifier.padding(top = 12.dp)) }
                }
            }
            ListTab.BLACKLIST -> {
                if (blocked.isEmpty() && blockedCats.isEmpty()) item {
                    EmptyState("A dead end, for now", "Nothing blacklisted. Blacklisted places and categories never come up in Discover or spins.", icon = Icons.Rounded.Block)
                } else {
                    if (blockedCats.isNotEmpty()) {
                        item { SectionLabel("Categories", Modifier.padding(vertical = 8.dp)) }
                        itemsIndexed(blockedCats, key = { _, it -> "c" + it.name }) { i, c -> BlockedRow("All ${c.name}", Modifier.groupedRow(i == 0, i == blockedCats.lastIndex)) { model.actions.unblock(c) } }
                    }
                    if (blocked.isNotEmpty()) {
                        item { SectionLabel("Places", Modifier.padding(vertical = 8.dp)) }
                        itemsIndexed(blocked, key = { _, it -> "p" + it.placeId }) { i, b -> BlockedRow(b.name, Modifier.groupedRow(i == 0, i == blocked.lastIndex)) { model.actions.unblock(b) } }
                    }
                }
            }
        }
    }
    if (addPlace) CustomPlaceForm(model, if (tab == ListTab.INTERESTED) SavedList.INTERESTED else SavedList.FAVORITES) { addPlace = false }
    if (addRecipe) RecipeForm(model, null) { addRecipe = false }
    editRecipe?.let { r -> RecipeForm(model, r) { editRecipe = null } }
}

/** A saved place: its tile, what it is, your note, and what you can do with it under ⋮. */
@Composable
private fun SavedRow(model: AppViewModel, item: SavedPlace, list: SavedList, modifier: Modifier, onClick: () -> Unit) {
    val p = T
    val (cLat, cLon) = model.center
    val detail = listOfNotNull(item.category,
        item.asPlace(cLat, cLon).distanceLabel.takeIf { !item.isCustom || item.hasExactLocation },
        if (!item.isCustom) null else if (item.hasExactLocation) "added by you" else "added by you · no address",
        "left out of spins".takeIf { item.skipInSpins }).joinToString(" · ")
    val lines = if (largeText) 3 else 1
    Row(modifier.fillMaxWidth().pressable(onClick = onClick).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialTile(item.name, Modifier.alpha(if (item.skipInSpins) 0.45f else 1f), size = 44.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.name, style = body(16, FontWeight.Bold), color = p.text, maxLines = lines, overflow = TextOverflow.Ellipsis)
            Text(detail, style = body(13), color = p.muted, maxLines = lines + 1, overflow = TextOverflow.Ellipsis)
            if (item.note.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.Notes, "Your note", tint = p.muted, modifier = Modifier.size(13.dp))
                Text(item.note, style = body(12), color = p.muted, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 5.dp))
            }
        }
        RowMenu(item.name) { close ->
            DropdownMenuItem({ Text(if (item.skipInSpins) "Include in spins" else "Leave out of spins") }, { close(); model.actions.setSkippedInSpins(item.placeId, !item.skipInSpins) },
                leadingIcon = { Icon(if (item.skipInSpins) Icons.Rounded.AutoAwesome else Icons.Rounded.VisibilityOff, null) })
            if (list == SavedList.INTERESTED) DropdownMenuItem({ Text("Loved it: move to Favorites") }, { close(); model.actions.move(item, SavedList.FAVORITES) },
                leadingIcon = { Icon(Icons.Rounded.Favorite, null) })
            else DropdownMenuItem({ Text("Move to To try") }, { close(); model.actions.move(item, SavedList.INTERESTED) }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null) })
            DropdownMenuItem({ Text(if (item.isCustom) "Delete" else "Remove", color = p.danger) }, { close(); model.actions.removeLater(item) },
                leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = p.danger) })
        }
    }
}

@Composable
private fun RowMenu(name: String, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { open = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MoreVert, "Options for $name", tint = T.muted, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(open, { open = false }) { items { open = false } }
    }
}

@Composable
private fun BlockedRow(title: String, modifier: Modifier, onRestore: () -> Unit) {
    val p = T
    Row(modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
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
