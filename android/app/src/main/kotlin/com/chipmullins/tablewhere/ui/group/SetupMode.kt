package com.chipmullins.tablewhere.ui.group

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.ui.graphics.vector.ImageVector
import com.chipmullins.tablewhere.core.GroupMode

/** The ways to plan (SetupMode.swift), in the order New group plan lists them. */
enum class SetupMode(val title: String, val subtitle: String, val icon: ImageVector, val startTitle: String, val mode: GroupMode, val surprise: Boolean = false) {
    VOTE("Vote", "Everyone votes on a few places", Icons.Rounded.PanTool, "Start the vote", GroupMode.VOTE),
    SPIN("Spin our picks", "Everyone adds one place, then the wheel picks", Icons.Rounded.Groups, "Start the spin", GroupMode.SPIN),
    SURPRISE("Surprise us", "The wheel picks from places nearby", Icons.Rounded.AutoAwesome, "Start the wheel", GroupMode.SPIN, surprise = true),
    PLAN("I’ll pick", "You choose where and when", Icons.Rounded.Place, "Send the plan", GroupMode.PLAN),
    ORDER("Order together", "Everyone adds what they want; you place one order and split the bill", Icons.Rounded.ShoppingBag, "Create & invite", GroupMode.ORDER),
    POTLUCK("Potluck", "Everyone plans what to bring to the potluck", Icons.Rounded.Restaurant, "Create & invite", GroupMode.POTLUCK);

    companion object {
        /** The chips' order once you've chosen: it wraps into even lines. */
        val chips = listOf(VOTE, PLAN, SURPRISE, SPIN, POTLUCK, ORDER)
    }
}
