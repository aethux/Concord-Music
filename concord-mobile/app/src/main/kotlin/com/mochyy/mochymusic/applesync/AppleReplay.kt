// Concord: new — Apple's Replay, read the way the web app reads it.
//
// Replay is not in Cider's bundle: the web player loads `includes/music-replay/build/replay.esm.js`
// and that component owns the `music-summaries` endpoints. The year picker is one `search` read,
// the months are another, and a year or month is one summary whose `views` hold the top songs,
// artists, albums, genres, playlists and milestones. See `docs/engine/cider/replay.md`.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.importer.array
import com.mochyy.mochymusic.importer.idString
import com.mochyy.mochymusic.importer.long
import com.mochyy.mochymusic.importer.obj
import com.mochyy.mochymusic.importer.string
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One year Apple keeps a Replay for; [summaryId] is what `/v1/me/music-summaries/{id}` answers. */
data class AppleReplayYear(val year: Int, val summaryId: String)

/** The headline numbers on a year, month or all-time summary. */
data class AppleReplayStats(
    val listenTimeInMinutes: Int = 0,
    val uniqueSongs: Int = 0,
    val uniqueArtists: Int = 0,
    val uniqueAlbums: Int = 0,
    val uniquePlaylists: Int = 0,
    val uniqueStations: Int = 0,
    val uniqueGenres: Int = 0,
    val topSongCount: Int = 0,
) {
    /** a month can exist in the list and still have nothing to open */
    val hasListening: Boolean get() = listenTimeInMinutes > 0 || uniqueSongs > 0
}

/**
 * One period in the picker: `all-time`, a `year-YYYY` or a `month-YYYY-M`.
 *
 * A month's [description] is Apple's own empty-state sentence (“You didn’t listen enough this
 * month.” / “December Replay is still in progress…”); a year's is null.
 */
data class AppleReplayPeriod(
    val id: String,
    val period: String,
    val year: Int?,
    val month: Int?,
    val name: String,
    val description: String?,
    val stats: AppleReplayStats,
) {
    val isMonth: Boolean get() = period == "month"
    val isAllTime: Boolean get() = period == "all-time"

    /** Apple's `assetKind` for this period's generated share card */
    val shareAssetKind: String
        get() = when {
            isAllTime -> "all-time-summary"
            isMonth -> "monthly-summary"
            else -> "yearly-summary"
        }
}

/**
 * A genre row: Apple has no genre page in this app, so it is a label and its numbers. [artworkUrl]
 * is filled from Apple's Browse Categories when one carries the same name.
 */
data class AppleReplayGenre(
    val name: String,
    val listenTimeInMinutes: Int,
    val playCount: Int,
    val artworkUrl: String? = null,
)

/** One milestone. [kind] is Apple's `listen-time` / `song` / `artist` / …; [value] is its number. */
data class AppleReplayMilestone(
    val id: String,
    val kind: String,
    val value: String,
    val dateReached: String?,
    val status: String?,
    val artworkUrl: String?,
)

/** A song in a Replay list, with the plays Apple counted for it. */
data class AppleReplaySong(val song: AppleSearchItem, val playCount: Int)

/** An artist in a Replay list, with the minutes Apple counted for them. */
data class AppleReplayArtist(val artist: AppleSearchItem, val listenTimeInMinutes: Int)

/** An album in a Replay list, with the minutes Apple counted for it. */
data class AppleReplayAlbum(val album: AppleSearchItem, val listenTimeInMinutes: Int)

/** A playlist in a Replay list. */
data class AppleReplayPlaylist(val playlist: AppleSearchItem, val playCount: Int)

/** Apple's highlight-reel card: artwork, the sentence and the page that plays it. */
data class AppleReplayHighlight(
    val title: String,
    val ctaTitle: String,
    val artworkUrl: String?,
    val url: String?,
)

/** One by-month pick with the month Apple does not send in the view: the month row names it. */
data class AppleReplayMonthRow<T>(val month: String, val value: T)

/**
 * One of the pages behind a section's chevron: Apple's see-all for `top-songs`, `top-artists`,
 * the by-month views or the milestones. Only the list matching [view] is filled.
 *
 * The by-month views ship their rows without the month (`docs/engine/cider/replay.md`), so their
 * pages are built from the month summaries instead: one [AppleReplayMonthRow] per listening month.
 */
