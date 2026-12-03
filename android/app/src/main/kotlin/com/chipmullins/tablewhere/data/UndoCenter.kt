package com.chipmullins.tablewhere.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The Undo toast above the tab bar ("Blacklisted Sora · Undo"). */
object UndoCenter {
    data class Toast(val id: Long, val message: String, val undo: (suspend () -> Unit)?)

    private val flow = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> get() = flow

    fun show(message: String, undo: (suspend () -> Unit)? = null) {
        flow.value = Toast(System.nanoTime(), message, undo)
    }

    fun dismiss(id: Long? = null) {
        if (id == null || flow.value?.id == id) flow.value = null
    }
}
