package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.GuideFeedChannelEntity
import dev.jbos.data.repo.GuideLink
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Hold OK (☰) on a channel → Guide data… → pick a feed channel by hand. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class GuideDataDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            container.database.guideMatchDao().insertFeedChannels(
                listOf(
                    GuideFeedChannelEntity(TEST_CREDS.accountId, "news1.uk", "News 1"),
                    GuideFeedChannelEntity(TEST_CREDS.accountId, "news2.uk", "News 2"),
                    GuideFeedChannelEntity(TEST_CREDS.accountId, "news2hd.uk", "News 2 HD"),
                ),
            )
        }
    }
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test fun pickAFeedChannelByHand() {
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("2  News 2")

        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Guide data…")
        compose.onNode(hasText("Guide data…")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("From the provider: News 2")
        // The search starts from the channel's name: both "News 2" feed channels are offered.
        compose.awaitText("news2hd.uk")
        compose.screenshot("42_guide_data")

        compose.onNode(hasText("News 2 HD")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("News 2 now uses News 2 HD. Updating the guide…")
        check(compose.waitFor(20_000) {
            runBlocking { container.epgRepository.guideLink(1002) } == GuideLink(GuideLink.Source.MANUAL, "news2hd.uk", "News 2 HD")
        })
    }
}
