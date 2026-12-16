package com.chipmullins.tablewhere.core

import java.time.Duration
import java.time.Instant

/**
 * Which of your group plans Discover shows at the top, and what it says.
 * Same rules as Swift `PlanSpotlight`.
 *
 * A plan shows while it needs you or is about to happen: a vote or spin
 * that's still open (for up to 3 days after it started), or anything with a
 * meet time in the next 2 days (until 2 hours after it starts). The soonest
 * one wins; the rest are counted ("+1 more").
 */
object PlanSpotlight {
    val LOOK_AHEAD: Duration = Duration.ofHours(48)
    val GRACE: Duration = Duration.ofHours(2)
    val OPEN_FOR: Duration = Duration.ofDays(3)

    /** What the card's main button does. */
    enum class Action { VOTE, ADD_PICK, DIRECTIONS, OPEN }

    data class Pick(val session: GroupSession, val others: Int)

    /** Whether this plan belongs on Discover right now. */
    fun isRelevant(s: GroupSession, now: Instant = Instant.now()): Boolean {
        s.meetTime?.let { meet ->
            return now.isBefore(meet.plus(GRACE)) && !meet.isAfter(now.plus(LOOK_AHEAD))
        }
        // No time: only while it's still waiting on people.
        if (!s.acceptsChanges(now) || s.winner != null) return false
        if (s.mode != GroupMode.VOTE && s.mode != GroupMode.SPIN) return false
        return now.isBefore(s.createdAt.plus(OPEN_FOR))
    }

    /** Its meet time, or (no time yet) when it stops showing. */
    private fun sortDate(s: GroupSession): Instant = s.meetTime ?: s.createdAt.plus(OPEN_FOR)

    /** The plan to show, and how many others are also coming up. */
    fun pick(sessions: List<GroupSession>, now: Instant = Instant.now()): Pick? {
        val relevant = sessions.filter { isRelevant(it, now) }.sortedBy(::sortDate)
        val first = relevant.firstOrNull() ?: return null
        return Pick(first, relevant.size - 1)
    }

    /** The main button for this person. */
    fun action(s: GroupSession, userId: String, hasVoted: Boolean, now: Instant = Instant.now()): Action {
        s.winner?.let { if (it.latitude != 0.0 || it.longitude != 0.0) return Action.DIRECTIONS }
        if (!s.acceptsChanges(now) || s.winner != null) return Action.OPEN
        return when (s.mode) {
            GroupMode.VOTE -> if (hasVoted) Action.OPEN else Action.VOTE
            GroupMode.SPIN -> if (s.pickOf(userId) == null && !s.isSurprise) Action.ADD_PICK else Action.OPEN
            else -> Action.OPEN
        }
    }
}
