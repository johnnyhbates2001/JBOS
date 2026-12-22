package dev.jbos.tv.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Removals that wait before they happen, so they can be undone. The item leaves the screen at
 * once (screens hide what is [pending]); the real removal runs when [windowMs] has passed. It runs
 * in the app's scope, so leaving the screen doesn't lose it, and a screen opened meanwhile hides
 * the item too.
 */
class PendingRemovals(private val scope: CoroutineScope, @Volatile var windowMs: Long = UNDO_WINDOW_MS) {
    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    /** Keys of the items waiting to be removed. */
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    /** Removes [key] by running [commit] once the window has passed. Returns the undo: false when it's too late. */
    fun remove(key: String, commit: suspend () -> Unit): () -> Boolean {
        _pending.update { it + key }
        val job: Job = scope.launch {
            delay(windowMs)
            withContext(NonCancellable) {
                try { commit() } finally { _pending.update { it - key } }
            }
        }
        return {
            if (job.isActive && _pending.value.contains(key)) {
                job.cancel()
                _pending.update { it - key }
                true
            } else {
                false
            }
        }
    }
}

const val UNDO_WINDOW_MS = 5_000L

/**
 * While [toast] offers an undo, the remote's Rewind (⏪) button runs it. Put on a screen's root:
 * it sees the key before the focused item does.
 */
fun Modifier.undoKey(toast: ToastState): Modifier = onPreviewKeyEvent { event ->
    val code = event.nativeKeyEvent.keyCode
    if (code != android.view.KeyEvent.KEYCODE_MEDIA_REWIND || !toast.canUndo) return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown) toast.undo()
    true
}
