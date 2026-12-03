// Concord: new — Apple's Replay page: one year tab plus a tab per month, all read from Apple.
package com.mochyy.mochymusic.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mochyy.mochymusic.applesync.AppleClient
import com.mochyy.mochymusic.applesync.ApplePageCache
import com.mochyy.mochymusic.applesync.AppleReplayPeriod
import com.mochyy.mochymusic.applesync.AppleReplaySource
import com.mochyy.mochymusic.applesync.AppleReplaySummary
import com.mochyy.mochymusic.applesync.AppleReplayYear
import com.mochyy.mochymusic.applesync.AppleTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class AppleReplayUiState(
    val signedOut: Boolean = false,
    val failed: Boolean = false,
    val loading: Boolean = true,
    /** all-time plus every year Apple has a summary for */
    val periods: List<AppleReplayPeriod> = emptyList(),
    /** the year/all-time chosen in the dropdown */
    val selectedPeriodId: String? = null,
    /** the twelve month rows of the chosen year; empty for all-time */
    val months: List<AppleReplayPeriod> = emptyList(),
    /** month summaries, read once so the tabs and the by-month sections share them */
    val monthSummaries: Map<String, AppleReplaySummary> = emptyMap(),
    /** the year/all-time tab, or one month id when a month tab is open */
    val selectedTabId: String? = null,
    /** the year/all-time summary */
    val periodSummary: AppleReplaySummary? = null,
    /** a month tab is still being read */
    val tabLoading: Boolean = false,
) {
    val selectedTabPeriod: AppleReplayPeriod?
        get() = periods.firstOrNull { it.id == selectedTabId }
            ?: months.firstOrNull { it.id == selectedTabId }

    val selectedSummary: AppleReplaySummary?
        get() = when {
            selectedTabId == null -> periodSummary
            selectedTabId == selectedPeriodId -> periodSummary
            else -> selectedTabId?.let(monthSummaries::get)
        }

    /** the selected year/all-time period, for the hero */
    val selectedPeriod: AppleReplayPeriod?
        get() = periods.firstOrNull { it.id == selectedPeriodId }

    val isAllTime: Boolean get() = selectedPeriod?.isAllTime == true

    /** the months with a summary, in calendar order; the by-month sections read these */
    val listeningMonths: List<AppleReplayPeriod>
        get() = months.filter { monthSummaries[it.id] != null }
}

