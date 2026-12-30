package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainsTests {
    private val list = setOf("olive garden", "texas roadhouse", "pho")

    @Test fun namesOnTheList() {
        assertTrue(Chains.isChain("Olive Garden", list))
        assertTrue(Chains.isChain("Olive Garden Italian Restaurant", list))
        assertTrue(Chains.isChain("TEXAS ROADHOUSE", list))
        assertFalse(Chains.isChain("Olive Tree Grill", list))
        assertFalse(Chains.isChain("Garden Olive", list))
    }

    @Test fun shortWordsAreOnlyWholeNames() {
        assertTrue(Chains.isChain("Pho", list))
        assertFalse(Chains.isChain("Pho Saigon", list))
    }

    @Test fun fastFoodChainsWithoutTheList() {
        assertTrue(Chains.isChain("McDonald's", emptySet()))
        assertTrue(Chains.isChain("Chipotle Mexican Grill", emptySet()))
        assertFalse(Chains.isChain("Grimes's Fast Food", emptySet()))
        assertFalse(Chains.isChain("Sora Ramen", emptySet()))
    }

    @Test fun clean() = assertEquals(setOf("olive garden", "chuys"), Chains.clean(listOf("olive garden", "Chuy's", "ab")))

    @Test fun localOnlyRule() {
        Chains.names = list
        try {
            val places = listOf("Olive Garden", "Sora Ramen", "Taco Bell").map { Place(it, "Restaurant", 38.0, -84.5, 100.0) }
            assertEquals(listOf("Sora Ramen"), Randomizer.eligible(places, Randomizer.Rules(localOnly = true)).map { it.name })
        } finally { Chains.names = emptySet() }
    }

    @Test fun groupFilter() {
        Chains.names = list
        try {
            val local = GroupFilters(localOnly = true)
            assertTrue(local.isActive)
            assertEquals("local spots only", local.rule("Olive Garden", "Italian"))
            assertNull(local.rule("Sora Ramen", "Ramen"))
            assertEquals("Local spots only in this group", local.summary)
            assertEquals("Local spots only, no fast food in this group", GroupFilters(noFastFood = true, localOnly = true).summary)
            assertEquals("No fast food or coffee & sweets in this group", GroupFilters(noFastFood = true, noCoffeeSweets = true).summary)
            assertEquals(true, GroupFilters.fromMap(mapOf("localOnly" to true))?.localOnly)
        } finally { Chains.names = emptySet() }
    }

    @Test fun reasonPill() {
        val reasons = PickReasons.solo("Sora Ramen", "Ramen", onFavorites = false, onToTry = false, cuisines = emptySet(),
            diet = DietFilter.NONE, noFastFood = true, localOnly = true, poolSize = 12)
        assertEquals(listOf("Local spot, like you asked", "Out of 12 places"), reasons.map { it.text })
    }

    /** The big chains are built in, so they're out even with no chains.json. */
    @Test fun builtInChainsNeedNoList() {
        for (name in listOf("Chili's", "Chili’s Grill & Bar", "Chili‘s Grill & Bar", "CHILI'S GRILL AND BAR", "Applebee's Grill + Bar", "Olive Garden Italian Restaurant", "The Cheesecake Factory", "P.F. Chang's", "TGI Fridays", "Cracker Barrel Old Country Store", "O'Charley's Restaurant & Bar", "Chuy’s", "Starbucks", "McDonald's"))
            assertTrue(name, Chains.isChain(name, emptySet()))
        for (name in listOf("Chili Pepper Cantina", "Malone's", "Ramsey's Diner", "Village Inn Pizza", "Olive Tree Grill", "The Red Mile", "Carson's Food & Drink"))
            assertFalse(name, Chains.isChain(name, emptySet()))
        assertTrue(Chains.isChain("Café Rio Mexican Grill", setOf("cafe rio")))
    }
}
