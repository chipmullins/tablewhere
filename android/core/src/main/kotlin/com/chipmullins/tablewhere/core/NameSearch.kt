package com.chipmullins.tablewhere.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The search box's own rules, on top of Apple's results: the name you typed
 * comes first, and a misspelling gets a second try with the right spelling.
 * Same rules as web/public/name-search.js and Swift `NameSearch`; keep the
 * three in step.
 */
object NameSearch {
    private fun list(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Foods and kinds of place people search for, and get misspelled ("resturant"). */
    private val FOODS = list("""
        taco tacos burrito burritos quesadilla pizza burger burgers sushi ramen noodle noodles dumplings
        thai chinese mexican italian indian japanese korean vietnamese greek mediterranean american cuban peruvian
        seafood steak steaks steakhouse chicken wings barbecue breakfast brunch lunch dinner bakery donut donuts
        doughnut doughnuts bagel bagels coffee dessert desserts sandwich sandwiches salad salads buffet diner brewery
        winery vegan vegetarian falafel shawarma kebab hibachi pasta spaghetti pancakes waffles lobster oysters
        smoothie smoothies gelato restaurant restaurants
    """)
    private val FOOD_SET = FOODS.toSet()
    /** Those, and other words that describe what you want rather than name a place. */
    private val CRAVING = FOOD_SET + list("""
        food foods place places eat eats best good great top new near nearby me my in the and a to for with
        open now late night fast quick cheap fancy local spicy healthy family kid kids friendly date romantic outdoor
        patio rooftop seating live music bar bars pub grill deli sub subs cafe tea boba beer wine cocktail cocktails
        drink drinks juice ice cream hot dog dogs fish crab shrimp poke bbq pho gyro gyros curry soup chili crepe
        crepes pita tapas dim sum wok halal kosher gluten free latin southern soul cajun texmex tex mex bowl bowls
        rice egg eggs wing pie pies cake cakes dine dining takeout delivery drive thru
    """)
    /** Words that don't help find a name ("malones restaurant near me"). */
    private val EXTRA = setOf("restaurant", "restaurants", "near", "nearby", "me")

    private fun words(text: String) = CuisineMatch.normalizeName(text).split(' ').filter { it.isNotEmpty() }

    private fun nameWords(query: String): List<String> {
        val all = words(query)
        return all.filter { it !in EXTRA }.ifEmpty { all }
    }

    /** "tacos", "late night pizza": a craving, not a place's name. Those stay nearest first. */
    fun isCraving(query: String): Boolean = words(query).let { w -> w.isNotEmpty() && w.all { it in CRAVING } }

    /** The name has what was typed: "pf chang" → "P.F. Chang's", "cane" → "Raising Cane's". */
    fun matches(name: String, query: String): Boolean {
        val q = nameWords(query)
        val n = words(name)
        if (q.isEmpty() || n.isEmpty()) return false
        val typed = q.joinToString("")
        if (n.indices.any { n.drop(it).joinToString("").startsWith(typed) }) return true
        return q.size > 1 && q.all { x -> n.any { it.startsWith(x) } }
    }

    /** Letters that differ (a swap of two neighbors counts once), or more than [most]. */
    internal fun edits(a: String, b: String, most: Int): Int {
        if (abs(a.length - b.length) > most) return most + 1
        if (a.isEmpty() || b.isEmpty()) return max(a.length, b.length)
        var before = IntArray(0)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                var d = min(min(last[j] + 1, row[j - 1] + 1), last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = min(d, before[j - 2] + 1)
                row[j] = d
            }
            before = last
            last = row
        }
        return last[b.length]
    }

    /** How many wrong letters still count as a misspelling: none under 4 letters, 1, then 2 from 7. */
    private fun allowed(typed: String) = if (typed.length < 4) 0 else if (typed.length < 7) 1 else 2

    /** Two wrong letters, in a short word or with the first one wrong: a different word. */
    private fun stretch(typed: String, word: String, d: Int) = d == 2 && (word.length < 8 || word[0] != typed[0])

    private class Close(val text: String, val edits: Int, val start: Int)

    /** The part of [name] that looks like a misspelled [typed], or null. */
    private fun closest(name: String, typed: String): Close? {
        val most = allowed(typed)
        if (most == 0) return null
        val n = words(name)
        var best: Close? = null
        for (start in n.indices) {
            var joined = ""
            for (end in start until n.size) {
                joined += n[end]
                if (joined.length > typed.length + most) break
                val d = edits(typed, joined, most)
                // Two wrong letters is a stretch: only in longer words with the first letter right.
                if (d > most || stretch(typed, joined, d)) continue
                if (d < (best?.edits ?: Int.MAX_VALUE)) best = Close(n.subList(start, end + 1).joinToString(" "), d, start)
            }
        }
        return best
    }

    /** The name is one misspelling away from what was typed. */
    fun soundsLike(name: String, query: String): Boolean = closest(name, nameWords(query).joinToString("")) != null

    /**
     * The name you typed first, then close spellings, then the rest; nearest
     * first within each. A craving is only ever nearest first.
     * [places] must already be nearest first.
     */
    fun rank(places: List<Place>, query: String): List<Place> {
        if (isCraving(query)) return places
        return places.sortedBy { if (matches(it.name, query)) 0 else if (soundsLike(it.name, query)) 1 else 2 }
    }

    /** Worth looking for another spelling: nothing Apple found is what was typed. */
    fun needsSpelling(places: List<Place>, query: String): Boolean =
        !isCraving(query) && nameWords(query).sumOf { it.length } >= 4 &&
            places.none { matches(it.name, query) || soundsLike(it.name, query) }

    /** Another spelling to search for. [isName]: a place's name, not a food. */
    data class Respelling(val query: String, val isName: Boolean)

    /**
     * What a misspelling probably meant, or null. [names]: restaurants around
     * here first, then chains. Null when one of them is what was typed: that's
     * a real place, just not one Apple has here.
     */
    fun respell(query: String, names: List<String>): Respelling? {
        val typed = nameWords(query).joinToString("")
        var best: Close? = null
        for (name in names) {
            if (matches(name, query)) return null
            val c = closest(name, typed) ?: continue
            val b = best
            if (b == null || c.edits < b.edits || (c.edits == b.edits && c.start == 0 && b.start > 0)) best = c
        }
        // "mexcian resturant": each word fixed on its own.
        var changed = 0
        val fixed = mutableListOf<String>()
        for (w in words(query)) {
            if (w in CRAVING) { fixed += w; continue }
            val most = allowed(w)
            var word: String? = null
            var off = most + 1
            for (f in FOODS) {
                val d = edits(w, f, most)
                if (d < off && !stretch(w, f, d)) { word = f; off = d }
            }
            if (word == null) { fixed.clear(); break }
            changed += off
            fixed += word
        }
        if (fixed.any { it in FOOD_SET } && (fixed.size > 1 || changed <= (best?.edits ?: Int.MAX_VALUE))) {
            return Respelling(fixed.joinToString(" "), isName = false)
        }
        return best?.let { Respelling(it.text, isName = true) }
    }

    /**
     * A name search can wander to another city: with something within 25
     * miles, places over 40 miles away are dropped.
     */
    fun dropFarOff(places: List<Place>): List<Place> =
        if (places.any { it.distanceMiles <= 25 }) places.filter { it.distanceMiles <= 40 } else places
}
