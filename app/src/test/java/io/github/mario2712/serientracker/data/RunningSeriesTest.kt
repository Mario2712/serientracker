package io.github.mario2712.serientracker.data

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.mario2712.serientracker.data.local.AppDatabase
import io.github.mario2712.serientracker.data.local.EpisodeEntity
import io.github.mario2712.serientracker.data.local.SeasonEntity
import io.github.mario2712.serientracker.data.local.SeriesEntity
import io.github.mario2712.serientracker.data.repository.SeriesRepository
import io.github.mario2712.serientracker.domain.WatchStatus
import io.github.mario2712.serientracker.domain.Watcher
import io.github.mario2712.serientracker.ui.serieslist.SeriesListLogic
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** A weekly running show: caught up stays caught up, announced episodes do not count. */
@RunWith(AndroidJUnit4::class)
class RunningSeriesTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: SeriesRepository
    private var seriesId = 0L
    private var seasonId = 0L
    private val today = LocalDate.now()

    @Before
    fun setUp() = runTest {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        repo = SeriesRepository(db)
        seriesId = db.seriesDao().insert(
            SeriesEntity(title = "Weekly", status = WatchStatus.WATCHING, watcher = Watcher.ME, isEnded = false),
        )
        seasonId = db.episodeDao().insertSeason(SeasonEntity(seriesId = seriesId, number = 1))
        // Episodes 1–3 aired, episode 4 announced for next week.
        db.episodeDao().insertEpisodes(
            (1..3).map { EpisodeEntity(seasonId = seasonId, number = it, airDate = today.minusWeeks(4L - it).toEpochDay()) } +
                EpisodeEntity(seasonId = seasonId, number = 4, airDate = today.plusWeeks(1).toEpochDay()),
        )
    }

    @After
    fun tearDown() = db.close()

    private suspend fun status() = db.seriesDao().getSeries(seriesId)!!.status
    private suspend fun ep(n: Int) = db.episodeDao().getEpisodes(seasonId).first { it.number == n }

    @Test
    fun `last aired episode means caught up, a new one keeps it caught up`() = runTest {
        (1..3).forEach { repo.setEpisodeWatched(seriesId, ep(it).id, true) }
        assertEquals(WatchStatus.CAUGHT_UP, status()) // episode 4 is only announced

        // A week later episode 4 has aired: the overview shows "1 neue Folge", status unchanged.
        val overview = db.seriesDao().observeOverview(today.plusWeeks(1).toEpochDay()).first().single()
        assertEquals(1, overview.unwatchedAired)
        assertTrue(SeriesListLogic.hasNewEpisodes(overview))
        assertEquals(WatchStatus.CAUGHT_UP, overview.series.status)
        assertEquals(1, overview.nextSeason)
        assertEquals(4, overview.nextEpisode)
    }

    @Test
    fun `series paused only by new episodes are offered for caught up`() = runTest {
        val watchedAt = today.minusWeeks(2).atTime(20, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        (1..2).forEach { db.episodeDao().setWatched(ep(it).id, watchedAt) }
        db.seriesDao().update(db.seriesDao().getSeries(seriesId)!!.copy(status = WatchStatus.PAUSED))
        // Episode 3 aired after the last viewing → candidate.
        assertEquals(listOf(seriesId), repo.autoPausedCandidates(today).map { it.id })

        // Watched later than episode 3 aired, but skipped it: really paused, no candidate.
        db.episodeDao().setWatched(ep(2).id, today.atTime(20, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        assertTrue(repo.autoPausedCandidates(today).isEmpty())

        repo.markCaughtUp(listOf(seriesId))
        assertEquals(WatchStatus.CAUGHT_UP, status())
    }
}
