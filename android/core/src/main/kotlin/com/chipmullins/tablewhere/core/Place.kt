package com.chipmullins.tablewhere.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign

/**
 * A restaurant the user can pick. Built from Apple Maps results, but free of
 * any platform types so it's easy to test and share.
 */
data class Place(
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    /** Straight-line distance from the search center, in meters. */
    val distanceMeters: Double,
    val phoneNumber: String? = null,
    val websiteUrl: String? = null,
    val address: String? = null,
    val id: String = makeId(name, latitude, longitude),
) {
    val distanceMiles: Double get() = distanceMeters / METERS_PER_MILE

    /** "0.4 mi" style label. */
    val distanceLabel: String
        get() = if (distanceMiles < 10) String.format(java.util.Locale.US, "%.1f mi", distanceMiles)
        else String.format(java.util.Locale.US, "%.0f mi", distanceMiles)

    companion object {
        const val METERS_PER_MILE = 1609.344

        /**
         * A stable ID from name + rounded coordinates, so the same restaurant keeps
         * the same ID across searches. Must match iOS (`Place.makeID`) and the web
         * page exactly, since group sessions and blacklist hashes use it.
         */
        fun makeId(name: String, latitude: Double, longitude: Double): String {
            val lat = swiftRound(latitude * 10_000) / 10_000
            val lon = swiftRound(longitude * 10_000) / 10_000
            return "${name.lowercase()}|${swiftDouble(lat)}|${swiftDouble(lon)}"
        }

        /** Swift's `.rounded()`: half away from zero. */
        internal fun swiftRound(x: Double): Double = sign(x) * floor(abs(x) + 0.5)

        /**
         * Swift's Double description: shortest round-trip form ("38.0", "-84.5034",
         * "-0.0"). Kotlin matches except below 0.001, where it switches to "1.0E-4";
         * Swift still prints "0.0001" at four decimals, so print those plainly.
         */
        internal fun swiftDouble(x: Double): String {
            if (x != 0.0 && abs(x) < 0.001) {
                return java.math.BigDecimal(x.toString()).stripTrailingZeros().toPlainString()
            }
            return x.toString()
        }
    }
}
