package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RandomizerTests {
    private fun place(name: String, category: String, miles: Double) =
        Place(name, category, 38.0, -84.5, miles * Place.METERS_PER_MILE)

    private val tacos = place("Juniper Taqueria", "Mexican", 0.4)
    private val ramen = place("Sora Ramen Bar", "Japanese", 0.7)
    private val steak = place("Oak Barrel", "Steak", 7.8)

    @Test fun blockedPlaceIsNeverPicked() =
        assertEquals(listOf(ramen), Randomizer.eligible(listOf(tacos, ramen), Randomizer.Rules(blockedPlaceIds = setOf(tacos.id))))

    @Test fun blockedCategoryIgnoresCase() =
        assertEquals(listOf(ramen), Randomizer.eligible(listOf(tacos, ramen), Randomizer.Rules(blockedCategories = setOf("mexican"))))

    @Test fun distanceLimit() = assertEquals(
        listOf(tacos, ramen),
        Randomizer.eligible(listOf(tacos, ramen, steak), Randomizer.Rules(maxDistanceMeters = 2 * Place.METERS_PER_MILE)),
    )

    @Test fun recentPlacesAreAvoided() {
        val rnd = Random(42)
        val rules = Randomizer.Rules(recentPlaceIds = setOf(tacos.id))
        repeat(50) { assertEquals(ramen, Randomizer.pick(listOf(tacos, ramen), rules, rnd)) }
    }

    @Test fun fallsBackToRecentWhenNothingElseIsLeft() =
        assertEquals(tacos, Randomizer.pick(listOf(tacos), Randomizer.Rules(recentPlaceIds = setOf(tacos.id)), Random(7)))

    @Test fun emptyPoolReturnsNull() =
        assertNull(Randomizer.pick(listOf(tacos), Randomizer.Rules(blockedPlaceIds = setOf(tacos.id)), Random(1)))

    @Test fun fastFoodMatching() {
        assertTrue(FastFood.isFastFood("McDonald's"))
        assertTrue(FastFood.isFastFood("Taco Bell Cantina"))
        assertTrue(FastFood.isFastFood("Chick-fil-A"))
        assertTrue(FastFood.isFastFood("Raising Cane’s Chicken Fingers"))
        assertFalse(FastFood.isFastFood("Sora Ramen Bar"))
        assertTrue(FastFood.isFastFood("Subway"))
        assertFalse(FastFood.isFastFood("Sonicraft Kitchen"))
        assertFalse(FastFood.isFastFood("Kfcake Bakery"))
    }

    @Test fun excludeFastFoodRule() {
        val mcd = place("McDonald's", "Restaurant", 0.2)
        assertEquals(listOf(ramen), Randomizer.eligible(listOf(mcd, ramen), Randomizer.Rules(excludeFastFood = true)))
        assertEquals(listOf(mcd, ramen), Randomizer.eligible(listOf(mcd, ramen), Randomizer.Rules()))
    }

    @Test fun stableIdsAcrossSearches() {
        val a = Place("Sora Ramen Bar", "Japanese", 38.04061, -84.50372, 100.0)
        val b = Place("Sora Ramen Bar", "Restaurant", 38.04062, -84.50371, 900.0)
        assertEquals(a.id, b.id)
    }

    @Test fun idsMatchSwiftFormatting() {
        // Same strings iOS builds, so group sessions and blacklist hashes line up.
        assertEquals("sora|38.0|-84.5", Place("Sora", "", 38.0, -84.5, 0.0).id)
        assertEquals("sora|38.0406|-84.5037", Place("Sora", "", 38.04061, -84.50372, 0.0).id)
        assertEquals("x|0.0001|-0.0", Place("X", "", 0.00011, -0.00001, 0.0).id)
    }
}
