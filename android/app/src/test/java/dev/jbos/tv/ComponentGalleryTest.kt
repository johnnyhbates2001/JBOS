package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.ui.components.ComponentGallery
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every component (see ComponentGallery) and screenshots the rail collapsed and expanded. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ComponentGalleryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun gallery() {
        compose.setContent { JbosTheme { ComponentGallery() } }
        compose.awaitText("Continue watching")
        // Initial focus is the rail, which expands it.
        compose.awaitFocusOn("Home")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.waitFor(500) { false }
        compose.screenshot("10_components_rail_expanded")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Movies")
        // Right leaves the rail (it collapses) for the card beside it.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Harbour Lights")
        compose.waitFor(500) { false }
        compose.screenshot("11_components_card_focused")
    }
}
