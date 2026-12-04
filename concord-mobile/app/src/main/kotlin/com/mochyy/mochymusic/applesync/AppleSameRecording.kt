// Concord: new — one recording, more than one catalogue id.
//
// Apple releases the same master as a single and on an EP, with a different catalogue id each time.
// "Already in your library" compared only ids, so adding the other release made a second entry of
// one song. Two rows are the same recording when the title matches, the artists overlap and the
// lengths agree within a couple of seconds.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.db.entities.isInLibrary
import kotlin.math.abs

object AppleSameRecording {

    /** This row's own stamp, or another saved release of the same recording. */
    suspend fun inLibrary(database: MusicDatabase, song: Song?): Boolean {
        if (song == null) return false
        val row = song.song
        if (row.isInLibrary()) return true
        if (row.title.isBlank()) return false
        val candidates = runCatching { database.songsInLibraryTitled(row.title) }.getOrDefault(emptyList())
        if (candidates.isEmpty()) return false
        val artists = names(song)
        return candidates.any { candidate ->
            candidate.song.id != row.id && sameRecording(
                titleA = row.title,
                artistsA = artists,
                durationA = row.duration,
                titleB = candidate.song.title,
                artistsB = names(candidate),
                durationB = candidate.song.duration,
            )
        }
    }

    private fun names(song: Song): Set<String> =
        song.artists.map { it.name.trim().lowercase() }.filter { it.isNotBlank() }.toSet()

    /** The actual decision, kept pure so it can be tested without a database. */
    internal fun sameRecording(
        titleA: String,
        artistsA: Set<String>,
        durationA: Int,
        titleB: String,
        artistsB: Set<String>,
        durationB: Int,
    ): Boolean {
        if (!titleA.equals(titleB, ignoreCase = true)) return false
        val lengths = durationA <= 0 || durationB <= 0 || abs(durationA - durationB) <= 3
        return lengths && overlap(artistsA, artistsB)
    }

    private fun overlap(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return true
        val left = a.map { it.lowercase() }
        val right = b.map { it.lowercase() }
        return left.any { one -> right.any { other -> one == other || one.contains(other) || other.contains(one) } }
    }
}
