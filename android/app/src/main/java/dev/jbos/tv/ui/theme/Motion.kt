package dev.jbos.tv.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween

/** Motion tokens (full-speed values). */
object JbosMotion {
    /**
     * Motion that runs by itself: the banner turning over and its slow zoom. Off in tests, whose
     * clock would otherwise never settle.
     */
    @Volatile var ambient: Boolean = true
    /** How long each banner slide shows before the next. */
    const val HeroSlideMs = 9_000L
    /** Page and slide crossfades: short, so moving around never waits on them. */
    const val CrossfadeMs = 280

    /** Fast out, gentle settle: tvOS-like. */
    val Ease = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

    const val FocusInMs = 220
    const val FocusOutMs = 160
    const val BackdropCrossfadeMs = 400
    const val RowScrollMs = 300
    /** How long focus must rest on an item before the backdrop follows it. Long enough that moving
     * along a row or grid at a normal pace changes nothing: each change crossfades two full-screen
     * images, the costliest thing the Stick draws. */
    const val BackdropDebounceMs = 500L

    fun <T> focusIn(): FiniteAnimationSpec<T> = tween(FocusInMs, easing = Ease)
    fun <T> focusOut(): FiniteAnimationSpec<T> = tween(FocusOutMs, easing = Ease)
    fun <T> focus(focused: Boolean): FiniteAnimationSpec<T> = if (focused) focusIn() else focusOut()
    fun <T> scroll(): FiniteAnimationSpec<T> = tween(RowScrollMs, easing = Ease)
}
