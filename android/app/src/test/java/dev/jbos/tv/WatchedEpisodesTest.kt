package dev.jbos.tv

import dev.jbos.domain.Episode
import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Item 8: episodes watched to the end get a tick, and it can be set or cleared by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WatchedEpisodesTest {
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun episode(id: Long, number: Int) = Episode(id, 7001, 1, number, "Episode $number", "mp4", 3000, null, null)

    @Test fun watchingToTheEnd_ticksTheEpisode_andTicksCanBeChangedByHand() = runBlocking {
        val library = container.libraryRepository
        val e1 = episode(9001, 1)
        val e2 = episode(9002, 2)
        val duration = 50 * 60_000L

        // Part-watched: a resume point, no tick.
        library.saveEpisodePosition(e1, 10 * 60_000L, duration)
        assertEquals(emptySet<Long>(), library.watchedEpisodeIds().first())
        assertTrue(9001L in library.episodeResumePoints().first())

        // Into the credits: ticked, and the resume point goes.
        library.saveEpisodePosition(e1, (duration * 0.97).toLong(), duration)
        assertEquals(setOf(9001L), library.watchedEpisodeIds().first())
        assertTrue(9001L !in library.episodeResumePoints().first())

        // The Next episode pop-up marks the finished one watched too.
        library.markEpisodeWatched(e2, duration)
        assertEquals(setOf(9001L, 9002L), library.watchedEpisodeIds().first())

        // By hand: untick, then tick a part-watched one (its resume point goes).
        library.setEpisodeWatched(e1, false)
        assertEquals(setOf(9002L), library.watchedEpisodeIds().first())
        library.saveEpisodePosition(e1, 10 * 60_000L, duration)
        library.setEpisodeWatched(e1, true)
        assertEquals(setOf(9001L, 9002L), library.watchedEpisodeIds().first())
        assertTrue(9001L !in library.episodeResumePoints().first())

        // Kept in the database, so it survives a restart.
        assertEquals(2, container.database.watchedEpisodeDao().observeIds(TEST_CREDS.accountId).first().size)
    }

    @Test fun tickingTheEpisodeContinueIsPartWay_makesContinueOfferTheNextOne() = runBlocking {
        val library = container.libraryRepository
        val duration = 50 * 60_000L
        val e3 = episode(9003, 3)
        library.saveEpisodePosition(e3, 20 * 60_000L, duration)
        val before = library.seriesProgress(7001).first()!!
        val savedAt = library.seriesSavedAt(7001)
        assertTrue("resuming E3 part-way", before.resumePoint.fraction < 0.95f)

        // Ticked by hand (alone, or with its season): Continue now counts E3 as finished.
        library.setEpisodesWatched(listOf(episode(9002, 2), e3), true)
        val after = library.seriesProgress(7001).first()!!
        assertEquals(9003L, after.episodeId)
        assertTrue("finished, so Continue offers E4", after.resumePoint.fraction >= 0.95f)
        assertEquals("not moved to the front of Continue watching", savedAt, library.seriesSavedAt(7001))

        // Ticking an episode that isn't Continue's place leaves the place alone.
        library.saveEpisodePosition(episode(9005, 5), 20 * 60_000L, duration)
        library.setEpisodeWatched(episode(9001, 1), true)
        val other = library.seriesProgress(7001).first()!!
        assertEquals(9005L, other.episodeId)
        assertTrue(other.resumePoint.fraction < 0.95f)
    }
}
