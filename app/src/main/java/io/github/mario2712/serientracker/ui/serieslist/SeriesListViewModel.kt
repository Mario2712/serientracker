package io.github.mario2712.serientracker.ui.serieslist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mario2712.serientracker.data.local.SeriesOverview
import io.github.mario2712.serientracker.data.repository.SeriesRepository
import io.github.mario2712.serientracker.data.settings.SettingsRepository
import io.github.mario2712.serientracker.domain.WatchStatus
import io.github.mario2712.serientracker.domain.WatcherFilter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mario2712.serientracker.data.local.SeriesEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeriesListUiState(
    val items: List<SeriesOverview> = emptyList(),
    val filter: WatchStatus? = null,
    val watcherFilter: WatcherFilter? = null,
    val query: String = "",
    val sort: SeriesSort = SeriesSort.RECENT,
    val genre: String? = null,
    val genres: List<String> = emptyList(),
    val unsyncedCount: Int = 0,
    val counts: Map<WatchStatus, Int> = emptyMap(),
    /** Filter "Neue Folgen": caught up series with new aired episodes. */
    val newEpisodesOnly: Boolean = false,
    val newEpisodesCount: Int = 0,
    val isLoading: Boolean = true,
)

private data class ListFilters(
    val status: WatchStatus? = WatchStatus.WATCHING,
    val watcher: WatcherFilter? = null,
    val newEpisodesOnly: Boolean = false,
)

@OptIn(FlowPreview::class)
class SeriesListViewModel(
    private val repository: SeriesRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val filters = MutableStateFlow(ListFilters())

    /** Search text: shown immediately in the text field, the list follows slightly debounced. */
    private val queryText = MutableStateFlow("")
    val query: StateFlow<String> = queryText

    /** Catch-up mode: ticks count as "watched earlier" (banner + menu entry). */
    val catchUpMode: StateFlow<Boolean> = settings.catchUpMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** One-time question after the update: series paused only by new episodes (null = nothing to ask). */
    var pausedCandidates by mutableStateOf<List<SeriesEntity>?>(null)
        private set

    init {
        viewModelScope.launch {
            if (settings.pausedReviewDone.first()) return@launch
            val found = repository.autoPausedCandidates()
            if (found.isEmpty()) settings.setPausedReviewDone() else pausedCandidates = found
        }
    }

    /** [ids] null = leave all paused. */
    fun answerPausedReview(ids: List<Long>?) {
        pausedCandidates = null
        viewModelScope.launch {
            if (!ids.isNullOrEmpty()) repository.markCaughtUp(ids)
            settings.setPausedReviewDone()
        }
    }

    fun postponePausedReview() {
        pausedCandidates = null
    }

    fun setCatchUpMode(on: Boolean) {
        viewModelScope.launch { settings.setCatchUpMode(on) }
    }

    val uiState: StateFlow<SeriesListUiState> =
        combine(
            repository.observeOverview(),
            filters,
            queryText.debounce(150).map { it.trim() }.distinctUntilChanged(),
            repository.observeUnsyncedCount().distinctUntilChanged(),
            settings.listPreferences.distinctUntilChanged(),
        ) { all, f, q, unsynced, (sortName, genre) ->
            val sort = SeriesSort.from(sortName)
            // Status counts follow the other filters and the search, so the chips match the list.
            val visible = all.filter {
                (f.watcher == null || f.watcher.accepts(it.series.watcher)) &&
                    SeriesListLogic.matchesGenre(it, genre) &&
                    (
                        q.isEmpty() ||
                            it.series.title.contains(q, ignoreCase = true) ||
                            it.series.label?.contains(q, ignoreCase = true) == true ||
                            it.series.originalTitle?.contains(q, ignoreCase = true) == true
                        )
            }
            val shown = if (f.newEpisodesOnly) visible.filter(SeriesListLogic::hasNewEpisodes)
            else visible.filter { f.status == null || it.series.status == f.status }
            SeriesListUiState(
                items = SeriesListLogic.sort(shown, sort),
                filter = if (f.newEpisodesOnly) null else f.status,
                watcherFilter = f.watcher,
                query = q,
                sort = sort,
                genre = genre,
                genres = SeriesListLogic.genres(all),
                unsyncedCount = unsynced,
                counts = visible.groupingBy { it.series.status }.eachCount(),
                newEpisodesOnly = f.newEpisodesOnly,
                newEpisodesCount = visible.count(SeriesListLogic::hasNewEpisodes),
                isLoading = false,
            )
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesListUiState())

    fun setFilter(status: WatchStatus?) = filters.update { it.copy(status = status, newEpisodesOnly = false) }

    fun setNewEpisodesFilter() = filters.update { it.copy(newEpisodesOnly = true) }

    fun setWatcherFilter(value: WatcherFilter?) = filters.update { it.copy(watcher = value) }

    fun setQuery(text: String) {
        queryText.value = text
    }

    fun setSort(sort: SeriesSort) {
        viewModelScope.launch { settings.setListSort(sort.name) }
    }

    fun setGenre(genre: String?) {
        viewModelScope.launch { settings.setListGenre(genre) }
    }

    fun watchNext(seriesId: Long) {
        viewModelScope.launch { repository.watchNextEpisode(seriesId) }
    }
}
