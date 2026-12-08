package io.github.mario2712.serientracker.data.stats

import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.EpisodeViewEntity
import io.github.mario2712.serientracker.data.local.SeriesEntity
import io.github.mario2712.serientracker.data.local.SeriesWithSeasons
import io.github.mario2712.serientracker.data.local.counts
import io.github.mario2712.serientracker.data.local.effectiveWatcher
import io.github.mario2712.serientracker.data.local.isWatched
import io.github.mario2712.serientracker.data.local.zone
import io.github.mario2712.serientracker.data.local.zoneOf
import io.github.mario2712.serientracker.domain.Progress
import io.github.mario2712.serientracker.domain.WatchStatus
import io.github.mario2712.serientracker.domain.Watcher
import io.github.mario2712.serientracker.domain.WatcherProgress
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil

/** One viewing (first or further), normalized for all statistics. [at] null = no exact moment (Excel, catch-up). */
data class StatViewing(
    val series: SeriesEntity,
    val episode: EpisodeEntity,
    val season: Int,
    val at: LocalDateTime?,
    val first: Boolean,
    val watcher: Watcher?,
    /** Runtime, or the series' median; null if unknown. */
    val minutes: Double?,
)

data class Streak(val days: Int, val from: LocalDate?, val to: LocalDate?)

data class TimeMore(
    val currentStreak: Int,
    val longestStreak: Streak,
    val avgPerActiveDay: Double?,
    val hoursPerMonth: List<Bar>,
    val weekdays: List<Bar>,
)

data class RatingMore(
    /** "1".."10" → number of rated episodes. */
    val histogram: List<Bar>,
    val byGenre: List<Bar>,
    /** Series with the biggest gap between best and weakest season. */
    val seasonCurves: List<Bar>,
)

data class SeriesMore(
    val finished: Int,
    val dropped: Int,
    /** Finished among finished + dropped, 0..100; null without both. */
    val completionRate: Int?,
    val avgEpisodesBeforeDrop: Double?,
    val fastestFinished: List<Bar>,
    val forecasts: List<Bar>,
    val decades: List<Bar>,
    val lengths: List<Bar>,
    val avgRuntime: Double?,
    val shortestFinished: Bar?,
    val longestFinished: Bar?,
)

data class WirMonth(val label: String, val together: Double, val me: Double, val johanna: Double)

data class WirStats(
    /** Hours per month, last 12 months. */
    val months: List<WirMonth>,
    val genresMe: List<Bar>,
    val genresJohanna: List<Bar>,
    /** Series where the two stand at different points (someone dropped out or watched alone). */
    val splits: List<Bar>,
)

data class Records(
    /** Milestone (100, 500, …) → date, by real viewings. */
    val milestones: List<Pair<Int, LocalDate>>,
    val longestStreak: Streak,
    val recordDay: DayRecord?,
    val recordMonth: Bar?,
    val binge: DayRecord?,
    val rewatchKing: Bar?,
    val firstViewing: Bar?,
    val longestFinished: Bar?,
)

data class YearWrapped(
    val year: Int,
    val episodes: Int,
    val hours: Double,
    val seriesCount: Int,
    val topSeries: List<Bar>,
    val topGenre: String?,
    val recordMonth: Bar?,
    val recordDay: DayRecord?,
    val binge: DayRecord?,
    val started: Int,
    val finished: List<String>,
    val bestEpisode: RatedItem?,
    /** Share of viewings between 22 and 4 o'clock, 0..100. */
    val nightShare: Int,
    /** Share of viewings watched together, 0..100. */
    val togetherShare: Int,
    val longestStreak: Streak,
    val previousEpisodes: Int?,
    val previousHours: Double?,
    val favoriteWeekday: String?,
) {
    val persona: String
        get() = when {
            nightShare >= 40 -> "Nachteule 🦉"
            binge != null && binge.episodes >= 6 -> "Binge-Watcher 🍿"
            longestStreak.days >= 14 -> "Dauerläufer 🏃"
            togetherShare >= 60 -> "Sofa-Team 🛋️"
            else -> "Genießer 📺"
        }
}

data class MoreStats(
    val time: TimeMore,
    val ratings: RatingMore,
    val series: SeriesMore,
    val wir: WirStats,
    val records: Records,
    /** Newest first. */
    val wrapped: List<YearWrapped>,
)

/** Streaks, rating distribution, completion, "Wir", records and the year in review. Pure functions. */
object MoreStatsCalculator {

