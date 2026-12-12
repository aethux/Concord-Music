// AppleSearch.kt

package com.mochyy.mochymusic.ui.screens.library

import java.text.Normalizer

/**
 * Concord: how Apple matches a search, shared by every library list so one query gives the same
 * rows everywhere.
 *
 * A match has to start a word. "her" finds "Her" but not "Katherine"; "week" finds "The Weeknd".
 * Accents and case are ignored ("bjork" finds "Björk"), and every word of the query must start some
 * word of the text, so "week dawn" finds "The Weeknd - Dawn FM" but not either of them alone.
 *
 * This replaces `contains`, which matched anywhere inside a word and put unrelated rows first.
 */
internal object AppleSearch {

    /** True when [query] matches [text] the way Apple's search would. A blank query matches. */
    fun matches(text: String?, query: String): Boolean {
        val wanted = words(query)
        if (wanted.isEmpty()) return true
        val haystack = words(text ?: return false)
        if (haystack.isEmpty()) return false
        return wanted.all { token -> haystack.any { it.startsWith(token) } }
    }

    /** True when [query] matches any of [texts]; for a row whose title and artist both count. */
    fun matchesAny(texts: List<String?>, query: String): Boolean {
        val wanted = words(query)
        if (wanted.isEmpty()) return true
        val haystack = texts.filterNotNull().flatMap(::words)
        if (haystack.isEmpty()) return false
        return wanted.all { token -> haystack.any { it.startsWith(token) } }
    }

    /**
     * How good a match [text] is for [query]: higher first. 0 when it does not match at all.
     *
     * A title that *is* the query beats a title that starts with it, which beats one where the
     * query only starts a later word. That is what puts "Her" above "Here's Your Perfect" — before
     * this, both matched and the library's own order decided, so the wrong one came first.
     */
    fun relevance(text: String?, query: String): Int {
        val wanted = words(query)
        if (wanted.isEmpty()) return 1
        val found = words(text ?: return 0)
        if (found.isEmpty()) return 0
        val q = wanted.joinToString(" ")
        if (!wanted.all { token -> found.any { it.startsWith(token) } }) return 0
        return when {
            found.joinToString(" ") == q -> 100
            found[0] == wanted[0] -> 90
            wanted.size == 1 && found[0].startsWith(wanted[0]) -> 80
            found.any { it == q } -> 70
            else -> 60
        }
    }
}

/** Lowercased, accent-free words: "Björk's" -> ["bjork", "s"]. */
private fun words(text: String): List<String> =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        // the accent marks NFD just split off, so "björk" becomes "bjork"
        .replace(Regex("\\p{Mn}+"), "")
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }