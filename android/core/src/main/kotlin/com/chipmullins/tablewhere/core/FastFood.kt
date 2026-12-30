package com.chipmullins.tablewhere.core

/**
 * Recognizes fast-food chains by name. Apple Maps doesn't tag fast food, so we
 * match a list of well-known chains plus fast-casual counter-service chains.
 * The list itself is generated from PickerCore (see FoodFilterLists).
 */
object FastFood {
    /** The chain names (Swift `FastFood.chains`). */
    val chains: List<String> get() = FoodFilterLists.fastFoodChains
    private val normalizedChains = FoodFilterLists.fastFoodChains.map(Text::normalize)

    /**
     * True when the name starts with a known chain ("McDonald's #4021", "Taco Bell
     * Cantina") or the place calls itself fast food ("Grimes's Fast Food Restaurant").
     */
    fun isFastFood(name: String): Boolean {
        val n = Text.normalize(name)
        if (Text.hasPhrase(" $n ", FoodFilterLists.fastFoodPhrases)) return true
        return Text.startsWithOne(n, normalizedChains)
    }

    /** The name starts with one of the fast-food chains (not just "fast food" in its name). */
    fun isKnownChain(name: String): Boolean = Text.startsWithOne(Text.normalize(name), normalizedChains)
}

/** Coffee shops and sweets: real places, but not dinner. Matched by name. */
object CoffeeAndSweets {
    private val chains = FoodFilterLists.sweetsChains.map(Text::normalize)
    private val words = FoodFilterLists.sweetsWords.map(Text::normalize)

    fun matches(name: String, category: String = ""): Boolean {
        val n = Text.normalize(Text.fold(name))
        if (Text.startsWithOne(n, chains)) return true
        if (Text.hasPhrase(" $n ", words)) return true
        // Labeled dessert from its name or a search (see CuisineLabel).
        return category == "Dessert"
    }
}

/** Stores Apple Maps files under food (grocery bakeries, gas stations, pharmacies). */
object NotARestaurant {
    private val prefixes = FoodFilterLists.notRestaurantPrefixes.map(Text::normalize)
    private val exact = FoodFilterLists.notRestaurantExact.map(Text::normalize).toSet()

    fun matches(name: String): Boolean {
        val n = Text.normalize(name)
        if (n in exact) return true
        return Text.startsWithOne(n, prefixes)
    }
}

/** A readable type for a place Apple Maps only calls "Restaurant", guessed from its name. */
object CuisineLabel {
    fun guess(name: String): String? {
        val padded = " " + Text.normalize(Text.fold(name)) + " "
        for ((label, keys) in FoodFilterLists.cuisineRules) {
            if (Text.hasPhrase(padded, keys)) return label
        }
        return if (FastFood.isFastFood(name)) "Fast food" else null
    }
}
