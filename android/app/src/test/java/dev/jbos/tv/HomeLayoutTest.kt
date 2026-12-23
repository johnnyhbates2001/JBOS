package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.HomeSlot
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 31: hide, reorder and pin rows on the home page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomeLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun layout() = runBlocking { container.catalogRepository.homeLayout().first() }

    @Test
    fun movies_holdOnACategory_pinsItToHome() {
        compose.showSection(container, Section.MOVIES)
        compose.awaitFocusOn("Action", 5_000)
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Show on home page")
        compose.onNode(hasText("Show on home page")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("Action is now a row on Home")
        check(compose.waitFor(10_000) { layout().isPinned(ContentType.MOVIE, "10") })

        // The same menu takes it off again.
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Remove from home page")
        compose.onNode(hasText("Remove from home page")).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(10_000) { !layout().isPinned(ContentType.MOVIE, "10") })
    }

    @Test
    fun hiddenRowGoes_pinnedCategoryShows_inTheChosenOrder() {
        runBlocking {
            container.catalogRepository.updateHomeLayout {
                it.setVisible("movies", false).pin(ContentType.SERIES, "20").move("cat:SERIES:20", -1)
            }
        }
        // Stored, so it survives a restart.
        val stored = layout()
        assertFalse(stored.visible.any { it.key == "movies" })
        assertEquals(HomeSlot.Pinned(ContentType.SERIES, "20"), stored.visible[stored.visible.size - 2])

        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("Drama", 10_000)
        compose.awaitText("Drama Series 3")
        compose.screenshot("31_home_pinned_category")
        assertTrue(compose.onAllNodes(hasText("Recently added movies")).fetchSemanticsNodes().isEmpty())
        // The pinned row is the first one below the banner here.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Drama Series 1")
    }

    @Test
    fun settings_hideAndShowARow() {
        compose.showSection(container, Section.SETTINGS)
        compose.awaitText("Home page", 5_000)
        compose.onAllNodes(hasText("Home page"))[0].performSemanticsAction(SemanticsActions.OnClick) // its page
        compose.awaitText("Continue watching")
        // Continue watching is the first row: its button is the first Hide.
        compose.onAllNodes(hasText("Hide"))[0].performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { layout().entries.first().let { it.slot.key == "continue" && !it.visible } })
        compose.awaitText("Show")
        compose.onNode(hasText("Show")).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { layout().entries.first().visible })
    }
}
