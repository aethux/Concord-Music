// Concord: copied from Mocha applesync/AppleSyncFlow.kt (apple-sync@c90b8251). Package renamed, plus
// three changes forced by this app (concord/engine-port.md step 9):
//   1. the whole run is pinned to Dispatchers.IO — AppleImport writes through Mochy's blocking DAO
//      methods and Room refuses those on the main thread, whatever called the flow;
//   2. the animated-covers switch is read here, because the service has no ViewModel to read it for it;
//   3. the last-sync sentence is recorded through the dao the flow already holds, not a second lookup.
//
// The whole refresh in one place: read Apple's library, import it, import the playlists, say what
// happened, and remember when.
//
// It lives here, not in the refresh button, because three callers need the same flow: the button,
// the foreground service that keeps it alive once the app is in the background, and anything that
// wants to report on it afterwards. The button used to assemble the phases itself, which meant the
// service would have had to copy them.

package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.applesync.db.AppleStateEntity
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import com.mochyy.mochymusic.constants.AppleAnimatedCoversKey
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.get
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import timber.log.Timber

object AppleSyncFlow {

    /** What one refresh did, in the numbers the finish line and the notification both quote. */
    data class Summary(
        val songs: Int,
        val added: Int,
        val alreadyThere: Int,
        val albums: Int,
        val playlists: Int,
        val playlistSongs: Int,
        val changedPlaylists: Int,
        val unchangedPlaylists: Int,
        val tookMs: Long,
        val message: String,
    )

    /** Keys in the sidecar's `sync_state`: the footer reads them without asking Apple anything. */
    const val KEY_LAST_SYNC_AT = "last_sync_at"
    const val KEY_LAST_SYNC_SUMMARY = "last_sync_summary"

    /** The last refresh's per-phase wall time, e.g. `library pull=4200ms, playlists=13000ms`. */
    const val KEY_LAST_SYNC_TIMINGS = "last_sync_timings"

    /** When a quiet pass last failed, ms since 1970. A successful run clears it. */
    const val KEY_LAST_SYNC_FAILED = "last_sync_failed"

    /** How many songs are waiting for "match it" or "keep it on YouTube". */
    const val KEY_UNMATCHED = "unmatched_count"

