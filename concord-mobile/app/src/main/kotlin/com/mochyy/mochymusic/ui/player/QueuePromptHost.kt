// QueuePromptHost.kt
//
// Concord: the sheet behind PlayerConnection.playQueue's question — Clear queue / Play next, and
// swiping it away cancels. No dialogs anywhere in this app; this uses the same popup sheet every
// menu uses, so it looks and moves like the rest.

package com.mochyy.mochymusic.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.LocalPlayerConnection
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.playback.QueuePrompt
import com.mochyy.mochymusic.extensions.toMediaItem
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.player.menu.MenuRow
import com.mochyy.mochymusic.ui.theme.InterFontFamily
import kotlinx.coroutines.launch

@Composable
fun QueuePromptHost() {
    val connection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val request by QueuePrompt.pending.collectAsState()
    val scope = rememberCoroutineScope()
    val ask = request ?: return

    // one sheet per request: swiping it away is Cancel, and clears the pending play with it
    LaunchedEffect(ask) {
        val handle = arrayOfNulls<PopupSheetHandle>(1)
        handle[0] = menuState.showWithHandle(onClosed = { QueuePrompt.dismiss() }) {
            QueuePromptSheet(
                onPlayNext = {
                    QueuePrompt.dismiss()
                    handle[0]?.dismiss()
                    scope.launch {
                        val item = ask.firstSong() ?: return@launch
                        // exactly the menu's own "Play next"
                        connection.playNext(item)
                    }
                },
                onPlayNow = {
                    QueuePrompt.dismiss()
                    handle[0]?.dismiss()
                    scope.launch {
                        // the queue stays: queue the song the app's own way, then jump to it
                        val item = ask.firstSong() ?: return@launch
                        connection.playNext(item)
                        connection.player.seekToNext()
                    }
                },
                onClear = {
                    QueuePrompt.dismiss()
                    handle[0]?.dismiss()
                    QueuePrompt.answering = true
                    try {
                        connection.playQueue(ask.queue, ask.shuffle, ask = false)
                    } finally {
                        QueuePrompt.answering = false
                    }
                },
            )
        }
    }
}

/**
 * The song the tapped play would have started: the queue's own preload when it has one (no network),
 * otherwise the first item the queue resolves to.
 */
private suspend fun QueuePrompt.Request.firstSong(): androidx.media3.common.MediaItem? {
    // a list already carries the exact items and where the tap landed
    (queue as? com.mochyy.mochymusic.playback.queues.ListQueue)?.let { list ->
        return list.items.getOrNull(list.startIndex) ?: list.items.firstOrNull()
    }
    queue.preloadItem?.let { return it.toMediaItem() }
    return runCatching { queue.getInitialStatus() }
        .getOrNull()
        ?.let { status -> status.items.getOrNull(status.mediaItemIndex) ?: status.items.firstOrNull() }
}

@Composable
private fun QueuePromptSheet(
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(top = 6.dp, bottom = 18.dp),
    ) {
        Text(
            text = stringResource(R.string.queue_prompt_title),
            color = Color.White,
            fontFamily = InterFontFamily,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(14.dp))
        // play for "play now" (sized down: that glyph fills its box while the others are padded),
        // the play-next arrow every menu uses, and the bin for replacing the queue
        MenuRow(
            icon = R.drawable.play,
            iconSize = 16.dp,
            title = stringResource(R.string.queue_prompt_now),
            onClick = onPlayNow,
        )
        Spacer(Modifier.height(8.dp))
        MenuRow(
            icon = R.drawable.playlist_play,
            title = stringResource(R.string.queue_prompt_next),
            onClick = onPlayNext,
        )
        Spacer(Modifier.height(8.dp))
        MenuRow(
            icon = R.drawable.delete,
            title = stringResource(R.string.queue_prompt_clear),
            onClick = onClear,
        )
    }
}