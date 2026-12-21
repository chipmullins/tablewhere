package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

// Same cases as PotluckTests.swift.
class PotluckTests {
    private fun item(name: String, minute: Long, claimedBy: String? = null,
                     status: PotluckItem.Status = PotluckItem.Status.NEEDED, extra: Boolean = false) = PotluckItem(
        id = name, name = name, addedBy = "Chip", addedById = if (extra) (claimedBy ?: "g") else "host",
        claimedBy = claimedBy, claimedById = claimedBy?.let { "uid-$it" }, status = status, extra = extra,
        createdAt = Instant.ofEpochSecond(minute * 60),
    )

    private val board = PotluckBoard(listOf(
        item("Rolls", 7),
        item("Turkey", 1, claimedBy = "Chip"),
        item("Mac & cheese", 3, claimedBy = "Jess"),
        item("Apple pie", 6),
        item("Ice", 9, claimedBy = "Sam", status = PotluckItem.Status.NOT_NEEDED),
        item("Deviled eggs", 10, claimedBy = "Rob", extra = true),
        item("Drinks", 8),
        item("Mashed potatoes", 4, claimedBy = "Ana"),
    ))

    @Test fun sectionsKeepTheHostsOrder() {
        assertEquals(listOf("Apple pie", "Rolls", "Drinks"), board.stillNeeded.map { it.name })
        assertEquals(listOf("Turkey", "Mac & cheese", "Mashed potatoes", "Deviled eggs"), board.bringing.map { it.name })
        assertEquals(listOf("Ice"), board.notNeeded.map { it.name })
    }

    @Test fun progressCountsTheListOnly() {
        assertEquals(6, board.listed.size)
        assertEquals(3, board.claimedCount)
        assertEquals("3 of 6 claimed", board.progressLine)
        assertEquals("3 still needed", board.neededLine)
        assertEquals(0.5, board.progress, 0.001)
    }

    @Test fun everythingClaimedAndEmpty() {
        val done = PotluckBoard(listOf(item("Turkey", 1, claimedBy = "Chip")))
        assertEquals("Everything’s claimed", done.progressLine)
        assertNull(done.neededLine)
        assertNull(PotluckBoard(emptyList()).progressLine)
        assertEquals(1.0, PotluckBoard(emptyList()).progress, 0.0)
    }

    @Test fun duplicatesIgnoreCaseAndAmpersands() {
        assertEquals("Mac & cheese", board.duplicate("mac and CHEESE")?.name)
        assertEquals("Apple pie", board.duplicate("  Apple Pie ")?.name)
        assertNull(board.duplicate("Pecan pie"))
        assertNull(board.duplicate("Ice"))
        assertNull(board.duplicate("Rolls", excluding = "Rolls"))
    }

    @Test fun mine() {
        assertEquals(listOf("Mac & cheese"), board.mine("uid-Jess").map { it.name })
        assertEquals(listOf("Deviled eggs"), board.mine("uid-Rob").map { it.name })
        assertTrue(board.mine("uid-Sam").isEmpty())
    }

    @Test fun suggestionsSkipWhatsListed() {
        val picks = board.suggestions(20)
        assertFalse("Turkey" in picks)
        assertFalse("Mac & cheese" in picks)
        assertFalse("Ice" in picks)
        assertTrue("Stuffing" in picks)
    }

    @Test fun cleanName() {
        assertEquals("Green bean casserole", PotluckItem.cleanName("  Green bean\ncasserole "))
        assertEquals(PotluckItem.MAX_NAME_LENGTH, PotluckItem.cleanName("a".repeat(100)).length)
    }

    @Test fun potluckSessions() {
        val session = GroupSession(id = "s", title = "Christmas dinner", joinCode = "K7Q4MZ", createdBy = "host",
            createdByName = "Chip", mode = GroupMode.POTLUCK, options = emptyList(), meetTime = Instant.now().plusSeconds(86_400),
            hosts = listOf("sam"), address = "  12 Elm St ", allowsExtras = true)
        assertTrue(session.isPotluck)
        assertTrue(session.isHost("host"))
        assertTrue(session.isHost("sam"))
        assertFalse(session.isHost("jess"))
        assertEquals("12 Elm St", session.trimmedAddress)
        assertTrue(session.takesExtras)
        assertFalse(session.canAdd("jess"))
        assertNull(session.pickWinner(emptyList()))
        assertEquals("Potluck", GroupMode.POTLUCK.defaultTitle)
        assertEquals(GroupMode.POTLUCK, GroupMode.fromRaw("potluck"))
    }

    @Test fun lockedOnceItStarts() {
        val start = Instant.ofEpochSecond(1_000_000)
        val session = GroupSession(id = "s", title = "Potluck", joinCode = "K7Q4MZ", createdBy = "host",
            createdByName = "Chip", mode = GroupMode.POTLUCK, options = emptyList(), meetTime = start)
        assertFalse(session.potluckStarted(start.minusSeconds(60)))
        assertTrue(session.potluckStarted(start))
        assertTrue(session.potluckStarted(start.plusSeconds(3600)))
    }

