// Concord: copied from Mocha applesync/AppleCovers.kt (apple-sync@c90b8251). Package renamed only.
//
// Where a song's cover comes from, in one order: Apple's animated artwork first, then Apple's still
// artwork, then whatever YouTube has for it. The answer is cached per song, so a second import or a
// refresh costs nothing - only clearing the cache (Settings → Apple Music → Clear cover cache) makes
// the next one fetch again.

package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.applesync.db.AppleSongDao
import com.mochyy.mochymusic.applesync.db.AppleSyncDao
import com.mochyy.mochymusic.applesync.db.CoverCacheEntity
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

object AppleCovers {

    const val SOURCE_MOTION = "apple_motion"
    const val SOURCE_ART = "apple_art"
    const val SOURCE_YOUTUBE = "youtube"

    /**
     * Apple hands out a template with {w}x{h} in it; the lists draw at 300. Some templates also carry
     * {c} (crop) and {f} (format) — left in, the URL answers 400 and the picture silently stays
     * blank (found on a social-profile avatar: `300x300{c}.jpg`).
     */
    fun sized(template: String?, size: Int = 300): String? = sized(template, size, size)

    /**
     * The same template at its own shape: a music video's card is 16:9, and asking for a square
     * would letterbox a widescreen still into a square picture.
     */
    fun sized(template: String?, width: Int, height: Int): String? =
        template
            ?.replace("{w}", width.toString())
            ?.replace("{h}", height.toString())
            ?.replace("{c}", "bb")
            ?.replace("{f}", "jpg")

    /**
     * A URL that may already be concrete: artist rows imported early kept Apple's template with
     * `{w}x{h}` in it, which answers 400 and draws nothing. Fill it when it is still a template,
     * leave a real URL alone, and drop a blank one.
     */
    fun sizedIfTemplate(url: String?, size: Int = 600): String? = when {
        url.isNullOrBlank() -> null
        url.contains("{w}") || url.contains("{h}") || url.contains("{f}") -> sized(url, size)
        else -> url
    }

    /**
     * The same Apple picture at the size a surface is about to draw. Apple's `/.../300x300bb.jpg`
     * is not a fixed asset — the numbers in the path are the request — so a cover stored small can
     * still be fetched big for the player without rewriting the library. Only Apple hosts are
     * touched; a template's `{c}`/`{f}` are filled in at the same time.
     */
    fun sizedForDraw(url: String?, widthPx: Int, heightPx: Int): String? {
        if (url.isNullOrBlank() || !url.contains("mzstatic.com", ignoreCase = true)) return null
        val slash = url.lastIndexOf('/')
        if (slash < 0) return null
        val name = url.substring(slash + 1)
        val match = DrawSize.find(name) ?: return null
        val sourceW = match.groupValues[1].toIntOrNull()
        val sourceH = match.groupValues[2].toIntOrNull()
        // the box the surface asked for; when it has no idea, the player's own size is a safe ask
        val wanted = maxOf(widthPx, heightPx).takeIf { it > 0 } ?: 1200
        val side = wanted.coerceIn(64, 1600)
        val ratio = if (sourceW != null && sourceH != null && sourceH > 0) {
            sourceW.toFloat() / sourceH
        } else {
            1f
        }
        val (w, h) = if (ratio >= 1f) {
            side to (side / ratio).toInt().coerceAtLeast(1)
        } else {
            (side * ratio).toInt().coerceAtLeast(1) to side
        }
        val suffix = match.groupValues[3].replace("{c}", "bb").replace("{f}", "jpg")
        return url.substring(0, slash + 1) + "${w}x${h}$suffix"
    }

    private val DrawSize = Regex("""^(\d+|\{w\})x(\d+|\{h\})(.*)$""")

    private fun dao(context: Context): AppleSyncDao =
        EntryPointAccessors
            .fromApplication(context.applicationContext, com.mochyy.mochymusic.applesync.di.AppleSongWritesEntryPoint::class.java)
            .dao()

    /**
     * The still cover for a song, cached.
     *
     * [knownArtwork] is what the caller already has (the import reads it with the song), so a first
     * import writes its cache row without a request. Only a song with no cached answer and nothing
     * known is looked up: Apple's catalogue first - animated and still together - and YouTube's
     * thumbnail as the last resort.
     */
    suspend fun coverFor(
        context: Context,
        songId: String,
        catalogId: String?,
        knownArtwork: String?,
        title: String,
        artist: String,
        /** false during an import: a hundred songs should not mean a hundred catalogue reads */
        allowNetwork: Boolean = true,
    ): String? {
        val dao = dao(context)
        runCatching { dao.cover(songId) }.getOrNull()?.let { cached ->
            // a row written from the import's own artwork can still be upgraded to the animated one
            if (cached.animatedUrl != null || !allowNetwork || cached.source == SOURCE_YOUTUBE) {
                return cached.staticUrl ?: cached.animatedUrl
            }
        }

        // step one and two: Apple, animated then still
        if (catalogId != null && allowNetwork) {
            val found = runCatching { appleCover(context, catalogId) }.getOrNull()
            if (found != null && (found.animatedUrl != null || found.staticUrl != null)) {
                dao.saveCover(
                    CoverCacheEntity(
                        songId = songId,
                        animatedUrl = found.animatedUrl,
                        staticUrl = sized(found.staticUrl) ?: knownArtwork,
                        source = if (found.animatedUrl != null) SOURCE_MOTION else SOURCE_ART,
                        fetchedAt = System.currentTimeMillis(),
                    ),
                )
                return sized(found.staticUrl) ?: knownArtwork
            }
        }

        if (knownArtwork != null) {
            dao.saveCover(
                CoverCacheEntity(
                    songId = songId,
                    staticUrl = sized(knownArtwork),
                    source = SOURCE_ART,
                    fetchedAt = System.currentTimeMillis(),
                ),
            )
            return sized(knownArtwork)
        }

        // No search, ever: a thumbnail found by name is how a song ends up wearing another song's
        // cover. A song with nothing known keeps its own artwork, or nothing at all.
        return null
    }

