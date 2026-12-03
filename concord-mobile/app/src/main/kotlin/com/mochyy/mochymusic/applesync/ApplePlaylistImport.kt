// Concord: copied from Mocha applesync/ApplePlaylistImport.kt (apple-sync@c90b8251). Package renamed,
// plus four changes, each forced by this app (see concord/engine-port.md step 9):
//   1. rows written here carry `source = SongSource.Apple` — Mocha has no such column.
//   2. a written playlist also gets Mochy's own `imported_playlist` row (source apple_music,
//      sessionId null), so the Library's source mark and Re-sync work with no new machinery.
//   3. `browseId` is left null. Mocha stores Apple's playlist id there; in Mochy that column is
//      YouTube's (share links, delete, sync), so Apple's id lives in `imported_playlist.remoteId`
//      and the sidecar's playlist_meta instead.
//   4. `ApplePlaylistPush.seed` is not ported with it (part 7): the durable half, the link's
//      `lastSignature`, is written here; the in-process seed feeds a watcher that does not exist yet.
//
// Apple's playlists as real playlists: a row you can open, play and add to, with its songs, and a
// link row so the guard knows which Apple playlist it belongs to. Re-running is safe - the
// membership is rewritten from Apple's own order each time.
//
// Two things keep a refresh from being expensive. The tracks are read a few playlists at a time
// (twenty-six serial round trips is a minute of latency, not work), and a playlist whose membership
// has not changed is not rewritten: no clear, no re-insert of every row, no link write.

package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.applesync.db.AppleAuditEntity
import com.mochyy.mochymusic.applesync.db.AppleLinkEntity
import com.mochyy.mochymusic.applesync.db.AppleStateEntity
import com.mochyy.mochymusic.applesync.di.AppleSongWritesEntryPoint
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.ImportedPlaylist
import com.mochyy.mochymusic.db.entities.PlaylistEntity
import com.mochyy.mochymusic.db.entities.PlaylistSongMap
import com.mochyy.mochymusic.db.entities.SongArtistMap
import com.mochyy.mochymusic.db.entities.SongEntity
import com.mochyy.mochymusic.db.entities.SongSource
import com.mochyy.mochymusic.importer.ImportSource
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime

object ApplePlaylistImport {

    data class Result(
        val playlists: Int,
        val songs: Int,
        val skipped: Int,
        /** Playlists whose membership had not changed: read from Apple, not written. */
        val unchanged: Int = 0,
        /** Songs that came with a playlist but are not in the library. */
        val outsideTheLibrary: Int = 0,
        /** Playlists whose rows were actually rewritten; "read" and "changed" are not the same. */
        val written: Int = 0,
    )

    /** The local playlist id an Apple playlist is imported as. */
    fun localId(remoteId: String): String = "AM_PL_$remoteId"

    /** Bumped when an import starts meaning something new; the stamp only skips work for a version. */
    private const val IMPORT_VERSION_KEY = "playlist_import_version"
    private const val IMPORT_VERSION = "12"

    /** How many playlists are read at once. Apple's API is latency-bound, not throughput-bound. */
    private const val Reads = 15

    /**
     * Apple sends 1970-01-01T00:00:00Z for a collaborative playlist, and nothing for some others:
     * neither says when the playlist last changed, so neither may skip the tracks read.
     */
    private fun String?.isUnknownStamp(): Boolean = this == null || startsWith("1970-01-01")

    /** Imports every playlist on the account, in Apple's own order. */
    suspend fun run(
        context: Context,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        /** the list the pull already read; null reads it here, which is the old behaviour */
        remotes: List<RemotePlaylist> = emptyList(),
    ): Result {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            AppleSongWritesEntryPoint::class.java,
        )
        val database = entry.database()
        val dao = entry.dao()
        val tokens = entry.tokens()
        val pair = runCatching { tokens.read() }.getOrNull() ?: return Result(0, 0, 0)
        val client = AppleClient(pair)

