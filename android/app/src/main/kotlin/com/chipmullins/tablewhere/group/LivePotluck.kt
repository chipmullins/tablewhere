package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.PotluckItem
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A potluck's list, live (LivePotluck.swift): sessions/{id}/items. */
class LivePotluck(val sessionId: String) {
    private val _items = MutableStateFlow<List<PotluckItem>>(emptyList())
    val items: StateFlow<List<PotluckItem>> = _items.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private var listener: ListenerRegistration? = null

    suspend fun start() {
        if (listener != null) return
        runCatching { GroupService.ensureSignedIn() }.getOrNull() ?: return
        listener = GroupService.sessionRef(sessionId).collection("items").addSnapshotListener { snap, _ ->
            snap?.let { q -> _items.value = q.documents.map(::itemFrom); _loaded.value = true }
        }
    }

    fun stop() { listener?.remove(); listener = null }
}
