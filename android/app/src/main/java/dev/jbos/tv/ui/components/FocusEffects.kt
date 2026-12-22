package dev.jbos.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.jbos.tv.ui.theme.FocusSpec
import dev.jbos.tv.ui.theme.JbosMotion
import kotlin.math.roundToInt

/**
 * 0 → 1 as an element gains focus, with the focus-in / focus-out motion tokens. A State, not a
 * Float: the focus modifiers below read it only while placing or drawing, so the animation's
 * frames redraw the element without recomposing it. Read `.value` in composition only for what
 * can't be done at draw time.
 */
@Composable
fun focusProgress(focused: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (focused) 1f else 0f,
    animationSpec = JbosMotion.focus(focused),
    label = "focus",
)

/**
 * Scale, lift and shadow for a focusable element, driven by [progress] (see [focusProgress]).
 * Everything happens in one graphics layer, so it costs no relayout or recomposition. The shadow
 * (Card spec only) is a soft image baked once and drawn under the element, fading in with focus:
 * an elevation shadow would be rebuilt on every frame of the animation by Android 7's renderer.
 * [cornerRadius] is the element's own, so the shadow's corners follow its shape.
 */
fun Modifier.jbosFocus(spec: FocusSpec, progress: State<Float>, cornerRadius: Dp = 0.dp): Modifier =
    graphicsLayer {
        val p = progress.value
        val s = 1f + (spec.scale - 1f) * p
        scaleX = s
        scaleY = s
        // The lift never raises the bottom edge above where it rests (it stays a pixel lower).
        // Otherwise the cards beside it count as "below" it, and Down moves sideways.
        val grow = (s - 1f) * size.height / 2f
        translationY = -minOf(spec.lift.toPx() * p, (grow - 1f).coerceAtLeast(0f))
    }.then(
        if (spec.shadow) Modifier.drawBehind {
            val p = progress.value
            if (p > 0f) FocusShadow.draw(this, cornerRadius.toPx(), p)
        } else Modifier,
    )

/**
 * The focused card's shadow: a blurred rounded rectangle, baked once per corner size and drawn as
 * a nine-slice (corners whole, edges and middle stretched), so one small texture fits every card.
 */
internal object FocusShadow {
    /** How far the shadow spreads past the card, and how far below it sits. */
    private const val SPREAD_DP = 14f
    private const val DROP_DP = 8f
    private const val ALPHA = 0.6f

    private class Baked(val image: ImageBitmap, val corner: Int, val key: Pair<Float, Float>)
    @Volatile private var baked: Baked? = null

    fun draw(scope: DrawScope, cornerPx: Float, progress: Float) = with(scope) {
        val spread = SPREAD_DP.dp.toPx()
        val b = image(cornerPx, spread)
        val c = b.corner
        val src = b.image.width
        val mid = src - 2 * c // the bitmap's stretchable middle strip
        val drop = DROP_DP.dp.toPx()
        val left = -spread
        val top = -spread + drop
        val w = size.width + 2 * spread
        val h = size.height + 2 * spread
        val cw = c.toFloat().coerceAtMost(w / 2)
        val ch = c.toFloat().coerceAtMost(h / 2)
        val xs = floatArrayOf(left, left + cw, left + w - cw, left + w)
        val ys = floatArrayOf(top, top + ch, top + h - ch, top + h)
        val sx = intArrayOf(0, c, c + mid, src)
        val alpha = ALPHA * progress
        for (row in 0..2) for (col in 0..2) {
            val dw = (xs[col + 1] - xs[col]).roundToInt()
            val dh = (ys[row + 1] - ys[row]).roundToInt()
            if (dw <= 0 || dh <= 0) continue
            drawImage(
                b.image,
                srcOffset = IntOffset(sx[col], sx[row]),
                srcSize = IntSize(sx[col + 1] - sx[col], sx[row + 1] - sx[row]),
                dstOffset = IntOffset(xs[col].roundToInt(), ys[row].roundToInt()),
                dstSize = IntSize(dw, dh),
                alpha = alpha,
            )
        }
    }

    private fun image(cornerPx: Float, spread: Float): Baked {
        val key = cornerPx to spread
        baked?.takeIf { it.key == key }?.let { return it }
        // Corner slice: the spread plus the card's rounded corner. A 2 px middle to stretch.
        val c = (spread + cornerPx).roundToInt() + 1
        val size = 2 * c + 2
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
        val inset = spread
        canvas.drawRoundRect(inset, inset, size - inset, size - inset, cornerPx, cornerPx, paint)
        val px = IntArray(size * size)
        bitmap.getPixels(px, 0, size, 0, 0, size, size)
        Blur.blur(px, size, size, spread.roundToInt())
        bitmap.setPixels(px, 0, size, 0, 0, size, size)
        return Baked(bitmap.asImageBitmap(), c, key).also { baked = it }
    }
}

/** Diagonal light sweep over artwork while focused. Apply inside the clipped card. */
fun Modifier.sheen(progress: State<Float>): Modifier = drawWithContent {
    drawContent()
    val p = progress.value
    if (p > 0f) {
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
            alpha = p,
        )
    }
}

/**
 * Moves a card's caption down by [by] × [progress] as the card grows. It only moves where the
 * caption is drawn: the card's size, and so the height of its row or grid line, never changes, and
 * the rows below don't jump while focus moves.
 */
fun Modifier.captionDrop(progress: State<Float>, by: Dp = 6.dp): Modifier =
    offset { IntOffset(0, (by.toPx() * progress.value).roundToInt()) }