        val remotes = remotes.ifEmpty { runCatching { client.playlists() }.getOrDefault(emptyList()) }
        // the folder tree: the list just answered each playlist's parent, and the folders read names
        // them. One state row, replaced wholesale, so the library page can expand them in place.
        runCatching {
            val folders = client.playlistFolders()
            dao.saveState(
                com.mochyy.mochymusic.applesync.db.AppleStateEntity(
                    PlaylistFolders.KEY,
                    PlaylistFolders.encode(remotes, folders),
                ),
            )
        }
        var songs = 0
        var skipped = 0
        var unchanged = 0
        var written = 0
        var extra = 0

        // one read for the whole pass: asking per track which songs exist was 742 queries on this
        // account, and every one of them was a round trip in the middle of the import
        val known = runCatching { database.appleSongDao.appleSongIds() }.getOrDefault(emptyList()).toMutableSet()
        // songs a playlist brought in but the library does not hold: they live outside the library
        val outside = runCatching { database.appleSongDao.appleSongsOutsideTheLibrary() }.getOrDefault(emptyList()).toSet()
        // who the account is, for the playlists that are the account's own
        val accountLabel = runCatching { dao.account().first()?.label }.getOrNull()

        // Apple stamps every playlist with a lastModifiedDate. A playlist whose stamp has not moved
        // since the last import has the same songs in the same order, so its tracks are not read at
        // all: a refresh of an unchanged account now asks Apple for nothing per playlist.
        // The catalogue id decides where the tracks are read from, so it is recorded before anything
        // is planned, not during.
        val before = runCatching { dao.playlistMetas() }.getOrDefault(emptyList()).associateBy { it.playlistId }
        // The list already answered this: every row's `relationships.catalog` carries the `pl.…` id
        // and the curator's name, so an account of playlists costs no per-playlist reads at all.
        runCatching {
            val todo = remotes.filter {
                val meta = before[localId(it.id)]
                meta?.ownerChecked != true || meta.catalogId == null
            }
            todo.forEach { remote ->
                PlaylistOwner.record(
                    dao,
                    localId(remote.id),
                    PlaylistCatalogue(ownerName = remote.curator, catalogId = remote.catalogId),
                )
            }
        }
        val metas = runCatching { dao.playlistMetas() }.getOrDefault(emptyList()).associateBy { it.playlistId }
        // A change to what an import *means* has to reach playlists Apple has not touched since, so
        // the stamp only skips work for the version that wrote it.
        val upToDate = runCatching { dao.state(IMPORT_VERSION_KEY) }.getOrNull() == IMPORT_VERSION
        val needsRead = remotes.filter { remote ->
            val meta = metas[localId(remote.id)]
            // A collaborative playlist answers with 1970-01-01T00:00:00Z for lastModifiedDate, so
            // its stamp never moves: an unknown stamp is read every time, or its songs never update.
            !upToDate || meta == null || remote.lastModified.isUnknownStamp() ||
                meta.lastModified != remote.lastModified
        }

        // read the tracks before writing anything: a failure is then still a failure of the read,
        // and the loop below only decides what to write
        var read = 0
        val tracks = HashMap<String, List<RemoteSong>>(needsRead.size)
        // the storefront is one request, and only needed when a catalogue copy has to be read
        val storefront = if (needsRead.any { metas[localId(it.id)]?.catalogId != null }) {
            runCatching { client.storefront() }.getOrNull()
        } else {
            null
        }
        needsRead.chunked(Reads).forEach { chunk ->
            coroutineScope {
                chunk.map { remote ->
                    async {
                        // A followed or editorial playlist's library resource lists only the tracks
                        // that are also in the library, so the catalogue copy is the complete list.
                        val catalogId = metas[localId(remote.id)]?.catalogId
                        val loaded = if (catalogId != null && storefront != null) {
                            runCatching { client.catalogPlaylistTracks(catalogId, storefront) }
                                .getOrNull()
                                ?.takeIf { it.isNotEmpty() }
                        } else {
                            null
                        }
                        remote.id to (loaded ?: runCatching { client.playlistTracks(remote.id) }.getOrNull())
                    }
                }.awaitAll().forEach { (id, loaded) ->
                    if (loaded != null) tracks[id] = loaded
                }
            }
            read += chunk.size
            onProgress(read, needsRead.size)
        }

