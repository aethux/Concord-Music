// Concord: new — Apple's Replay, drawn with Mochy's own page pieces.
//
// Apple's page is a year dropdown, a tab for the year and one for each month, then the year's
// highlight reel, top artists/songs/playlists/genres, the by-month picks and milestones. A month tab
// is the same page with that month's top artists, songs, albums and milestones. The UI is Concord's;
// the content and order are Apple's (`views.order` from the response).
package com.mochyy.mochymusic.ui.screens

import android.net.Uri

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.LocalPlayerAwareWindowInsets
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.applesync.AppleCovers
import com.mochyy.mochymusic.applesync.AppleReplayAlbum
import com.mochyy.mochymusic.applesync.AppleReplayArtist
import com.mochyy.mochymusic.applesync.AppleReplayGenre
import com.mochyy.mochymusic.applesync.AppleReplayHighlight
import com.mochyy.mochymusic.applesync.AppleReplayMilestone
import com.mochyy.mochymusic.applesync.AppleReplayPeriod
import com.mochyy.mochymusic.applesync.AppleReplayPlaylist
import com.mochyy.mochymusic.applesync.AppleReplaySong
import com.mochyy.mochymusic.applesync.AppleReplaySummary
import com.mochyy.mochymusic.applesync.AppleSearchItem
import com.mochyy.mochymusic.importer.account.AccountService
import com.mochyy.mochymusic.playback.PlayerConnection
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.ui.component.AppleSignInPrompt
import com.mochyy.mochymusic.ui.component.HomeCardHighlight
import com.mochyy.mochymusic.ui.component.LocalBottomSheetPageState
import com.mochyy.mochymusic.ui.component.HomeCardSpacing
import com.mochyy.mochymusic.ui.component.HomeContentInset
import com.mochyy.mochymusic.ui.component.HomeCoverCard
import com.mochyy.mochymusic.ui.component.HomeSectionTitle
import com.mochyy.mochymusic.ui.component.HomeTrackRow
import com.mochyy.mochymusic.ui.component.HomeViewAllCard
import com.mochyy.mochymusic.ui.component.homeRowHeight
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.component.SheetLabel
import com.mochyy.mochymusic.ui.component.SheetPillButton
import com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState
import com.mochyy.mochymusic.ui.component.TopToaster
import com.mochyy.mochymusic.ui.component.homeCardSize
import com.mochyy.mochymusic.ui.menu.SongMenu
import com.mochyy.mochymusic.ui.player.asMediaItem
import com.mochyy.mochymusic.ui.player.asSong
import com.mochyy.mochymusic.ui.screens.library.showLibraryImportSheet
import com.mochyy.mochymusic.viewmodels.AppleReplayUiState
import com.mochyy.mochymusic.viewmodels.AppleReplayViewModel
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun AppleReplayScreen(
    navController: NavController,
    viewModel: AppleReplayViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    ReplayGate(state.signedOut, onRetry = viewModel::retry)
    if (state.signedOut) return

    val share = rememberReplayShareState()
    val summary = state.selectedSummary
    val onShare: () -> Unit = {
        val target = summary
        if (target != null) share.share(target.period.name) { viewModel.shareUrl(target) }
    }
    ReplayShareSheetHost(share)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AppleBrowseTopBar(
            title = "",
            navController = navController,
            actions = {
                ReplayShareButton(
                    sharing = share.sharing,
                    enabled = state.selectedSummary != null,
                    onClick = onShare,
                )
            },
        )
        ReplayHeader(
            state = state,
            onSelectYear = viewModel::selectPeriod,
        )
        if (!state.isAllTime && state.months.isNotEmpty()) {
            ReplayTabs(
                year = state.selectedPeriod,
                months = state.months,
                selectedTabId = state.selectedTabId,
                onSelect = viewModel::selectTab,
            )
        }
        val tab = state.selectedTabPeriod
        when {
            state.loading && state.periodSummary == null -> Box(Modifier.weight(1f)) {
                ShelfNotice(text = stringResource(R.string.apple_shelf_loading))
            }
            state.failed && state.periodSummary == null -> Box(Modifier.weight(1f)) {
                ShelfNotice(
                    text = stringResource(R.string.apple_shelf_empty),
                    action = stringResource(R.string.home_apple_retry),
                    onAction = viewModel::retry,
                )
            }
            tab != null && tab.isMonth && !tab.stats.hasListening -> {
                Box(Modifier.weight(1f)) { ReplayEmptyMonth(tab) }
            }
            state.tabLoading && state.selectedSummary == null -> Box(Modifier.weight(1f)) {
                ShelfNotice(text = stringResource(R.string.apple_shelf_loading))
            }
            state.selectedSummary == null -> Box(Modifier.weight(1f)) {
                ShelfNotice(text = stringResource(R.string.apple_replay_empty))
            }
            else -> ReplayContent(
                state = state,
                summary = state.selectedSummary!!,
                navController = navController,
                onShareSection = { name, assetKind ->
                    val target = summary
                    if (target != null) {
                        share.share(name) { viewModel.shareUrl(target, assetKind) }
                    }
                },
            )
        }
    }
}

