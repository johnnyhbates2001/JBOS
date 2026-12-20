package dev.jbos.tv

import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryRepositoryTest {
    private lateinit var container: AppContainer
    private val lib get() = container.libraryRepository
    private val min = 60_000L

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    @Test fun resumePoints_keepOnlyTheMiddle() = runBlocking {
        lib.savePosition(5001, 30_000, 100 * min)       // under a minute: not kept
        lib.savePosition(5002, 40 * min, 100 * min)     // kept
        lib.savePosition(5003, 50 * min, 100 * min)     // kept, then finished:
        lib.savePosition(5003, 96 * min, 100 * min)     // last 5% removes it
        val list = lib.continueWatching().first()
        assertEquals(listOf(5002L), list.map { it.movie.id })
        assertEquals("Action Movie 2 (2012)", list[0].movie.name)
        assertEquals(0.4f, list[0].progress, 0.001f)
        assertEquals(40 * min, lib.resumePoint(5002).first()?.positionMs)
        assertNull(lib.resumePoint(5003).first())
    }

    @Test fun continueWatching_mostRecentFirst() = runBlocking {
        lib.savePosition(5004, 10 * min, 100 * min)
        Thread.sleep(5)
        lib.savePosition(5005, 10 * min, 100 * min)
        assertEquals(listOf(5005L, 5004L), lib.continueWatching().first().map { it.movie.id })
    }

    @Test fun recentChannels_andFavourites() = runBlocking {
        lib.recordChannelWatched(1002)
        Thread.sleep(5)
        lib.recordChannelWatched(1005)
        assertEquals(listOf(1005L, 1002L), lib.recentChannels().first().map { it.id })

        assertTrue(lib.toggleFavouriteChannel(1003))
        assertTrue(lib.toggleFavouriteChannel(2001))
        assertEquals(listOf("News 3", "Sport 1"), lib.favouriteChannels().first().map { it.name })
        assertFalse(lib.toggleFavouriteChannel(1003))
        assertEquals(setOf(2001L), lib.favouriteChannelIds().first())
    }
}
