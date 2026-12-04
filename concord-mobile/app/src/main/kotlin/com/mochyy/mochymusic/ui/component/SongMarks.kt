package com.mochyy.mochymusic.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mochyy.mochymusic.LocalDatabase
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.db.entities.isInLibrary

/**
 * Concord: the two marks a song row can wear, read from the stored row rather than the copy handed
 * in. Search results and shelves are built from API answers and carry no stamps, which is why a
 * favourited song could show as neither.
 *
 * The first is "favourited", the second "in the library".
 */
@Composable
fun rememberStoredSongMarks(songId: String?): Pair<Boolean, Boolean> {
    val database = LocalDatabase.current
    val version by com.mochyy.mochymusic.utils.SongMarksCache.version.collectAsState()
    if (songId.isNullOrBlank()) return false to false
    // version in the key: after a write invalidates the id, this asks again for the fresh row
    LaunchedEffect(songId, version) { com.mochyy.mochymusic.utils.SongMarksCache.request(database, songId) }
    val marks = remember(songId, version) { com.mochyy.mochymusic.utils.SongMarksCache.get(songId) }
    return marks?.let { it.favourite to it.saved } ?: (false to false)
}

/**
 * The row mark itself: a filled heart when loved, the library tick when saved and not loved, and
 * nothing otherwise. One composable so every list draws the same two shapes.
 */
@Composable
fun SongMark(favourite: Boolean, saved: Boolean, modifier: Modifier = Modifier) {
    when {
        favourite -> Icon(
            painter = painterResource(R.drawable.favorite),
            contentDescription = stringResource(R.string.favourite),
            tint = MaterialTheme.colorScheme.error,
            modifier = modifier.size(16.dp),
        )
        saved -> Icon(
            painter = painterResource(R.drawable.library_add_check),
            contentDescription = stringResource(R.string.apple_search_in_library),
            tint = Color.White.copy(alpha = 0.6f),
            modifier = modifier.size(16.dp),
        )
    }
}
