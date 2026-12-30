package com.chipmullins.tablewhere.maps

import android.content.Context
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.CuisineLabel
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.core.FastFood
import com.chipmullins.tablewhere.core.NameSearch
import com.chipmullins.tablewhere.core.NotARestaurant
import com.chipmullins.tablewhere.core.Bars
import com.chipmullins.tablewhere.core.Chains
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.Geo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.round

/** Couldn't reach Apple Maps at all. */
class SearchFailedError : IOException("Couldn't reach Apple Maps")
/** Apple kept refusing searches (rate limit or daily quota), even after waiting. */
class SearchBusyError : IOException("Apple Maps is busy")

/**
 * Finds restaurants with Apple Maps data (MapKit JS), the same way the iOS
 * app's MapKitPlaceSearch does: several searches at once (by type and, at
 * 3+ miles, by area) merged into one list, nearest first, with a 10-minute
 * cache and a per-minute budget. MapKit JS and the Maps Server API share the
 * team's 25,000 calls a day with the web page, so the cache matters.
 */
class PlaceSearch(private val context: Context) {
    private val engine = MapKitEngine.get(context)
    private val labels = LabelMemory.get(context)

    data class Job(
        val query: String?,
        val lat: Double, val lon: Double, val latMeters: Double, val lonMeters: Double,
        val cuisine: CuisineFilter = CuisineFilter.ALL,
        val diet: DietFilter = DietFilter.NONE,
        val label: String? = null,
        val trim: Boolean = true,
        val isWhole: Boolean = true,
    )

    /** Several cuisines at once (empty = All), merged, nearest first. */
    suspend fun nearby(lat: Double, lon: Double, radiusMeters: Double, cuisines: Set<CuisineFilter>, diet: DietFilter): List<Place> {
        val key = SearchCache.key(lat, lon, cuisines, diet)
        SearchCache.places(key, radiusMeters)?.let { return it }
        // Foursquare cuisines (CuisineTiles), loading alongside the searches.
        val cuisineTiles = CoroutineScope(Dispatchers.IO).async { CuisineTiles.near(lat, lon, radiusMeters) }

        val list = CuisineFilter.ordered(cuisines).filter { it != CuisineFilter.ALL }
        val boxes = boxes(lat, lon, radiusMeters)
        val whole = boxes[0]
        val jobs = mutableListOf<Job>()
        if (list.isEmpty() && diet == DietFilter.NONE) {
            jobs += whole.copy(query = "restaurant")
            jobs += whole.copy(query = null)
            TYPE_QUERIES.forEach { (q, label) -> jobs += whole.copy(query = q, label = label) }
            // Bars, for when Bars is on (no label: a restaurant it finds stays a restaurant).
            jobs += whole.copy(query = "bar")
            boxes.drop(1).forEach { jobs += it.copy(query = "restaurant") }
        } else {
            val toSearch = list.ifEmpty { listOf(CuisineFilter.ALL) }
            val useGrid = toSearch.size * boxes.size <= 18
            for (c in toSearch) for (b in if (useGrid) boxes else listOf(whole)) {
                jobs += b.copy(query = diet.query(c), cuisine = c, diet = diet)
            }
        }

        val granted = SearchCache.reserve(jobs.size, minOf(jobs.size, 2))
        val trimmed = granted < jobs.size
        if (trimmed) {
            val keep = (jobs.filter { it.isWhole } + jobs.filter { !it.isWhole }).take(granted)
            jobs.clear(); jobs.addAll(keep)
        }

        val batches: List<List<Place>?> = coroutineScope {
            jobs.map { job -> async { runCatching { run(job, lat, lon, radiusMeters) }.getOrNull() } }.awaitAll()
        }
        if (batches.all { it == null }) {
            coroutineContext.ensureActive()
            if (engine.lastError.contains(Regex("too many|429|quota|limit|throttl", RegexOption.IGNORE_CASE))) throw SearchBusyError()
            throw SearchFailedError()
        }
        // Labels come before LabelMemory, so a Foursquare cuisine is remembered too.
        // Don't hold the list for a slow network: no tiles in 2.5 s, no labels this time,
        // and that list isn't cached, so the next search gets them.
        var tilesReady = false
        val grid = withTimeoutOrNull(2_500) { cuisineTiles.await().also { tilesReady = true } }
        val merged = labels.apply(CuisineTiles.apply(merge(batches.filterNotNull()), grid))
        if (!trimmed && tilesReady && batches.none { it == null }) SearchCache.store(key, merged, radiusMeters)
        return merged
    }

