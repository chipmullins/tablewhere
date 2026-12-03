package com.chipmullins.tablewhere.maps

import android.content.Context
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * Remembers the most specific label each place has been given, so a taqueria
 * found by a Mexican search stays "Mexican" in an "All" search (LabelMemory.swift).
 */
class LabelMemory private constructor(private val prefs: Prefs) {
    private val labels = LinkedHashMap<String, String>()

    init {
        prefs.labelMemory?.let { s ->
            runCatching {
                val o = JSONObject(s)
                val ids = o.getJSONArray("ids"); val values = o.getJSONArray("labels")
                for (i in 0 until minOf(ids.length(), values.length())) labels[ids.getString(i)] = values.getString(i)
            }
        }
    }

    @Synchronized fun apply(places: List<Place>): List<Place> {
        var dirty = false
        val out = places.map { p ->
            if (p.category in GENERIC) return@map labels[p.id]?.let { p.copy(category = it) } ?: p
            if (p.category !in NOT_CUISINES && labels[p.id] != p.category) {
                labels.remove(p.id)
                labels[p.id] = p.category
                dirty = true
            }
            p
        }
        while (labels.size > CAP) labels.remove(labels.keys.first())
        if (dirty) prefs.labelMemory = JSONObject().put("ids", JSONArray(labels.keys.toList())).put("labels", JSONArray(labels.values.toList())).toString()
        return out
    }

    companion object {
        private const val CAP = 3_000
        private val GENERIC = setOf("Restaurant")
        private val NOT_CUISINES = DietFilter.entries.map { it.label }.toSet()
        @Volatile private var instance: LabelMemory? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: LabelMemory(Prefs.get(context)).also { instance = it } }
    }
}
