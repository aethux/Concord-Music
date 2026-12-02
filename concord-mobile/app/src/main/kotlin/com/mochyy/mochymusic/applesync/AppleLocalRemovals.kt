// Concord: new — the songs this phone has just taken out of the Apple library.
//
// Why this exists (the "swipe leaves, then the row comes back" bug):
//
// Every app open starts a full sync, and that sync holds the library read it took when it began.
// A removal is a DELETE that answers in a few hundred milliseconds, but the import from that read
// runs seconds later and still has the song in its list — so it stamped the song straight back into
// the library and the row reappeared until the *next* refresh, which finally saw Apple without it.
//
// A removal is written locally first (the row leaves at once) and marked here. The import checks the
// marker before it puts a song back, so a read that is older than the delete cannot undo it. The
// marker expires on its own: if Apple never actually dropped the song, the next full refresh is
// allowed to bring it back, which is the honest outcome. It is also cleared when the person adds the
// song here again, or when the write fails and the row is restored.
package com.mochyy.mochymusic.applesync

import java.util.concurrent.ConcurrentHashMap

internal object AppleLocalRemovals {

    /**
     * How long a removal is trusted over a library read. Long enough to outlive the sync that was
     * running when the swipe happened; short enough that a delete Apple silently ignored does not
     * keep the song hidden for the rest of the day.
     */
    private const val WindowMs = 10 * 60_000L

    /** song id (`AM_…`) -> when it was taken out. */
    private val removedAt = ConcurrentHashMap<String, Long>()

    /** Records a removal that is about to be written, or was just written, locally. */
    fun mark(songId: String) {
        val now = System.currentTimeMillis()
        prune(now)
        removedAt[songId] = now
    }

    /** The removal was undone — the write failed, the row came back, or the song was added again. */
    fun clear(songId: String) {
        removedAt.remove(songId)
    }

    /** True while an import must not put [songId] back into the library. */
    fun isPending(songId: String): Boolean {
        val at = removedAt[songId] ?: return false
        if (System.currentTimeMillis() - at > WindowMs) {
            removedAt.remove(songId, at)
            return false
        }
        return true
    }

    private fun prune(now: Long) {
        removedAt.entries.removeIf { now - it.value > WindowMs }
    }
}
