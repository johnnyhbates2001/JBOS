package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
 * which is what `restoreFocus(memory) { ... }` fallbacks need.
 */
class EntryFocus {
    val requester = FocusRequester()

    // A count, not a flag: when the target moves from item A to item B, B may attach before A detaches.
    private var attachments by mutableIntStateOf(0)
    val attached: Boolean get() = attachments > 0

    internal fun attach() { attachments++ }
    internal fun detach() { attachments-- }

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
        entry.attach()
        onDispose { entry.detach() }
    }
    return this.focusRequester(entry.requester)
}

/**
 * Runs [content] in a recompose scope of its own, so state that only it reads (such as the item
 * with focus) recomposes it alone rather than the whole inline layout around it.
 */
@Composable
fun Isolated(content: @Composable () -> Unit) = content()
