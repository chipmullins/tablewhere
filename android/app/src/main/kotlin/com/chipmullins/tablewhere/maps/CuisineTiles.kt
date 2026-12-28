package com.chipmullins.tablewhere.maps

import com.chipmullins.tablewhere.core.Chains
import com.chipmullins.tablewhere.core.CuisineMatch
import com.chipmullins.tablewhere.core.FoursquareGrid
import com.chipmullins.tablewhere.core.FoursquarePlace
import com.chipmullins.tablewhere.core.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import android.util.Log
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.max

/**
 * Cuisine labels from Foursquare OS Places (Apache 2.0), served as static
 * tiles at https://tablewhere-cuisine.web.app/fsq/v1/ (refreshed monthly by
 * .github/workflows/cuisine-tiles.yml), or the older copy on the main site.
 *
 * Apple says only "Restaurant" for most places. When a search result matches
 * a Foursquare place (`CuisineMatch`), it gets that place's cuisine. Tiles
 * are fetched once per launch, and only where the index says they exist, so
 * outside the covered area this costs one small request and does nothing.
 */
object CuisineTiles {
    /** Its own site, refreshed monthly; then the copy on the main site (until that site exists). */
    private val BASES = listOf("https://tablewhere-cuisine.web.app/fsq/v1/", "${MAPKIT_BASE_URL}fsq/v1/")
    @Volatile private var BASE = BASES[0]
    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
    private val mutex = Mutex()

    private class Index(val labels: List<String>, val tiles: Set<String>)
    private var index: Index? = null
    private val tiles = HashMap<String, List<FoursquarePlace>>()

    /** The Foursquare places within about [radiusMeters] of a point, or null if none. */
    suspend fun near(lat: Double, lon: Double, radiusMeters: Double): FoursquareGrid? = withContext(Dispatchers.IO) {
        val idx = loadIndex() ?: return@withContext null
        val dLat = radiusMeters / 111_000 + 0.002
        val dLon = dLat / max(0.2, cos(Math.toRadians(lat)))
        grid(CuisineMatch.tileKeys(lat - dLat, lon - dLon, lat + dLat, lon + dLon), idx, lat, lon)
    }

    /** Just the tiles under these results (a name search can reach far out). */
    suspend fun around(places: List<Place>): FoursquareGrid? = withContext(Dispatchers.IO) {
        if (places.isEmpty()) return@withContext null
        val idx = loadIndex() ?: return@withContext null
        // A little margin, so a twin just across a tile edge is found.
        val keys = places.flatMap { CuisineMatch.tileKeys(it.latitude - 0.002, it.longitude - 0.003, it.latitude + 0.002, it.longitude + 0.003) }.distinct()
        grid(keys, idx, places[0].latitude, places[0].longitude)
    }

    private suspend fun grid(all: List<String>, idx: Index, lat: Double, lon: Double): FoursquareGrid? {
        val keys = all.filter { it in idx.tiles }
        if (keys.isEmpty()) return null
        // All at once: a 10-mile search touches a dozen tiles.
        val places = coroutineScope { keys.map { async { tile(it, idx.labels) } }.awaitAll().flatten() }
        Log.i(TAG, "${keys.size} tiles, ${places.size} places near $lat, $lon")
        return if (places.isEmpty()) null else FoursquareGrid(places)
    }

    private suspend fun loadIndex(): Index? = mutex.withLock {
        index ?: BASES.firstNotNullOfOrNull { base -> fetchIndex(base)?.also { BASE = base } }
            .also { index = it }      // null (offline): try again next search
    }

    private fun fetchIndex(base: String): Index? = runCatching {
        http.newCall(Request.Builder().url("${base}index.json").cacheControl(CacheControl.FORCE_NETWORK).build()).execute().use { res ->
            if (!res.isSuccessful) { Log.w(TAG, "index: HTTP ${res.code} from $base"); return@use null }
            val json = JSONObject(res.body.string())
            if (json.optInt("v") != 1) return@use null
            val labels = json.optJSONArray("labels")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            val keys = json.getJSONArray("tiles").let { a -> List(a.length()) { a.getString(it) }.toSet() }
            Log.i(TAG, "index: ${keys.size} tiles from $base")
            Index(labels, keys)
        }
    }.onFailure { Log.w(TAG, "index failed ($base): ${it.message}") }.getOrNull()

    private suspend fun tile(key: String, labels: List<String>): List<FoursquarePlace> {
        mutex.withLock { tiles[key] }?.let { return it }
        val places = runCatching {
            http.newCall(Request.Builder().url("$BASE$key.json").build()).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val rows = JSONObject(res.body.string()).getJSONArray("p")
                List(rows.length()) { i ->
                    val row = rows.getJSONArray(i)
                    val code = row.getInt(3)
                    val flags = if (row.length() > 4) row.getInt(4) else 0
                    FoursquarePlace(row.getString(0), row.getDouble(1), row.getDouble(2),
                        labels.getOrNull(code), flags and 1 != 0)
                }
            }
        }.getOrNull() ?: return emptyList()     // failed: try again next search
        mutex.withLock { tiles[key] = places }
        return places
    }

    /** Relabels results Apple only calls "Restaurant" (or "Fast food"/"Buffet") with the matching cuisine. */
    fun apply(places: List<Place>, grid: FoursquareGrid?): List<Place> {
        if (grid == null) { Log.i(TAG, "no tiles for this search: labels unchanged"); return places }
        var changed = 0
        val out = places.map { p ->
            val match = CuisineMatch.bestMatch(p.name, p.latitude, p.longitude, grid.near(p.latitude, p.longitude))
            CuisineMatch.relabel(p.name, p.category, match)?.let { changed++; p.copy(category = it) } ?: p
        }
        Log.i(TAG, "relabeled $changed of ${places.size} results")
        return out
    }

    /** Logcat filter: tag:CuisineTiles */
    /**
     * "Local spots only": the chain list next to the tiles. The saved copy
     * first (so it works offline, and in the widget), then a fresh one.
     */
    fun loadChains(cacheDir: File, scope: CoroutineScope) {
        val file = File(cacheDir, "fsq-chains.json")
        scope.launch(Dispatchers.IO) {
            if (Chains.names.isEmpty()) runCatching { readChains(file.readText()) }.getOrNull()?.let { Chains.names = it }
            for (base in BASES) {
                val text = runCatching {
                    http.newCall(Request.Builder().url("${base}chains.json").cacheControl(CacheControl.FORCE_NETWORK).build()).execute()
                        .use { if (it.isSuccessful) it.body.string() else null }
                }.getOrNull() ?: continue
                val names = readChains(text)
                if (names.isNullOrEmpty()) continue
                Chains.names = names
                runCatching { file.writeText(text) }
                Log.i(TAG, "chains: ${names.size} from $base")
                return@launch
            }
        }
    }

    private fun readChains(text: String): Set<String>? = runCatching {
        val json = JSONObject(text)
        if (json.optInt("v") != 1) null
        else json.getJSONArray("names").let { a -> Chains.clean(List(a.length()) { a.getString(it) }) }
    }.getOrNull()

    private const val TAG = "CuisineTiles"
}
