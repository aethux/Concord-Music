package com.mochyy.mochymusic.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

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
    val marks by remember(songId) {
        if (songId.isNullOrBlank()) {
            flowOf(false to false)
        } else {
            database.song(songId).map { row -> (row?.song?.liked == true) to (row?.song?.isInLibrary() == true) }
        }
    }.collectAsState(initial = false to false)
    return marks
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
