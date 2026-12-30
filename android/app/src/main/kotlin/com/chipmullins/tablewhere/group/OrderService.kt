package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.BillSplit
import com.chipmullins.tablewhere.core.GroupMode
import com.chipmullins.tablewhere.core.GroupOption
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.OrderEntry
import com.chipmullins.tablewhere.core.OrderInfo
import com.chipmullins.tablewhere.core.OrderStage
import com.chipmullins.tablewhere.core.PayLinks
import com.chipmullins.tablewhere.core.PickupKind
import com.chipmullins.tablewhere.core.Receipt
import com.chipmullins.tablewhere.core.ReceiptLine
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.util.Date

sealed class OrderError(message: String) : Exception(message) {
    class Closed : OrderError("Orders are closed. Ask the organizer if it’s not too late.")
    class NeedsName : OrderError("Add your name first, so the organizer knows whose order it is.")
    class Empty : OrderError("Say what you’d like first.")
}

/**
 * Order together (OrderService.swift): sessions/{id} with mode "order", and
 * its private orders/. The Firestore rules decide who can do what: you write
 * your own order while it's taking orders; the organizer places it, fills in
 * the receipt, and sends everyone their share.
 */
object OrderService {
    private val db get() = FirebaseFirestore.getInstance()

    fun orders(sessionId: String): CollectionReference = GroupService.sessionRef(sessionId).collection("orders")

    /** Starts a group order: where from, an optional order-by time, pickup or delivery, and your pay handles. */
    suspend fun create(title: String, option: GroupOption, orderBy: Instant?, kind: PickupKind, covered: Boolean, venmo: String?,
                       cashApp: String?, note: String?, displayName: String): GroupSession {
        val session = GroupService.createSession(
            title = title, mode = GroupMode.ORDER, options = listOf(option), closesInMinutes = null,
            displayName = displayName, note = note,
            order = OrderInfo(kind = kind, covered = covered,
                venmo = if (covered) null else PayLinks.cleanHandle(venmo, '@'),
                cashApp = if (covered) null else PayLinks.cleanHandle(cashApp, '$')),
            closesAt = orderBy?.takeIf { it.isAfter(Instant.now()) },
        )
        return session
    }

    /** Adds or changes your order, and marks you as ordered (both or neither). */
    suspend fun saveMine(sessionId: String, text: String, priceCents: Long?, note: String?) {
        val uid = GroupService.ensureSignedIn()
        val fallback = GroupService.displayName ?: throw OrderError.NeedsName()
        val clean = text.trim().take(OrderEntry.MAX_TEXT)
        if (clean.isEmpty()) throw OrderError.Empty()
        if (!GroupService.fetchSession(sessionId).takesOrders()) throw OrderError.Closed()
        GroupService.joinIfNeeded(sessionId)
        val name = GroupService.nameIn(sessionId, fallback).take(40)
        val cleanNote = note?.trim()?.take(OrderEntry.MAX_NOTE)?.ifEmpty { null }
        val ref = orders(sessionId).document(uid)
        val exists = runCatching { ref.get().await().exists() }.getOrDefault(false)
        val batch = db.batch()
        if (exists) {
            batch.update(ref, mapOf(
                "name" to name, "text" to clean, "updatedAt" to FieldValue.serverTimestamp(),
                "priceCents" to (priceCents?.coerceIn(0, 100_000) ?: FieldValue.delete()),
                "note" to (cleanNote ?: FieldValue.delete()),
            ))
        } else {
            batch.set(ref, buildMap<String, Any> {
                put("name", name); put("text", clean); put("updatedAt", FieldValue.serverTimestamp())
                priceCents?.let { put("priceCents", it.coerceIn(0, 100_000)) }
                cleanNote?.let { put("note", it) }
            })
        }
        batch.update(GroupService.sessionRef(sessionId), "order.ordered.$uid", true)
        batch.commit().await()
    }

    suspend fun removeMine(sessionId: String) {
        val uid = GroupService.ensureSignedIn()
        val batch = db.batch()
        batch.delete(orders(sessionId).document(uid))
        batch.update(GroupService.sessionRef(sessionId), "order.ordered.$uid", FieldValue.delete())
        batch.commit().await()
    }

