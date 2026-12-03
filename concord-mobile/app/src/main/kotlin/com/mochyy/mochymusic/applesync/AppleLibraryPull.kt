// Concord: copied from Mocha applesync/AppleLibraryPull.kt (apple-sync@c90b8251). Package renamed only.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.applesync.db.AppleLibrarySongEntity
import com.mochyy.mochymusic.applesync.db.ApplePlaylistEntity
import com.mochyy.mochymusic.applesync.db.AppleSyncDao

/**
 * Reads the Apple library — songs, favourites and playlists — into the replica.
 *
 * One direction and no writes to Apple, so it is safe to repeat: both replicas are replaced wholesale
 * rather than merged, and a song removed on Apple disappears here on the next pull instead of
 * lingering as a ghost.
 *
 * Progress goes through [AppleSyncStatus] rather than a callback, because the library list, the
 * settings page and the refresh button all show it and would otherwise each keep their own counter.
 */
class AppleLibraryPull(
    private val dao: AppleSyncDao,
    private val tokens: AppleTokens,
    private val timing: PageTiming? = null,
    /** false for a quiet pass: no UI status, no banner, nothing for a screen to collect */
    private val report: Boolean = true,
) {

    data class Result(
        val songs: Int,
        val playlists: Int,
        val remote: List<RemoteSong>,
        /** catalogue id -> Apple's rating, read here so the import does not read it again */
        val rated: Map<String, Long> = emptyMap(),
        /** the playlist list this pull already read, so the playlist import does not ask again */
        val remotePlaylists: List<RemotePlaylist> = emptyList(),
    )

    suspend fun run(): Result {
        if (report) AppleSyncStatus.start("Reading your Apple Music library…")
        try {
            val pair = tokens.read() ?: throw AppleSyncException("Sign in to Apple Music first.")
            val client = AppleClient(pair)

            var songs = client.librarySongs(
                onPage = { read ->
                    if (report) AppleSyncStatus.update(phase = "Reading your library…", songs = read)
                },
                // the total comes from the first page's meta: without it the page can only spin
                onTotal = { total ->
                    if (report) AppleSyncStatus.update(phase = "Reading your library…", totalSongs = total)
                },
                timing = timing,
            )
            // diagnostic: how many rows actually carried Apple's artist relationship this read
            timber.log.Timber.d(
                "ApplePull: %d songs, %d with artists, %d with more than one",
                songs.size,
                songs.count { it.artists.isNotEmpty() },
                songs.count { it.artists.size > 1 },
            )
            // Concord: number the songs in the order Apple returned them — that is Apple's own
            // library order (newest added first), and the only ordering the endpoint will give us.
            val ordered = songs.mapIndexed { index, song -> song.copy(appleOrder = index) }
            songs = ordered
            if (report) {
                AppleSyncStatus.update(phase = "Reading your favourites…", songs = songs.size, totalSongs = songs.size)
            }

            // favourites are a rating, and they come in one call per hundred songs
            val ratedAt = System.currentTimeMillis()
            val rated = runCatching { client.ratings(songs.mapNotNull { it.catalogId }) }
                .getOrDefault(emptyMap())
            timing?.ratingsMs?.addAndGet(System.currentTimeMillis() - ratedAt)

            val now = System.currentTimeMillis()
            val rows = songs.mapNotNull { song ->
                // Concord: an upload has no catalogue id. Apple's own app addresses it by its library
                // id (`i.…`) and `cider/uploads.md` says the same, so that id is the row's key — the
                // song reaches the library instead of being dropped here.
                val catalogId = song.catalogId ?: song.libraryId
                AppleLibrarySongEntity(
                    catalogId = catalogId,
                    libraryId = song.libraryId,
                    title = song.title,
                    artist = song.artist,
                    album = song.album,
                    durationMs = song.durationMs,
                    isrc = song.isrc,
                    addedAt = null,
                    pulledAt = now,
                    // a favourite is a catalogue rating; an upload cannot be one
                    rated = song.catalogId?.let { rated[it] == 1L } ?: false,
                )
            }
            if (report) {
                AppleSyncStatus.update(
                    phase = "Saving ${rows.size} songs…",
                    songs = rows.size,
                    totalSongs = songs.size,
                )
            }
            val saveAt = System.currentTimeMillis()
            dao.replaceLibrarySongs(rows)
            timing?.saveMs?.addAndGet(System.currentTimeMillis() - saveAt)

            if (report) {
                AppleSyncStatus.update(phase = "Reading your playlists…", songs = rows.size, totalSongs = rows.size)
            }
            var remotePlaylists: List<RemotePlaylist> = emptyList()
            val playlists = client.playlists { read ->
                if (report) {
                    AppleSyncStatus.update(
                        phase = "Reading your playlists…",
                        songs = rows.size,
                        playlists = read,
                        totalSongs = rows.size,
                    )
                }
            }.also { remotePlaylists = it }
            if (report) {
                AppleSyncStatus.update(
                    phase = "Saving ${playlists.size} playlists…",
                    songs = rows.size,
                    playlists = playlists.size,
                    totalSongs = rows.size,
                    totalPlaylists = playlists.size,
                )
            }
            if (playlists.isNotEmpty()) {
                dao.replacePlaylists(
                    playlists.map {
                        ApplePlaylistEntity(
                            remoteId = it.id,
                            name = it.name,
                            trackCount = 0,
                            canEdit = it.canEdit,
                            pulledAt = now,
                        )
                    },
                )
            }

            AppleSyncStatus.setSynced(dao.syncedSongIds().toSet())
            // the songs go back to the caller: the import needs the same list, and reading it twice
            // is what looked like a sync that finished and then started over
            return Result(
                songs = rows.size,
                playlists = playlists.size,
                remote = ordered,
                rated = rated,
                remotePlaylists = remotePlaylists,
            )
        } catch (e: Exception) {
            AppleSyncStatus.fail(e.message ?: "Couldn't reach Apple Music")
            throw e
        }
    }
}
