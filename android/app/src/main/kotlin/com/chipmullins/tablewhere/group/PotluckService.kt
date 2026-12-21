package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.PotluckItem
import com.chipmullins.tablewhere.data.Prefs
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.util.Date

sealed class PotluckError(message: String) : Exception(message) {
    class AlreadyClaimed(who: String) : PotluckError("$who just claimed that. Pick something else?")
    class Gone : PotluckError("That isn’t on the list anymore.")
    class TooMany : PotluckError("This potluck’s list is full.")
    class NeedsName : PotluckError("Add your name first, so everyone knows who’s bringing it.")
    class Started : PotluckError("The potluck has started, so the list is locked.")
    class Full(category: String) : PotluckError("Every spot in $category is taken.")
}

/**
 * Potluck items (sessions/{id}/items/{itemId}): claiming, giving back, extras,
 * categories, and the hosts' edits (PotluckService.swift). The Firestore rules
 * decide who can do what: hosts change anything; everyone else claims what's
 * free, gives back their own, and adds or edits their own extras and spots.
 */
object PotluckService {
    private val db get() = FirebaseFirestore.getInstance()
    private val functions get() = FirebaseFunctions.getInstance("us-central1")

    private fun items(sessionId: String): CollectionReference = GroupService.sessionRef(sessionId).collection("items")

    /** The name you go by in this potluck, kept within the rules' limit. */
    private fun myName(sessionId: String): String {
        val fallback = GroupService.displayName ?: throw PotluckError.NeedsName()
        return GroupService.nameIn(sessionId, fallback).take(30)
    }

    // Everyone

    /** "I'll bring it": claims something nobody's bringing. Joins first, so you get its pushes. */
    suspend fun claim(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        val name = myName(sessionId)
        val ref = items(sessionId).document(item.id)
        try {
            db.runTransaction<Any?> { tx ->
                val data = tx.get(ref).data ?: throw PotluckError.Gone()
                if (data["status"] != PotluckItem.Status.NEEDED.raw) throw PotluckError.Gone()
                val other = data["claimedByID"] as? String
                if (other != null && other != uid) throw PotluckError.AlreadyClaimed(data["claimedBy"] as? String ?: "Someone")
                tx.update(ref, mapOf("claimedBy" to name, "claimedByID" to uid, "claimedAt" to FieldValue.serverTimestamp()))
                null
            }.await()
        } catch (e: FirebaseFirestoreException) {
            (e.cause as? PotluckError)?.let { throw it }
            throw e
        }
    }

    /**
     * Gives back what you said you'd bring: it's open again. Your own extra is
     * removed instead, and so is a spot in a category (the category gets it back).
     */
    suspend fun giveBack(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val ref = items(sessionId).document(item.id)
        if ((item.extra && item.addedById == uid) || item.isSpot) {
            // A host clearing someone's spot says who did it, so they hear about it.
            if (item.isSpot && item.claimedById != null && item.claimedById != uid) ref.update("removedByID", uid).await()
            ref.delete().await()
            return
        }
        ref.update(mapOf(
            "claimedBy" to FieldValue.delete(), "claimedByID" to FieldValue.delete(),
            "claimedAt" to FieldValue.delete(), "changedByID" to uid,
        )).await()
    }

    /** Leaving: what you were bringing goes back on the list (your extras and spots go). */
    suspend fun giveBackAll(sessionId: String, uid: String) {
        val docs = runCatching { items(sessionId).whereEqualTo("claimedByID", uid).get().await().documents }.getOrNull() ?: return
        for (doc in docs) {
            val ownExtra = doc.getBoolean("extra") == true && doc.getString("addedByID") == uid
            if (ownExtra || doc.getString("spotOf") != null) runCatching { doc.reference.delete().await() }
            else runCatching {
                doc.reference.update(mapOf(
                    "claimedBy" to FieldValue.delete(), "claimedByID" to FieldValue.delete(),
                    "claimedAt" to FieldValue.delete(), "changedByID" to uid,
                )).await()
            }
        }
    }