    private val MILESTONES = listOf(100, 250, 500, 1000, 1500, 2000, 3000, 4000, 5000, 7500, 10000)
    private const val TOP = 10

    fun viewings(all: List<SeriesWithSeasons>, extraViews: Map<Long, List<EpisodeViewEntity>>): List<StatViewing> =
        all.flatMap { data ->
            val median = data.seasons.flatMap { it.episodes }.mapNotNull { it.runtime }.sorted()
                .let { if (it.isEmpty()) null else it[it.size / 2] }
            data.seasons.flatMap { season ->
                season.episodes.filter { it.counts && it.isWatched }.flatMap { ep ->
                    val minutes = (ep.runtime ?: median)?.toDouble()
                    val first = StatViewing(
                        data.series, ep, season.season.number,
                        if (ep.watchedAtImported) null else local(ep.watchedAt!!, ep.zone),
                        first = true, watcher = effectiveWatcher(ep.watchedBy, data.series.watcher), minutes = minutes,
                    )
                    listOf(first) + extraViews[ep.id].orEmpty().map { v ->
                        StatViewing(
                            data.series, ep, season.season.number,
                            if (v.imported) null else local(v.watchedAt, zoneOf(v.zoneId)),
                            first = false, watcher = effectiveWatcher(v.watchedBy, data.series.watcher), minutes = minutes,
                        )
                    }
                }
            }
        }

    fun compute(
        all: List<SeriesWithSeasons>,
        extraViews: Map<Long, List<EpisodeViewEntity>>,
        today: LocalDate,
    ): MoreStats {
        val views = viewings(all, extraViews)
        val dated = views.filter { it.at != null }
        return MoreStats(
            time = time(dated, today),
            ratings = ratings(all),
            series = series(all, dated, today),
            wir = wir(all, extraViews, dated, today),
            records = records(all, views, dated),
            wrapped = wrapped(all, dated),
        )
    }

    // --- Sehzeit ------------------------------------------------------------------------------

    fun streaks(days: Set<LocalDate>, today: LocalDate): Pair<Int, Streak> {
        if (days.isEmpty()) return 0 to Streak(0, null, null)
        val sorted = days.sorted()
        var best = Streak(1, sorted.first(), sorted.first())
        var start = sorted.first()
        var prev = sorted.first()
        for (d in sorted.drop(1)) {
            if (d == prev.plusDays(1)) {
                prev = d
            } else {
                start = d
                prev = d
            }
            val len = ChronoUnit.DAYS.between(start, prev).toInt() + 1
            if (len > best.days) best = Streak(len, start, prev)
        }
        // Current streak: up to today, or up to yesterday if nothing was watched today yet.
        var current = 0
        var d = if (today in days) today else today.minusDays(1)
        while (d in days) {
            current++
            d = d.minusDays(1)
        }
        return current to best
    }

    private fun longest(days: Set<LocalDate>): Streak =
        if (days.isEmpty()) Streak(0, null, null) else streaks(days, days.max().plusDays(2)).second

