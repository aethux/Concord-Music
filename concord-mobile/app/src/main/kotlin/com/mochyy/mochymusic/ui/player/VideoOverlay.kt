// Concord: new — one door to "show this song's video over the cover".
//
// The player's video overlay is its own state (`seeVideo` in BottomSheetPlayer), which the chevron
// menu could toggle but nothing else could reach. The song menu's picker, the player's picker and
// the full-video picker all showed the video by *queueing* a YouTube item, which replaced the
// queue — the reason "switch to video" emptied it.
//
// Turning the overlay on is all those callers need: the pick is already saved by the picker, and the
// overlay reads it (SongEdits) to decide which video to show. Nothing about the queue changes.
package com.mochyy.mochymusic.ui.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object VideoOverlay {
    private val _requests = MutableStateFlow(0L)

    /** Bumped by [show]; the player turns its overlay on for each new value. */
    val requests = _requests.asStateFlow()

    fun show() {
        _requests.value++
    }
}