    @Test fun currentNames() {
        val renamed = board.withCurrentNames(mapOf("uid-Jess" to "Jessica", "host" to "Chip M"))
        val mac = renamed.items.first { it.name == "Mac & cheese" }
        assertEquals("Jessica", mac.claimedBy)
        assertEquals("Chip M", mac.addedBy)
        assertEquals("Sam", renamed.items.first { it.name == "Ice" }.claimedBy)
        assertEquals(board.stillNeeded.map { it.name }, renamed.stillNeeded.map { it.name })
    }

    // Categories

    private fun spot(name: String, of: String, by: String, minute: Long, tbd: Boolean = false) = PotluckItem(
        id = "$of-$by", name = name, addedBy = by, addedById = "uid-$by", claimedBy = by, claimedById = "uid-$by",
        createdAt = Instant.ofEpochSecond(minute * 60), spotOf = of, tbd = if (tbd) true else null,
    )

    private val categories = PotluckBoard(listOf(
        item("Turkey", 1, claimedBy = "Chip"),
        PotluckItem(id = "Desserts", name = "Desserts", addedBy = "Chip", addedById = "host", createdAt = Instant.ofEpochSecond(120), spots = 3),
        PotluckItem(id = "Sides", name = "Sides", addedBy = "Chip", addedById = "host", createdAt = Instant.ofEpochSecond(180), spots = 2),
        spot("Brownies", "Desserts", "Sam", 5),
        spot("Desserts", "Desserts", "Jo", 6, tbd = true),
        spot("Green beans", "Sides", "Ana", 7),
        spot("Rolls", "Sides", "Rob", 8),
        spot("Corn", "Sides", "Lee", 9),
    ))

    @Test fun categoriesStayNeededUntilFull() {
        assertEquals(listOf("Desserts"), categories.stillNeeded.map { it.name })
        assertEquals(1, categories.openSpots(categories.items.first { it.id == "Desserts" }))
        assertEquals(0, categories.openSpots(categories.items.first { it.id == "Sides" }))
        assertEquals(listOf("Green beans", "Rolls", "Corn"), categories.spots(categories.items.first { it.id == "Sides" }).map { it.name })
    }

    @Test fun categoriesCountEachSpot() {
        assertEquals(6, categories.totalCount)
        assertEquals(5, categories.claimedCount)
        assertEquals("5 of 6 claimed", categories.progressLine)
        assertEquals("1 still needed", categories.neededLine)
        assertEquals(listOf("Turkey", "Desserts", "Sides"), categories.listed.map { it.name })
    }

    @Test fun spotsShowWhatTheyBring() {
        assertEquals(listOf("Turkey", "Brownies", "Desserts, TBD", "Green beans", "Rolls", "Corn"),
            categories.bringing.map { categories.label(it) })
        assertEquals(listOf("Desserts-Jo"), categories.mine("uid-Jo").map { it.id })
        assertNull(categories.duplicate("Brownies"))
        assertNotNull(categories.duplicate("desserts"))
    }

    @Test fun removedCategoryDropsItsSpots() {
        val board = PotluckBoard(categories.items.filter { it.id != "Desserts" })
        assertFalse(board.bringing.any { it.spotOf == "Desserts" })
        assertEquals(3, board.totalCount)
    }

    // 1.4: suggestions, the general-item prompt, and your spot number.

    @Test fun suggestionsWaitForAnOrganizer() {
        val ice = PotluckItem(id = "Ice", name = "Ice", addedBy = "Sam", addedById = "uid-Sam",
            status = PotluckItem.Status.SUGGESTED, createdAt = Instant.ofEpochSecond(120))
        val b = PotluckBoard(listOf(item("Turkey", 1), ice, item("Rolls", 3, status = PotluckItem.Status.NOT_NEEDED)))
        assertEquals(listOf("Ice"), b.suggested.map { it.name })
        assertEquals(listOf("Rolls"), b.notNeeded.map { it.name })
        assertFalse(b.stillNeeded.any { it.id == "Ice" })
        assertEquals(1, b.totalCount)
        assertEquals(PotluckItem.Status.SUGGESTED, PotluckItem.Status.fromRaw("suggested"))
        val added = PotluckBoard(b.items.map { if (it.id == "Ice") it.copy(status = PotluckItem.Status.NEEDED) else it })
        assertEquals(listOf("Turkey", "Ice"), added.stillNeeded.map { it.name })
        assertEquals("Sam", added.suggester(added.items.first { it.id == "Ice" }, setOf("host")))
        assertNull(added.suggester(added.items.first { it.id == "Turkey" }, setOf("host")))
    }

    @Test fun generalItemAsksWhichOne() {
        assertEquals("dessert", PotluckBoard.singular("Desserts"))
        assertEquals("side", PotluckBoard.singular(" Sides "))
        assertEquals("berry", PotluckBoard.singular("Berries"))
        assertNull(PotluckBoard.singular("Glass"))
        assertNull(PotluckBoard.singular("Paper goods"))
        assertEquals("That’s a general item. Which side are you bringing?", PotluckBoard.claimPrompt("Sides"))
        assertEquals("That’s a general item. What are you bringing for Paper goods?", PotluckBoard.claimPrompt("Paper goods"))
    }

    @Test fun spotPositionCountsFromOne() {
        assertEquals(2 to 3, categories.spotPosition(categories.items.first { it.id == "Desserts-Jo" }))
        assertNull(categories.spotPosition(categories.items.first { it.id == "Turkey" }))
    }
}
