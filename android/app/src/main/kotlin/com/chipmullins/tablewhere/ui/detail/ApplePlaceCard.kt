package com.chipmullins.tablewhere.ui.detail

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.maps.js
import com.chipmullins.tablewhere.maps.loadMapKitPage
import com.chipmullins.tablewhere.maps.logMap
import com.chipmullins.tablewhere.ui.theme.DialogSystemBars
import com.chipmullins.tablewhere.ui.theme.T
import com.chipmullins.tablewhere.ui.theme.body

/**
 * Apple's own place card (MapKit JS PlaceDetail): real hours, ratings and
 * photos, free. The app can show this data but can't read it.
 *
 * Saved places keep only a name and coordinates, so the page finds the Apple
 * place with one search by name nearby (tw.showPlace in mapkit.html). That's
 * one call from the shared MapKit JS quota, so it only runs when tapped.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ApplePlaceCard(place: Place, onClose: () -> Unit) {
    val p = T
    val dark = p.isDark
    // "loading", "shown", "notFound", "unavailable", "error"
    var status by remember { mutableStateOf("loading") }
    val main = remember { Handler(Looper.getMainLooper()) }
    val holder = remember { arrayOfNulls<WebView>(1) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogSystemBars()
        Column(Modifier.fillMaxSize().background(p.night).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("From Apple Maps", style = body(15, FontWeight.Bold), color = p.text)
                Text("Done", style = body(15, FontWeight.Bold), color = p.accentText,
                    modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
            }
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            setBackgroundColor(Color.TRANSPARENT)
                            webViewClient = WebViewClient()
                            addJavascriptInterface(object {
                                @JavascriptInterface fun onPageLoaded() = main.post {
                                    evaluateJavascript("tw.init({mode:'place',dark:$dark})", null)
                                }.let { }
                                @JavascriptInterface fun onReady(ok: Boolean) = main.post {
                                    if (!ok) status = "error"
                                    else evaluateJavascript("tw.showPlace(${js(place.name)}, ${place.latitude}, ${place.longitude})", null)
                                }.let { }
                                @JavascriptInterface fun onPlace(result: String) = main.post { status = result }.let { }
                                @JavascriptInterface fun onError(text: String) { logMap("place card: $text") }
                            }, "Android")
                            loadMapKitPage()
                            holder[0] = this
                        }
                    },
                )
                val message = when (status) {
                    "loading" -> "Looking it up…"
                    "notFound" -> "Apple Maps doesn’t have this place."
                    "unavailable" -> "Apple’s card won’t load on this phone."
                    "error" -> "Couldn’t load it. Check your connection and try again."
                    else -> null
                }
                if (message != null) Text(message, style = body(15), color = p.muted, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp))
            }
        }
    }
    DisposableEffect(Unit) { onDispose { holder[0]?.destroy(); holder[0] = null } }
}