        remotes.forEach { remote ->
            val playlistId = localId(remote.id)
            // Apple keeps a deleted playlist in its list for a while as a nameless tombstone.
            // Importing that renamed our copy "Untitled playlist" and emptied it; skip it, and
            // leave the local row alone until the person deletes it (or the refresh notices).
            if (remote.name.isBlank()) {
                skipped++
                return@forEach
            }
            // a playlist Apple says has not changed since the last import: no read, no write.
            // An unknown stamp is never treated as "unchanged", or its songs would never update.
            if (remote.id !in tracks && metas[playlistId]?.lastModified == remote.lastModified &&
                !remote.lastModified.isUnknownStamp()
            ) {
                PlaylistOwner.remember(dao, playlistId, remote, accountLabel)
                songs += runCatching { database.playlistSongMaps(playlistId, 0).size }.getOrDefault(0)
                touchImported(database, playlistId, remote)
                unchanged++
                return@forEach
            }
            // a playlist whose read failed keeps what it has: an empty list here would empty it
            val loaded = tracks[remote.id] ?: run {
                skipped++
                return@forEach
            }
            // What Apple says this playlist holds, against what that read produced. A read that
            // stopped early used to look exactly like a playlist that is that short. Two extra
            // requests per read playlist, so they only run when the count actually disagrees: the
            // membership below is read from the same rows either way.
            val localCount = runCatching { database.playlistSongMaps(playlistId, 0).size }.getOrDefault(-1)
            if (localCount != loaded.size) runCatching {
                val libraryTotal = client.playlistTrackTotal(remote.id)
                val catalogTotal = metas[playlistId]?.catalogId?.let { catalog ->
                    storefront?.let { sf -> client.catalogPlaylistTotal(catalog, sf) }
                }
                val said = maxOf(libraryTotal ?: 0, catalogTotal ?: 0)
                if (said > loaded.size || loaded.size <= 3) {
                    val shapes = runCatching { client.probePlaylistShapes(remote.id) }.getOrNull()
                    dao.audit(
                        AppleAuditEntity(
                            at = System.currentTimeMillis(),
                            op = "PLAYLIST_READ",
                            target = remote.id,
                            decision = if (said > loaded.size) "MISMATCH" else "SMALL",
                            reason = remote.name + ": read " + loaded.size + " of " + said +
                                " (library " + libraryTotal + ", catalogue " + catalogTotal + ") " + shapes,
                        ),
                    )
                }
            }
            val chosen = CoverOverrides.get(context, CoverOverrides.Kind.PLAYLIST, playlistId)
            val artwork = chosen ?: AppleCovers.sized(remote.artworkUrl)
                ?: AppleCovers.sized(loaded.firstOrNull()?.artworkUrl)
            // owner is metadata about the playlist resource, so it is remembered even when the
            // membership did not change
            val meta = PlaylistOwner.remember(dao, playlistId, remote, accountLabel)

            // Apple is the source of truth, except for what was added here from another source: a
            // song picked from YouTube has no Apple id, and re-importing must not delete it
            val existing = database.playlistSongMaps(playlistId, 0).sortedBy { it.position }
            val kept = existing.map { it.songId }.filterNot { it.startsWith("AM_") }

            // resolve first: a playlist entry with no song row under it would be a gap in the list,
            // and the row check is a suspend call the transaction below cannot make
            val songsInOrder = mutableListOf<String>()
            val missing = mutableListOf<RemoteSong>()
            for (track in loaded) {
                val catalogId = track.catalogId
                if (catalogId == null) {
                    // an upload: no catalogue id, so there is nothing to fetch it by
                    skipped++
                    continue
                }
                val songId = "AM_$catalogId"
                if (songId !in known) {
                    // A followed Apple playlist holds songs that are not in the library. Dropping
                    // them left the playlist short of what Apple shows, so they come in as songs
                    // that are not in the library (inLibrary stays null) - the playlist is whole,
                    // the library is not inflated.
                    missing += track
                    known += songId
                }
                songsInOrder += songId
            }

            val merged = songsInOrder + kept.filter { it !in songsInOrder }
            val signature = merged.joinToString(",")
            val current = runCatching { database.playlist(playlistId).first() }.getOrNull()?.playlist
            val alreadyRight = current != null &&
                current.name == remote.name &&
                current.isEditable == remote.canEdit &&
                current.remoteSongCount == merged.size &&
                existing.map { it.songId } == merged
            // the artwork is one column, the membership is a thousand rows: a drifted cover must not
            // be allowed to look like a changed playlist and rewrite all of them
            val artworkMoved = current != null && current.thumbnailUrl != artwork

            // nothing about this playlist moved: keep the rows, skip the link write, say so
            if (alreadyRight) {
                if (artworkMoved) {
                    runCatching { database.query { update(current.copy(thumbnailUrl = artwork)) } }
                }
                dao.link(playlistId)?.let { link ->
                    if (link.lastSignature != signature) dao.saveLink(link.copy(lastSignature = signature))
                }
                touchImported(database, playlistId, remote)
                songs += merged.size
                unchanged++
                return@forEach
            }

            if (missing.isNotEmpty()) {
                extra += runCatching { writeMissing(context, database, missing) }.getOrDefault(0)
            }

            runCatching {
                // the row, whether it is new or a re-import: insert is IGNORE, so an existing
                // playlist would keep yesterday's name and never become visible in the sidebar
                val row = PlaylistEntity(
                    id = playlistId,
                    // the playlist is Apple's: its name is theirs to change, not ours
                    name = remote.name,
                    // Concord: null on purpose. browseId is YouTube's id everywhere else in this app
                    // (share link, delete, playlist sync); Apple's id is on the imported_playlist row
                    // below and in the sidecar's playlist_meta, which is what Re-sync reads.
                    browseId = null,
                    createdAt = current?.createdAt ?: LocalDateTime.now(),
                    lastUpdateTime = LocalDateTime.now(),
                    // the app lists only playlists it has in its own sidebar
                    bookmarkedAt = current?.bookmarkedAt ?: LocalDateTime.now(),
                    isEditable = remote.canEdit,
                    remoteSongCount = merged.size,
                    thumbnailUrl = artwork,
                )
                database.transaction {
                    insert(row)
                    update(row)
                    // Concord: Mochy's own record of where this playlist came from. Written in the
                    // same transaction as the rows, so "it is Apple's" and "it is here" cannot disagree.
                    insert(
                        ImportedPlaylist(
                            playlistId = playlistId,
                            source = ImportSource.APPLE_MUSIC.key,
                            sessionId = null,
                            importedAt = LocalDateTime.now(),
                            remoteId = remote.id,
                            lastSyncedAt = LocalDateTime.now(),
                        ),
                    )
                    clearPlaylist(playlistId)
                    merged.forEachIndexed { position, songId ->
                        insert(PlaylistSongMap(playlistId = playlistId, songId = songId, position = position))
                    }
                }
                // linked on the way in: the guard needs the link before anything can be pushed back
                // the signature rides along, so the watcher does not mistake an import for an edit
                dao.saveLink(
                    AppleLinkEntity(
                        playlistId = playlistId,
                        remoteId = remote.id,
                        remoteName = remote.name,
                        lastSignature = signature,
                    ),
                )
                songs += merged.size
                written++
            }
        }

