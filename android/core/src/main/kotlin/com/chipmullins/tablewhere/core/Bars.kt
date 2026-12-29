package com.chipmullins.tablewhere.core

/**
 * Bars (1.5): Apple's Nightlife places, labeled "Bar". Searches bring a few
 * back, and they're hidden until you turn Bars on (Randomizer.Rules.includeBars).
 * A name search still finds one. Same rules as Swift `Bars` and web `isBar`.
 */
object Bars {
    /** The label search gives a place from Apple's Nightlife category. */
    const val LABEL = "Bar"

    fun isBar(category: String): Boolean = category == LABEL

    /** Nightlife that isn't somewhere to meet friends: dropped from searches entirely. */
    private val leftOut = listOf(
        "gentlemens club", "gentleman s club", "gentlemen s club", "strip club", "cabaret", "adult",
        "smoke shop", "vape", "hookah lounge", "dispensary",
    )

    fun isLeftOut(name: String): Boolean {
        val n = " " + Text.normalize(name) + " "
        return leftOut.any { n.contains(" $it ") }
    }
}
