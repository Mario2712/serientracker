package io.github.mario2712.serientracker.domain

import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.EpisodeViewEntity
import io.github.mario2712.serientracker.data.local.SeriesWithSeasons
import io.github.mario2712.serientracker.data.local.counts
import io.github.mario2712.serientracker.data.local.effectiveWatcher
import io.github.mario2712.serientracker.data.local.isWatched

/** Who watched which episode: order of episodes, per person progress. */
object WatcherProgress {

    /** The two people; "Beide" counts for both. */
    val PEOPLE = listOf(Watcher.ME, Watcher.JOHANNA)

    fun includes(watcher: Watcher?, person: Watcher): Boolean = watcher == person || watcher == Watcher.BOTH

    /** An episode with its season number, in viewing order. */
    data class Item(val season: Int, val episode: EpisodeEntity)

    /**
     * Counting episodes in viewing order: regular episodes by season and number; every special after the last
     * regular episode that aired on or before it (specials without air date at the end).
     */
    fun timeline(data: SeriesWithSeasons): List<Item> {
        val regular = data.seasons.filter { it.season.number > 0 }.sortedBy { it.season.number }
            .flatMap { s -> s.episodes.filter { it.counts }.sortedBy { it.number }.map { Item(s.season.number, it) } }
        val specials = data.seasons.filter { it.season.number == 0 }
            .flatMap { s -> s.episodes.filter { it.counts }.map { Item(0, it) } }
            .sortedWith(compareBy<Item, Long?>(nullsLast()) { it.episode.airDate }.thenBy { it.episode.number })
        if (specials.isEmpty()) return regular
        val result = regular.toMutableList()
        specials.forEach { sp ->
            val date = sp.episode.airDate
            val after = if (date == null) result.size else result.indexOfLast { it.season > 0 && (it.episode.airDate ?: Long.MAX_VALUE) <= date } + 1
            // Keep specials with the same anchor in their own order.
            var at = after
            while (at < result.size && result[at].season == 0) at++
            result.add(if (date == null) result.size else at, sp)
        }
        return result
    }

    /** All effective watchers of an episode's viewings (first viewing and further ones). */
    fun viewers(episode: EpisodeEntity, views: List<EpisodeViewEntity>, series: Watcher?): List<Watcher?> =
        if (!episode.isWatched) emptyList()
        else listOf(effectiveWatcher(episode.watchedBy, series)) + views.map { effectiveWatcher(it.watchedBy, series) }

    /**
     * Last episode each person has seen (null = nothing yet), only when at least one viewing has its own "Wer"
     * and the two differ; otherwise null (nothing to show).
     */
    fun personProgress(data: SeriesWithSeasons, views: List<EpisodeViewEntity>): Map<Watcher, Item?>? {
        val byEpisode = views.groupBy { it.episodeId }
        val items = timeline(data)
        val anyOwn = items.any { it.episode.watchedBy != null } || views.any { it.watchedBy != null }
        if (!anyOwn) return null
        val result = PEOPLE.associateWith { person ->
            items.lastOrNull { item ->
                viewers(item.episode, byEpisode[item.episode.id].orEmpty(), data.series.watcher).any { includes(it, person) }
            }
        }
        return result.takeIf { it.values.map { v -> v?.episode?.id }.distinct().size > 1 }
    }

    /** "S02E04" or "Special „Titel“". */
    fun label(item: Item?): String = when {
        item == null -> "noch nichts"
        item.season == 0 -> item.episode.title?.let { "Special „$it“" } ?: "Special ${item.episode.number}"
        else -> Progress.episodeCode(item.season, item.episode.number)
    }

    /** Short badge for an episode whose viewers differ from the series' "Wer" (null = no badge). */
    fun badge(episode: EpisodeEntity, views: List<EpisodeViewEntity>, series: Watcher?): String? {
        val who = viewers(episode, views, series).distinct()
        if (who.isEmpty() || who == listOf(series)) return null
        val merged = when {
            who.contains(Watcher.BOTH) || (who.contains(Watcher.ME) && who.contains(Watcher.JOHANNA)) -> Watcher.BOTH
            else -> who.firstOrNull { it != null }
        }
        if (merged == series) return null
        return when (merged) {
            Watcher.ME -> "Ich"
            Watcher.JOHANNA -> "J"
            Watcher.BOTH -> "B"
            null -> null
        }
    }
}