        // The account's own name and picture, onto the rows the account owns. A playlist's owner is
        // in no Apple JSON, so this one read is what makes the creator line real; a playlist the
        // account does not own keeps no name rather than borrowing the account's.
        runCatching {
            val profile = client.socialProfile() ?: return@runCatching
            val avatar = AppleCovers.sized(profile.avatarUrl)
            val syncedAt = LocalDateTime.now()
            remotes.filter { it.canDelete }.forEach { remote ->
                database.updateImportedPlaylistOrigin(
                    playlistId = localId(remote.id),
                    remoteId = remote.id,
                    remoteUrl = null,
                    syncedAt = syncedAt,
                    authorName = profile.name,
                    authorAvatarUrl = avatar,
                    authorUrl = profile.profileUrl,
                )
            }
        }

        // Playlists Apple no longer has: a linked local copy whose remote id is not in this list
        // (a deleted playlist answers as a nameless tombstone) is removed here, so the library never
        // keeps something Apple does not. Guarded by a non-empty read, so a failed list cannot wipe
        // the person's playlists.
        runCatching {
            if (remotes.isEmpty()) return@runCatching
            val present = remotes.filter { it.name.isNotBlank() }.map { localId(it.id) }.toSet()
            val linked = dao.links().first().map { it.playlistId }
            for (playlistId in linked.filterNot { it in present }) {
                database.playlist(playlistId).first()?.let { row ->
                    database.query { delete(row.playlist) }
                }
                dao.unlink(playlistId)
                dao.deletePlaylistMeta(playlistId)
            }
            // a meta row whose local playlist is gone is garbage, whether or not a link survived
            for (meta in dao.playlistMetas()) {
                if (database.playlist(meta.playlistId).first() == null) dao.deletePlaylistMeta(meta.playlistId)
            }
        }

