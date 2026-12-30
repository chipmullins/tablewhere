package com.chipmullins.tablewhere.group

import android.content.Context
import com.chipmullins.tablewhere.BuildConfig
import com.chipmullins.tablewhere.core.GroupArea
import com.chipmullins.tablewhere.core.GroupBlacklist
import com.chipmullins.tablewhere.core.GroupEta
import com.chipmullins.tablewhere.core.GroupFilters
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupRsvp
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.GroupStatus
import com.chipmullins.tablewhere.core.GroupVote
import com.chipmullins.tablewhere.core.JoinCode
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.CountdownRemoval
import com.chipmullins.tablewhere.data.Geo
import com.chipmullins.tablewhere.data.ListActions
import com.chipmullins.tablewhere.data.Prefs
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import java.time.Instant

sealed class GroupError(message: String) : Exception(message) {
    class NotConfigured : GroupError("Group plans aren’t available right now.")
    class SessionNotFound : GroupError("This group plan has ended or doesn’t exist.")
    class NotOwner : GroupError("Only the person who started this pick can lock it in.")
    class AlreadyAdded : GroupError("That place is already in the vote.")
    class OptionsFull : GroupError("This pick already has 12 places, the most it can hold.")
    class AlreadyPicked : GroupError("You’ve already added your pick. Everyone gets one.")
    class Closed : GroupError("This pick is locked in, so places can’t be added or changed.")
    class NotAllowed(rule: String) : GroupError("That place isn’t allowed in this group ($rule).")
}

/**
 * Reads and writes group plans in Firestore, the same documents iOS and the
 * web page use (GroupService.swift):
 *   sessions/{id}, …/members/{uid}, …/votes/{uid}, …/rsvps/{uid},
 *   …/devices/{uid} (this phone's countdown settings + FCM token), …/eta/{uid}
 * Everyone signs in anonymously.
 */
object GroupService {
    /** Outlives any one screen: a held spin result still goes out if you leave the plan. */
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    private lateinit var app: Context
    private val prefs get() = Prefs.get(app)

    fun init(context: Context) { app = context.applicationContext }

    val isConfigured: Boolean get() = BuildConfig.HAS_FIREBASE && FirebaseApp.getApps(app).isNotEmpty()

    private val db get() = FirebaseFirestore.getInstance()
    private val auth get() = FirebaseAuth.getInstance()

    val currentUserId: String? get() = if (isConfigured) auth.currentUser?.uid else null

    /** The name you set (Settings, or the first time you join), if any. */
    val displayName: String? get() = prefs.displayName.value?.trim()?.ifEmpty { null }

    /** Signs in anonymously if needed and returns the user ID. */
    suspend fun ensureSignedIn(): String {
        if (!isConfigured) throw GroupError.NotConfigured()
        auth.currentUser?.let { return it.uid }
        return auth.signInAnonymously().await().user!!.uid
    }

    /** The signed-in user without ever signing in as someone new (background work). */
    suspend fun existingUserId(waitMs: Long = 3000): String? {
        if (!isConfigured) return null
        val deadline = System.currentTimeMillis() + waitMs
        while (true) {
            auth.currentUser?.let { return it.uid }
            if (System.currentTimeMillis() > deadline) return null
            delay(200)
        }
    }

    fun sessionRef(id: String): DocumentReference = db.collection("sessions").document(id)
    private fun joinCodeRef(code: String) = db.collection("joinCodes").document(code)

    // Create & join

