package dev.jbos.tv.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How an element reacts to focus. Used by `Modifier.jbosFocus`. */
@Immutable
data class FocusSpec(
    val scale: Float,
    /** Upward move when focused. */
    val lift: Dp = 0.dp,
    /** Soft shadow under the focused element (drawn for the focused element only). */
    val shadow: Boolean = false,
    /** Diagonal light sweep across artwork. */
    val sheen: Boolean = false,
)

object JbosFocus {
    /** Posters and landscape cards. */
    val Card = FocusSpec(scale = 1.10f, lift = 6.dp, shadow = true, sheen = true)
    /** Buttons, pills, rail items: these also turn white. */
    val Surface = FocusSpec(scale = 1.08f)
    /** Full-width list rows and guide cells: a small scale so they don't overlap neighbours. */
    val Row = FocusSpec(scale = 1.035f)
}