        runCatching { dao.saveState(AppleStateEntity(IMPORT_VERSION_KEY, IMPORT_VERSION)) }
        return Result(
            playlists = remotes.size,
            songs = songs,
            skipped = skipped,
            unchanged = unchanged,
            outsideTheLibrary = extra,
            written = written,
        )
    }

    /**
     * Moves the "last read from Apple" stamp on the imported_playlist row. A no-op on a playlist
     * with no row yet, which is why it is never the only write.
     */
    private suspend fun touchImported(database: MusicDatabase, playlistId: String, remote: RemotePlaylist) {
        runCatching {
            database.updateImportedPlaylistOrigin(
                playlistId = playlistId,
                remoteId = remote.id,
                remoteUrl = null,
                syncedAt = LocalDateTime.now(),
                authorName = null,
                authorAvatarUrl = null,
                authorUrl = null,
            )
        }
    }

    /**
     * Songs a playlist holds that the library does not - a followed Apple playlist is full of them.
     * Written as songs, with `inLibrary` left null: the playlist is whole and the library's own
     * lists, counts and artists do not grow to include music nobody saved.
     */
    private suspend fun writeMissing(
        context: android.content.Context,
        database: MusicDatabase,
        songs: List<RemoteSong>,
    ): Int {
        // split each credit line before the transaction: matching a name on Apple is a network call
        val partsByCredit = HashMap<String, List<ArtistSplitter.Part>>()
        songs.forEach { song ->
            val credit = creditArtistName(song.artist).ifEmpty { "Unknown artist" }
            if (partsByCredit[credit] == null) {
                partsByCredit[credit] = ArtistSplitter.split(context, credit)
            }
        }
        val artistIds = HashMap<String, String>()
        var written = 0
        database.transaction {
            songs.forEach { song ->
                val catalogId = song.catalogId ?: return@forEach
                val songId = "AM_$catalogId"
                val credit = creditArtistName(song.artist).ifEmpty { "Unknown artist" }
                val parts = partsByCredit[credit].orEmpty()
                    .ifEmpty { listOf(ArtistSplitter.Part(credit, null)) }
                insert(
                    SongEntity(
                        id = songId,
                        title = song.title,
                        duration = ((song.durationMs ?: 0L) / 1000L).toInt(),
                        thumbnailUrl = AppleCovers.sized(song.artworkUrl),
                        albumName = song.album,
                        // no albumId: the Albums shelf is the library's albums, and this is not one
                        inLibrary = null,
                        source = SongSource.Apple,
                    ),
                )
                parts.forEachIndexed { position, part ->
                    val key = part.appleId ?: part.name
                    val artistId = artistIds.getOrPut(key) {
                        part.appleId ?: (database.artistByName(part.name)?.id ?: ArtistEntity.generateArtistId())
                    }
                    // insert is IGNORE: an artist that already exists keeps what it has
                    insert(ArtistEntity(id = artistId, name = part.name))
                    insert(SongArtistMap(songId = songId, artistId = artistId, position = position))
                }
                written++
            }
        }
        return written
    }
}
