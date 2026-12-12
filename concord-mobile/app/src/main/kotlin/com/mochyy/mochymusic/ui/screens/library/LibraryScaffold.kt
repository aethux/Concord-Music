// LibraryScaffold.kt
//
// The page frame every Library screen shares (collapsing title, search pill, the list below) and
// the search that runs inside it.

package com.mochyy.mochymusic.ui.screens.library

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.entities.Album
import com.mochyy.mochymusic.db.entities.Artist
import com.mochyy.mochymusic.db.entities.Playlist
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.models.toMediaMetadata
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.playback.queues.YouTubeQueue
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.SongSwipeBox
import com.mochyy.mochymusic.ui.component.librarySwipeAction
import com.mochyy.mochymusic.ui.component.queueSwipeAction
import com.mochyy.mochymusic.ui.menu.SongMenu
import com.mochyy.mochymusic.ui.menu.YouTubeAlbumMenu
import com.mochyy.mochymusic.ui.menu.YouTubeArtistMenu
import com.mochyy.mochymusic.ui.menu.YouTubePlaylistMenu
import com.mochyy.mochymusic.ui.menu.YouTubeSongMenu
import com.mochyy.mochymusic.ui.screens.search.SearchLoadingDots
import androidx.compose.runtime.rememberCoroutineScope
import com.mochyy.mochymusic.ui.component.HomeSectionTitle
import com.mochyy.mochymusic.ui.screens.search.SearchResultRow
import com.mochyy.mochymusic.ui.component.detail.PlaylistTrackRow
import com.mochyy.mochymusic.ui.component.GlassState
import com.mochyy.mochymusic.ui.component.glassRoot
import com.mochyy.mochymusic.applesync.AppleSyncService
import com.mochyy.mochymusic.applesync.AppleSyncStatus
import com.mochyy.mochymusic.ui.screens.search.SearchBarBottomPadding
import com.mochyy.mochymusic.ui.screens.search.SearchColors
import com.mochyy.mochymusic.ui.screens.search.SearchField
import com.mochyy.mochymusic.ui.screens.search.SearchGlassTopBar
import com.mochyy.mochymusic.ui.screens.search.SearchHorizontalPadding
import com.mochyy.mochymusic.ui.screens.search.searchTopBarHeight
import com.mochyy.mochymusic.viewmodels.ShelfAlbum
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist as InnertubeArtist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem

/**
 * The library's own pull: the Apple read, the same one the settings button starts. Every
 * library page passes this down to its scaffold, so "refresh" means the library there and the page's
 * own subject everywhere else. It reads the songs and then the playlists; the spinner clears with the
 * songs and the playlists keep landing behind it.
 */
@Composable
fun rememberLibraryRefresh(): Pair<Boolean, () -> Unit> {
    val running = AppleSyncStatus.progress.running
    val context = LocalContext.current
    val refresh = remember(context) {
        { AppleSyncService.start(context) }
    }
    return running to refresh
}

/** How far the list slides down on a pull, and the room the spinner takes in the gap. */
private val RefreshTravel = 72.dp
private val IndicatorClearance = 40.dp


/**
 * Shared page frame for every Library screen: collapsing title/subtitle, a pinned search pill, and
 * the caller's content below.
 *
 * Every Library screen carries its own search that only covers that screen's contents, which is
 * why the field lives in the scaffold rather than in one global place.
 */
