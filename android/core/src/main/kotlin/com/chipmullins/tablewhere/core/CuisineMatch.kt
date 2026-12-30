package com.chipmullins.tablewhere.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A place from the Foursquare cuisine tiles (Foursquare OS Places, Apache 2.0). */
data class FoursquarePlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** One of the app's cuisine labels, or null. */
    val label: String?,
    /** Foursquare files it as fast food. */
    val fastFood: Boolean,
)

/**
 * Matching our Apple results to Foursquare places, and the label that wins.
 * Same rules as web/public/fsq-match.js (tested in tools/fsq) and Swift
 * `CuisineMatch`; keep the three in step.
 */
object CuisineMatch {
    /** Same name or whole-word prefix: up to this far apart. */
    const val NAME_METERS = 150.0
    /** "Most of the words match": must be this close. */
    const val FUZZY_METERS = 60.0

    enum class Strength { NAME, FUZZY }

    // Words that say what kind of place it is, not which one it is.
    private val FILLER = setOf("restaurant", "restaurants", "grill", "bar", "and", "cafe", "kitchen", "eatery",
        "co", "company", "inc", "llc", "lexington", "ky", "of", "at", "on", "express")

    /** PlaceNameMatch.normalize: lowercase, no accents or punctuation, "&" as "and", no leading "the". */
    fun normalizeName(name: String): String {
        val words = Text.normalize(Text.fold(name)).split(' ').filter { it.isNotEmpty() }
        return (if (words.firstOrNull() == "the" && words.size > 1) words.drop(1) else words).joinToString(" ")
    }

    /** PlaceNameMatch.same: equal, or a whole-word prefix of 5+ characters. */
    fun sameName(a: String, b: String): Boolean {
        val x = normalizeName(a)
        val y = normalizeName(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val (short, long) = if (x.length <= y.length) x to y else y to x
        return short.length >= 5 && long.startsWith("$short ")
    }

    private fun words(name: String): List<String> = normalizeName(name).split(' ').filter { it.isNotEmpty() && it !in FILLER }

    /** Share of the shorter name's meaningful words found in the other name (0…1). */
    fun wordOverlap(a: String, b: String): Double {
        val x = words(a)
        val y = words(b).toSet()
        val shorter = if (x.size <= y.size) x else y.toList()
        val other = if (x.size <= y.size) y else x.toSet()
        if (shorter.isEmpty()) return 0.0
        return shorter.count { it in other }.toDouble() / shorter.size
    }

    /** How strongly two names say "same place", or null. */
    fun strength(a: String, b: String): Strength? {
        if (sameName(a, b)) return Strength.NAME
        val x = words(a)
        val y = words(b)
        if (x.isNotEmpty() && y.isNotEmpty() && x == y) return Strength.NAME   // "Joe's Grill" = "Joe's"
        // Two or more words, so "Joe's Pizza" isn't "Joe's Grill".
        if (wordOverlap(a, b) >= 0.67 && min(x.size, y.size) >= 2) return Strength.FUZZY
        return null
    }

    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val toR = Math.PI / 180
        val dLat = (lat2 - lat1) * toR
        val dLon = (lon2 - lon1) * toR
        val h = sin(dLat / 2).pow(2) + cos(lat1 * toR) * cos(lat2 * toR) * sin(dLon / 2).pow(2)
        return 2 * 6_371_000.0 * asin(min(1.0, sqrt(h)))
    }

    /** The Foursquare place that is this one: strong name matches first, then the closest. */
    fun bestMatch(name: String, latitude: Double, longitude: Double, candidates: List<FoursquarePlace>): FoursquarePlace? {
        var best: FoursquarePlace? = null
        var bestRank = Double.POSITIVE_INFINITY
        for (c in candidates) {
            val s = strength(name, c.name) ?: continue
            val m = meters(latitude, longitude, c.latitude, c.longitude)
            if (m > (if (s == Strength.NAME) NAME_METERS else FUZZY_METERS)) continue
            val rank = (if (s == Strength.NAME) 0.0 else 1_000_000.0) + m
            if (rank < bestRank) { best = c; bestRank = rank }
        }
        return best
    }

    /** Labels Foursquare never replaces: Apple's own categories and diets. */
    val KEEP = setOf("Café", "Bakery", "Brewery", "Winery", "Bar", "Market", "Vegetarian", "Vegan", "Gluten-free")
    /** Name labels that describe the format, not the food. */
    private val FORMAT = setOf("Fast food", "Buffet")

    /**
     * The label a result should show once matched, or null to keep its own.
     * Kept: Apple's own category (café, bakery…), a diet, and a cuisine the
     * name itself gives ("Taqueria" → Mexican). Everything else is a guess and
     * Foursquare wins: "Restaurant", "Fast food", "Buffet", and labels from
     * the app's word searches (Apple returns an Italian place for "chicken").
     * Foursquare's fast-food places become "Fast food" so "No fast food"
     * leaves them out, unless the chain list already catches the name
     * (Taco Bell is Mexican).
     */
    fun relabel(name: String, category: String, match: FoursquarePlace?): String? {
        if (match == null || category in KEEP) return null
        val fromName = CuisineLabel.guess(name)
        if (fromName != null && fromName == category && fromName !in FORMAT) return null
        // A local place whose own name says "fast food" stays fast food; chains keep their cuisine.
        if (FastFood.isFastFood(name) && !FastFood.isKnownChain(name)) return if (category == "Fast food") null else "Fast food"
        val wanted = if (match.fastFood && !FastFood.isFastFood(name)) "Fast food"
            else match.label ?: if (match.fastFood) "Fast food" else null
        return wanted?.takeIf { it != category }
    }

    /** Tiles are 0.1° squares named by their south-west corner in tenths: "380_-846". */
    fun tileKeys(south: Double, west: Double, north: Double, east: Double): List<String> {
        val keys = mutableListOf<String>()
        for (a in floor(south * 10).toInt()..floor(north * 10).toInt()) {
            for (o in floor(west * 10).toInt()..floor(east * 10).toInt()) keys += "${a}_$o"
        }
        return keys
    }
}

/** A grid so matching a search against thousands of Foursquare places is quick. */
class FoursquareGrid(places: List<FoursquarePlace>) {
    private val cells: Map<String, List<FoursquarePlace>> = places.groupBy { key(it.latitude, it.longitude) }

    val isEmpty: Boolean get() = cells.isEmpty()

    /** Every place's name, once each (for NameSearch.respell). */
    val names: List<String> get() = cells.values.flatten().map { it.name }.distinct().sorted()

    fun near(latitude: Double, longitude: Double): List<FoursquarePlace> {
        val r = floor(latitude / CELL).toInt()
        val c = floor(longitude / CELL).toInt()
        val out = mutableListOf<FoursquarePlace>()
        for (dr in -1..1) for (dc in -1..1) cells["${r + dr}:${c + dc}"]?.let { out += it }
        return out
    }

    private companion object {
        const val CELL = 0.005
        fun key(lat: Double, lon: Double) = "${floor(lat / CELL).toInt()}:${floor(lon / CELL).toInt()}"
    }
}
