package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.onboarding.OnboardingScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class OnboardingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = AppContainer(RuntimeEnvironment.getApplication(), PlainCipher)
        // DataStore is a per-process singleton, so clear credentials saved by other tests.
        runBlocking { container.credentialStore.clear() }
    }
    @After fun tearDown() { if (container.database.isOpen) container.database.close() }

    @Test
    fun startsOnServerField_andEmptySubmitShowsError() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { OnboardingScreen(editing = false, onSaved = {}, onCancel = null) }
            }
        }
        compose.awaitFocusOn("Server URL")
        compose.screenshot("00_onboarding")

        // Note: Compose text fields only treat Up/Down as focus moves for events from a physical
        // (non-virtual) D-pad device, which Robolectric can't emulate, so we click the button directly.
        compose.onNode(hasText("Check account") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("Please fill in", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }) { "validation error not shown" }
        compose.screenshot("00b_onboarding_validation")
    }

    @Test
    fun pastingAPlaylistLink_fillsInTheLogin() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { OnboardingScreen(editing = false, onSaved = {}, onCancel = null) }
            }
        }
        compose.awaitFocusOn("Server URL")
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction())[0]
            .performTextReplacement("http://example.test:8080/get.php?username=alice&password=s3cret&type=m3u_plus")
        compose.awaitText("alice", 3_000)
        compose.awaitText("http://example.test:8080", 3_000)
    }
}
