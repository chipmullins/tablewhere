package com.chipmullins.tablewhere.ui.spin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.PlaceRow
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay

/** Spin → Custom: "6 on your wheel" with Edit. */
@Composable
fun PickedWheelSummary(model: AppViewModel, onEdit: () -> Unit) {
    val p = T
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.button)).background(p.surface).clickable(onClick = onEdit)
        .padding(horizontal = 16.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (model.pickedWheel.isEmpty()) "Build your own wheel" else model.pickedWheel.joinToString(", ") { it.name },
            style = body(15, FontWeight.SemiBold), color = p.text, maxLines = 1, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Rounded.Edit, "Edit your wheel", tint = p.accentText)
    }
}

/** Custom wheel editor: add places (search or nearby), type your own, remove, clear. Max 20, needs 2. */
@Composable
fun WheelEditorSheet(model: AppViewModel, onDismiss: () -> Unit) {
    val p = T
    var query by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    val saved by model.saved.collectAsState()
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        results = runCatching { model.searchRestaurants(query.trim()) }.getOrDefault(emptyList())
    }
    val wheel = model.pickedWheel
    Sheet("Your wheel · ${wheel.size} of ${AppViewModel.MAX_PICKED}", onDismiss) {
        wheel.forEach { place ->
            PlaceRow(place, subtitle = if (place.id.startsWith("typed|")) "Your pick" else null, onClick = {}) {
                Icon(Icons.Rounded.RemoveCircleOutline, "Remove ${place.name}", tint = p.danger,
                    modifier = Modifier.clickable { model.togglePicked(place) }.padding(10.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SleekField(typed, { typed = it }, "Type your own, like “Leftovers”", Modifier.weight(1f), icon = null) { model.addTypedPick(typed); typed = "" }
        }
        SectionLabel("Add places")
        SleekField(query, { query = it }, "Search restaurants or cravings")
        val candidates = if (query.trim().length >= 2) results else (saved.map { it.asPlace(model.center.first, model.center.second) } + model.places).distinctBy { it.id }.take(20)
        candidates.forEach { place ->
            val on = wheel.any { it.id == place.id }
            PlaceRow(place, onClick = { model.togglePicked(place) }) {
                if (on) Icon(Icons.Rounded.CheckCircle, "On your wheel", tint = p.accentText, modifier = Modifier.padding(10.dp))
            }
        }
        if (wheel.isNotEmpty()) SleekButton("Clear the wheel", kind = SleekKind.PLAIN, height = 48.dp) { model.clearWheel() }
        SleekButton("Done", onClick = onDismiss)
    }
}
