package com.chipmullins.tablewhere.core

import com.chipmullins.tablewhere.core.CuisineIcon.*
import org.junit.Assert.assertEquals
import org.junit.Test

class CuisineIconTests {
    private fun g(name: String, category: String) = CuisineIcon.guess(name, category)

    @Test fun everyIconHasAnAsset() {
        assertEquals(21, CuisineIcon.entries.size)
        assertEquals("cuisine-taco", TACO.assetName)
        assertEquals("cuisine-general", GENERAL.assetName)
    }

    @Test fun categories() {
        assertEquals(TACO, g("El Toro", "Mexican"))
        assertEquals(SUSHI, g("Sakura", "Japanese"))
        assertEquals(BBQ, g("Red State", "BBQ"))
        assertEquals(PIZZA, g("Napoli", "Italian"))
        assertEquals(PIZZA, g("Goodfellas", "Pizza"))
        assertEquals(BURGER, g("Shake Shack", "Burgers"))
        assertEquals(NOODLES, g("Golden Dragon", "Chinese"))
        assertEquals(NOODLES, g("Siam", "Thai"))
        assertEquals(CURRY, g("Taj", "Indian"))
        assertEquals(COFFEE, g("A Cup of Commonwealth", "Café"))
        assertEquals(BAKERY, g("Doughp", "Bakery"))
        assertEquals(BEER, g("West Sixth", "Brewery"))
        assertEquals(WINE, g("Talon", "Winery"))
        assertEquals(SALAD, g("Sprout", "Vegan"))
        assertEquals(SEAFOOD, g("Harbor", "Seafood"))
    }

    @Test fun categoryWinsOverName() {
        assertEquals(PIZZA, g("Taco Pizza Co", "Italian"))
        assertEquals(RAMEN, g("Ramen Bar Ichiban", "Japanese"))
    }

    @Test fun genericCategoryUsesName() {
        assertEquals(TACO, g("Taqueria Ramirez", "Restaurant"))
        assertEquals(BURRITO, g("Chuy's Burritos", ""))
        assertEquals(NOODLES, g("Pho Saigon", "Restaurant"))
        assertEquals(PIZZA, g("Blaze Pizza", "Restaurant"))
        assertEquals(SUSHI, g("Izakaya Hana", ""))
        assertEquals(BBQ, g("Sonny's Smokehouse", "Restaurant"))
        assertEquals(STEAK, g("Malone's Steakhouse", "Restaurant"))
        assertEquals(SEAFOOD, g("Red Lobster", "Restaurant"))
        assertEquals(CHICKEN, g("Buffalo Wild Wings", "Restaurant"))
        assertEquals(SANDWICH, g("Jersey Mike's Subs", "Restaurant"))
        assertEquals(BREAKFAST, g("Original Pancake House", "Restaurant"))
        assertEquals(DESSERT, g("Crank & Boom Ice Cream", "Restaurant"))
        assertEquals(BAKERY, g("Spalding's Donuts", "Restaurant"))
        assertEquals(BEER, g("Country Boy Brewing", ""))
        assertEquals(WINE, g("Vino Vino", ""))
    }

    @Test fun unknownCategoryFallsBackToName() = assertEquals(CURRY, g("Masala Grill", "Nightlife"))

    @Test fun caseAndAccents() {
        assertEquals(COFFEE, g("Café Lumière", "Restaurant"))
        assertEquals(SUSHI, g("SUSHI ZEN", ""))
        assertEquals(COFFEE, g("Le Café", "CAFÉ"))
    }

    @Test fun wholeWordsOnly() {
        assertEquals(GENERAL, g("Subaru Grill", "Restaurant"))
        assertEquals(SANDWICH, g("Publix Deli Counter", ""))
        assertEquals(GENERAL, g("Publico", ""))
        assertEquals(GENERAL, g("Greenfield Grill", ""))
        assertEquals(GENERAL, g("Thaiphoon", ""))
        assertEquals(BREAKFAST, g("Winery Road Diner", ""))
    }

    @Test fun fallback() {
        assertEquals(GENERAL, g("The Merrick Inn", "Restaurant"))
        assertEquals(GENERAL, g("", ""))
        assertEquals(GENERAL, g("Holly Hill Inn", "American"))
    }

    @Test fun realWorldNamesFromAppleMaps() {
        assertEquals(BURGER, g("Grimes's Fast Food Restaurant", "Restaurant"))
        assertEquals(BREAKFAST, g("Wild Eggs", "Restaurant"))
        assertEquals(NOODLES, g("Asian Bistro Express", "Restaurant"))
        assertEquals(PIZZA, g("Fazoli's", "Restaurant"))
        assertEquals(NOODLES, g("New Shanghai Bistro", "Restaurant"))
        assertEquals(SUSHI, g("Kyoto Japanese Kitchen", "Restaurant"))
        assertEquals(TACO, g("Cinco de Mayo", "Restaurant"))
        assertEquals(TACO, g("Pepper's Mexican Grill", "Restaurant"))
    }

    @Test fun weakWordsOnlyDecideAlone() {
        assertEquals(SUSHI, g("Kyoto Kitchen", ""))
        assertEquals(STEAK, g("Texas Roadhouse Steaks", ""))
    }
}
