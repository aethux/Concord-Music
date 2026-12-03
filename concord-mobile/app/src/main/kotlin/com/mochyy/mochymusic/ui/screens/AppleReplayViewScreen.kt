// Concord: new — a Replay section's see-all page, the one behind every title's chevron.
//
// Apple answers `…/view/top-songs` (and each sibling) with one flat list: a page title in
// `attributes` and up to 100 ranked rows. The page is Mochy's own row list, the same Home track
// rows the Replay year tab uses, with the number, the cover and the one number that section counts.
package com.mochyy.mochymusic.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.LocalPlayerAwareWindowInsets
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.applesync.AppleCovers
import com.mochyy.mochymusic.applesync.AppleReplayAlbum
import com.mochyy.mochymusic.applesync.AppleReplayArtist
import com.mochyy.mochymusic.applesync.AppleReplayGenre
import com.mochyy.mochymusic.applesync.AppleReplayMilestone
import com.mochyy.mochymusic.applesync.AppleReplayPlaylist
import com.mochyy.mochymusic.applesync.AppleReplaySong
import com.mochyy.mochymusic.applesync.AppleReplayView
import com.mochyy.mochymusic.playback.PlayerConnection
import com.mochyy.mochymusic.playback.queues.ListQueue
import com.mochyy.mochymusic.ui.component.BoneColor
import com.mochyy.mochymusic.ui.component.ItemThumbnail
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.RemoteFocus
import com.mochyy.mochymusic.ui.component.detail.PillContent
import com.mochyy.mochymusic.ui.component.detail.PillFill
import com.mochyy.mochymusic.ui.component.detail.PillLabelStyle
import com.mochyy.mochymusic.ui.component.detail.PlayPill
import com.mochyy.mochymusic.ui.component.detail.PlaylistInset
import com.mochyy.mochymusic.ui.component.detail.TrackShape
import com.mochyy.mochymusic.ui.component.detail.TrackSubtitleStyle
import com.mochyy.mochymusic.ui.component.detail.TrackTitleStyle
import com.mochyy.mochymusic.ui.component.pressBounce
import com.mochyy.mochymusic.ui.menu.SongMenu
import com.mochyy.mochymusic.ui.player.asMediaItem
import com.mochyy.mochymusic.ui.player.asSong
import com.mochyy.mochymusic.viewmodels.AppleReplayViewViewModel
import java.text.NumberFormat
import java.util.Locale

@Composable
fun AppleReplayViewScreen(
    navController: NavController,
    viewModel: AppleReplayViewViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    // the section's title first, Apple's own heading once the read lands
    val title = state.view?.title?.takeIf { it.isNotBlank() } ?: viewModel.title
    val share = rememberReplayShareState()
    ReplayShareSheetHost(share)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AppleBrowseTopBar(
            title = title,
            navController = navController,
            actions = {
                // only the pages Apple makes a card for carry the share mark
                if (viewModel.hasOwnShareCard) {
                    ReplayShareButton(
                        sharing = share.sharing,
                        enabled = true,
                        onClick = { share.share(title) { viewModel.shareUrl() } },
                    )
                }
            },
        )
        when {
            state.signedOut -> Box(Modifier.fillMaxSize()) {
                ShelfNotice(text = stringResource(R.string.apple_write_signed_out))
            }
            state.loading -> Box(Modifier.fillMaxSize()) {
                ShelfNotice(text = stringResource(R.string.apple_shelf_loading))
            }
            state.failed || state.view == null -> Box(Modifier.fillMaxSize()) {
                ShelfNotice(
                    text = stringResource(R.string.apple_shelf_empty),
                    action = stringResource(R.string.home_apple_retry),
                    onAction = viewModel::retry,
                )
            }
            else -> ReplayViewList(view = state.view!!, navController = navController)
        }
    }
}

