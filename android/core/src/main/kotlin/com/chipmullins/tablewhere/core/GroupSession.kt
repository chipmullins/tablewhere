package com.chipmullins.tablewhere.core

import java.security.MessageDigest
import java.time.Instant
import kotlin.random.Random

// Group decisions. Plain values with no Firebase dependency; the app maps them
// to and from Firestore with the same field names as iOS and the web page.

/** How a group decides. Raw values match Firestore ("vote", "spin", "plan"). */
enum class GroupMode(val raw: String, val defaultTitle: String) {
    /** Everyone votes; most votes wins, ties broken fairly. */
    VOTE("vote", "Where should we eat?"),
    /** Everyone adds a place; the app picks one at random. ("Surprise us" is a spin too.) */
    SPIN("spin", "Spin for where to eat"),
    /** "I'll pick": the creator chose the place and just sends the plan. */
    PLAN("plan", "Dinner plans"),
    /** A potluck: the host lists what's needed, friends claim it (or bring something). */
    POTLUCK("potluck", "Potluck"),
    /** Order together (1.5): one place, everyone adds what they want, the organizer places it and splits the bill. */
    ORDER("order", "Lunch order");

    companion object {
        const val MAX_STARTING_VOTE_OPTIONS = 8
        fun fromRaw(raw: String?): GroupMode = entries.firstOrNull { it.raw == raw } ?: VOTE
    }
}

enum class GroupStatus(val raw: String) {
    OPEN("open"), DECIDED("decided");
    companion object { fun fromRaw(raw: String?): GroupStatus = if (raw == "decided") DECIDED else OPEN }
}

/** A restaurant on the table in a group session. */
data class GroupOption(
    val id: String,
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val address: String? = null,
    val phoneNumber: String? = null,
    val websiteUrl: String? = null,
    val addedBy: String,
    val addedById: String? = null,
) {
    constructor(place: Place, addedBy: String, addedById: String? = null) : this(
        id = place.id, name = place.name, category = place.category,
        latitude = place.latitude, longitude = place.longitude,
        address = place.address, phoneNumber = place.phoneNumber, websiteUrl = place.websiteUrl,
        addedBy = addedBy, addedById = addedById,
    )

    /** Back to a Place (distance unknown, so 0). */
    val place: Place
        get() = Place(name, category, latitude, longitude, 0.0, phoneNumber, websiteUrl, address, id)
}

/** Where a plan is looking for places, set by the creator. */
data class GroupArea(val name: String, val latitude: Double, val longitude: Double)