    suspend fun createSession(
        title: String, mode: GroupMode, options: List<GroupOption>, closesInMinutes: Int?, displayName: String,
        area: GroupArea? = null, meetTime: Instant? = null, note: String? = null, asksRsvp: Boolean = false,
        rsvpBy: Instant? = null, surprise: Boolean = false, expectedCount: Int? = null, groupFilters: GroupFilters? = null,
        order: com.chipmullins.tablewhere.core.OrderInfo? = null, closesAt: Instant? = null,
    ): GroupSession {
        val uid = ensureSignedIn()
        val code = unusedJoinCode()
        val ref = db.collection("sessions").document()
        val opts = options.map { it.copy(addedById = uid) }
        val session = GroupSession(
            id = ref.id, title = title, joinCode = code, createdBy = uid, createdByName = displayName,
            createdAt = Instant.now(), closesAt = closesAt ?: closesInMinutes?.let { Instant.now().plusSeconds(it * 60L) },
            mode = mode, status = if (mode == GroupMode.PLAN) GroupStatus.DECIDED else GroupStatus.OPEN,
            options = opts, winnerId = if (mode == GroupMode.PLAN) opts.firstOrNull()?.id else null,
            meetTime = meetTime,
            picksBy = if (mode == GroupMode.SPIN && !surprise) opts.firstOrNull()?.let { mapOf(uid to it.id) } else null,
            note = cleanNote(note), area = area,
            asksRsvp = if (mode == GroupMode.PLAN && asksRsvp) true else null,
            rsvpBy = if (mode == GroupMode.PLAN && asksRsvp) rsvpBy else null,
            surprise = if (mode == GroupMode.SPIN && surprise) true else null,
            expectedCount = clampedExpected(expectedCount, mode, surprise),
            groupFilters = cleanFilters(groupFilters, mode, surprise, area),
            order = if (mode == GroupMode.ORDER) (order ?: com.chipmullins.tablewhere.core.OrderInfo()) else null,
        )
        val data = session.toMap().toMutableMap()
        if (mode == GroupMode.PLAN) data["announced"] = true
        session.meetTime?.let { data["meetTimeLabel"] = MeetTimes.label(it) }
        ref.set(data).await()
        joinCodeRef(code).set(mapOf("sessionId" to session.id, "createdBy" to uid)).await()
        join(session.id, displayName)
        UsageStats.record(app, when (mode) {
            GroupMode.VOTE -> UsageStats.Stat.GROUPS_VOTE
            GroupMode.SPIN -> UsageStats.Stat.GROUPS_SPIN
            GroupMode.PLAN -> UsageStats.Stat.GROUPS_PLAN
            GroupMode.POTLUCK -> UsageStats.Stat.GROUPS_POTLUCK
            GroupMode.ORDER -> UsageStats.Stat.GROUPS_ORDER
        })
        return session
    }

    /**
     * Starts a potluck (createPotluck in GroupService.swift): the date and time,
     * where, the list (each a dish, or a category with spots), and whether
     * guests can bring their own. With no list, guests always can.
     */
    suspend fun createPotluck(title: String, meetTime: Instant, address: String, note: String?,
                              allowsExtras: Boolean, items: List<Pair<String, Int>>, displayName: String): GroupSession {
        val uid = ensureSignedIn()
        val code = unusedJoinCode()
        val ref = db.collection("sessions").document()
        val list = items.map { (n, spots) -> com.chipmullins.tablewhere.core.PotluckItem.cleanName(n) to spots }
            .filter { it.first.isNotEmpty() }.take(com.chipmullins.tablewhere.core.PotluckItem.MAX_ITEMS)
        val session = GroupSession(
            id = ref.id, title = title, joinCode = code, createdBy = uid, createdByName = displayName,
            createdAt = Instant.now(), mode = GroupMode.POTLUCK, status = GroupStatus.OPEN, options = emptyList(),
            meetTime = meetTime, note = cleanNote(note), hosts = emptyList(),
            address = address.trim().take(GroupSession.MAX_ADDRESS_LENGTH), allowsExtras = allowsExtras || list.isEmpty(),
        )
        val data = session.toMap().toMutableMap()
        data["meetTimeLabel"] = MeetTimes.label(meetTime)
        ref.set(data).await()
        joinCodeRef(code).set(mapOf("sessionId" to session.id, "createdBy" to uid)).await()
        join(session.id, displayName)
        if (list.isNotEmpty()) {
            val host = nameIn(session.id, displayName).take(40)
            val batch = db.batch()
            val start = System.currentTimeMillis()
            list.forEachIndexed { i, (name, spots) ->
                val itemRef = ref.collection("items").document()
                val item = mutableMapOf<String, Any>(
                    "id" to itemRef.id, "name" to name, "addedBy" to host, "addedByID" to uid,
                    "status" to "needed", "extra" to false,
                    "createdAt" to com.google.firebase.Timestamp(java.util.Date(start + i)),
                )
                if (spots > 1) item["spots"] = spots.coerceAtMost(com.chipmullins.tablewhere.core.PotluckItem.MAX_SPOTS)
                batch.set(itemRef, item)
            }
            batch.commit().await()
        }
        UsageStats.record(app, UsageStats.Stat.GROUPS_POTLUCK)
        return session
    }

