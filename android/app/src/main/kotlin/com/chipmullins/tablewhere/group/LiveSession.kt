package com.chipmullins.tablewhere.group

import com.chipmullins.tablewhere.core.ArrivalBoard
import com.chipmullins.tablewhere.core.GroupEta
import com.chipmullins.tablewhere.core.GroupMember
import com.chipmullins.tablewhere.core.GroupRsvp
import com.chipmullins.tablewhere.core.GroupSession
import com.chipmullins.tablewhere.core.GroupVote
import com.chipmullins.tablewhere.core.MeetTimes
import com.chipmullins.tablewhere.core.RsvpCount
import com.chipmullins.tablewhere.core.Tally
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One plan, live: the session and its members, votes, RSVPs and ETAs (LiveSession.swift). */
class LiveSession(val sessionId: String) {
    data class State(
        val session: GroupSession? = null,
        val votes: List<GroupVote> = emptyList(),
        val members: List<GroupMember> = emptyList(),
        val rsvps: List<GroupRsvp> = emptyList(),
        val etas: List<GroupEta> = emptyList(),
        val isLoaded: Boolean = false,
        val isGone: Boolean = false,
        val error: String? = null,
    ) {
        private val me: String? get() = GroupService.currentUserId
        val tally: Tally get() = Tally(session?.options ?: emptyList(), votes)
        val ruledOutIds: Set<String> get() = session?.ruledOutIds(members) ?: emptySet()
        fun ruledOutReason(id: String): String? =
            if (id in ruledOutIds && session?.filteredOutIds?.contains(id) == true) "Doesn’t fit the group’s filters" else null
        val everythingRuledOut: Boolean get() = session?.everythingRuledOut(members) ?: false
        val waitingOnPicks: List<GroupMember> get() = session?.waitingOnPicks(members) ?: emptyList()
        val headcount: Int? get() = session?.headcount(members.size)
        val notJoinedYet: Int get() = session?.notJoinedYet(members.size) ?: 0
        val picksIn: Int get() = session?.let { s -> members.count { s.pickOf(it.id) != null } } ?: 0
        val votedCount: Int get() = votes.map { it.voterId }.toSet().size
        val waitingNames: List<String> get() {
            val voted = votes.map { it.voterId }.toSet()
            return members.filter { it.id !in voted }.map { if (it.id == me) "you" else it.name }
        }
        val rsvpCount: RsvpCount get() = RsvpCount(rsvps, session?.createdBy, session?.createdByName)
        val noRsvpYet: List<String> get() {
            val s = session ?: return emptyList()
            if (!s.hasRsvp) return emptyList()
            val answered = rsvps.map { it.userId }.toSet()
            return members.filter { !s.isOwnedBy(it.id) && it.id !in answered }.map { it.name }
        }
        val myRsvp: GroupRsvp? get() = rsvps.firstOrNull { it.userId == me }
        val isOwner: Boolean get() = me != null && session?.isOwnedBy(me!!) == true
        val myEta: GroupEta? get() = etas.firstOrNull { it.userId == me }
        val myVote: String? get() = votes.firstOrNull { it.voterId == me }?.optionId
        val isMember: Boolean get() = members.any { it.id == me }
        private val declined: Set<String> get() = rsvps.filter { !it.going }.map { it.userId }.toSet()
        val comingMembers: List<GroupMember> get() = members.filter { it.id !in declined }
        val expectedAtTable: Int get() = comingMembers.size
        val arrivedCount: Int get() = etas.count { it.status == GroupEta.Status.ARRIVED && it.userId !in declined }
        val arrivalLine: String? get() =
            if (etas.isEmpty()) null else ArrivalBoard.line(etas, comingMembers, me) { MeetTimes.time(it) }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val listeners = mutableListOf<ListenerRegistration>()

    suspend fun start() {
        if (listeners.isNotEmpty()) return
        try { GroupService.ensureSignedIn() } catch (e: Exception) {
            _state.update { it.copy(error = GroupService.message(e), isLoaded = true) }; return
        }
        val ref = GroupService.sessionRef(sessionId)
        listeners += ref.addSnapshotListener { snap, err ->
            when {
                err != null -> _state.update { it.copy(error = GroupService.message(err), isLoaded = true) }
                snap == null || !snap.exists() -> _state.update { it.copy(isGone = true, session = null, isLoaded = true) }
                else -> _state.update { it.copy(session = sessionFrom(snap), isLoaded = true, error = null) }
            }
        }
        listeners += ref.collection("votes").addSnapshotListener { s, _ -> s?.let { q -> _state.update { it.copy(votes = q.documents.map(::voteFrom)) } } }
        listeners += ref.collection("rsvps").addSnapshotListener { s, _ -> s?.let { q -> _state.update { it.copy(rsvps = q.documents.map(::rsvpFrom)) } } }
        listeners += ref.collection("eta").addSnapshotListener { s, _ -> s?.let { q -> _state.update { it.copy(etas = q.documents.map(::etaFrom)) } } }
        listeners += ref.collection("members").addSnapshotListener { s, _ ->
            s?.let { q -> _state.update { it.copy(members = q.documents.map(::memberFrom).sortedBy { m -> m.joinedAt }) } }
        }
    }

    fun stop() { listeners.forEach { it.remove() }; listeners.clear() }

    suspend fun retry() { stop(); _state.value = State(); start() }
}