/** Filters the organizer turned on for everyone's picks. Missing keys decode as off. */
data class GroupFilters(
    val noFastFood: Boolean = false,
    val noCoffeeSweets: Boolean = false,
    /** "Local spots only" (1.5): no chains. */
    val localOnly: Boolean = false,
    /** "Show bars" (1.5): bars show in everyone's picker. Not a limit. Saved as "bars". */
    val allowBars: Boolean = false,
    /**
     * "Keep picks within" (1.5): miles from the group area, or null for no limit.
     * Spin our picks: everyone's pick. Vote: others' suggestions (GroupSession.limitsDistance).
     */
    val maxMiles: Int? = null,
) {
    /** Something is limited (No fast food, Local spots only, a distance…). */
    val isActive: Boolean get() = noFastFood || noCoffeeSweets || localOnly || maxMiles != null
    /** Anything is on, Show bars included: worth saving with the group. */
    val isSet: Boolean get() = isActive || allowBars

    /** Why a place this far out can't be added ("over 5 mi away"), or null. */
    fun distanceRule(latitude: Double, longitude: Double, area: GroupArea?): String? {
        val max = maxMiles ?: return null
        area ?: return null
        return if (miles(area.latitude, area.longitude, latitude, longitude) > max + 0.05) "over $max mi away" else null
    }

    fun rule(name: String, category: String): String? {
        if (noFastFood && (FastFood.isFastFood(name) || category == "Fast food")) return "no fast food"
        if (noCoffeeSweets && CoffeeAndSweets.matches(name, category)) return "no coffee & sweets"
        if (localOnly && Chains.isChain(name)) return "local spots only"
        return null
    }

    fun allows(place: Place): Boolean = rule(place.name, place.category) == null

    val summary: String?
        get() {
            var text = limits
            maxMiles?.let { m -> text = text?.let { "$it · within $m mi" } ?: "Picks within $m mi in this group" }
            if (!allowBars) return text
            return text?.let { "$it · bars included" } ?: "Bars included in this group"
        }

    private val limits: String?
        get() {
            val noes = listOfNotNull("fast food".takeIf { noFastFood }, "coffee & sweets".takeIf { noCoffeeSweets })
            val no = if (noes.isEmpty()) null else "no " + noes.joinToString(" or ")
            return when {
                localOnly && no != null -> "Local spots only, $no in this group"
                localOnly -> "Local spots only in this group"
                no != null -> no.replaceFirstChar { it.uppercase() } + " in this group"
                else -> null
            }
        }

    /** As Firestore stores it, with the distance limit's box (which the rules check). */
    fun toMap(area: GroupArea?): Map<String, Any> = buildMap {
        put("noFastFood", noFastFood); put("noCoffeeSweets", noCoffeeSweets); put("localOnly", localOnly); put("bars", allowBars)
        val m = maxMiles
        if (m != null && area != null) { put("maxMiles", m); put("box", box(area, m)) }
    }

    companion object {
        /** The distances the organizer can choose. */
        val DISTANCE_CHOICES = listOf(2, 5, 10, 25)

        fun fromMap(map: Map<String, Any?>?): GroupFilters? = map?.let {
            GroupFilters(
                it["noFastFood"] as? Boolean ?: false,
                it["noCoffeeSweets"] as? Boolean ?: false,
                it["localOnly"] as? Boolean ?: false,
                it["bars"] as? Boolean ?: false,
                (it["maxMiles"] as? Number)?.toInt(),
            )
        }

        /** The box around [area] that holds every point within [miles] (for the rules, which can't do trigonometry). */
        fun box(area: GroupArea, miles: Int): Map<String, Double> {
            val latDelta = miles / 69.0
            val lonDelta = miles / maxOf(1.0, 69.17 * Math.cos(Math.toRadians(area.latitude)))
            return mapOf("minLat" to area.latitude - latDelta, "maxLat" to area.latitude + latDelta,
                "minLon" to area.longitude - lonDelta, "maxLon" to area.longitude + lonDelta)
        }

        /** Straight-line miles between two points. */
        fun miles(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
            val a = Math.sin(dLat / 2).let { it * it } +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
            return 2 * 3958.8 * Math.asin(minOf(1.0, Math.sqrt(a)))
        }
    }
}

