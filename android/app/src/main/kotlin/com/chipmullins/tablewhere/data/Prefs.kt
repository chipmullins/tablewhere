package com.chipmullins.tablewhere.data

import android.content.Context
import android.content.SharedPreferences
import com.chipmullins.tablewhere.core.CuisineFilter
import com.chipmullins.tablewhere.core.DietFilter
import com.chipmullins.tablewhere.core.Place
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** "Remove from Lock Screen" (shown here as the countdown notification). Raw values match iOS. */
enum class CountdownRemoval(val raw: String, val title: String) {
    ARRIVE("arrive", "When I arrive"), MEET("meet", "At the meet time"),
    AFTER30("after30", "30 min after"), AFTER60("after60", "1 hour after");
    companion object { fun fromRaw(raw: String?) = entries.firstOrNull { it.raw == raw } ?: AFTER30 }
}

/**
 * Settings and small saved state (UserDefaults stand-in). Each value is a
 * StateFlow so Compose screens update when it changes.
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("tablewhere", Context.MODE_PRIVATE)

    private fun bool(key: String, default: Boolean) = Pref(key, sp.getBoolean(key, default)) { sp.edit().putBoolean(key, it).apply() }
    private fun string(key: String, default: String?) = Pref(key, sp.getString(key, default)) { sp.edit().putString(key, it).apply() }
    private fun int(key: String, default: Int) = Pref(key, sp.getInt(key, default)) { sp.edit().putInt(key, it).apply() }
    private fun float(key: String, default: Float) = Pref(key, sp.getFloat(key, default)) { sp.edit().putFloat(key, it).apply() }

    val didOnboard = bool("didOnboard", false)
    val displayName = string("displayName", null)
    /** Order together: where friends pay you back (remembered for next time). */
    val orderVenmo = string("orderVenmo", null)
    val orderCashApp = string("orderCashApp", null)
    val lastTab = string("lastTab", "discover")
    /** The group place picker's tab: nearby, favorites or interested. */
    val pickerSource = string("placePickerSource", "nearby")
    val radiusMiles = float("radiusMiles", 2f)
    val diet = string("diet", DietFilter.NONE.id)
    val excludeFastFood = bool("excludeFastFood", false)
    /** "Local spots only": no chains (Chains). Off by default. */
    val localOnly = bool("localOnly", false)
    /** "Show bars": bars in nearby results and spins (Bars). Off by default. */
    val includeBars = bool("includeBars", false)
    /** "No coffee & sweets" is on by default (like iOS). */
    val excludeCoffeeAndSweets = bool("excludeCoffeeAndSweets", true)
    val spinReveal = bool("spinReveal", true)
    val appearance = string("appearance", "system")
    val visitReminders = bool("visitReminders", true)
    val shareStats = bool("stats.on", true)
    /** Countdown notification on/off ("leaveByReminders" on iOS). */
    val countdownOn = bool("leaveByReminders", true)
    val leadHours = int("liveActivity.leadHours", 2)
    val removal = string("liveActivity.removal", CountdownRemoval.AFTER30.raw)
    val fcmToken = string("fcmToken", null)
    val statsLastActive = string("stats.lastActiveDay", null)
    val statsEverActive = bool("stats.everActive", false)
    /** The UTC day this device was first counted (devices new since 1.5), for day 1/7/30 returns. */
    val statsFirstDay = string("stats.firstDay", null)

    /** Hints dismissed ("spinFirst", "myWheel", "eatIn", "discoverMap"). */
    fun hintDismissed(id: String) = sp.getBoolean("hint.$id", false)
    fun dismissHint(id: String) = sp.edit().putBoolean("hint.$id", true).apply()
    fun resetHints() = sp.edit().apply { sp.all.keys.filter { it.startsWith("hint.") }.forEach { remove(it) } }.apply()

    // Chosen location and recent picks

    var chosenLocation: ChosenLocation?
        get() = sp.getString("location.chosen", null)?.let { runCatching { locFrom(JSONObject(it)) }.getOrNull() }
        set(v) = sp.edit().apply { if (v == null) remove("location.chosen") else putString("location.chosen", locJson(v).toString()) }.apply()

    val recentLocations: List<ChosenLocation>
        get() = sp.getString("location.recent", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> (0 until a.length()).map { locFrom(a.getJSONObject(it)) } } }.getOrNull()
        } ?: emptyList()

    fun rememberLocation(l: ChosenLocation) {
        val list = (listOf(l) + recentLocations.filter { it.id != l.id }).take(5)
        sp.edit().putString("location.recent", JSONArray(list.map(::locJson)).toString()).apply()
    }

    fun forgetLocation(l: ChosenLocation) {
        sp.edit().putString("location.recent", JSONArray(recentLocations.filter { it.id != l.id }.map(::locJson)).toString()).apply()
    }

    private fun locJson(l: ChosenLocation) = JSONObject().put("name", l.name).put("subtitle", l.subtitle).put("latitude", l.latitude).put("longitude", l.longitude)
    private fun locFrom(o: JSONObject) = ChosenLocation(o.getString("name"), o.optString("subtitle"), o.getDouble("latitude"), o.getDouble("longitude"))

    // The hand-picked wheel (Spin → Custom)

    var pickedWheel: List<Place>
        get() = sp.getString("spin.pickedWheel", null)?.let { s -> runCatching { placesFrom(JSONArray(s)) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("spin.pickedWheel", placesJson(v).toString()).apply()

    /** The last nearby results, so launch isn't empty while Apple Maps answers (and the widget can spin). */
    var cachedNearby: List<Place>
        get() = sp.getString("cache.nearby", null)?.let { s -> runCatching { placesFrom(JSONArray(s)) }.getOrNull() } ?: emptyList()
        set(v) = sp.edit().putString("cache.nearby", placesJson(v.take(60)).toString()).apply()

    var cachedArea: String?
        get() = sp.getString("cache.area", null)
        set(v) = sp.edit().putString("cache.area", v).apply()

    /** Group plans this phone is in, newest first (push token updates, widget). */
    val recentSessionIds: List<String> get() = sp.getString("groups.recent", "")!!.split(',').filter { it.isNotEmpty() }
    fun rememberSession(id: String) =
        sp.edit().putString("groups.recent", (listOf(id) + recentSessionIds.filter { it != id }).take(30).joinToString(",")).apply()
    fun forgetSession(id: String) =
        sp.edit().putString("groups.recent", recentSessionIds.filter { it != id }.joinToString(",")).apply()

    /** The name you go by in a group ("Sam 2"). */
    fun groupName(sessionId: String): String? = sp.getString("groupName.$sessionId", null)
    fun setGroupName(sessionId: String, name: String) = sp.edit().putString("groupName.$sessionId", name).apply()

    /** Label memory (search remembers what a place is called). */
    var labelMemory: String?
        get() = sp.getString("search.labels", null)
        set(v) = sp.edit().putString("search.labels", v).apply()

    /** Tonight's pick for the widget. */
    var tonightsPick: Place?
        get() = sp.getString("widget.pick", null)?.let { runCatching { placeFrom(JSONObject(it)) }.getOrNull() }
        set(v) = sp.edit().apply { if (v == null) remove("widget.pick") else putString("widget.pick", placeJson(v).toString()) }.apply()

    /** "Not tonight" places (left out of spins for 6 hours). id → millis. */
    var skippedForNow: Map<String, Long>
        get() = sp.getString("spin.skipped", null)?.let { s -> runCatching {
            val o = JSONObject(s); o.keys().asSequence().associateWith { o.getLong(it) } }.getOrNull() } ?: emptyMap()
        set(v) = sp.edit().putString("spin.skipped", JSONObject(v).toString()).apply()

    /** Countdown notifications already shown ("allHere" de-dupe and similar). */
    fun once(key: String): Boolean {
        if (sp.getBoolean("once.$key", false)) return false
        sp.edit().putBoolean("once.$key", true).apply()
        return true
    }

    val cuisinesRaw = string("cuisines", "")
    val cuisines: Set<CuisineFilter> get() = cuisinesRaw.value.orEmpty().split(',').mapNotNull { CuisineFilter.fromId(it) }.toSet()

    companion object {
        fun placeJson(p: Place): JSONObject = JSONObject().put("id", p.id).put("name", p.name).put("category", p.category)
            .put("latitude", p.latitude).put("longitude", p.longitude).put("distanceMeters", p.distanceMeters)
            .putOpt("phoneNumber", p.phoneNumber).putOpt("websiteUrl", p.websiteUrl).putOpt("address", p.address)

        fun placeFrom(o: JSONObject): Place = Place(
            o.getString("name"), o.optString("category", "Restaurant"), o.getDouble("latitude"), o.getDouble("longitude"),
            o.optDouble("distanceMeters", 0.0), o.optString("phoneNumber").ifEmpty { null },
            o.optString("websiteUrl").ifEmpty { null }, o.optString("address").ifEmpty { null }, o.getString("id"),
        )

        fun placesJson(list: List<Place>) = JSONArray(list.map(::placeJson))
        fun placesFrom(a: JSONArray) = (0 until a.length()).map { placeFrom(a.getJSONObject(it)) }

        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs = instance ?: synchronized(this) { instance ?: Prefs(context.applicationContext).also { instance = it } }
    }
}

/** One saved setting as a StateFlow. */
class Pref<V>(val key: String, initial: V, private val save: (V) -> Unit) {
    private val flow = MutableStateFlow(initial)
    val state: StateFlow<V> get() = flow
    var value: V
        get() = flow.value
        set(v) { if (v != flow.value) { flow.value = v; save(v) } }
}
