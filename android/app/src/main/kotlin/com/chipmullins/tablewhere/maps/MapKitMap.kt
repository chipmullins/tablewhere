package com.chipmullins.tablewhere.maps

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.ui.theme.T
import org.json.JSONArray
import org.json.JSONObject

/** A pin on the map. `action` adds a button to its callout ("Add", "Details"). */
data class MapPin(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val subtitle: String = "",
    val color: String = "#FFB23F",
    val glyph: String = "🍴",
    val action: String? = null,
    val priority: Int = 1000,
) {
    companion object {
        fun of(place: Place, action: String? = null) = MapPin(place.id, place.name, place.latitude, place.longitude,
            "${place.category} · ${place.distanceLabel}", action = action)
    }
}

/** Where the map should look. Changing `key` moves it. */
data class MapRegion(val latitude: Double, val longitude: Double, val miles: Double, val key: Any = Unit)

/**
 * Apple Maps (MapKit JS) as one Compose component: Apple tiles, pins and
 * callouts, so it looks like iOS. Pins are fitted to the nearest results
 * when `fitKey` changes; the radius circle shows when `radiusMeters` is set.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapKitMap(
    modifier: Modifier = Modifier,
    region: MapRegion,
    pins: List<MapPin> = emptyList(),
    radiusMeters: Double? = null,
    user: Pair<Double, Double>? = null,
    interactive: Boolean = true,
    fitKey: Any? = null,
    paddingTop: Int = 0,
    paddingBottom: Int = 0,
    onPinTap: (String) -> Unit = {},
    onPinAction: (String) -> Unit = {},
    onMapTap: ((Double, Double) -> Unit)? = null,
    onRegionChange: ((Double, Double, Double) -> Unit)? = null,
) {
    val dark = T.isDark
    var ready by remember { mutableStateOf(false) }
    val tap by rememberUpdatedState(onPinTap)
    val action by rememberUpdatedState(onPinAction)
    val mapTap by rememberUpdatedState(onMapTap)
    val regionChange by rememberUpdatedState(onRegionChange)
    val main = remember { Handler(Looper.getMainLooper()) }
    val holder = remember { arrayOfNulls<WebView>(1) }

    fun run(script: String) { holder[0]?.evaluateJavascript(script, null) }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                webViewClient = WebViewClient()
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                addJavascriptInterface(object {
                    @JavascriptInterface fun onPageLoaded() = main.post {
                        logMap("map: page loaded, starting MapKit")
                        evaluateJavascript("tw.init({mode:'map',dark:$dark,interactive:$interactive,padTop:$paddingTop,padBottom:$paddingBottom})", null)
                    }.let { }
                    @JavascriptInterface fun onReady(ok: Boolean) = main.post { logMap("map: ready=$ok"); ready = ok }.let { }
                    @JavascriptInterface fun onError(text: String) { logMap("map: $text") }
                    @JavascriptInterface fun onPinTap(id: String) = main.post { tap(id) }.let { }
                    @JavascriptInterface fun onPinAction(id: String) = main.post { action(id) }.let { }
                    @JavascriptInterface fun onMapTap(lat: Double, lon: Double) = main.post { mapTap?.invoke(lat, lon) }.let { }
                    @JavascriptInterface fun onRegion(lat: Double, lon: Double, span: Double) = main.post { regionChange?.invoke(lat, lon, span) }.let { }
                }, "Android")
                loadMapKitPage()
                holder[0] = this
            }
        },
    )

    LaunchedEffect(ready, dark) { if (ready) run("tw.setDark($dark)") }
    LaunchedEffect(ready, region.key, region.latitude, region.longitude, region.miles) {
        if (ready) run("tw.setRegion(${region.latitude}, ${region.longitude}, ${region.miles}, false)")
    }
    LaunchedEffect(ready, pins) {
        if (!ready) return@LaunchedEffect
        val arr = JSONArray(pins.map {
            JSONObject().put("id", it.id).put("name", it.name).put("lat", it.latitude).put("lon", it.longitude)
                .put("sub", it.subtitle).put("color", it.color).put("glyph", it.glyph).put("priority", it.priority)
                .apply { if (it.action != null) put("action", it.action) }
        })
        run("tw.setPins(${js(arr.toString())})")
    }
    LaunchedEffect(ready, fitKey) {
        if (ready && fitKey != null && pins.isNotEmpty()) {
            run("tw.fit(${js(JSONArray(pins.map { it.id }).toString())}, ${region.latitude}, ${region.longitude})")
        }
    }
    LaunchedEffect(ready, radiusMeters, region.latitude, region.longitude) {
        if (ready) run("tw.showRadius(${region.latitude}, ${region.longitude}, ${radiusMeters ?: "null"})")
    }
    LaunchedEffect(ready, user) { if (ready && user != null) run("tw.showUser(${user.first}, ${user.second})") }
    DisposableEffect(Unit) { onDispose { holder[0]?.destroy(); holder[0] = null } }
}