    /** Group filters only apply where friends add picks; a distance limit needs the group area. */
    fun cleanFilters(f: GroupFilters?, mode: GroupMode, surprise: Boolean, area: GroupArea?): GroupFilters? {
        if (f == null || !(mode == GroupMode.VOTE || (mode == GroupMode.SPIN && !surprise))) return null
        val clean = if (area == null) f.copy(maxMiles = null) else f
        return clean.takeIf { it.isSet }
    }

    fun clampedExpected(count: Int?, mode: GroupMode, surprise: Boolean): Int? {
        if (count == null || !(mode == GroupMode.VOTE || (mode == GroupMode.SPIN && !surprise))) return null
        return count.coerceIn(GroupSession.EXPECTED_COUNT_RANGE)
    }

    private fun cleanNote(note: String?): String? = note?.trim()?.take(GroupSession.MAX_NOTE_LENGTH)?.ifEmpty { null }

    suspend fun setGroupFilters(sessionId: String, filters: GroupFilters, area: GroupArea?) {
        // A distance limit measures from the group area, so it needs one.
        val clean = if (area == null) filters.copy(maxMiles = null) else filters
        val value: Any = if (clean.isSet) clean.toMap(area) else FieldValue.delete()
        sessionRef(sessionId).update("groupFilters", value).await()
    }

    suspend fun setExpectedCount(sessionId: String, count: Int?) {
        val value: Any = count?.coerceIn(GroupSession.EXPECTED_COUNT_RANGE) ?: FieldValue.delete()
        sessionRef(sessionId).update("expectedCount", value).await()
    }

    suspend fun findSession(joinCode: String): GroupSession {
        ensureSignedIn()
        val code = JoinCode.normalize(joinCode)
        if (code.length != 6) throw GroupError.SessionNotFound()
        val id = joinCodeRef(code).get().await().getString("sessionId") ?: throw GroupError.SessionNotFound()
        return fetchSession(id)
    }

    /**
     * For Discover's plan card: the session, or null if it's gone, unreachable,
     * or a kind this app doesn't know (from a newer version).
     */
    suspend fun fetchKnownSession(id: String): GroupSession? {
        val doc = runCatching { sessionRef(id).get().await() }.getOrNull() ?: return null
        val raw = doc.getString("mode")
        if (raw != null && GroupMode.entries.none { it.raw == raw }) return null
        return sessionFrom(doc)
    }

    /** Whether you've voted in this session (false if signed out or offline). */
    suspend fun hasVoted(sessionId: String): Boolean {
        val uid = currentUserId ?: return false
        return runCatching { sessionRef(sessionId).collection("votes").document(uid).get().await().exists() }.getOrDefault(false)
    }

    suspend fun fetchSession(id: String): GroupSession {
        val doc = sessionRef(id).get().await()
        return sessionFrom(doc) ?: throw GroupError.SessionNotFound()
    }

    private suspend fun unusedJoinCode(): String {
        repeat(5) {
            val code = JoinCode.make()
            if (!joinCodeRef(code).get().await().exists()) return code
        }
        return JoinCode.make()
    }

    suspend fun join(sessionId: String, displayName: String) {
        val uid = ensureSignedIn()
        val name = uniqueName(displayName, sessionId, uid)
        prefs.setGroupName(sessionId, name)
        val data = mutableMapOf<String, Any>("id" to uid, "name" to name, "joinedAt" to FieldValue.serverTimestamp())
        prefs.fcmToken.value?.let { data["fcmToken"] = it }
        data["blockedHashes"] = GroupBlacklist.hashes(ListActions(app).blockedIds(), sessionId)
        sessionRef(sessionId).collection("members").document(uid).set(data, SetOptions.merge()).await()
        prefs.rememberSession(sessionId)
        saveDevice(sessionId)
    }

    private val joined = mutableSetOf<String>()

