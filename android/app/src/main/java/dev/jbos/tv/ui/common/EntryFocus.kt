package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

/**
 * A [FocusRequester] that knows whether its target is currently composed.
 *
 * Lazy lists only compose visible items, and requesting focus on a requester whose item scrolled
 * away throws. [orDefault] returns [FocusRequester.Default] ("let Compose decide") in that case,
 * which is what `focusRestorer { ... }` fallbacks need.
 */
class EntryFocus {
    val requester = FocusRequester()
    var attached by mutableStateOf(false)
        internal set

    fun orDefault(): FocusRequester = if (attached) requester else FocusRequester.Default
    fun tryFocus(): Boolean = attached && requester.tryRequestFocus()
}

@Composable
fun rememberEntryFocus() = remember { EntryFocus() }

/** Attach [entry] to this element when [active]; tracks composition so [EntryFocus.attached] is accurate. */
@Composable
fun Modifier.entryFocus(entry: EntryFocus, active: Boolean = true): Modifier {
    if (!active) return this
    DisposableEffect(entry) {
        entry.attached = true
        onDispose { entry.attached = false }
    }
    return this.focusRequester(entry.requester)
}
