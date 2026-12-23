package dev.jbos.tv.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.jbos.tv.ui.common.FocusMemory
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

/**
 * Scrolls so the focused child sits [pivotPx] from the start of the list (tvOS-style: focus
 * stays put and the content slides under it), instead of the default minimal scroll that drags
 * focus to the far edge.
 */
@OptIn(ExperimentalFoundationApi::class)
class PivotBringIntoViewSpec(private val pivotPx: Float, private val fraction: Float = 0f) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val target = containerSize * fraction + pivotPx
        return offset - target
    }
}

/**
 * The default minimal scroll, but stopping [marginPx] short of the edges: a focused button grows,
 * and flush with the edge its outline is cut off. Taller than the window: left alone.
 */
@OptIn(ExperimentalFoundationApi::class)
class EdgeMarginBringIntoViewSpec(private val marginPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val m = marginPx.coerceAtMost(((containerSize - size) / 2).coerceAtLeast(0f))
        val beforeStart = offset - m // < 0: above the top margin
        val pastEnd = offset + size + m - containerSize // > 0: below the bottom margin
        return when {
            beforeStart < 0 && pastEnd <= 0 -> beforeStart
            pastEnd > 0 && beforeStart >= 0 -> minOf(pastEnd, beforeStart)
            else -> 0f
        }
    }
}

/** Scrolls focused things into view with a [margin] from the edges (see [EdgeMarginBringIntoViewSpec]). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EdgeMarginScroll(margin: Dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { margin.toPx() }
    val spec = remember(px) { EdgeMarginBringIntoViewSpec(px) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * A page that scrolls up and down, keeping [margin] between the focused thing and the top or bottom
 * edge: a card's title and lines below its picture come into view with it. Rows inside keep their
 * own sideways scrolling.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EdgeMarginColumn(margin: Dp, scroll: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val outer = LocalBringIntoViewSpec.current
    EdgeMarginScroll(margin) {
        androidx.compose.foundation.layout.Column(modifier.verticalScroll(scroll)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides outer) { content() }
        }
    }
}

/** Keeps focused cards at the row's start padding while scrolling horizontally. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PivotScroll(pivot: Dp, fraction: Float = 0f, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { pivot.toPx() }
    val spec = remember(px, fraction) { PivotBringIntoViewSpec(px, fraction) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * A titled horizontal row of cards with pivot scrolling. Re-entering the row returns to the card
 * you left: give each card `Modifier.rememberedFocus(memory, key)`. [fallback] is where focus
 * lands the first time. (FocusMemory, not focusRestorer, which can crash lazy lists.)
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun JbosRow(
    title: String?,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    startPadding: Dp = JbosSpacing.XL,
    fallback: () -> FocusRequester = { FocusRequester.Default },
    memory: FocusMemory = rememberFocusMemory(),
    content: LazyListScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(title, style = JbosType.RowHeader, color = JbosPalette.Text, modifier = Modifier.padding(start = startPadding))
        }
        PivotScroll(pivot = startPadding) {
            LazyRow(
                state = state,
                modifier = Modifier.fillMaxWidth().restoreFocus(memory, fallback),
                // Vertical padding leaves room for the focus lift and scale.
                contentPadding = PaddingValues(start = startPadding, end = JbosSpacing.SafeHorizontal, top = 14.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                content = content,
            )
        }
    }
}

/**
 * Full-width focusable row (categories, settings, track lists). [selected] marks the active item
 * while focus is elsewhere.
 */
@Composable
fun ListItem(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    /** Holding Select. */
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().jbosFocus(JbosFocus.Row, p),
        shape = JbosShapes.Row,
        containerColor = if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent,
        contentColor = if (selected) JbosPalette.Text else JbosPalette.Secondary,
        focusedContainerColor = JbosPalette.Focus,
        focusedContentColor = JbosPalette.OnFocus,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/**
 * Second-line text in a [ListItem] (a blurb, what's on, a count): grey at rest, a softened dark on
 * the white focused row. A fixed grey there would be light grey on white.
 */
val rowSecondary: Color
    @Composable @ReadOnlyComposable get() =
        if (LocalContentColor.current == JbosPalette.OnFocus) JbosPalette.OnFocus.copy(alpha = 0.7f) else JbosPalette.Secondary

/** A progress track in a [ListItem]: the usual faint white, or a faint dark on the white focused row. */
val rowTrack: Color
    @Composable @ReadOnlyComposable get() =
        if (LocalContentColor.current == JbosPalette.OnFocus) JbosPalette.OnFocus.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.25f)
