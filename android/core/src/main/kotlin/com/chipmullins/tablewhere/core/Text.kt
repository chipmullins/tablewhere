package com.chipmullins.tablewhere.core

import java.text.Normalizer

/** Text helpers shared by the food filters (ports of FastFood.normalize and String.folding). */
object Text {
    /** FastFood.normalize: lowercase, "&" → "and", drop apostrophes, other punctuation → spaces. */
    fun normalize(text: String): String {
        val lowered = text.lowercase()
            .replace("&", " and ")
            .replace("’", "")
            .replace("'", "")
        val spaced = buildString(lowered.length) {
            for (c in lowered) append(if (c.isLetterOrDigit()) c else ' ')
        }
        return spaced.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** String.folding(.diacriticInsensitive): "Café" → "Cafe". */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    internal fun startsWithOne(n: String, list: List<String>): Boolean =
        list.any { n == it || n.startsWith("$it ") }

    internal fun hasPhrase(padded: String, list: List<String>): Boolean =
        list.any { padded.contains(" $it ") }
}
