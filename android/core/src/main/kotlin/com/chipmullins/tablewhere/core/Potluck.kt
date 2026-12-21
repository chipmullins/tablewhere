package com.chipmullins.tablewhere.core

import java.time.Instant

// Potluck (Potluck.swift): the host lists what's needed, friends claim it, and
// guests can bring something of their own when the host allows it. Stored one
// per item at sessions/{id}/items/{itemId}, with the same field names as iOS,
// the web page and the Firestore rules.
//
// Categories: a listed item can have spots ("Desserts × 3"). Each claimed spot
// is its own item with `spotOf` set to the category, named for what that person
// is bringing ("Brownies"), or the category's name with `tbd` before they say.
// The spot count isn't enforced by the rules: two people taking the last spot
// at once makes "4 of 3", which is fine.

/** One dish (or thing) at a potluck: "Mac & cheese", "Ice", "Desserts × 3". */
data class PotluckItem(
    val id: String,
    val name: String,
    /** Who put it on the list (a host, or the guest who brings an extra). */
    val addedBy: String,
    val addedById: String,
    /** Who's bringing it. Null: nobody yet. */
    val claimedBy: String? = null,
    val claimedById: String? = null,
    val claimedAt: Instant? = null,
    val status: Status = Status.NEEDED,
    /** Why a host took it off ("Rob's bringing a cooler"). */
    val reason: String? = null,
    /** A guest's own addition, not on the host's list. */
    val extra: Boolean = false,
    val createdAt: Instant? = null,
    val changedById: String? = null,
    /** A category with this many spots. Null or 1: one dish, one person. */
    val spots: Int? = null,
    /** A claimed spot: the category it's in. */
    val spotOf: String? = null,
    /** A spot whose claimer hasn't said what they're bringing. */
    val tbd: Boolean? = null,
) {
    enum class Status(val raw: String) {
        NEEDED("needed"), NOT_NEEDED("notNeeded"),
        /** Someone suggested it; an organizer adds it to the list or says it isn't needed. */
        SUGGESTED("suggested");
        companion object {
            fun fromRaw(raw: String?): Status = when (raw) {
                "notNeeded" -> NOT_NEEDED
                "suggested" -> SUGGESTED
                else -> NEEDED
            }
        }
    }

    val isClaimed: Boolean get() = claimedById != null
    val isCategory: Boolean get() = spotOf == null && (spots ?: 1) > 1
    val isSpot: Boolean get() = spotOf != null
    val isTbd: Boolean get() = isSpot && tbd == true
    val isNeeded: Boolean get() = status == Status.NEEDED
    val isSuggested: Boolean get() = status == Status.SUGGESTED
    val trimmedReason: String? get() = reason?.trim()?.ifEmpty { null }

    companion object {
        const val MAX_NAME_LENGTH = 60
        const val MAX_REASON_LENGTH = 80
        const val MAX_ITEMS = 60
        const val MAX_SPOTS = 20

        /** A name as it's saved: trimmed, one line, and not too long. */
        fun cleanName(text: String): String = text.replace("\n", " ").trim().take(MAX_NAME_LENGTH)
    }
}

/** The potluck's list, sorted into what the screens show. */
class PotluckBoard(items: List<PotluckItem>) {
    /** Oldest first (the host's order), then by name for ties. */
    val items: List<PotluckItem> = items.sortedWith(
        compareBy<PotluckItem> { it.createdAt ?: Instant.MAX }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    )

    /** The same list with each person's current name (they may have changed it). */
    fun withCurrentNames(names: Map<String, String>): PotluckBoard {
        if (names.isEmpty()) return this
        return PotluckBoard(items.map { item ->
            var out = item
            names[item.addedById]?.takeIf { it.isNotEmpty() }?.let { out = out.copy(addedBy = it) }
            item.claimedById?.let { id -> names[id]?.takeIf { it.isNotEmpty() }?.let { out = out.copy(claimedBy = it) } }
            out
        })
    }

    // Categories

    fun category(spot: PotluckItem): PotluckItem? = spot.spotOf?.let { id -> items.firstOrNull { it.id == id } }

    /** The claimed spots in a category, oldest first. */
    fun spots(category: PotluckItem): List<PotluckItem> = items.filter { it.spotOf == category.id && it.isNeeded }

    /** Spots nobody has taken yet (never below 0, even at "4 of 3"). */
    fun openSpots(category: PotluckItem): Int = maxOf(0, (category.spots ?: 1) - spots(category).size)

    /** What a spot shows: "Brownies", or "Desserts, TBD" before they say. */
    fun label(item: PotluckItem): String = if (!item.isTbd) item.name else "${category(item)?.name ?: item.name}, TBD"

    private fun isLive(spot: PotluckItem): Boolean = spot.isNeeded && (category(spot)?.isNeeded ?: false)

