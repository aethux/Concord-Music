package com.mochyy.mochymusic.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.mochyy.mochymusic.LocalDatabase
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
