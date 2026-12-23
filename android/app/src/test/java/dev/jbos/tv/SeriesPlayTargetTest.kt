package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.viewModelScope
import dev.jbos.domain.Episode
import dev.jbos.domain.Season
import dev.jbos.domain.Series
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.SeriesProgress
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.series.SeriesDetailViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The series page's Play / Resume button, from what was watched last. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeriesPlayTargetTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private lateinit var vm: SeriesDetailViewModel

    @Before fun setUp() {
        container = seededContainer()
        vm = SeriesDetailViewModel(-1, container.catalogRepository, container.libraryRepository)
    }
    @After fun tearDown() {
        vm.viewModelScope.cancel()
        compose.closeDatabase(container)
    }

    private fun episode(n: Int, secs: Int?) = Episode(id = 100L + n, seriesId = 9, season = 1, number = n, title = "Episode $n", containerExtension = "mkv", durationSecs = secs, plot = null, imageUrl = null)

    private fun details(vararg eps: Episode) = SeriesDetails(
        series = Series(id = 9, name = "Show", categoryId = null, posterUrl = null, plot = null, genre = null, rating = null, year = null, addedEpochSec = null, providerOrder = 0),
        plot = null, genre = null, cast = null, releaseDate = null, backdropUrl = null,
        seasons = listOf(Season(1, "Season 1", null)), episodes = eps.toList(),
    )

    private fun progress(ep: Episode, positionMs: Long, durationMs: Long) =
        SeriesProgress(9, ep.id, 1, ep.number, ep.title, "mkv", positionMs, durationMs)

    @Test fun noSavedLength_usesTheProviders() {
        val e1 = episode(1, secs = 60 * 60)
        val target = vm.playTarget(details(e1, episode(2, 3600)), progress(e1, positionMs = 40 * MIN, durationMs = 0))!!
        assertEquals("Resume S1 E1", target.label)
        assertEquals("20 min left", target.timeLeft)
        assertEquals(20 * MIN, target.remainingMs)
    }

    @Test fun noLengthAtAll_noTimeLeft_ratherThanAWrongOne() {
        val e1 = episode(1, secs = null)
        val target = vm.playTarget(details(e1), progress(e1, positionMs = 40 * MIN, durationMs = 0))!!
        assertEquals("Resume S1 E1", target.label)
        assertNull(target.timeLeft)
        assertNull(target.remainingMs)
    }

    @Test fun providersLength_alsoSaysWhenItsFinished() {
        val e1 = episode(1, secs = 60 * 60)
        val target = vm.playTarget(details(e1, episode(2, 3600)), progress(e1, positionMs = 59 * MIN, durationMs = 0))!!
        assertEquals("Play S1 E2", target.label)
    }

    private companion object {
        const val MIN = 60_000L
    }
}
