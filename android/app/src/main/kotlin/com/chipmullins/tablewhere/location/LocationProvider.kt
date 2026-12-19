package com.chipmullins.tablewhere.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Fused location: a coordinate for searches (LocationManager.swift). */
class LocationProvider private constructor(private val context: Context) {
    private val client = LocationServices.getFusedLocationProviderClient(context)
    private val _coordinate = MutableStateFlow<Pair<Double, Double>?>(null)
    val coordinate: StateFlow<Pair<Double, Double>?> get() = _coordinate
    private val _denied = MutableStateFlow(false)
    val isDenied: StateFlow<Boolean> get() = _denied
    private var started = false
    /** Only moves of 150 m+ count, so GPS jitter doesn't search again. */
    var onUpdate: (() -> Unit)? = null

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) { result.lastLocation?.let(::accept) }
    }

    private fun accept(loc: Location) {
        val old = _coordinate.value
        if (old != null) {
            val d = FloatArray(1)
            Location.distanceBetween(old.first, old.second, loc.latitude, loc.longitude, d)
            if (d[0] < 150) return
        }
        _coordinate.value = loc.latitude to loc.longitude
        onUpdate?.invoke()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (!hasPermission) { _denied.value = true; return }
        _denied.value = false
        if (started) return
        started = true
        client.lastLocation.addOnSuccessListener { it?.let(::accept) }
        val req = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 60_000).setMinUpdateDistanceMeters(150f).build()
        client.requestLocationUpdates(req, callback, Looper.getMainLooper())
    }

    fun stop() {
        if (!started) return
        started = false
        client.removeLocationUpdates(callback)
    }

    /** Called after the permission dialog. */
    fun permissionChanged(denied: Boolean) {
        _denied.value = denied
        if (!denied) start()
    }

    /**
     * Where you are now (On my way, leave-by), or null. Uses the last known
     * location when it's under `maxAgeMs` old, so this is usually instant;
     * otherwise asks for a fresh fix but never waits more than `timeoutMs`
     * (a fresh fix indoors can take 10+ seconds), then falls back to the
     * last location we had.
     */
    @SuppressLint("MissingPermission")
    suspend fun current(maxAgeMs: Long = 120_000, timeoutMs: Long = 5_000): Pair<Double, Double>? {
        if (!hasPermission) return null
        val last = runCatching { client.lastLocation.await() }.getOrNull()
        if (last != null && ageMs(last) <= maxAgeMs) return last.latitude to last.longitude
        val cancel = CancellationTokenSource()
        val fresh = withTimeoutOrNull(timeoutMs) {
            runCatching { client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cancel.token).await() }.getOrNull()
        }
        if (fresh == null) cancel.cancel()
        return fresh?.let { it.latitude to it.longitude } ?: last?.let { it.latitude to it.longitude } ?: _coordinate.value
    }

    /** The last known location right away, whatever its age, or null. */
    @SuppressLint("MissingPermission")
    suspend fun lastKnown(): Pair<Double, Double>? {
        if (!hasPermission) return null
        return runCatching { client.lastLocation.await() }.getOrNull()?.let { it.latitude to it.longitude } ?: _coordinate.value
    }

    private fun ageMs(loc: Location) = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000

    companion object {
        /** Lexington, KY: only used to draw something before any location exists. */
        val FALLBACK = 38.0406 to -84.5037
        @Volatile private var instance: LocationProvider? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: LocationProvider(context.applicationContext).also { instance = it } }
    }
}
