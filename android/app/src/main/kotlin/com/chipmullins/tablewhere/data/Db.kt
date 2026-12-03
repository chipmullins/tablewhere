package com.chipmullins.tablewhere.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.chipmullins.tablewhere.core.Place
import kotlinx.coroutines.flow.Flow
import java.util.UUID

// On-device lists (device-only for v1). Mirrors ForkRoad/Models/PersistentModels.swift.

/** Which list a saved restaurant is on. Raw values match iOS ("favorites", "interested"). */
enum class SavedList(val raw: String, val title: String) {
    FAVORITES("favorites", "Favorites"), INTERESTED("interested", "To try");
    companion object { fun fromRaw(raw: String?) = if (raw == "favorites") FAVORITES else INTERESTED }
}

@Entity(tableName = "saved_places")
data class SavedPlace(
    @PrimaryKey val placeId: String,
    val listRaw: String = SavedList.INTERESTED.raw,
    /** "Lexington, KY", filled in by reverse geocoding after saving. */
    val city: String = "",
    /** Still on the list, but never picked by a spin. */
    val skipInSpins: Boolean = false,
    val note: String = "",
    val name: String = "",
    val category: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val phoneNumber: String? = null,
    val websiteUrl: String? = null,
    val savedAt: Long = System.currentTimeMillis(),
    /** A restaurant you added yourself (not from Apple Maps). */
    val isCustom: Boolean = false,
    val address: String = "",
    /** False for your own place with no address (placed at the area's middle). */
    val hasExactLocation: Boolean = true,
) {
    val list: SavedList get() = SavedList.fromRaw(listRaw)
    /** Can go in a group plan or the widget: everything but your own places with no address. */
    val isShareable: Boolean get() = !isCustom || hasExactLocation

    fun asPlace(centerLat: Double, centerLon: Double): Place = Place(
        name, category, latitude, longitude, Geo.meters(centerLat, centerLon, latitude, longitude),
        phoneNumber, websiteUrl, address.ifEmpty { null }, placeId,
    )

    companion object {
        fun from(place: Place, list: SavedList) = SavedPlace(
            placeId = place.id, listRaw = list.raw, name = place.name, category = place.category,
            latitude = place.latitude, longitude = place.longitude, phoneNumber = place.phoneNumber,
            websiteUrl = place.websiteUrl, address = place.address ?: "",
        )

        /** Your own place. Its ID starts with "custom|" so it never collides with Apple Maps. */
        fun custom(name: String, category: String, list: SavedList, lat: Double, lon: Double, address: String, exact: Boolean) =
            SavedPlace(placeId = "custom|" + UUID.randomUUID().toString().uppercase(), listRaw = list.raw, name = name,
                category = category, latitude = lat, longitude = lon, address = address, hasExactLocation = exact, isCustom = true)
    }
}

/** An area added on Lists ("Nashville, TN") to filter lists there. */
@Entity(tableName = "saved_areas")
data class SavedArea(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val addedAt: Long = System.currentTimeMillis(),
) {
    fun contains(item: SavedPlace): Boolean = Geo.meters(latitude, longitude, item.latitude, item.longitude) <= Metro.RADIUS_METERS
}

@Entity(tableName = "blocked_places")
data class BlockedPlace(@PrimaryKey val placeId: String, val name: String, val blockedAt: Long = System.currentTimeMillis())

@Entity(tableName = "blocked_categories")
data class BlockedCategory(@PrimaryKey val name: String, val blockedAt: Long = System.currentTimeMillis())

@Entity(tableName = "spin_records")
data class SpinRecord(@PrimaryKey(autoGenerate = true) val id: Long = 0, val placeId: String, val spunAt: Long = System.currentTimeMillis())

/** A place you got directions to; later "How was it?". */
@Entity(tableName = "visits")
data class Visit(
    @PrimaryKey val visitId: String = UUID.randomUUID().toString(),
    val placeId: String,
    val name: String,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val phoneNumber: String? = null,
    val websiteUrl: String? = null,
    val address: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val answeredAt: Long? = null,
    /** "loved", "fine", "never", "skipped", or "didntGo". */
    val answer: String = "",
) {
    val place: Place get() = Place(name, category, latitude, longitude, 0.0, phoneNumber, websiteUrl, address, placeId)

    companion object {
        fun from(p: Place) = Visit(placeId = p.id, name = p.name, category = p.category, latitude = p.latitude,
            longitude = p.longitude, phoneNumber = p.phoneNumber, websiteUrl = p.websiteUrl, address = p.address)
    }
}

