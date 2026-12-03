// LibrarySongsScreen.kt

package com.mochyy.mochymusic.ui.screens.library

import com.mochyy.mochymusic.constants.SongSortOptions
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.LocalPlayerAwareWindowInsets
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.LibrarySongsSortDescendingKey
import com.mochyy.mochymusic.constants.LibrarySongsSortTypeKey
import com.mochyy.mochymusic.constants.SongSortType
import com.mochyy.mochymusic.db.entities.Song
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.SongSwipeBox
import com.mochyy.mochymusic.ui.component.detail.PlaylistSortControl
import com.mochyy.mochymusic.ui.component.detail.PlaylistTrackBones
import com.mochyy.mochymusic.ui.component.detail.PlaylistTrackRow
import com.mochyy.mochymusic.ui.component.librarySwipeAction
import com.mochyy.mochymusic.ui.component.queueSwipeAction
import com.mochyy.mochymusic.ui.component.rememberRestoredListState
import com.mochyy.mochymusic.ui.menu.SongMenu
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedGroupHeader
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedNoResults
import com.mochyy.mochymusic.ui.screens.playlist.GeneratedPlaylistPage
import com.mochyy.mochymusic.ui.utils.backToMain
import com.mochyy.mochymusic.utils.makeTimeString
import com.mochyy.mochymusic.utils.rememberEnumPreference
import com.mochyy.mochymusic.utils.rememberPreference
import com.mochyy.mochymusic.viewmodels.LibraryHomeViewModel
import com.mochyy.mochymusic.viewmodels.sortedForSongSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// a letter heading, or a song with its line already written ("artist • 3:41")
private sealed interface SongRow {
    val key: String

    @Immutable
    class Heading(override val key: String, val text: String) : SongRow

    @Immutable
    class Track(val song: Song, val subtitle: String) : SongRow {
        override val key = "s_${song.id}"
    }
}

// the rows a to z under their letters, and the songs in that same order for play and shuffle
private class SongLayout(val rows: List<SongRow>, val ordered: List<Song>)

private fun songLayout(songs: List<Song>, query: String, sortType: SongSortType, descending: Boolean): SongLayout {
    val q = query.trim()
    val visible = if (q.isEmpty()) {
        songs
    } else {
        songs.filter { song -> song.song.title.contains(q, true) || song.artists.any { it.name.contains(q, true) } }
    }
    val rows = ArrayList<SongRow>(visible.size + 30)
    val ordered = ArrayList<Song>(visible.size)
    fun add(song: Song) {
        val subtitle = listOfNotNull(
            song.artists.joinToString { it.name }.ifBlank { null },
            song.song.duration.takeIf { it > 0 }?.let { makeTimeString(it * 1000L) },
        ).joinToString(" • ")
        rows += SongRow.Track(song, subtitle)
        ordered += song
    }
    if (sortType == SongSortType.NAME && !descending) {
        // A to Z is the one order the letter headings can tell the truth about
        indexSections(visible) { it.song.title }.forEach { (section, entries) ->
            rows += SongRow.Heading("h_${section.key}", section.label)
            entries.forEach { add(it) }
        }
    } else {
        visible
            .sortedForSongSort(sortType, descending) { list -> list.sortedBy { it.song.inLibrary ?: it.song.date } }
            .forEach { add(it) }
    }
    return SongLayout(rows, ordered)
}

