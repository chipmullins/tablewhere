package com.chipmullins.tablewhere.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chipmullins.tablewhere.core.Randomizer
import com.chipmullins.tablewhere.maps.MapKitMap
import com.chipmullins.tablewhere.maps.MapPin
import com.chipmullins.tablewhere.maps.MapRegion
import com.chipmullins.tablewhere.ui.AppViewModel
import com.chipmullins.tablewhere.ui.Navigator
import com.chipmullins.tablewhere.ui.Route
import com.chipmullins.tablewhere.ui.components.FloatingPill
import com.chipmullins.tablewhere.ui.components.InitialTile
import com.chipmullins.tablewhere.ui.components.RoundIconButton
import com.chipmullins.tablewhere.ui.components.SleekButton
import com.chipmullins.tablewhere.ui.components.SleekKind
import com.chipmullins.tablewhere.ui.theme.Radius
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body
import com.chipmullins.tablewhere.util.PlaceLinks
import com.chipmullins.tablewhere.util.VisitFollowUp

/**
 * The big map (NearbyMap.swift full screen): radius circle, tap a place for
 * a card with Details + Directions, tap elsewhere to search there, Search
 * this area, My location, Done.
 */
@Composable
fun FullMapScreen(model: AppViewModel, nav: Navigator) {
    val p = T
    val context = LocalContext.current
    val blocked by model.blockedPlaces.collectAsState()
    val user by model.location.coordinate.collectAsState()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var moved by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val (cLat, cLon) = model.center
    val places = remember(model.places, blocked) { Randomizer.eligible(model.places, model.rules()) }
    val region = remember(cLat, cLon, model.radiusMiles) { MapRegion(cLat, cLon, model.radiusMiles * 2.4) }

    Box(Modifier.fillMaxSize().background(p.night)) {
        MapKitMap(Modifier.fillMaxSize(), region, places.map { MapPin.of(it) }, radiusMeters = model.radiusMeters, user = user,
            onPinTap = { selected = it },
            onMapTap = { lat, lon -> if (selected != null) selected = null else { model.searchHere(lat, lon); moved = null } },
            onRegionChange = { lat, lon, _ -> moved = if (com.chipmullins.tablewhere.data.Geo.miles(lat, lon, cLat, cLon) > model.radiusMiles * 0.6) lat to lon else null })
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton("Done", Icons.Rounded.Close, background = p.floating, bordered = false) { nav.pop() }
            Spacer(Modifier.weight(1f))
            moved?.let { (lat, lon) ->
                FloatingPill(onClick = { model.searchHere(lat, lon); moved = null }) { Text("Search this area", style = body(14, FontWeight.Bold), color = p.text) }
            }
            Spacer(Modifier.weight(1f))
            RoundIconButton("My location", Icons.Rounded.MyLocation, background = p.floating, bordered = false) { model.useCurrentLocation() }
        }
        val place = places.firstOrNull { it.id == selected }
        if (place != null) {
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth()
                .clip(RoundedCornerShape(Radius.card)).background(p.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InitialTile(place.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(place.name, style = body(17, FontWeight.Bold), color = p.text)
                        Text("${place.category} · ${place.distanceLabel}", style = body(13), color = p.muted)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SleekButton("Details", Modifier.weight(1f), kind = SleekKind.PLAIN, height = 48.dp) { nav.push(Route.Detail(place)) }
                    SleekButton("Directions", Modifier.weight(1f), height = 48.dp, icon = Icons.Rounded.Navigation) {
                        PlaceLinks.directions(context, place); VisitFollowUp.record(context, place)
                    }
                }
            }
        } else if (places.isEmpty()) {
            Text(if (model.isLoading) "Finding places nearby…" else "Tap the map to search there.", style = body(14, FontWeight.SemiBold), color = p.text,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp).clip(RoundedCornerShape(50)).background(p.floating).padding(14.dp))
        }
    }
}
