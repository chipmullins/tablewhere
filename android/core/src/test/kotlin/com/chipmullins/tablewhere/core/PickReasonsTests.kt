package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PickReasonsTests {
    private fun option(name: String, by: String = "Sam") = GroupOption(Place(name, "Restaurant", 38.0, -84.5, 0.0), addedBy = by)
    private fun session(mode: GroupMode, options: List<GroupOption>, surprise: Boolean? = null, filters: GroupFilters? = null) =
        GroupSession("s1", "Dinner", "ABC123", "owner", "Chip", mode = mode, options = options, surprise = surprise, groupFilters = filters)

    @Test fun soloListsFiltersAndPool() {
        val r = PickReasons.solo("Siam Garden", "Thai", onFavorites = true, onToTry = false, cuisines = setOf(CuisineFilter.THAI),
            diet = DietFilter.NONE, noFastFood = false, poolSize = 24)
        assertEquals(listOf("One of your favorites", "Thai, like you asked", "Out of 24 places"), r.map { it.text })
        assertEquals(PickReason.Icon.HEART, r.first().icon)
    }

    @Test fun soloKeepsThreeMostMeaningful() {
        val r = PickReasons.solo("Siam Garden", "Thai", onFavorites = false, onToTry = true, cuisines = setOf(CuisineFilter.THAI),
            diet = DietFilter.VEGAN, noFastFood = true, poolSize = 24)
        assertEquals(listOf("On your To try list", "Thai, like you asked", "Fits your vegan filter"), r.map { it.text })
    }

    @Test fun soloSaysNothingItCantBackUp() {
        // A cuisine you didn't filter by, a one-place wheel, no lists: nothing to say.
        assertTrue(PickReasons.solo("Siam Garden", "Thai", false, false, emptySet(), DietFilter.NONE, false, 1).isEmpty())
        // Filtering by Mexican doesn't make a Thai place "Thai, like you asked".
        assertTrue(PickReasons.solo("Siam Garden", "Thai", false, false, setOf(CuisineFilter.MEXICAN), DietFilter.NONE, false, 1).isEmpty())
    }

    @Test fun groupReasons() {
        val a = option("Ramsey's"); val b = option("Sora")
        assertEquals(listOf("3 of 4 votes", "Fits the group’s filters"),
            PickReasons.group(session(GroupMode.VOTE, listOf(a, b), filters = GroupFilters(noFastFood = true)), a, 3, 4).map { it.text })
        assertEquals(listOf("Sam’s pick", "Out of 2 places"), PickReasons.group(session(GroupMode.SPIN, listOf(a, b)), a, 0, 0).map { it.text })
        assertEquals(listOf("Out of 2 places nearby"),
            PickReasons.group(session(GroupMode.SPIN, listOf(a, b), surprise = true), a, 0, 0).map { it.text })
        assertTrue(PickReasons.group(session(GroupMode.PLAN, listOf(a)), a, 0, 0).isEmpty())
        assertEquals(listOf("1 of 1 vote"), PickReasons.group(session(GroupMode.VOTE, listOf(a)), a, 1, 1).map { it.text })
    }
}
