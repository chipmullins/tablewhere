package com.chipmullins.tablewhere.ui.group

import com.chipmullins.tablewhere.core.GroupMode

/** The four ways to decide (SetupMode.swift). */
enum class SetupMode(val title: String, val subtitle: String, val mode: GroupMode, val surprise: Boolean = false) {
    VOTE("Vote", "Everyone votes on a few places", GroupMode.VOTE),
    SPIN("Spin our picks", "Everyone adds one place, then the wheel picks", GroupMode.SPIN),
    SURPRISE("Surprise us", "The wheel picks from places nearby", GroupMode.SPIN, surprise = true),
    PLAN("I’ll pick", "You choose where and when", GroupMode.PLAN),
    POTLUCK("Potluck", "Everyone plans what to bring to the potluck", GroupMode.POTLUCK),
    ORDER("Order together", "Everyone adds what they want; you place one order and split the bill", GroupMode.ORDER);
}

/** Which mode New group plan opens on (set by the Decide together cards). */
object CreateDefaults { var mode: SetupMode = SetupMode.VOTE }
