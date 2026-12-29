package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarsAndLimitTests {
    private fun place(name: String, category: String, lat: Double = 38.04, lon: Double = -84.5) =
        Place(name, category, lat, lon, 100.0)

    @Test fun barsHiddenUntilTurnedOn() {
        val places = listOf(place("Sora Ramen", "Ramen"), place("West Sixth Taproom", Bars.LABEL))
        assertEquals(listOf("Sora Ramen"), Randomizer.eligible(places, Randomizer.Rules()).map { it.name })
        assertEquals(2, Randomizer.eligible(places, Randomizer.Rules(includeBars = true)).size)
    }

    @Test fun leftOutNightlife() {
        assertTrue(Bars.isLeftOut("Deja Vu Gentlemen's Club"))
        assertTrue(Bars.isLeftOut("Cloud 9 Hookah Lounge"))
        assertFalse(Bars.isLeftOut("Country Boy Brewing"))
        assertFalse(Bars.isLeftOut("Adultery Tacos")) // whole words only
    }

    @Test fun distanceRule() {
        val area = GroupArea("Lexington, KY", 38.0406, -84.5037)
        val five = GroupFilters(maxMiles = 5)
        assertNull(five.distanceRule(38.05, -84.50, area))                 // under a mile
        assertEquals("over 5 mi away", five.distanceRule(38.25, -84.50, area)) // about 14 mi north
        assertNull(GroupFilters().distanceRule(40.0, -80.0, area))         // no limit
        assertNull(five.distanceRule(40.0, -80.0, null))                    // no area
    }

    @Test fun boxHoldsTheCircle() {
        val area = GroupArea("Lexington, KY", 38.0406, -84.5037)
        val box = GroupFilters.box(area, 10)
        // Points 10 mi due north and due east are inside the box; 11 mi out is not.
        val north = area.latitude + 10 / 69.0
        val eastDeg = 10 / (69.17 * Math.cos(Math.toRadians(area.latitude)))
        assertTrue(north <= box.getValue("maxLat") + 1e-9)
        assertTrue(area.longitude + eastDeg <= box.getValue("maxLon") + 1e-9)
        assertTrue(area.latitude + 11 / 69.0 > box.getValue("maxLat"))
        assertEquals(10.0, GroupFilters.miles(area.latitude, area.longitude, north, area.longitude), 0.1)
    }

    @Test fun whoTheLimitAppliesTo() {
        val area = GroupArea("Lexington, KY", 38.0406, -84.5037)
        val vote = GroupSession(id = "s", title = "t", joinCode = "ABC123", createdBy = "org", createdByName = "Chip",
            mode = GroupMode.VOTE, options = emptyList(), area = area, groupFilters = GroupFilters(maxMiles = 2))
        assertFalse(vote.limitsDistance("org"))                 // the organizer sets the list
        assertTrue(vote.limitsDistance("friend"))               // suggestions are limited
        assertTrue(vote.copy(mode = GroupMode.SPIN).limitsDistance("org"))  // a spin: everyone
        assertEquals("over 2 mi away", vote.ruleOut("Far Grill", "Restaurant", 38.2, -84.5, "friend"))
        assertNull(vote.ruleOut("Far Grill", "Restaurant", 38.2, -84.5, "org"))
        assertFalse(vote.copy(area = null).limitsDistance("friend"))
    }

    @Test fun filtersSaveAndRead() {
        val area = GroupArea("Lexington, KY", 38.0406, -84.5037)
        val f = GroupFilters(noFastFood = true, allowBars = true, maxMiles = 5)
        val map = f.toMap(area)
        assertEquals(true, map["bars"]); assertEquals(5, map["maxMiles"]); assertTrue(map["box"] is Map<*, *>)
        assertEquals(f, GroupFilters.fromMap(map))
        assertFalse(GroupFilters(allowBars = true).isActive)
        assertTrue(GroupFilters(allowBars = true).isSet)
        assertTrue(GroupFilters(maxMiles = 2).isActive)
        assertFalse("maxMiles" in GroupFilters(maxMiles = 5).toMap(null))  // no area: no limit
    }

    @Test fun summaries() {
        assertEquals("Bars included in this group", GroupFilters(allowBars = true).summary)
        assertEquals("Picks within 5 mi in this group", GroupFilters(maxMiles = 5).summary)
        assertEquals("No fast food in this group · within 5 mi · bars included",
            GroupFilters(noFastFood = true, allowBars = true, maxMiles = 5).summary)
        assertEquals("No fast food or coffee & sweets in this group", GroupFilters(noFastFood = true, noCoffeeSweets = true).summary)
    }
}
