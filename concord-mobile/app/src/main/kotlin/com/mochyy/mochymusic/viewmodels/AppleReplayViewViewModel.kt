// Concord: new — one Replay section's see-all page (the chevron on “Your Top Songs of 2026”).
package com.mochyy.mochymusic.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.applesync.AppleClient
import com.mochyy.mochymusic.applesync.ApplePageCache
import com.mochyy.mochymusic.applesync.AppleReplayAlbum
import com.mochyy.mochymusic.applesync.AppleReplayArtist
import com.mochyy.mochymusic.applesync.AppleReplayGenre
import com.mochyy.mochymusic.applesync.AppleReplayMonthRow
import com.mochyy.mochymusic.applesync.AppleReplaySong
import com.mochyy.mochymusic.applesync.AppleReplayView
import com.mochyy.mochymusic.applesync.AppleTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class AppleReplayViewUiState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val signedOut: Boolean = false,
    val view: AppleReplayView? = null,
)

@HiltViewModel
class AppleReplayViewViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val tokens: AppleTokens,
    private val pageCache: ApplePageCache,
) : ViewModel() {

    /** the section's own heading, so the bar says something before the read lands */
    val title: String = savedStateHandle.get<String>("title").orEmpty()

    private val summaryId: String = savedStateHandle.get<String>("summaryId").orEmpty()
    private val viewName: String = savedStateHandle.get<String>("view").orEmpty()

    /** the by-month views carry no month of their own, so those pages come from the months */
    private val byMonth: Boolean = viewName.endsWith("-by-month")

    /** true when Apple makes a card for this page's own section (not every page has one) */
    val hasOwnShareCard: Boolean = sectionAssetKind() != null

    private val _state = MutableStateFlow(AppleReplayViewUiState())
    val state: StateFlow<AppleReplayViewUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retry() {
        _state.value = AppleReplayViewUiState()
        load()
    }

    private fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            if (pair == null) {
                _state.value = AppleReplayViewUiState(loading = false, signedOut = true)
                return@launch
            }
            val client = AppleClient(pair, pageCache)
            val page = runCatching {
                if (byMonth) byMonthPage(client) else client.replayView(summaryId, viewName)
            }.getOrNull()?.let { loaded ->
                // Apple's Browse Categories carry the genre artwork the genre page is missing
                if (loaded.genres.isEmpty()) loaded else loaded.copy(genres = withCategoryCovers(client, loaded))
            }
            _state.value = AppleReplayViewUiState(
                loading = false,
                failed = page == null || page.isEmpty,
                view = page,
            )
        }
    }

    /**
     * Apple's own card for this section, not the year's: `yearly-top-songs`, `yearly-top-artists`,
     * `yearly-top-albums`, `yearly-top-genres` (and their monthly/all-time twins). Falls back to the
     * summary card for the sections Apple has no card for (by-month lists, milestones).
     */
    suspend fun shareUrl(): String? = withContext(Dispatchers.IO) {
        val pair = tokens.read() ?: return@withContext null
        val year = summaryId.removePrefix("year-").substringBefore("-").toIntOrNull()
        val summaryKind = when {
            summaryId.startsWith("month-") -> "monthly-summary"
            summaryId == "all-time" -> "all-time-summary"
            else -> "yearly-summary"
        }
        val client = AppleClient(pair, pageCache)
        val specific = sectionAssetKind()?.let { kind ->
            runCatching { client.replayShareAsset(summaryId, kind, year) }.getOrNull()
        }
        specific ?: runCatching { client.replayShareAsset(summaryId, summaryKind, year) }.getOrNull()
    }

    /** match each genre name to Apple's Browse Categories artwork, when the names line up */
    private suspend fun withCategoryCovers(
        client: AppleClient,
        page: AppleReplayView,
    ): List<AppleReplayGenre> {
        val categories = runCatching { client.searchLanding() }.getOrNull()
            ?.let(com.mochyy.mochymusic.applesync.AppleSearchReader::categories)
            .orEmpty()
        if (categories.isEmpty()) return page.genres
        fun key(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }
        val byName = categories.associateBy { key(it.title) }
        return page.genres.map { genre ->
            val genreKey = key(genre.name)
            val art = byName[genreKey]?.artworkUrl
                // “Hip-Hop” against “Hip-Hop/Rap”, “R&B & Soul” against “R&B/Soul”
                ?: categories.firstOrNull {
                    val categoryKey = key(it.title)
                    categoryKey.startsWith(genreKey) || genreKey.startsWith(categoryKey)
                }?.artworkUrl
            if (art == null) genre else genre.copy(artworkUrl = art)
        }
    }

    /** the asset kind for this page's own section, when Apple makes one */
    private fun sectionAssetKind(): String? {
        val prefix = when {
            summaryId.startsWith("year-") -> "yearly"
            summaryId.startsWith("month-") -> "monthly"
            summaryId == "all-time" -> "all-time"
            else -> return null
        }
        // only the whole-year/month sections Apple draws a card for; the by-month lists have none
        val section = when (viewName) {
            "top-songs", "top-songs-for-months" -> "top-songs"
            "top-artists" -> "top-artists"
            "top-albums" -> "top-albums"
            "top-genres" -> "top-genres"
            else -> return null
        }
        // Apple has yearly genres only; the monthly and all-time sets are songs/artists/albums
        if (prefix != "yearly" && section == "top-genres") return null
        return "$prefix-$section"
    }

    /**
     * One row per listening month, labelled with the month. Apple's `top-song-by-month`,
     * `top-artist-by-month` and `top-album-by-month` views are just the picked resources in month
     * order — no month field anywhere — so the labels come from the month summaries, exactly the
     * way the year page's by-month rows are built.
     */
    private suspend fun byMonthPage(client: AppleClient): AppleReplayView? {
        val year = summaryId.removePrefix("year-").substringBefore("-").toIntOrNull() ?: return null
        val months = runCatching { client.replayMonths(year) }.getOrNull()
            ?.filter { it.stats.hasListening }
            .orEmpty()
        if (months.isEmpty()) return null
        val summaries = coroutineScope {
            months.map { month ->
                async { month to runCatching { client.replaySummary(month.id) }.getOrNull() }
            }.awaitAll()
        }

        val songs = mutableListOf<AppleReplayMonthRow<AppleReplaySong>>()
        val artists = mutableListOf<AppleReplayMonthRow<AppleReplayArtist>>()
        val albums = mutableListOf<AppleReplayMonthRow<AppleReplayAlbum>>()
        summaries.forEach { (month, summary) ->
            val monthSummary = summary ?: return@forEach
            // only the list this page is about: the three by-month views share a shape, not a page
            when {
                viewName.startsWith("top-song") ->
                    monthSummary.topSongs.firstOrNull()
                        ?.let { songs += AppleReplayMonthRow(month.name, it) }
                viewName.startsWith("top-artist") ->
                    monthSummary.topArtists.firstOrNull()
                        ?.let { artists += AppleReplayMonthRow(month.name, it) }
                viewName.startsWith("top-album") ->
                    monthSummary.topAlbums.firstOrNull()
                        ?.let { albums += AppleReplayMonthRow(month.name, it) }
            }
        }

        return AppleReplayView(
            title = title,
            view = viewName,
            monthSongs = songs,
            monthArtists = artists,
            monthAlbums = albums,
        )
    }
}
