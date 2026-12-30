package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same cases as Swift `NameSearchTests`. */
class NameSearchTests {
    private val names = listOf("Carrabba's Italian Grill", "Chipotle", "Qdoba Mexican Eats", "Taco Bell", "Wild Eggs",
        "Ramsey's Diner", "Goodfellas Pizzeria", "Sake Bar", "Tony's", "Mexican Resturant")

    private fun place(name: String, miles: Double) =
        Place(name, "Restaurant", 38 + miles / 69, -84.5, miles * Place.METERS_PER_MILE)

    @Test fun matching() {
        assertTrue(NameSearch.matches("P.F. Chang's China Bistro", "pf changs"))
        assertTrue(NameSearch.matches("Raising Cane's", "cane"))
        assertTrue(NameSearch.matches("Buffalo Wild Wings", "buffalo wings"))
        assertTrue(NameSearch.matches("Malone's", "malones restaurant near me"))
        assertFalse(NameSearch.matches("Carrabba's", "carabas"))
    }

    @Test fun cravings() {
        assertTrue(NameSearch.isCraving("late night tacos"))
        assertFalse(NameSearch.isCraving("taco bell"))
    }

    @Test fun respell() {
        listOf("carabas" to "carrabbas", "chipolte" to "chipotle", "qudoba" to "qdoba", "tachbell" to "taco bell",
            "wild egs" to "wild eggs", "ramsys" to "ramseys", "goodfellows" to "goodfellas").forEach { (typed, meant) ->
            assertEquals(NameSearch.Respelling(meant, true), NameSearch.respell(typed, names))
        }
        assertEquals(NameSearch.Respelling("pizza", false), NameSearch.respell("piza", names))
        assertEquals(NameSearch.Respelling("mexican restaurant", false), NameSearch.respell("mexcian resturant", names))
    }

    @Test fun respellLeavesRealWordsAlone() {
        listOf("tonys", "wild eggs", "sidebar", "birthday", "bw3").forEach { assertNull(NameSearch.respell(it, names)) }
    }

    @Test fun rank() {
        val places = listOf(place("Steak Corner", 0.2), place("Malones Express", 1.0), place("Malons", 2.0), place("Malone's", 4.0))
        assertEquals(listOf("Malones Express", "Malone's", "Malons", "Steak Corner"), NameSearch.rank(places, "malones").map { it.name })
        assertEquals(listOf("Joe's", "Pizza Hut"), NameSearch.rank(listOf(place("Joe's", 1.0), place("Pizza Hut", 2.0)), "pizza").map { it.name })
    }

    @Test fun needsSpelling() {
        assertTrue(NameSearch.needsSpelling(emptyList(), "carabas"))
        assertTrue(NameSearch.needsSpelling(listOf(place("Car Bar", 1.0)), "carabas"))
        assertFalse(NameSearch.needsSpelling(listOf(place("Carrabba's", 1.0)), "carabas"))
        assertFalse(NameSearch.needsSpelling(emptyList(), "tacos"))
        assertFalse(NameSearch.needsSpelling(emptyList(), "bw3"))
    }

    @Test fun dropFarOff() {
        assertEquals(listOf("A"), NameSearch.dropFarOff(listOf(place("A", 3.0), place("B", 60.0))).map { it.name })
        assertEquals(listOf("B"), NameSearch.dropFarOff(listOf(place("B", 60.0))).map { it.name })
    }
}
