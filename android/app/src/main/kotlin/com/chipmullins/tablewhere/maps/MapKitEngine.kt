package com.chipmullins.tablewhere.maps

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The page's base URL: the MapKit JS token is restricted to this origin (web/public/mapkit-token.js). */
const val MAPKIT_BASE_URL = "https://forkroad-app.web.app/"

private const val TAG = "TablewhereMap"

/** Logs a MapKit problem to Logcat (filter by "TablewhereMap"). */
internal fun logMap(text: String) { Log.w(TAG, text) }

/**
 * Loads assets/mapkit.html into a WebView with the hosting origin.
 *
 * The WebView's default user agent says "Version/4.0 … wv", which MapKit JS
 * reads as an old, unsupported browser: search still works, but the map never
 * draws. Present it as regular Chrome instead.
 */
@SuppressLint("SetJavaScriptEnabled")
fun WebView.loadMapKitPage() {
    if (com.chipmullins.tablewhere.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
    settings.userAgentString = settings.userAgentString
        .replace("; wv)", ")")
        .replace(Regex("""Version/[\d.]+ """), "")
    webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR || m.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                logMap("${m.message()} (${m.sourceId()}:${m.lineNumber()})")
            }
            return true
        }
    }
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.cacheMode = WebSettings.LOAD_DEFAULT
    settings.mediaPlaybackRequiresUserGesture = true
    settings.allowFileAccess = false
    val html = context.assets.open("mapkit.html").bufferedReader().use { it.readText() }
    loadDataWithBaseURL(MAPKIT_BASE_URL, html, "text/html", "utf-8", null)
}

/** JSON string literal for evaluateJavascript. */
internal fun js(s: String): String = JSONObject.quote(s)

/**
 * A headless MapKit JS page for search, drive times and geocoding: the same
 * Apple Maps data as the iOS app and the web page. One per app, kept alive.
 */
class MapKitEngine private constructor(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val ready = CompletableDeferred<Boolean>()
    private val ids = AtomicInteger(0)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<String>>()

    @Volatile var lastError: String = ""
        private set

    private inner class Bridge {
        @JavascriptInterface fun onPageLoaded() {
            main.post { web?.evaluateJavascript("tw.init({mode:'search'})", null) }
        }
        @JavascriptInterface fun onReady(ok: Boolean) { ready.complete(ok) }
        @JavascriptInterface fun onError(text: String) { lastError = text; logMap("search: $text") }
        @JavascriptInterface fun onSearch(id: Int, json: String) { pending.remove(id)?.complete(json) }
        @JavascriptInterface fun onEta(id: Int, minutes: Int) { pending.remove(id)?.complete(minutes.toString()) }
        @JavascriptInterface fun onCities(id: Int, json: String) { pending.remove(id)?.complete(json) }
        @JavascriptInterface fun onGeocode(id: Int, json: String) { pending.remove(id)?.complete(json) }
        @JavascriptInterface fun onReverse(id: Int, json: String) { pending.remove(id)?.complete(json) }
    }

    private fun ensureWebView() {
        if (web != null) return
        main.post {
            if (web != null) return@post
            web = WebView(context).apply {
                webViewClient = WebViewClient()
                addJavascriptInterface(Bridge(), "Android")
                loadMapKitPage()
            }
        }
    }

    /** True once MapKit JS has loaded (false if it couldn't). Waits up to 15 s. */
    suspend fun awaitReady(): Boolean {
        ensureWebView()
        return withTimeoutOrNull(15_000) { ready.await() } ?: false
    }

    /** Calls `tw.<fn>(id, args…)` and waits for its answer. */
    private suspend fun call(fn: String, args: String, timeoutMs: Long = 20_000): String? {
        if (!awaitReady()) return null
        val id = ids.incrementAndGet()
        val answer = CompletableDeferred<String>()
        pending[id] = answer
        main.post { web?.evaluateJavascript("tw.$fn($id$args)", null) }
        return withTimeoutOrNull(timeoutMs) { answer.await() }.also { pending.remove(id) }
    }

    /** One search job (see PlaceSearch). JSON: { places } or { error, throttled }, or null on timeout. */
    suspend fun search(jobJson: String): String? = call("search", ", ${js(jobJson)}")

    suspend fun eta(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Int? =
        call("eta", ", $fromLat, $fromLon, $toLat, $toLon")?.toIntOrNull()?.takeIf { it > 0 }

    suspend fun cities(text: String, lat: Double?, lon: Double?): String =
        call("cities", ", ${js(text)}, ${lat ?: "null"}, ${lon ?: "null"}") ?: "[]"

    suspend fun geocode(text: String): String? = call("geocode", ", ${js(text)}")?.takeIf { it != "null" }

    suspend fun reverse(lat: Double, lon: Double): String? = call("reverse", ", $lat, $lon")?.takeIf { it != "null" }

    /** Starts loading early (app start), so the first search doesn't wait for MapKit JS. */
    fun warmUp() = ensureWebView()

    companion object {
        @Volatile private var instance: MapKitEngine? = null
        fun get(context: Context): MapKitEngine = instance ?: synchronized(this) {
            instance ?: MapKitEngine(context.applicationContext).also { instance = it }
        }
    }
}
