package com.chipmullins.tablewhere.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.ListActions
import com.chipmullins.tablewhere.data.Prefs
import com.chipmullins.tablewhere.data.SavedList
import com.chipmullins.tablewhere.data.TablewhereDb
import com.chipmullins.tablewhere.data.Visit
import com.chipmullins.tablewhere.push.Notifications
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * "How was it?" after you get directions somewhere (VisitFollowUp.swift):
 * a quiet notification ~2.5 hours later (11 AM next day if that's late at
 * night), and the sheet in the app for 90 minutes to 3 days after.
 */
object VisitFollowUp {
    fun record(context: Context, place: Place) {
        if (!Prefs.get(context).visitReminders.value) return
        ListActions(context).recordVisit(place)
        var fire = ZonedDateTime.now().plusMinutes(150)
        if (fire.toLocalTime().isAfter(LocalTime.of(22, 0)) || fire.toLocalTime().isBefore(LocalTime.of(8, 0))) {
            fire = fire.let { if (it.toLocalTime().isAfter(LocalTime.of(12, 0))) it.plusDays(1) else it }
                .withHour(11).withMinute(0).withSecond(0)
        }
        val am = context.getSystemService(AlarmManager::class.java)
        val i = Intent(context, VisitReceiver::class.java).putExtra("name", place.name)
        am.set(AlarmManager.RTC, fire.toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(context, place.id.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** The visit to ask about now: unanswered, 90 minutes to 3 days old. */
    suspend fun due(context: Context): Visit? {
        if (!Prefs.get(context).visitReminders.value) return null
        val now = System.currentTimeMillis()
        return TablewhereDb.get(context).lists().openVisits().firstOrNull { now - it.startedAt in 90 * 60_000L..3 * 86_400_000L }
    }

    enum class Answer(val raw: String) { LOVED("loved"), FINE("fine"), NEVER("never"), SKIPPED("skipped"), DIDNT_GO("didntGo") }

    suspend fun reply(context: Context, visit: Visit, answer: Answer) {
        val dao = TablewhereDb.get(context).lists()
        dao.updateVisit(visit.copy(answer = answer.raw, answeredAt = System.currentTimeMillis()))
        val actions = ListActions(context)
        when (answer) {
            Answer.LOVED -> if (dao.savedById(visit.placeId)?.list != SavedList.FAVORITES) actions.toggle(visit.place, SavedList.FAVORITES)
            Answer.NEVER -> actions.block(visit.place)
            else -> {}
        }
    }
}

class VisitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra("name") ?: return
        Notifications.show(context, ("visit|$name").hashCode(), Notifications.VISIT, "How was $name?",
            "Tap to tell Tablewhere. Loved it adds it to Favorites; Never again blacklists it.", "tablewhere://visit", quiet = true)
    }
}

