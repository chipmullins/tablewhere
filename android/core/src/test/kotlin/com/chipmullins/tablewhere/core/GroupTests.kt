package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private fun option(name: String, category: String = "Restaurant") =
    GroupOption(Place(name, category, 38.0, -84.5, 0.0), addedBy = "Test")

class GroupTests {
    private fun vote(voter: String, option: GroupOption) = GroupVote(voter, voter, option.id)

    @Test fun clearWinner() {
        val a = option("A"); val b = option("B")
        val tally = Tally(listOf(a, b), listOf(vote("1", a), vote("2", a), vote("3", b)))
        assertEquals(2, tally.count(a.id))
        assertEquals(a.id, tally.leader)
        assertFalse(tally.isTie)
        assertEquals(a.id, tally.voteWinner("s1"))
    }

    @Test fun tieBreakIsStableAndPicksALeader() {
        val a = option("A"); val b = option("B"); val c = option("C")
        val tally = Tally(listOf(a, b, c), listOf(vote("1", a), vote("2", b)))
        assertTrue(tally.isTie)
        val first = tally.voteWinner("session-xyz")
        assertNotNull(first)
        assertTrue(first in listOf(a.id, b.id))
        repeat(20) { assertEquals(first, tally.voteWinner("session-xyz")) }
    }

    @Test fun stablePickMatchesSwiftFnv1a() {
        // FNV-1a 64 of "" is the offset basis; % 3 is the same unsigned math as Swift.
        val ids = listOf("a", "b", "c")
        assertEquals(ids[(0xcbf29ce484222325UL % 3UL).toInt()], Tally.stablePick(ids, ""))
    }

    @Test fun votesForRemovedOptionsAreIgnored() {
        val tally = Tally(listOf(option("A")), listOf(GroupVote("1", "1", "missing")))
        assertEquals(0, tally.totalVotes)
        assertNull(tally.voteWinner("s"))
    }

    @Test fun spinWinnerIsAnOption() {
        val options = listOf(option("A"), option("B"), option("C"))
        assertTrue(Tally.spinWinner(options, "abc") in options.map { it.id })
    }

    @Test fun joinCodes() {
        val code = JoinCode.make(Random(3))
        assertEquals(6, code.length)
        assertTrue(code.all { it in JoinCode.ALPHABET })
        assertEquals("K7Q4MZ", JoinCode.normalize("k7q-4mz"))
        assertEquals("K7Q·4MZ", JoinCode.display("K7Q4MZ"))
    }

    @Test fun webLinksRoundTrip() {
        val url = GroupLinks.webUrl("abc123", "forkroad.web.app")
        assertEquals("https://forkroad.web.app/v/abc123", url)
        assertEquals("abc123", GroupLinks.sessionId(url))
        assertNull(GroupLinks.sessionId("https://forkroad.web.app/"))
    }

    @Test fun cuisineSelectionHelpers() {
        assertEquals(listOf(CuisineFilter.ALL), CuisineFilter.ordered(emptySet()))
        assertEquals(listOf(CuisineFilter.MEXICAN, CuisineFilter.BBQ, CuisineFilter.THAI),
            CuisineFilter.ordered(setOf(CuisineFilter.THAI, CuisineFilter.BBQ, CuisineFilter.MEXICAN)))
        assertEquals("all", CuisineFilter.summary(emptySet()))
        assertEquals("Mexican, BBQ", CuisineFilter.summary(setOf(CuisineFilter.BBQ, CuisineFilter.MEXICAN)))
        assertEquals("Mexican, BBQ + 1 more", CuisineFilter.summary(setOf(CuisineFilter.BBQ, CuisineFilter.MEXICAN, CuisineFilter.THAI)))
        assertFalse(CuisineFilter.ALL in CuisineFilter.specific)
    }