data class AppleReplayView(
    val title: String,
    val view: String,
    val songs: List<AppleReplaySong> = emptyList(),
    val artists: List<AppleReplayArtist> = emptyList(),
    val albums: List<AppleReplayAlbum> = emptyList(),
    val playlists: List<AppleReplayPlaylist> = emptyList(),
    val genres: List<AppleReplayGenre> = emptyList(),
    val milestones: List<AppleReplayMilestone> = emptyList(),
    val monthSongs: List<AppleReplayMonthRow<AppleReplaySong>> = emptyList(),
    val monthArtists: List<AppleReplayMonthRow<AppleReplayArtist>> = emptyList(),
    val monthAlbums: List<AppleReplayMonthRow<AppleReplayAlbum>> = emptyList(),
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() &&
            playlists.isEmpty() && genres.isEmpty() && milestones.isEmpty() &&
            monthSongs.isEmpty() && monthArtists.isEmpty() && monthAlbums.isEmpty()
}

/** One year or month summary: the headline numbers plus the sections Apple ships with it. */
data class AppleReplaySummary(
    val period: AppleReplayPeriod,
    val topSongs: List<AppleReplaySong>,
    val topArtists: List<AppleReplayArtist>,
    val topAlbums: List<AppleReplayAlbum>,
    val topGenres: List<AppleReplayGenre>,
    val topPlaylists: List<AppleReplayPlaylist>,
    val milestones: List<AppleReplayMilestone>,
    /** the year's personalised Replay playlist (`pl.rp-…`), when Apple sent it */
    val playlist: AppleSearchItem?,
    /** Apple's order for this summary's sections, e.g. `top-artists`, `top-songs` */
    val sectionOrder: List<String>,
    /** the yearly highlight reel; null for months and all-time */
    val highlightReel: AppleReplayHighlight?,
)

/**
 * What a screen has to answer for the Replay card: the years Apple keeps, and the playlist one year
 * is. Home and a shelf's page both implement it, so the card opens the same way from either.
 */
interface AppleReplaySource {
    suspend fun replayYears(): List<AppleReplayYear>
    suspend fun replayPlaylistId(year: AppleReplayYear): String?
}

object AppleReplayReader {

    /** the years `search` lists, newest first; all-time is not a year */
    fun years(page: JsonObject): List<AppleReplayYear> =
        periods(page)
            .filter { it.period == "year" && it.year != null }
            .map { AppleReplayYear(it.year!!, it.id) }
            .distinctBy { it.year }
            .sortedByDescending { it.year }

    /** every period the picker shows: all-time, then years newest first */
    fun periods(page: JsonObject): List<AppleReplayPeriod> {
        val rows = page["data"].array().mapNotNull { ref -> ref.obj()?.let(::periodOf) }
        return rows
            .distinctBy { it.id }
            .sortedWith(
                compareBy<AppleReplayPeriod> { if (it.isAllTime) 0 else 1 }
                    .thenByDescending { it.year ?: 0 }
                    .thenBy { it.month ?: 0 },
            )
    }

    /** the twelve month rows for one year, including Apple's empty ones */
    fun months(page: JsonObject): List<AppleReplayPeriod> =
        page["data"].array()
            .mapNotNull { ref -> ref.obj()?.let(::periodOf) }
            .filter { it.period == "month" }
            .distinctBy { it.id }
            .sortedBy { it.month ?: 0 }