@Composable
private fun ReplayGate(signedOut: Boolean, onRetry: () -> Unit) {
    val sheets = LocalZoomOutOverlayState.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (signedOut) onRetry() }
    if (signedOut) {
        AppleSignInPrompt(onSignIn = {
            sheets.showLibraryImportSheet(AccountService.APPLE_MUSIC, onClosed = onRetry)
        })
    }
}

@Composable
private fun ReplayHeader(
    state: AppleReplayUiState,
    onSelectYear: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = HomeContentInset, end = HomeContentInset, top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.apple_replay_title),
            color = Color.White,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable { expanded = true }
                    .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            ) {
                Text(
                    text = state.selectedPeriod?.name ?: stringResource(R.string.apple_replay_title),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    painter = painterResource(R.drawable.expand_more),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                state.periods.forEach { period ->
                    DropdownMenuItem(
                        text = { Text(period.name) },
                        onClick = {
                            expanded = false
                            onSelectYear(period.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplayTabs(
    year: AppleReplayPeriod?,
    months: List<AppleReplayPeriod>,
    selectedTabId: String?,
    onSelect: (String) -> Unit,
) {
    val tabs = listOfNotNull(year) + months
    LazyRow(
        contentPadding = PaddingValues(horizontal = HomeContentInset),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        items(tabs, key = { it.id }) { tab ->
            val selected = tab.id == selectedTabId
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable { onSelect(tab.id) }
                    .padding(top = 6.dp, bottom = 2.dp),
            ) {
                Text(
                    text = if (tab.isMonth) monthShortName(tab.month) else tab.name,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.52f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Color.White else Color.Transparent),
                )
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun ReplayContent(
    state: AppleReplayUiState,
    summary: AppleReplaySummary,
    navController: NavController,
    /** a section's own share card: its name and Apple's `assetKind` for that section */
    onShareSection: (name: String, assetKind: String) -> Unit,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val bottomInset = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    val metadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isEffectivelyPlaying.collectAsState()
    val cardSize = homeCardSize()
    val artistWidth = (LocalConfiguration.current.screenWidthDp.dp - HomeContentInset * 2 - HomeCardSpacing) / 2
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val trackColumnWidth = if (screenWidth * 0.475f >= 320.dp) screenWidth * 0.475f else screenWidth * 0.76f
    val isYearTab = summary.period.period == "year"
    val artistsTitle = replaySectionTitle(R.string.apple_replay_your_top_artists, summary.period)
    val songsTitle = replaySectionTitle(R.string.apple_replay_your_top_songs, summary.period)
    val albumsTitle = replaySectionTitle(R.string.apple_replay_your_top_albums, summary.period)
    val playlistsTitle = replaySectionTitle(R.string.apple_replay_your_top_playlists, summary.period)
    val genresTitle = replaySectionTitle(R.string.apple_replay_your_top_genres, summary.period)
    val artistsByMonthTitle = stringResource(R.string.apple_replay_top_artists_by_month)
    val songsByMonthTitle = stringResource(R.string.apple_replay_top_songs_by_month)
    val albumsByMonthTitle = stringResource(R.string.apple_replay_top_albums_by_month)
    val milestonesTitle = stringResource(R.string.apple_replay_milestones)

    // saved, so coming back from a section's page lands where the person left the Replay page
    val listState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.foundation.lazy.LazyListState.Saver,
    ) { androidx.compose.foundation.lazy.LazyListState() }
    // a new tab or year still opens at the top; the first composition after a return does not move it
    var shownTab by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    val tabKey = "${state.selectedPeriodId}/${state.selectedTabId}"
    LaunchedEffect(tabKey) {
        if (shownTab == null) {
            shownTab = tabKey
        } else if (shownTab != tabKey) {
            shownTab = tabKey
            listState.scrollToItem(0)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = bottomInset + 26.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (isYearTab) {
            summary.highlightReel?.let { reel ->
                item(key = "highlight") { ReplayHighlightCard(reel) }
            }
        }
        if (summary.period.isMonth) {
            item(key = "month_hero") {
                ReplayMonthHero(
                    minutes = summary.period.stats.listenTimeInMinutes,
                    month = summary.period.name,
                )
            }
        }

        val order = summary.sectionOrder.ifEmpty {
            when {
                summary.period.isAllTime -> listOf("top-artists", "top-songs", "top-albums")
                summary.period.isMonth -> listOf(
                    "top-artists",
                    "top-songs-for-months",
                    "top-albums",
                    "achieved-and-in-progress-milestones",
                )
                else -> listOf(
                    "top-artists",
                    "top-songs",
                    "top-albums",
                    "top-playlists",
                    "top-genres",
                    "top-artist-by-month",
                    "top-song-by-month",
                    "top-album-by-month",
                    "achieved-and-in-progress-milestones",
                )
            }
        }
        // Apple's order lists the milestones twice, once as "in progress" and once as achieved.
        // The reader already prefers the in-progress rows, so the two sections hold one list:
        // draw it for the first name only, or the second gets the same LazyColumn keys and throws.
        var milestonesDrawn = false
        // every shelf with more rows behind it opens its own see-all page
        fun seeAll(view: String, title: String): (() -> Unit)? = if (view == "top-stations") {
            null
        } else {
            { navController.navigate("apple_replay_view/${summary.period.id}/$view?title=${Uri.encode(title)}") }
        }
        order.forEach { section ->
            when (section) {
                "top-artists" -> replayArtistCards(
                    title = artistsTitle,
                    items = summary.topArtists,
                    width = artistWidth,
                    navController = navController,
                    onSeeAll = seeAll("top-artists", artistsTitle),
                )
                "top-songs", "top-songs-for-months" -> replaySongGrid(
                    title = songsTitle,
                    songs = summary.topSongs,
                    queueTitle = summary.period.name,
                    playerConnection = playerConnection,
                    metadataId = metadata?.id,
                    isPlaying = isPlaying,
                    navController = navController,
                    columnWidth = trackColumnWidth,
                    onSeeAll = seeAll(section, songsTitle),
                )
                "top-albums" -> replayAlbumCards(
                    title = albumsTitle,
                    items = summary.topAlbums,
                    size = cardSize,
                    navController = navController,
                    onSeeAll = seeAll("top-albums", albumsTitle),
                )
                "top-playlists" -> replayPlaylistCards(
                    title = playlistsTitle,
                    items = summary.topPlaylists,
                    size = cardSize,
                    navController = navController,
                    onSeeAll = seeAll("top-playlists", playlistsTitle),
                )
                "top-stations" -> Unit
                "top-genres" -> replayGenres(
                    title = genresTitle,
                    genres = summary.topGenres,
                    onSeeAll = seeAll("top-genres", genresTitle),
                    onShare = { onShareSection(genresTitle, "yearly-top-genres") },
                )
                "top-artist-by-month" -> replayArtistsByMonth(
                    title = artistsByMonthTitle,
                    state = state,
                    width = artistWidth,
                    navController = navController,
                    onSeeAll = seeAll("top-artist-by-month", artistsByMonthTitle),
                )
                "top-song-by-month" -> replaySongsByMonth(
                    title = songsByMonthTitle,
                    state = state,
                    playerConnection = playerConnection,
                    metadataId = metadata?.id,
                    isPlaying = isPlaying,
                    navController = navController,
                    columnWidth = trackColumnWidth,
                    onSeeAll = seeAll("top-song-by-month", songsByMonthTitle),
                )
                "top-album-by-month" -> replayAlbumsByMonth(
                    title = albumsByMonthTitle,
                    state = state,
                    size = cardSize,
                    navController = navController,
                    onSeeAll = seeAll("top-album-by-month", albumsByMonthTitle),
                )
                "achieved-and-in-progress-milestones", "achieved-milestones", "milestones" -> {
                    if (!milestonesDrawn) {
                        milestonesDrawn = true
                        replayMilestones(
                            summary.milestones,
                            cardSize,
                            onSeeAll = seeAll(section, milestonesTitle),
                        )
                    }
                }
                "year-summary-comparison" -> Unit
            }
        }
        replayPlaylistFooter(summary.playlist, navController)
    }
}

@Composable
private fun ReplayMonthHero(minutes: Int, month: String) {
    Text(
        // Apple opens a month with its own sentence, before the first shelf
        text = pluralStringResource(
            R.plurals.apple_replay_month_listened,
            minutes,
            formatNumber(minutes),
            month,
        ),
        color = Color.White.copy(alpha = 0.92f),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = HomeContentInset, vertical = 26.dp),
    )
}

@Composable
private fun ReplayHighlightCard(reel: AppleReplayHighlight) {
    val uriHandler = LocalUriHandler.current
    val artwork = AppleCovers.sized(reel.artworkUrl, 700, 920)
    Box(
        contentAlignment = Alignment.BottomStart,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HomeContentInset)
            .height(280.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFFB13B), Color(0xFFE84C2A))),
            )
            .then(
                if (reel.url != null) {
                    Modifier.clickable { uriHandler.openUri(reel.url) }
                } else {
                    Modifier
                },
            ),
    ) {
        if (artwork != null) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.58f)),
                    ),
                ),
        )
        Column(modifier = Modifier.padding(22.dp)) {
            Text(
                text = reel.title,
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(enabled = reel.url != null) { reel.url?.let(uriHandler::openUri) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_untitled_play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = reel.ctaTitle.ifBlank { stringResource(R.string.apple_replay_highlight_reel) },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    Spacer(Modifier.height(22.dp))
}

@Composable
internal fun ReplayShareButton(sharing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled && !sharing) {
        if (sharing) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = Color.White,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ios_share),
                contentDescription = stringResource(R.string.apple_replay_share),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun ReplayEmptyMonth(month: AppleReplayPeriod) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = HomeContentInset),
    ) {
        Text(
            text = month.description ?: stringResource(R.string.apple_replay_no_listening),
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Section pieces
// ---------------------------------------------------------------------------------------------

@Composable
private fun replaySectionTitle(base: Int, period: AppleReplayPeriod): String {
    val suffix = when {
        period.isAllTime -> period.name
        period.isMonth -> null
        period.year != null -> period.year.toString()
        else -> null
    }
    return if (suffix != null) {
        stringResource(R.string.apple_replay_section_of, stringResource(base), suffix)
    } else {
        stringResource(base)
    }
}

private fun LazyListScope.replayArtistCards(
    title: String,
    items: List<AppleReplayArtist>,
    width: androidx.compose.ui.unit.Dp,
    navController: NavController,
    onSeeAll: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    item(key = "artists_title_$title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "artists_row_$title") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            itemsIndexed(items, key = { _, row -> row.artist.id }) { index, row ->
                ReplayArtistPoster(
                    title = row.artist.title,
                    subtitle = pluralStringResource(
                        R.plurals.apple_replay_minutes_count,
                        row.listenTimeInMinutes,
                        formatNumber(row.listenTimeInMinutes),
                    ),
                    artworkUrl = row.artist.artworkUrl,
                    width = width,
                    rank = index + 1,
                    onClick = { navController.navigate("apple_artist/${row.artist.id}") },
                )
            }
            if (onSeeAll != null) {
                item(key = "artists_all_$title") {
                    Box(
                        modifier = Modifier.height(width * 1.55f),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeViewAllCard(size = width, onClick = onSeeAll)
                    }
                }
            }
        }
    }
    item(key = "artists_end_$title") { Spacer(Modifier.height(22.dp)) }
}

