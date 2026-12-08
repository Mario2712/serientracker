package io.github.mario2712.serientracker.ui.seriesdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.mario2712.serientracker.data.local.SeriesWithSeasons
import io.github.mario2712.serientracker.data.repository.SeriesRepository
import io.github.mario2712.serientracker.data.repository.TmdbSyncRepository
import io.github.mario2712.serientracker.data.settings.SettingsRepository
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.coroutines.cancellation.CancellationException
import io.github.mario2712.serientracker.domain.EpisodeKind
import io.github.mario2712.serientracker.domain.Watcher
import io.github.mario2712.serientracker.data.local.EpisodeViewEntity
import kotlinx.coroutines.flow.Flow
import io.github.mario2712.serientracker.ui.navigation.Routes
import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.counts
import io.github.mario2712.serientracker.data.local.isWatched
import io.github.mario2712.serientracker.domain.WatcherProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SeriesDetailUiState {
    data object Loading : SeriesDetailUiState
    data object NotFound : SeriesDetailUiState
    /** Everything the screen shows, computed off the main thread so composition only draws. */
    data class Loaded(
        val data: SeriesWithSeasons,
        val watched: Int = 0,
        val total: Int = 0,
        /** Next regular episode: season number and episode. */
        val next: Pair<Int, EpisodeEntity>? = null,
        val personProgress: Map<Watcher, WatcherProgress.Item?>? = null,
        /** Episode id → "Ich" / "J" / "B" when it differs from the series. */
        val badges: Map<Long, String> = emptyMap(),
        /** Episode id → number of further viewings. */
        val rewatchCounts: Map<Long, Int> = emptyMap(),
        /** Average episode rating and number of rated episodes. */
        val rated: Pair<Double, Int>? = null,
        /** Unwatched episodes that already aired (or have no date). */
        val unwatchedAired: Int = 0,
    ) : SeriesDetailUiState
}

class SeriesDetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: SeriesRepository,
    private val syncRepository: TmdbSyncRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val catchUpMode: StateFlow<Boolean> = settings.catchUpMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun stopCatchUp() {
        viewModelScope.launch { settings.setCatchUpMode(false) }
    }

    /** Excel differences and Excel details can be switched off in the settings. */
    val showExcel: StateFlow<Boolean> = settings.showExcelComparisons
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Feedback for "Von TMDB aktualisieren". */
    var message by mutableStateOf<String?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set

    fun refreshFromTmdb() {
        if (refreshing) return
        viewModelScope.launch {
            refreshing = true
            message = try {
                val before = (uiState.value as? SeriesDetailUiState.Loaded)?.data?.seasons?.sumOf { it.episodes.size } ?: 0
                val report = syncRepository.refresh(seriesId)
                when {
                    report == null -> "Serie ist nicht mit TMDB verknüpft."
                    report.total > before -> "${report.total - before} neue Folgen."
                    else -> "Keine neuen Folgen."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Fehler: ${e.message ?: e::class.simpleName}"
            } finally {
                refreshing = false
            }
        }
    }

    fun clearMessage() { message = null }

    val seriesId: Long = checkNotNull(savedStateHandle[Routes.ARG_SERIES_ID])

    val uiState: StateFlow<SeriesDetailUiState> = combine(
        repository.observeSeries(seriesId),
        repository.observeSeriesViews(seriesId),
        repository.observeRewatchCounts(seriesId),
    ) { series, views, counts -> if (series == null) SeriesDetailUiState.NotFound else loaded(sorted(series), views, counts) }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SeriesDetailUiState.Loading)

    private fun loaded(data: SeriesWithSeasons, views: List<EpisodeViewEntity>, counts: Map<Long, Int>): SeriesDetailUiState.Loaded {
        // Hidden episodes do not count anywhere; "next" follows the regular episodes.
        val all = data.seasons.flatMap { s -> s.episodes.filter { it.counts }.map { s.season.number to it } }
        val viewsByEpisode = views.groupBy { it.episodeId }
        val today = LocalDate.now().toEpochDay()
        val ratings = all.mapNotNull { it.second.rating }
        return SeriesDetailUiState.Loaded(
            data = data,
            watched = all.count { it.second.isWatched },
            total = all.size,
            next = all.firstOrNull { it.second.kind == EpisodeKind.REGULAR && !it.second.isWatched },
            personProgress = WatcherProgress.personProgress(data, views),
            badges = buildMap {
                all.forEach { (_, ep) ->
                    WatcherProgress.badge(ep, viewsByEpisode[ep.id].orEmpty(), data.series.watcher)?.let { put(ep.id, it) }
                }
            },
            rewatchCounts = counts,
            rated = ratings.takeIf { it.isNotEmpty() }?.let { it.average() to it.size },
            unwatchedAired = all.count { !it.second.isWatched && (it.second.airDate ?: Long.MIN_VALUE) <= today },
        )
    }

    /** Who watched one viewing; [viewId] null = first viewing, [watcher] null = like the series. */
    fun setViewingWatcher(episodeId: Long, viewId: Long?, watcher: Watcher?) {
        viewModelScope.launch { repository.setViewingWatcher(seriesId, episodeId, viewId, watcher) }
    }

    /** "Ab dieser Folge nur noch …". */
    fun watchOnlyFrom(episodeId: Long, watcher: Watcher) {
        viewModelScope.launch { repository.watchOnlyFrom(seriesId, episodeId, watcher) }
    }

    /** Further viewings of one episode (for the episode sheet). */
    fun views(episodeId: Long): Flow<List<EpisodeViewEntity>> = repository.observeViews(episodeId)

    fun watchAgain(episodeId: Long) {
        viewModelScope.launch { repository.watchAgain(seriesId, episodeId) }
    }

    fun watchSeasonAgain(seasonId: Long) {
        viewModelScope.launch { repository.watchSeasonAgain(seriesId, seasonId) }
    }

    /** [viewId] null = first viewing. */
    fun deleteViewing(episodeId: Long, viewId: Long?) {
        viewModelScope.launch { repository.deleteViewing(seriesId, episodeId, viewId) }
    }

    fun setViewingTime(episodeId: Long, viewId: Long?, watchedAt: Long, zone: String) {
        viewModelScope.launch { repository.setViewingTime(seriesId, episodeId, viewId, watchedAt, zone) }
    }

    /** New entry for the same show (rewatch, someone watching alone) without progress. */
    fun duplicate(watcher: Watcher?, label: String?, onCreated: (Long) -> Unit) {
        viewModelScope.launch { onCreated(repository.duplicateSeries(seriesId, watcher, label)) }
    }

    fun setWatchedAt(episodeId: Long, watchedAt: Long) {
        viewModelScope.launch { repository.setEpisodeWatchedAt(seriesId, episodeId, watchedAt) }
    }

    fun setRating(episodeId: Long, rating: Int?) {
        viewModelScope.launch { repository.setEpisodeRating(seriesId, episodeId, rating) }
    }

    fun countAndWatch(episodeId: Long, seasonNumber: Int) {
        viewModelScope.launch { repository.countAndWatch(seriesId, episodeId, seasonNumber) }
    }

    fun setKind(episodeId: Long, kind: EpisodeKind) {
        viewModelScope.launch { repository.setEpisodeKind(seriesId, episodeId, kind) }
    }

    fun addCustomSpecial(title: String, airDate: Long?, watched: Boolean) {
        viewModelScope.launch { repository.addCustomSpecial(seriesId, title, airDate, watched) }
    }

    fun deleteCustomEpisode(episodeId: Long) {
        viewModelScope.launch { repository.deleteCustomEpisode(seriesId, episodeId) }
    }

    fun toggleEpisode(episodeId: Long, watched: Boolean) {
        viewModelScope.launch { repository.setEpisodeWatched(seriesId, episodeId, watched) }
    }

    fun toggleSeason(seasonId: Long, watched: Boolean) {
        viewModelScope.launch { repository.setSeasonWatched(seriesId, seasonId, watched) }
    }

    fun watchNext() {
        viewModelScope.launch { repository.watchNextEpisode(seriesId) }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.delete(seriesId)
            onDeleted()
        }
    }

    private fun sorted(data: SeriesWithSeasons) = data.copy(
        // Regular seasons first, specials (season 0) at the end.
        seasons = data.seasons
            .sortedBy { if (it.season.number == 0) Int.MAX_VALUE else it.season.number }
            .map { s ->
                // Specials in order of first air date (without date at the end), also custom ones.
                val episodes = if (s.season.number == 0) {
                    s.episodes.sortedWith(compareBy({ it.airDate ?: Long.MAX_VALUE }, { it.number }))
                } else {
                    s.episodes.sortedBy { it.number }
                }
                s.copy(episodes = episodes)
            },
    )
}
