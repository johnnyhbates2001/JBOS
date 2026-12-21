package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.SortOrder
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 27: the Sort button on Movies and TV Shows, remembered per section. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterSortTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }

    @After fun tearDown() {
        // DataStore outlives the test: put the default back for other tests.
        runBlocking {
            container.catalogRepository.setSortOrder(ContentType.MOVIE, SortOrder.POPULAR)
            container.catalogRepository.setSortOrder(ContentType.SERIES, SortOrder.POPULAR)
        }
        container.database.close()
    }

    @Test fun sortOrder_isRememberedPerSection() = runBlocking {
        val repo = container.catalogRepository
        repo.setSortOrder(ContentType.MOVIE, SortOrder.YEAR_NEWEST)
        assertEquals("Action Movie 12 (2022)", repo.movies("10").first().first().name)
        // TV Shows keep their own order (Popular by default; with no scores, the provider's order).
        assertEquals(SortOrder.POPULAR, repo.catalogRules(ContentType.SERIES).first().sortOrder)
        assertEquals("Drama Series 1", repo.series("20").first().first().name)

        repo.setSortOrder(ContentType.SERIES, SortOrder.YEAR_NEWEST)
        assertEquals("Drama Series 3", repo.series("20").first().first().name)

        repo.setSortOrder(ContentType.MOVIE, SortOrder.PROVIDER)
        assertEquals("Action Movie 1 (2011)", repo.movies("10").first().first().name)
    }

    @Test fun sortButton_cyclesTheOrder_andTheGridFollows() {
        compose.showSection(container, Section.MOVIES)
        compose.awaitText("Action Movie 1 (2011)", 5_000)
        compose.awaitFocusOn("Action")

        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1 (2011)")
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("⇅  Sort: Popular")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Sorted by Provider order")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Sorted by A–Z")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Sorted by Recently added")
        compose.awaitFocusOn("⇅  Sort: Recently added")

        // Newest first: the grid now starts with the last movie added.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12 (2022)")
        compose.screenshot("27_sorted_grid")

        val saved = runBlocking { container.catalogRepository.catalogRules(ContentType.MOVIE).first().sortOrder }
        assertEquals(SortOrder.ADDED_NEWEST, saved)
    }
}