    /**
     * Free text ("Sora Ramen", "tacos") around a point; not trimmed to the radius.
     * The name you typed comes first (NameSearch). A craving also gets a search
     * close by, since one wide search can skip the nearest ones. When nothing
     * found is what you typed, it's searched once more with the spelling of a
     * restaurant around here, and those go on top.
     */
    suspend fun text(text: String, lat: Double, lon: Double, radiusMeters: Double): List<Place> {
        val wide = mainText(text, lat, lon, radiusMeters)
        var found = wide
        if (radiusMeters > CLOSE_UP_METERS * 1.3 && (NameSearch.isCraving(text) || wide.size >= FULL_LIST)) {
            found = merge(listOf(wide, extraText(text, lat, lon, CLOSE_UP_METERS)))
        }
        found = NameSearch.rank(NameSearch.dropFarOff(found), text)
        if (NameSearch.needsSpelling(found, text)) {
            val better = respelled(text, lat, lon, radiusMeters)
            val ids = better.map { it.id }.toSet()
            found = better + found.filter { it.id !in ids }
        }
        // Foursquare cuisines (CuisineTiles); the tiles are usually already loaded by the nearby search.
        val grid = withTimeoutOrNull(2_500) { CuisineTiles.around(found) }
        return labels.apply(CuisineTiles.apply(found, grid))
    }

    private fun textJob(text: String, lat: Double, lon: Double, span: Double) =
        Job(text, lat, lon, span * 2, span * 2, trim = false)

    private suspend fun mainText(text: String, lat: Double, lon: Double, radiusMeters: Double): List<Place> {
        val job = textJob(text, lat, lon, radiusMeters)
        SearchCache.waitForSlot()
        return try {
            run(job, lat, lon, radiusMeters)
        } catch (busy: SearchBusyError) {
            // Throttled anyway: one more try in a few seconds, then say so.
            delay(4_000)
            SearchCache.waitForSlot()
            run(job, lat, lon, radiusMeters)
        }
    }

    /** A search that only adds to what's there: skipped when there's no room under the limit, empty if it fails. */
    private suspend fun extraText(text: String, lat: Double, lon: Double, span: Double): List<Place> {
        if (SearchCache.reserve(1, minimum = 0) < 1) return emptyList()
        val places = runCatching { run(textJob(text, lat, lon, span), lat, lon, span) }.getOrDefault(emptyList())
        coroutineContext.ensureActive()   // typing on cancels this search; don't go on without it
        return places
    }

    /**
     * What Apple has for the right spelling of [text], or nothing. Names come
     * from the Foursquare tiles around here, then the chains; Apple still has
     * to have the place nearby, so a closed one never shows.
     */
    private suspend fun respelled(text: String, lat: Double, lon: Double, radiusMeters: Double): List<Place> {
        val local = withTimeoutOrNull(2_500) { CuisineTiles.near(lat, lon, SPELLING_METERS) }?.names ?: emptyList()
        val fix = withContext(Dispatchers.Default) {
            NameSearch.respell(text, local + FastFood.chains + Chains.names.sorted())
        } ?: return emptyList()
        val places = extraText(fix.query, lat, lon, radiusMeters)
            .filter { it.distanceMiles <= 25 && (!fix.isName || NameSearch.matches(it.name, fix.query)) }
        return NameSearch.rank(places, fix.query)
    }

