package dev.jbos.tv.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.delay

/**
 * A short confirmation ("Added to Favourites") shown at the bottom of the screen. Never takes focus.
 * One that can be undone stays longer and says so; Rewind runs the undo (see [undoKey]).
 */
@Stable
class ToastState {
    var message by mutableStateOf<String?>(null)
        private set
    internal var shownAt by mutableIntStateOf(0)
        private set
    private var onUndo by mutableStateOf<(() -> Unit)?>(null)

    val canUndo: Boolean get() = message != null && onUndo != null

    /** Shows [text]; with [undo], also offers to take the change back. */
    fun show(text: String, undo: (() -> Unit)? = null) {
        message = text
        onUndo = undo
        shownAt++
    }

    /** Runs the offered undo, once. */
    fun undo() {
        val action = onUndo ?: return
        onUndo = null
        action()
        show("Undone")
    }

    internal val durationMs: Long get() = if (onUndo != null) UNDO_WINDOW_MS - 300 else 2_000

    internal fun hide() {
        message = null
        onUndo = null
    }
}

@Composable
fun rememberToastState() = remember { ToastState() }

@Composable
fun BoxScope.ToastHost(state: ToastState) {
    LaunchedEffect(state.shownAt) {
        if (state.message != null) {
            delay(state.durationMs)
            state.hide()
        }
    }
    AnimatedVisibility(
        visible = state.message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
    ) {
        Row(
            Modifier
                .background(JbosPalette.PanelHigh, RoundedCornerShape(24.dp))
                .padding(start = 24.dp, end = if (state.canUndo) 8.dp else 24.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(state.message.orEmpty(), style = MaterialTheme.typography.titleSmall, color = JbosPalette.Text, modifier = Modifier.padding(vertical = 4.dp))
            if (state.canUndo) {
                Row(
                    Modifier
                        .background(JbosPalette.Accent.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(JbosIcons.Rewind, contentDescription = "Rewind", tint = JbosPalette.Accent, modifier = Modifier.size(18.dp))
                    Text("Undo", style = JbosType.BodyStrong, color = JbosPalette.Accent)
                }
            }
        }
    }
}
