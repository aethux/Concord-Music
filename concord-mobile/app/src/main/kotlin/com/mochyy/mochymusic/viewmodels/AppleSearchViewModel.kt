// Concord: new — the Search tab's Apple state.
//
// Three reads, each with its own lifetime: Browse Categories once when the page opens, the terms
// under the typed text after a pause, and one catalogue answer per submitted term. A newer term
// cancels an older one (`collectLatest`), so a slow answer can never land under a fresher one.
package com.mochyy.mochymusic.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.applesync.AppleClient
import com.mochyy.mochymusic.applesync.AppleCuratorReader
import com.mochyy.mochymusic.applesync.AppleSearchCategory
import com.mochyy.mochymusic.applesync.AppleSearchItem
import com.mochyy.mochymusic.applesync.AppleSearchReader
import com.mochyy.mochymusic.applesync.AppleSearchSection
import com.mochyy.mochymusic.applesync.AppleTokens
import com.mochyy.mochymusic.applesync.db.AppleSyncDao
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One submitted term's answer. [term] is what the rows belong to, so a stale answer is visible. */
data class AppleSearchResults(
    val term: String = "",
    val loading: Boolean = false,
    val failed: Boolean = false,
    val signedOut: Boolean = false,
    val sections: List<AppleSearchSection> = emptyList(),
    /** catalogue ids the library already holds; only songs can be told, the sidecar stores songs */
    val owned: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = !loading && !failed && !signedOut && sections.isEmpty()
}