    private suspend fun run(job: Job, cLat: Double, cLon: Double, radiusMeters: Double): List<Place> {
        val req = JSONObject().put("query", job.query ?: JSONObject.NULL).put("lat", job.lat).put("lon", job.lon)
            .put("latMeters", job.latMeters).put("lonMeters", job.lonMeters).put("radius", radiusMeters)
        val answer = engine.search(req.toString()) ?: throw SearchFailedError()
        val o = JSONObject(answer)
        if (o.has("error")) throw if (o.optBoolean("throttled")) SearchBusyError() else SearchFailedError()
        val arr = o.getJSONArray("places")
        val out = ArrayList<Place>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val name = p.getString("name")
            val lat = p.getDouble("lat"); val lon = p.getDouble("lon")
            // Grocery bakeries, gas stations: Apple files some under food, but nobody means them.
            if (job.trim && NotARestaurant.matches(name)) continue
            // Clubs and smoke shops Apple files under nightlife: never.
            if (Bars.isLeftOut(name)) continue
            val distance = Geo.meters(cLat, cLon, lat, lon)
            if (job.trim && distance > radiusMeters) continue
            out += Place(name, categoryName(p.optString("poi"), name, job), lat, lon, distance,
                p.optString("phone").ifEmpty { null }, p.optString("url").ifEmpty { null }, p.optString("address").ifEmpty { null })
        }
        return out.sortedBy { it.distanceMeters }
    }

    companion object {
        /** Extra searches that bring back what "restaurant" leaves out. */
        val TYPE_QUERIES = listOf(
            "burgers" to "Burgers", "pizza" to "Pizza", "mexican food" to "Mexican", "chinese food" to "Chinese",
            "sandwiches" to "Sandwiches", "chicken" to "Chicken", "fast food" to "Fast food",
        )

        private val GENERIC = setOf("Restaurant")

        /** How close the second look for a craving is. */
        private const val CLOSE_UP_METERS = 3 * Place.METERS_PER_MILE
        /** Apple's lists stop at about 25, so one this long is probably cut short. */
        private const val FULL_LIST = 20
        /** How far around the center a misspelling looks for restaurant names. */
        private const val SPELLING_METERS = 10 * Place.METERS_PER_MILE

        /** The whole circle first, then smaller boxes: none under 3 mi, 2×2 to 8 mi, 3×3 beyond (minus the middle). */
        fun boxes(lat: Double, lon: Double, radiusMeters: Double): List<Job> {
            val whole = Job(null, lat, lon, radiusMeters * 2, radiusMeters * 2)
            val miles = radiusMeters / Place.METERS_PER_MILE
            if (miles < 2.9) return listOf(whole)
            val side = if (miles >= 7.9) 3 else 2
            val cell = radiusMeters * 2 / side
            val mLat = 111_000.0
            val mLon = maxOf(1.0, 111_000.0 * cos(Math.toRadians(lat)))
            val out = mutableListOf(whole)
            for (row in 0 until side) for (col in 0 until side) {
                if (side == 3 && row == 1 && col == 1) continue
                val north = radiusMeters - cell * (row + 0.5)
                val east = -radiusMeters + cell * (col + 0.5)
                out += Job(null, lat + north / mLat, lon + east / mLon, cell * 1.15, cell * 1.15, isWhole = false)
            }
            return out
        }

        /** Apple only knows broad categories, so use the chip or type search that found it, else the name. */
        fun categoryName(poi: String, name: String, job: Job): String {
            // A bar is a bar, whatever search found it, so Bars decides if it shows.
            if (poi.removePrefix("MKPOICategory") == "Nightlife") return Bars.LABEL
            if (job.cuisine != CuisineFilter.ALL) return job.cuisine.label
            if (job.diet != DietFilter.NONE) return job.diet.label
            return when (poi.removePrefix("MKPOICategory")) {
                "Cafe" -> "Café"
                "Bakery" -> "Bakery"
                "Brewery" -> "Brewery"
                "Winery" -> "Winery"
                "FoodMarket" -> "Market"
                else -> job.label ?: CuisineLabel.guess(name) ?: "Restaurant"
            }
        }

        /** One entry per place (same name within 60 m is one place), the most specific type, nearest first. */
        fun merge(batches: List<List<Place>>): List<Place> {
            val byId = LinkedHashMap<String, Place>()
            val byName = HashMap<String, MutableList<String>>()
            for (place in batches.flatten()) {
                val name = place.name.lowercase()
                var match: String? = if (byId.containsKey(place.id)) place.id else null
                if (match == null) match = byName[name]?.firstOrNull { id ->
                    val o = byId[id] ?: return@firstOrNull false
                    Geo.meters(o.latitude, o.longitude, place.latitude, place.longitude) < 60
                }
                val existing = match?.let { byId[it] }
                if (existing != null) {
                    if (existing.category in GENERIC && place.category !in GENERIC) byId[match!!] = existing.copy(category = place.category)
                } else {
                    byId[place.id] = place
                    byName.getOrPut(name) { mutableListOf() }.add(place.id)
                }
            }
            return byId.values.sortedBy { it.distanceMeters }
        }
    }
}

