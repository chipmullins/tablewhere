package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Same cases as tools/fsq/test.mjs and the Swift CuisineMatchTests. */
class CuisineMatchTests {
    @Test fun strength() {
        assertEquals(CuisineMatch.Strength.NAME, CuisineMatch.strength("McDonald's", "McDonalds"))
        assertEquals(CuisineMatch.Strength.NAME, CuisineMatch.strength("Joe's Grill", "Joe's"))
        assertEquals(CuisineMatch.Strength.NAME, CuisineMatch.strength("Chick-fil-A", "Chick-fil-A Hamburg Pavilion"))
        assertEquals(CuisineMatch.Strength.FUZZY, CuisineMatch.strength("Sav's Grill & West African Cuisine", "Sav's West African Grill"))
        assertNull(CuisineMatch.strength("Five Guys", "Five Below"))
        assertNull(CuisineMatch.strength("Taco Bell", "Taco Tico"))
        assertNull(CuisineMatch.strength("Joe's Pizza", "Joe's Grill"))
        assertEquals(true, CuisineMatch.sameName("The Sora Ramen", "Sora Ramen"))
        assertEquals(true, CuisineMatch.sameName("Café Pasta & Co", "Cafe Pasta and Co"))
    }

    @Test fun bestMatch() {
        val lat = 38.04
        val lon = -84.5
        fun off(m: Double) = lat + m / 111_320
        val fsq = listOf(
            FoursquarePlace("Sora Ramen", off(40.0), lon, "Ramen", false),
            FoursquarePlace("Sora Ramen", off(400.0), lon, "Ramen", false),
            FoursquarePlace("Sorakaze", off(5.0), lon, null, false),
            FoursquarePlace("Sora Ramen Noodle Bar", off(10.0), lon, "Ramen", false),
        )
        assertEquals("Sora Ramen Noodle Bar", CuisineMatch.bestMatch("Sora Ramen", lat, lon, fsq)?.name)
        assertNull(CuisineMatch.bestMatch("Kizuna Sushi", lat, lon, fsq))
        val far = listOf(FoursquarePlace("Sav's Grill & West African Cuisine", off(100.0), lon, null, false))
        assertNull(CuisineMatch.bestMatch("Sav's West African Grill", lat, lon, far))
        assertEquals(4, FoursquareGrid(fsq).near(lat, lon).size)
    }

    @Test fun relabel() {
        fun fsq(label: String?, fast: Boolean = false) = FoursquarePlace("x", 0.0, 0.0, label, fast)
        assertEquals("Italian", CuisineMatch.relabel("Bella Notte", "Restaurant", fsq("Italian")))
        assertNull(CuisineMatch.relabel("Bella Pizza", "Pizza", fsq("Italian")))
        assertEquals("Italian", CuisineMatch.relabel("Bella Notte", "Chicken", fsq("Italian")))
        assertNull(CuisineMatch.relabel("Goodfellas Pizzeria", "Pizza", fsq("Italian")))
        assertNull(CuisineMatch.relabel("Blue Door", "Café", fsq("Breakfast")))
        assertNull(CuisineMatch.relabel("Plain", "Vegan", fsq("Thai")))
        assertEquals("Chinese", CuisineMatch.relabel("Golden Buffet", "Buffet", fsq("Chinese")))
        assertEquals("Fast food", CuisineMatch.relabel("Speedy Joe's", "Restaurant", fsq("Burgers", fast = true)))
        assertEquals("Mexican", CuisineMatch.relabel("Taco Bell", "Fast food", fsq("Mexican", fast = true)))
        // Its own name says fast food: stays fast food, whatever Foursquare says.
        assertNull(CuisineMatch.relabel("Grimes's Fast Food Restaurant", "Fast food", fsq("Latin")))
        assertEquals("Fast food", CuisineMatch.relabel("Grimes's Fast Food Restaurant", "Restaurant", fsq("Latin")))
        assertNull(CuisineMatch.relabel("Plain", "Restaurant", fsq(null)))
        assertNull(CuisineMatch.relabel("Plain", "Restaurant", null))
    }

    @Test fun tileKeys() {
        assertEquals(listOf("380_-846", "380_-845", "381_-846", "381_-845"), CuisineMatch.tileKeys(38.01, -84.52, 38.12, -84.49))
    }
}
