package com.chipmullins.tablewhere.push

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.chipmullins.tablewhere.R
import com.chipmullins.tablewhere.core.GroupEta
import com.chipmullins.tablewhere.data.Geo
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.group.UsageStats
import com.chipmullins.tablewhere.location.LocationProvider
import com.chipmullins.tablewhere.maps.DriveTimes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.abs

/**
 * "On my way": shares an arrival time and status with the plan, never your
 * location (OnMyWay.swift). While you drive, a foreground service (type
 * location) re-checks the drive time and writes only when it moves by 2
 * minutes or more. Within 100 m of the place you're marked arrived.
 */
object OnMyWay {
    const val ARRIVAL_METERS = 100.0
    const val MIN_CHANGE_MINUTES = 2

    data class Shared(val status: GroupEta.Status, val eta: Instant?, val lateMinutes: Int? = null, val lateNote: String? = null)
    private val shared = mutableMapOf<String, Shared>()

    /** The card shows from 4 hours before the meet time until 45 minutes after. */
    fun isRelevant(meetTime: Instant, now: Instant = Instant.now()): Boolean {
        val until = meetTime.epochSecond - now.epochSecond
        return until < 4 * 3600 && until > -45 * 60
    }

    /** Finishes what `start` leaves for later (the drive time), even if the card goes away. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * One tap. You're marked "On the way" right away (Firestore shows it on this
     * phone at once and sends it in the background); your arrival time follows
     * a few seconds later, once there's a location and a drive time. Then live
     * updates while you drive.
     */
    suspend fun start(context: Context, sessionId: String, destLat: Double, destLon: Double, meetTime: Instant) {
        val app = context.applicationContext
        DriveTimes.warmUp()
        val location = LocationProvider.get(app)
        // "You're already here": the last known spot is instant. Only when it says
        // so, double-check with a current one (it might be from your last visit).
        fun near(p: Pair<Double, Double>?) = p != null && Geo.meters(p.first, p.second, destLat, destLon) <= ARRIVAL_METERS
        if (near(location.lastKnown()) && near(location.current())) { arrived(app, sessionId); return }
        GroupService.shareEta(sessionId, null, GroupEta.Status.ON_THE_WAY, leftAt = Instant.now(), waitForServer = false)
        shared[sessionId] = Shared(GroupEta.Status.ON_THE_WAY, null)
        UsageStats.record(app, UsageStats.Stat.ON_MY_WAY)
        // Started now, while the app is on screen (Android won't start a location service from the background).
        if (location.hasPermission) OnMyWayService.start(app, sessionId, destLat, destLon, meetTime)

        background.launch {
            val here = location.current() ?: return@launch
            if (Geo.meters(here.first, here.second, destLat, destLon) <= ARRIVAL_METERS) {
                runCatching { arrived(app, sessionId) }; return@launch
            }
            val minutes = DriveTimes.minutes(app, here.first, here.second, destLat, destLon) ?: return@launch
            // You may have tapped "Late" or "I'm here" (or stopped) meanwhile: don't undo that.
            val now = shared[sessionId] ?: return@launch
            if (now.status != GroupEta.Status.ON_THE_WAY || now.eta != null) return@launch
            val eta = Instant.now().plusSeconds(minutes * 60L)
            runCatching {
                GroupService.shareEta(sessionId, eta, GroupEta.Status.ON_THE_WAY, waitForServer = false)
                shared[sessionId] = now.copy(eta = eta)
            }
        }
    }

    /** A fresh time while driving. Keeps "late". Skips writes under 2 minutes of change. */
    suspend fun refresh(sessionId: String, eta: Instant?) {
        val current = shared[sessionId] ?: Shared(GroupEta.Status.ON_THE_WAY, null)
        if (current.status == GroupEta.Status.ARRIVED) return
        val old = current.eta
        if (old != null && eta != null && abs(old.epochSecond - eta.epochSecond) < MIN_CHANGE_MINUTES * 60) return
        runCatching {
            GroupService.shareEta(sessionId, eta, current.status, current.lateMinutes, current.lateNote)
            shared[sessionId] = current.copy(eta = eta)
        }
    }

