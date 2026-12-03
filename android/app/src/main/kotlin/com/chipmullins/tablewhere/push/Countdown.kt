package com.chipmullins.tablewhere.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.group.GroupService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.Instant

/**
 * The Android countdown (iOS: the server-started Live Activity). An ongoing
 * notification with a chronometer counting down to the meet time, who's on
 * the way, "2/4 here", and +10 / +15 / I'm here. On Android 16 it asks to be
 * promoted to a Live Update. The server starts, updates and ends it over FCM
 * (web/functions/src/fcm.ts); the end message carries a dismiss time.
 */
object Countdown {
    const val ACTION_LATE = "com.chipmullins.tablewhere.COUNTDOWN_LATE"
    const val ACTION_HERE = "com.chipmullins.tablewhere.COUNTDOWN_HERE"
    const val ACTION_DISMISS = "com.chipmullins.tablewhere.COUNTDOWN_DISMISS"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun id(sessionId: String) = ("countdown|$sessionId").hashCode() and 0x0FFFFFFF

    fun handle(context: Context, d: Map<String, String>) {
        val sessionId = d["sessionId"] ?: return
        when (d["event"]) {
            "start", "update" -> {
                show(context, sessionId, d)
                d["meetTime"]?.toLongOrNull()?.let { meet ->
                    // countdownsStarted is counted by the server.
                    if (d["event"] == "start") {
                        scope.launch { GroupService.saveActivityMeet(sessionId, Instant.ofEpochMilli(meet)) }
                    }
                }
                // Our own backstop: gone at the removal time even if the end message never comes.
                d["removeAt"]?.toLongOrNull()?.let { scheduleDismiss(context, sessionId, it) }
            }
            "end" -> {
                val at = d["dismissAt"]?.toLongOrNull() ?: 0L
                if (d["allHere"] == "1") show(context, sessionId, d)
                if (at <= System.currentTimeMillis() + 2_000) Notifications.cancel(context, id(sessionId))
                else scheduleDismiss(context, sessionId, at)
            }
        }
    }

    private fun show(context: Context, sessionId: String, d: Map<String, String>) {
        val prefs = context.getSharedPreferences("countdown", Context.MODE_PRIVATE)
        // Start messages carry the title and place; later ones don't, so keep them.
        d["place"]?.let { prefs.edit().putString("place.$sessionId", it).putString("title.$sessionId", d["title"] ?: "").apply() }
        val place = d["place"] ?: prefs.getString("place.$sessionId", null) ?: "Group plan"
        val meet = d["meetTime"]?.toLongOrNull() ?: return
        val leaveAt = d["leaveAt"]?.toLongOrNull()
        val travel = d["travelMinutes"]?.toIntOrNull() ?: 0
        val expected = d["expected"]?.toIntOrNull() ?: 0
        val allHere = d["allHere"] == "1"
        val myStatus = d["myStatus"]
        val arrivals = runCatching { JSONArray(d["arrivals"] ?: "[]") }.getOrDefault(JSONArray())
        val now = System.currentTimeMillis()

        val here = (0 until arrivals.length()).count { arrivals.getJSONObject(it).optString("status") == "arrived" } +
            if (myStatus == "arrived") 1 else 0
        val board = (0 until arrivals.length()).joinToString(" · ") { i ->
            val a = arrivals.getJSONObject(i)
            val first = a.optString("name").split(" ").firstOrNull() ?: "Someone"
            when (a.optString("status")) {
                "arrived" -> "$first arrived"
                "late" -> if (a.has("eta")) "$first late, ~${MeetTimes.time(Instant.ofEpochMilli(a.getLong("eta")))}" else "$first running late"
                else -> if (a.has("eta")) "$first ~${MeetTimes.time(Instant.ofEpochMilli(a.getLong("eta")))}" else "$first on the way"
            }
        }

        val title = when {
            allHere -> "Everyone’s here ✓"
            meet > now -> "Meet at ${MeetTimes.time(Instant.ofEpochMilli(meet))} · $place"
            else -> "$place · now"
        }
        val lines = mutableListOf<String>()
        if (!allHere && leaveAt != null && travel > 0 && leaveAt > now) lines += "Leave by ${MeetTimes.time(Instant.ofEpochMilli(leaveAt))} · $travel min drive"
        if (expected > 0) lines += "$here/$expected here"
        if (board.isNotEmpty()) lines += board
        val body = lines.joinToString("\n").ifEmpty { "Your countdown" }

        Notifications.show(context, id(sessionId), Notifications.COUNTDOWN, title, body,
            "tablewhere://group/$sessionId", quiet = true) {
            setOngoing(!allHere)
            setAutoCancel(false)
            setCategory(NotificationCompat.CATEGORY_EVENT)
            if (!allHere && meet > now) {
                setWhen(meet)
                setShowWhen(true)
                setUsesChronometer(true)
                setChronometerCountDown(true)
            }
            setSubText("Meet in")
            setTimeoutAfter(maxOf(60_000L, meet + 3 * 3600_000L - now))
            if (!allHere && myStatus != "arrived") {
                addAction(0, "+10", action(context, ACTION_LATE, sessionId, 10, meet))
                addAction(0, "+15", action(context, ACTION_LATE, sessionId, 15, meet))
                addAction(0, "I’m here", action(context, ACTION_HERE, sessionId, 0, meet))
            }
            // Android 16 Live Updates: ask to be promoted (the system decides).
            addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        }
    }

    private fun action(context: Context, act: String, sessionId: String, minutes: Int, meet: Long): PendingIntent {
        val i = Intent(context, CountdownReceiver::class.java).setAction(act)
            .putExtra("sessionId", sessionId).putExtra("minutes", minutes).putExtra("meet", meet)
        return PendingIntent.getBroadcast(context, (act + sessionId + minutes).hashCode(), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun scheduleDismiss(context: Context, sessionId: String, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val i = Intent(context, CountdownReceiver::class.java).setAction(ACTION_DISMISS).putExtra("sessionId", sessionId)
        val pi = PendingIntent.getBroadcast(context, ("dismiss$sessionId").hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.set(AlarmManager.RTC, at, pi)
    }

    /** +10 / +15 ("Running late") and "I'm here", from the notification. */
    fun runAction(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra("sessionId") ?: return
        when (intent.action) {
            ACTION_DISMISS -> Notifications.cancel(context, id(sessionId))
            ACTION_LATE -> {
                val minutes = intent.getIntExtra("minutes", 10)
                val meet = Instant.ofEpochMilli(intent.getLongExtra("meet", System.currentTimeMillis()))
                scope.launch { runCatching { OnMyWay.runningLate(context, sessionId, minutes, meet) } }
            }
            ACTION_HERE -> scope.launch { runCatching { OnMyWay.arrived(context, sessionId) } }
        }
    }
}

class CountdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Countdown.runAction(context, intent)
        // The writes finish in Countdown's scope; give them a moment.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ pending.finish() }, 4_000)
    }
}
