// QueuePrompt.kt
//
// Concord: Apple's question before a new queue takes over one that is already playing — Clear
// queue, Play next, or Cancel. Only the UI-facing PlayerConnection asks; the service's own queue
// changes (the next track, a fallback, a restore) must never stop to ask anything.

package com.mochyy.mochymusic.playback

import com.mochyy.mochymusic.playback.queues.Queue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object QueuePrompt {
    /** A play the person asked for, waiting on their answer. */
    data class Request(val queue: Queue, val shuffle: Boolean)

    private val _pending = MutableStateFlow<Request?>(null)
    val pending = _pending.asStateFlow()

    /** True while the sheet's own answer is being carried out, so it doesn't ask again. */
    @Volatile
    var answering = false

    fun ask(queue: Queue, shuffle: Boolean) {
        _pending.value = Request(queue, shuffle)
    }

    fun take(): Request? {
        val request = _pending.value
        _pending.value = null
        return request
    }

    fun dismiss() {
        _pending.value = null
    }
}