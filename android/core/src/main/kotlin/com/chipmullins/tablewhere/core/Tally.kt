package com.chipmullins.tablewhere.core

import java.net.URI
import kotlin.random.Random

/**
 * Counts votes and decides a winner. Tie-breaks are deterministic for a given
 * session ID, so every device (and the web page) agrees without a server.
 */
class Tally(options: List<GroupOption>, votes: List<GroupVote>) {
    val counts: Map<String, Int>
    val votersByOption: Map<String, List<String>>
    val totalVotes: Int
    /** Option IDs with the most votes, in the session's option order. */
    val leaders: List<String>

    init {
        val valid = options.map { it.id }.toSet()
        val c = LinkedHashMap<String, Int>()
        val v = LinkedHashMap<String, MutableList<String>>()
        for (vote in votes) {
            if (vote.optionId !in valid) continue
            c[vote.optionId] = (c[vote.optionId] ?: 0) + 1
            v.getOrPut(vote.optionId) { mutableListOf() }.add(vote.voterName)
        }
        counts = c
        votersByOption = v
        totalVotes = c.values.sum()
        val top = c.values.maxOrNull() ?: 0
        leaders = if (top == 0) emptyList() else options.map { it.id }.filter { c[it] == top }
    }

    fun count(optionId: String): Int = counts[optionId] ?: 0
    val isTie: Boolean get() = leaders.size > 1
    val leader: String? get() = if (leaders.size == 1) leaders[0] else null

    /** The leader, or a fair pick among tied leaders. */
    fun voteWinner(sessionId: String): String? =
        if (leaders.isEmpty()) null else stablePick(leaders.sorted(), sessionId)

    companion object {
        fun spinWinner(options: List<GroupOption>, sessionId: String): String? =
            stablePick(options.map { it.id }.sorted(), "$sessionId|spin")

        /** Same input always gives the same pick (FNV-1a 64-bit hash of the seed, unsigned modulo). */
        fun stablePick(ids: List<String>, seed: String): String? {
            if (ids.isEmpty()) return null
            var hash = 0xcbf29ce484222325UL
            for (b in seed.toByteArray(Charsets.UTF_8)) {
                hash = hash xor b.toUByte().toULong()
                hash *= 0x00000100000001B3UL
            }
            return ids[(hash % ids.size.toULong()).toInt()]
        }
    }
}

/** Six-character join codes without look-alike characters (no 0/O, 1/I/L). */
object JoinCode {
    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    fun make(random: Random = Random.Default): String =
        (0 until 6).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** Uppercases and strips spaces/dashes so "k7q-4mz" matches "K7Q4MZ". */
    fun normalize(input: String): String = input.uppercase().filter { it in ALPHABET }

    /** "K7Q4MZ" → "K7Q·4MZ". */
    fun display(code: String): String =
        if (code.length != 6) code else "${code.take(3)}·${code.takeLast(3)}"
}

/** Web vote links: https://<host>/v/<sessionID>. Android App Links open these in the app. */
object GroupLinks {
    fun webUrl(sessionId: String, host: String): String = "https://$host/v/$sessionId"

    fun sessionId(url: String): String? {
        val path = runCatching { URI(url).path }.getOrNull() ?: return null
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.size < 2 || parts[0] != "v" || parts[1].isEmpty()) return null
        return parts[1]
    }
}
