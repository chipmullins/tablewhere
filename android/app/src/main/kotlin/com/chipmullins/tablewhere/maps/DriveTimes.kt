package com.chipmullins.tablewhere.maps

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.functions.functions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Drive times with live traffic. The Apple Maps Server API (/v1/etas) works
 * without a WebView, so it can run from the On my way service in the
 * background; its access token comes from the `mapsToken` callable function
 * (the private key never ships in the app). If that's not set up yet, the
 * foreground falls back to MapKit JS directions.
 */
object DriveTimes {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    @Volatile private var token: String? = null
    @Volatile private var tokenExpires = 0L

    private val tokenLock = Mutex()

    /**
     * Gets the token ahead of time (On my way card, plan screen), so the first
     * drive time doesn't wait for a cold Cloud Function. Safe to call often.
     */
    fun warmUp() {
        if (token != null && tokenExpires - System.currentTimeMillis() > 5 * 60_000) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { accessToken() }
    }

    /** Cached until a minute before it expires (~30 min); one request at a time. */
    private suspend fun accessToken(): String? = tokenLock.withLock {
        if (token != null && tokenExpires - System.currentTimeMillis() > 60_000) return@withLock token
        runCatching {
            com.chipmullins.tablewhere.group.GroupService.ensureSignedIn()
            val result = Firebase.functions.getHttpsCallable("mapsToken").apply { setTimeout(12, TimeUnit.SECONDS) }.call().await()
            @Suppress("UNCHECKED_CAST")
            val data = result.getData() as Map<String, Any?>
            token = data["accessToken"] as String
            tokenExpires = (data["expiresAt"] as Number).toLong()
            token
        }.getOrNull()
    }

    /** Minutes by car from → to, or null. */
    suspend fun minutes(context: Context, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, foreground: Boolean = true): Int? {
        val server = withContext(Dispatchers.IO) {
            val t = accessToken() ?: return@withContext null
            runCatching {
                val url = "https://maps-api.apple.com/v1/etas?origin=$fromLat,$fromLon&destinations=$toLat,$toLon&transportType=Automobile"
                http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $t").build()).execute().use { res ->
                    if (!res.isSuccessful) return@use null
                    val etas = JSONObject(res.body.string()).getJSONArray("etas")
                    val s = etas.getJSONObject(0).getDouble("expectedTravelTimeSeconds")
                    maxOf(1, Math.round(s / 60).toInt())
                }
            }.getOrNull()
        }
        if (server != null || !foreground) return server
        return MapKitEngine.get(context).eta(fromLat, fromLon, toLat, toLon)
    }
}