    /** one year/month/all-time summary, with its `views` turned into the sections the page draws */
    fun summary(page: JsonObject): AppleReplaySummary? {
        val row = page["data"].array().firstOrNull()?.obj() ?: return null
        val period = periodOf(row) ?: return null
        val views = row["views"].obj()

        fun rows(name: String) = views?.get(name).obj()?.get("data").array().orEmpty()
        fun attributesOf(item: JsonObject): JsonObject? = item["attributes"].obj()

        // a year page calls it `top-songs`; a month page calls the same section
        // `top-songs-for-months`. Asking for both costs nothing and keeps the reader one shape.
        val topSongs = rows("top-songs").ifEmpty { rows("top-songs-for-months") }
            .mapNotNull { item ->
                val row = item.obj() ?: return@mapNotNull null
                val song = related(row, "song", AppleSearchItem.Kind.Song, "songs")
                    ?: return@mapNotNull null
                AppleReplaySong(
                    song = song,
                    playCount = attributesOf(row)?.long("playCount")?.toInt() ?: 0,
                )
            }
        val topArtists = rows("top-artists").mapNotNull { item ->
            val row = item.obj() ?: return@mapNotNull null
            val artist = related(row, "artist", AppleSearchItem.Kind.Artist, "artists")
                ?: return@mapNotNull null
            AppleReplayArtist(
                artist = artist,
                listenTimeInMinutes = attributesOf(row)?.long("listenTimeInMinutes")?.toInt() ?: 0,
            )
        }
        val topAlbums = rows("top-albums").mapNotNull { item ->
            val row = item.obj() ?: return@mapNotNull null
            val album = related(row, "album", AppleSearchItem.Kind.Album, "albums")
                ?: return@mapNotNull null
            AppleReplayAlbum(
                album = album,
                listenTimeInMinutes = attributesOf(row)?.long("listenTimeInMinutes")?.toInt() ?: 0,
            )
        }
        val topPlaylists = rows("top-playlists").mapNotNull { item ->
            val row = item.obj() ?: return@mapNotNull null
            val playlist = related(row, "playlist", AppleSearchItem.Kind.Playlist, "playlists")
                ?: return@mapNotNull null
            AppleReplayPlaylist(
                playlist = playlist,
                playCount = attributesOf(row)?.long("playCount")?.toInt() ?: 0,
            )
        }
        val topGenres = rows("top-genres").mapNotNull { item ->
            val attributes = item.obj()?.get("attributes").obj() ?: return@mapNotNull null
            val name = attributes.string("genreName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AppleReplayGenre(
                name = name,
                listenTimeInMinutes = attributes.long("listenTimeInMinutes")?.toInt() ?: 0,
                playCount = attributes.long("playCount")?.toInt() ?: 0,
            )
        }
        // newer years use the in-progress view; older ones only have the achieved one
        val milestoneRows = rows("achieved-and-in-progress-milestones")
            .ifEmpty { rows("achieved-milestones") }
        val milestones = milestoneRows.mapNotNull { item ->
            val row = item.obj() ?: return@mapNotNull null
            val attributes = row["attributes"].obj() ?: return@mapNotNull null
            val artwork = attributes["artwork"].obj()
            AppleReplayMilestone(
                id = row.idString("id") ?: return@mapNotNull null,
                kind = attributes.string("kind").orEmpty(),
                value = attributes.string("value").orEmpty(),
                dateReached = attributes.string("dateReached"),
                status = attributes.string("status"),
                // the dark flavour is the one a dark page wants; fall back if Apple sent only one
                artworkUrl = artwork?.get("darkFlavor").obj()?.string("url")
                    ?: artwork?.get("lightFlavor").obj()?.string("url"),
            )
        }
        val playlist = row["relationships"].obj()
            ?.get("playlist").obj()
            ?.get("data").array()
            ?.firstOrNull()?.obj()
            ?.let { AppleSearchReader.rowOf(it, AppleSearchItem.Kind.Playlist) }

        val meta = row["meta"].obj()
        val sectionOrder = meta?.get("views").obj()
            ?.get("order").array()
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val reel = meta?.get("highlightReel").obj()
        val highlightReel = reel?.let {
            val artwork = it["artwork"].obj()
            AppleReplayHighlight(
                title = it.string("title").orEmpty()
                    .replace("<mark>", "")
                    .replace("</mark>", ""),
                ctaTitle = it.string("ctaTitle").orEmpty(),
                artworkUrl = artwork?.get("mobileFlavor").obj()?.string("url")
                    ?: artwork?.get("desktopFlavor").obj()?.string("url"),
                url = it.string("url"),
            )
        }

        return AppleReplaySummary(
            period = period,
            topSongs = topSongs,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topGenres = topGenres,
            topPlaylists = topPlaylists,
            milestones = milestones,
            playlist = playlist,
            sectionOrder = sectionOrder,
            highlightReel = highlightReel,
        )
    }

    /** the `pl.` playlist one year's summary carries */
    fun playlistId(page: JsonObject): String? =
        page["data"].array().firstOrNull()?.obj()
            ?.get("relationships").obj()?.get("playlist").obj()
            ?.get("data").array()?.firstOrNull()?.obj()?.idString("id")