    @Test fun dietQueries() {
        assertEquals("Mexican restaurant", DietFilter.NONE.query(CuisineFilter.MEXICAN))
        assertEquals("vegan Mexican restaurant", DietFilter.VEGAN.query(CuisineFilter.MEXICAN))
        assertEquals("gluten free restaurant", DietFilter.GLUTEN_FREE.query(CuisineFilter.ALL))
        assertFalse(DietFilter.NONE in DietFilter.specific)
    }

    @Test fun sessionCopyKeepsOptions() {
        val s = GroupSession("s", "Friday dinner", "K7Q4MZ", "u1", "Chip", mode = GroupMode.VOTE, options = listOf(option("A")))
        val copy = s.copy(note = "x")
        assertEquals(s.id, copy.id)
        assertEquals(s.options, copy.options)
    }

    @Test fun cuisineMatching() {
        assertTrue(CuisineFilter.MEXICAN.matches("Tortilla Coast", "Mexican"))
        assertTrue(CuisineFilter.MEXICAN.matches("Agave & Rye Tacos", "Restaurant"))
        assertTrue(CuisineFilter.MEXICAN.matches("Moe’s Southwest Grill", "Restaurant"))
        assertTrue(CuisineFilter.THAI.matches("Thai Orchid", "Restaurant"))
        assertFalse(CuisineFilter.THAI.matches("Thailand Imports", "Market"))
        assertFalse(CuisineFilter.BBQ.matches("Sora Ramen", "Japanese"))
        assertTrue(CuisineFilter.matches(emptySet(), "Anything", "Restaurant"))
        assertTrue(CuisineFilter.matches(setOf(CuisineFilter.BBQ, CuisineFilter.JAPANESE), "Sora Ramen", "Restaurant"))
    }

    @Test fun noteTrims() {
        val s = GroupSession("s", "Dinner", "ABC123", "u", "Chip", mode = GroupMode.VOTE, options = emptyList())
        assertNull(s.trimmedNote)
        assertEquals("Bring a gift!", s.copy(note = "  Bring a gift!  ").trimmedNote)
        assertNull(s.copy(note = "   ").trimmedNote)
    }
}

class PlanRsvpTests {
    @Test fun headcountCountsGuestsAndCreator() {
        val count = RsvpCount(listOf(GroupRsvp("a", "Amy", true, 2), GroupRsvp("b", "Ben", false, 3)), "host", "Chip")
        assertEquals(2, count.people)
        assertEquals(2, count.guests)
        assertEquals(4, count.total)
        assertEquals(listOf("Ben"), count.notGoing.map { it.name })
        assertEquals("4 coming (2 + 2 guests) · 1 can’t make it", count.summary)
    }

    @Test fun creatorWhoSaysNoIsNotCounted() =
        assertEquals(0, RsvpCount(listOf(GroupRsvp("host", "Chip", false)), "host").total)

    @Test fun guestsAreClampedAndZeroWhenNotGoing() {
        assertEquals(GroupRsvp.MAX_GUESTS, GroupRsvp("a", "A", true, 9).guests)
        assertEquals(0, GroupRsvp("a", "A", false, 2).guests)
    }

    @Test fun planWinnerIsItsPlaceAndNobodyAdds() {
        val place = Place("Label", "Restaurant", 0.0, 0.0, 0.0, id = "p")
        val s = GroupSession("s", "Dinner", "ABC123", "host", "Chip", mode = GroupMode.PLAN, status = GroupStatus.DECIDED,
            options = listOf(GroupOption(place, "Chip")), winnerId = "p")
        assertEquals("p", s.pickWinner(emptyList()))
        assertFalse(s.canAdd("host"))
        assertFalse(s.rsvpOpen())
    }
}

class GroupBlacklistTests {
    private fun session(mode: GroupMode, options: List<GroupOption>) =
        GroupSession("s1", "Dinner", "ABC123", "owner", "Chip", mode = mode, options = options)

    @Test fun hashIsStablePerGroupAndDiffersAcrossGroups() {
        val a = GroupBlacklist.hash("sora|38.0|-84.5", "s1")
        assertEquals(a, GroupBlacklist.hash("sora|38.0|-84.5", "s1"))
        assertNotEquals(a, GroupBlacklist.hash("sora|38.0|-84.5", "s2"))
        assertEquals(16, a.length)
        assertEquals("dcee5aca160de97d", GroupBlacklist.hash("abc", "s1"))
    }