@OptIn(FlowPreview::class)
@HiltViewModel
class AppleSearchViewModel @Inject constructor(
    private val tokens: AppleTokens,
    private val appleDao: AppleSyncDao,
) : ViewModel() {

    /** the empty field's landing; null until the first read answers */
    private val _categories = MutableStateFlow<List<AppleSearchCategory>?>(null)
    val categories: StateFlow<List<AppleSearchCategory>?> = _categories.asStateFlow()

    /**
     * Two covers per Browse Category, read from the category's own page the first time its tile is
     * drawn. Kept in memory for the session: the landing does not change while the app is running,
     * and a tile scrolling back into view must not ask Apple again.
     */
    private val _categoryCovers = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val categoryCovers: StateFlow<Map<String, List<String>>> = _categoryCovers.asStateFlow()
    private val coversRequested = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** no Apple session: the landing asks to sign in instead of drawing tiles */
    private val _signedOut = MutableStateFlow(false)
    val signedOut: StateFlow<Boolean> = _signedOut.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _results = MutableStateFlow(AppleSearchResults())
    val results: StateFlow<AppleSearchResults> = _results.asStateFlow()

    // a term's answer is kept for five minutes: going back to a search or retyping it is common,
    // and every ask costs two Apple reads and a slot against the rate limit
    private val resultCache = object : LinkedHashMap<String, Pair<AppleSearchResults, Long>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<AppleSearchResults, Long>>?) =
            size > 12
    }

    private fun cachedResult(term: String): AppleSearchResults? = synchronized(resultCache) {
        val entry = resultCache[term] ?: return null
        if (System.currentTimeMillis() - entry.second < 5 * 60_000L) entry.first else {
            resultCache.remove(term)
            null
        }
    }

    private fun rememberResult(term: String, result: AppleSearchResults) = synchronized(resultCache) {
        resultCache[term] = result to System.currentTimeMillis()
    }

    private val typed = MutableStateFlow("")
    /** the submitted term and the attempt number, so asking again for the same term still asks */
    private val submitted = MutableStateFlow("" to 0)

    init {
        loadCategories()
        watchTyping()
        watchSubmissions()
    }

    /** what is in the field right now: fetched as suggestions once typing pauses */
    fun onTyped(text: String) {
        typed.value = text
    }

    /** a submitted term: the catalogue answer this page draws */
    fun search(term: String) {
        submitted.value = term to (submitted.value.second + 1)
    }

    /** the same term again: a read that failed is worth one more ask */
    fun retry() {
        // an explicit retry is the one caller that must not be served from the cache
        synchronized(resultCache) { resultCache.remove(submitted.value.first.trim()) }
        submitted.value = submitted.value.first to (submitted.value.second + 1)
    }

    fun loadCategories() {
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            _signedOut.value = pair == null
            if (pair == null) {
                _categories.value = emptyList()
                return@launch
            }
            val page = runCatching { AppleClient(pair).searchLanding() }.getOrNull()
            _categories.value = page?.let(AppleSearchReader::categories).orEmpty()
        }
    }

    fun retryCategories() {
        _categories.value = null
        loadCategories()
    }

    /** asks Apple for this category's playlists so its tile can stack two real covers */
    fun ensureCategoryCovers(id: String) {
        if (!coversRequested.add(id)) return
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            if (pair == null) {
                coversRequested.remove(id)
                return@launch
            }
            val page = runCatching { AppleClient(pair).curatorPlaylists(id, limit = 8) }.getOrNull()
            val covers = page?.let(AppleCuratorReader::playlists).orEmpty()
                .mapNotNull { it.artworkUrl }
                .distinct()
                .take(2)
            if (covers.isNotEmpty()) {
                _categoryCovers.update { it + (id to covers) }
            } else {
                // a failed read may succeed later; the tile falls back to one centred cover
                coversRequested.remove(id)
            }
        }
    }

    private fun watchTyping() {
        viewModelScope.launch(Dispatchers.IO) {
            typed
                .map { it.trim() }
                .debounce(SuggestionDelayMs)
                .distinctUntilChanged()
                .collectLatest { text ->
                    if (text.isEmpty()) {
                        _suggestions.value = emptyList()
                        return@collectLatest
                    }
                    val pair = tokens.read()
                    if (pair == null) {
                        _suggestions.value = emptyList()
                        return@collectLatest
                    }
                    val page = runCatching { AppleClient(pair).searchSuggestions(text) }.getOrNull()
                    _suggestions.value = page?.let(AppleSearchReader::suggestions).orEmpty()
                }
        }
    }

    private fun watchSubmissions() {
        viewModelScope.launch(Dispatchers.IO) {
            submitted.collectLatest { (raw, _) ->
                val term = raw.trim()
                if (term.isEmpty()) {
                    _results.value = AppleSearchResults()
                    return@collectLatest
                }
                cachedResult(term)?.let { hit ->
                    _results.value = hit
                    return@collectLatest
                }
                _results.value = AppleSearchResults(term = term, loading = true)
                val pair = tokens.read()
                if (pair == null) {
                    _results.value = AppleSearchResults(term = term, signedOut = true)
                    return@collectLatest
                }
                val client = AppleClient(pair)
                // two reads side by side: Apple drops videos from a search that also asks for songs
                val (page, videoPage) = coroutineScope {
                    val songs = async { runCatching { client.searchPage(term) }.getOrNull() }
                    val videos = async { runCatching { client.searchVideos(term) }.getOrNull() }
                    songs.await() to videos.await()
                }
                if (page == null) {
                    _results.value = AppleSearchResults(term = term, failed = true)
                    return@collectLatest
                }
                val sections = run {
                    val audio = AppleSearchReader.sections(page)
                    val videos = videoPage?.let(AppleSearchReader::sections).orEmpty()
                    val merged = if (videos.isEmpty()) {
                        audio
                    } else {
                        // the videos ride directly above the playlists, as they do in Apple's own
                        // All view; the audio call's own order is otherwise left alone
                        val at = audio.indexOfFirst { it.kind == AppleSearchItem.Kind.Playlist }
                        if (at < 0) audio + videos else audio.take(at) + videos + audio.drop(at)
                    }
                    // Songs first and Artists straight after them, then Apple's own order for the
                    // rest: a search is about a recording or a name before it is about a release.
                    // The sort is stable, so Albums, Videos and Playlists keep Apple's order.
                    merged.sortedBy { section ->
                        when (section.kind) {
                            AppleSearchItem.Kind.Song -> 0
                            AppleSearchItem.Kind.Artist -> 1
                            else -> 2
                        }
                    }
                }
                val songIds = sections
                    .firstOrNull { it.kind == AppleSearchItem.Kind.Song }
                    ?.items?.map { it.id }.orEmpty()
                val owned = if (songIds.isEmpty()) {
                    emptySet()
                } else {
                    runCatching { appleDao.catalogIdsInLibrary(songIds).toSet() }
                        .getOrDefault(emptySet())
                }
                val answer = AppleSearchResults(
                    term = term,
                    sections = sections,
                    owned = owned,
                )
                rememberResult(term, answer)
                _results.value = answer
            }
        }
    }

    private companion object {
        /** long enough that a word in progress is one read, short enough to feel live */
        const val SuggestionDelayMs = 300L
    }
}
