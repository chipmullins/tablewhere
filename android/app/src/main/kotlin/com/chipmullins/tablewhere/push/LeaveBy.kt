package com.chipmullins.tablewhere.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.group.GroupService
import com.chipmullins.tablewhere.maps.DriveTimes
import java.time.Instant

/**
 * "Time to leave for Sora Ramen": a reminder at the leave-by time, worked out
 * from live traffic plus 5 minutes to park and walk in (LeaveBy.swift). The
 * leave-by time is also saved (a time, not a location) so the server's
 * countdown can show it.
 */
object LeaveBy {
    private const val BUFFER_SECONDS = 5 * 60L

    /** When to leave; [minutesLate] is how late you'd be leaving right now (0 if on time). */
    data class Plan(val leaveAt: Instant, val travelMinutes: Int, val minutesLate: Int = 0) {
        /** Leave now (or already late). */
        val isTimeToGo: Boolean get() = !leaveAt.isAfter(Instant.now().plusSeconds(60))
    }

    suspend fun plan(context: Context, from: Pair<Double, Double>, dest: GroupOption, meetTime: Instant): Plan? {
        val minutes = DriveTimes.minutes(context, from.first, from.second, dest.latitude, dest.longitude) ?: return null
        val leave = meetTime.minusSeconds(minutes * 60L + BUFFER_SECONDS)
        val now = Instant.now()
        val late = if (leave.isBefore(now)) ((now.epochSecond - leave.epochSecond) / 60).toInt() else 0
        return Plan(if (leave.isBefore(now)) now else leave, minutes, late)
    }

    suspend fun schedule(context: Context, sessionId: String, winner: GroupOption, meetTime: Instant, from: Pair<Double, Double>) {
        val plan = plan(context, from, winner, meetTime) ?: return
        apply(context, sessionId, winner, meetTime, plan)
    }

    /** Saves the leave-by time for the countdown and sets the reminder (when reminders are on). */
    suspend fun apply(context: Context, sessionId: String, winner: GroupOption, meetTime: Instant, plan: Plan) {
        if (!Prefs.get(context).countdownOn.value) { cancel(context, sessionId); return }
        GroupService.saveLeavePlan(sessionId, plan.leaveAt, plan.travelMinutes, meetTime)
        if (plan.leaveAt.isBefore(Instant.now().plusSeconds(60))) return
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = intent(context, sessionId, winner, plan, meetTime)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.leaveAt.toEpochMilli(), pi)
    }

    fun cancel(context: Context, sessionId: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, sessionId.hashCode(), Intent(context, LeaveByReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
        pi?.let { am.cancel(it) }
    }

    private fun intent(context: Context, sessionId: String, w: GroupOption, plan: Plan, meet: Instant): PendingIntent {
        val i = Intent(context, LeaveByReceiver::class.java)
            .putExtra("sessionId", sessionId).putExtra("name", w.name).putExtra("lat", w.latitude).putExtra("lon", w.longitude)
            .putExtra("travel", plan.travelMinutes).putExtra("meet", meet.toEpochMilli())
        return PendingIntent.getBroadcast(context, sessionId.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

class LeaveByReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra("sessionId") ?: return
        val name = intent.getStringExtra("name") ?: "your plan"
        val travel = intent.getIntExtra("travel", 0)
        val lat = intent.getDoubleExtra("lat", 0.0)
        val lon = intent.getDoubleExtra("lon", 0.0)
        val directions = PendingIntent.getActivity(context, ("dir$sessionId").hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lon")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)
        Notifications.show(context, ("leave|$sessionId").hashCode(), Notifications.LEAVE_BY,
            "Time to leave for $name", if (travel > 0) "$travel min drive with traffic right now." else "Head out now to make it on time.",
            "tablewhere://group/$sessionId?onmyway=1") {
            addAction(0, "Directions", directions)
            addAction(0, "I’m on my way", Notifications.openIntent(context, "tablewhere://group/$sessionId?onmyway=1", ("omw$sessionId").hashCode()))
        }
    }
}
