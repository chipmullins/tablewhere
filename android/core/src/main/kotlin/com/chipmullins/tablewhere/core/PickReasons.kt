package com.chipmullins.tablewhere.core

/** One short fact about a pick, shown as a pill under its name: "One of your favorites", "3 of 4 votes", "Out of 24 places". */
data class PickReason(val icon: Icon, val text: String) {
    enum class Icon { HEART, BOOKMARK, CHECK, FILTER, PERSON, LIST }
}

/**
 * Why it was picked: up to three facts about a pick, most meaningful first.
 *
 * They're facts about the place, never claims about why the dice landed there:
 * picks are random. Solo reasons can be personal (your lists), so they only ever
 * show on your own phone; group reasons are things everyone in the plan can
 * already see. The iOS app and the web page say the same things.
 */
object PickReasons {
    const val MAX_COUNT = 3

    /** A solo spin of nearby places (not your own wheel, a typed place or a home meal). */
    fun solo(name: String, category: String, onFavorites: Boolean, onToTry: Boolean, cuisines: Set<CuisineFilter>,
             diet: DietFilter, noFastFood: Boolean, poolSize: Int, localOnly: Boolean = false): List<PickReason> {
        val reasons = mutableListOf<PickReason>()
        if (onFavorites) reasons += PickReason(PickReason.Icon.HEART, "One of your favorites")
        else if (onToTry) reasons += PickReason(PickReason.Icon.BOOKMARK, "On your To try list")
        CuisineFilter.specific.firstOrNull { it in cuisines && it.matches(name, category) }?.let {
            reasons += PickReason(PickReason.Icon.CHECK, "${it.label}, like you asked")
        }
        if (diet != DietFilter.NONE) reasons += PickReason(PickReason.Icon.CHECK, "Fits your ${diet.label.lowercase()} filter")
        // A local spot isn't a fast-food chain, so one line says both.
        if (localOnly) reasons += PickReason(PickReason.Icon.CHECK, "Local spot, like you asked")
        else if (noFastFood) reasons += PickReason(PickReason.Icon.CHECK, "Not fast food, like you asked")
        if (poolSize > 1) reasons += PickReason(PickReason.Icon.LIST, "Out of $poolSize places")
        return reasons.take(MAX_COUNT)
    }

    /** A group plan's winner, the same for everyone in it. None for "I'll pick" plans and potlucks. */
    fun group(session: GroupSession, winner: GroupOption, votes: Int, totalVotes: Int): List<PickReason> {
        val reasons = mutableListOf<PickReason>()
        when (session.mode) {
            GroupMode.VOTE -> if (totalVotes > 0)
                reasons += PickReason(PickReason.Icon.CHECK, "$votes of $totalVotes vote${if (totalVotes == 1) "" else "s"}")
            GroupMode.SPIN -> if (!session.isSurprise) winner.addedBy.trim().takeIf { it.isNotEmpty() }?.let {
                reasons += PickReason(PickReason.Icon.PERSON, "$it’s pick")
            }
            else -> return emptyList()
        }
        if (session.groupFilters?.isActive == true) reasons += PickReason(PickReason.Icon.FILTER, "Fits the group’s filters")
        if (session.mode == GroupMode.SPIN && session.options.size > 1) {
            val n = session.options.size
            reasons += PickReason(PickReason.Icon.LIST, if (session.isSurprise) "Out of $n places nearby" else "Out of $n places")
        }
        return reasons.take(MAX_COUNT)
    }
}
