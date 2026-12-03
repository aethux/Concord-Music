// Concord: new — the catalogue id behind an Apple *library* artist (`r.…`).
//
// A library artist's own page is opened by its `r.` id, but Apple's catalogue page needs the
// numeric catalogue id. Apple often answers the `include=catalog` relationship empty (Adele did),
// which used to mean a name search on the way into the page. The sync now records the mapping once,
// from the catalogue copies of the artist's own songs, and the page opens from the local answer.
package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.applesync.db.AppleStateEntity
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object ArtistCatalogIds {

    private const val KEY = "artist_catalog_ids"
    private val known = ConcurrentHashMap<String, String>()
    private val mutex = Mutex()
    private var loaded = false

    suspend fun load(context: Context) {
        if (loaded) return
        mutex.withLock {
            if (loaded) return
            val entry = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    ApplePlaylistEntryPoint::class.java,
                )
            }.getOrNull()
            val raw = entry?.let { runCatching { it.dao().state(KEY) }.getOrNull() }
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val root = JSONObject(raw)
                    root.keys().forEach { libraryId ->
                        root.optString(libraryId).takeIf { it.isNotBlank() }?.let { known[libraryId] = it }
                    }
                }
            }
            loaded = true
        }
    }

    suspend fun get(context: Context, libraryArtistId: String): String? {
        load(context)
        return known[libraryArtistId]
    }

    /** A copy of what is known, for the import's one batched read of the missing ones. */
    suspend fun all(context: Context): Map<String, String> {
        load(context)
        return known.toMap()
    }

    suspend fun remember(context: Context, entries: Map<String, String>) {
        if (entries.isEmpty()) return
        load(context)
        mutex.withLock {
            var added = false
            entries.forEach { (libraryId, catalogId) ->
                if (catalogId.isNotBlank() && known.put(libraryId, catalogId) == null) added = true
            }
            if (!added) return
            val entry = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    ApplePlaylistEntryPoint::class.java,
                )
            }.getOrNull() ?: return
            val root = JSONObject()
            known.forEach { (libraryId, catalogId) -> root.put(libraryId, catalogId) }
            runCatching { entry.dao().saveState(AppleStateEntity(KEY, root.toString())) }
        }
    }
}