    /** +10 / +15 / +30 past the meet time, or null for "I'll text you". */
    suspend fun runningLate(context: Context, sessionId: String, minutes: Int?, meetTime: Instant) {
        val eta = minutes?.let { meetTime.plusSeconds(it * 60L) }
        val note = if (minutes == null) "text" else null
        GroupService.shareEta(sessionId, eta, GroupEta.Status.LATE, minutes, note)
        shared[sessionId] = Shared(GroupEta.Status.LATE, eta, minutes, note)
        UsageStats.record(context, UsageStats.Stat.RUNNING_LATE)
    }

    suspend fun arrived(context: Context, sessionId: String) {
        GroupService.shareEta(sessionId, Instant.now(), GroupEta.Status.ARRIVED)
        shared[sessionId] = Shared(GroupEta.Status.ARRIVED, Instant.now())
        OnMyWayService.stop(context, sessionId)
    }

    suspend fun stop(context: Context, sessionId: String) {
        GroupService.removeEta(sessionId)
        shared.remove(sessionId)
        OnMyWayService.stop(context, sessionId)
    }
}

class OnMyWayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val jobs = mutableMapOf<String, Job>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionId = intent?.getStringExtra("sessionId")
        if (intent?.action == "stop") {
            sessionId?.let { jobs.remove(it)?.cancel() }
            if (jobs.isEmpty()) stopSelf()
            return START_NOT_STICKY
        }
        if (sessionId == null) { stopSelf(); return START_NOT_STICKY }
        val lat = intent.getDoubleExtra("lat", 0.0)
        val lon = intent.getDoubleExtra("lon", 0.0)
        val meet = intent.getLongExtra("meet", System.currentTimeMillis())
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), type)
        jobs[sessionId]?.cancel()
        jobs[sessionId] = scope.launch {
            val location = LocationProvider.get(this@OnMyWayService)
            // Until you arrive, or 30 minutes after the meet time (same as iOS, and what the privacy policy says).
            val stopAt = meet + 30 * 60_000
            while (isActive && System.currentTimeMillis() < stopAt) {
                delay(minOf(60_000L, maxOf(0L, stopAt - System.currentTimeMillis())))
                if (System.currentTimeMillis() >= stopAt) break
                // Driving: a location under 30 s old, and up to 15 s for a new one.
                val here = location.current(maxAgeMs = 30_000, timeoutMs = 15_000) ?: continue
                if (Geo.meters(here.first, here.second, lat, lon) <= OnMyWay.ARRIVAL_METERS) {
                    runCatching { OnMyWay.arrived(this@OnMyWayService, sessionId) }
                    break
                }
                val minutes = DriveTimes.minutes(this@OnMyWayService, here.first, here.second, lat, lon, foreground = false) ?: continue
                OnMyWay.refresh(sessionId, Instant.now().plusSeconds(minutes * 60L))
            }
            jobs.remove(sessionId)
            if (jobs.isEmpty()) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, Notifications.ON_MY_WAY)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Sharing your arrival time")
        .setContentText("Friends see when you’ll get there, never where you are.")
        .setOngoing(true)
        .setSilent(true)
        .build()

    override fun onDestroy() { scope.coroutineContext[Job]?.cancel(); super.onDestroy() }

    companion object {
        private const val NOTIFICATION_ID = 4101
        fun start(context: Context, sessionId: String, lat: Double, lon: Double, meet: Instant) {
            ContextCompat.startForegroundService(context, Intent(context, OnMyWayService::class.java)
                .putExtra("sessionId", sessionId).putExtra("lat", lat).putExtra("lon", lon).putExtra("meet", meet.toEpochMilli()))
        }
        fun stop(context: Context, sessionId: String) {
            runCatching { context.startService(Intent(context, OnMyWayService::class.java).setAction("stop").putExtra("sessionId", sessionId)) }
        }
    }
}