/** One group decision: "Friday dinner". */
data class GroupSession(
    val id: String,
    val title: String,
    val joinCode: String,
    val createdBy: String,
    val createdByName: String,
    val createdAt: Instant = Instant.now(),
    val closesAt: Instant? = null,
    val mode: GroupMode,
    val status: GroupStatus = GroupStatus.OPEN,
    val options: List<GroupOption>,
    val winnerId: String? = null,
    val meetTime: Instant? = null,
    /** user ID → option ID: who has used their one pick. */
    val picksBy: Map<String, String>? = null,
    val note: String? = null,
    val area: GroupArea? = null,
    val asksRsvp: Boolean? = null,
    val rsvpBy: Instant? = null,
    /** The result has been shared ("It's decided!" sent). Null on older sessions = shared. */
    val announced: Boolean? = null,
    /** "Surprise us": a spin filled with up to 12 random places nearby. */
    val surprise: Boolean? = null,
    val expectedCount: Int? = null,
    val groupFilters: GroupFilters? = null,
    /** Potluck planners' user IDs (up to 3), besides the creator. */
    val hosts: List<String>? = null,
    /** Potluck: where it is (as typed). */
    val address: String? = null,
    /** Potluck: guests can add something that isn't on the list. */
    val allowsExtras: Boolean? = null,
    /** Order together: the stage, pickup or delivery, the organizer's handles, and who has ordered. */
    val order: OrderInfo? = null,
) {
    // Potluck

    val isPotluck: Boolean get() = mode == GroupMode.POTLUCK

    /** Once a potluck starts, the list is locked for guests. */
    fun potluckStarted(now: Instant = Instant.now()): Boolean {
        if (!isPotluck) return false
        val meet = meetTime ?: return false
        return !meet.isAfter(now)
    }

    /** Planners besides the creator. */
    val coHosts: List<String> get() = hosts ?: emptyList()

    /** The creator or a planner: can change the list and the details. */
    fun isHost(userId: String): Boolean = createdBy == userId || userId in coHosts

    val trimmedAddress: String? get() = address?.trim()?.ifEmpty { null }

    val takesExtras: Boolean get() = allowsExtras == true

    // Order together
    val isOrder: Boolean get() = mode == GroupMode.ORDER
    /** Where the group is ordering from. */
    val orderPlace: GroupOption? get() = if (isOrder) options.firstOrNull() else null
    val orderStage: OrderStage get() = order?.stage ?: OrderStage.COLLECTING
    /** Still taking orders: collecting, and the order-by time (if any) hasn't passed. */
    fun takesOrders(now: Instant = Instant.now()): Boolean =
        isOrder && status == GroupStatus.OPEN && orderStage == OrderStage.COLLECTING && (closesAt == null || closesAt.isAfter(now))
    fun hasOrdered(userId: String): Boolean = order?.ordered?.get(userId) == true

    val countsPeople: Boolean get() = mode == GroupMode.VOTE || (mode == GroupMode.SPIN && !isSurprise)

    fun headcount(joined: Int): Int? {
        if (!countsPeople || status != GroupStatus.OPEN || expectedCount == null) return null
        return maxOf(expectedCount, joined)
    }

    fun notJoinedYet(joined: Int): Int {
        if (!countsPeople || status != GroupStatus.OPEN || (mode == GroupMode.SPIN && options.size >= MAX_OPTIONS)) return 0
        return maxOf(0, (expectedCount ?: 0) - joined)
    }

    val isSurprise: Boolean get() = mode == GroupMode.SPIN && surprise == true
    val hasRsvp: Boolean get() = asksRsvp == true

    fun rsvpOpen(now: Instant = Instant.now()): Boolean {
        if (!hasRsvp) return false
        val by = rsvpBy ?: return true
        return by.isAfter(now)
    }

    val trimmedNote: String? get() = note?.trim()?.ifEmpty { null }

    val winner: GroupOption? get() = winnerId?.let { id -> options.firstOrNull { it.id == id } }

    fun isOwnedBy(userId: String): Boolean = createdBy == userId

    /** The place this person added with their one pick. */
    fun pickOf(userId: String): GroupOption? {
        picksBy?.get(userId)?.let { id -> options.firstOrNull { it.id == id }?.let { return it } }
        if (mode == GroupMode.SPIN) return options.firstOrNull { it.addedById == userId }
        return null
    }

    fun isTimeUp(now: Instant = Instant.now()): Boolean {
        if (status != GroupStatus.OPEN) return false
        val c = closesAt ?: return false
        return !c.isAfter(now)
    }

    fun acceptsChanges(now: Instant = Instant.now()): Boolean = status == GroupStatus.OPEN && !isTimeUp(now)

    /** One pick each, except the creator of a vote, who can add up to the limit. */
    /** The distance limit applies: a spin's every pick, a vote's suggestions (not its organizer's). */
    fun limitsDistance(userId: String): Boolean {
        if (groupFilters?.maxMiles == null || area == null) return false
        return mode == GroupMode.SPIN || (mode == GroupMode.VOTE && !isOwnedBy(userId))
    }

    /** Why this person can't add this place ("no fast food", "over 5 mi away"), or null. */
    fun ruleOut(name: String, category: String, latitude: Double, longitude: Double, userId: String): String? {
        groupFilters?.rule(name, category)?.let { return it }
        if (!limitsDistance(userId)) return null
        return groupFilters?.distanceRule(latitude, longitude, area)
    }

    fun canAdd(userId: String, now: Instant = Instant.now()): Boolean {
        if (mode == GroupMode.PLAN || isPotluck || isSurprise || !acceptsChanges(now) || options.size >= MAX_OPTIONS) return false
        if (mode == GroupMode.VOTE && isOwnedBy(userId)) return true
        return pickOf(userId) == null
    }

    // Group blacklist

    /** Blacklisted (or filtered-out) places can't win. If everything is, nothing is. */
    fun ruledOutIds(members: List<GroupMember>): Set<String> {
        val blocked = blockedOptionIds(members)
        return if (blocked.size == options.size) emptySet() else blocked
    }

    fun everythingRuledOut(members: List<GroupMember>): Boolean =
        options.isNotEmpty() && blockedOptionIds(members).size == options.size

    private fun blockedOptionIds(members: List<GroupMember>): Set<String> {
        val blocked = members.flatMap { it.blockedHashes ?: emptyList() }.toSet()
        val ids = filteredOutIds.toMutableSet()
        if (blocked.isEmpty()) return ids
        options.forEach { if (GroupBlacklist.hash(it.id, id) in blocked) ids.add(it.id) }
        return ids
    }

    val filteredOutIds: Set<String>
        get() {
            val f = groupFilters ?: return emptySet()
            if (!f.isActive) return emptySet()
            return options.filter { f.rule(it.name, it.category) != null }.map { it.id }.toSet()
        }

    fun filterRule(place: Place): String? {
        if (mode == GroupMode.PLAN || isPotluck || isSurprise) return null
        return groupFilters?.rule(place.name, place.category)
    }

    fun eligibleLeader(votes: List<GroupVote>, ruledOut: Set<String>): String? =
        Tally(eligibleOptions(ruledOut), votes).leader

    fun eligibleOptions(ruledOut: Set<String>): List<GroupOption> =
        options.filter { it.id !in ruledOut }.ifEmpty { options }

    /** Most votes (random among ties) or a random spin, skipping ruled-out places. */
    fun pickWinner(votes: List<GroupVote>, ruledOut: Set<String> = emptySet(), random: Random = Random.Default): String? {
        val eligible = eligibleOptions(ruledOut)
        return when (mode) {
            GroupMode.VOTE -> {
                val leaders = Tally(eligible, votes).leaders
                if (leaders.isNotEmpty()) leaders.random(random)
                else eligible.randomOrNull(random)?.id
            }
            GroupMode.SPIN -> eligible.randomOrNull(random)?.id
            GroupMode.PLAN -> options.firstOrNull()?.id
            GroupMode.POTLUCK, GroupMode.ORDER -> null
        }
    }

    /** In a spin, members who haven't added their pick yet. */
    fun waitingOnPicks(members: List<GroupMember>): List<GroupMember> {
        if (mode != GroupMode.SPIN || isSurprise || options.size >= MAX_OPTIONS) return emptyList()
        return members.filter { pickOf(it.id) == null }
    }

    companion object {
        const val MAX_OPTIONS = 12
        const val MAX_NOTE_LENGTH = 120
        /** Most potluck planners besides the creator (the Firestore rules check the same). */
        const val MAX_CO_HOSTS = 3
        const val MAX_ADDRESS_LENGTH = 200
        val EXPECTED_COUNT_RANGE = 2..30
    }
}

