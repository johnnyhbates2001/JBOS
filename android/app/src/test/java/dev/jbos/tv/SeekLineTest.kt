package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.jbos.tv.ui.player.SeekLine
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The player's time bar, drawn in one pass: start, middle (focused, with where a skip began) and end. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SeekLineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun drawsAtTheStartMiddleAndEnd() {
        compose.setContent {
            JbosTheme {
                Column(Modifier.fillMaxSize().background(Color.Black).padding(48.dp), verticalArrangement = Arrangement.spacedBy(40.dp)) {
                    SeekLine(0f)
                    SeekLine(0.4f)
                    SeekLine(0.6f, focused = true, originFraction = 0.25f)
                    SeekLine(1f)
                }
            }
        }
        compose.waitForIdle()
        compose.screenshot("70_seek_lines")
    }
}