    // Sections

    /** On the list and still needs someone: unclaimed dishes, and categories with an open spot. */
    val stillNeeded: List<PotluckItem>
        get() = items.filter { item ->
            if (!item.isNeeded || item.isSpot) false
            else if (item.isCategory) openSpots(item) > 0 else !item.isClaimed
        }

    /** Claimed, from the list (with spots), then extras. */
    val bringing: List<PotluckItem>
        get() {
            val claimed = items.filter { it.isNeeded && it.isClaimed && !it.isCategory && (!it.isSpot || isLive(it)) }
            return claimed.filter { !it.extra } + claimed.filter { it.extra }
        }

    /** Taken off the list by an organizer. */
    val notNeeded: List<PotluckItem> get() = items.filter { it.status == PotluckItem.Status.NOT_NEEDED && !it.isSpot }

    /** Suggested by someone, waiting for an organizer. */
    val suggested: List<PotluckItem> get() = items.filter { it.isSuggested && !it.isSpot }

    /** "Sam": who suggested something that's on the list now (not an organizer's own item or an extra). */
    fun suggester(item: PotluckItem, organizers: Collection<String>): String? =
        if (item.extra || item.isSpot || item.addedById in organizers) null else item.addedBy.ifEmpty { null }

    /** Your spot's place in its category: (2, 3) for "spot 2 of 3". */
    fun spotPosition(spot: PotluckItem): Pair<Int, Int>? {
        val category = category(spot) ?: return null
        val index = spots(category).indexOfFirst { it.id == spot.id }
        return if (index < 0) null else (index + 1) to (category.spots ?: 1)
    }

    /** The host's list, without extras, spots, or what's not needed anymore. */
    val listed: List<PotluckItem> get() = items.filter { it.isNeeded && !it.extra && !it.isSpot }

    /** How many places the list has: 1 per dish, each spot in a category. */
    val totalCount: Int get() = listed.sumOf { if (it.isCategory) it.spots ?: 1 else 1 }

    /** How many of those someone has taken ("4 of 3" counts as 3). */
    val claimedCount: Int
        get() = listed.sumOf { item ->
            if (item.isCategory) minOf(item.spots ?: 1, spots(item).size) else if (item.isClaimed) 1 else 0
        }

    /** 0..1 for the progress bar (1 when nothing is listed). */
    val progress: Double get() = if (totalCount == 0) 1.0 else claimedCount.toDouble() / totalCount

    /** "5 of 8 claimed", "Everything's claimed", or null with nothing listed. */
    val progressLine: String?
        get() = when {
            totalCount == 0 -> null
            claimedCount == totalCount -> "Everything’s claimed"
            else -> "$claimedCount of $totalCount claimed"
        }

    /** "3 still needed", or null when nothing is. */
    val neededLine: String? get() = (totalCount - claimedCount).let { if (it <= 0) null else "$it still needed" }

    /** What this person is bringing. */
    fun mine(userId: String): List<PotluckItem> = bringing.filter { it.claimedById == userId }

    /** Something with the same name already on the list ("Mac and cheese" matches "Mac & Cheese"). */
    fun duplicate(name: String, excluding: String? = null): PotluckItem? {
        val key = matchKey(name)
        if (key.isEmpty()) return null
        return items.firstOrNull { it.id != excluding && it.isNeeded && !it.isSpot && matchKey(it.name) == key }
    }

    fun suggestions(limit: Int = 8): List<String> {
        val taken = items.filter { !it.isSpot }.map { matchKey(it.name) }.toSet()
        return COMMON_DISHES.filter { matchKey(it) !in taken }.take(limit)
    }

    companion object {
        /** "dessert" for "Desserts", "side" for "Sides", "berry" for "Berries"; null when unsure. */
        fun singular(category: String): String? {
            val word = category.trim().lowercase()
            if (word.contains(' ') || word.length < 4) return null
            return when {
                word.endsWith("ies") -> word.dropLast(3) + "y"
                word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
                else -> null
            }
        }

        /** "That’s a general item. Which dessert are you bringing?" */
        fun claimPrompt(category: String): String =
            singular(category)?.let { "That’s a general item. Which $it are you bringing?" }
                ?: "That’s a general item. What are you bringing for ${category.trim()}?"

        /** Lowercased, "&" read as "and", only letters and digits. */
        fun matchKey(name: String): String =
            name.lowercase().replace("&", " and ").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ")

        val COMMON_DISHES = listOf(
            "Turkey", "Ham", "Mashed potatoes", "Stuffing", "Green bean casserole", "Mac & cheese",
            "Rolls", "Salad", "Cranberry sauce", "A dessert", "Pie", "Drinks", "Ice", "Plates & cups",
        )
    }
}