    /** Joins with your saved name unless you're already in (just looking doesn't join). */
    suspend fun joinIfNeeded(sessionId: String) {
        if (sessionId in joined) return
        val name = prefs.displayName.value ?: return
        val uid = ensureSignedIn()
        val ref = sessionRef(sessionId).collection("members").document(uid)
        // The plan screen listens to members, so this is usually already on the phone.
        val cached = runCatching { ref.get(Source.CACHE).await() }.getOrNull()
        val member = if (cached?.exists() == true) cached else runCatching { ref.get().await() }.getOrNull()
        if (member?.exists() != true) join(sessionId, name)
        else {
            // Not awaited: nothing here needs the server to confirm it.
            val hashes = GroupBlacklist.hashes(ListActions(app).blockedIds(), sessionId)
            ref.update("blockedHashes", hashes)
        }
        joined += sessionId
    }

    fun nameIn(sessionId: String, fallback: String): String = prefs.groupName(sessionId) ?: fallback

    /** "Sam", or "Sam 2" if someone else in the group already uses it. */
    private suspend fun uniqueName(name: String, sessionId: String, uid: String): String {
        val trimmed = name.trim()
        val docs = runCatching { sessionRef(sessionId).collection("members").get().await().documents }.getOrNull() ?: return trimmed
        val taken = docs.filter { it.id != uid }.mapNotNull { it.getString("name")?.lowercase() }.toSet()
        if (trimmed.lowercase() !in taken) return trimmed
        for (n in 2..20) if ("$trimmed $n".lowercase() !in taken) return "$trimmed $n"
        return trimmed
    }

    suspend fun shareBlacklist(sessionId: String) {
        val uid = runCatching { ensureSignedIn() }.getOrNull() ?: return
        val hashes = GroupBlacklist.hashes(ListActions(app).blockedIds(), sessionId)
        runCatching { sessionRef(sessionId).collection("members").document(uid).update("blockedHashes", hashes).await() }
    }

    // This phone's countdown settings (devices/{uid}). Private: only you and the server read it.

