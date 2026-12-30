package com.chipmullins.tablewhere.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances on the globe (CLLocation.distance stand-in). */
object Geo {
    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    fun miles(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        meters(lat1, lon1, lat2, lon2) / com.chipmullins.tablewhere.core.Place.METERS_PER_MILE
}

/** A point people pick instead of GPS (a city, a map spot). */
data class ChosenLocation(val name: String, val subtitle: String, val latitude: Double, val longitude: Double) {
    val id: String get() = "$name|$latitude|$longitude"
}

/**
 * Saved places grouped into metro areas (everything within ~25 mi of the
 * group's first place, named after its most common city), like iOS CityMenu.
 */
data class Metro(val name: String, val label: String, val latitude: Double, val longitude: Double, val count: Int) {
    companion object {
        const val RADIUS_METERS = 25 * 1609.344

        fun group(items: List<SavedPlace>): List<Metro> = sections(items).map { it.first }

        /** Each metro with its places, most places first. */
        fun sections(items: List<SavedPlace>): List<Pair<Metro, List<SavedPlace>>> {
            val left = items.toMutableList()
            val out = mutableListOf<Pair<Metro, List<SavedPlace>>>()
            while (left.isNotEmpty()) {
                val seed = left.first()
                val members = left.filter { Geo.meters(seed.latitude, seed.longitude, it.latitude, it.longitude) <= RADIUS_METERS }
                left.removeAll(members)
                val city = members.map { it.city }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()
                    .maxByOrNull { it.value }?.key ?: "Nearby area"
                val others = members.map { it.city }.filter { it.isNotEmpty() && it != city }.distinct().size
                out.add(Metro(city, if (others > 0) "$city area" else city,
                    members.map { it.latitude }.average(), members.map { it.longitude }.average(), members.size) to members)
            }
            return out.sortedByDescending { it.first.count }
        }
    }
}

/** Which area the Favorites / To try lists (and spins from them) show. */
sealed class CityFilter {
    data object Here : CityFilter()
    data object All : CityFilter()
    data class InMetro(val name: String) : CityFilter()
    data class InArea(val name: String) : CityFilter()
}

/** Filters saved places by the chosen area: Here = the metro around the search center. */
fun List<SavedPlace>.filtered(filter: CityFilter, centerLat: Double, centerLon: Double, areas: List<SavedArea>): List<SavedPlace> =
    when (filter) {
        CityFilter.All -> this
        CityFilter.Here -> filter { Geo.meters(centerLat, centerLon, it.latitude, it.longitude) <= Metro.RADIUS_METERS }
        is CityFilter.InMetro -> {
            val m = Metro.group(this).firstOrNull { it.name == filter.name }
            if (m == null) emptyList() else filter { Geo.meters(m.latitude, m.longitude, it.latitude, it.longitude) <= Metro.RADIUS_METERS }
        }
        is CityFilter.InArea -> {
            val a = areas.firstOrNull { it.name == filter.name }
            if (a == null) emptyList() else filter { a.contains(it) }
        }
    }
