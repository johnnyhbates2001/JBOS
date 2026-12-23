package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.jbos.tv.ui.guide.TimelineBox
import dev.jbos.tv.ui.guide.timeSpan
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The guide's timeline: programmes placed and sized by their times, the now line at now. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TimelineLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun childrenArePlacedByTime() {
        compose.setContent {
            // 400 dp for 1000 ms, starting at 1000: 0.4 dp a millisecond.
            TimelineBox(windowStartMs = 1_000, windowMs = 1_000, modifier = Modifier.width(400.dp).height(48.dp)) {
                Box(Modifier.timeSpan(1_000, 1_250).testTag("first"))
                Box(Modifier.timeSpan(1_250, 2_000).testTag("second"))
                // Started before the window and runs past it: clipped to the window.
                Box(Modifier.timeSpan(500, 3_000).testTag("long"))
                Box(Modifier.timeSpan(1_500, 1_500).width(2.dp).testTag("now"))
                Box(Modifier.testTag("fill"))
            }
        }
        compose.onNodeWithTag("first").assertLeftPositionInRootIsEqualTo(0.dp).assertWidthIsEqualTo(100.dp)
        compose.onNodeWithTag("second").assertLeftPositionInRootIsEqualTo(100.dp).assertWidthIsEqualTo(300.dp)
        compose.onNodeWithTag("long").assertLeftPositionInRootIsEqualTo(0.dp).assertWidthIsEqualTo(400.dp)
        compose.onNodeWithTag("now").assertLeftPositionInRootIsEqualTo(200.dp).assertWidthIsEqualTo(2.dp)
        compose.onNodeWithTag("fill").assertLeftPositionInRootIsEqualTo(0.dp).assertWidthIsEqualTo(400.dp)
    }
}
