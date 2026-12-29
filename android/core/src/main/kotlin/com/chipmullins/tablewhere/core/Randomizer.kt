package com.chipmullins.tablewhere.core

import kotlin.random.Random

/** Picks a random restaurant while respecting the user's rules. */
object Randomizer {
    data class Rules(
        val blockedPlaceIds: Set<String> = emptySet(),
        /** Category names, compared case-insensitively. */
        val blockedCategories: Set<String> = emptySet(),
        /** Places picked recently. Avoided when possible, never required. */
        val recentPlaceIds: Set<String> = emptySet(),
        /** Places farther than this are left out. Null means no limit. */
        val maxDistanceMeters: Double? = null,
        val excludeFastFood: Boolean = false,
        val excludeCoffeeAndSweets: Boolean = false,
        /** "Local spots only": leaves out chains (see Chains). */
        val localOnly: Boolean = false,
        /** Shows bars (see Bars); off by default. */
        val includeBars: Boolean = false,
    )

    /** Places that pass the hard rules. Recent picks are still included; `pick` handles them. */
    fun eligible(places: List<Place>, rules: Rules): List<Place> {
        val blockedCats = rules.blockedCategories.map { it.lowercase() }.toSet()
        return places.filter { place ->
            when {
                place.id in rules.blockedPlaceIds -> false
                place.category.lowercase() in blockedCats -> false
                rules.maxDistanceMeters != null && place.distanceMeters > rules.maxDistanceMeters -> false
                rules.excludeFastFood && (FastFood.isFastFood(place.name) || place.category == "Fast food") -> false
                rules.excludeCoffeeAndSweets && CoffeeAndSweets.matches(place.name, place.category) -> false
                rules.localOnly && Chains.isChain(place.name) -> false
                !rules.includeBars && Bars.isBar(place.category) -> false
                else -> true
            }
        }
    }

    /** Prefers places not picked recently, but falls back to recent ones rather than nothing. */
    fun pick(from: List<Place>, rules: Rules, random: Random = Random.Default): Place? {
        val pool = eligible(from, rules)
        val fresh = pool.filter { it.id !in rules.recentPlaceIds }
        val source = fresh.ifEmpty { pool }
        return if (source.isEmpty()) null else source.random(random)
    }
}