/**
 * Shares blacklists without listing them in the open: each place ID is hashed with
 * the session ID. Must match iOS and `blockedHash` in web/public/app.js.
 */
object GroupBlacklist {
    fun hash(placeId: String, sessionId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$sessionId|$placeId".toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun hashes(placeIds: List<String>, sessionId: String, limit: Int = 300): List<String> =
        placeIds.take(limit).map { hash(it, sessionId) }
}

/** One person's vote, stored one per person. */
data class GroupVote(val voterId: String, val voterName: String, val optionId: String, val votedAt: Instant? = null)

/** One person's answer to an "I'll pick" plan. */
class GroupRsvp(val userId: String, val name: String, val going: Boolean, guests: Int = 0, val answeredAt: Instant? = null) {
    val guests: Int = if (going) guests.coerceIn(0, MAX_GUESTS) else 0
    val id: String get() = userId

    companion object { const val MAX_GUESTS = 4 }
}

/** "6 coming (4 + 2 guests) · 1 can't make it". The creator counts as coming unless they said no. */
class RsvpCount(rsvps: List<GroupRsvp>, creatorId: String? = null, creatorName: String? = null) {
    val going: List<GroupRsvp>
    val notGoing: List<GroupRsvp>

    init {
        val all = rsvps.toMutableList()
        if (creatorId != null && rsvps.none { it.userId == creatorId }) {
            all.add(GroupRsvp(creatorId, creatorName ?: "Organizer", true))
        }
        val order = compareBy<GroupRsvp, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        going = all.filter { it.going }.sortedWith(order)
        notGoing = all.filter { !it.going }.sortedWith(order)
    }