/** The last few nearby searches (10 minutes), plus a per-minute request budget. */
object SearchCache {
    private data class Entry(val radius: Double, val places: List<Place>, val savedAt: Long)
    private val entries = LinkedHashMap<String, Entry>()
    private val sentAt = ArrayDeque<Long>()
    private val mutex = Mutex()
    private const val PER_MINUTE = 44

    fun key(lat: Double, lon: Double, cuisines: Set<CuisineFilter>, diet: DietFilter): String {
        val la = round(lat * 2000) / 2000
        val lo = round(lon * 2000) / 2000
        return "$la|$lo|${CuisineFilter.ordered(cuisines).joinToString(",") { it.id }}|${diet.id}"
    }

    /** Cached places within `radius`, if we searched at least that far but not more than twice as far. */
    @Synchronized fun places(key: String, radius: Double): List<Place>? {
        val e = entries[key] ?: return null
        if (e.radius < radius || e.radius > radius * 2 || System.currentTimeMillis() - e.savedAt > 600_000) return null
        return e.places.filter { it.distanceMeters <= radius }
    }

    @Synchronized fun store(key: String, places: List<Place>, radius: Double) {
        entries[key] = Entry(radius, places, System.currentTimeMillis())
        if (entries.size > 12) entries.minByOrNull { it.value.savedAt }?.let { entries.remove(it.key) }
    }

    @Synchronized fun clear() = entries.clear()

    private fun prune(now: Long) { while (sentAt.isNotEmpty() && now - sentAt.first() >= 60_000) sentAt.removeFirst() }

    /** How many of `wanted` searches may go out now (never fewer than `minimum`). */
    suspend fun reserve(wanted: Int, minimum: Int = 1): Int = mutex.withLock {
        val now = System.currentTimeMillis()
        prune(now)
        val granted = minOf(wanted, maxOf(minimum, PER_MINUTE - sentAt.size))
        repeat(granted) { sentAt.addLast(now) }
        granted
    }

    /** Waits (up to 8 s) until a search fits under the limit. */
    suspend fun waitForSlot() {
        val wait = mutex.withLock {
            val now = System.currentTimeMillis()
            prune(now)
            if (sentAt.size >= PER_MINUTE + 4) minOf(8_000L, 60_000 - (now - sentAt.first()) + 200) else 0L
        }
        if (wait > 0) delay(wait)
        mutex.withLock { sentAt.addLast(System.currentTimeMillis()) }
    }
}
