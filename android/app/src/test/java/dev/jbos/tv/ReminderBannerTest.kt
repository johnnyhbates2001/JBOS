package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.jbos.data.repo.Reminder
import dev.jbos.data.repo.ReminderAlert
import dev.jbos.tv.ui.nav.ReminderBanner
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The banner over something playing: its bar runs down to when it goes (drawn, so it costs no layout). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ReminderBannerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun halfwayThrough_theBarIsHalfGone() {
        val now = 1_000_000_000_000L
        val alert = ReminderAlert(
            Reminder(1, now, now + 60 * 60_000L, null, "Sport 1", "Made-up United v Example City", kickoffMs = now + 5 * 60_000L),
            listOf(Reminder(2, now, now + 60 * 60_000L, null, "Sport 2 HD", "Made-up United v Example City")),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            JbosTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040)).padding(top = 36.dp, end = 48.dp), contentAlignment = Alignment.TopEnd) {
                    ReminderBanner(alert, now, FocusRequester(), onWatch = {})
                }
            }
        }
        compose.mainClock.advanceTimeBy(7_500)
        compose.screenshot("71_reminder_banner_half")
    }
}
