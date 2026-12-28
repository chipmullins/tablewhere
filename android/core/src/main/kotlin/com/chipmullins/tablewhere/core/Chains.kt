package com.chipmullins.tablewhere.core

/**
 * Chains, for "Local spots only" (1.5).
 *
 * The list comes from the cuisine data (chains.json, rebuilt monthly by
 * tools/fsq: names at 10 or more US places that share their own website).
 * The app loads it at launch; until then, or offline, only the fast-food
 * chains are known. Same rules as Swift `Chains` and web `isChain`.
 */
object Chains {
    @Volatile var names: Set<String> = emptySet()

    /** A known fast-food chain, or a name on the list, alone or followed by more words. */
    fun isChain(name: String, list: Set<String> = names): Boolean {
        if (FastFood.isKnownChain(name)) return true
        if (list.isEmpty()) return false
        val words = Text.normalize(name).split(' ').filter { it.isNotEmpty() }
        for (count in words.size downTo 1) {
            val prefix = words.take(count).joinToString(" ")
            // One short word ("pho", "taco") is too general to call a prefix a chain.
            if (count < words.size && prefix.length < 4) break
            if (prefix in list) return true
        }
        return false
    }

    /** The names from chains.json, cleaned like the apps compare them. */
    fun clean(raw: Iterable<String>): Set<String> =
        raw.map(Text::normalize).filter { it.length >= 3 }.toSet()
}
