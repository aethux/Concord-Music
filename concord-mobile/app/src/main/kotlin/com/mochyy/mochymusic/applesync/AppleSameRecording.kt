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
            if (candidate.song.id == row.id) return@any false
            if (!candidate.song.title.equals(row.title, ignoreCase = true)) return@any false
            val lengths = row.duration <= 0 || candidate.song.duration <= 0 ||
                abs(row.duration - candidate.song.duration) <= 3
            lengths && overlap(artists, names(candidate))
        }
    }

    private fun names(song: Song): Set<String> =
        song.artists.map { it.name.trim().lowercase() }.filter { it.isNotBlank() }.toSet()

    private fun overlap(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return true
        return a.any { left -> b.any { right -> left == right || left.contains(right) || right.contains(left) } }
    }
}