@Composable
private fun ReplayViewList(view: AppleReplayView, navController: NavController) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val metadata by playerConnection.mediaMetadata.collectAsState()
    val isPlaying by playerConnection.isEffectivelyPlaying.collectAsState()

    val songs = view.songs
    val bottomInset = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    // the number gutter grows with the list, so 17 and 100 are not clipped to one digit
    fun rankGutter(count: Int): androidx.compose.ui.unit.Dp = when {
        count >= 100 -> 40.dp
        count >= 10 -> 30.dp
        else -> 24.dp
    }
    val songQueue = when {
        songs.isNotEmpty() -> songs.map { it.song }
        view.monthSongs.isNotEmpty() -> view.monthSongs.map { it.value.song }
        else -> emptyList()
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 24.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (songQueue.isNotEmpty()) {
            item(key = "play_actions") {
                ReplayPlayActions(
                    onPlay = {
                        playerConnection.player.shuffleModeEnabled = false
                        playerConnection.playQueue(
                            ListQueue(
                                title = view.title,
                                items = songQueue.map { it.asMediaItem() },
                                startIndex = 0,
                            ),
                        )
                    },
                    onShuffle = {
                        playerConnection.player.shuffleModeEnabled = true
                        playerConnection.playQueue(
                            ListQueue(
                                title = view.title,
                                items = songQueue.map { it.asMediaItem() },
                                startIndex = 0,
                            ),
                        )
                    },
                )
            }
        }
        itemsIndexed(songs, key = { index, row -> "song_${row.song.id}_$index" }) { index, row ->
            PlayableReplayRow(
                rank = index + 1,
                rankWidth = rankGutter(songs.size),
                song = row,
                songs = songs,
                queueTitle = view.title,
                index = index,
                playerConnection = playerConnection,
                metadataId = metadata?.id,
                isPlaying = isPlaying,
                navController = navController,
            )
        }
        itemsIndexed(view.monthSongs, key = { index, row -> "month_song_${row.value.song.id}_$index" }) { index, row ->
            PlayableReplayRow(
                rank = index + 1,
                rankWidth = rankGutter(view.monthSongs.size),
                song = row.value,
                songs = view.monthSongs.map { it.value },
                queueTitle = view.title,
                index = index,
                playerConnection = playerConnection,
                metadataId = metadata?.id,
                isPlaying = isPlaying,
                navController = navController,
                label = row.month,
            )
        }
        itemsIndexed(view.monthArtists, key = { index, row -> "month_artist_${row.value.artist.id}_$index" }) { index, row ->
            ReplayViewRow(
                rank = index + 1,
                rankWidth = rankGutter(view.monthArtists.size),
                label = row.month,
                title = row.value.artist.title,
                subtitle = null,
                artworkUrl = row.value.artist.artworkUrl,
                circular = true,
                trailing = pluralStringResource(
                    R.plurals.apple_replay_minutes_count,
                    row.value.listenTimeInMinutes,
                    formatNumber(row.value.listenTimeInMinutes),
                ),
                onClick = { navController.navigate("apple_artist/${row.value.artist.id}") },
            )
        }
        itemsIndexed(view.monthAlbums, key = { index, row -> "month_album_${row.value.album.id}_$index" }) { index, row ->
            ReplayViewRow(
                rank = index + 1,
                rankWidth = rankGutter(view.monthAlbums.size),
                label = row.month,
                title = row.value.album.title,
                subtitle = null,
                artworkUrl = row.value.album.artworkUrl,
                trailing = pluralStringResource(
                    R.plurals.apple_replay_minutes_count,
                    row.value.listenTimeInMinutes,
                    formatNumber(row.value.listenTimeInMinutes),
                ),
                onClick = { navController.navigate("apple_album/${row.value.album.id}") },
            )
        }
        itemsIndexed(view.artists, key = { index, row -> "artist_${row.artist.id}_$index" }) { index, row ->
            ArtistViewRow(index + 1, rankGutter(view.artists.size), row, navController)
        }
        itemsIndexed(view.albums, key = { index, row -> "album_${row.album.id}_$index" }) { index, row ->
            AlbumViewRow(index + 1, rankGutter(view.albums.size), row, navController)
        }
        itemsIndexed(view.playlists, key = { index, row -> "playlist_${row.playlist.id}_$index" }) { index, row ->
            PlaylistViewRow(index + 1, rankGutter(view.playlists.size), row, navController)
        }
        itemsIndexed(view.genres, key = { index, row -> "genre_${row.name}_$index" }) { index, row ->
            GenreViewRow(index + 1, rankGutter(view.genres.size), row)
        }
        itemsIndexed(view.milestones, key = { index, row -> "milestone_${row.id}_$index" }) { index, row ->
            MilestoneViewRow(index + 1, rankGutter(view.milestones.size), row)
        }
    }
}

