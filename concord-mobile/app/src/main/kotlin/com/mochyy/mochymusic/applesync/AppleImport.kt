// Concord: copied from Mocha applesync/AppleImport.kt (apple-sync@c90b8251). Package renamed only.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.applesync.db.AppleRematchEntity
import com.mochyy.mochymusic.applesync.db.AppleSyncDao
import com.mochyy.mochymusic.applesync.db.AppleTrackEntity
import com.mochyy.mochymusic.applesync.db.CoverCacheEntity
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.SongArtistMap
import com.mochyy.mochymusic.db.entities.SongEntity
import com.mochyy.mochymusic.db.entities.SongSource
import com.mochyy.mochymusic.importer.account.AccountHttp
import com.mochyy.mochymusic.importer.array
import com.mochyy.mochymusic.importer.idString
import com.mochyy.mochymusic.importer.obj
import com.mochyy.mochymusic.importer.strings
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime

/**
 * Imports the Apple library into Mocha's own song table, so the songs actually appear in the app.
 *
 * This deliberately does not go through the account importer: that one matches every track against
 * YouTube, which is the right answer for a CSV and the wrong one here — these songs have to keep
 * their Apple identity, because every later write is addressed by it.
 *
 * The id is `AM_<catalogueId>`, which makes the import idempotent: running it twice finds the song
 * already present and skips it rather than creating a second copy with a new id.
 *
 * Written to be cheap on the second run, because that is the run that happens every time. Everything
 * it needs to compare against is read once up front (mappings, cover cache, which songs still lack
 * artwork), so a refresh of a library that has not changed writes nothing at all; the per-song
 * queries it used to make - a cover read, a mapping write and a thumbnail update per song - were
 * most of the wall clock.
 */