    /**
     * Runs a full refresh. The caller decides where it runs: the button starts it in the service,
     * the service keeps the process alive and reports it in the shade.
     */
    suspend fun run(
        context: Context,
        /** false for a quiet pass: no UI status, no card, no notification half-way state */
        report: Boolean = true,
        onPlaylistProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Summary {
        // one refresh at a time: a quiet worker and the manual service used to pull the same library
        // together, and Apple answers that with 429s and a very slow page
        if (!syncGate.tryLock()) {
            return Summary(0, 0, 0, 0, 0, 0, 0, 0, 0, "A refresh is already running")
        }
        return try {
        withContext(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                ApplePlaylistEntryPoint::class.java,
            )
            val dao = entry.dao()
            val animatedCovers = runCatching { context.dataStore.get(AppleAnimatedCoversKey, true) }
                .getOrDefault(true)

            // Per-phase wall time. "took 29s" says nothing about which of the eight steps spent the
            // seconds, and guessing at it is how the wrong thing gets optimised: logged for logcat,
            // stored in the sidecar so it can be read off the phone without one.
            // two of the reads below run at once, so this is touched from more than one coroutine
            val phases = java.util.concurrent.ConcurrentHashMap<String, Long>()
            suspend fun <T> timed(name: String, block: suspend () -> T): T {
                val at = System.currentTimeMillis()
                val value = block()
                val ms = System.currentTimeMillis() - at
                phases[name] = ms
                Timber.tag("AppleSync").d("%s: %d ms", name, ms)
                return value
            }

            // the songs, and the album rows and motion covers AppleImport queues itself
            if (report) AppleSyncStatus.start("Reading Apple's artists…")
            // Cider reads the library's artists before its songs, so every song links to Apple's
            // own `r.…` row instead of inventing one from a name. A failed read costs the artist
            // ids for this run and nothing else: the import still falls back to the generated ids.
            //
            // Run before the pull, not beside it: overlapping the two was measured on 2026-11-28 and
            // made both slower (artists 2.0 → 6.5 s) for the same 12 s total — past ~15 requests the
            // link, not the app, is the limit.
            val artists = timed("artists read") {
                entry.tokens().read()?.let { pair ->
                    runCatching { AppleClient(pair).libraryArtists() }.getOrDefault(emptyList())
                } ?: emptyList()
            }
            // Concord (#7): the favourite is not on the library list, so read it in bulk from the
            // catalogue artists behind those rows — 50 ids a request, and only for this sync.
            val artistFavorites = timed("artist favourites") {
                val ids = artists.mapNotNull { it.catalogId }
                if (ids.isEmpty()) {
                    emptyMap()
                } else {
                    entry.tokens().read()?.let { pair ->
                        runCatching { AppleClient(pair).artistFavorites(ids) }.getOrDefault(emptyMap())
                    } ?: emptyMap()
                }
            }
            timed("artist rows") {
                runCatching { AppleLibraryArtists.run(entry.database(), artists, artistFavorites) }
                // the same read already carries each library artist's catalogue twin; record the
                // mapping here so opening a library artist never waits on a request or a search
                runCatching {
                    ArtistCatalogIds.remember(
                        context.applicationContext,
                        artists.mapNotNull { artist -> artist.catalogId?.let { artist.id to it } }.toMap(),
                    )
                }
            }

            if (report) AppleSyncStatus.start("Reading Apple's library…")
            val pullTiming = PageTiming()
            val pulled = timed("library pull") {
                AppleLibraryPull(dao, entry.tokens(), timing = pullTiming, report = report).run()
            }
            // the split that decides whether the pull is the network or this phone's parsing
            phases["pull fetch"] = pullTiming.fetchMs.get()
            phases["pull parse"] = pullTiming.parseMs.get()
            phases["pull ratings"] = pullTiming.ratingsMs.get()
            phases["pull save"] = pullTiming.saveMs.get()
            val songs = timed("library import") {
                AppleImport(context.applicationContext, entry.database(), dao, entry.tokens(), animatedCovers)
                    .run(pulled.remote, pulled.rated, report = report)
            }
            // songs that only arrived with a playlist are not in the pull above: split their
            // combined credits too, so the Artists page shows the artists and not "A & B"
            timed("artist split") {
                runCatching { ArtistSplitRepair.run(context.applicationContext, entry.database()) }
            }

            // Apple is the library of record: a song it no longer lists leaves this library on the
            // same refresh. Both id dialects go in: an upload has no catalogue id, and its row here
            // is keyed by the library one (`AM_i.…`), so passing catalogue ids alone marked every
            // upload gone. Nothing is deleted — the row, its history and any downloaded file stay.
            //
            // Before the finish line rather than after: "3 songs left your library" belongs to the
            // songs, and the playlists that follow must not hold it back.
            val left = timed("removals") {
                runCatching {
                    AppleRemoved.prune(
                        dao,
                        entry.database(),
                        pulled.remote.flatMap { listOfNotNull(it.catalogId, it.libraryId) },
                    )
                }.getOrDefault(0)
            }

            // The library is done, so the spinner stops here and the card says what the songs did.
            // The playlists keep going after this line — reading 25 of them and their 1,000 songs is
            // a minute of work (measured 1m 4s) and holding the spinner for it made every refresh
            // look stuck. `phase` stays filled, which is how a screen knows work is still going on
            // behind a finished card; the rows appear as each playlist lands.
            if (report) {
                AppleSyncStatus.finish(describe(songs, null, left, 0, System.currentTimeMillis() - startedAt))
                AppleSyncStatus.update(phase = "Importing playlists…")
            }

            val playlists = timed("playlists") {
                runCatching {
                    // the list was already read by the pull: asking Apple for it twice was a
                    // whole extra round trip on every full refresh
                    ApplePlaylistImport.run(
                        context.applicationContext,
                        onPlaylistProgress,
                        remotes = pulled.remotePlaylists,
                    )
                }
                    // a swallowed failure here is a refresh that silently does no playlists, which
                    // is exactly the shape of the old "silent third phase"
                    .onFailure { Timber.tag("AppleSync").w(it, "playlist import failed") }
                    .getOrNull()
            }
            if (playlists == null) {
                // the sentence already went out with the songs; say the playlist half failed rather
                // than leaving the notification on "Importing playlists…" for ever
                Timber.tag("AppleSync").w("playlists did not import this run")
            }

            // Apple wins a duplicate, so the refresh itself folds any it can find instead of leaving
            // that until someone opens the review screen. Capped, and never fatal to the refresh.
            // Only when there is something to fold: a refresh that added nothing and left no song
            // waiting has nothing for this pass to do, and it is the one phase that searches YouTube.
            val waiting = runCatching { dao.state(KEY_UNMATCHED)?.toIntOrNull() ?: 0 }.getOrDefault(0)
            if (songs.added > 0 || waiting > 0) {
                if (report) AppleSyncStatus.update(phase = "Matching what Apple has…")
                timed("reconcile") { runCatching { AppleReconcile.run(context.applicationContext, limit = 10) } }
            }

            // one act, one artist row, last: the library list, a song's catalogue artist and the
            // older YouTube import each wrote their own, and a playlist item inserted with a name for
            // an id creates one more, so this runs after every writer rather than beside them
            val mergedArtists = timed("artist merge") {
                runCatching { AppleArtistMerge.run(entry.database()) }.getOrNull()?.merged ?: 0
            }

            // after the merge, because merging rows moves links onto a survivor that may carry the
            // old fill-from-songs picture. Artist photos are resolved from Apple's artist page when
            // their card comes on screen; this only clears the ones that were a song cover
            timed("artist covers") {
                runCatching { ArtistCoverRepair.run(entry.database()) }
            }

            // Concord: an album with no songs, then an artist with neither a song nor an album.
            // Rows nothing can show; anything credited on a real album stays.
            timed("library sweep") {
                runCatching { LibrarySweep.run(entry.database()) }
            }

            val tookMs = System.currentTimeMillis() - startedAt
            val message = describe(songs, playlists, left, mergedArtists, tookMs)
            record(dao, message, phases)
            // the card and the notification finish with the same sentence, now with the playlists
            // in it as well
            if (report) {
                AppleSyncStatus.update(phase = "Done")
                AppleSyncStatus.finish(message)
            }

            Summary(
                songs = pulled.remote.size,
                added = songs.added,
                alreadyThere = songs.skipped,
                albums = songs.albums,
                playlists = playlists?.playlists ?: 0,
                playlistSongs = playlists?.songs ?: 0,
                changedPlaylists = (playlists?.playlists ?: 0) - (playlists?.unchanged ?: 0),
                unchangedPlaylists = playlists?.unchanged ?: 0,
                tookMs = tookMs,
                message = message,
            )
        }
        } finally {
            syncGate.unlock()
        }
    }

