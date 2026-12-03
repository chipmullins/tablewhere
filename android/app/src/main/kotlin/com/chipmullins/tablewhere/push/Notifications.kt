package com.chipmullins.tablewhere.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chipmullins.tablewhere.MainActivity
import com.chipmullins.tablewhere.R

/** Notification channels and helpers. */
object Notifications {
    const val GROUP = "group"
    const val COUNTDOWN = "countdown"
    const val LEAVE_BY = "leave_by"
    const val VISIT = "visit"
    const val ON_MY_WAY = "on_my_way"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(GROUP, "Group plans", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Friends voting and adding places, and when it’s decided"
            },
            NotificationChannel(COUNTDOWN, "Countdown", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "The countdown to a group plan, with who’s on the way"
                setSound(null, null)
            },
            NotificationChannel(LEAVE_BY, "Time to leave", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "When to leave for a group plan, with live traffic"
            },
            NotificationChannel(VISIT, "How was it?", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A question after you get directions somewhere"
            },
            NotificationChannel(ON_MY_WAY, "On my way", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Sharing your arrival time while you drive"
            },
        ))
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Opens the app on a deep link (tablewhere://group/<id>, tablewhere://place?…). */
    fun openIntent(context: Context, uri: String, request: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun show(context: Context, id: Int, channel: String, title: String, body: String, uri: String?, quiet: Boolean = false,
             build: (NotificationCompat.Builder.() -> Unit)? = null) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFFB23F.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(quiet)
            .setSilent(quiet)
        if (uri != null) b.setContentIntent(openIntent(context, uri, id))
        build?.invoke(b)
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)
}