    suspend fun saveDevice(sessionId: String) {
        val uid = existingUserId() ?: return
        val data = mutableMapOf<String, Any>(
            "platform" to "android",
            "leadMinutes" to prefs.leadHours.value.coerceIn(1, 8) * 60,
            "removeWhen" to CountdownRemoval.fromRaw(prefs.removal.value).raw,
            "countdownOn" to prefs.countdownOn.value,
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        data["fcmToken"] = prefs.fcmToken.value ?: FieldValue.delete()
        runCatching { sessionRef(sessionId).collection("devices").document(uid).set(data, SetOptions.merge()).await() }
    }

    suspend fun saveDeviceEverywhere() { prefs.recentSessionIds.forEach { saveDevice(it) } }

    /** The countdown this phone is showing, so the server doesn't start a second one. */
    suspend fun saveActivityMeet(sessionId: String, meetTime: Instant) {
        val uid = existingUserId() ?: return
        runCatching {
            sessionRef(sessionId).collection("devices").document(uid)
                .set(mapOf("activityMeet" to meetTime.ts(), "updatedAt" to FieldValue.serverTimestamp()), SetOptions.merge()).await()
        }
    }

    /** This phone's leave-by time, so the server's countdown shows it. A time, never a location. */
    suspend fun saveLeavePlan(sessionId: String, leaveAt: Instant, travelMinutes: Int, meetTime: Instant) {
        val uid = existingUserId() ?: return
        runCatching {
            sessionRef(sessionId).collection("devices").document(uid).set(mapOf(
                "leaveAt" to leaveAt.ts(), "travelMinutes" to travelMinutes.coerceIn(0, 1440),
                "planMeet" to meetTime.ts(), "updatedAt" to FieldValue.serverTimestamp(),
            ), SetOptions.merge()).await()
        }
    }

    /** A new FCM token: saved on every group this phone is in. */
    suspend fun updatePushToken(token: String) {
        val uid = runCatching { ensureSignedIn() }.getOrNull() ?: return
        for (id in prefs.recentSessionIds) {
            runCatching { sessionRef(id).collection("members").document(uid).set(mapOf("fcmToken" to token), SetOptions.merge()).await() }
            saveDevice(id)
        }
    }

    // Taking part

    suspend fun vote(sessionId: String, optionId: String, displayName: String) {
        val uid = ensureSignedIn()
        joinIfNeeded(sessionId)
        sessionRef(sessionId).collection("votes").document(uid).set(mapOf(
            "voterID" to uid, "voterName" to nameIn(sessionId, displayName), "optionID" to optionId, "votedAt" to FieldValue.serverTimestamp(),
        )).await()
    }

    suspend fun removeVote(sessionId: String) {
        val uid = ensureSignedIn()
        sessionRef(sessionId).collection("votes").document(uid).delete().await()
    }

    /**
     * Adds a place within the group's limits (one pick each; a vote's creator up
     * to 12). Using your pick again swaps it in place. A transaction.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun addOption(sessionId: String, option: GroupOption) {
        val uid = ensureSignedIn()
        joinIfNeeded(sessionId)
        val ref = sessionRef(sessionId)
        val opt = option.copy(addedById = uid, addedBy = nameIn(sessionId, option.addedBy))
        val data = opt.toMap()
        try {
            db.runTransaction<Any?> { tx ->
                val snap = tx.get(ref)
                val fields = snap.data ?: throw GroupError.SessionNotFound()
                if (fields["status"] != GroupStatus.OPEN.raw) throw GroupError.Closed()
                // The organizer may have changed the filters after the picker opened.
                val filters = GroupFilters.fromMap(fields["groupFilters"] as? Map<String, Any?>)
                filters?.rule(opt.name, opt.category)?.let { throw GroupError.NotAllowed(it) }
                // The distance limit: a spin's every pick, a vote's suggestions.
                val isVoteOwner = fields["mode"] == GroupMode.VOTE.raw && fields["createdBy"] == uid
                val areaMap = fields["area"] as? Map<String, Any?>
                val areaLat = (areaMap?.get("latitude") as? Number)?.toDouble()
                val areaLon = (areaMap?.get("longitude") as? Number)?.toDouble()
                if (!isVoteOwner && filters != null && areaLat != null && areaLon != null) {
                    filters.distanceRule(opt.latitude, opt.longitude, GroupArea("", areaLat, areaLon))?.let { throw GroupError.NotAllowed(it) }
                }
                val existing = fields["options"] as? List<Map<String, Any?>> ?: emptyList()
                val picks = fields["picksBy"] as? Map<String, Any?> ?: emptyMap()
                val isOwner = fields["createdBy"] == uid
                val isSpin = fields["mode"] == GroupMode.SPIN.raw
                val usesPick = isSpin || !isOwner
                val oldPick = if (usesPick) picks[uid] as? String else null
                val others = existing.filter { oldPick == null || it["id"] != oldPick }
                if (others.any { isSamePlace(it, opt.id, opt.name, opt.latitude, opt.longitude) }) throw GroupError.AlreadyAdded()
                val index = oldPick?.let { p -> existing.indexOfFirst { it["id"] == p } } ?: -1
                if (index >= 0) {
                    val list = existing.toMutableList<Any>()
                    list[index] = data
                    tx.update(ref, mapOf("options" to list, "picksBy.$uid" to opt.id))
                    return@runTransaction null
                }
                if (existing.size >= GroupSession.MAX_OPTIONS) throw GroupError.OptionsFull()
                val update = mutableMapOf<String, Any>("options" to FieldValue.arrayUnion(data))
                if (usesPick) update["picksBy.$uid"] = opt.id
                tx.update(ref, update)
                null
            }.await()
        } catch (e: FirebaseFirestoreException) {
            (e.cause as? GroupError)?.let { throw it }
            throw e
        }
        UsageStats.record(app, UsageStats.Stat.GROUP_PICKS)
    }

    /** Same ID, or the same name within ~160 m (web and phones can disagree by a few meters). */
    fun isSamePlace(data: Map<String, Any?>, id: String, name: String, lat: Double, lon: Double): Boolean {
        if (data["id"] == id) return true
        val other = (data["name"] as? String)?.trim()?.lowercase() ?: return false
        if (other != name.trim().lowercase()) return false
        val oLat = (data["latitude"] as? Number)?.toDouble() ?: return false
        val oLon = (data["longitude"] as? Number)?.toDouble() ?: return false
        return Geo.meters(lat, lon, oLat, oLon) < 160
    }

    // On my way

    /**
     * Shares your arrival time (never your location). Merged so `leftAt` survives.
     * With `waitForServer` false it
     * returns as soon as Firestore has it locally (your card updates at once)
     * and the write reaches the server in the background, retrying if offline.
     */
    suspend fun shareEta(sessionId: String, eta: Instant?, status: GroupEta.Status, lateMinutes: Int? = null,
                         lateNote: String? = null, leftAt: Instant? = null, waitForServer: Boolean = true) {
        val uid = ensureSignedIn()
        joinIfNeeded(sessionId)
        val data = mutableMapOf<String, Any>(
            "userID" to uid,
            "name" to nameIn(sessionId, prefs.displayName.value ?: "Someone").take(30),
            "status" to status.raw,
            "updatedAt" to FieldValue.serverTimestamp(),
            "eta" to (eta?.ts() ?: FieldValue.delete()),
            "etaLabel" to (eta?.let { MeetTimes.time(it).take(24) } ?: FieldValue.delete()),
            "lateMinutes" to (lateMinutes ?: FieldValue.delete()),
            "lateNote" to (lateNote ?: FieldValue.delete()),
        )
        leftAt?.let { data["leftAt"] = it.ts() }
        val write = sessionRef(sessionId).collection("eta").document(uid).set(data, SetOptions.merge())
        if (waitForServer) write.await()
    }

    suspend fun removeEta(sessionId: String) {
        val uid = runCatching { ensureSignedIn() }.getOrNull() ?: return
        runCatching { sessionRef(sessionId).collection("eta").document(uid).delete().await() }
    }

    // RSVPs ("I'll pick" plans)

    suspend fun rsvp(sessionId: String, going: Boolean, guests: Int, displayName: String) {
        val uid = ensureSignedIn()
        val member = runCatching { sessionRef(sessionId).collection("members").document(uid).get().await().exists() }.getOrDefault(false)
        if (!member) join(sessionId, displayName)
        val answer = GroupRsvp(uid, nameIn(sessionId, displayName), going, guests)
        sessionRef(sessionId).collection("rsvps").document(uid).set(mapOf(
            "userID" to uid, "name" to answer.name.take(40), "going" to answer.going, "guests" to answer.guests,
            "answeredAt" to FieldValue.serverTimestamp(),
        )).await()
        UsageStats.record(app, UsageStats.Stat.RSVPS)
    }

    suspend fun removeRsvp(sessionId: String) {
        val uid = ensureSignedIn()
        sessionRef(sessionId).collection("rsvps").document(uid).delete().await()
    }

    suspend fun setRsvp(sessionId: String, asks: Boolean, by: Instant?) {
        ensureSignedIn()
        val rsvpBy: Any? = if (!asks) FieldValue.delete() else by?.ts()
        sessionRef(sessionId).update(mapOf("asksRSVP" to asks, "rsvpBy" to rsvpBy, "rsvpClosedNotified" to FieldValue.delete())).await()
    }

    suspend fun changePlanPlace(sessionId: String, place: Place, displayName: String) {
        val uid = ensureSignedIn()
        val option = GroupOption(place, displayName, uid)
        sessionRef(sessionId).update(mapOf("options" to listOf(option.toMap()), "winnerID" to option.id)).await()
    }

    // Owner actions

    /** Locks in the result. `announce = false` holds "It's decided!" while the wheel plays. */
    suspend fun decide(session: GroupSession, votes: List<GroupVote>, ruledOut: Set<String> = emptySet(), announce: Boolean = true): String? {
        val uid = ensureSignedIn()
        if (!session.isOwnedBy(uid)) throw GroupError.NotOwner()
        val winner = session.pickWinner(votes, ruledOut) ?: return null
        val update = mutableMapOf<String, Any>(
            "status" to GroupStatus.DECIDED.raw, "winnerID" to winner, "announced" to announce,
            "heldAt" to if (announce) FieldValue.delete() else FieldValue.serverTimestamp(),
        )
        session.meetTime?.let { update["meetTimeLabel"] = MeetTimes.label(it) }
        sessionRef(session.id).update(update).await()
        return winner
    }

    suspend fun announce(sessionId: String) {
        ensureSignedIn()
        sessionRef(sessionId).update(mapOf("announced" to true, "heldAt" to FieldValue.delete())).await()
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun removeOption(optionId: String, session: GroupSession) {
        val uid = ensureSignedIn()
        if (!session.isOwnedBy(uid)) throw GroupError.NotOwner()
        val ref = sessionRef(session.id)
        db.runTransaction<Any?> { tx ->
            val fields = tx.get(ref).data ?: throw GroupError.SessionNotFound()
            if (fields["status"] != GroupStatus.OPEN.raw) throw GroupError.Closed()
            val options = (fields["options"] as? List<Map<String, Any?>> ?: emptyList()).filter { it["id"] != optionId }
            val update = mutableMapOf<String, Any>("options" to options)
            (fields["picksBy"] as? Map<String, Any?>)?.forEach { (person, picked) -> if (picked == optionId) update["picksBy.$person"] = FieldValue.delete() }
            tx.update(ref, update)
            null
        }.await()
        runCatching { ref.collection("votes").whereEqualTo("optionID", optionId).get().await().documents.forEach { it.reference.delete() } }
    }

    suspend fun reopen(session: GroupSession) {
        val uid = ensureSignedIn()
        if (!session.isOwnedBy(uid)) throw GroupError.NotOwner()
        sessionRef(session.id).update(mapOf(
            "status" to GroupStatus.OPEN.raw, "winnerID" to FieldValue.delete(), "closesAt" to FieldValue.delete(),
            "announced" to FieldValue.delete(), "heldAt" to FieldValue.delete(),
            "readyNotifiedFor" to FieldValue.delete(), "closingNudged" to FieldValue.delete(),
        )).await()
    }

    /** Ends a plan for everyone: votes, members, join code, then the session. */
    suspend fun endSession(session: GroupSession) {
        val uid = ensureSignedIn()
        if (!session.isOwnedBy(uid)) throw GroupError.NotOwner()
        val ref = sessionRef(session.id)
        runCatching { ref.collection("devices").document(uid).delete().await() }
        for (name in listOf("votes", "rsvps", "eta", "items", "orders", "members")) {
            // Orders can only be listed in an order (and the server clears them anyway).
            if (name == "orders" && session.mode != GroupMode.ORDER) continue
            ref.collection(name).get().await().documents.forEach { it.reference.delete().await() }
        }
        runCatching { joinCodeRef(session.joinCode).delete().await() }
        ref.delete().await()
        prefs.forgetSession(session.id)
    }

    suspend fun leaveSession(sessionId: String) {
        val uid = ensureSignedIn()
        val ref = sessionRef(sessionId)
        for (c in listOf("votes", "rsvps", "eta", "devices")) runCatching { ref.collection(c).document(uid).delete().await() }
        // A potluck: what you were bringing goes back on the list (your extras and spots go).
        runCatching { PotluckService.giveBackAll(sessionId, uid) }
        // An order still taking orders: yours comes off (after that it's been placed, so it stays).
        runCatching { if (fetchSession(sessionId).takesOrders()) OrderService.removeMine(sessionId) }
        ref.collection("members").document(uid).delete().await()
        joined -= sessionId
        prefs.forgetSession(sessionId)
    }

    suspend fun setMeetTime(sessionId: String, date: Instant) {
        ensureSignedIn()
        sessionRef(sessionId).update(mapOf("meetTime" to date.ts(), "meetTimeLabel" to MeetTimes.label(date))).await()
    }

    suspend fun setNote(sessionId: String, note: String) {
        ensureSignedIn()
        val text = note.trim().take(GroupSession.MAX_NOTE_LENGTH)
        sessionRef(sessionId).update("note", if (text.isEmpty()) FieldValue.delete() else text).await()
    }

    /** A message people can act on instead of Firebase's raw text. */
    fun message(error: Throwable): String {
        if (error is GroupError || error is PotluckError) return error.message ?: ""
        (error.cause as? GroupError)?.let { return it.message ?: "" }
        (error.cause as? PotluckError)?.let { return it.message ?: "" }
        if (error is com.google.firebase.functions.FirebaseFunctionsException) return "That didn’t go through. Check your connection and try again."
        if (error is FirebaseFirestoreException) return when (error.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> "That didn’t go through. Voting may have closed, or the group changed. Pull down to refresh."
            FirebaseFirestoreException.Code.UNAVAILABLE, FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> "You’re offline. Check your connection and try again."
            FirebaseFirestoreException.Code.NOT_FOUND -> "This group plan has ended or doesn’t exist."
            else -> "Something went wrong. Try again in a moment."
        }
        return "Something went wrong. Try again in a moment."
    }

    /** The web vote link: https://forkroad-app.web.app/v/<id>. Opens the app via App Links. */
    fun link(sessionId: String): String = com.chipmullins.tablewhere.core.GroupLinks.webUrl(sessionId, BuildConfig.WEB_HOST)
}
