package com.chipmullins.tablewhere.core

/**
 * Chains, for "Local spots only" (1.5).
 *
 * The list comes from the cuisine data (chains.json, rebuilt monthly by
 * tools/fsq: names at 10 or more US places that share their own website).
 * The app loads it at launch. The big chains are built in as well, so the
 * filter works before that list loads, offline, or if it was never published.
 * Same rules as Swift `Chains` and web `isChain`.
 */
object Chains {
    @Volatile var names: Set<String> = emptySet()

    private val builtIn =
        (FoodFilterLists.fastFoodChains + FoodFilterLists.sweetsChains + FoodFilterLists.sitDownChains).map(::key).toSet()

    /** Like Text.normalize, and also ignoring accents, every kind of apostrophe, and a leading "The". */
    internal fun key(name: String): String =
        Text.normalize(Text.fold(name.replace(Regex("[\u2018\u02BC\u2032`\u00B4]"), "'"))).removePrefix("the ")

    /** A built-in chain, or a name on the list, alone or followed by more words. */
    fun isChain(name: String, list: Set<String> = names): Boolean {
        val words = key(name).split(' ').filter { it.isNotEmpty() }
        for (count in words.size downTo 1) {
            val prefix = words.take(count).joinToString(" ")
            if (prefix in builtIn) return true
            // One short word ("pho", "taco") is too general to call a prefix a chain.
            if (count < words.size && prefix.length < 4) continue
            if (prefix in list) return true
        }
        return false
    }

    /** The names from chains.json, cleaned like the apps compare them. */
    fun clean(raw: Iterable<String>): Set<String> =
        raw.map(::key).filter { it.length >= 3 }.toSet()
}
