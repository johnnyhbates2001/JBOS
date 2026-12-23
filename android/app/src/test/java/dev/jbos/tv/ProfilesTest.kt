package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Profile
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isFocused
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Profiles (TODO 10): each person's favourites and Continue watching are their own. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ProfilesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }

    @After fun tearDown() { compose.closeDatabase(container) }

    private fun favouriteChannels() = runBlocking { container.catalogRepository.channels(Category.FAVORITES_ID).first().map { it.id } }
    private fun continueMovies() = runBlocking { container.catalogRepository.movies(Category.CONTINUE_WATCHING_ID).first().map { it.id } }

    @Test fun eachProfileKeepsItsOwnLibrary() = runBlocking {
        val library = container.libraryRepository
        val profiles = container.profileRepository
        // Saved before profiles existed: the household's.
        library.setFavorite(ContentType.LIVE, 1001, true)
        library.savePosition(5001, 10 * MIN, 100 * MIN)
        container.catalogRepository.setLastChannel(1002)

        val sam = profiles.add("Sam")!!
        profiles.switchTo(sam.id)
        assertEquals(sam, profiles.active.first())
        assertEquals("a new profile starts empty", emptyList<Long>(), favouriteChannels())
        assertEquals(emptyList<Long>(), continueMovies())
        assertEquals(null, container.catalogRepository.lastChannelId())

        library.setFavorite(ContentType.LIVE, 1003, true)
        library.savePosition(5002, 20 * MIN, 100 * MIN)
        assertEquals(listOf(1003L), favouriteChannels())
        assertEquals(listOf(5002L), continueMovies())

        profiles.switchTo(Profile.HOUSEHOLD_ID)
        assertEquals(listOf(1001L), favouriteChannels())
        assertEquals(listOf(5001L), continueMovies())
        assertEquals(1002L, container.catalogRepository.lastChannelId())
    }

    @Test fun deletingAProfileForgetsItsDataAndGoesBackToHousehold() = runBlocking {
        val library = container.libraryRepository
        val profiles = container.profileRepository
        library.setFavorite(ContentType.LIVE, 1001, true)
        val sam = profiles.add("Sam")!!
        profiles.switchTo(sam.id)
        library.setFavorite(ContentType.LIVE, 1004, true)

        profiles.delete(sam.id)
        assertEquals(Profile.HOUSEHOLD, profiles.active.first())
        assertEquals(listOf(Profile.HOUSEHOLD), profiles.profiles.first())
        assertEquals(listOf(1001L), favouriteChannels())
        // A new profile that reuses the id starts empty.
        val again = profiles.add("Jo")!!
        assertEquals(sam.id, again.id)
        profiles.switchTo(again.id)
        assertEquals(emptyList<Long>(), favouriteChannels())
    }

    @Test fun theGuideStillFetchesEveryProfilesFavourites() = runBlocking {
        val sam = container.profileRepository.add("Sam")!!
        container.profileRepository.switchTo(sam.id)
        container.libraryRepository.setFavorite(ContentType.LIVE, 1001, true)
        val ids = container.database.favoriteDao().epgIdsOfAnyProfile(TEST_CREDS.accountId)
        assertEquals(listOf("news1.uk"), ids)
    }

    @Test fun colour_twoQuickPresses_moveOnTwice() = runBlocking {
        val repo = container.profileRepository
        val sam = repo.add("Sam")!!
        val start = sam.colorIndex
        kotlinx.coroutines.coroutineScope {
            launch { repo.nextColor(sam.id) }
            launch { repo.nextColor(sam.id) }
        }
        assertEquals((start + 2).mod(dev.jbos.domain.rules.Profiles.COLORS), repo.profiles.first().single { it.id == sam.id }.colorIndex)
    }

    @Test fun picker_isAFullPage() {
        val sam = Profile(id = 2, name = "Sam", colorIndex = 1)
        compose.setContent {
            dev.jbos.tv.ui.theme.JbosTheme {
                dev.jbos.tv.ui.profiles.ProfilePicker(listOf(Profile.HOUSEHOLD, sam), Profile.HOUSEHOLD, onPick = {})
            }
        }
        compose.awaitFocusOn("Household")
        compose.awaitText("Watching now")
        compose.screenshot("profile_picker")
    }

    @Test fun picker_reachesTheLastOfEightPeople() {
        val people = listOf(Profile.HOUSEHOLD) + (2L..8L).map { Profile(id = it, name = "Person $it", colorIndex = it.toInt()) }
        var picked: Profile? = null
        compose.setContent {
            dev.jbos.tv.ui.theme.JbosTheme {
                dev.jbos.tv.ui.profiles.ProfilePicker(people, Profile.HOUSEHOLD, onPick = { picked = it })
            }
        }
        compose.awaitFocusOn("Household")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 7)
        compose.awaitFocusOn("Person 8")
        compose.screenshot("profile_picker_eight")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(compose.waitFor(2_000) { picked?.name == "Person 8" })
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun switchFromTheRail() {
        runBlocking { container.profileRepository.add("Sam") }
        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play")
        // Back goes to the rail; Up from Home lands on the profile chip.
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Household")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Who's watching?")
        // The dialog is its own window, so the rail's chip still reports focus too: match on the dialog's rows.
        fun focused(text: String) = compose.waitFor { compose.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("the profile in use is focused first", focused("Watching now"))

        // press() goes to the activity's window; the dialog's keys go to its focused row.
        compose.onNode(isFocused() and hasText("Watching now")).performKeyInput { pressKey(Key.DirectionRight) }
        assertTrue(focused("Sam"))
        compose.onNode(isFocused() and hasText("Sam")).performKeyInput { pressKey(Key.DirectionCenter) }
        assertTrue(compose.waitFor { runBlocking { container.profileRepository.active.first().name == "Sam" } })
        compose.awaitFocusOn("Sam")
        compose.screenshot("profile_chip")
    }
}