    val people: Int get() = going.size
    val guests: Int get() = going.sumOf { it.guests }
    val total: Int get() = people + guests

    val summary: String
        get() {
            var text = "$total coming"
            if (guests > 0) text += " ($people + $guests guest${if (guests == 1) "" else "s"})"
            if (notGoing.isNotEmpty()) text += " · ${notGoing.size} can’t make it"
            return text
        }
}

data class GroupMember(
    val id: String,
    val name: String,
    val joinedAt: Instant? = null,
    val blockedHashes: List<String>? = null,
    /** Potlucks (1.4): when this person wants reminders ("both", "day", "soon", "off"). Null: both. */
    val remind: String? = null,
) {
    val reminder: PotluckReminder get() = PotluckReminder.fromRaw(remind)
}

/** When someone wants potluck reminders (1.4): about a day before, about 2 hours before, both, or none. */
enum class PotluckReminder(val raw: String, val label: String, val line: String) {
    BOTH("both", "The day before and 2 hours before", "Reminders the day before and 2 hours before"),
    DAY("day", "The day before", "Reminder the day before"),
    SOON("soon", "2 hours before", "Reminder 2 hours before"),
    OFF("off", "No reminders", "No reminders");

    companion object { fun fromRaw(raw: String?): PotluckReminder = entries.firstOrNull { it.raw == raw } ?: BOTH }
}

/** One person's "On my way": an arrival time and status, never a location. */
data class GroupEta(
    val userId: String,
    val name: String,
    val eta: Instant?,
    val etaLabel: String? = null,
    val leftAt: Instant? = null,
    val status: Status,
    val lateMinutes: Int? = null,
    val lateNote: String? = null,
) {
    enum class Status(val raw: String) {
        ON_THE_WAY("onTheWay"), LATE("late"), ARRIVED("arrived");
        companion object { fun fromRaw(raw: String?): Status = entries.firstOrNull { it.raw == raw } ?: ON_THE_WAY }
    }

    val id: String get() = userId

    /** "Sam ~7:05", "Sam arrived", "Sam ~15 min late", "Sam running late". */
    fun short(time: (Instant) -> String): String {
        val first = name.split(" ").firstOrNull { it.isNotEmpty() } ?: name
        return when (status) {
            Status.ARRIVED -> "$first arrived"
            Status.LATE -> when {
                lateMinutes != null -> "$first ~$lateMinutes min late"
                eta != null -> "$first late, ~${time(eta)}"
                else -> "$first running late"
            }
            Status.ON_THE_WAY -> if (eta != null) "$first ~${time(eta)}" else "$first on the way"
        }
    }

    companion object { val LATE_CHOICES = listOf(10, 15, 30) }
}

/** "Sam ~7:05 · Alex ~7:12 · Jo hasn't left". You show as "you". */
object ArrivalBoard {
    fun line(etas: List<GroupEta>, members: List<GroupMember>, me: String?, time: (Instant) -> String): String? {
        val sorted = etas.sortedWith { a, b ->
            val aArr = a.status == GroupEta.Status.ARRIVED
            val bArr = b.status == GroupEta.Status.ARRIVED
            if (aArr != bArr) return@sortedWith if (aArr) -1 else 1
            val ae = a.eta?.toEpochMilli() ?: Long.MAX_VALUE
            val be = b.eta?.toEpochMilli() ?: Long.MAX_VALUE
            ae.compareTo(be)
        }
        val parts = sorted.map { eta ->
            if (eta.userId == me) eta.copy(name = "You").short(time) else eta.short(time)
        }.toMutableList()
        val shared = etas.map { it.userId }.toSet()
        val notYet = members.filter { it.id !in shared }
            .map { if (it.id == me) "you" else (it.name.split(" ").firstOrNull { s -> s.isNotEmpty() } ?: it.name) }
        if (notYet.isNotEmpty()) {
            parts.add(
                when {
                    notYet == listOf("you") -> "you haven’t left"
                    notYet.size == 1 -> "${notYet[0]} hasn’t left"
                    notYet.size <= 3 -> "${notYet.joinToString(", ")} haven’t left"
                    else -> "${notYet.size} haven’t left"
                }
            )
        }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }
}