class AppleImport(
    private val context: android.content.Context,
    private val database: MusicDatabase,
    private val dao: AppleSyncDao,
    private val tokens: AppleTokens,
    // Concord: the person's switch for Apple's motion artwork; false means it is never fetched
    private val animatedCovers: Boolean = true,
) {

    data class Result(val added: Int, val skipped: Int, val liked: Int, val albums: Int = 0)

    /** One row's picture, held back so the whole library's are written in a single transaction. */
    private class ThumbnailWrite(val songId: String, val url: String, val kind: Int) {
        companion object {
            const val MISSING = 0
            const val EXPIRED = 1
            const val UPLOAD = 2
        }
    }

    /** A song that is not in the library yet, resolved as far as the reads allow. */
    private class NewSong(
        val song: SongEntity,
        val artists: List<ArtistEntity>,
        val track: AppleTrackEntity,
        val favourite: Boolean,
    )

    /** Apple's rating is the one that counts: the local heart follows it on every import. */
    private suspend fun applyFavourite(songId: String, favourite: Boolean, currentlyLiked: Boolean) {
        if (currentlyLiked == favourite) return
        runCatching {
            val row = database.getSongById(songId)?.song ?: return@runCatching
            database.query {
                update(
                    row.copy(
                        liked = favourite,
                        likedDate = if (favourite) row.likedDate ?: LocalDateTime.now() else null,
                    ),
                )
            }
        }
    }

    /**
     * Apple hands out one template with {w}x{h} in it rather than a fixed image, so the size is
     * chosen here. 300 is the list thumbnail size the app already uses, and asking for a bigger one
     * only to scale it down is the slowest option available.
     */
    // Concord: 1200, not Mocha's 300. The 300 was the list-thumbnail size Mocha's lists wanted;
    // Concord keeps the same word for playback backgrounds and the player, where 300 is visibly soft.
    // Apple's template serves up to 4000, so this costs nothing but the bytes actually decoded.
    private fun artwork(template: String?): String? =
        template?.replace("{w}", "1200")?.replace("{h}", "1200")

    /**
     * Apple keeps some songs under one combined library artist. Its catalogue copy names the
     * individual artists, and one batched read covers the whole library: seed the splitter with
     * those answers before linking, so per-song work is a cache hit rather than a search per name.
     * Its own function, because `run` is already at the ART compiler's instruction limit.
     */
    private suspend fun seedArtistSplits(songs: List<RemoteSong>) {
        val combinedCredits = songs.mapNotNull { song ->
            val base = song.artists.ifEmpty {
                listOf(
                    RemoteArtist(
                        id = "",
                        name = creditArtistName(song.artist).ifEmpty { "Unknown artist" },
                    ),
                )
            }
            if (base.size == 1 && ArtistSplitter.splitName(base.first().name).size > 1) {
                base.first().name to song.catalogId
            } else {
                null
            }
        }.toMap()

        // the catalogue id behind every library artist: recorded once, so opening an `r.…` artist
        // does not depend on Apple answering `catalog` or on a name search at page-open time
        val knownMappings = ArtistCatalogIds.all(context)
        val unmappedSongIds = songs.mapNotNull { song ->
            val needsMapping = song.artists.any { it.id.startsWith("r.") && it.id !in knownMappings }
            if (needsMapping) song.catalogId else null
        }
        val ids = (combinedCredits.values.filterNotNull() + unmappedSongIds).distinct()
        if (ids.isEmpty()) return

        runCatching {
            tokens.read()?.let { pair ->
                val byId = AppleClient(pair).songArtistsByIds(ids)
                if (combinedCredits.isNotEmpty()) {
                    val seed = HashMap<String, List<ArtistSplitter.Part>>()
                    combinedCredits.forEach { (credit, catalogId) ->
                        val parts = catalogId?.let { byId[it] }.orEmpty()
                        val creditKey = credit.lowercase()
                        val wholePart = parts.firstOrNull { it.name.equals(credit, ignoreCase = true) }
                        when {
                            wholePart != null ->
                                seed[credit] = listOf(ArtistSplitter.Part(credit, wholePart.id))
                            parts.size > 1 && parts.all { creditKey.contains(it.name.lowercase()) } ->
                                seed[credit] = parts.map { ArtistSplitter.Part(it.name, it.id) }
                        }
                    }
                    ArtistSplitter.seed(context, seed)
                }

                val mapping = HashMap<String, String>()
                songs.forEach { song ->
                    val catalogArtists = song.catalogId?.let { byId[it] }.orEmpty()
                    if (catalogArtists.isEmpty()) return@forEach
                    song.artists.filter { it.id.startsWith("r.") }.forEach { libraryArtist ->
                        catalogArtists
                            .firstOrNull { it.name.equals(libraryArtist.name, ignoreCase = true) }
                            ?.let { twin -> mapping[libraryArtist.id] = twin.id }
                    }
                }
                ArtistCatalogIds.remember(context, mapping)
            }
        }
    }

    /** New songs go in in batches: one transaction per song is a commit per song. */
    private val batchSize = 100

    /** [alreadyRead] is what the pull just fetched; without it this would read the library again. */
    suspend fun run(
        alreadyRead: List<RemoteSong>? = null,
        /** What the pull already read. Reading it again here was one more set of requests per refresh. */
        alreadyRated: Map<String, Long>? = null,
        /** false for a quiet pass: the import writes no UI status */
        report: Boolean = true,
    ): Result {
        val pair = tokens.read() ?: throw AppleSyncException("Sign in to Apple Music first.")
        val client = AppleClient(pair)

        val songs = alreadyRead ?: run {
            if (report) AppleSyncStatus.start("Reading your Apple Music library…")
            client.librarySongs(
                onPage = { read ->
                    if (report) AppleSyncStatus.update(phase = "Reading your library…", songs = read)
                },
            )
        }

        if (report) {
            AppleSyncStatus.update(phase = "Reading your favourites…", songs = songs.size, totalSongs = songs.size)
        }
        val rated = alreadyRated
            ?: runCatching { client.ratings(songs.mapNotNull { it.catalogId }) }.getOrDefault(emptyMap())

        // One read each, up front. What this fork already imported is known before the loop, which is
        // also what makes a refresh cheap once the library has been imported once.
        val known = runCatching { database.appleSongDao.appleSongIds().toSet() }.getOrDefault(emptySet())
        val tracks = runCatching { dao.tracks() }.getOrNull()
            ?.associateBy { it.songId }
            .orEmpty()
        val cachedCovers: MutableSet<String> = runCatching { dao.covers() }.getOrNull()
            ?.mapTo(HashSet()) { it.songId }
            ?: HashSet()
        val withoutArtwork = runCatching { database.appleSongDao.appleSongsWithoutArtwork().toSet() }
            .getOrDefault(emptySet())
        // an upload's cover is a signed blobstore URL that lives a day: the read that just happened
        // is what hands over the next one, the way Cider's artwork store takes it from the same
        // payload. Without this the URL written at import is never asked for again and dies
        // silently, leaving the row a blank square.
        val signedArtwork = runCatching { database.appleSongDao.appleSongsWithSignedArtwork().toSet() }
            .getOrDefault(emptySet())
        // rows that came in with a playlist and are not in the library yet: if Apple's library has
        // them now, this import is where they get their place in it
        val outsideLibrary = runCatching { database.appleSongDao.appleSongsOutsideTheLibrary().toSet() }
            .getOrDefault(emptySet())
        val covers = runCatching { dao.coverOverrides() }.getOrNull()
            ?.associate { it.key to it.value }
            .orEmpty()

        // a song a person rematched to another recording is still this Apple song. The manual
        // mapping is its address, so a re-import must find it instead of making a second row for
        // the same catalogue id - that is what "it stays connected to the recording I picked" means.
        val manual = runCatching { dao.rematchRows(AppleRematchEntity.SOURCE_APPLE) }
            .getOrDefault(emptyList())
            .associateBy { it.remoteId }

        // one read, not one per song: the mirror only needs to know what changed
        val likedNow = runCatching { database.likedSongsByNameAsc().first() }
            .getOrDefault(emptyList())
            .map { it.id }
            .toSet()
        // every song's artist links, in one read: a song Apple files under a different artist than
        // the row we wrote last time is relinked below instead of paying a query per song
        val linksBySong = runCatching { database.songArtistLinks().groupBy { it.songId } }
            .getOrDefault(emptyMap())

        // seed the split cache from Apple's catalogue before anything links an artist
        seedArtistSplits(songs)

        var added = 0
        var skipped = 0
        var liked = 0

        val pendingTracks = ArrayList<AppleTrackEntity>(songs.size)
        val pendingCovers = ArrayList<CoverCacheEntity>()
        val pendingThumbnails = ArrayList<ThumbnailWrite>()
        // Apple's genre, written once per song: the Library's Genres tab is built from this column
        val pendingGenres = ArrayList<Pair<String, String>>()
        val newSongs = ArrayList<NewSong>()
        val artistIds = HashMap<String, String>()
        // (song, Apple's artists): applied in one transaction once the loop is done
        val relinks = ArrayList<Pair<String, List<RemoteArtist>>>()

        /**
         * The artists a row gets: Apple's when they belong to the song, its own credit line otherwise
         * (an upload matched to another recording, a compilation bucket, a row Apple names nobody in).
         */
        suspend fun artistsFor(song: RemoteSong): List<RemoteArtist> {
            val base = song.artists.ifEmpty {
                val fallbackName = creditArtistName(song.artist).ifEmpty { "Unknown artist" }
                listOf(
                    RemoteArtist(
                        id = artistIds.getOrPut(fallbackName) {
                            database.artistByName(fallbackName)?.id ?: ArtistEntity.generateArtistId()
                        },
                        name = fallbackName,
                    ),
                )
            }
            // a combined credit Apple kept as one artist ("A & B") becomes the artists it names,
            // each matched on Apple once and remembered in the sidecar (ArtistSplitter)
            if (base.size == 1) {
                val only = base.first()
                val parts = ArtistSplitter.split(context, only.name)
                if (parts.size > 1) {
                    return parts.map { part ->
                        RemoteArtist(
                            id = part.appleId ?: artistIds.getOrPut(part.name) {
                                database.artistByName(part.name)?.id ?: ArtistEntity.generateArtistId()
                            },
                            name = part.name,
                        )
                    }.distinctBy { it.id }
                }
            }
            return base.distinctBy { it.id }
        }

        /**
         * Apple names the artists of every library song. A row written before this read exists
         * carries the combined `artistName` line instead, so it is moved onto Apple's own artists
         * here — the same grouping Apple's and Cider's Artists lists show.
         *
         * Concord: when Apple's linked artists are not this song's (an upload matched to another
         * recording, a compilation bucket), they never reach the row at all and the credit line is
         * the artist — including for rows that already carry the wrong ones.
         */
        suspend fun noteArtists(songId: String, song: RemoteSong) {
            if (song.artists.isEmpty() && song.artist.isBlank()) return
            val wanted = artistsFor(song)
            val current = linksBySong[songId].orEmpty().map { it.artistId }.toSet()
            if (current == wanted.map { it.id }.toSet()) return
            relinks += songId to wanted
        }

        /** Writes the mapping only when one of its fields actually moved. */
        fun noteTrack(songId: String, catalogId: String, song: RemoteSong, state: String) {
            val was = tracks[songId]
            val row = AppleTrackEntity(
                songId = songId,
                catalogId = catalogId,
                libraryId = song.libraryId,
                isrc = song.isrc,
                state = state,
                updatedAt = System.currentTimeMillis(),
                // Concord: this row is written with REPLACE, so a video chosen by hand (or found by
                // the matching pass) has to be carried across or a re-read would drop it
                youtubeId = was?.youtubeId,
                youtubeTitle = was?.youtubeTitle,
            )
            if (was != null && was.catalogId == row.catalogId && was.libraryId == row.libraryId &&
                was.isrc == row.isrc && was.state == row.state
            ) {
                return
            }
            pendingTracks += row
        }

        /** Every song gets a cache row once, or the next import asks Apple for a cover it has seen. */
        fun noteCover(songId: String, artworkUrl: String?) {
            if (songId in cachedCovers) return
            val url = artwork(artworkUrl) ?: return
            pendingCovers += CoverCacheEntity(
                songId = songId,
                staticUrl = url,
                source = AppleCovers.SOURCE_ART,
                fetchedAt = System.currentTimeMillis(),
            )
            cachedCovers += songId
        }

        /**
         * The row's picture, from the read that just happened: a missing one is filled, and one that
         * came from a signed Apple URL is replaced by this read's. Both are the same answer to the
         * same question — a cover must come from the newest library payload — and both leave a
         * permanent `is1-ssl.mzstatic.com` template exactly as it is.
         */
        fun noteArtwork(songId: String, song: RemoteSong) {
            val url = artwork(song.artworkUrl) ?: return
            // an uploaded item's library row carries the uploader's own signed artwork, and that
            // outranks the catalogue template a row picks up from a playlist or an album read
            val uploadArt = url.contains("blobstore", true) || url.contains("X-Amz", true)
            if (songId !in withoutArtwork && songId !in signedArtwork && !uploadArt) return
            // Collected, not written: one update per song is one transaction per song, and a library
            // whose rows all lack artwork spent ninety seconds committing them one at a time.
            pendingThumbnails += ThumbnailWrite(
                songId = songId,
                url = url,
                kind = when {
                    songId in withoutArtwork -> ThumbnailWrite.MISSING
                    songId in signedArtwork -> ThumbnailWrite.EXPIRED
                    else -> ThumbnailWrite.UPLOAD
                },
            )
        }

        songs.forEachIndexed { index, song ->
            // Concord: an upload has no catalogue id. The pull already keyed it on its library id,
            // and this is the only place an Apple row is created, so the same key is used here or
            // the song never reaches the library at all.
            val catalogId = song.catalogId ?: song.libraryId
            if (report && index % 20 == 0) {
                AppleSyncStatus.update(
                    phase = "Importing songs…",
                    songs = index,
                    totalSongs = songs.size,
                )
            }

            val songId = "AM_$catalogId"
            noteCover(songId, song.artworkUrl)
            // Apple is the library of record, so a heart set there comes back here too. This is the
            // half of "like works both ways" the import used to skip: it wrote the flag when a song
            // was first brought in and never looked at it again.
            val favourite = rated[catalogId] == 1L

            // the chosen recording keeps the Apple row's place: its mapping is refreshed at this
            // catalogue id and nothing new is inserted
            manual[catalogId]?.let { mapped ->
                noteTrack(mapped.songId, catalogId, song, AppleTrackEntity.STATE_MANUAL)
                noteArtwork(mapped.songId, song)
                // it came back from Apple: the chosen recording goes back into the library
                runCatching {
                    val row = database.getSongById(mapped.songId)?.song
                    // Concord: a row the person just took out of the library stays out, whatever
                    // this read still says — the read can be older than the delete.
                    if (row != null && row.inLibrary == null && !AppleLocalRemovals.isPending(mapped.songId)) {
                        database.query { update(row.copy(inLibrary = LocalDateTime.now())) }
                    }
                }
                applyFavourite(mapped.songId, favourite, mapped.songId in likedNow)
                skipped++
                return@forEachIndexed
            }

            if (songId in known) {
                // (the row's place in Apple's order is written by writeAppleOrder() below, in one
                // pass for every song — doing it here as well cost a read per song per sync:
                // library import went from ~1.5s to 14s)
                // a song a playlist brought in becomes a library song the moment Apple's library has it
                // Concord: unless the person has just taken it out — see AppleLocalRemovals.
                if (songId in outsideLibrary && !AppleLocalRemovals.isPending(songId)) {
                    runCatching {
                        database.getSongById(songId)?.song?.let { row ->
                            if (row.inLibrary == null) {
                                database.query { update(row.copy(inLibrary = LocalDateTime.now())) }
                            }
                        }
                    }
                }
                // record the mapping as well: without it the song reads as "not on Apple" and keeps
                // its red dot forever, which is exactly backwards
                noteTrack(songId, catalogId, song, AppleTrackEntity.STATE_AUTO)
                skipped++
                // an import from before the covers existed still gets its artwork, and an upload's
                // signed one is renewed instead of being left to expire
                noteArtwork(songId, song)
                applyFavourite(songId, favourite, songId in likedNow)
                noteArtists(songId, song)
                return@forEachIndexed
            }

            // the import writes Apple's artwork only when the person has not chosen one
            val chosenCover = covers[CoverOverrides.key(CoverOverrides.Kind.SONG, songId)]
            // Apple's own artists for this song when they belong to it; its credit line otherwise
            val artists = artistsFor(song).map { artist ->
                ArtistEntity(
                    id = artist.id,
                    name = artist.name,
                    // an Apple artist carries no artwork here, so a picture chosen by hand is all it has
                    thumbnailUrl = covers[CoverOverrides.key(CoverOverrides.Kind.ARTIST, artist.id)],
                )
            }

            newSongs += NewSong(
                song = SongEntity(
                    id = songId,
                    title = song.title,
                    duration = ((song.durationMs ?: 0L) / 1000L).toInt(),
                    thumbnailUrl = chosenCover ?: artwork(song.artworkUrl),
                    albumName = song.album,
                    // the shelf is a query on this column; the album row itself is written
                    // in one pass after the songs, once every song it points at exists
                    albumId = song.albumId?.let(AppleAlbums::id),
                    liked = favourite,
                    likedDate = if (favourite) LocalDateTime.now() else null,
                    // Concord: only a song in Apple's library gets this stamp. It used to be set on
                    // every row the import wrote, playlist-only songs included, which made
                    // "inLibrary" mean "we hold a row" and broke Add to library for those songs.
                    inLibrary = if (song.appleOrder != null) LocalDateTime.now() else null,
                    // its place in Apple's own order: the one thing that can order this library
                    // the way Apple's app does
                    appleOrder = song.appleOrder,
                    // Concord: the one change from Mocha's copy. Its table only ever held YouTube and
                    // local rows; music.db now records which catalogue a row came from, and this is
                    // the only place Apple rows are created.
                    source = SongSource.Apple,
                ),
                artists = artists,
                track = AppleTrackEntity(
                    songId = songId,
                    catalogId = catalogId,
                    libraryId = song.libraryId,
                    isrc = song.isrc,
                    state = AppleTrackEntity.STATE_AUTO,
                    updatedAt = System.currentTimeMillis(),
                ),
                favourite = favourite,
            )
        }

        // A batch that fails is retried a row at a time, so one bad row costs one song and not a
        // hundred - the same outcome the per-song transaction had, without a commit per song.
        newSongs.chunked(batchSize).forEach { batch ->
            val ok = runCatching {
                database.transaction {
                    batch.forEach { new ->
                        insert(new.song)
                        // insert is IGNORE: an artist that already exists keeps whatever picture it has
                        new.artists.forEachIndexed { position, artist ->
                            insert(artist)
                            insert(SongArtistMap(songId = new.song.id, artistId = artist.id, position = position))
                        }
                    }
                }
            }.isSuccess

            val written = if (ok) {
                batch
            } else {
                batch.filter { new ->
                    runCatching {
                        database.transaction {
                            insert(new.song)
                            new.artists.forEachIndexed { position, artist ->
                                insert(artist)
                                insert(SongArtistMap(songId = new.song.id, artistId = artist.id, position = position))
                            }
                        }
                    }.isSuccess
                }
            }

            written.forEach { new ->
                pendingTracks += new.track
                added++
                if (new.favourite) liked++
            }
            skipped += batch.size - written.size
        }

        // the songs already in the library move onto Apple's own artists: batched like the inserts,
        // because one transaction for a 1,400-song library is what ran the debug heap out of memory
        relinks.chunked(batchSize).forEach { batch ->
            runCatching {
                database.transaction {
                    batch.forEach { (songId, artists) ->
                        clearSongArtistLinks(songId)
                        artists.forEachIndexed { position, artist ->
                            insert(ArtistEntity(id = artist.id, name = artist.name))
                            insert(SongArtistMap(songId = songId, artistId = artist.id, position = position))
                        }
                    }
                }
            }.onFailure { timber.log.Timber.e(it, "relinking %d songs onto Apple's artists failed", batch.size) }
        }

        if (pendingThumbnails.isNotEmpty()) {
            runCatching {
                database.withTransaction {
                    pendingThumbnails.forEach { write ->
                        when (write.kind) {
                            ThumbnailWrite.MISSING ->
                                database.appleSongDao.setSongThumbnailIfMissing(write.songId, write.url)
                            ThumbnailWrite.EXPIRED ->
                                database.appleSongDao.setSongThumbnailWhenExpired(write.songId, write.url)
                            ThumbnailWrite.UPLOAD ->
                                database.appleSongDao.setSongThumbnailFromUpload(write.songId, write.url)
                        }
                    }
                }
            }
        }
        // Cider's Genres tab groups by genre name, and Apple's *library* rows carry genre **ids**
        // ("13", "3"), not names. The catalogue answer has the names, so they are read in batches of
        writeAppleOrder(songs)

        // 100 — about fifteen requests for a whole library, and only for rows that have none yet.
        runCatching {
            val storefront = client.storefront()
            val wanted = database.appleSongDao.appleSongIdsWithoutGenre()
                .mapNotNull { id -> id.removePrefix("AM_").takeIf { it.isNotBlank() && !it.startsWith("i.") } }
            val names = HashMap<String, String>()
            for (batch in wanted.chunked(100)) {
                val answer = AccountHttp.send(
                    "GET",
                    "https://amp-api.music.apple.com/v1/catalog/$storefront/songs?ids=${batch.joinToString(",")}&fields%5Bsongs%5D=genreNames",
                    pair.headers,
                    null,
                    "Apple Music",
                )
                if (answer.status !in 200..299) continue
                val data = AccountHttp.parse(answer.body)?.get("data")?.array() ?: continue
                for (element in data) {
                    val row = element.obj() ?: continue
                    val id = row.idString("id") ?: continue
                    val genre = row["attributes"].obj()?.strings("genreNames")?.firstOrNull() ?: continue
                    names[id] = genre
                }
            }
            names.forEach { (id, genre) -> pendingGenres += "AM_$id" to genre }
        }

        if (pendingGenres.isNotEmpty()) {
            runCatching {
                database.withTransaction {
                    pendingGenres.forEach { (songId, genre) ->
                        database.appleSongDao.setSongGenre(songId, genre)
                    }
                }
            }
        }
        if (pendingCovers.isNotEmpty()) runCatching { dao.saveCovers(pendingCovers) }
        if (pendingTracks.isNotEmpty()) runCatching { dao.saveTracks(pendingTracks) }

        // the album rows and their links go in last: every song they point at is in place by now,
        // which is what the foreign keys need, and an album that was already imported is refreshed
        // rather than duplicated
        val albumResult = runCatching {
            if (report) {
                AppleSyncStatus.update(phase = "Writing albums…", songs = songs.size, totalSongs = songs.size)
            }
            AppleAlbums.import(database, dao, songs)
        }.getOrDefault(AppleAlbums.Result(0, 0))

        // the animated covers are the slow part (two reads a song) and nothing else waits on them:
        // they run in the background so a refresh finishes and the playlists can follow it
        val withMotion = 0
        AppleCovers.fillInBackground(
            tokens = tokens,
            dao = dao,
            songDao = database.appleSongDao,
            songs = songs.map { Triple("AM_${it.catalogId}", it.catalogId, artwork(it.artworkUrl)) },
            animated = animatedCovers,
        )

        if (report) {
            AppleSyncStatus.update(phase = "Done", songs = songs.size, totalSongs = songs.size)
            AppleSyncStatus.finish(
            "$added new songs imported · ${if (skipped > 0) "$skipped already there" else "none were duplicates"}" +
                (if (albumResult.albums > 0) " · ${albumResult.albums} albums" else "") +
                if (withMotion > 0) " · $withMotion animated covers" else "",
            )
        }
        return Result(added = added, skipped = skipped, liked = liked, albums = albumResult.albums)
    }

    /**
     * Concord: Apple's order in one pass, deliberately outside [run].
     *
     * Two reasons it is its own function: it must not depend on any branch above (a song that just
     * entered the library, or an upload, was skipped by the per-song path and lost its place, which
     * removed it from the library list); and [run] was already near the compiler's instruction limit
     * before this, so the pass tipped it over and cost the method its optimisation.
     */
    private suspend fun writeAppleOrder(songs: List<RemoteSong>) {
        val placed = songs.mapNotNull { song ->
            song.appleOrder?.let { order -> "AM_${song.catalogId ?: song.libraryId}" to order }
        }
            // Concord: a read that still lists a song the person has just removed must not put its
            // place (and then its library stamp) back. The marker ages out on its own.
            .filterNot { (id, _) -> AppleLocalRemovals.isPending(id) }
        if (placed.isEmpty()) return
        runCatching {
            database.withTransaction {
                val db = database.openHelper.writableDatabase
                // wipe first: a song removed in Apple Music must stop being a library song here, and
                // this is the only thing that can tell us it went
                clearAppleOrder()
                // a song with no place in Apple's order is not in the library, whatever stamp an
                // older import left on it
                clearLibraryStampForUnplaced()
                // then one CASE statement per 150 songs instead of one UPDATE per song. The per-row
                // version cost nine seconds of every sync (measured: library import 1.0s → 10.5s).
                placed.chunked(150).forEach { chunk ->
                    val ids = chunk.joinToString(",") { "'" + it.first.replace("'", "''") + "'" }
                    val cases = buildString {
                        chunk.forEach { (id, order) ->
                            append("WHEN '").append(id.replace("'", "''")).append("' THEN ").append(order).append(' ')
                        }
                    }
                    db.execSQL("UPDATE song SET appleAddedAt = CASE id $cases END WHERE id IN ($ids)")
                }
                // and the other direction: a song Apple places in its own order *is* in the library.
                // Rows written before the stamp existed never got one — KALYANI (Remix) had position
                // 686 and no stamp, so the app offered Add for a song already in the library.
                db.execSQL(
                    "UPDATE song SET inLibrary = ${System.currentTimeMillis()} " +
                        "WHERE appleAddedAt IS NOT NULL AND inLibrary IS NULL",
                )
                // and the source: a song Apple places in its library is an Apple song. Rows that
                // reached the library through a YouTube-era import were stamped YOUTUBE, and the
                // library queries skip YOUTUBE — so the song sat in the library and never appeared
                // in it. That is what "added but I can't see it" was.
                // Concord: an `AM_` id is Apple's own — it is built from a catalogue id — so a row
                // carrying one is an Apple song whatever it was stamped with. Library queries skip
                // 'YOUTUBE', and a row stamped that way was in the library and invisible in it.
                db.execSQL(
                    "UPDATE song SET source = 'APPLE' " +
                        "WHERE (appleAddedAt IS NOT NULL OR substr(id, 1, 3) = 'AM_') " +
                        "AND source != 'APPLE'",
                )
            }
        }.onFailure { timber.log.Timber.e(it, "writing Apple's order stopped part way") }
    }

}