@Composable
private fun PlayableReplayRow(
    rank: Int,
    rankWidth: androidx.compose.ui.unit.Dp,
    song: AppleReplaySong,
    songs: List<AppleReplaySong>,
    queueTitle: String,
    index: Int,
    playerConnection: PlayerConnection,
    metadataId: String?,
    isPlaying: Boolean,
    navController: NavController,
    label: String? = null,
) {
    val item = song.song
    val active = metadataId == "AM_${item.id}"
    val menuState = LocalMenuState.current
    val plays = if (song.playCount > 0) {
        pluralStringResource(R.plurals.apple_replay_plays, song.playCount, formatNumber(song.playCount))
    } else {
        null
    }
    val openMenu = {
        menuState.show {
            SongMenu(
                originalSong = item.asSong(),
                navController = navController,
                onDismiss = menuState::dismiss,
            )
        }
    }
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        label = label,
        title = item.title,
        // Apple's by-month song page is the month and the song, nothing under it
        subtitle = if (label == null) item.subtitle else null,
        artworkUrl = item.artworkUrl,
        trailing = plays,
        isActive = active,
        isPlaying = active && isPlaying,
        onClick = {
            if (active) {
                playerConnection.togglePlayPause()
            } else {
                playerConnection.playQueue(
                    ListQueue(
                        title = queueTitle,
                        items = songs.map { it.song.asMediaItem() },
                        startIndex = index.coerceIn(0, (songs.size - 1).coerceAtLeast(0)),
                    ),
                )
            }
        },
        onLongClick = openMenu,
        onMoreClick = openMenu,
    )
}

@Composable
private fun ArtistViewRow(
    rank: Int,
    rankWidth: androidx.compose.ui.unit.Dp,
    row: AppleReplayArtist, navController: NavController) {
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        title = row.artist.title,
        subtitle = null,
        artworkUrl = row.artist.artworkUrl,
        circular = true,
        trailing = pluralStringResource(
            R.plurals.apple_replay_minutes_count,
            row.listenTimeInMinutes,
            formatNumber(row.listenTimeInMinutes),
        ),
        onClick = { navController.navigate("apple_artist/${row.artist.id}") },
    )
}

@Composable
private fun AlbumViewRow(
    rank: Int,
    rankWidth: androidx.compose.ui.unit.Dp,
    row: AppleReplayAlbum, navController: NavController) {
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        title = row.album.title,
        subtitle = listOfNotNull(
            row.album.subtitle?.takeIf { it.isNotBlank() },
            pluralStringResource(
                R.plurals.apple_replay_minutes_count,
                row.listenTimeInMinutes,
                formatNumber(row.listenTimeInMinutes),
            ),
        ).joinToString(" · "),
        artworkUrl = row.album.artworkUrl,
        onClick = { navController.navigate("apple_album/${row.album.id}") },
    )
}

@Composable
private fun PlaylistViewRow(
    rank: Int,
    rankWidth: androidx.compose.ui.unit.Dp,
    row: AppleReplayPlaylist, navController: NavController) {
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        title = row.playlist.title,
        subtitle = listOfNotNull(
            row.playlist.subtitle?.takeIf { it.isNotBlank() },
            if (row.playCount > 0) {
                pluralStringResource(R.plurals.apple_replay_plays, row.playCount, formatNumber(row.playCount))
            } else {
                null
            },
        ).joinToString(" · "),
        artworkUrl = row.playlist.artworkUrl,
        onClick = { navController.navigate("apple_playlist/${row.playlist.id}") },
    )
}