    /**
     * Adds to the potluck. A host's addition goes on the list (as a category
     * when it has spots, or claimed by them); a guest's is an extra they're bringing.
     */
    suspend fun addItem(name: String, sessionId: String, asHost: Boolean, claim: Boolean, count: Int, spots: Int = 1) {
        if (count >= PotluckItem.MAX_ITEMS) throw PotluckError.TooMany()
        val clean = PotluckItem.cleanName(name)
        if (clean.isEmpty()) return
        val uid = GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        val me = myName(sessionId)
        val ref = items(sessionId).document()
        val data = mutableMapOf<String, Any>(
            "id" to ref.id, "name" to clean, "addedBy" to me, "addedByID" to uid,
            "status" to PotluckItem.Status.NEEDED.raw, "extra" to !asHost, "createdAt" to Timestamp(Date()),
        )
        if (asHost && spots > 1) data["spots"] = spots.coerceAtMost(PotluckItem.MAX_SPOTS)
        else if (claim || !asHost) {
            data["claimedBy"] = me; data["claimedByID"] = uid; data["claimedAt"] = FieldValue.serverTimestamp()
        }
        ref.set(data).await()
    }

    // Suggestions (1.4)

    /** Guests: suggests something the potluck needs, with an optional note, for an organizer to add. */
    suspend fun suggest(name: String, note: String, sessionId: String, count: Int) {
        if (count >= PotluckItem.MAX_ITEMS) throw PotluckError.TooMany()
        val clean = PotluckItem.cleanName(name)
        if (clean.isEmpty()) return
        val uid = GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        val me = myName(sessionId)
        val ref = items(sessionId).document()
        val data = mutableMapOf<String, Any>(
            "id" to ref.id, "name" to clean, "addedBy" to me, "addedByID" to uid,
            "status" to PotluckItem.Status.SUGGESTED.raw, "extra" to false, "createdAt" to Timestamp(Date()),
        )
        note.replace("\n", " ").trim().take(PotluckItem.MAX_REASON_LENGTH).takeIf { it.isNotEmpty() }?.let { data["reason"] = it }
        ref.set(data).await()
    }

    /** Organizers: puts a suggestion on the list (whoever suggested it hears). */
    suspend fun acceptSuggestion(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        items(sessionId).document(item.id).update(mapOf(
            "status" to PotluckItem.Status.NEEDED.raw, "reason" to FieldValue.delete(), "changedByID" to uid,
        )).await()
    }

    /** Organizers say a suggestion isn't needed (whoever suggested it hears), or you take back your own. */
    suspend fun declineSuggestion(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val ref = items(sessionId).document(item.id)
        if (item.addedById != uid) ref.update("removedByID", uid).await()
        ref.delete().await()
    }

    /** When you want reminders for this potluck (`remind` on your member doc; the server reads it). */
    suspend fun setReminder(choice: com.chipmullins.tablewhere.core.PotluckReminder, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        GroupService.sessionRef(sessionId).collection("members").document(uid)
            .set(mapOf("remind" to choice.raw), com.google.firebase.firestore.SetOptions.merge()).await()
    }

    // Categories

    /** Takes a spot in a category, saying what you're bringing ("Brownies") or not yet (TBD). */
    suspend fun claimSpot(category: PotluckItem, what: String, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        val me = myName(sessionId)
        val named = PotluckItem.cleanName(what)
        val ref = items(sessionId).document()
        val data = mutableMapOf<String, Any>(
            "id" to ref.id, "name" to named.ifEmpty { category.name }, "addedBy" to me, "addedByID" to uid,
            "claimedBy" to me, "claimedByID" to uid, "claimedAt" to FieldValue.serverTimestamp(),
            "status" to PotluckItem.Status.NEEDED.raw, "extra" to false, "createdAt" to Timestamp(Date()),
            "spotOf" to category.id,
        )
        if (named.isEmpty()) data["tbd"] = true
        ref.set(data).await()
    }

    /** Changes what you're bringing in your spot (blank: back to TBD). */
    suspend fun editSpot(spot: PotluckItem, what: String, categoryName: String, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val named = PotluckItem.cleanName(what)
        items(sessionId).document(spot.id).update(
            if (named.isEmpty()) mapOf("name" to categoryName, "tbd" to true, "changedByID" to uid)
            else mapOf("name" to named, "tbd" to false, "changedByID" to uid)
        ).await()
    }

    // Hosts

    /** How many spots a category has (1 makes it a single dish again). */
    suspend fun setSpots(category: PotluckItem, spots: Int, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val count = spots.coerceIn(1, PotluckItem.MAX_SPOTS)
        items(sessionId).document(category.id).update(mapOf(
            "spots" to (if (count > 1) count else FieldValue.delete()), "changedByID" to uid,
        )).await()
    }

