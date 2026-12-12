// Concord: new — the two sidecar reads playback makes.
//
// Playback must not hold the whole sidecar DAO (see AppleRematchStore), so this is the narrow shape
// it gets instead: the recording pinned for a row, and the ids the repair needs to find another one.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.applesync.db.AppleRematchEntity

interface ApplePlaybackPins {

    /** The ids the Apple sidecars already know for a row, without a network read. */
    data class Known(
        val isrc: String? = null,
        val youtubeId: String? = null,
    )

    /** The recording pinned for [songId], when one was found or picked. */
    suspend fun pin(songId: String): AppleRematchEntity?

    suspend fun savePin(row: AppleRematchEntity)

    /** What the sidecars know about [songId] before anything is asked of Apple. */
    suspend fun known(songId: String): Known
}