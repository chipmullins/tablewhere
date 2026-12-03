package com.chipmullins.tablewhere.maps

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.chipmullins.tablewhere.data.ChosenLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

/**
 * City names and lookups. Reverse lookups use Android's Geocoder (no Apple
 * quota); city search and addresses use Apple Maps through MapKit JS.
 */
object Geocoding {
    private val usStates = mapOf(
        "Alabama" to "AL", "Alaska" to "AK", "Arizona" to "AZ", "Arkansas" to "AR", "California" to "CA", "Colorado" to "CO",
        "Connecticut" to "CT", "Delaware" to "DE", "Florida" to "FL", "Georgia" to "GA", "Hawaii" to "HI", "Idaho" to "ID",
        "Illinois" to "IL", "Indiana" to "IN", "Iowa" to "IA", "Kansas" to "KS", "Kentucky" to "KY", "Louisiana" to "LA",
        "Maine" to "ME", "Maryland" to "MD", "Massachusetts" to "MA", "Michigan" to "MI", "Minnesota" to "MN",
        "Mississippi" to "MS", "Missouri" to "MO", "Montana" to "MT", "Nebraska" to "NE", "Nevada" to "NV",
        "New Hampshire" to "NH", "New Jersey" to "NJ", "New Mexico" to "NM", "New York" to "NY", "North Carolina" to "NC",
        "North Dakota" to "ND", "Ohio" to "OH", "Oklahoma" to "OK", "Oregon" to "OR", "Pennsylvania" to "PA",
        "Rhode Island" to "RI", "South Carolina" to "SC", "South Dakota" to "SD", "Tennessee" to "TN", "Texas" to "TX",
        "Utah" to "UT", "Vermont" to "VT", "Virginia" to "VA", "Washington" to "WA", "West Virginia" to "WV",
        "Wisconsin" to "WI", "Wyoming" to "WY", "District of Columbia" to "DC",
    )

    private suspend fun address(context: Context, lat: Double, lon: Double): android.location.Address? {
        if (!Geocoder.isPresent()) return null
        val g = Geocoder(context, Locale.getDefault())
        return if (Build.VERSION.SDK_INT >= 33) suspendCancellableCoroutine { cont ->
            g.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<android.location.Address>) { cont.resume(addresses.firstOrNull()) }
                override fun onError(errorMessage: String?) { cont.resume(null) }
            })
        } else withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            runCatching { g.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
        }
    }

    /** "Lexington, KY" (US) or "Toronto, ON". */
    suspend fun city(context: Context, lat: Double, lon: Double): String? {
        val a = address(context, lat, lon) ?: return null
        val city = a.locality ?: a.subAdminArea ?: return null
        val region = a.adminArea?.let { usStates[it] ?: it }
        return if (region != null) "$city, $region" else city
    }

    /** "Chevy Chase", "Near S Limestone", or the city, for a map spot. */
    suspend fun spotName(context: Context, lat: Double, lon: Double): String? {
        val a = address(context, lat, lon) ?: return null
        a.subLocality?.let { return it }
        a.thoroughfare?.let { return "Near $it" }
        return a.locality
    }

    /** City search for the location picker. */
    suspend fun searchCities(context: Context, text: String, near: Pair<Double, Double>?): List<ChosenLocation> {
        val json = MapKitEngine.get(context).cities(text, near?.first, near?.second)
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { ChosenLocation(it.getString("name"), it.optString("subtitle"), it.getDouble("lat"), it.getDouble("lon")) } }
        }.getOrDefault(emptyList())
    }

    /** An address for your own place: lat, lon, formatted name. */
    suspend fun lookup(context: Context, text: String): Triple<Double, Double, String>? {
        val json = MapKitEngine.get(context).geocode(text) ?: return null
        return runCatching { JSONObject(json).let { Triple(it.getDouble("lat"), it.getDouble("lon"), it.getString("name")) } }.getOrNull()
    }
}