    @Test fun ruledOutPlaceCantWinAVote() {
        val a = option("A"); val b = option("B")
        val s = session(GroupMode.VOTE, listOf(a, b))
        val amy = GroupMember("amy", "Amy", blockedHashes = listOf(GroupBlacklist.hash(a.id, "s1")))
        val ruledOut = s.ruledOutIds(listOf(amy))
        assertEquals(setOf(a.id), ruledOut)
        val votes = listOf(GroupVote("1", "1", a.id), GroupVote("2", "2", a.id), GroupVote("3", "3", b.id))
        assertEquals(b.id, s.pickWinner(votes, ruledOut))
        assertEquals(a.id, s.pickWinner(votes))
    }

    @Test fun spinSkipsRuledOutAndNeverComesUpEmpty() {
        val a = option("A"); val b = option("B")
        val s = session(GroupMode.SPIN, listOf(a, b))
        repeat(5) { assertEquals(b.id, s.pickWinner(emptyList(), setOf(a.id))) }
        assertNotNull(s.pickWinner(emptyList(), setOf(a.id, b.id)))
    }

    @Test fun waitingOnPicks() {
        val s0 = session(GroupMode.SPIN, listOf(option("A")))
        val s = s0.copy(picksBy = mapOf("owner" to s0.options[0].id))
        val members = listOf(GroupMember("owner", "Chip"), GroupMember("amy", "Amy"))
        assertEquals(listOf("Amy"), s.waitingOnPicks(members).map { it.name })
        assertTrue(session(GroupMode.VOTE, emptyList()).waitingOnPicks(members).isEmpty())
    }

    @Test fun spinningAgainCanLandSomewhereElse() {
        val s = session(GroupMode.SPIN, listOf(option("A"), option("B"), option("C")))
        assertTrue((0 until 60).mapNotNull { s.pickWinner(emptyList()) }.toSet().size > 1)
    }

    @Test fun tiedVoteCanGoEitherWay() {
        val a = option("A"); val b = option("B")
        val s = session(GroupMode.VOTE, listOf(a, b))
        val votes = listOf(GroupVote("1", "1", a.id), GroupVote("2", "2", b.id))
        assertEquals(setOf(a.id, b.id), (0 until 60).mapNotNull { s.pickWinner(votes) }.toSet())
    }

    @Test fun everythingRuledOutMeansNothingIs() {
        val a = option("A"); val b = option("B")
        val s = session(GroupMode.VOTE, listOf(a, b))
        val picky = GroupMember("p", "P", blockedHashes = listOf(GroupBlacklist.hash(a.id, "s1"), GroupBlacklist.hash(b.id, "s1")))
        assertTrue(s.ruledOutIds(listOf(picky)).isEmpty())
        assertTrue(s.everythingRuledOut(listOf(picky)))
    }

    @Test fun leaderIgnoresRuledOutPlaces() {
        val a = option("A"); val b = option("B")
        val s = session(GroupMode.VOTE, listOf(a, b))
        val votes = listOf(GroupVote("1", "1", a.id), GroupVote("2", "2", a.id), GroupVote("3", "3", b.id))
        assertEquals(b.id, s.eligibleLeader(votes, setOf(a.id)))
    }
}

class GroupFiltersTests {
    private fun session(options: List<GroupOption>, filters: GroupFilters?, mode: GroupMode = GroupMode.SPIN) =
        GroupSession("s1", "Dinner", "ABC123", "owner", "Chip", mode = mode, options = options, groupFilters = filters)