@Composable
private fun GenreViewRow(rank: Int, rankWidth: androidx.compose.ui.unit.Dp, row: AppleReplayGenre) {
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        title = row.name,
        subtitle = null,
        artworkUrl = AppleCovers.sized(row.artworkUrl, 120),
        trailing = pluralStringResource(
            R.plurals.apple_replay_minutes_count,
            row.listenTimeInMinutes,
            formatNumber(row.listenTimeInMinutes),
        ),
    )
}

@Composable
private fun MilestoneViewRow(rank: Int, rankWidth: androidx.compose.ui.unit.Dp, row: AppleReplayMilestone) {
    val value = row.value.toLongOrNull()?.let { formatNumber(it.toInt()) } ?: row.value
    ReplayViewRow(
        rank = rank,
        rankWidth = rankWidth,
        title = stringResource(
            when (row.kind) {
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
        ),
        subtitle = row.dateReached,
        artworkUrl = AppleCovers.sized(row.artworkUrl, 180),
    )
}

/**
 * One row of a see-all page, on the app's own track-list metrics: a 39 dp cover with the 9 dp
 * vertical breathing room every library and playlist list has, the rank in a narrow gutter, and
 * the one number this section counts just before the menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReplayViewRow(
    rank: Int,
    rankWidth: androidx.compose.ui.unit.Dp = 30.dp,
    label: String? = null,
    title: String,
    subtitle: String?,
    artworkUrl: String?,
    trailing: String? = null,
    circular: Boolean = false,
    isActive: Boolean = false,
    isPlaying: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onMoreClick: (() -> Unit)? = null,
) {
    val shape: Shape = if (circular) CircleShape else TrackShape
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = null,
                indication = if (onClick != null) RemoteFocus else null,
                enabled = onClick != null,
                onClick = { onClick?.invoke() },
                onLongClick = onLongClick,
            )
            .padding(start = PlaylistInset, end = 24.dp, top = 9.dp, bottom = 9.dp),
    ) {
        Text(
            text = rank.toString(),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .width(rankWidth)
                .padding(end = 8.dp),
        )
        Box(
            modifier = Modifier
                .size(39.dp)
                .clip(shape)
                .background(BoneColor),
        ) {
            ItemThumbnail(
                thumbnailUrl = artworkUrl,
                isActive = isActive,
                isPlaying = isPlaying,
                shape = shape,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 11.dp),
        ) {
            if (!label.isNullOrBlank()) {
                // Apple's own by-month page sets the month above the pick, in small caps
                Text(
                    text = label.uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = TextUnit(0.06f, TextUnitType.Em),
                    color = Color.White.copy(alpha = 0.45f),
                    maxLines = 1,
                )
            }
            Text(
                text = title,
                style = TrackTitleStyle,
                color = Color.White.copy(alpha = if (isActive) 1f else 0.94f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = TrackSubtitleStyle,
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Text(
                text = trailing,
                color = Color.White.copy(alpha = 0.5f),
                style = TrackSubtitleStyle,
                maxLines = 1,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        if (onMoreClick != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMoreClick),
            ) {
                Icon(
                    painter = painterResource(R.drawable.more_horiz),
                    contentDescription = stringResource(R.string.more_options),
                    tint = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private fun formatNumber(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)


/** Apple's two actions under a song page's title: play the list, or play it shuffled. */
@Composable
private fun ReplayPlayActions(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PlaylistInset, end = 24.dp, top = 8.dp, bottom = 12.dp),
    ) {
        PlayPill(isPlaying = false, onClick = onPlay)
        ShufflePill(onClick = onShuffle)
    }
}

@Composable
private fun ShufflePill(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .pressBounce(interaction)
            .height(33.dp)
            .clip(RoundedCornerShape(50))
            .background(PillFill)
            .clickable(interactionSource = interaction, indication = RemoteFocus, onClick = onClick)
            .padding(start = 17.dp, end = 17.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.shuffle),
            contentDescription = null,
            tint = PillContent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = stringResource(R.string.shuffle),
            style = PillLabelStyle,
            color = PillContent,
        )
    }
}
