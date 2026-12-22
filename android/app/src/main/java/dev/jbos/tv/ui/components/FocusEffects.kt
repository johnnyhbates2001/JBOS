package dev.jbos.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.jbos.tv.ui.theme.FocusSpec
import dev.jbos.tv.ui.theme.JbosMotion

/** 0 → 1 as an element gains focus, with the focus-in / focus-out motion tokens. */
@Composable
fun focusProgress(focused: Boolean): Float {
    val p by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = JbosMotion.focus(focused),
        label = "focus",
    )
    return p
}

/**
 * Scale, lift and shadow for a focusable element, driven by [progress] (see [focusProgress]).
 * Everything happens in one graphics layer, so it costs no relayout. The shadow's elevation is 0
 * unless focused, so only the focused element ever draws one.
 */
fun Modifier.jbosFocus(spec: FocusSpec, progress: Float, shape: Shape = RectangleShape): Modifier =
    graphicsLayer {
        val s = 1f + (spec.scale - 1f) * progress
        scaleX = s
        scaleY = s
        // The lift never raises the bottom edge above where it rests (it stays a pixel lower).
        // Otherwise the cards beside it count as "below" it, and Down moves sideways.
        val grow = (s - 1f) * size.height / 2f
        translationY = -minOf(spec.lift.toPx() * progress, (grow - 1f).coerceAtLeast(0f))
        if (spec.shadow && progress > 0f) {
            shadowElevation = 18.dp.toPx() * progress
            this.shape = shape
            ambientShadowColor = Color.Black
            spotShadowColor = Color.Black
        }
    }

/** Diagonal light sweep over artwork while focused. Apply inside the clipped card. */
fun Modifier.sheen(progress: Float): Modifier = drawWithContent {
    drawContent()
    if (progress > 0f) {
        // The gradient itself never changes, only the paint's alpha: Android 7's renderer caches
        // each distinct gradient as a texture, and new colours on every frame of the focus
        // animation would build and upload a new one each frame.
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent,
                0.45f to Color.White.copy(alpha = 0.16f),
                0.55f to Color.White.copy(alpha = 0.06f),
                1f to Color.Transparent,
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
            alpha = progress,
        )
    }
}

/**
 * Moves a card's caption down by [by] × [progress] as the card grows. It only moves where the
 * caption is drawn: the card's size, and so the height of its row or grid line, never changes, and
 * the rows below don't jump while focus moves.
 */
fun Modifier.captionDrop(progress: Float, by: Dp = 6.dp): Modifier =
    offset { IntOffset(0, (by.toPx() * progress).roundToInt()) }
