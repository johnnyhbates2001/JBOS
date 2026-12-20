package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.theme.JbosTheme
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

/** The user's own channel lists: in the guide under Favourites, and as zap lists in the player. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ChannelListsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private val library get() = container.libraryRepository

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() {
        // Stop the screens (and their view models) first, so nothing queries the closed database.
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
        container.database.close()
    }

    private fun categoryNames() = runBlocking { container.catalogRepository.categories(ContentType.LIVE).first { it.isNotEmpty() }.map { it.name } }

    @Test fun listsKeepTheirOrder_andShowUnderFavourites() = runBlocking {
        val football = library.createChannelList("Football")
        val kids = library.createChannelList("Kids")
        library.setInChannelList(football, 2003, true)
        library.setInChannelList(football, 1001, true)
        library.setInChannelList(football, 2001, true)
        library.setInChannelList(football, 2003, true) // already in it: no duplicate
        assertEquals(listOf("★ Favourites", "Football", "Kids", "UK | News", "UK | Sport", "Kids"), categoryNames())
        val cat = Category.channelListId(football)
        assertEquals(listOf(2003L, 1001L, 2001L), container.catalogRepository.channelsInCategory(cat).map { it.id })

        library.moveInChannelList(football, listOf(2003L, 1001L, 2001L), 2001, -2)
        assertEquals(listOf(2001L, 2003L, 1001L), container.catalogRepository.channels(cat).first().map { it.id })
        assertEquals(setOf(football), library.listsContaining(2003))

        library.moveChannelList(kids, -1)
        library.renameChannelList(football, "Matches")
        assertEquals(listOf("Kids" to 0, "Matches" to 3), library.channelLists().first().map { it.name to it.channelCount })

        library.setInChannelList(football, 1001, false)
        library.deleteChannelList(kids)
        assertEquals(listOf("Matches" to 2), library.channelLists().first().map { it.name to it.channelCount })
    }

    @Test fun guide_addToANewList() {
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Add to list…")
        compose.onNode(hasText("Add to list…")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("You have no lists yet", substring = true)
        compose.onNode(hasSetTextAction()).performTextInput("Morning")
        compose.onNode(hasText("Make list")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("Made the list Morning, with News 1")
        check(compose.waitFor(10_000) { runBlocking { library.channelLists().first() }.map { it.name to it.channelCount } == listOf("Morning" to 1) })
        compose.awaitText("Morning") // the guide's new category
    }

    @Test fun player_zapsWithinTheList() {
        val listId = runBlocking {
            library.createChannelList("Mix").also {
                library.setInChannelList(it, 1003, true)
                library.setInChannelList(it, 2002, true)
            }
        }
        val route = PlayerRoute(PlayerKind.LIVE, 1003, Category.channelListId(listId), "channel")
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { PlayerScreen(route = route, onExit = {}) }
            }
        }
        compose.awaitText("3  News 3", 5_000)
        compose.awaitText("1 / 2")
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 600)
        compose.awaitText("102  Sport 2")
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 600)
        compose.awaitText("3  News 3")
    }
}