@HiltViewModel
class AppleReplayViewModel @Inject constructor(
    private val tokens: AppleTokens,
    private val pageCache: ApplePageCache,
) : ViewModel(), AppleReplaySource {

    private val _state = MutableStateFlow(AppleReplayUiState())
    val state: StateFlow<AppleReplayUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun retry() {
        _state.update { it.copy(failed = false, loading = true) }
        load()
    }

    /** the year/all-time dropdown */
    fun selectPeriod(id: String) {
        val period = _state.value.periods.firstOrNull { it.id == id } ?: return
        if (id == _state.value.selectedPeriodId && _state.value.periodSummary != null) return
        _state.update {
            it.copy(
                selectedPeriodId = id,
                selectedTabId = id,
                periodSummary = null,
                months = emptyList(),
                monthSummaries = emptyMap(),
                loading = true,
                failed = false,
                tabLoading = false,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            if (pair == null) {
                _state.update { it.copy(signedOut = true, loading = false) }
                return@launch
            }
            loadPeriod(AppleClient(pair, pageCache), period)
        }
    }

    /** the 2026 tab, or one of the month tabs */
    fun selectTab(id: String) {
        val current = _state.value
        if (id == current.selectedTabId) return
        if (id == current.selectedPeriodId) {
            _state.update { it.copy(selectedTabId = id, tabLoading = false) }
            return
        }
        val month = current.months.firstOrNull { it.id == id } ?: return
        if (current.monthSummaries.containsKey(id)) {
            _state.update { it.copy(selectedTabId = id, tabLoading = false) }
            return
        }
        _state.update { it.copy(selectedTabId = id, tabLoading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            if (pair == null) {
                _state.update { it.copy(signedOut = true, tabLoading = false) }
                return@launch
            }
            val summary = runCatching {
                AppleClient(pair, pageCache).replaySummary(month.id)
            }.getOrNull()
            _state.update {
                if (it.selectedPeriodId != current.selectedPeriodId) it
                else it.copy(
                    monthSummaries = if (summary != null) it.monthSummaries + (month.id to summary)
                    else it.monthSummaries,
                    tabLoading = false,
                )
            }
        }
    }

    private fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            val pair = tokens.read()
            if (pair == null) {
                _state.value = AppleReplayUiState(signedOut = true, loading = false)
                return@launch
            }
            val client = AppleClient(pair, pageCache)
            val periods = runCatching { client.replayPeriods() }.getOrNull()
            if (periods == null) {
                _state.update { it.copy(failed = true, loading = false) }
                return@launch
            }
            val first = periods.firstOrNull { it.period == "year" } ?: periods.firstOrNull()
            if (first == null) {
                _state.value = AppleReplayUiState(periods = emptyList(), loading = false)
                return@launch
            }
            _state.update {
                it.copy(
                    periods = periods,
                    selectedPeriodId = first.id,
                    selectedTabId = first.id,
                    loading = true,
                    failed = false,
                )
            }
            loadPeriod(client, first)
        }
    }

    private suspend fun loadPeriod(client: AppleClient, period: AppleReplayPeriod) {
        val summary = runCatching { client.replaySummary(period.id) }.getOrNull()
        val months = if (period.period == "year" && period.year != null) {
            runCatching { client.replayMonths(period.year) }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        _state.update {
            if (it.selectedPeriodId != period.id) it
            else it.copy(
                periodSummary = summary,
                months = months,
                selectedTabId = period.id,
                loading = false,
                failed = summary == null,
                tabLoading = false,
            )
        }
        if (period.period == "year" && months.isNotEmpty()) {
            loadMonthSummaries(client, period.id, months)
        }
    }

    /** the by-month sections need each month's top three, so read the non-empty months together */
    private suspend fun loadMonthSummaries(
        client: AppleClient,
        periodId: String,
        months: List<AppleReplayPeriod>,
    ) {
        val targets = months.filter { it.stats.hasListening }
        if (targets.isEmpty()) return
        val loaded = coroutineScope {
            targets.map { month ->
                async {
                    month.id to runCatching { client.replaySummary(month.id) }.getOrNull()
                }
            }.awaitAll().mapNotNull { (id, summary) -> summary?.let { id to it } }.toMap()
        }
        _state.update {
            if (it.selectedPeriodId != periodId) it
            else it.copy(monthSummaries = it.monthSummaries + loaded)
        }
    }

    /** the Replay card's one step: the years Apple keeps, and the playlist each year is */
    override suspend fun replayYears(): List<AppleReplayYear> = withContext(Dispatchers.IO) {
        val pair = tokens.read() ?: return@withContext emptyList()
        runCatching { AppleClient(pair).replayYears() }.getOrNull().orEmpty()
    }

    override suspend fun replayPlaylistId(year: AppleReplayYear): String? = withContext(Dispatchers.IO) {
        val pair = tokens.read() ?: return@withContext null
        runCatching { AppleClient(pair).replayPlaylistId(year.summaryId) }.getOrNull()
    }

    /** Apple's generated share card URL for the summary on screen; null when Apple refused */
    suspend fun shareUrl(
        summary: AppleReplaySummary,
        assetKind: String? = null,
    ): String? = withContext(Dispatchers.IO) {
        val pair = tokens.read() ?: return@withContext null
        runCatching {
            AppleClient(pair, pageCache).replayShareAsset(
                summaryId = summary.period.id,
                assetKind = assetKind ?: summary.period.shareAssetKind,
                year = summary.period.year,
            )
        }.getOrNull()
    }
}
