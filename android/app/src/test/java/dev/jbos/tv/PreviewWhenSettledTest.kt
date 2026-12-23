package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import dev.jbos.tv.ui.player.LivePreviewState
import dev.jbos.tv.ui.player.PreviewWhenSettled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A preview holds a provider connection: it lets go when the app goes out of sight, and after a while left alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreviewWhenSettledTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun stopsInTheBackground_comesBack_andStopsWhenLeftAlone() {
        val state = LivePreviewState { ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build() }
        fun playing() = state.player?.currentMediaItem != null
        compose.setContent {
            PreviewWhenSettled(state, "http://preview.invalid/1.ts", enabled = true, delayMs = 0, maxMs = 3_000)
        }
        check(compose.waitFor(3_000) { playing() }) { "plays once settled" }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // Home pressed
        check(compose.waitFor(3_000) { !playing() }) { "stops out of sight" }

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        check(compose.waitFor(3_000) { playing() }) { "plays again on coming back" }

        check(compose.waitFor(8_000) { !playing() }) { "stops when left on one channel" }
        state.player?.release()
    }

    @Test fun sleepTimerRunningOut_stopsThePreview() {
        val state = LivePreviewState { ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build() }
        fun playing() = state.player?.currentMediaItem != null
        val timeUp = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        compose.setContent {
            PreviewWhenSettled(state, "http://preview.invalid/2.ts", enabled = true, delayMs = 0, maxMs = 60_000, stopOn = timeUp)
        }
        check(compose.waitFor(3_000) { playing() }) { "plays once settled" }
        timeUp.tryEmit(Unit)
        check(compose.waitFor(3_000) { !playing() }) { "stops when the sleep timer runs out" }
        state.player?.release()
    }
}