@Composable
private fun ReplayArtistPoster(
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    width: androidx.compose.ui.unit.Dp,
    rank: Int?,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(width * 1.55f)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(interactionSource = null, indication = HomeCardHighlight, onClick = onClick),
    ) {
        AsyncImage(
            model = artworkUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.74f)),
                    ),
                ),
        )
        if (rank != null) {
            Text(
                text = rank.toString(),
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                // a white cover would swallow plain white numerals, so they carry their own shade
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.7f),
                        offset = Offset(0f, 2f),
                        blurRadius = 14f,
                    ),
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun LazyListScope.replayAlbumCards(
    title: String,
    items: List<AppleReplayAlbum>,
    size: androidx.compose.ui.unit.Dp,
    navController: NavController,
    onSeeAll: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    item(key = "albums_title_$title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "albums_row_$title") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            items(items, key = { it.album.id }) { row ->
                HomeCoverCard(
                    title = row.album.title,
                    subtitle = row.album.subtitle,
                    thumbnailUrl = row.album.artworkUrl,
                    size = size,
                    sharedElementKey = "album-${row.album.id}",
                    modifier = Modifier.clickable(
                        interactionSource = null,
                        indication = HomeCardHighlight,
                        onClick = { navController.navigate("album/${row.album.id}") },
                    ),
                )
            }
            if (onSeeAll != null) {
                item(key = "albums_all_$title") {
                    HomeViewAllCard(size = size, onClick = onSeeAll)
                }
            }
        }
    }
    item(key = "albums_end_$title") { Spacer(Modifier.height(22.dp)) }
}

