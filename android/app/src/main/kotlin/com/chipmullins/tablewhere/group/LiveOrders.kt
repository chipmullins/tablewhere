package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.OrderEntry
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Order together's orders, live (LiveOrders.swift). The organizer sees
 * everyone's; everyone else only their own (the rules keep orders private).
 */
class LiveOrders(val sessionId: String) {
    private val _orders = MutableStateFlow<List<OrderEntry>>(emptyList())
    val orders: StateFlow<List<OrderEntry>> = _orders.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private var listener: ListenerRegistration? = null
    private var asOrganizer: Boolean? = null

    suspend fun start(organizer: Boolean) {
        if (listener != null && asOrganizer == organizer) return
        val uid = runCatching { GroupService.ensureSignedIn() }.getOrNull() ?: return
        listener?.remove()
        asOrganizer = organizer
        val ref = OrderService.orders(sessionId)
        listener = if (organizer) {
            ref.addSnapshotListener { snap, _ ->
                snap?.let { q ->
                    _orders.value = q.documents.map { OrderService.entry(it.id, it.data ?: emptyMap()) }
                        .sortedBy { it.name.lowercase() }
                    _loaded.value = true
                }
            }
        } else {
            ref.document(uid).addSnapshotListener { snap, _ ->
                _orders.value = snap?.takeIf { it.exists() }?.let { listOf(OrderService.entry(it.id, it.data ?: emptyMap())) } ?: emptyList()
                _loaded.value = true
            }
        }
    }

    fun stop() { listener?.remove(); listener = null; asOrganizer = null }
}