    /** Renames a dish (hosts, or a guest's own extra). */
    suspend fun rename(item: PotluckItem, name: String, sessionId: String) {
        val clean = PotluckItem.cleanName(name)
        if (clean.isEmpty() || clean == item.name) return
        val uid = GroupService.ensureSignedIn()
        items(sessionId).document(item.id).update(mapOf("name" to clean, "changedByID" to uid)).await()
    }

    /** "Not needed anymore", with an optional reason everyone sees. */
    suspend fun markNotNeeded(item: PotluckItem, reason: String, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val text = reason.trim().take(PotluckItem.MAX_REASON_LENGTH)
        items(sessionId).document(item.id).update(mapOf(
            "status" to PotluckItem.Status.NOT_NEEDED.raw,
            "reason" to (text.ifEmpty { null } ?: FieldValue.delete()), "changedByID" to uid,
        )).await()
    }

    /** Puts something back on the list. */
    suspend fun markNeeded(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        items(sessionId).document(item.id).update(mapOf(
            "status" to PotluckItem.Status.NEEDED.raw, "reason" to FieldValue.delete(), "changedByID" to uid,
        )).await()
    }

    /**
     * Takes it off for good. If someone else is bringing it, it's marked with
     * who removed it first, so the server tells them. A category takes its spots.
     */
    suspend fun remove(item: PotluckItem, sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val ref = items(sessionId).document(item.id)
        if (item.isCategory) {
            val spots = items(sessionId).whereEqualTo("spotOf", item.id).get().await().documents
            for (spot in spots) {
                val claimer = spot.getString("claimedByID")
                if (claimer != null && claimer != uid) runCatching { spot.reference.update("removedByID", uid).await() }
                runCatching { spot.reference.delete().await() }
            }
        }
        if (item.claimedById != null && item.claimedById != uid) ref.update("removedByID", uid).await()
        ref.delete().await()
    }

    /** The creator chooses planners (up to 3). */
    suspend fun setPlanner(sessionId: String, memberId: String, isPlanner: Boolean) {
        GroupService.ensureSignedIn()
        GroupService.sessionRef(sessionId).update("hosts",
            if (isPlanner) FieldValue.arrayUnion(memberId) else FieldValue.arrayRemove(memberId)).await()
    }

    /** Hosts change the date and time, the address, the note, and extras at once. */
    suspend fun updateDetails(sessionId: String, meetTime: Instant, address: String, note: String, allowsExtras: Boolean) {
        GroupService.ensureSignedIn()
        val text = note.trim().take(GroupSession.MAX_NOTE_LENGTH)
        GroupService.sessionRef(sessionId).update(mapOf(
            "meetTime" to Timestamp(Date.from(meetTime)), "meetTimeLabel" to MeetTimes.label(meetTime),
            "address" to address.trim().take(GroupSession.MAX_ADDRESS_LENGTH),
            "note" to (text.ifEmpty { null } ?: FieldValue.delete()), "allowsExtras" to allowsExtras,
        )).await()
    }

    // The same you on every device

    /** Your personal link: opening it on a laptop signs in as you there. The same link every time. */
    suspend fun personalLink(sessionId: String): String {
        GroupService.ensureSignedIn()
        GroupService.joinIfNeeded(sessionId)
        val result = functions.getHttpsCallable("personalLink").call(mapOf("sessionId" to sessionId)).await()
        return (result.data as? Map<*, *>)?.get("url") as? String ?: throw IllegalStateException("No link")
    }

    /** Hosts: "Same person as…" folds someone who joined twice into the right person. */
    suspend fun mergeMember(sessionId: String, from: String, into: String) {
        GroupService.ensureSignedIn()
        functions.getHttpsCallable("mergeMembers").call(mapOf("sessionId" to sessionId, "from" to from, "into" to into)).await()
    }

    /** After a name change in Settings: uses it in your open potlucks that haven't started. */
    suspend fun renameInPotlucks(name: String, prefs: Prefs) {
        val trimmed = name.trim().take(30)
        if (trimmed.isEmpty()) return
        val uid = GroupService.existingUserId() ?: return
        for (id in prefs.recentSessionIds) {
            val doc = runCatching { GroupService.sessionRef(id).get().await() }.getOrNull() ?: continue
            if (doc.getString("mode") != GroupMode.POTLUCK.raw || doc.getString("status") != "open") continue
            val session = sessionFrom(doc) ?: continue
            if (session.potluckStarted()) continue
            runCatching {
                GroupService.sessionRef(id).collection("members").document(uid).update("name", trimmed).await()
                prefs.setGroupName(id, trimmed)
            }
        }
    }
}