@Composable
fun LibraryScaffold(
    title: String,
    subtitle: String?,
    searchPlaceholder: String,
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    listState: LazyListState,
    glassState: GlassState,
    collapseProvider: () -> Float,
    pureBlack: Boolean,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    /** Pull-to-refresh, the same gesture Cider's library has; null leaves the list alone. */
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    // M3's pull modifier owns the gesture; it is the one that fires on this screen. The list is what
    // moves: everything under the search bar slides down while the refresh runs and slides back up
    // when it finishes. The spinner is ours — M3's indicator picks up this app's pentagon shape.
    val pullState = rememberPullToRefreshState()
    // The spinner follows the finger while the pull is open, then holds while the refresh runs.
    val hold by animateFloatAsState(
        targetValue = if (isRefreshing) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isRefreshing) 180 else 320,
            easing = FastOutSlowInEasing,
        ),
        label = "refreshHold",
    )
    val refreshable = onRefresh != null
    val progress = maxOf(if (refreshable) pullState.distanceFraction else 0f, hold)
    val shift = RefreshTravel * progress
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SearchColors.page(pureBlack)),
    ) {
        // Only the list is recorded. The top bar draws this recording as its glass, so recording
        // the bar too made the node draw itself: a native stack overflow the moment a scroll
        // settled with the title collapsed. The bar stays a sibling, as on Search.
        // Recorded while scrolling too: the bar's blur stays up through a scroll instead of
        // dropping out and coming back when the list settles.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .glassRoot(glassState, isActive = { collapseProvider() > 0.01f }),
        ) {
            LazyColumn(
                state = listState,
                modifier = if (refreshable) {
                    Modifier
                        .fillMaxSize()
                        .pullToRefresh(state = pullState, isRefreshing = isRefreshing, onRefresh = onRefresh!!)
                        .graphicsLayer { translationY = shift.toPx() }
                } else {
                    Modifier.fillMaxSize()
                },
                contentPadding = PaddingValues(
                    top = searchTopBarHeight(
                        withTitle = true,
                        titleBlockHeight = if (subtitle != null) LibraryTitleBlockHeight else 62.dp,
                    ),
                    bottom = bottomInset + 24.dp,
                ),
                content = content,
            )
        }

        SearchGlassTopBar(
            glassState = glassState,
            progressProvider = collapseProvider,
            pureBlack = pureBlack,
            title = title,
            subtitle = subtitle,
            titleBlockHeight = if (subtitle != null) LibraryTitleBlockHeight else 62.dp,
            trailing = trailing,
        ) {
            SearchField(
                value = query,
                onValueChange = onQueryChange,
                onSearch = {},
                placeholder = searchPlaceholder,
            )
        }

        // Drawn after the glass bar, or the bar's blur sits on top of it. It rides the gap the pull
        // opens between the bar and the first row.
        if (refreshable && progress > 0f) {
            val barHeight = searchTopBarHeight(
                withTitle = true,
                titleBlockHeight = if (subtitle != null) LibraryTitleBlockHeight else 62.dp,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    // Centred in the gap as it looks, not as it measures: the gap starts under the
                    // search field, and the bar keeps SearchBarBottomPadding below that, so using
                    // barHeight alone left visibly more air above the ring than below it.
                    .padding(
                        top = (
                            barHeight - SearchBarBottomPadding +
                                (shift + SearchBarBottomPadding - IndicatorClearance) / 2
                            ).coerceAtLeast(0.dp),
                    )
                    .size(IndicatorClearance)
                    .alpha(progress.coerceIn(0f, 1f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    // Secondary, not the page colour: page(!pureBlack) is black in the dark theme, so
                    // the ring drew black on black and the pull looked like it had no spinner at all.
                    color = SearchColors.Secondary,
                    strokeWidth = 2.dp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search within the library
// ---------------------------------------------------------------------------------------------

internal fun androidx.compose.foundation.lazy.LazyListScope.librarySearchResults(
    results: List<YTItem>,
    query: String,
    /** A query is being matched: an empty list isn't the answer yet. */
    searching: Boolean,
    /** The library rows behind the results, so a song's menu is the library's own. */
    songs: List<Song>,
    navController: NavController,
    onOpen: (YTItem) -> Unit,
) {
    if (results.isEmpty()) {
        item(key = "no_results") {
            if (searching) {
                // Concord: "nothing matches" while it is still matching read as a wrong answer
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SearchLoadingDots()
                }
            } else {
                Text(
                    text = stringResource(R.string.lib_no_results, query),
                    color = SearchColors.Secondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = SearchHorizontalPadding, vertical = 24.dp),
                )
            }
        }
        return
    }
    // Concord: the main search's own components, not a copy of their look. HomeSectionTitle is the
    // heading it draws (no rule, its sizing), SearchResultRow the row (no separators), and its own
    // gap between sections. The online search's header and rows were a different design.
    val sections: List<Pair<Int, List<YTItem>>> = listOf(
        R.string.songs to results.filterIsInstance<SongItem>(),
        R.string.albums to results.filterIsInstance<AlbumItem>(),
        R.string.artists to results.filterIsInstance<ArtistItem>(),
        R.string.playlists to results.filterIsInstance<PlaylistItem>(),
    )
    sections.forEach { (label, entries) ->
        if (entries.isEmpty()) return@forEach
        item(key = "results_header_$label") {
            HomeSectionTitle(
                title = stringResource(label),
                contentInset = SearchHorizontalPadding,
            )
        }
        items(entries, key = { it.id }) { item ->
            val menuState = LocalMenuState.current
            val menuScope = rememberCoroutineScope()
            val song = (item as? SongItem)?.let { hit -> songs.firstOrNull { it.id == hit.id } }
            val openMenu: () -> Unit = {
                menuState.show {
                    when (item) {
                        is SongItem -> {
                            if (song != null) {
                                SongMenu(originalSong = song, navController = navController, onDismiss = menuState::dismiss)
                            } else {
                                YouTubeSongMenu(item, navController, menuState::dismiss)
                            }
                        }
                        is AlbumItem -> YouTubeAlbumMenu(item, navController, menuState::dismiss)
                        is ArtistItem -> YouTubeArtistMenu(item, menuState::dismiss)
                        is PlaylistItem -> YouTubePlaylistMenu(
                            playlist = item,
                            coroutineScope = menuScope,
                            onDismiss = menuState::dismiss,
                        )
                    }
                }
            }
            val row: @Composable () -> Unit = {
                SearchResultRow(
                    title = item.title,
                    subtitle = searchResultSubtitle(item),
                    artworkUrl = item.thumbnail,
                    onClick = { onOpen(item) },
                    circle = item is ArtistItem,
                    // in the library already, so only the heart says anything here
                    inLibrary = false,
                    favourite = song?.song?.liked == true,
                    onLongClick = openMenu,
                    onMenu = openMenu,
                )
            }
            if (item is SongItem) {
                SongSwipeBox(
                    library = { librarySwipeAction(item) },
                    queue = { queueSwipeAction { item.toMediaItem() } },
                ) { row() }
            } else {
                row()
            }
        }
        item(key = "results_gap_$label") { Spacer(Modifier.height(com.mochyy.mochymusic.ui.screens.search.SectionSpacing)) }
    }
}

/** The line under a library result, written the way the main search writes its own local rows. */
@Composable
private fun searchResultSubtitle(item: YTItem): String = when (item) {
    is SongItem -> item.artists.joinToString { it.name }.ifBlank { stringResource(R.string.item_kind_song) }
    is AlbumItem -> listOfNotNull(
        stringResource(R.string.item_kind_album),
        item.artists?.joinToString { it.name }?.takeIf { it.isNotBlank() },
    ).joinToString("  •  ")
    is ArtistItem -> stringResource(R.string.item_kind_artist)
    is PlaylistItem -> listOfNotNull(stringResource(R.string.item_kind_playlist), item.author?.name).joinToString("  •  ")
}

/**
 * Opens what a search result or pinned tile stands for. [librarySongs] is where a song result is
 * looked up first: a file imported from the device has no YouTube id to start a radio from, so it
 * plays from its file instead - starting a radio with it would fail on the spot.
 */
internal fun openLibraryItem(
    item: YTItem,
    navController: NavController,
    playerConnection: com.mochyy.mochymusic.playback.PlayerConnection?,
    librarySongs: List<Song> = emptyList(),
) {
    when (item) {
        is SongItem -> {
            val file = librarySongs.firstOrNull { it.id == item.id }?.takeIf { it.song.isLocal }
            if (file != null) {
                playerConnection?.playQueue(ListQueue(title = file.title, items = listOf(file.toMediaItem())))
            } else {
                playerConnection?.playQueue(YouTubeQueue.radio(item.toMediaMetadata()))
            }
        }
        is AlbumItem -> navController.navigate("album/${item.browseId}")
        is ArtistItem -> navController.navigate("artist/${item.id}")
        // the Library's own playlists have local ids; only YouTube ones open as online playlists
        is PlaylistItem -> navController.navigate(
            if (item.id.startsWith("LP")) "local_playlist/${item.id}" else "online_playlist/${item.id}"
        )
    }
}

internal fun searchLibrary(
    query: String,
    songs: List<Song>,
    artists: List<Artist>,
    albums: List<Album>,
    playlists: List<Playlist>,
): List<YTItem> {
    val results = ArrayList<YTItem>()
    songs.filter { AppleSearch.matches(it.song.title, query) }
        .sortedByDescending { AppleSearch.relevance(it.song.title, query) }
        .take(8).forEach {
        results += SongItem(
            id = it.id,
            title = it.title,
            artists = it.artists.map { a -> InnertubeArtist(name = a.name, id = a.id) },
            thumbnail = it.song.thumbnailUrl ?: "",
            explicit = it.song.explicit,
        )
    }
    artists.filter { AppleSearch.matches(it.artist.name, query) }
        .sortedByDescending { AppleSearch.relevance(it.artist.name, query) }
        .take(6).forEach {
        results += ArtistItem(
            id = it.id,
            title = it.title,
            thumbnail = it.artist.thumbnailUrl,
            shuffleEndpoint = null,
            radioEndpoint = null,
        )
    }
    albums.filter { AppleSearch.matches(it.album.title, query) }
        .sortedByDescending { AppleSearch.relevance(it.album.title, query) }
        .take(6).forEach {
        results += AlbumItem(
            browseId = it.id,
            playlistId = it.album.playlistId ?: "",
            title = it.title,
            artists = it.artists.map { a -> InnertubeArtist(name = a.name, id = a.id) },
            thumbnail = it.album.thumbnailUrl ?: "",
            explicit = it.album.explicit,
        )
    }
    playlists.filter { AppleSearch.matches(it.playlist.name, query) }
        .sortedByDescending { AppleSearch.relevance(it.playlist.name, query) }
        .take(6).forEach {
        results += PlaylistItem(
            id = it.id,
            title = it.title,
            author = null,
            songCountText = null,
            thumbnail = it.thumbnails.firstOrNull(),
            playEndpoint = null,
            shuffleEndpoint = null,
            radioEndpoint = null,
        )
    }
    return results
}

/**
 * The library search, over one shelf's things only (the Local or Cached tab). An album whose only
 * trace is a file's tag has no page to open, so it isn't a result of its own - its songs are.
 */
internal fun searchShelf(
    query: String,
    songs: List<Song>,
    artists: List<Artist>,
    albums: List<ShelfAlbum>,
    playlists: List<Playlist>,
): List<YTItem> {
    val albumHits = albums
        .filter { it.albumId != null && AppleSearch.matches(it.title, query) }
        .sortedByDescending { AppleSearch.relevance(it.title, query) }
        .take(6)
        .map {
            AlbumItem(
                browseId = it.albumId!!,
                playlistId = "",
                title = it.title,
                artists = null,
                thumbnail = it.thumbnailUrl ?: "",
            )
        }
    // the same order as the Library's search: songs, artists, albums, playlists
    return searchLibrary(query, songs, artists, emptyList(), emptyList()) +
        albumHits +
        searchLibrary(query, emptyList(), emptyList(), emptyList(), playlists)
}
