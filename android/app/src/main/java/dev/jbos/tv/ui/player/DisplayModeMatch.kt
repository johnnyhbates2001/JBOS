package dev.jbos.tv.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.rules.FrameRateMatch

/**
 * While the player is open, asks the TV for the refresh rate that suits [fps] (TODO 41): 50 Hz
 * for UK channels, 24 Hz for most films. Leaving the player puts back what the window asked
 * for before (normally nothing, so the TV returns to its usual mode).
 */
@Composable
fun MatchDisplayMode(fps: Float?, enabled: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    val before = remember { activity.window.attributes.preferredDisplayModeId }
    LaunchedEffect(fps, enabled) {
        val window = activity.window
        if (!enabled) {
            if (window.attributes.preferredDisplayModeId != before) window.attributes = window.attributes.apply { preferredDisplayModeId = before }
            return@LaunchedEffect
        }
        @Suppress("DEPRECATION") // Display from the activity's context needs API 30
        val display = activity.windowManager.defaultDisplay
        val current = display.mode.toMode()
        val target = FrameRateMatch.pick(current, display.supportedModes.map { it.toMode() }, fps) ?: return@LaunchedEffect
        JbosLog.i("Display", "%.2f Hz → %.2f Hz for %s fps".format(current.refreshHz, target.refreshHz, fps))
        window.attributes = window.attributes.apply { preferredDisplayModeId = target.id }
    }
    DisposableEffect(Unit) {
        onDispose {
            val window = activity.window
            if (window.attributes.preferredDisplayModeId != before) {
                JbosLog.i("Display", "Back to the usual mode")
                window.attributes = window.attributes.apply { preferredDisplayModeId = before }
            }
        }
    }
}

private fun Display.Mode.toMode() = FrameRateMatch.Mode(modeId, physicalWidth, physicalHeight, refreshRate)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
