package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ports of FastFoodTests, CoffeeAndSweetsTests, NotARestaurantTests (PickerCore). */
class FastCasualTests {
    @Test fun placesThatCallThemselvesFastFoodCount() {
        assertTrue(FastFood.isFastFood("Grimes's Fast Food Restaurant"))
        assertTrue(FastFood.isFastFood("Fast-Food Express"))
        assertTrue(FastFood.isFastFood("Hunt Brothers Pizza"))
        assertTrue(FastFood.isFastFood("DQ Grill & Chill"))
        assertTrue(FastFood.isFastFood("Sam's Hot Dog Stand"))
        assertFalse(FastFood.isFastFood("DQuarters Bistro"))
        assertFalse(FastFood.isFastFood("Steakfast Foodhall"))
    }

    @Test fun fastCasualChainsCountAsFastFood() {
        assertTrue(FastFood.isFastFood("Fazoli's"))
        assertTrue(FastFood.isFastFood("Chipotle Mexican Grill"))
        assertTrue(FastFood.isFastFood("Moe’s Southwest Grill"))
        assertTrue(FastFood.isFastFood("QDOBA Mexican Eats"))
        assertFalse(FastFood.isFastFood("Moe's Original BBQ"))
    }

    @Test fun regionalChainsNationwide() {
        listOf("Taco John's", "Cookout", "Cook Out", "Culver's", "Whataburger", "In-N-Out Burger",
            "Braum's Ice Cream & Dairy Store", "Slim Chickens", "Dave's Hot Chicken", "Pollo Tropical",
            "Skyline Chili", "Schlotzsky's", "Jet's Pizza", "Wawa").forEach { assertTrue(it, FastFood.isFastFood(it)) }
        listOf("Cookhouse Grill", "Skyline Steakhouse", "The Habitat Cafe").forEach { assertFalse(it, FastFood.isFastFood(it)) }
    }

    @Test fun labelsFromNames() {
        assertEquals("Hot dogs", CuisineLabel.guess("Sam's Hot Dog Stand"))
        assertEquals("Buffet", CuisineLabel.guess("Flaming Grill Buffet"))
        assertEquals("Korean", CuisineLabel.guess("Kangnam Style"))
        assertEquals("Latin", CuisineLabel.guess("Sabor A Miel"))
        assertEquals("Fast food", CuisineLabel.guess("DQ Grill & Chill"))
        // From the Lexington Foursquare test (Dec 7).
        assertEquals("Burgers", CuisineLabel.guess("Steak 'n Shake"))
        assertEquals("Burgers", CuisineLabel.guess("Freddy's Frozen Custard & Steakburgers"))
        assertEquals(null, CuisineLabel.guess("Frank & Dino's"))
        assertNull(CuisineLabel.guess("The Blue Door"))
    }
}

class CoffeeAndSweetsTests {
    @Test fun coffeeAndSweetsAreCaught() {
        listOf("Starbucks", "Starbucks Reserve", "Dutch Bros Coffee", "Joe's Coffee House",
            "Common Grounds Roasters", "Duck Donuts", "Crank & Boom Ice Cream", "Sweet Frog",
            "Kung Fu Tea", "Crumbl Cookies").forEach { assertTrue(it, CoffeeAndSweets.matches(it)) }
    }

    @Test fun realMealsStay() {
        listOf("Café Jennifer", "Le Bistro Café", "Tatsu Sushi", "The Breakfast Club Bakery & Grill",
            "Teazer's Grill", "Starlight Diner").forEach { assertFalse(it, CoffeeAndSweets.matches(it)) }
    }

    @Test fun ruleHidesThemOnlyWhenOn() {
        val place = Place("Starbucks", "Café", 0.0, 0.0, 0.0)
        assertEquals(1, Randomizer.eligible(listOf(place), Randomizer.Rules()).size)
        assertEquals(0, Randomizer.eligible(listOf(place), Randomizer.Rules(excludeCoffeeAndSweets = true)).size)
    }
}

class NotARestaurantTests {
    @Test fun groceryAndGasAreDropped() {
        assertTrue(NotARestaurant.matches("Kroger"))
        assertTrue(NotARestaurant.matches("Walmart Bakery"))
        assertTrue(NotARestaurant.matches("Kroger Marketplace Deli"))
        assertTrue(NotARestaurant.matches("Sam’s Club Café"))
        assertTrue(NotARestaurant.matches("Speedway"))
    }

    @Test fun restaurantsStay() {
        assertFalse(NotARestaurant.matches("Starbucks"))
        assertFalse(NotARestaurant.matches("Targeted Tacos"))
        assertFalse(NotARestaurant.matches("Shellfish Shack"))
        assertFalse(NotARestaurant.matches("Pilot House Pizza Co"))
        assertFalse(NotARestaurant.matches("Marathon Grill"))
        assertTrue(NotARestaurant.matches("Marathon"))
    }
}
