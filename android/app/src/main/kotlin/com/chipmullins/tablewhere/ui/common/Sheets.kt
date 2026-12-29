package com.chipmullins.tablewhere.ui.common

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.data.ChosenLocation
import com.chipmullins.tablewhere.maps.Geocoding
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.components.Chip
import com.chipmullins.tablewhere.ui.components.SectionLabel
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekRow
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import kotlinx.coroutines.delay

/** Nearby filters: where, how far, cuisines (up to 4), diet, No fast food / Local spots only / No coffee & sweets. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchFiltersSheet(model: AppViewModel, onChangeLocation: () -> Unit, onDismiss: () -> Unit) {
    val p = T
    val noFast by model.prefs.excludeFastFood.state.collectAsState()
    val noSweets by model.prefs.excludeCoffeeAndSweets.state.collectAsState()
    val localOnly by model.prefs.localOnly.state.collectAsState()
    val bars by model.prefs.includeBars.state.collectAsState()
    Sheet("Filters", onDismiss) {
        SleekRow(if (model.isUsingCurrentLocation) Icons.Rounded.MyLocation else Icons.Rounded.LocationCity,
            model.locationName, subtitle = "Change where to look", onClick = onChangeLocation)
        RadiusSlider(model.radiusMiles) { model.setRadius(it) }
        SectionLabel("Cuisines")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("All", model.cuisines.isEmpty()) { model.setCuisineSet(emptySet()) }
            CuisineFilter.specific.forEach { c -> Chip(c.label, c in model.cuisines) { model.toggleCuisine(c) } }
        }
        if (model.cuisines.size > 1) Text("Mixing ${CuisineFilter.summary(model.cuisines)}", style = body(13), color = p.muted)
        if (model.cuisines.size >= CuisineFilter.MAX_SELECTION) Text("Up to ${CuisineFilter.MAX_SELECTION} at once.", style = body(13), color = p.muted)
        SectionLabel("Diet")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DietFilter.specific.forEach { d -> Chip(d.label, model.diet == d) { model.setDietFilter(if (model.diet == d) DietFilter.NONE else d) } }
        }
        SectionLabel("Leave out")
        ToggleRow("No fast food", noFast) { model.prefs.excludeFastFood.value = it }
        ToggleRow("Local spots only", localOnly, "Leaves out chains, like Olive Garden or Chili’s.") { model.prefs.localOnly.value = it }
        ToggleRow("No coffee & sweets", noSweets, "Coffee shops, donuts, ice cream. Your saved places still show.") {
            model.prefs.excludeCoffeeAndSweets.value = it
        }
        SectionLabel("Also show")
        ToggleRow("Bars", bars, "Hidden until you turn this on. Searching a bar by name always finds it.") {
            model.prefs.includeBars.value = it
        }
        SleekButton("Done", onClick = onDismiss)
    }
}

/** Where to look: search cities, recent picks, Use my location (LocationPickerView.swift). */
@Composable
fun LocationPickerSheet(model: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val p = T
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChosenLocation>>(emptyList()) }
    var recent by remember { mutableStateOf(model.prefs.recentLocations) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val ok = granted.values.any { it }
        model.location.permissionChanged(!ok)
        if (ok) { model.useCurrentLocation(); onDismiss() }
    }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        results = Geocoding.searchCities(context, query.trim(), model.location.coordinate.value)
    }
    Sheet("Where should we look?", onDismiss, full = true) {
        SleekField(query, { query = it }, "Pick a city or neighborhood")
        if (results.isNotEmpty()) results.forEach { loc ->
            SleekRow(Icons.Rounded.LocationCity, loc.name, subtitle = loc.subtitle.ifEmpty { null }, showsChevron = false) {
                model.choose(loc); onDismiss()
            }
        } else {
            SleekRow(Icons.Rounded.MyLocation, "Use my location", showsChevron = false) {
                if (model.location.hasPermission) { model.useCurrentLocation(); onDismiss() }
                else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }
            if (recent.isNotEmpty()) {
                SectionLabel("Recent")
                recent.forEach { loc ->
                    SleekRow(Icons.Rounded.History, loc.name, subtitle = loc.subtitle.ifEmpty { null }, showsChevron = false) {
                        model.choose(loc); onDismiss()
                    }
                }
                Text("Clear recent places", style = body(14, FontWeight.SemiBold), color = p.accentText,
                    modifier = Modifier.clickable {
                        recent.forEach { model.prefs.forgetLocation(it) }; recent = emptyList()
                    })
            }
        }
    }
}
