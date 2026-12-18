package com.chipmullins.tablewhere.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.data.ChosenLocation
import com.chipmullins.tablewhere.data.CityFilter
import com.chipmullins.tablewhere.data.Metro
import com.chipmullins.tablewhere.data.SavedPlace
import com.chipmullins.tablewhere.maps.Geocoding
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.common.Sheet
import com.chipmullins.tablewhere.ui.common.SleekField
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay

/** Which area a list shows: around here, a metro (places within ~25 mi), an added area, or all. */
@Composable
fun CityMenu(model: AppViewModel, items: List<SavedPlace>) {
    val p = T
    val areas by model.areas.collectAsState()
    var open by remember { mutableStateOf(false) }
    var addArea by remember { mutableStateOf(false) }
    val metros = remember(items) { Metro.group(items) }
    val label = when (val f = model.listCity) {
        CityFilter.All -> "All areas"
        CityFilter.Here -> model.currentCity?.let { "In $it" } ?: "Around here"
        is CityFilter.InMetro -> "In ${metros.firstOrNull { it.name == f.name }?.label ?: f.name}"
        is CityFilter.InArea -> "In ${f.name}"
    }
    Box {
        Row(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(p.surface).border(1.dp, p.hairline, CircleShape)
            .clickable { open = true }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Place, null, tint = p.accentText, modifier = Modifier.size(16.dp))
            Text(" $label", style = body(14, FontWeight.SemiBold), color = p.text, maxLines = 1)
            Icon(Icons.Rounded.ExpandMore, null, tint = p.muted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Around here") }, { model.listCity = CityFilter.Here; open = false })
            metros.forEach { m -> DropdownMenuItem({ Text("${m.label} · ${m.count}") }, { model.listCity = CityFilter.InMetro(m.name); open = false }) }
            areas.filter { a -> metros.none { it.name == a.name } }.forEach { a ->
                DropdownMenuItem({ Text(a.name) }, { model.listCity = CityFilter.InArea(a.name); open = false })
            }
            HorizontalDivider()
            DropdownMenuItem({ Text("All areas") }, { model.listCity = CityFilter.All; open = false })
            DropdownMenuItem({ Text("Add an area") }, { addArea = true; open = false }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
        }
    }
    if (addArea) AddAreaSheet(model) { addArea = false }
}

/** Trips: add a city to browse and save spots for it. */
@Composable
fun AddAreaSheet(model: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChosenLocation>>(emptyList()) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        results = Geocoding.searchCities(context, query.trim(), null)
    }
    Sheet("Add an area", onDismiss, full = true) {
        Text("Planning a trip? Add the city, then browse it on Discover and save spots for it.", style = body(14), color = T.muted)
        SleekField(query, { query = it }, "Nashville, Chevy Chase…")
        results.forEach { loc ->
            SleekRow(Icons.Rounded.Place, loc.name, subtitle = loc.subtitle.ifEmpty { null }) {
                model.actions.addArea(loc.name, loc.latitude, loc.longitude)
                model.listCity = CityFilter.InArea(loc.name)
                model.choose(loc)
                onDismiss()
            }
        }
    }
}
