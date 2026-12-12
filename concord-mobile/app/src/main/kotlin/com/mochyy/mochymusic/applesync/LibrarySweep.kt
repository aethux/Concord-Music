// LibrarySweep.kt
//
// Concord: rows nothing can show. An album with no songs has no page and no playback; its artist
// credits go with it. Artists left with neither a song nor an album then go too — that is the sweep
// AppleArtistMerge already ends with, run after this one so its list is the real one.
//
// Artists that are only credited on an album with songs are kept: their name is what that album's
// header shows.

package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.db.MusicDatabase

object LibrarySweep {

    data class Result(val albums: Int, val artists: Int)

    fun run(database: MusicDatabase): Result {
        var albums = 0
        var artists = 0
        runCatching {
            database.blockingTransaction {
                val db = openHelper.writableDatabase
                albums = runCatching {
                    db.query("SELECT COUNT(*) FROM album WHERE id NOT IN (SELECT DISTINCT albumId FROM song WHERE albumId IS NOT NULL)")
                        .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                }.getOrDefault(0)
                if (albums > 0) {
                    db.execSQL(
                        "DELETE FROM album_artist_map WHERE albumId IN " +
                            "(SELECT id FROM album WHERE id NOT IN (SELECT DISTINCT albumId FROM song WHERE albumId IS NOT NULL))",
                    )
                    db.execSQL(
                        "DELETE FROM album WHERE id NOT IN (SELECT DISTINCT albumId FROM song WHERE albumId IS NOT NULL)",
                    )
                }
                artists = runCatching {
                    db.query(
                        "SELECT COUNT(*) FROM artist WHERE NOT EXISTS (SELECT 1 FROM song_artist_map m WHERE m.artistId = artist.id) " +
                            "AND NOT EXISTS (SELECT 1 FROM album_artist_map a WHERE a.artistId = artist.id)",
                    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
                }.getOrDefault(0)
                deleteEmptyArtists()
            }
        }.onFailure { timber.log.Timber.w(it, "library sweep failed") }
        return Result(albums, artists)
    }
}
