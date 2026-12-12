// Concord: new — Apple's artist page: one read of the artist and its five views.
package com.mochyy.mochymusic.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.mochyy.mochymusic.applesync.AppleArtist
import com.mochyy.mochymusic.applesync.AppleClient
import com.mochyy.mochymusic.applesync.AppleCovers
import com.mochyy.mochymusic.applesync.AppleFavorites
import com.mochyy.mochymusic.applesync.ApplePageCache
import com.mochyy.mochymusic.applesync.AppleTokens
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.db.entities.SongEntity
import com.mochyy.mochymusic.db.entities.SongSource
import com.mochyy.mochymusic.canvas.AppleArtistEditorial
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.playback.queues.AppleStationQueue
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.mochyy.mochymusic.applesync.PageKind

@HiltViewModel
class AppleArtistViewModel @Inject constructor(
    private val tokens: AppleTokens,
    private val database: MusicDatabase,
    private val pageCache: ApplePageCache,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** the catalogue artist id from the route */
    val artistId: String = savedStateHandle.get<String>("artistId")!!

    /** which list the songs page was opened for: the artist's top songs, or the ones in the library */
    val source: String? = savedStateHandle.get<String>("source")

    data class Page(
        val artist: AppleArtist,
        /** the top songs, as playable rows */
        val songs: List<Song>,
    )

    private val _page = MutableStateFlow<Page?>(null)
    val page: StateFlow<Page?> = _page.asStateFlow()

    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    /** no Apple session at all: the page draws the sign-in prompt instead of an error */
    private val _signedOut = MutableStateFlow(false)
    val signedOut: StateFlow<Boolean> = _signedOut.asStateFlow()

    /** the artist's own songs that are in the library, read from the database by artist name */
    private val _librarySongs = MutableStateFlow<List<Song>>(emptyList())
    val librarySongs: StateFlow<List<Song>> = _librarySongs.asStateFlow()

    /** the library albums holding this artist's songs */
    private val _libraryAlbums = MutableStateFlow<List<com.mochyy.mochymusic.db.entities.AlbumEntity>>(emptyList())
    val libraryAlbums: StateFlow<List<com.mochyy.mochymusic.db.entities.AlbumEntity>> = _libraryAlbums.asStateFlow()

    /** Mochy's heart on an artist: a bookmark on the artist row, kept on this phone */
    private val _liked = MutableStateFlow(false)
    val liked: StateFlow<Boolean> = _liked.asStateFlow()

    /** Apple's editorial for this artist: the motion loops, the still, the wordmark and the bio */
    private val _editorial = MutableStateFlow<AppleArtistEditorial?>(null)
    val editorial: StateFlow<AppleArtistEditorial?> = _editorial.asStateFlow()

    private var observer: Job? = null

    init {
        load()
    }

    fun retry() {
        _failed.value = false
        load()
    }

    /** True while a pull is re-reading this artist: the page's own ring, not the library's. */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /**
     * Re-reads this artist and nothing else, the way a pull on a page works in Cider: the page cache
     * row and the ten-minute memory are dropped first, then the same loader runs again.
     */
    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_refreshing.value) return@launch
            _refreshing.value = true
            try {
                runCatching { pageCache.invalidate(PageKind.ARTIST, listOf(artistId)) }
                AppleClient.forgetArtist(artistId)
                _failed.value = false
                load().join()
            } finally {
                _refreshing.value = false
            }
        }
    }

    /** the artist's radio: a station seeded from the artist itself */
    suspend fun stationQueue(): AppleStationQueue? =
        AppleStationQueue.seeded(tokens, "ra.$artistId")

    private fun observeLibrary(name: String) {
        observer?.cancel()
        observer = viewModelScope.launch {
            launch { database.songsByArtistName(name).collect { _librarySongs.value = it } }
            launch {
                database.artistRowByName(name).collect { row ->
                    // the local bookmark only speaks when Apple did not: after a favourite the two
                    // are kept in step by toggleLike(), so this never fights Apple's answer
                    if (page.value?.artist?.inFavorites == null) {
                        _liked.value = row?.bookmarkedAt != null
                    }
                }
            }
            launch { database.albumsByArtistName(name).collect { _libraryAlbums.value = it } }
        }
    }

    /**
     * The heart on the artist: Apple's favourite, which is what Cider's follow writes
     * (`POST /v1/me/favorites?ids[artists]`).
     *
     * Apple is asked first, and the local bookmark only moves once it answered — so the heart can
     * never show a favourite Apple refused. Writing the local bookmark as well is what keeps Mochy's
     * own artist lists in step. Home's "Favourite Artists" row needs nothing from here: Apple's own
     * feed carries that shelf (`kind: your-favorites`), so this is the only write it takes.
     */
    fun toggleLike() {
        val artist = page.value?.artist ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val keep = !_liked.value
            if (!AppleFavorites.set(context, "artists", artist.id, keep)) return@launch
            // the page's own disk row still says what it said before the write, for a day: drop it,
            // the way the album and playlist pages drop theirs after a write
            runCatching { pageCache.invalidate(PageKind.ARTIST, listOf(artist.id)) }
            _liked.value = keep
            val existing = database.artistByName(artist.name)
            if (existing == null) {
                if (keep) {
                    database.insert(
                        ArtistEntity(
                            id = artist.name,
                            name = artist.name,
                            thumbnailUrl = artist.artworkUrl,
                            bookmarkedAt = java.time.LocalDateTime.now(),
                        ),
                    )
                }
            } else {
                database.update(
                    existing.copy(
                        bookmarkedAt = if (keep) java.time.LocalDateTime.now() else null,
                    ),
                )
            }
        }
    }

    private fun load(): Job = viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            _signedOut.value = pair == null
            val client = pair?.let { AppleClient(it, pageCache) }
            // the Library's artist rows carry Apple's *library* artist id (r.…); the page reads
            // are keyed by the catalogue id, which the library artist's own catalog twin answers
            val id = if (artistId.startsWith("r.")) {
                // the sync records the catalogue id behind a library artist, so the page opens
                // without a live search (Apple answers `catalog` empty for many, Adele included)
                val recorded = com.mochyy.mochymusic.applesync.ArtistCatalogIds.get(context, artistId)
                if (recorded != null) {
                    recorded
                } else {
                    val twin = client?.let { c ->
                        runCatching { c.catalogIdForLibraryArtist(artistId) }.getOrNull()
                    }
                    val name = runCatching { database.artist(artistId).first()?.artist?.name }.getOrNull()
                    // try the catalogue copies of this artist's own songs before Apple's search:
                    // one batched read answers exactly, while the search can sit in a 429 retry
                    val fromSongs = runCatching {
                        val catalogIds = database.artistSongsForResolution(artistId).first()
                            .mapNotNull { song ->
                                song.song.id.removePrefix("AM_")
                                    .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                            }
                            .distinct()
                        client?.songArtistsByIds(catalogIds)
                            ?.values.orEmpty().flatten()
                            .firstOrNull { part -> name != null && part.name.equals(name, ignoreCase = true) }
                            ?.id
                    }.getOrNull()
                    val byName = if (twin == null && fromSongs == null) {
                        name?.let { n -> client?.let { c -> runCatching { c.artistIdByName(n) }.getOrNull() } }
                    } else {
                        null
                    }
                    val answer = twin ?: fromSongs ?: byName ?: artistId
                    if (answer != artistId) {
                        runCatching { com.mochyy.mochymusic.applesync.ArtistCatalogIds.remember(context, mapOf(artistId to answer)) }
                    }
                    answer
                }
            } else {
                artistId
            }
            // Concord (#9): one 429 or a dropped read used to fail the whole page on the first
            // try. Retry each candidate once, and fall back to the library id if the catalogue
            // page does not answer.
            val artist = run {
                for (candidate in listOf(id, artistId).distinct()) {
                    repeat(2) { attempt ->
                        val page = client?.let { c -> runCatching { c.artistPage(candidate) }.getOrNull() }
                        if (page != null) return@run page
                        if (attempt == 0) kotlinx.coroutines.delay(600)
                    }
                }
                null
            }
            if (artist == null) {
                timber.log.Timber.tag("AppleArtist").w("artist page failed for $artistId (tried $id)")
                _failed.value = true
                return@launch
            }
            // the page's own artist image is the real photo: keep it on the library row, so the
            // grid shows the artist and not initials once the page has been opened
            artist.artworkUrl?.takeIf { it.isNotBlank() }?.let { artwork ->
                runCatching {
                    val row = database.artist(artistId).first()?.artist ?: return@let
                    val sized = AppleCovers.sizedIfTemplate(artwork) ?: artwork
                    if (row.thumbnailUrl != sized) {
                        database.query {
                            update(
                                row.copy(
                                    thumbnailUrl = sized,
                                    lastUpdateTime = java.time.LocalDateTime.now(),
                                )
                            )
                        }
                    }
                }
            }
            val songs = artist.topSongs.mapNotNull { remote ->
                val key = remote.catalogId ?: remote.libraryId.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artistName = remote.artist.ifBlank { artist.name }
                Song(
                    song = SongEntity(
                        id = "AM_$key",
                        title = remote.title,
                        duration = ((remote.durationMs ?: 0L) / 1000L).toInt(),
                        thumbnailUrl = AppleCovers.sized(remote.artworkUrl ?: artist.artworkUrl),
                        albumName = remote.album,
                        source = SongSource.Apple,
                    ),
                    artists = listOf(ArtistEntity(id = artistName, name = artistName)),
                )
            }
            _failed.value = false
            _page.value = Page(artist = artist, songs = songs)
            // Apple's own answer first: the payload asked for `inFavorites`, and the local bookmark
            // is only the fallback for a page Apple did not answer
            artist.inFavorites?.let { favourite ->
                _liked.value = favourite
                // keep the local bookmark in step, so the artist's row and the library grid show
                // the same heart for a favourite set on another device
                runCatching {
                    val row = database.artistByName(artist.name)
                    if (row != null && (row.bookmarkedAt != null) != favourite) {
                        database.update(
                            row.copy(
                                bookmarkedAt = if (favourite) java.time.LocalDateTime.now() else null,
                            ),
                        )
                    }
                }
            }
            observeLibrary(artist.name)
            // the banner's hero video, logo and bio came with this same payload
            _editorial.value = artist.editorial
    }
}