/** A meal you make at home, for Spin → Eat in. */
@Entity(tableName = "home_recipes")
data class HomeRecipe(
    @PrimaryKey val recipeId: String = UUID.randomUUID().toString().uppercase(),
    val name: String,
    val note: String = "",
    val link: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** The reel spins Places, so a recipe rides along as one ("recipe|" ID). */
    val asSpinItem: Place get() = Place(name, "Home", 0.0, 0.0, 0.0, websiteUrl = link, id = ID_PREFIX + recipeId)

    companion object {
        const val ID_PREFIX = "recipe|"
        fun isRecipe(place: Place) = place.id.startsWith(ID_PREFIX)

        /** "nytimes.com/…" or a bare "allrecipes.com" typed without https://. */
        fun link(text: String): String? {
            val t = text.trim()
            if (t.isEmpty()) return null
            val withScheme = if ("://" in t) t else "https://$t"
            val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https" && scheme != "http") return null
            val host = uri.host ?: return null
            val parts = host.split(".")
            if (parts.size < 2 || parts.any { it.isEmpty() }) return null
            return withScheme
        }
    }
}

@Dao
interface ListsDao {
    @Query("SELECT * FROM saved_places ORDER BY savedAt DESC") fun saved(): Flow<List<SavedPlace>>
    @Query("SELECT * FROM saved_places WHERE placeId = :id LIMIT 1") suspend fun savedById(id: String): SavedPlace?
    @Query("SELECT * FROM saved_places WHERE placeId = :id LIMIT 1") fun savedFlow(id: String): Flow<SavedPlace?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSaved(item: SavedPlace)
    @Delete suspend fun deleteSaved(item: SavedPlace)
    @Query("SELECT * FROM saved_places") suspend fun allSaved(): List<SavedPlace>

    @Query("SELECT * FROM saved_areas ORDER BY addedAt DESC") fun areas(): Flow<List<SavedArea>>
    @Insert suspend fun insertArea(area: SavedArea)
    @Delete suspend fun deleteArea(area: SavedArea)

    @Query("SELECT * FROM blocked_places ORDER BY blockedAt DESC") fun blockedPlaces(): Flow<List<BlockedPlace>>
    @Query("SELECT * FROM blocked_places") suspend fun allBlockedPlaces(): List<BlockedPlace>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertBlocked(item: BlockedPlace)
    @Delete suspend fun deleteBlocked(item: BlockedPlace)

    @Query("SELECT * FROM blocked_categories ORDER BY blockedAt DESC") fun blockedCategories(): Flow<List<BlockedCategory>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertBlockedCategory(item: BlockedCategory)
    @Delete suspend fun deleteBlockedCategory(item: BlockedCategory)

    @Insert suspend fun insertSpin(record: SpinRecord)
    @Query("SELECT DISTINCT placeId FROM spin_records WHERE spunAt >= :since") fun recentSpins(since: Long): Flow<List<String>>
    @Query("DELETE FROM spin_records") suspend fun clearSpins()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertVisit(visit: Visit)
    @Query("SELECT * FROM visits WHERE answeredAt IS NULL ORDER BY startedAt DESC") suspend fun openVisits(): List<Visit>
    @Update suspend fun updateVisit(visit: Visit)

    @Query("SELECT * FROM home_recipes ORDER BY name COLLATE NOCASE") fun recipes(): Flow<List<HomeRecipe>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRecipe(r: HomeRecipe)
    @Delete suspend fun deleteRecipe(r: HomeRecipe)
}

@Database(
    entities = [SavedPlace::class, SavedArea::class, BlockedPlace::class, BlockedCategory::class,
        SpinRecord::class, Visit::class, HomeRecipe::class],
    version = 1,
    exportSchema = true,
)
abstract class TablewhereDb : RoomDatabase() {
    abstract fun lists(): ListsDao

    companion object {
        @Volatile private var instance: TablewhereDb? = null
        fun get(context: Context): TablewhereDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TablewhereDb::class.java, "tablewhere.db")
                .build().also { instance = it }
        }
    }
}