private fun LazyListScope.replayPlaylistCards(
    title: String,
    items: List<AppleReplayPlaylist>,
    size: androidx.compose.ui.unit.Dp,
    navController: NavController,
    onSeeAll: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    item(key = "playlists_title_$title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "playlists_row_$title") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            items(items, key = { it.playlist.id }) { row ->
                HomeCoverCard(
                    title = row.playlist.title,
                    subtitle = row.playlist.subtitle,
                    thumbnailUrl = row.playlist.artworkUrl,
                    size = size,
                    modifier = Modifier.clickable(
                        interactionSource = null,
                        indication = HomeCardHighlight,
                        onClick = { navController.navigate("apple_playlist/${row.playlist.id}") },
                    ),
                )
            }
            if (onSeeAll != null) {
                item(key = "playlists_all_$title") {
                    HomeViewAllCard(size = size, onClick = onSeeAll)
                }
            }
        }
    }
    item(key = "playlists_end_$title") { Spacer(Modifier.height(22.dp)) }
}

private fun LazyListScope.replaySongGrid(
    title: String,
    songs: List<AppleReplaySong>,
    queueTitle: String,
    playerConnection: PlayerConnection,
    metadataId: String?,
    isPlaying: Boolean,
    navController: NavController,
    columnWidth: androidx.compose.ui.unit.Dp,
    onSeeAll: (() -> Unit)? = null,
) {
    if (songs.isEmpty()) return
    item(key = "songs_title_$title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "songs_grid_$title") {
        ReplayTrackGrid(
            rows = songs.mapIndexed { index, song ->
                ReplayGridRow(
                    song = song,
                    title = song.song.title,
                    subtitle = song.song.subtitle,
                    rank = index + 1,
                )
            },
            queueTitle = queueTitle,
            playerConnection = playerConnection,
            metadataId = metadataId,
            isPlaying = isPlaying,
            navController = navController,
            columnWidth = columnWidth,
            onSeeAll = onSeeAll,
        )
    }
    item(key = "songs_end_$title") { Spacer(Modifier.height(18.dp)) }
}

