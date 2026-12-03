package com.chipmullins.tablewhere.data

import android.content.Context
import com.chipmullins.tablewhere.core.Place
import com.chipmullins.tablewhere.group.UsageStats
import com.chipmullins.tablewhere.maps.Geocoding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Save, blacklist, and spin-history actions in one place, so every screen
 * behaves the same and duplicates never get stored (ListActions.swift).
 */
class ListActions(private val context: Context) {
    private val dao = TablewhereDb.get(context).lists()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Puts a place on `list`, moves it there, or removes it if it's already there. */
    fun toggle(place: Place, list: SavedList) = scope.launch {
        val existing = dao.savedById(place.id)
        if (existing != null) {
            if (existing.list == list) {
                // Your own places are only removed on purpose (Delete), never by tapping off.
                if (!existing.isCustom) remove(existing)
            } else {
                dao.upsertSaved(existing.copy(listRaw = list.raw, savedAt = System.currentTimeMillis()))
            }
        } else {
            val item = SavedPlace.from(place, list)
            dao.upsertSaved(item)
            fillInCity(item)
        }
        com.chipmullins.tablewhere.widget.WidgetUpdater.refresh(context)
    }

    private suspend fun fillInCity(item: SavedPlace) {
        if (item.city.isNotEmpty()) return
        val city = Geocoding.city(context, item.latitude, item.longitude) ?: return
        dao.savedById(item.placeId)?.let { dao.upsertSaved(it.copy(city = city)) }
    }

    fun setSkippedInSpins(placeId: String, skipped: Boolean) = scope.launch {
        dao.savedById(placeId)?.let { dao.upsertSaved(it.copy(skipInSpins = skipped)) }
    }

    fun setNote(placeId: String, note: String) = scope.launch {
        dao.savedById(placeId)?.let { dao.upsertSaved(it.copy(note = note)) }
    }

    fun move(item: SavedPlace, list: SavedList) = scope.launch {
        dao.upsertSaved(item.copy(listRaw = list.raw, savedAt = System.currentTimeMillis()))
    }

    /** Takes a place off its list (or deletes your own place), with Undo. */
    suspend fun remove(item: SavedPlace) {
        dao.deleteSaved(item)
        UndoCenter.show(if (item.isCustom) "Deleted ${item.name}" else "Removed ${item.name} from ${item.list.title}") {
            if (dao.savedById(item.placeId) == null) dao.upsertSaved(item)
        }
    }

    fun removeLater(item: SavedPlace) = scope.launch { remove(item) }

    fun addCustom(item: SavedPlace) = scope.launch {
        dao.upsertSaved(item)
        fillInCity(item)
        UsageStats.record(context, UsageStats.Stat.CUSTOM_PLACES)
    }

    fun update(item: SavedPlace) = scope.launch { dao.upsertSaved(item) }

    /** Blacklists a place (taking it off Favorites / To try), with Undo. */
    fun block(place: Place, extraUndo: (suspend () -> Unit)? = null) = scope.launch {
        val blocked = BlockedPlace(place.id, place.name)
        dao.insertBlocked(blocked)
        val saved = dao.savedById(place.id)
        if (saved != null) dao.deleteSaved(saved)
        UndoCenter.show("Blacklisted ${place.name}") {
            dao.deleteBlocked(blocked)
            if (saved != null && dao.savedById(saved.placeId) == null) dao.upsertSaved(saved)
            extraUndo?.invoke()
        }
    }

    fun blockCategory(name: String) = scope.launch {
        val item = BlockedCategory(name)
        dao.insertBlockedCategory(item)
        UndoCenter.show("Blacklisted all $name") { dao.deleteBlockedCategory(item) }
    }

    fun unblock(item: BlockedPlace) = scope.launch {
        dao.deleteBlocked(item)
        UndoCenter.show("${item.name} is back") { dao.insertBlocked(item) }
    }

    fun unblock(item: BlockedCategory) = scope.launch {
        dao.deleteBlockedCategory(item)
        UndoCenter.show("${item.name} is back") { dao.insertBlockedCategory(item) }
    }

    fun recordSpin(place: Place) = scope.launch { dao.insertSpin(SpinRecord(placeId = place.id)) }

    fun clearSpinHistory() = scope.launch { dao.clearSpins() }

    fun addArea(name: String, lat: Double, lon: Double) = scope.launch { dao.insertArea(SavedArea(name = name, latitude = lat, longitude = lon)) }
    fun removeArea(area: SavedArea) = scope.launch { dao.deleteArea(area) }

    fun saveRecipe(r: HomeRecipe) = scope.launch { dao.upsertRecipe(r) }
    fun deleteRecipe(r: HomeRecipe) = scope.launch {
        dao.deleteRecipe(r)
        UndoCenter.show("Deleted ${r.name}") { dao.upsertRecipe(r) }
    }

    /** Records a place you got directions to (for "How was it?"). */
    fun recordVisit(place: Place) = scope.launch {
        if (place.id.startsWith("typed|") || HomeRecipe.isRecipe(place)) return@launch
        dao.upsertVisit(Visit.from(place))
    }

    /** Blocked place IDs, for sharing a scrambled blacklist with groups. */
    suspend fun blockedIds(): List<String> = dao.allBlockedPlaces().map { it.placeId }
}
