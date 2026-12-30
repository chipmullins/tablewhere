package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.OrderInfo
import com.chipmullins.tablewhere.core.GroupArea
import com.chipmullins.tablewhere.core.GroupEta
import com.chipmullins.tablewhere.core.GroupFilters
import com.chipmullins.tablewhere.core.GroupMember
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupRsvp
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.GroupStatus
import com.chipmullins.tablewhere.core.GroupVote
import com.chipmullins.tablewhere.core.PotluckItem
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import java.time.Instant
import java.util.Date

// Firestore ↔ core models, with the same field names as iOS (Codable) and the
// web page: "winnerID", "optionID", "addedByID", "websiteURL", "asksRSVP".

internal fun Any?.instant(): Instant? = when (this) {
    is Timestamp -> toDate().toInstant()
    is Date -> toInstant()
    // Swift's JSONEncoder date (seconds since 2001) if a client ever wrote one.
    is Number -> Instant.ofEpochMilli(((toDouble() + 978_307_200) * 1000).toLong())
    else -> null
}

internal fun Instant.ts(): Timestamp = Timestamp(Date.from(this))

private fun Any?.dbl(): Double = (this as? Number)?.toDouble() ?: 0.0

@Suppress("UNCHECKED_CAST")
fun optionFrom(m: Map<String, Any?>): GroupOption = GroupOption(
    id = m["id"] as? String ?: "",
    name = m["name"] as? String ?: "",
    category = m["category"] as? String ?: "Restaurant",
    latitude = m["latitude"].dbl(),
    longitude = m["longitude"].dbl(),
    address = m["address"] as? String,
    phoneNumber = m["phoneNumber"] as? String,
    websiteUrl = m["websiteURL"] as? String,
    addedBy = m["addedBy"] as? String ?: "",
    addedById = m["addedByID"] as? String,
)

/** Optional fields left out when missing, matching iOS and the web page. */
fun GroupOption.toMap(): Map<String, Any> = buildMap {
    put("id", id); put("name", name); put("category", category)
    put("latitude", latitude); put("longitude", longitude); put("addedBy", addedBy)
    address?.let { put("address", it) }
    phoneNumber?.let { put("phoneNumber", it) }
    websiteUrl?.let { put("websiteURL", it) }
    addedById?.let { put("addedByID", it) }
}

@Suppress("UNCHECKED_CAST")
fun sessionFrom(doc: DocumentSnapshot): GroupSession? {
    val d = doc.data ?: return null
    val area = (d["area"] as? Map<String, Any?>)?.let { GroupArea(it["name"] as? String ?: "", it["latitude"].dbl(), it["longitude"].dbl()) }
    return GroupSession(
        id = doc.id,
        title = d["title"] as? String ?: "",
        joinCode = d["joinCode"] as? String ?: "",
        createdBy = d["createdBy"] as? String ?: "",
        createdByName = d["createdByName"] as? String ?: "",
        createdAt = d["createdAt"].instant() ?: Instant.now(),
        closesAt = d["closesAt"].instant(),
        mode = GroupMode.fromRaw(d["mode"] as? String),
        status = GroupStatus.fromRaw(d["status"] as? String),
        options = (d["options"] as? List<Map<String, Any?>>)?.map(::optionFrom) ?: emptyList(),
        winnerId = d["winnerID"] as? String,
        meetTime = d["meetTime"].instant(),
        picksBy = (d["picksBy"] as? Map<String, Any?>)?.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }?.toMap(),
        note = d["note"] as? String,
        area = area,
        asksRsvp = d["asksRSVP"] as? Boolean,
        rsvpBy = d["rsvpBy"].instant(),
        announced = d["announced"] as? Boolean,
        surprise = d["surprise"] as? Boolean,
        expectedCount = (d["expectedCount"] as? Number)?.toInt(),
        groupFilters = GroupFilters.fromMap(d["groupFilters"] as? Map<String, Any?>),
        hosts = (d["hosts"] as? List<*>)?.filterIsInstance<String>(),
        address = d["address"] as? String,
        allowsExtras = d["allowsExtras"] as? Boolean,
        order = OrderInfo.fromMap(d["order"] as? Map<String, Any?>),
    )
}

