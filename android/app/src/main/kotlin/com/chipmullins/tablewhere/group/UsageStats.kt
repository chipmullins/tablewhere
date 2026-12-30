package com.chipmullins.tablewhere.group

import android.content.Context
import com.chipmullins.tablewhere.data.Prefs
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Anonymous daily usage counts (stats/{yyyy-mm-dd}, UTC), the same fields as
 * iOS (UsageStats.swift). Every field must be listed in statFields() in
 * web/firestore.rules. Off in Settings → Share anonymous usage counts.
 */
object UsageStats {
    enum class Stat(val raw: String) {
        ACTIVE_DEVICES("activeDevices"), NEW_DEVICES("newDevices"), SPINS("spins"), GROUPS_VOTE("groupsVote"),
        GROUPS_SPIN("groupsSpin"), GROUPS_PLAN("groupsPlan"), GROUPS_POTLUCK("groupsPotluck"), GROUPS_ORDER("groupsOrder"), RSVPS("rsvps"), GROUP_PICKS("groupPicks"),
        CUSTOM_PLACES("customPlaces"), EAT_IN_SPINS("eatInSpins"), ON_MY_WAY("onMyWay"), RUNNING_LATE("runningLate"),
        TOUR_FINISHED("tourFinished"), TOUR_SKIPPED("tourSkipped"),
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val today: String get() = LocalDate.now(ZoneOffset.UTC).toString()

    fun record(context: Context, stat: Stat) {
        if (!Prefs.get(context).shareStats.value || !GroupService.isConfigured) return
        val day = today
        scope.launch {
            runCatching {
                GroupService.ensureSignedIn()
                FirebaseFirestore.getInstance().collection("stats").document(day)
                    .set(mapOf(stat.raw to FieldValue.increment(1)), SetOptions.merge()).await()
            }
        }
    }

    /** Counts this device once a day; the first day ever is also a new device. */
    fun recordActiveDevice(context: Context) {
        val prefs = Prefs.get(context)
        val day = today
        if (!prefs.shareStats.value || prefs.statsLastActive.value == day) return
        prefs.statsLastActive.value = day
        record(context, Stat.ACTIVE_DEVICES)
        if (!prefs.statsEverActive.value) {
            prefs.statsEverActive.value = true
            record(context, Stat.NEW_DEVICES)
        }
    }
}
