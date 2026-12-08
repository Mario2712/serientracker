package io.github.mario2712.serientracker.data

import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.SeasonEntity
import io.github.mario2712.serientracker.data.local.SeasonWithEpisodes
import io.github.mario2712.serientracker.data.local.SeriesEntity
import io.github.mario2712.serientracker.data.local.SeriesWithSeasons
import io.github.mario2712.serientracker.data.stats.MoreStatsCalculator
import io.github.mario2712.serientracker.domain.EpisodeKind
import io.github.mario2712.serientracker.domain.WatchStatus
import io.github.mario2712.serientracker.domain.Watcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class MoreStatsTest {

    private val today = LocalDate.of(2026, 12, 8)
    private fun at(date: String, hour: Int = 20) =
        LocalDate.parse(date).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private var nextId = 1L
    private fun ep(
        n: Int,
        watchedAt: Long? = null,
        rating: Int? = null,
        runtime: Int? = 60,
        airDate: LocalDate? = null,
        watchedBy: Watcher? = null,
        imported: Boolean = false,
    ) = EpisodeEntity(
        id = nextId++, seasonId = 0, number = n, watchedAt = watchedAt, rating = rating, runtime = runtime,
        watchedAtImported = imported, kind = EpisodeKind.REGULAR, airDate = airDate?.toEpochDay(),
        watchedZone = "UTC", watchedBy = watchedBy?.name,
    )

    private fun series(id: Long, title: String, genre: String?, watcher: Watcher?, status: WatchStatus, vararg seasons: Pair<Int, List<EpisodeEntity>>) =
        SeriesWithSeasons(
            series = SeriesEntity(id = id, title = title, genre = genre, watcher = watcher, status = status),
            seasons = seasons.map { (n, eps) -> SeasonWithEpisodes(SeasonEntity(id = id * 10 + n, seriesId = id, number = n), eps) },
            importProgress = null,
        )

    private val data = listOf(
        // Finished in 2025, 3 days in a row, together; ratings 9, 9 (S1) and 5, 5 (S2).
        series(
            1, "Dark", "Drama", Watcher.BOTH, WatchStatus.COMPLETED,
            1 to listOf(ep(1, at("2025-03-01"), 9, airDate = LocalDate.of(2017, 12, 1)), ep(2, at("2025-03-01", 23), 9)),
            2 to listOf(ep(1, at("2025-03-02"), 5), ep(2, at("2025-03-03"), 5)),
        ),
        // 2026: four days in a row up to yesterday, Johanna dropped out after E2.
        series(
            2, "Severance", "Drama, Mystery", Watcher.BOTH, WatchStatus.WATCHING,
            1 to listOf(
                ep(1, at("2026-12-04"), airDate = LocalDate.of(2022, 2, 18)),
                ep(2, at("2026-12-05")),
                ep(3, at("2026-12-06"), watchedBy = Watcher.ME),
                ep(4, at("2026-12-07"), watchedBy = Watcher.ME),
                ep(5, airDate = LocalDate.of(2026, 1, 1)),
                ep(6, airDate = LocalDate.of(2027, 5, 1)), // not aired yet: not part of the forecast
            ),
        ),
        // Dropped after 1 episode.
        series(3, "Lost", "Mystery", Watcher.ME, WatchStatus.DROPPED, 1 to listOf(ep(1, at("2026-06-10", 12)), ep(2), ep(3))),
    )

    private val more = MoreStatsCalculator.compute(data, emptyMap(), today)

    @Test
    fun `streaks count consecutive days and run up to yesterday`() {
        val days = setOf(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 1))
        val (current, longest) = MoreStatsCalculator.streaks(days, today)
        assertEquals(2, current)
        assertEquals(2, longest.days)
        assertEquals(0, MoreStatsCalculator.streaks(days, today.plusDays(2)).first)

        assertEquals(4, more.time.currentStreak)
        assertEquals(4, more.time.longestStreak.days)
        assertEquals(LocalDate.of(2026, 12, 4), more.time.longestStreak.from)
    }

    @Test
    fun `tempo and months`() {
        // 9 viewings on 8 days.
        assertEquals(9.0 / 8, more.time.avgPerActiveDay!!, 0.001)
        assertEquals(12, more.time.hoursPerMonth.size)
        assertEquals(4.0, more.time.hoursPerMonth.last().value, 0.001)
        assertEquals(7, more.time.weekdays.size)
    }

    @Test
    fun `rating histogram and season curve`() {
        assertEquals(2.0, more.ratings.histogram[8].value, 0.0)
        assertEquals(2.0, more.ratings.histogram[4].value, 0.0)
        assertEquals(1, more.ratings.seasonCurves.size)
        assertEquals(4.0, more.ratings.seasonCurves.first().value, 0.001)
        assertTrue(more.ratings.byGenre.single().label == "Drama")
    }

    @Test
    fun `completion, drop and forecast`() {
        val s = more.series
        assertEquals(1, s.finished)
        assertEquals(1, s.dropped)
        assertEquals(50, s.completionRate)
        assertEquals(1.0, s.avgEpisodesBeforeDrop!!, 0.001)
        // Severance: 1 aired episode left, 4 in the last 8 weeks → 0.5 per week → 2 weeks.
        val forecast = s.forecasts.single()
        assertEquals("Severance", forecast.label)
        assertEquals(2.0, forecast.value, 0.0)
        assertEquals(listOf("2010er", "2020er"), s.decades.map { it.label })
        assertEquals(60.0, s.avgRuntime!!, 0.001)
        assertEquals("Dark", s.longestFinished!!.label)
    }

    @Test
    fun `wir splits hours per person and finds the drop-out`() {
        val dec = more.wir.months.last()
        assertEquals(2.0, dec.together, 0.001)
        assertEquals(2.0, dec.me, 0.001)
        assertEquals(0.0, dec.johanna, 0.001)
        val split = more.wir.splits.single()
        assertEquals("Severance", split.label)
        assertTrue(split.detail.contains("S01E04"))
        assertTrue(split.detail.contains("S01E02"))
        assertEquals("Drama", more.wir.genresJohanna.first().label)
    }

    @Test
    fun `records`() {
        val r = more.records
        assertTrue(r.milestones.isEmpty())
        assertEquals(4, r.longestStreak.days)
        assertEquals(2, r.recordDay!!.episodes)
        assertEquals(LocalDate.of(2025, 3, 1), r.recordDay!!.date)
        assertEquals("Dark", r.binge!!.title)
        assertNull(r.rewatchKing)
        assertTrue(r.firstViewing!!.label.startsWith("Dark"))
    }

    @Test
    fun `year in review per year with comparison`() {
        assertEquals(listOf(2026, 2025), more.wrapped.map { it.year })
        val y26 = more.wrapped[0]
        assertEquals(5, y26.episodes)
        assertEquals(5.0, y26.hours, 0.001)
        assertEquals("Severance", y26.topSeries.first().label)
        assertEquals(2, y26.started)
        assertTrue(y26.finished.isEmpty())
        assertEquals(4, y26.previousEpisodes)
        assertEquals(40, y26.togetherShare)
        val y25 = more.wrapped[1]
        assertEquals(listOf("Dark"), y25.finished)
        assertEquals(25, y25.nightShare)
        assertEquals(9.0, y25.bestEpisode!!.rating, 0.0)
        assertNull(y25.previousEpisodes)
        assertEquals(3, y25.longestStreak.days)
    }
}