/** A potluck item (sessions/{id}/items/{itemId}), the same fields as iOS and the web page. */
fun itemFrom(doc: DocumentSnapshot): PotluckItem = PotluckItem(
    id = doc.getString("id") ?: doc.id,
    name = doc.getString("name") ?: "",
    addedBy = doc.getString("addedBy") ?: "",
    addedById = doc.getString("addedByID") ?: "",
    claimedBy = doc.getString("claimedBy"),
    claimedById = doc.getString("claimedByID"),
    claimedAt = doc.get("claimedAt").instant(),
    status = PotluckItem.Status.fromRaw(doc.getString("status")),
    reason = doc.getString("reason"),
    extra = doc.getBoolean("extra") ?: false,
    createdAt = doc.get("createdAt").instant(),
    changedById = doc.getString("changedByID"),
    spots = (doc.get("spots") as? Number)?.toInt(),
    spotOf = doc.getString("spotOf"),
    tbd = doc.getBoolean("tbd"),
)

fun GroupSession.toMap(): Map<String, Any> = buildMap {
    put("id", id); put("title", title); put("joinCode", joinCode)
    put("createdBy", createdBy); put("createdByName", createdByName)
    put("createdAt", createdAt.ts()); put("mode", mode.raw); put("status", status.raw)
    put("options", options.map { it.toMap() })
    closesAt?.let { put("closesAt", it.ts()) }
    winnerId?.let { put("winnerID", it) }
    meetTime?.let { put("meetTime", it.ts()) }
    picksBy?.let { put("picksBy", it) }
    note?.let { put("note", it) }
    area?.let { put("area", mapOf("name" to it.name, "latitude" to it.latitude, "longitude" to it.longitude)) }
    asksRsvp?.let { put("asksRSVP", it) }
    rsvpBy?.let { put("rsvpBy", it.ts()) }
    announced?.let { put("announced", it) }
    surprise?.let { put("surprise", it) }
    expectedCount?.let { put("expectedCount", it) }
    groupFilters?.let { put("groupFilters", it.toMap(area)) }
    hosts?.let { put("hosts", it) }
    address?.let { put("address", it) }
    allowsExtras?.let { put("allowsExtras", it) }
    order?.let { put("order", it.toMap()) }
}

fun voteFrom(doc: DocumentSnapshot) = GroupVote(
    doc.getString("voterID") ?: doc.id, doc.getString("voterName") ?: "", doc.getString("optionID") ?: "", doc.get("votedAt").instant(),
)

@Suppress("UNCHECKED_CAST")
fun memberFrom(doc: DocumentSnapshot) = GroupMember(
    doc.getString("id") ?: doc.id, doc.getString("name") ?: "", doc.get("joinedAt").instant(),
    (doc.get("blockedHashes") as? List<String>), doc.getString("remind"),
)

fun rsvpFrom(doc: DocumentSnapshot) = GroupRsvp(
    doc.getString("userID") ?: doc.id, doc.getString("name") ?: "", doc.getBoolean("going") ?: false,
    (doc.get("guests") as? Number)?.toInt() ?: 0, doc.get("answeredAt").instant(),
)

fun etaFrom(doc: DocumentSnapshot) = GroupEta(
    userId = doc.getString("userID") ?: doc.id,
    name = doc.getString("name") ?: "Someone",
    eta = doc.get("eta").instant(),
    etaLabel = doc.getString("etaLabel"),
    leftAt = doc.get("leftAt").instant(),
    status = GroupEta.Status.fromRaw(doc.getString("status")),
    lateMinutes = (doc.get("lateMinutes") as? Number)?.toInt(),
    lateNote = doc.getString("lateNote"),
)