    suspend fun place(sessionId: String) {
        GroupService.sessionRef(sessionId).update("order.stage", OrderStage.PLACED.raw).await()
    }

    suspend fun reopen(sessionId: String) {
        GroupService.sessionRef(sessionId).update(mapOf(
            "order.stage" to OrderStage.COLLECTING.raw, "order.totalCents" to FieldValue.delete(),
        )).await()
    }

    /**
     * Everyone's share from the receipt (one batch, so nobody sees half). [people]
     * can include the organizer without an order; only people with orders get a share written.
     */
    suspend fun sendTotals(sessionId: String, receipt: Receipt, owners: List<String?>, splitEvenly: Boolean,
                           people: List<String>, withOrders: Set<String>) {
        val items = BillSplit.itemCents(receipt.lines, owners, people)
        val shares = BillSplit.shares(items, receipt.extras, splitEvenly)
        val batch = db.batch()
        for (person in people.filter { it in withOrders }) {
            val lines = receipt.lines.filterIndexed { i, _ -> owners.getOrNull(i) == person }.take(40).map(::lineData)
            batch.update(orders(sessionId).document(person), mapOf(
                "lines" to lines, "itemsCents" to (items[person] ?: 0L), "shareCents" to (shares[person] ?: 0L),
            ))
        }
        batch.update(GroupService.sessionRef(sessionId), mapOf(
            "order.totalCents" to receipt.expectedTotal, "order.splitEvenly" to splitEvenly,
            "order.receipt" to com.chipmullins.tablewhere.core.SavedReceipt.from(receipt, owners, withOrders).toMap(),
        ))
        batch.commit().await()
    }

    /** Organizer: everyone splits the bill, or it's covered (the company's paying). */
    suspend fun setCovered(sessionId: String, covered: Boolean) {
        GroupService.sessionRef(sessionId).update("order.covered", covered).await()
    }

    fun lineData(line: ReceiptLine): Map<String, Any> =
        mapOf("text" to line.text.take(80), "cents" to line.cents, "quantity" to line.quantity, "isModifier" to line.isModifier)

    suspend fun foodIsHere(sessionId: String, note: String?) {
        val clean = note?.trim()?.take(80)?.ifEmpty { null }
        GroupService.sessionRef(sessionId).update(mapOf(
            "order.stage" to OrderStage.ARRIVED.raw, "order.arrivedNote" to (clean ?: FieldValue.delete()),
        )).await()
    }

    /** "I paid" (yourself), or the organizer ticking someone off. */
    suspend fun markPaid(sessionId: String, userId: String, paid: Boolean) {
        val uid = GroupService.ensureSignedIn()
        orders(sessionId).document(userId).update(mapOf(
            "paid" to paid,
            "paidAt" to (if (paid) FieldValue.serverTimestamp() else FieldValue.delete()),
            "paidBy" to (if (paid) uid else FieldValue.delete()),
        )).await()
    }

    @Suppress("UNCHECKED_CAST")
    fun entry(id: String, d: Map<String, Any?>): OrderEntry = OrderEntry(
        userId = id,
        name = d["name"] as? String ?: "Someone",
        text = d["text"] as? String ?: "",
        priceCents = (d["priceCents"] as? Number)?.toLong(),
        note = d["note"] as? String,
        lines = (d["lines"] as? List<Map<String, Any?>>)?.mapNotNull { l ->
            val text = l["text"] as? String ?: return@mapNotNull null
            val cents = (l["cents"] as? Number)?.toLong() ?: return@mapNotNull null
            ReceiptLine(text, cents, (l["quantity"] as? Number)?.toInt() ?: 1, l["isModifier"] as? Boolean ?: false)
        } ?: emptyList(),
        shareCents = (d["shareCents"] as? Number)?.toLong(),
        paid = d["paid"] as? Boolean ?: false,
    )

    @Suppress("unused") private fun ts(i: Instant) = Timestamp(Date.from(i))
}
