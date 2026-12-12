// Concord: new — the library's artists keyed by Apple's own ids, the way Cider keeps them.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ArtistEntity

/**
 * Writes `/v1/me/library/artists` into the `artist` table and re-keys what was already there.
 *
 * Until this, an artist row was invented from a song's `artistName` with a generated `LA…` id.
 * Apple's list is keyed by `r.…`, and that is the only id its `?include=catalog` read accepts, so
 * each row is matched by name: the links move to Apple's id, the old row is dropped, and a
 * bookmark, a chosen picture and the local flag come with it. Idempotent — a second run over the
 * same list changes nothing.
 *
 * A YouTube channel row is left alone on purpose: its songs play through that channel, and folding
 * it into Apple's id would take them with it. Mochy keeps one artist row per name, so no Apple twin
 * is inserted beside it; `ArtistRoute` still finds the catalogue artist by name for those rows.
 */
object AppleLibraryArtists {

    data class Result(val artists: Int, val rekeyed: Int)

    fun run(
        database: MusicDatabase,
        remote: List<RemoteLibraryArtist>,
        /** catalogue id -> inFavorites, read in bulk: the library list itself doesn't answer it */
        favorites: Map<String, Boolean> = emptyMap(),
    ): Result {
        var written = 0
        var rekeyed = 0
        database.transaction {
            remote.forEach { artist ->
                if (artist.id.isBlank() || artist.name.isBlank()) return@forEach
                val favourite = artist.catalogId?.let { favorites[it] } ?: artist.inFavorites
                val existing = database.artistByName(artist.name)
                when {
                    existing == null -> {
                        database.insert(
                            ArtistEntity(
                                id = artist.id,
                                name = artist.name,
                                thumbnailUrl = artist.artworkUrl,
                                // Concord: the heart is known from this read now, not only after
                                // the artist's page has been opened (#7)
                                bookmarkedAt = if (favourite == true) java.time.LocalDateTime.now() else null,
                            ),
                        )
                        written++
                    }

                    existing.id == artist.id -> {
                        // the list is the only place an Apple artist can pick up a picture, and the
                        // only one that can carry its favourite without opening the page
                        val patched = existing.copy(
                            thumbnailUrl = existing.thumbnailUrl ?: artist.artworkUrl,
                            bookmarkedAt = when (favourite) {
                                true -> existing.bookmarkedAt ?: java.time.LocalDateTime.now()
                                false -> null
                                null -> existing.bookmarkedAt
                            },
                        )
                        if (patched != existing) {
                            database.update(patched)
                            written++
                        }
                    }

                    existing.isYouTubeArtist -> Unit

                    // Concord: the row already is the catalogue artist, which is the id Apple's artist
                    // page and picture answer to. Re-keying it onto the library's grouping id would
                    // trade that for nothing, and the artist merge would only move it back.
                    existing.id.all(Char::isDigit) -> Unit

                    else -> {
                        database.rekey(existing, artist, favourite)
                        rekeyed++
                    }
                }
            }
        }
        return Result(remote.size, rekeyed)
    }

    /** One artist row moved from a generated id onto Apple's, links included. */
    private fun MusicDatabase.rekey(
        existing: ArtistEntity,
        artist: RemoteLibraryArtist,
        favourite: Boolean?,
    ) {
        insert(
            existing.copy(
                id = artist.id,
                name = artist.name,
                thumbnailUrl = existing.thumbnailUrl ?: artist.artworkUrl,
                bookmarkedAt = existing.bookmarkedAt
                    ?: if (favourite == true) java.time.LocalDateTime.now() else null,
            ),
        )
        // move what can move, then drop the leftovers a primary-key clash held back
        moveSongArtistLinks(from = existing.id, to = artist.id)
        deleteSongArtistLinks(existing.id)
        moveAlbumArtistLinks(from = existing.id, to = artist.id)
        deleteAlbumArtistLinks(existing.id)
        speedDialDao.moveArtistPin(from = existing.id, to = artist.id)
        deleteArtistRow(existing.id)
    }
}
