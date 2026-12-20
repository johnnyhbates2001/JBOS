package dev.jbos.tv

import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** EpgRepository over a real (in-Robolectric) Room DB. The provider is unreachable, so fetches fail and the cache is used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgRepositoryTest {
    private lateinit var container: AppContainer
    private val now = System.currentTimeMillis()
    private val min = 60_000L

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            container.database.epgDao().insertAll(
                listOf(
                    prog(2001, "Earlier", now - 90 * min, now - 30 * min),
                    prog(2001, "Bulletin", now - 30 * min, now + 10 * min),
                    prog(2001, "Weather", now + 10 * min, now + 20 * min),
                    prog(2002, "Later only", now + 60 * min, now + 90 * min),
                ),
            )
        }
    }
    @After fun tearDown() { container.database.close() }

    private fun prog(streamId: Long, title: String, start: Long, stop: Long) =
        EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = "s:$streamId", startEpochMs = start, stopEpochMs = stop, title = title, description = null)

    @Test fun nowAndNext_fromCache() = runBlocking {
        val (current, next) = container.epgRepository.nowAndNext(2001)
        assertEquals("Bulletin", current?.title)
        assertEquals("Weather", next?.title)

        // Nothing on now: "next" is the first upcoming programme.
        val (c2, n2) = container.epgRepository.nowAndNext(2002)
        assertNull(c2)
        assertEquals("Later only", n2?.title)
    }

    @Test fun programmes_groupsByStreamAndWindow() = runBlocking {
        val map = container.epgRepository.programmes(listOf(2001, 2002, 2003), now - 15 * min, now + 70 * min).first()
        assertEquals(listOf("Bulletin", "Weather"), map[2001]?.map { it.title })
        assertEquals(listOf("Later only"), map[2002]?.map { it.title })
        assertNull(map[2003])
    }
}
