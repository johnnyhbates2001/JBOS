package dev.jbos.tv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween

/** Motion tokens (full-speed values). */
object JbosMotion {
    /** Fast out, gentle settle: tvOS-like. */
    val Ease = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    const val FocusInMs = 220
    const val FocusOutMs = 160
    const val BackdropCrossfadeMs = 400
    const val RowScrollMs = 300
    /** How long focus must rest on an item before the backdrop follows it. */
    const val BackdropDebounceMs = 250L

    fun <T> focusIn(): FiniteAnimationSpec<T> = tween(FocusInMs, easing = Ease)
    fun <T> focusOut(): FiniteAnimationSpec<T> = tween(FocusOutMs, easing = Ease)
    fun <T> focus(focused: Boolean): FiniteAnimationSpec<T> = if (focused) focusIn() else focusOut()
    fun <T> scroll(): FiniteAnimationSpec<T> = tween(RowScrollMs, easing = Ease)
}
