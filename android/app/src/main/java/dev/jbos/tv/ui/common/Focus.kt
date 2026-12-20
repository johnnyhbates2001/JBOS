package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/*
 * D-pad focus helpers. On TV *something* must always be focused, or the remote does nothing.
 * Each screen therefore requests an initial focus target once its content is on screen.
 */

/** Requests focus, ignoring the "not attached yet" error a requester throws if its node isn't composed. */
fun FocusRequester.tryRequestFocus(): Boolean = runCatching { requestFocus() }.isSuccess

/**
 * Requests focus on [requester] after the next frame (so the target has been laid out) whenever
 * [key] changes and [enabled] is true.
 */
@Composable
fun InitialFocus(requester: FocusRequester, key: Any? = Unit, enabled: Boolean = true) {
    LaunchedEffect(key, enabled) {
        if (!enabled) return@LaunchedEffect
        withFrameNanos { }
        if (!requester.tryRequestFocus()) {
            withFrameNanos { }
            requester.tryRequestFocus()
        }
    }
}

/** Runs [action] when the remote's Menu (≡) button is pressed while this element has focus. */
fun Modifier.onMenuKey(action: () -> Unit): Modifier = onKeyEvent { event ->
    if (event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU) {
        if (event.type == KeyEventType.KeyDown) action()
        true
    } else {
        false
    }
}
