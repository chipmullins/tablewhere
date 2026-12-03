package com.chipmullins.tablewhere.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.data.HomeRecipe
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.SavedPlace
import com.chipmullins.tablewhere.maps.Geocoding
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.launch

/** A meal you make at home: name, note, recipe link (RecipeForm.swift). */
@Composable
fun RecipeForm(model: AppViewModel, editing: HomeRecipe?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var note by remember { mutableStateOf(editing?.note ?: "") }
    var link by remember { mutableStateOf(editing?.link ?: "") }
    val badLink = link.isNotBlank() && HomeRecipe.link(link) == null
    Sheet(if (editing == null) "Add a meal" else "Edit meal", onDismiss) {
        SleekField(name, { name = it }, "Chicken tacos", icon = null)
        SleekField(note, { note = it }, "Note, like “double the garlic”", icon = null)
        SleekField(link, { link = it }, "Recipe link (optional)", icon = null)
        if (badLink) Text("That doesn’t look like a link.", style = body(13), color = T.danger)
        SleekButton("Save", enabled = name.isNotBlank() && !badLink) {
            val r = (editing ?: HomeRecipe(name = name.trim())).copy(name = name.trim(), note = note.trim(), link = HomeRecipe.link(link))
            model.actions.saveRecipe(r)
            onDismiss()
        }
        if (editing != null) SleekButton("Delete meal", kind = SleekKind.PLAIN, height = 48.dp) { model.actions.deleteRecipe(editing); onDismiss() }
    }
}

/** Your own restaurant (not on Apple Maps), with an optional address (CustomPlaceForm.swift). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomPlaceForm(model: AppViewModel, list: SavedList, editing: SavedPlace? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var category by remember { mutableStateOf(editing?.category ?: "Restaurant") }
    var address by remember { mutableStateOf(editing?.address ?: "") }
    var target by remember { mutableStateOf(editing?.list ?: list) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    Sheet(if (editing == null) "Add a place" else "Edit place", onDismiss) {
        SleekField(name, { name = it }, "Name", icon = null)
        SectionLabel("Type")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("Restaurant") + CuisineFilter.specific.map { it.label }).forEach { c -> Chip(c, category == c) { category = c } }
        }
        SectionLabel("Where is it?")
        SleekField(address, { address = it }, "Street address (for directions)", icon = null)
        Text("No address? It sits in the middle of the area you’re searching, with no directions, and isn’t offered to groups.",
            style = body(13), color = T.muted)
        SectionLabel("List")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SavedList.entries.forEach { l -> Chip(l.title, target == l) { target = l } }
        }
        error?.let { Text(it, style = body(13), color = T.danger) }
        SleekButton(if (saving) "Saving…" else "Save", enabled = name.isNotBlank() && !saving) {
            saving = true
            scope.launch {
                val found = if (address.isNotBlank()) Geocoding.lookup(context, address.trim()) else null
                if (address.isNotBlank() && found == null) { error = "Apple Maps couldn’t find that address."; saving = false; return@launch }
                val (lat, lon) = found?.let { it.first to it.second } ?: model.center
                if (editing != null) {
                    model.actions.update(editing.copy(name = name.trim(), category = category, address = found?.third ?: "",
                        latitude = lat, longitude = lon, hasExactLocation = found != null, listRaw = target.raw))
                } else {
                    model.actions.addCustom(SavedPlace.custom(name.trim(), category, target, lat, lon, found?.third ?: "", found != null))
                }
                onDismiss()
            }
        }
        if (editing != null) SleekButton("Delete this place", kind = SleekKind.PLAIN, height = 48.dp) { model.actions.removeLater(editing); onDismiss() }
    }
}
