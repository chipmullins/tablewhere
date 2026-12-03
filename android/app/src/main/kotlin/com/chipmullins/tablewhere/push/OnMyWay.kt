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

    /** One tap: your drive time from here, shared; then live updates while you drive. */
    suspend fun start(context: Context, sessionId: String, destLat: Double, destLon: Double, meetTime: Instant): Instant? {
        val here = LocationProvider.get(context).current()
        var eta: Instant? = null
        if (here != null) {
            if (Geo.meters(here.first, here.second, destLat, destLon) <= ARRIVAL_METERS) {
                arrived(context, sessionId); return Instant.now()
            }
            eta = DriveTimes.minutes(context, here.first, here.second, destLat, destLon)?.let { Instant.now().plusSeconds(it * 60L) }
        }
        GroupService.shareEta(sessionId, eta, GroupEta.Status.ON_THE_WAY, leftAt = Instant.now())
        shared[sessionId] = Shared(GroupEta.Status.ON_THE_WAY, eta)
        UsageStats.record(context, UsageStats.Stat.ON_MY_WAY)
        if (here != null) OnMyWayService.start(context, sessionId, destLat, destLon, meetTime)
        return eta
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
            // Until you arrive, or 45 minutes after the meet time.
            while (isActive && System.currentTimeMillis() < meet + 45 * 60_000) {
                delay(60_000)
                val here = location.current() ?: continue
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
