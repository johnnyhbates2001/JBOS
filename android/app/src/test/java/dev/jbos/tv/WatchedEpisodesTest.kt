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
}