// every song in the library, a to z, laid out like Recently added
@Composable
fun LibrarySongsScreen(
    navController: NavController,
    @Suppress("UNUSED_PARAMETER") modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") pureBlack: Boolean = false,
) {
    val viewModel: LibraryHomeViewModel = hiltViewModel()
    val songs by viewModel.songs.collectAsState()
    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val title = stringResource(R.string.lib_all_songs_title)
    val nowPlaying = playerConnection.mediaMetadata.collectAsState()
    val isPlaying = playerConnection.isEffectivelyPlaying.collectAsState()
    val currentQueue by playerConnection.queueTitle.collectAsState()

    var query by remember { mutableStateOf(TextFieldValue()) }
    // Concord: "date added" is the default, and it is read from Apple's own order
    val (storedSort, setSort) = rememberEnumPreference(LibrarySongsSortTypeKey, SongSortType.CREATE_DATE)
    // an install that had picked "apple's order" before the two were merged reads as date added
    val sortType = if (storedSort == SongSortType.APPLE_ORDER) SongSortType.CREATE_DATE else storedSort
    val onSortTypeChange: (SongSortType) -> Unit = { type ->
        setSort(if (type == SongSortType.APPLE_ORDER) SongSortType.CREATE_DATE else type)
    }
    val (sortDescending, onSortDescendingChange) = rememberPreference(LibrarySongsSortDescendingKey, true)
    // sorting thousands of titles waits off the main thread, so the page opens straight away
    val layout by produceState<SongLayout?>(null, songs, query.text, sortType, sortDescending) {
        value = withContext(Dispatchers.Default) { songLayout(songs, query.text, sortType, sortDescending) }
    }
    // the bones stand in until the sort is here, and a page measured with only those in it loses
    // the position it was left at — hence the restored state
    val listState = rememberRestoredListState(hasContent = layout != null)
    val totalSeconds = remember(songs) { songs.sumOf { it.song.duration.coerceAtLeast(0) } }
    val isThisQueue = currentQueue == title

    fun play(ordered: List<Song>, start: Song?, shuffle: Boolean) {
        if (ordered.isEmpty()) return
        // one shuffle: the player's own mode, so the queue keeps its order and un-shuffling
        // gives it back (item 6)
        val queue = ordered
        playerConnection.playQueue(
            ListQueue(
                title = title,
                items = queue.map { it.toMediaItem() },
                startIndex = start?.let { queue.indexOf(it).coerceAtLeast(0) } ?: 0,
            ),
            shuffle = shuffle,
        )
    }

    val (libraryRefreshing, libraryRefresh) = rememberLibraryRefresh()

    GeneratedPlaylistPage(
        title = title,
        isRefreshing = libraryRefreshing,
        onRefresh = libraryRefresh,
        coverUrl = songs.firstOrNull { !it.song.thumbnailUrl.isNullOrEmpty() }?.song?.thumbnailUrl,
        stats = stringResource(
            R.string.lib_stats_in_library_time,
            pluralStringResource(R.plurals.n_song, songs.size, songs.size),
            listeningTime(totalSeconds),
        ),
        lazyListState = listState,
        contentPadding = LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)
            .union(WindowInsets.ime).asPaddingValues(),
        isPlaying = isThisQueue && isPlaying.value,
        onPlayClick = {
            if (isThisQueue) playerConnection.togglePlayPause() else play(layout?.ordered ?: songs, null, shuffle = false)
        },
        onShuffleClick = { play(layout?.ordered ?: songs, null, shuffle = true) },
        query = query,
        onQueryChange = { query = it },
        searchPlaceholder = stringResource(R.string.lib_songs_search),
        sortControl = {
            PlaylistSortControl(
                current = sortType,
                descending = sortDescending,
                options = SongSortOptions,
                label = { songSortLabel(it) },
                onSelect = { type ->
                    onSortTypeChange(type)
                    onSortDescendingChange(type.readsNewestFirst())
                },
                onToggleDirection = { onSortDescendingChange(!sortDescending) },
            )
        },
        onBackClick = { navController.navigateUp() },
        onBackLongClick = { navController.backToMain() },
    ) {
        val shown = layout
        if (shown == null) {
            item(key = "loading", contentType = "loading") { PlaylistTrackBones() }
            return@GeneratedPlaylistPage
        }
        if (shown.rows.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                if (query.text.isNotBlank()) GeneratedNoResults(query.text) else LibraryEmptyState()
            }
        }
        items(shown.rows, key = { it.key }, contentType = { if (it is SongRow.Heading) "heading" else "track" }) { row ->
            when (row) {
                is SongRow.Heading -> GeneratedGroupHeader(row.text)
                // left queues the song, right takes it out of the library (it's already in it)
                is SongRow.Track -> SongSwipeBox(
                    library = { librarySwipeAction(row.song.song) },
                    queue = { queueSwipeAction { row.song.toMediaItem() } },
                ) {
                    val active = row.song.id == nowPlaying.value?.id
                    PlaylistTrackRow(
                        thumbnailUrl = row.song.song.thumbnailUrl,
                        songId = row.song.id,
                        favourite = row.song.song.liked,
                        libraryMark = false,
                        title = row.song.song.title,
                        subtitle = row.subtitle,
                        isActive = active,
                        isPlaying = active && isPlaying.value,
                        onClick = {
                            if (active) playerConnection.togglePlayPause() else play(shown.ordered, row.song, shuffle = false)
                        },
                        onLongClick = {
                            menuState.show { SongMenu(originalSong = row.song, navController = navController, onDismiss = menuState::dismiss) }
                        },
                        onMenuClick = {
                            menuState.show { SongMenu(originalSong = row.song, navController = navController, onDismiss = menuState::dismiss) }
                        },
                    )
                }
            }
        }
        item(key = "bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(50.dp)) }
    }
}

// what a date or a play count reads as: newest and busiest first. A name or an artist reads A to Z.
private fun SongSortType.readsNewestFirst(): Boolean =
    this == SongSortType.CREATE_DATE || this == SongSortType.PLAY_TIME || this == SongSortType.APPLE_ORDER

@Composable
private fun songSortLabel(type: SongSortType): String = stringResource(
    when (type) {
        SongSortType.APPLE_ORDER -> R.string.sort_by_apple_order
        SongSortType.CREATE_DATE -> R.string.sort_by_create_date
        SongSortType.NAME -> R.string.sort_by_name
        SongSortType.ARTIST -> R.string.sort_by_artist
        SongSortType.PLAY_TIME -> R.string.sort_by_play_time
    },
)
