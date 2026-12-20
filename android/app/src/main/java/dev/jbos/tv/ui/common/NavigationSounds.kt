package dev.jbos.tv.ui.common

import android.view.KeyEvent
import android.view.SoundEffectConstants
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent

/**
 * Soft navigation sounds, like the Fire TV's own menus (item 40). The system's sound effects
 * are used, so they follow the TV's own sound setting and cost nothing to load.
 */
object NavigationSounds {
    /**
     * The sound for a key press, or null for none. Held keys (fast scrolling) repeat silently,
     * and only arrows and OK make a sound.
     */
    fun effectFor(keyCode: Int, action: Int, repeatCount: Int): Int? {
        if (action != KeyEvent.ACTION_DOWN || repeatCount > 0) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> SoundEffectConstants.NAVIGATION_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> SoundEffectConstants.NAVIGATION_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> SoundEffectConstants.NAVIGATION_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> SoundEffectConstants.NAVIGATION_RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> SoundEffectConstants.CLICK
            else -> null
        }
    }
}

/**
 * Plays [NavigationSounds] for key presses inside this element while [enabled]. [play] is
 * normally the view's `playSoundEffect`. The key event itself is never consumed.
 */
fun Modifier.navigationSounds(enabled: Boolean, play: (Int) -> Unit): Modifier =
    if (!enabled) this else onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        NavigationSounds.effectFor(native.keyCode, native.action, native.repeatCount)?.let(play)
        false
    }