    @Test fun rules() {
        val both = GroupFilters(noFastFood = true, noCoffeeSweets = true)
        assertEquals("no fast food", both.rule("McDonald's", "Burgers"))
        assertEquals("no fast food", both.rule("Some Place", "Fast food"))
        assertEquals("no coffee & sweets", both.rule("Starbucks", "Café"))
        assertNull(both.rule("Sora Ramen", "Ramen"))
        assertNull(GroupFilters().rule("McDonald's", "Fast food"))
        assertNull(GroupFilters(noCoffeeSweets = true).rule("McDonald's", "Burgers"))
        assertFalse(GroupFilters().isActive)
        assertEquals("No fast food in this group", GroupFilters(noFastFood = true).summary)
    }

    @Test fun breakingPlacesAreRuledOut() {
        val ramen = option("Sora Ramen"); val mcd = option("McDonald's")
        val s = session(listOf(ramen, mcd), GroupFilters(noFastFood = true))
        assertEquals(setOf(mcd.id), s.filteredOutIds)
        assertEquals(setOf(mcd.id), s.ruledOutIds(emptyList()))
        assertEquals(ramen.id, s.pickWinner(emptyList(), s.ruledOutIds(emptyList())))
    }

    @Test fun everythingBreakingMeansNothingIsRuledOut() {
        val s = session(listOf(option("McDonald's"), option("Wendy's")), GroupFilters(noFastFood = true))
        assertEquals(emptySet<String>(), s.ruledOutIds(emptyList()))
        assertTrue(s.everythingRuledOut(emptyList()))
    }

    @Test fun noFiltersNothingRuledOut() =
        assertEquals(emptySet<String>(), session(listOf(option("Sora Ramen"), option("McDonald's")), null).ruledOutIds(emptyList()))

    @Test fun filterRuleForPicker() {
        val place = Place("Taco Bell", "Mexican", 0.0, 0.0, 0.0)
        assertEquals("no fast food", session(emptyList(), GroupFilters(noFastFood = true)).filterRule(place))
        assertNull(session(emptyList(), GroupFilters(noFastFood = true), GroupMode.PLAN).filterRule(place))
    }

    @Test fun decodesMissingKeysAsOff() =
        assertEquals(GroupFilters(noFastFood = true, noCoffeeSweets = false), GroupFilters.fromMap(mapOf("noFastFood" to true)))
}

class ArrivalBoardTests {
    private val t0 = java.time.Instant.ofEpochSecond(1_778_000_000)
    private val time: (java.time.Instant) -> String = { "${(it.epochSecond - t0.epochSecond) / 60}m" }

    @Test fun line() {
        val etas = listOf(
            GroupEta("a", "Alex Smith", t0.plusSeconds(12 * 60), status = GroupEta.Status.ON_THE_WAY),
            GroupEta("s", "Sam", t0.plusSeconds(5 * 60), status = GroupEta.Status.ON_THE_WAY),
        )
        val members = listOf(GroupMember("s", "Sam"), GroupMember("a", "Alex Smith"), GroupMember("j", "Jo"))
        assertEquals("Sam ~5m · Alex ~12m · Jo hasn’t left", ArrivalBoard.line(etas, members, null, time))
    }

    @Test fun arrivedLateAndYou() {
        val etas = listOf(
            GroupEta("s", "Sam", null, status = GroupEta.Status.LATE, lateNote = "text"),
            GroupEta("a", "Alex", t0, status = GroupEta.Status.ARRIVED),
            GroupEta("me", "Chip", t0.plusSeconds(60), status = GroupEta.Status.LATE, lateMinutes = 15),
        )
        assertEquals("Alex arrived · You ~15 min late · Sam running late",
            ArrivalBoard.line(etas, listOf(GroupMember("me", "Chip")), "me", time))
    }

    @Test fun onlyYouLeft() {
        val etas = listOf(GroupEta("s", "Sam", t0, status = GroupEta.Status.ARRIVED))
        assertEquals("Sam arrived · you haven’t left",
            ArrivalBoard.line(etas, listOf(GroupMember("s", "Sam"), GroupMember("me", "Chip")), "me", time))
    }

    @Test fun nobody() = assertNull(ArrivalBoard.line(emptyList(), emptyList(), null, time))
}
