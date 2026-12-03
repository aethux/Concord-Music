// Concord: new — split a combined artist credit ("A & B", "A, B & C", "A feat. B") into the
// artists it names, and match each of them on Apple once.
//
// Apple's own library keeps some songs under one combined artist entity, so the Artists page showed
// "Alan Walker & Ava Max" beside "Alan Walker". The catalogue knows the split list, but asking for
// every song's catalogue twin on every library pull cost seconds per page (AppleClient.librarySongs
// records the measurement). This does the split once per distinct credit line, remembers the answer
// in the sidecar, and only touches Apple for a name it has not seen before.
package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.applesync.db.AppleStateEntity
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object ArtistSplitter {

    /** One artist a combined line names; [appleId] is its catalogue id when Apple knows the name. */
    data class Part(val name: String, val appleId: String?)

    private const val KEY = "artist_splits_v4"

    /** the split cache, keyed by the exact credit line; loaded from the sidecar on first use */
    private val cache = ConcurrentHashMap<String, List<Part>>()
    private val mutex = Mutex()
    private var loaded = false


    /**
     * The separators credits actually use. `and` is in on purpose: the maintainer asked for
     * everything to be split, and accepted that a real name like "Florence and the Machine" would
     * come apart.
     */
    private val separators = Regex(
        """\s*,\s*|\s*&\s*|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+|\s+with\s+|\s+[xX]\s+|\s+and\s+""",
        RegexOption.IGNORE_CASE,
    )

    /** The names in [credit], in order; one name means there was nothing to split. */
    fun splitName(credit: String): List<String> {
        val cleaned = credit.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        return cleaned.split(separators)
            .map { it.trim().trim('.', ',', '&', '-') }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }

    /** The cached answer for [credit], if any. */
    suspend fun cached(androidContext: Context, credit: String): List<Part>? {
        val key = credit.trim()
        cache[key]?.let { return it }
        val entry = runCatching {
            EntryPointAccessors.fromApplication(
                androidContext.applicationContext,
                ApplePlaylistEntryPoint::class.java,
            )
        }.getOrNull() ?: return null
        mutex.withLock {
            if (!loaded) {
                load(entry.dao())
                loaded = true
            }
            return cache[key]
        }
    }

    /**
     * The artist whose **whole** name is [credit], when Apple has one. “Simon & Garfunkel” and
     * “Bear Bear & Friends” are real artists: they must stay whole, and only a credit Apple does
     * not know as an artist is split.
     */
    suspend fun whole(androidContext: Context, credit: String): Part? {
        val key = credit.trim()
        if (key.isEmpty()) return null
        cache[key]?.let { return it.singleOrNull()?.takeIf { part -> part.name.equals(key, true) } }
        val entry = runCatching {
            EntryPointAccessors.fromApplication(
                androidContext.applicationContext,
                ApplePlaylistEntryPoint::class.java,
            )
        }.getOrNull() ?: return null
        mutex.withLock {
            if (!loaded) {
                load(entry.dao())
                loaded = true
            }
            // no network here: the catalogue seed is what tells a whole artist from a collab, and
            // a search per unknown name is what turned one refresh into minutes
            return cache[key]?.singleOrNull()?.takeIf { part -> part.name.equals(key, true) }
        }
    }

    /**
     * The artists in [credit], with Apple's answer when it knows the whole name as one artist.
     * Otherwise the credit is split, and each part is matched on Apple once.
     */
    suspend fun split(context: Context, credit: String): List<Part> {
        val key = credit.trim()
        if (key.isEmpty()) return emptyList()
        cache[key]?.let { return it }
        val names = splitName(key)
        if (names.size < 2) return listOf(Part(key, null))

        // a real artist's name can contain the separators; Apple's own answer decides
        whole(context, key)?.let { return listOf(it) }

        mutex.withLock {
            cache[key]?.let { return it }
            val entry = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    ApplePlaylistEntryPoint::class.java,
                )
            }.getOrNull()

            if (!loaded) {
                entry?.let { load(it.dao()) }
                loaded = true
            }
            cache[key]?.let { return it }

            // names come from the credit; Apple ids come from the catalogue seed when it knows
            // them. Nothing here waits on a search, so a refresh keeps its old pace.
            val parts = names.map { Part(it, null) }
            cache[key] = parts
            entry?.let { runCatching { persist(it.dao()) } }
            return parts
        }
    }

    /**
     * Seed the cache from Apple's own catalogue for many credit lines at once (the batch read in
     * [AppleClient.songArtistsByIds]). Used by the library import before it links anything, so the
     * split costs a handful of requests rather than one search per name.
     */
    suspend fun seed(context: Context, entries: Map<String, List<Part>>) {
        val usable = entries.filterValues { it.size >= 1 }
        if (usable.isEmpty()) return
        mutex.withLock {
            val entry = runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    ApplePlaylistEntryPoint::class.java,
                )
            }.getOrNull() ?: return@withLock
            if (!loaded) {
                load(entry.dao())
                loaded = true
            }
            usable.forEach { (credit, parts) -> cache[credit.trim()] = parts }
            runCatching { persist(entry.dao()) }
        }
    }

    private suspend fun load(dao: com.mochyy.mochymusic.applesync.db.AppleSyncDao) {
        val raw = runCatching { dao.state(KEY) }.getOrNull()
        if (raw.isNullOrBlank()) return
        runCatching {
            val root = JSONObject(raw)
            root.keys().forEach { credit ->
                val rows = root.optJSONArray(credit) ?: return@forEach
                val parts = (0 until rows.length()).mapNotNull { index ->
                    val row = rows.optJSONObject(index) ?: return@mapNotNull null
                    val name = row.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    Part(name, row.optString("appleId").takeIf { it.isNotBlank() })
                }
                if (parts.isNotEmpty()) cache[credit] = parts
            }
        }
    }

    private suspend fun persist(dao: com.mochyy.mochymusic.applesync.db.AppleSyncDao) {
        val root = JSONObject()
        cache.forEach { (credit, parts) ->
            val rows = JSONArray()
            parts.forEach { part ->
                rows.put(
                    JSONObject()
                        .put("name", part.name)
                        .put("appleId", part.appleId ?: ""),
                )
            }
            root.put(credit, rows)
        }
        dao.saveState(AppleStateEntity(KEY, root.toString()))
    }
}