    /**
     * Writes the cache row an import can answer for free, and reports whether it had to.
     *
     * A song the cache already knows is left alone: that is the whole point of the table.
     */
    suspend fun seed(dao: AppleSyncDao, songId: String, artworkUrl: String?): Boolean {
        if (runCatching { dao.cover(songId) }.getOrNull() != null) return false
        if (artworkUrl == null) return false
        dao.saveCover(
            CoverCacheEntity(
                songId = songId,
                staticUrl = sized(artworkUrl),
                source = SOURCE_ART,
                fetchedAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    private val coversScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    /**
     * Concord: the person's switch for Apple's motion artwork, on unless they turned it off.
     *
     * Read from the preferences snapshot rather than a context, because the import calls this from a
     * background scope that has no Activity. Every path that could show or fetch motion artwork asks
     * this first, so "off" means nothing is fetched at all.
     */
    suspend fun animatedEnabled(context: Context): Boolean = runCatching {
        com.mochyy.mochymusic.utils.PreferencesCache
            .current(context.applicationContext.dataStore)[com.mochyy.mochymusic.constants.AppleAnimatedCoversKey]
            ?: true
    }.getOrDefault(true)

    /**
     * [fillAnimated], started and left to finish on its own. [animated] is the person's switch, passed
     * in by the caller: this runs on a scope with no context, and reading the preference needs one.
     */
    fun fillInBackground(
        tokens: AppleTokens,
        dao: AppleSyncDao,
        songDao: AppleSongDao,
        songs: List<Triple<String, String?, String?>>,
        animated: Boolean = true,
    ) {
        if (!animated) return
        coversScope.launch {
            runCatching { fillAnimated(tokens, dao, songDao, songs) }
        }
    }

    /**
     * Fills in what the import could not: the animated cover and the still artwork, one song at a
     * time, for songs whose cache row was just seeded. A still is fetched too, not just the motion:
     * the library endpoint hands out a signed blobstore URL that expires in a day, so re-reading the
     * catalogue is what turns it into the permanent mzstatic template. [onDone] gets the count so a
     * long run can say what it did.
     */
    suspend fun fillAnimated(
        tokens: AppleTokens,
        dao: AppleSyncDao,
        songDao: AppleSongDao,
        songs: List<Triple<String, String?, String?>>,
        concurrency: Int = 6,
    ): Int {
        var filled = 0
        songs.chunked(concurrency).forEach { chunk ->
            coroutineScope {
                chunk.map { (songId, catalogId, known) ->
                    async {
                        // Apple's catalogue only: a song that isn't on Apple has no business
                        // wearing an Apple cover from a name match
                        if (catalogId == null || !songId.startsWith("AM_")) return@async
                        // already answered by the permanent template: no network read, and no point
                        // re-fetching a URL that cannot have improved
                        if (runCatching { dao.cover(songId) }.getOrNull()?.staticUrl?.contains("mzstatic") == true) return@async
                        val pair = tokens.read() ?: return@async
                        val cover = runCatching { AppleClient(pair).catalogCover(catalogId) }.getOrNull() ?: return@async
                        val still = sized(cover.staticUrl)
                        if (cover.animatedUrl == null && still == null) return@async
                        dao.saveCover(
                            CoverCacheEntity(
                                songId = songId,
                                animatedUrl = cover.animatedUrl,
                                // the catalogue template, not the expiring library URL, unless Apple gave none
                                staticUrl = still ?: known,
                                source = if (cover.animatedUrl != null) SOURCE_MOTION else SOURCE_ART,
                                fetchedAt = System.currentTimeMillis(),
                            ),
                        )
                        // the row's own thumbnail is what every list draws; replace the expiring URL with the fresh one
                        if (still != null) runCatching { songDao.setSongThumbnailWhenExpired(songId, still) }
                        filled++
                    }
                }.awaitAll()
            }
        }
        return filled
    }

    /** The cached animated cover for a song, if Apple gave us one and the person wants them. */
    suspend fun animatedCoverFor(context: Context, songId: String): String? {
        if (!animatedEnabled(context)) return null
        return runCatching { dao(context).cover(songId)?.animatedUrl }.getOrNull()
    }

    /** The cached still artwork for a song, if it has one. */
    suspend fun staticCoverFor(context: Context, songId: String): String? =
        runCatching { dao(context).cover(songId)?.staticUrl }.getOrNull()

    /** Which step answered for this song, for a menu that says so. */
    suspend fun cachedSource(context: Context, songId: String): String? =
        runCatching { dao(context).cover(songId)?.source }.getOrNull()

    /** Clears every answered cover: the next import or refresh fetches them again. */
    suspend fun clear(context: Context) {
        runCatching { dao(context).clearCovers() }
    }

    data class AppleCover(val animatedUrl: String?, val staticUrl: String?)

    /** One catalogue read for the song: its artwork, and the motion loop of its album. */
    private suspend fun appleCover(context: Context, catalogId: String): AppleCover? {
        val tokens = AppleTokens(context).read() ?: return null
        return AppleClient(tokens).catalogCover(catalogId)
    }

}
