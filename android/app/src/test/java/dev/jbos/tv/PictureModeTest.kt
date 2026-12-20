package dev.jbos.tv

import dev.jbos.data.store.PictureMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Picture size is remembered per live channel, and once for movies and episodes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PictureModeTest {
    private lateinit var container: dev.jbos.tv.di.AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    @Test fun cyclesAndIsRememberedPerScope() = runBlocking {
        assertEquals(PictureMode.ZOOM, PictureMode.FIT.next())
        assertEquals(PictureMode.FIT, PictureMode.STRETCH.next())

        val repo = container.catalogRepository
        repo.setPictureMode(1001, PictureMode.ZOOM)
        repo.setPictureMode(null, PictureMode.STRETCH)
        assertEquals(PictureMode.ZOOM, repo.pictureMode(1001))
        assertEquals(PictureMode.FIT, repo.pictureMode(1002)) // other channels keep the default
        assertEquals(PictureMode.STRETCH, repo.pictureMode(null))
        repo.setPictureMode(1001, PictureMode.FIT)
        repo.setPictureMode(null, PictureMode.FIT)
        assertEquals(PictureMode.FIT, repo.pictureMode(1001))
    }
}
