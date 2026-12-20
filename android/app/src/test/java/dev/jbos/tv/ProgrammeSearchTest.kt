package dev.jbos.tv

import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Item 28: Search finds guide programmes on now and coming up, with a channel to watch them on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProgrammeSearchTest {
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    @Test fun findsProgrammesByTitle_withTheirChannel() = runBlocking {
        val repo = container.catalogRepository
        val now = repo.searchProgrammes("bulletin")
        assertEquals(listOf("Morning Bulletin"), now.map { it.programme.title })
        assertEquals(1001L, now.single().channel.id)
        assertTrue(now.single().programme.isOnAt(System.currentTimeMillis()))

        val later = repo.searchProgrammes("WEATHER") // any case
        assertEquals(listOf("Weather Watch"), later.map { it.programme.title })
        assertTrue(later.single().programme.startMs > System.currentTimeMillis())

        assertEquals(emptyList<Any>(), repo.searchProgrammes("nothing like this"))
        // Part of the main search too.
        assertEquals(listOf("Business Hour"), repo.search("business").programmes.map { it.programme.title })
    }
}
