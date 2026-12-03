// Concord: new — one pass that splits combined artist credits already in the library.
//
// Apple keeps some songs under a single library artist ("Alan Walker & Ava Max"). The library
// import relinks the songs it reads, but a song that only arrived with a playlist is not in that
// read, and older rows still hold the combined artist. This walks every song whose only artist is
// a combined name, splits it (with Apple's ids where the catalogue seed already resolved them) and
// rewrites the links. The combined artist is left in the table; it simply has no songs any more, so
// the Artists page stops showing it.
package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.SongArtistMap
import timber.log.Timber

object ArtistSplitRepair {

    suspend fun run(context: Context, database: MusicDatabase): Int {
        val bySong = runCatching { database.songArtistNames().groupBy { it.songId } }
            .getOrDefault(emptyMap())
        if (bySong.isEmpty()) return 0

        val updates = ArrayList<Pair<String, List<Pair<String, String>>>>()

        fun idOf(name: String, appleId: String?): String =
            appleId ?: database.artistByName(name)?.id ?: ArtistEntity.generateArtistId()

        bySong.forEach { (songId, links) ->
            // one artist: a combined credit that has not been split yet
            if (links.size == 1) {
                val only = links.first()
                val parts = ArtistSplitter.split(context, only.name)
                if (parts.size < 2) return@forEach
                val resolved = parts.map { part -> idOf(part.name, part.appleId) to part.name }
                if (resolved.map { it.first } != links.map { it.artistId }) {
                    updates += songId to resolved
                }
                return@forEach
            }

            // split before: a real artist's name can contain the separators ("Simon & Garfunkel").
            // Rebuild the likely whole name and keep it when Apple knows it as one artist.
            val names = links.sortedBy { it.position }.map { it.name }
            val candidates = buildList {
                add(names.joinToString(" & "))
                add(names.joinToString(", "))
                if (names.size >= 3) {
                    add(names.dropLast(1).joinToString(", ") + " & " + names.last())
                }
            }.distinct()
            val whole = candidates.firstNotNullOfOrNull { candidate ->
                ArtistSplitter.whole(context, candidate)
            } ?: return@forEach
            val resolved = listOf(idOf(whole.name, whole.appleId) to whole.name)
            if (resolved.map { it.first } != links.map { it.artistId }) {
                updates += songId to resolved
            }
        }
        if (updates.isEmpty()) return 0

        var written = 0
        updates.chunked(100).forEach { batch ->
            runCatching {
                database.transaction {
                    batch.forEach { (songId, artists) ->
                        database.clearSongArtistLinks(songId)
                        artists.forEachIndexed { position, (id, name) ->
                            database.insert(ArtistEntity(id = id, name = name))
                            database.insert(SongArtistMap(songId = songId, artistId = id, position = position))
                        }
                        written++
                    }
                }
            }.onFailure { Timber.tag("ArtistSplit").w(it, "relinking a batch onto split artists failed") }
        }
        Timber.tag("ArtistSplit").d("split %d songs off combined artists", written)
        return written
    }
}