    private fun time(dated: List<StatViewing>, today: LocalDate): TimeMore {
        val days = dated.map { it.at!!.toLocalDate() }
        val (current, longest) = streaks(days.toSet(), today)
        val months = (11 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
        val perMonth = dated.groupBy { YearMonth.from(it.at!!) }
        return TimeMore(
            currentStreak = current,
            longestStreak = longest,
            avgPerActiveDay = days.takeIf { it.isNotEmpty() }?.let { it.size.toDouble() / it.toSet().size },
            hoursPerMonth = months.map { m ->
                Bar(monthLabel(m), perMonth[m].orEmpty().sumOf { it.minutes ?: 0.0 } / 60)
            },
            weekdays = DayOfWeek.entries.map { wd ->
                Bar(wd.getDisplayName(TextStyle.FULL, Locale.GERMAN), dated.count { it.at!!.dayOfWeek == wd }.toDouble())
            },
        )
    }

    // --- Bewertung ----------------------------------------------------------------------------

    private fun ratings(all: List<SeriesWithSeasons>): RatingMore {
        val rated = all.flatMap { d -> d.seasons.flatMap { it.episodes }.filter { it.counts && it.rating != null }.map { d.series to it.rating!! } }
        val byGenre = rated.flatMap { (s, r) -> StatsCalculator.genres(s.genre).map { it to r } }
            .groupBy({ it.first }, { it.second })
            .filter { it.value.size >= 3 }
            .map { (g, rs) -> Bar(g, rs.average(), "${rs.size} bewertete Folgen") }
            .sortedByDescending { it.value }
        val curves = all.mapNotNull { d ->
            val seasons = d.seasons.filter { it.season.number > 0 }.mapNotNull { s ->
                val rs = s.episodes.filter { it.counts }.mapNotNull { it.rating }
                if (rs.size >= StatsCalculator.MIN_RATED_EPISODES_PER_SEASON) s.season.number to rs.average() else null
            }
            if (seasons.size < 2) return@mapNotNull null
            val best = seasons.maxBy { it.second }
            val worst = seasons.minBy { it.second }
            Bar(
                d.series.title, best.second - worst.second,
                "beste Staffel ${best.first} (%.1f) · schwächste Staffel ${worst.first} (%.1f)".format(Locale.GERMANY, best.second, worst.second),
                d.series.id,
            )
        }.sortedByDescending { it.value }.take(TOP)
        return RatingMore(
            histogram = (1..10).map { n -> Bar(n.toString(), rated.count { it.second == n }.toDouble()) },
            byGenre = byGenre,
            seasonCurves = curves,
        )
    }

    // --- Serien -------------------------------------------------------------------------------

    private fun series(all: List<SeriesWithSeasons>, dated: List<StatViewing>, today: LocalDate): SeriesMore {
        val withEpisodes = all.filter { d -> d.seasons.any { s -> s.episodes.any { it.counts } } }
        fun counting(d: SeriesWithSeasons) = d.seasons.flatMap { it.episodes }.filter { it.counts }
        val finished = all.filter { it.series.status == WatchStatus.COMPLETED }
        val dropped = all.filter { it.series.status == WatchStatus.DROPPED }
        val droppedWatched = dropped.map { d ->
            val eps = counting(d)
            if (eps.isNotEmpty()) eps.count { it.isWatched } else d.importProgress?.watched ?: 0
        }.filter { it > 0 }
        val firstViewsBySeries = dated.filter { it.first }.groupBy { it.series.id }
        val fastest = finished.mapNotNull { d ->
            val eps = counting(d)
            val v = firstViewsBySeries[d.series.id].orEmpty()
            // Only meaningful when (almost) all episodes have a real date.
            if (eps.size < 5 || v.size < eps.size * 0.8) return@mapNotNull null
            val from = v.minOf { it.at!! }.toLocalDate()
            val to = v.maxOf { it.at!! }.toLocalDate()
            val days = ChronoUnit.DAYS.between(from, to) + 1
            Bar(d.series.title, days.toDouble(), "${eps.size} Folgen in $days Tagen", d.series.id)
        }.sortedBy { it.value }.take(5)
        val since = today.minusWeeks(8)
        val forecasts = all.filter { it.series.status == WatchStatus.WATCHING }.mapNotNull { d ->
            val remaining = counting(d).count { !it.isWatched && (it.airDate ?: Long.MIN_VALUE) <= today.toEpochDay() }
            if (remaining == 0) return@mapNotNull null
            val recent = firstViewsBySeries[d.series.id].orEmpty().count { !it.at!!.toLocalDate().isBefore(since) }
            if (recent == 0) return@mapNotNull null
            val perWeek = recent / 8.0
            val weeks = ceil(remaining / perWeek)
            Bar(d.series.title, weeks, "noch $remaining Folgen · %.1f pro Woche".format(Locale.GERMANY, perWeek), d.series.id)
        }.sortedBy { it.value }
        val decades = withEpisodes.mapNotNull { d ->
            counting(d).mapNotNull { it.airDate }.minOrNull()?.let { LocalDate.ofEpochDay(it).year / 10 * 10 }
        }.groupingBy { it }.eachCount().toSortedMap().map { (dec, n) -> Bar("${dec}er", n.toDouble()) }
        val buckets = listOf(1..10 to "bis 10", 11..25 to "11–25", 26..50 to "26–50", 51..100 to "51–100", 101..250 to "101–250", 251..Int.MAX_VALUE to "über 250")
        val sizes = withEpisodes.map { counting(it).size }
        val runtimes = all.flatMap { counting(it) }.mapNotNull { it.runtime }
        val finishedSized = finished.map { it to counting(it).size }.filter { it.second > 0 }
        fun bar(p: Pair<SeriesWithSeasons, Int>) = Bar(p.first.series.title, p.second.toDouble(), "${p.second} Folgen", p.first.series.id)
        return SeriesMore(
            finished = finished.size,
            dropped = dropped.size,
            completionRate = (finished.size + dropped.size).takeIf { it > 0 }?.let { finished.size * 100 / it },
            avgEpisodesBeforeDrop = droppedWatched.takeIf { it.isNotEmpty() }?.average(),
            fastestFinished = fastest,
            forecasts = forecasts,
            decades = decades,
            lengths = buckets.map { (range, label) -> Bar(label, sizes.count { it in range }.toDouble()) },
            avgRuntime = runtimes.takeIf { it.isNotEmpty() }?.average(),
            shortestFinished = finishedSized.minByOrNull { it.second }?.let(::bar),
            longestFinished = finishedSized.maxByOrNull { it.second }?.let(::bar),
        )
    }

    // --- Wir ----------------------------------------------------------------------------------

    private fun wir(
        all: List<SeriesWithSeasons>,
        extraViews: Map<Long, List<EpisodeViewEntity>>,
        dated: List<StatViewing>,
        today: LocalDate,
    ): WirStats {
        val months = (11 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
        val perMonth = dated.groupBy { YearMonth.from(it.at!!) }
        fun hours(list: List<StatViewing>, w: Watcher) = list.filter { it.watcher == w }.sumOf { it.minutes ?: 0.0 } / 60
        val viewsAll = viewings(all, extraViews)
        fun genres(person: Watcher) = viewsAll.filter { WatcherProgress.includes(it.watcher, person) }
            .flatMap { StatsCalculator.genres(it.series.genre) }
            .groupingBy { it }.eachCount()
            .map { Bar(it.key, it.value.toDouble()) }.sortedByDescending { it.value }.take(5)
        val splits = all.mapNotNull { d ->
            val v = d.seasons.flatMap { s -> s.episodes.flatMap { extraViews[it.id].orEmpty() } }
            val pp = WatcherProgress.personProgress(d, v) ?: return@mapNotNull null
            Bar(
                d.series.title, 0.0,
                pp.entries.joinToString(" · ") { (w, item) -> "${w.label}: " + if (item == null) "noch nichts" else "bis ${WatcherProgress.label(item)}" },
                d.series.id,
            )
        }
        return WirStats(
            months = months.map { m ->
                val list = perMonth[m].orEmpty()
                WirMonth(monthLabel(m), hours(list, Watcher.BOTH), hours(list, Watcher.ME), hours(list, Watcher.JOHANNA))
            },
            genresMe = genres(Watcher.ME),
            genresJohanna = genres(Watcher.JOHANNA),
            splits = splits,
        )
    }

    // --- Rekorde ------------------------------------------------------------------------------

    private fun records(all: List<SeriesWithSeasons>, views: List<StatViewing>, dated: List<StatViewing>): Records {
        val ordered = dated.sortedBy { it.at }
        val milestones = MILESTONES.filter { it <= ordered.size }.map { it to ordered[it - 1].at!!.toLocalDate() }
        val byDay = dated.groupingBy { it.at!!.toLocalDate() }.eachCount()
        val recordDay = byDay.maxWithOrNull(compareBy({ it.value }, { it.key }))?.let { DayRecord(it.key, it.value) }
        val recordMonth = dated.groupingBy { YearMonth.from(it.at!!) }.eachCount()
            .maxWithOrNull(compareBy({ it.value }, { it.key }))
            ?.let { Bar(monthLabel(it.key, long = true), it.value.toDouble()) }
        val binge = dated.groupingBy { it.series.id to it.at!!.toLocalDate() }.eachCount()
            .maxWithOrNull(compareBy({ it.value }, { it.key.second }))
            ?.let { (key, n) -> DayRecord(key.second, n, dated.first { it.series.id == key.first }.series.title, key.first) }
        val rewatch = views.filter { !it.first }.groupBy { it.series.id }.maxByOrNull { it.value.size }
            ?.let { (id, list) -> Bar(list.first().series.title, list.size.toDouble(), "${list.size} weitere Sichtungen", id) }
        val first = ordered.firstOrNull()?.let {
            Bar(
                "${it.series.title} · ${Progress.episodeCode(it.season, it.episode.number)}", 0.0,
                it.at!!.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")), it.series.id,
            )
        }
        val longest = all.filter { it.series.status == WatchStatus.COMPLETED }
            .map { it to it.seasons.flatMap { s -> s.episodes }.count { e -> e.counts } }
            .filter { it.second > 0 }.maxByOrNull { it.second }
            ?.let { Bar(it.first.series.title, it.second.toDouble(), "${it.second} Folgen", it.first.series.id) }
        return Records(
            milestones = milestones,
            longestStreak = longest(dated.map { it.at!!.toLocalDate() }.toSet()),
            recordDay = recordDay,
            recordMonth = recordMonth,
            binge = binge,
            rewatchKing = rewatch,
            firstViewing = first,
            longestFinished = longest,
        )
    }

    // --- Jahresrückblick ----------------------------------------------------------------------

    private fun wrapped(all: List<SeriesWithSeasons>, dated: List<StatViewing>): List<YearWrapped> {
        val byYear = dated.groupBy { it.at!!.year }
        val firstEverReal = dated.groupBy { it.series.id }.mapValues { (_, v) -> v.minOf { it.at!! } }
        val lastEverReal = dated.groupBy { it.series.id }.mapValues { (_, v) -> v.maxOf { it.at!! } }
        val hasImported = all.associate { d ->
            d.series.id to (d.importProgress != null || d.seasons.any { s -> s.episodes.any { it.watchedAtImported } })
        }
        return byYear.keys.sortedDescending().map { year ->
            val list = byYear.getValue(year)
            val prev = byYear[year - 1]
            val hours = list.sumOf { it.minutes ?: 0.0 } / 60
            val bestEp = list.filter { it.episode.rating != null }.maxByOrNull { it.episode.rating!! }?.let {
                RatedItem(
                    "${it.series.title} · ${Progress.episodeCode(it.season, it.episode.number)}",
                    it.episode.title.orEmpty(), it.episode.rating!!.toDouble(), it.series.id,
                )
            }
            val finished = all.filter { d ->
                d.series.status == WatchStatus.COMPLETED && lastEverReal[d.series.id]?.year == year
            }.map { it.series.title }
            YearWrapped(
                year = year,
                episodes = list.size,
                hours = hours,
                seriesCount = list.map { it.series.id }.distinct().size,
                topSeries = list.groupBy { it.series.id }
                    .map { (id, v) -> Bar(v.first().series.title, v.size.toDouble(), seriesId = id) }
                    .sortedByDescending { it.value }.take(5),
                topGenre = list.flatMap { StatsCalculator.genres(it.series.genre) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
                recordMonth = list.groupingBy { YearMonth.from(it.at!!) }.eachCount().maxByOrNull { it.value }
                    ?.let { Bar(monthLabel(it.key, long = true), it.value.toDouble()) },
                recordDay = list.groupingBy { it.at!!.toLocalDate() }.eachCount().maxWithOrNull(compareBy({ it.value }, { it.key }))
                    ?.let { DayRecord(it.key, it.value) },
                binge = list.groupingBy { it.series.id to it.at!!.toLocalDate() }.eachCount()
                    .maxWithOrNull(compareBy({ it.value }, { it.key.second }))
                    ?.let { (key, n) -> DayRecord(key.second, n, list.first { it.series.id == key.first }.series.title, key.first) },
                started = firstEverReal.count { (id, at) -> at.year == year && hasImported[id] != true },
                finished = finished,
                bestEpisode = bestEp,
                nightShare = list.count { it.at!!.hour >= 22 || it.at.hour < 4 } * 100 / list.size,
                togetherShare = list.count { it.watcher == Watcher.BOTH } * 100 / list.size,
                longestStreak = longest(list.map { it.at!!.toLocalDate() }.toSet()),
                previousEpisodes = prev?.size,
                previousHours = prev?.sumOf { it.minutes ?: 0.0 }?.div(60),
                favoriteWeekday = list.groupingBy { it.at!!.dayOfWeek }.eachCount().maxByOrNull { it.value }
                    ?.key?.getDisplayName(TextStyle.FULL, Locale.GERMAN),
            )
        }
    }

    private fun monthLabel(m: YearMonth, long: Boolean = false): String =
        if (long) "${m.month.getDisplayName(TextStyle.FULL, Locale.GERMAN)} ${m.year}"
        else "%02d/%02d".format(m.monthValue, m.year % 100)

    private fun local(millis: Long, zone: java.time.ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)
}
