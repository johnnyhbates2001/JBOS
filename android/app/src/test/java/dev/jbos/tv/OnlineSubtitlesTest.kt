package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.data.store.SubtitlePrefs
import dev.jbos.tv.ui.player.OnlineSubtitlesUi
import dev.jbos.tv.ui.player.PlayerUiState
import dev.jbos.tv.ui.player.SubtitleSearch
import dev.jbos.tv.ui.player.TrackSection
import dev.jbos.tv.ui.player.TracksDialog
import dev.jbos.tv.ui.player.subtitleOffsetLabel
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Subtitles menu offers downloaded subtitles, and moves their timing while they show. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class OnlineSubtitlesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun click(text: String) {
        compose.onNode(hasText(text)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun show(initial: PlayerUiState, onSelectOnline: () -> Unit = {}, onFind: () -> Unit = {}, onMove: (Long) -> Unit = {}) {
        compose.setContent {
            JbosTheme {
                TracksDialog(
                    state = initial, initialSection = TrackSection.SUBTITLES,
                    onSelectAudio = {}, onSelectSubtitles = {}, onSize = {}, onFindSubtitles = onFind,
                    onSelectOnline = onSelectOnline, onMoveSubtitles = onMove,
                    onMarkIntroEnd = {}, onForgetIntro = {}, onMarkRecapEnd = {}, onForgetRecap = {}, onDismiss = {},
                )
            }
        }
    }

    @Test fun downloadedSubtitles_areOffered_andTheirTimingMoves() {
        var offset by mutableStateOf(0L)
        val moves = mutableListOf<Long>()
        var chosen = 0
        compose.setContent {
            JbosTheme {
                TracksDialog(
                    state = PlayerUiState(online = OnlineSubtitlesUi("English", on = true, offsetMs = offset)),
                    initialSection = TrackSection.SUBTITLES,
                    onSelectAudio = {}, onSelectSubtitles = {}, onSize = {}, onFindSubtitles = {},
                    onSelectOnline = { chosen++ }, onMoveSubtitles = { moves += it; offset = if (it == 0L) 0L else offset + it },
                    onMarkIntroEnd = {}, onForgetIntro = {}, onMarkRecapEnd = {}, onForgetRecap = {}, onDismiss = {},
                )
            }
        }
        compose.awaitText("English · OpenSubtitles")
        compose.awaitFocusOn("English · OpenSubtitles") // the one showing
        compose.awaitText("Timing: as downloaded")
        click("Later")
        click("Later")
        compose.awaitText("Timing: 0.5 s later")
        click("Earlier")
        compose.awaitText("Timing: 0.25 s later")
        click("Reset")
        compose.awaitText("Timing: as downloaded")
        assertEquals(listOf(250L, 250L, -250L, 0L), moves)
        click("English · OpenSubtitles")
        assertEquals(1, chosen)
    }

    @Test fun anotherLanguage_isLookedForByName() {
        var found = 0
        show(
            PlayerUiState(canFindSubtitles = true, subtitlePrefs = SubtitlePrefs(online = "fr")),
            onFind = { found++ },
        )
        compose.awaitText("Find French subtitles online")
        click("Find French subtitles online")
        assertEquals(1, found)
        // No timing control until downloaded subtitles show.
        assertTrue(compose.onAllNodes(hasText("Earlier")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun searchMessages_nameTheLanguage() {
        show(PlayerUiState(canFindSubtitles = true, subtitleSearch = SubtitleSearch.NOT_FOUND, subtitlePrefs = SubtitlePrefs(online = "de")))
        compose.awaitText("No German subtitles found online for this one.")
    }

    @Test fun offsetLabels() {
        assertEquals("as downloaded", subtitleOffsetLabel(0))
        assertEquals("0.25 s later", subtitleOffsetLabel(250))
        assertEquals("1.5 s earlier", subtitleOffsetLabel(-1_500))
        assertEquals("2 s later", subtitleOffsetLabel(2_000))
    }
}