    /** only one refresh runs at a time, whichever door it came through */
    private val syncGate = kotlinx.coroutines.sync.Mutex()

    /**
     * The line a person reads after a refresh. It says what happened rather than what ran: "nothing
     * new" is a better sentence than "1494 songs imported", and the counts that did not change say
     * so in words, which is what makes it possible to tell a no-op refresh from a stuck one.
     */
    private fun describe(songs: AppleImport.Result, playlists: ApplePlaylistImport.Result?, left: Int, mergedArtists: Int, tookMs: Long): String {
        val parts = mutableListOf<String>()
        if (songs.added > 0) {
            parts += "${songs.added} new ${if (songs.added == 1) "song" else "songs"}"
            parts += "${songs.skipped} already there"
        } else {
            parts += "Nothing new"
            parts += "${songs.skipped} ${if (songs.skipped == 1) "song" else "songs"} already there"
        }
        if (songs.albums > 0) parts += "${songs.albums} albums"
        // the same act under more than one row: said out loud, because an artist page changes shape
        if (mergedArtists > 0) {
            parts += "$mergedArtists duplicate ${if (mergedArtists == 1) "artist" else "artists"} merged"
        }
        // Apple's own removals: said out loud, because rows leaving a library is not a silent event
        if (left > 0) parts += "$left ${if (left == 1) "song" else "songs"} left your library"

        if (playlists != null) {
            val changed = playlists.playlists - playlists.unchanged
            // read and rebuilt the rows is not the same as "the membership changed": a playlist whose
            // stamp is unknown is read every run, and saying "updated" then would be a lie
            val listPart = when {
                playlists.playlists == 0 -> null
                playlists.written == 0 -> "${playlists.playlists} playlists unchanged"
                playlists.written == changed -> "$changed of ${playlists.playlists} playlists updated"
                else -> "$changed of ${playlists.playlists} playlists checked"
            }
            listPart?.let { parts += it }
            if (playlists.songs > 0) parts += "${playlists.songs} playlist songs"
        }

        return parts.joinToString(" · ") + " · took ${took(tookMs)}"
    }

    /** Remember that a quiet pass stopped, so Import & sync can say so after a silent failure. */
    suspend fun recordFailure(context: Context) {
        runCatching {
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                ApplePlaylistEntryPoint::class.java,
            )
            entry.dao().saveState(
                AppleStateEntity(KEY_LAST_SYNC_FAILED, System.currentTimeMillis().toString()),
            )
        }
    }

    private fun took(ms: Long): String = when {
        ms < 60_000 -> "${ms / 1000}s"
        else -> "${ms / 60_000}m ${(ms % 60_000) / 1000}s"
    }

    private suspend fun record(
        dao: com.mochyy.mochymusic.applesync.db.AppleSyncDao,
        message: String,
        phases: Map<String, Long> = emptyMap(),
    ) {
        runCatching {
            dao.saveState(AppleStateEntity(KEY_LAST_SYNC_AT, System.currentTimeMillis().toString()))
            dao.saveState(AppleStateEntity(KEY_LAST_SYNC_SUMMARY, message))
            dao.saveState(AppleStateEntity(KEY_LAST_SYNC_FAILED, "0"))
            // the per-phase numbers, so "why is it slow" is answered by reading a row rather than by
            // guessing which step it is
            if (phases.isNotEmpty()) {
                dao.saveState(
                    AppleStateEntity(
                        KEY_LAST_SYNC_TIMINGS,
                        phases.entries.joinToString(", ") { (name, ms) -> "$name=${ms}ms" },
                    ),
                )
            }
        }
        // the home feed is built from the library this refresh has just rewritten, so a stored copy
        // of it is now the one thing that would be wrong
        runCatching { ApplePageCache.invalidateLibrary(dao) }
    }
}
