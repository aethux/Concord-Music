// Concord: new — one batch of mark reads for a whole screen instead of a Room flow per row.
package com.mochyy.mochymusic.utils

import com.mochyy.mochymusic.db.MusicDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Rows ask once; the ids collected in a few milliseconds are read in one query and kept until a
 * write invalidates them. This replaced a live Room `Flow` per row, which on a library list meant
 * thousands of cursors and recompositions.
 */
object SongMarksCache {

    data class Marks(val favourite: Boolean, val saved: Boolean)

    private val cache = ConcurrentHashMap<String, Marks>()
    private val pending: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version
    private var job: Job? = null

    fun get(songId: String): Marks? = cache[songId]

    /** Adds an id to the next batch; a no-op when it is already known or waiting. */
    fun request(database: MusicDatabase, songId: String) {
        if (cache.containsKey(songId)) return
        if (!pending.add(songId)) return
        if (job == null) {
            job = scope.launch {
                delay(40)
                flush(database)
            }
        }
    }

    private suspend fun flush(database: MusicDatabase) {
        val ids = synchronized(pending) {
            pending.toList().also { pending.clear() }
        }
        if (ids.isNotEmpty()) {
            val rows = runCatching { database.songMarks(ids) }.getOrDefault(emptyList())
            val found = rows.associateBy { it.id }
            ids.forEach { id ->
                val row = found[id]
                cache[id] = if (row == null) {
                    Marks(favourite = false, saved = false)
                } else {
                    Marks(favourite = row.liked == 1L, saved = row.inLibrary != null)
                }
            }
            _version.value++
        }
        job = null
        // an id requested while this batch ran waits for the next one
        if (pending.isNotEmpty()) {
            job = scope.launch {
                delay(40)
                flush(database)
            }
        }
    }

    /** A write changed this row: drop it, so the next draw reads the truth. */
    fun invalidate(songId: String) {
        cache.remove(songId)
        _version.value++
    }

    fun update(songId: String, favourite: Boolean, saved: Boolean) {
        cache[songId] = Marks(favourite, saved)
        _version.value++
    }

    fun invalidateAll() {
        cache.clear()
        _version.value++
    }
}
