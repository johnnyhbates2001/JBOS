package dev.jbos.tv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged

/**
 * Remembers which item of a list had focus, so moving back into the list returns to it.
 *
 * Use this instead of Compose's `focusRestorer` on lazy lists. In Compose 1.7 `focusRestorer`
 * "pins" the item focus left from. If the list then disposes that item (the category changed,
 * the item was removed), the list releases the pin itself, and the restorer later releases it
 * again, which crashes the app with "Release should only be called once". This version never
 * pins: when the remembered item is no longer composed, entering falls back instead.
 *
 * Usage: `Modifier.restoreFocus(memory) { fallback }` on the list, and
 * `Modifier.rememberedFocus(memory, key)` on each item.
 */
@Stable
class FocusMemory {
    internal var key by mutableStateOf<Any?>(null)
    internal val entry = EntryFocus()

    /** Forget the remembered item, e.g. when the list shows something else. */
    fun clear() { key = null }
}

/**
 * Kept in saved state, like Compose's own restorer, so it survives the screen leaving
 * composition (opening the player, then Back). Keys must be saveable: ids (Long, Int, String).
 */
@Composable
fun rememberFocusMemory(vararg inputs: Any?): FocusMemory =
    // [inputs]: start afresh when they change, e.g. one memory per category.
    rememberSaveable(*inputs, saver = FocusMemorySaver) { FocusMemory() }

private val FocusMemorySaver = Saver<FocusMemory, Any>(
    save = { it.key },
    restore = { saved -> FocusMemory().apply { key = saved } },
)

/**
 * On the list: moving focus into it lands on the remembered item when it is still composed,
 * otherwise on [fallback] (by default, wherever Compose would put it).
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.restoreFocus(memory: FocusMemory, fallback: () -> FocusRequester = { FocusRequester.Default }): Modifier =
    focusProperties {
        enter = { if (memory.entry.attached) memory.entry.requester else fallback() }
    }

/** On each item of a list using [restoreFocus]. [key] must be unique within the list. */
@Composable
fun Modifier.rememberedFocus(memory: FocusMemory, key: Any): Modifier =
    onFocusChanged { if (it.hasFocus) memory.key = key }
        .entryFocus(memory.entry, active = memory.key == key)