    /**
     * One see-all page: a flat `data[]` of period summaries plus `attributes.title`, e.g.
     * "Your Top Songs of 2026". The view name says which list the rows make.
     */
    fun view(page: JsonObject, view: String): AppleReplayView {
        val attributes = page["attributes"].obj()
        val title = attributes?.string("title")?.takeIf { it.isNotBlank() }
            ?: attributes?.string("shortTitle").orEmpty()
        val items = page["data"].array().mapNotNull { it.obj() }
        fun attributesOf(item: JsonObject): JsonObject? = item["attributes"].obj()

        val songs = if (view.startsWith("top-song")) {
            items.mapNotNull { row ->
                val song = related(row, "song", AppleSearchItem.Kind.Song, "songs")
                    ?: return@mapNotNull null
                AppleReplaySong(
                    song = song,
                    playCount = attributesOf(row)?.long("playCount")?.toInt() ?: 0,
                )
            }
        } else {
            emptyList()
        }
        val artists = if (view.startsWith("top-artist")) {
            items.mapNotNull { row ->
                val artist = related(row, "artist", AppleSearchItem.Kind.Artist, "artists")
                    ?: return@mapNotNull null
                AppleReplayArtist(
                    artist = artist,
                    listenTimeInMinutes = attributesOf(row)?.long("listenTimeInMinutes")?.toInt() ?: 0,
                )
            }
        } else {
            emptyList()
        }
        val albums = if (view.startsWith("top-album")) {
            items.mapNotNull { row ->
                val album = related(row, "album", AppleSearchItem.Kind.Album, "albums")
                    ?: return@mapNotNull null
                AppleReplayAlbum(
                    album = album,
                    listenTimeInMinutes = attributesOf(row)?.long("listenTimeInMinutes")?.toInt() ?: 0,
                )
            }
        } else {
            emptyList()
        }
        val playlists = if (view.startsWith("top-playlist")) {
            items.mapNotNull { row ->
                val playlist = related(row, "playlist", AppleSearchItem.Kind.Playlist, "playlists")
                    ?: return@mapNotNull null
                AppleReplayPlaylist(
                    playlist = playlist,
                    playCount = attributesOf(row)?.long("playCount")?.toInt() ?: 0,
                )
            }
        } else {
            emptyList()
        }
        val genres = if (view.startsWith("top-genre")) {
            items.mapNotNull { item ->
                val row = attributesOf(item) ?: return@mapNotNull null
                val name = row.string("genreName")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                AppleReplayGenre(
                    name = name,
                    listenTimeInMinutes = row.long("listenTimeInMinutes")?.toInt() ?: 0,
                    playCount = row.long("playCount")?.toInt() ?: 0,
                )
            }
        } else {
            emptyList()
        }
        val milestones = if (view.contains("milestone")) {
            items.mapNotNull { row ->
                val rowAttributes = row["attributes"].obj() ?: return@mapNotNull null
                val artwork = rowAttributes["artwork"].obj()
                AppleReplayMilestone(
                    id = row.idString("id") ?: return@mapNotNull null,
                    kind = rowAttributes.string("kind").orEmpty(),
                    value = rowAttributes.string("value").orEmpty(),
                    dateReached = rowAttributes.string("dateReached"),
                    status = rowAttributes.string("status"),
                    artworkUrl = artwork?.get("darkFlavor").obj()?.string("url")
                        ?: artwork?.get("lightFlavor").obj()?.string("url"),
                )
            }
        } else {
            emptyList()
        }

        return AppleReplayView(
            title = title,
            view = view,
            songs = songs,
            artists = artists,
            albums = albums,
            playlists = playlists,
            genres = genres,
            milestones = milestones,
        )
    }

    private fun periodOf(row: JsonObject): AppleReplayPeriod? {
        val id = row.idString("id") ?: return null
        val attributes = row["attributes"].obj() ?: return null
        val period = attributes.string("period") ?: when {
            id == "all-time" -> "all-time"
            id.startsWith("year-") -> "year"
            id.startsWith("month-") -> "month"
            else -> return null
        }
        val parts = id.removePrefix("month-").removePrefix("year-").split("-")
        val year = attributes.long("year")?.toInt()
            ?: if (period != "all-time") parts.getOrNull(0)?.toIntOrNull() else null
        val month = attributes.long("month")?.toInt()
            ?: if (period == "month") parts.getOrNull(1)?.toIntOrNull() else null
        return AppleReplayPeriod(
            id = id,
            period = period,
            year = year,
            month = month,
            name = attributes.string("name") ?: id,
            description = attributes.string("description")?.takeIf { it.isNotBlank() },
            stats = AppleReplayStats(
                listenTimeInMinutes = attributes.long("listenTimeInMinutes")?.toInt() ?: 0,
                uniqueSongs = attributes.long("uniqueSongCount")?.toInt() ?: 0,
                uniqueArtists = attributes.long("uniqueArtistCount")?.toInt() ?: 0,
                uniqueAlbums = attributes.long("uniqueAlbumCount")?.toInt() ?: 0,
                uniquePlaylists = attributes.long("uniquePlaylistCount")?.toInt() ?: 0,
                uniqueStations = attributes.long("uniqueStationCount")?.toInt() ?: 0,
                uniqueGenres = attributes.long("uniqueGenreCount")?.toInt() ?: 0,
                topSongCount = attributes.long("topSongCount")?.toInt() ?: 0,
            ),
        )
    }

    /**
     * A period summary is a wrapper whose `relationships.<kind>.data[0]` is the real resource. The
     * by-month views are the resource itself, so a bare matching type is the fallback.
     */
    private fun related(
        item: JsonObject,
        relationship: String,
        kind: AppleSearchItem.Kind,
        bareType: String,
    ): AppleSearchItem? {
        val row = item["relationships"].obj()
            ?.get(relationship).obj()
            ?.get("data").array()
            ?.firstOrNull()?.obj()
            ?: item.takeIf { it.string("type") == bareType }
        return AppleSearchReader.rowOf(row, kind)
    }
}
