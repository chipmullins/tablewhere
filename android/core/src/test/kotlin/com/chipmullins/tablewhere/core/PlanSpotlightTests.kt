package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant

/** Same cases as the Swift PlanSpotlightTests. */
class PlanSpotlightTests {
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private val place = Place("Bella Notte", "Italian", 38.0, -84.5, 0.0)

    private fun session(id: String, mode: GroupMode, created: Long = -3600, meet: Long? = null,
                        status: GroupStatus = GroupStatus.OPEN, winner: Boolean = false): GroupSession {
        val option = GroupOption(place, "Chip", "me")
        return GroupSession(id, id, "ABC123", "me", "Chip", createdAt = now.plusSeconds(created), mode = mode,
            status = status, options = listOf(option), winnerId = if (winner) option.id else null,
            meetTime = meet?.let { now.plusSeconds(it) })
    }

    @Test fun relevance() {
        assertTrue(PlanSpotlight.isRelevant(session("vote", GroupMode.VOTE), now))
        assertFalse(PlanSpotlight.isRelevant(session("old", GroupMode.VOTE, created = -4 * 86400), now))
        assertTrue(PlanSpotlight.isRelevant(session("tmrw", GroupMode.PLAN, meet = 86400, winner = true), now))
        assertFalse(PlanSpotlight.isRelevant(session("week", GroupMode.PLAN, meet = 5 * 86400, winner = true), now))
        assertTrue(PlanSpotlight.isRelevant(session("now", GroupMode.PLAN, meet = -3600, winner = true), now))
        assertFalse(PlanSpotlight.isRelevant(session("past", GroupMode.PLAN, meet = -3 * 3600, winner = true), now))
        assertFalse(PlanSpotlight.isRelevant(session("decided", GroupMode.VOTE, status = GroupStatus.DECIDED, winner = true), now))
    }

    @Test fun pickSoonest() {
        val picked = PlanSpotlight.pick(listOf(
            session("vote", GroupMode.VOTE),
            session("tonight", GroupMode.PLAN, meet = 4 * 3600, winner = true),
            session("tomorrow", GroupMode.PLAN, meet = 30 * 3600, winner = true),
            session("week", GroupMode.PLAN, meet = 6 * 86400, winner = true),
        ), now)
        assertEquals("tonight", picked?.session?.id)
        assertEquals(2, picked?.others)
        assertNull(PlanSpotlight.pick(listOf(session("old", GroupMode.VOTE, created = -5 * 86400)), now))
    }

    @Test fun action() {
        assertEquals(PlanSpotlight.Action.VOTE, PlanSpotlight.action(session("v", GroupMode.VOTE), "you", false, now))
        assertEquals(PlanSpotlight.Action.OPEN, PlanSpotlight.action(session("v", GroupMode.VOTE), "you", true, now))
        assertEquals(PlanSpotlight.Action.ADD_PICK, PlanSpotlight.action(session("s", GroupMode.SPIN), "you", false, now))
        assertEquals(PlanSpotlight.Action.OPEN, PlanSpotlight.action(session("s", GroupMode.SPIN), "me", false, now))
        assertEquals(PlanSpotlight.Action.DIRECTIONS, PlanSpotlight.action(session("d", GroupMode.PLAN, meet = 3600, winner = true), "you", false, now))
    }
}
