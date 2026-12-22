package dev.jbos.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.tv.material3.LocalContentColor

/**
 * Select (centre or Enter) clicks; holding it long-clicks instead, as tv-material's Surface does
 * it: a long click on the first repeat, and no click when the key comes up after one. [onPress]
 * hears the key go down (true) and come up or focus leave (false), for a press animation. When
 * not [enabled] the keys pass through, but the item still takes focus.
 */
@Composable
internal fun Modifier.selectClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    interaction: MutableInteractionSource,
    enabled: Boolean = true,
    onPress: (Boolean) -> Unit = {},
): Modifier {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val press by rememberUpdatedState(onPress)
    val longClicked = remember { booleanArrayOf(false) }
    val keys = if (!enabled) Modifier else Modifier
        .onFocusChanged { if (!it.isFocused) press(false) }
        .onKeyEvent { e ->
            val key = e.nativeKeyEvent
            if (key.keyCode !in SelectKeys) return@onKeyEvent false
            when (key.action) {
                NativeKeyEvent.ACTION_DOWN -> when (key.repeatCount) {
                    0 -> press(true)
                    1 -> longClick?.let {
                        longClicked[0] = true
                        press(false)
                        it()
                    }
                }
                NativeKeyEvent.ACTION_UP ->
                    if (longClicked[0]) longClicked[0] = false
                    else {
                        press(false)
                        click()
                    }
            }
            true
        }
    return this
        .then(keys)
        .focusable(interactionSource = interaction)
        .semantics(mergeDescendants = true) {
            onClick { click(); true }
            onLongClick { longClick?.let { it(); true } ?: false }
            if (!enabled) disabled()
        }
}

private val SelectKeys = intArrayOf(NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER, NativeKeyEvent.KEYCODE_NUMPAD_ENTER)

/**
 * A focusable, clickable shape: what the app used tv-material's Surface for, without its costs on
 * the Stick (an offscreen layer per item on every frame, and scale and z-order animations that
 * run whether or not anything scales). Colours follow focus and [enabled]; the border is drawn
 * inside the edge, [focusedBorder] in place of [border] while focused.
 */
@Composable
fun LightSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape,
    containerColor: Color,
    contentColor: Color = dev.jbos.tv.ui.theme.JbosPalette.Text,
    focusedContainerColor: Color = containerColor,
    focusedContentColor: Color = contentColor,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    disabledContainerColor: Color = containerColor,
    disabledContentColor: Color = contentColor,
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = null,
    focusedScale: Float = 1f,
    pressedScale: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var pressed by remember { mutableStateOf(false) }
    val scales = focusedScale != 1f || pressedScale != 1f
    val scale = if (scales) {
        animateFloatAsState(
            when {
                pressed -> pressedScale
                focused -> focusedScale
                else -> 1f
            },
            tween(if (pressed) PRESS_MS else FOCUS_SCALE_MS),
            label = "surface-scale",
        )
    } else null
    val container = when {
        !enabled -> disabledContainerColor
        focused -> focusedContainerColor
        else -> containerColor
    }
    val stroke = if (focused) focusedBorder else border
    Box(
        modifier
            .then(if (scale != null) Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value } else Modifier)
            .selectClickable(onClick, onLongClick, interaction, enabled, onPress = { pressed = it && pressedScale != 1f })
            .graphicsLayer {
                this.shape = shape
                clip = true
                if (!enabled) alpha = if (focused) DISABLED_FOCUSED_ALPHA else DISABLED_ALPHA
            }
            .then(if (container.alpha > 0f) Modifier.background(container) else Modifier)
            .then(if (stroke != null) Modifier.innerBorder(stroke, shape) else Modifier),
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalContentColor provides when {
            !enabled -> disabledContentColor
            focused -> focusedContentColor
            else -> contentColor
        }) {
            Box(content = content)
        }
    }
}

/** [stroke] along [shape], inside the bounds, over the content. */
private fun Modifier.innerBorder(stroke: BorderStroke, shape: Shape): Modifier = drawWithContent {
    drawContent()
    val w = stroke.width.toPx()
    // Insetting a box narrower than the stroke gives a negative size, which crashes drawing
    // (seen while a panel's buttons were first laid out at no width).
    if (size.width <= w || size.height <= w) return@drawWithContent
    inset(w / 2f) {
        drawOutline(shape.createOutline(size, layoutDirection, this), stroke.brush, style = Stroke(w))
    }
}

private const val PRESS_MS = 90
private const val FOCUS_SCALE_MS = 150
/** tv-material's alphas for a disabled surface. */
private const val DISABLED_ALPHA = 0.6f
private const val DISABLED_FOCUSED_ALPHA = 0.8f