/** One row of a [ReplayTrackGrid]: the song, and the two lines this section wants over it. */
private data class ReplayGridRow(
    val song: AppleReplaySong,
    val title: String,
    val subtitle: String?,
    val rank: Int?,
)

/**
 * Home's Most Played shape, reused as-is: three song rows per column, the left column filled first,
 * the rest reached sideways with the same snap. The rows are the same [HomeTrackRow] Home draws.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ReplayTrackGrid(
    rows: List<ReplayGridRow>,
    queueTitle: String,
    playerConnection: PlayerConnection,
    metadataId: String?,
    isPlaying: Boolean,
    navController: NavController,
    columnWidth: androidx.compose.ui.unit.Dp,
    onSeeAll: (() -> Unit)? = null,
) {
    val shownRows = minOf(3, rows.size)
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val snapLayoutInfoProvider = remember(state) {
        com.mochyy.mochymusic.ui.utils.SnapLayoutInfoProvider(
            lazyGridState = state,
            positionInLayout = { _, _ -> 0f },
        )
    }
    val queue = rows.map { it.song.song }
    androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(
        state = state,
        rows = androidx.compose.foundation.lazy.grid.GridCells.Fixed(shownRows),
        flingBehavior = com.mochyy.mochymusic.ui.utils.rememberCardSnapFling(snapLayoutInfoProvider),
        contentPadding = PaddingValues(horizontal = HomeContentInset),
        horizontalArrangement = Arrangement.spacedBy(39.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(homeRowHeight() * shownRows + 6.dp * (shownRows - 1)),
    ) {
        gridItemsIndexed(rows, key = { index, row -> "song_${row.song.song.id}_$index" }) { index, row ->
            Box(modifier = Modifier.width(columnWidth)) {
                ReplayTrackRow(
                    rank = row.rank,
                    song = row.song,
                    title = row.title,
                    subtitle = row.subtitle,
                    queue = queue,
                    queueIndex = index,
                    queueTitle = queueTitle,
                    playerConnection = playerConnection,
                    metadataId = metadataId,
                    isPlaying = isPlaying,
                    navController = navController,
                )
            }
        }
        if (onSeeAll != null) {
            // the row's own "View all", the way Home's card rows end with their trailing tile
            item(key = "grid_view_all_$queueTitle") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .width(columnWidth)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onSeeAll)
                        .padding(horizontal = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.apple_view_all),
                        color = Color.White.copy(alpha = 0.86f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplayTrackRow(
    rank: Int?,
    song: AppleReplaySong,
    title: String? = null,
    subtitle: String?,
    queue: List<AppleSearchItem>,
    queueIndex: Int,
    queueTitle: String,
    playerConnection: PlayerConnection,
    metadataId: String?,
    isPlaying: Boolean,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    val item = song.song
    val active = metadataId == "AM_${item.id}"
    val menuState = LocalMenuState.current
    val plays = if (song.playCount > 0) {
        pluralStringResource(R.plurals.apple_replay_plays, song.playCount, formatNumber(song.playCount))
    } else {
        null
    }
    HomeTrackRow(
        thumbnailUrl = item.artworkUrl,
        title = title ?: item.title,
        subtitle = subtitle?.takeIf { it.isNotBlank() },
        isActive = active,
        isPlaying = active && isPlaying,
        rank = rank,
        trailing = plays?.let { text ->
            {
                Text(
                    text = text,
                    color = Color.White.copy(alpha = 0.5f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 2.dp),
                )
            }
        },
        onClick = {
            if (active) {
                playerConnection.togglePlayPause()
            } else {
                playerConnection.playQueue(
                    ListQueue(
                        title = queueTitle,
                        items = queue.map { it.asMediaItem() },
                        startIndex = queueIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)),
                    ),
                )
            }
        },
        onLongClick = {
            menuState.show {
                SongMenu(
                    originalSong = item.asSong(),
                    navController = navController,
                    onDismiss = menuState::dismiss,
                )
            }
        },
        onMoreClick = {
            menuState.show {
                SongMenu(
                    originalSong = item.asSong(),
                    navController = navController,
                    onDismiss = menuState::dismiss,
                )
            }
        },
        modifier = modifier,
    )
}

private fun LazyListScope.replayGenres(
    title: String,
    genres: List<AppleReplayGenre>,
    onSeeAll: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
) {
    if (genres.isEmpty()) return
    item(key = "genres_title_$title") { HomeSectionTitle(title, onClick = onSeeAll) }
    // Apple's own block: one card with the genre names stacked in big type, its share on the card
    item(key = "genres_card_$title") {
        ReplayGenresCard(genres = genres, onOpen = onSeeAll, onShare = onShare)
    }
    item(key = "genres_end_$title") { Spacer(Modifier.height(22.dp)) }
}

@Composable
private fun ReplayGenresCard(
    genres: List<AppleReplayGenre>,
    onOpen: (() -> Unit)?,
    onShare: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HomeContentInset)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF9A6440), Color(0xFF40261B), Color(0xFF1A120F)),
                ),
            )
            .then(
                if (onOpen != null) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = HomeCardHighlight,
                        onClick = onOpen,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 22.dp, top = 20.dp, end = 22.dp, bottom = 62.dp),
        ) {
            genres.take(6).forEach { genre ->
                Text(
                    text = genre.name,
                    color = Color.White,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onShare != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable(onClick = onShare),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ios_share),
                    contentDescription = stringResource(R.string.apple_replay_share),
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

private fun LazyListScope.replayArtistsByMonth(
    title: String,
    state: AppleReplayUiState,
    width: androidx.compose.ui.unit.Dp,
    navController: NavController,
    onSeeAll: (() -> Unit)? = null,
) {
    val rows = state.listeningMonths.mapNotNull { month ->
        state.monthSummaries[month.id]?.topArtists?.firstOrNull()?.let { month to it }
    }
    if (rows.isEmpty()) return
    item(key = "artists_by_month_title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "artists_by_month_row") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            items(rows, key = { it.first.id }) { (month, artist) ->
                ReplayArtistPoster(
                    title = artist.artist.title,
                    subtitle = "${monthShortName(month.month)} · ${stringResource(R.string.apple_replay_favourite)}",
                    artworkUrl = artist.artist.artworkUrl,
                    width = width,
                    rank = null,
                    onClick = { navController.navigate("apple_artist/${artist.artist.id}") },
                )
            }
            if (onSeeAll != null) {
                item(key = "artists_by_month_all") {
                    Box(
                        modifier = Modifier.height(width * 1.55f),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeViewAllCard(size = width, onClick = onSeeAll)
                    }
                }
            }
        }
    }
    item(key = "artists_by_month_end") { Spacer(Modifier.height(22.dp)) }
}

private fun LazyListScope.replaySongsByMonth(
    title: String,
    state: AppleReplayUiState,
    playerConnection: PlayerConnection,
    metadataId: String?,
    isPlaying: Boolean,
    navController: NavController,
    columnWidth: androidx.compose.ui.unit.Dp,
    onSeeAll: (() -> Unit)? = null,
) {
    val rows = state.listeningMonths.mapNotNull { month ->
        state.monthSummaries[month.id]?.topSongs?.firstOrNull()?.let { month to it }
    }
    if (rows.isEmpty()) return
    item(key = "songs_by_month_title") { HomeSectionTitle(title, onClick = onSeeAll) }
    // the same three-row grid as the year's top songs: the month is the title, the song the line under it
    item(key = "songs_by_month_grid") {
        ReplayTrackGrid(
            rows = rows.map { (month, song) ->
                ReplayGridRow(
                    song = song,
                    title = monthShortName(month.month),
                    subtitle = song.song.title,
                    rank = null,
                )
            },
            queueTitle = title,
            playerConnection = playerConnection,
            metadataId = metadataId,
            isPlaying = isPlaying,
            navController = navController,
            columnWidth = columnWidth,
            onSeeAll = onSeeAll,
        )
    }
    item(key = "songs_by_month_end") { Spacer(Modifier.height(18.dp)) }
}

private fun LazyListScope.replayAlbumsByMonth(
    title: String,
    state: AppleReplayUiState,
    size: androidx.compose.ui.unit.Dp,
    navController: NavController,
    onSeeAll: (() -> Unit)? = null,
) {
    val rows = state.listeningMonths.mapNotNull { month ->
        state.monthSummaries[month.id]?.topAlbums?.firstOrNull()?.let { month to it }
    }
    if (rows.isEmpty()) return
    item(key = "albums_by_month_title") { HomeSectionTitle(title, onClick = onSeeAll) }
    item(key = "albums_by_month_row") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            items(rows, key = { it.first.id }) { (month, album) ->
                HomeCoverCard(
                    title = album.album.title,
                    subtitle = "${monthShortName(month.month)} · ${album.album.subtitle.orEmpty()}",
                    thumbnailUrl = album.album.artworkUrl,
                    size = size,
                    sharedElementKey = "album-${album.album.id}",
                    modifier = Modifier.clickable(
                        interactionSource = null,
                        indication = HomeCardHighlight,
                        onClick = { navController.navigate("album/${album.album.id}") },
                    ),
                )
            }
            if (onSeeAll != null) {
                item(key = "albums_by_month_all") {
                    HomeViewAllCard(size = size, onClick = onSeeAll)
                }
            }
        }
    }
    item(key = "albums_by_month_end") { Spacer(Modifier.height(22.dp)) }
}

private fun LazyListScope.replayMilestones(
    milestones: List<AppleReplayMilestone>,
    size: androidx.compose.ui.unit.Dp,
    onSeeAll: (() -> Unit)? = null,
) {
    if (milestones.isEmpty()) return
    item(key = "milestones_title") {
        HomeSectionTitle(stringResource(R.string.apple_replay_milestones), onClick = onSeeAll)
    }
    item(key = "milestones_row") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = HomeContentInset),
            horizontalArrangement = Arrangement.spacedBy(HomeCardSpacing),
        ) {
            items(milestones, key = { it.id }) { milestone ->
                HomeCoverCard(
                    title = milestoneTitle(milestone),
                    subtitle = milestone.dateReached,
                    thumbnailUrl = AppleCovers.sized(milestone.artworkUrl, (size.value * 2).toInt()),
                    size = size,
                )
            }
            if (onSeeAll != null) {
                item(key = "milestones_all") {
                    HomeViewAllCard(size = size, onClick = onSeeAll)
                }
            }
        }
    }
    item(key = "milestones_end") { Spacer(Modifier.height(22.dp)) }
}

private fun LazyListScope.replayPlaylistFooter(
    playlist: AppleSearchItem?,
    navController: NavController,
) {
    if (playlist == null) return
    item(key = "replay_playlist_title") {
        HomeSectionTitle(playlist.title)
    }
    item(key = "replay_playlist_row") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = HomeContentInset, vertical = 4.dp)
                .clickable(
                    interactionSource = null,
                    indication = HomeCardHighlight,
                ) { navController.navigate("apple_playlist/${playlist.id}") },
        ) {
            AsyncImage(
                model = playlist.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.title,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = playlist.subtitle.orEmpty(),
                    color = Color.White.copy(alpha = 0.56f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun milestoneTitle(milestone: AppleReplayMilestone): String {
    val value = milestone.value.toLongOrNull()?.let { formatNumber(it.toInt()) } ?: milestone.value
    return stringResource(
        when (milestone.kind) {
            "listen-time" -> R.string.apple_replay_milestone_minutes
            "song" -> R.string.apple_replay_milestone_songs
            "artist" -> R.string.apple_replay_milestone_artists
            "album" -> R.string.apple_replay_milestone_albums
            "playlist" -> R.string.apple_replay_milestone_playlists
            "station" -> R.string.apple_replay_milestone_stations
            "genre" -> R.string.apple_replay_milestone_genres
            else -> R.string.apple_replay_milestone_other
        },
        value,
    )
}

private fun monthShortName(month: Int?): String = when (month) {
    1 -> "Jan"
    2 -> "Feb"
    3 -> "Mar"
    4 -> "Apr"
    5 -> "May"
    6 -> "Jun"
    7 -> "Jul"
    8 -> "Aug"
    9 -> "Sept"
    10 -> "Oct"
    11 -> "Nov"
    12 -> "Dec"
    else -> ""
}

private fun formatNumber(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)
