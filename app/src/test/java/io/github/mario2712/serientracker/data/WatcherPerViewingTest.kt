package io.github.mario2712.serientracker.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.mario2712.serientracker.data.export.BackupRepository
import io.github.mario2712.serientracker.data.local.AppDatabase
import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.SeasonEntity
import io.github.mario2712.serientracker.data.local.SeasonWithEpisodes
import io.github.mario2712.serientracker.data.local.SeriesEntity
import io.github.mario2712.serientracker.data.local.SeriesWithSeasons
import io.github.mario2712.serientracker.data.local.effectiveWatcher
import io.github.mario2712.serientracker.data.repository.SeriesRepository
import io.github.mario2712.serientracker.data.stats.StatsCalculator
import io.github.mario2712.serientracker.domain.WatchStatus
import io.github.mario2712.serientracker.domain.Watcher
import io.github.mario2712.serientracker.domain.WatcherProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class WatcherPerViewingTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: SeriesRepository
    private var seriesId = 0L
    private var s1 = 0L
    private var s2 = 0L

    @Before
    fun setUp() = runTest {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        repo = SeriesRepository(db, currentZone = { "Europe/Vienna" })
        seriesId = db.seriesDao().insert(SeriesEntity(title = "Dark", status = WatchStatus.WATCHING, watcher = Watcher.BOTH))
        s1 = db.episodeDao().insertSeason(SeasonEntity(seriesId = seriesId, number = 1))
        s2 = db.episodeDao().insertSeason(SeasonEntity(seriesId = seriesId, number = 2))
        db.episodeDao().insertEpisodes((1..3).map { EpisodeEntity(seasonId = s1, number = it, runtime = 60) })
        db.episodeDao().insertEpisodes((1..3).map { EpisodeEntity(seasonId = s2, number = it, runtime = 60) })
    }

    @After
    fun tearDown() = db.close()

    private suspend fun ep(season: Long, n: Int) = db.episodeDao().getEpisodes(season).first { it.number == n }
    private suspend fun data() = db.seriesDao().observeSeries(seriesId).first()!!
    private suspend fun watcherOf(season: Long, n: Int) =
        effectiveWatcher(ep(season, n).watchedBy, db.seriesDao().getSeries(seriesId)!!.watcher)

    @Test
    fun `watch only from keeps the past and switches the series`() = runTest {
        repo.setSeasonWatched(seriesId, s1, true)
        repo.setEpisodeWatched(seriesId, ep(s2, 1).id, true)
        repo.setEpisodeWatched(seriesId, ep(s2, 2).id, true)
        assertNull(WatcherProgress.personProgress(data(), emptyList())) // nobody differs yet

        repo.watchOnlyFrom(seriesId, ep(s2, 1).id, Watcher.ME)

        assertEquals(Watcher.ME, db.seriesDao().getSeries(seriesId)!!.watcher)
        assertEquals(Watcher.BOTH, watcherOf(s1, 3))
        assertEquals(Watcher.ME, watcherOf(s2, 1))
        assertEquals(Watcher.ME, watcherOf(s2, 2))
        // A new tick follows the series.
        repo.setEpisodeWatched(seriesId, ep(s2, 3).id, true)
        assertEquals(Watcher.ME, watcherOf(s2, 3))

        val progress = WatcherProgress.personProgress(data(), emptyList())!!
        assertEquals("S02E03", WatcherProgress.label(progress[Watcher.ME]))
        assertEquals("S01E03", WatcherProgress.label(progress[Watcher.JOHANNA]))
        assertEquals("B", WatcherProgress.badge(ep(s1, 1), emptyList(), Watcher.ME))
        assertNull(WatcherProgress.badge(ep(s2, 1), emptyList(), Watcher.ME))

        // Unticking forgets who watched.
        repo.setEpisodeWatched(seriesId, ep(s1, 1).id, false)
        assertNull(ep(s1, 1).watchedBy)
    }

    @Test
    fun `single viewing watcher, like the series when equal`() = runTest {
        val e = ep(s1, 1).id
        repo.setEpisodeWatched(seriesId, e, true)
        repo.watchAgain(seriesId, e)
        val view = db.episodeViewDao().forEpisode(e).single()
        repo.setViewingWatcher(seriesId, e, view.id, Watcher.JOHANNA)
        repo.setViewingWatcher(seriesId, e, null, Watcher.BOTH) // same as series → stored as null
        assertNull(ep(s1, 1).watchedBy)
        assertEquals("JOHANNA", db.episodeViewDao().forEpisode(e).single().watchedBy)

        // Deleting the first viewing moves the further one up, with its "Wer".
        repo.deleteViewing(seriesId, e, null)
        assertEquals("JOHANNA", ep(s1, 1).watchedBy)
    }

    @Test
    fun `who is noted before ticking and kept when ticked`() = runTest {
        val e = ep(s1, 1).id
        repo.setViewingWatcher(seriesId, e, null, Watcher.JOHANNA) // not watched yet
        repo.setEpisodeWatched(seriesId, e, true)
        assertEquals("JOHANNA", ep(s1, 1).watchedBy)
        repo.setSeasonWatched(seriesId, s1, true)
        assertEquals("JOHANNA", ep(s1, 1).watchedBy)
        repo.setEpisodeWatched(seriesId, e, false)
        assertNull(ep(s1, 1).watchedBy)
    }

    @Test
    fun `watch only from an unwatched episode switches the series`() = runTest {
        repo.setSeasonWatched(seriesId, s1, true)
        repo.watchOnlyFrom(seriesId, ep(s2, 1).id, Watcher.JOHANNA)
        assertEquals(Watcher.JOHANNA, db.seriesDao().getSeries(seriesId)!!.watcher)
        assertEquals(Watcher.BOTH, watcherOf(s1, 2))
        repo.setEpisodeWatched(seriesId, ep(s2, 1).id, true)
        assertEquals(Watcher.JOHANNA, watcherOf(s2, 1))
    }

    @Test
    fun `archive keeps who watched`() = runTest {
        repo.setSeasonWatched(seriesId, s1, true)
        repo.setViewingWatcher(seriesId, ep(s1, 2).id, null, Watcher.JOHANNA)
        repo.watchAgain(seriesId, ep(s1, 2).id)
        val view = db.episodeViewDao().forEpisode(ep(s1, 2).id).single()
        repo.setViewingWatcher(seriesId, ep(s1, 2).id, view.id, Watcher.ME)

        val bytes = ByteArrayOutputStream().also { BackupRepository(db, "test").export(it) }.toByteArray()
        val other = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        try {
            BackupRepository(other, "test").restore(ByteArrayInputStream(bytes))
            val episodes = other.seriesDao().getAllWithSeasons().single().seasons.first { it.season.number == 1 }.episodes
            val e2 = episodes.first { it.number == 2 }
            assertEquals("JOHANNA", e2.watchedBy)
            assertEquals("ME", other.episodeViewDao().forEpisode(e2.id).single().watchedBy)
            assertNull(episodes.first { it.number == 1 }.watchedBy)
        } finally {
            other.close()
        }
    }

    @Test
    fun `statistics count every viewing by its own watcher`() {
        val at = LocalDate.of(2026, 11, 1).atTime(20, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val data = SeriesWithSeasons(
            series = SeriesEntity(id = 1, title = "Dark", status = WatchStatus.WATCHING, watcher = Watcher.ME),
            seasons = listOf(
                SeasonWithEpisodes(
                    SeasonEntity(id = 1, seriesId = 1, number = 1),
                    listOf(
                        EpisodeEntity(id = 1, seasonId = 1, number = 1, watchedAt = at, runtime = 60, watchedBy = "BOTH"),
                        EpisodeEntity(id = 2, seasonId = 1, number = 2, watchedAt = at, runtime = 60),
                        EpisodeEntity(id = 3, seasonId = 1, number = 3, watchedAt = at, runtime = 30, watchedBy = "JOHANNA"),
                    ),
                ),
            ),
            importProgress = null,
        )
        val stats = StatsCalculator.compute(listOf(data), LocalDate.of(2026, 11, 20), ZoneOffset.UTC)
        assertEquals(listOf("Ich", "Johanna", "davon gemeinsam"), stats.watcherEpisodes.map { it.label })
        assertEquals(listOf(2.0, 2.0, 1.0), stats.watcherEpisodes.map { it.value })
        assertEquals(listOf(2.0, 1.5, 1.0), stats.watcherHours.map { it.value })
    }

    @Test
    fun `specials are placed by air date in the timeline`() {
        val day = { d: String -> LocalDate.parse(d).toEpochDay() }
        val data = SeriesWithSeasons(
            series = SeriesEntity(id = 1, title = "X", status = WatchStatus.WATCHING),
            seasons = listOf(
                SeasonWithEpisodes(
                    SeasonEntity(id = 1, seriesId = 1, number = 1),
                    listOf(
                        EpisodeEntity(id = 1, seasonId = 1, number = 1, airDate = day("2020-01-01")),
                        EpisodeEntity(id = 2, seasonId = 1, number = 2, airDate = day("2020-01-08")),
                    ),
                ),
                SeasonWithEpisodes(
                    SeasonEntity(id = 0, seriesId = 1, number = 0),
                    listOf(
                        EpisodeEntity(id = 10, seasonId = 0, number = 1, airDate = day("2020-01-05")),
                        EpisodeEntity(id = 11, seasonId = 0, number = 2),
                    ),
                ),
            ),
            importProgress = null,
        )
        assertEquals(listOf(1L, 10L, 2L, 11L), WatcherProgress.timeline(data).map { it.episode.id })
    }
}
