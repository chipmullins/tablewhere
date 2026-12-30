package com.chipmullins.tablewhere.ui.common

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.data.Prefs
import org.json.JSONArray

// How screens keep their state through a rotation, and while another screen is
// on top (rememberSaveable). Everything is stored as plain text, so state saved
// by an older version of the app can never fail to load: it just starts fresh.

/** One of an enum's values, by name. */
inline fun <reified E : Enum<E>> enumSaver(): Saver<E, String> =
    Saver(save = { it.name }, restore = { name -> enumValues<E>().firstOrNull { it.name == name } })

/** Search results, or null before a search. */
val PlacesSaver: Saver<List<Place>?, String> = Saver(
    save = { list -> list?.let { Prefs.placesJson(it.take(60)).toString() } },
    restore = { runCatching { Prefs.placesFrom(JSONArray(it)) }.getOrNull() },
)

/** The places chosen for a plan. */
val PlaceStateListSaver: Saver<SnapshotStateList<Place>, String> = Saver(
    save = { Prefs.placesJson(it.toList()).toString() },
    restore = { s -> mutableStateListOf<Place>().apply { runCatching { Prefs.placesFrom(JSONArray(s)) }.getOrNull()?.let(::addAll) } },
)

/** A potluck's draft list: each name and how many of it. */
val DraftItemsSaver: Saver<SnapshotStateList<Pair<String, Int>>, Any> = listSaver(
    save = { list -> list.map { "${it.second}|${it.first}" } },
    restore = { saved ->
        mutableStateListOf<Pair<String, Int>>().apply {
            saved.forEach { add(it.substringAfter('|') to (it.substringBefore('|').toIntOrNull() ?: 1)) }
        }
    },
)

