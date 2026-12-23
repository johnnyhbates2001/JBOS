package dev.jbos.tv.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing

/*
 * Skeletons: grey shapes where content is about to be, in its layout, so a page fills in
 * instead of jumping from a spinner. A soft light sweeps across them while motion is on.
 */

/** A placeholder block: [shape] filled with a sweeping highlight. */
fun Modifier.skeleton(shape: Shape = JbosShapes.Small): Modifier = composed {
    // The sweep's state is read only while drawing: each frame redraws the blocks, and none of them
    // recomposes (a loading grid has dozens, every frame, while the page is busiest).
    val sweepState = if (JbosMotion.ambient) {
        val t = rememberInfiniteTransition(label = "skeleton")
        t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    } else {
        null
    }
    clip(shape).background(JbosPalette.PanelHigh.copy(alpha = 0.7f)).drawBehind {
        val sweep = sweepState?.value ?: return@drawBehind
        val w = size.width
        drawRect(
            Brush.linearGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.05f), Color.Transparent),
                start = Offset(w * sweep - w * 0.5f, 0f),
                end = Offset(w * sweep, size.height),
            ),
        )
    }
}

private fun Modifier.loadingLabel() = semantics { contentDescription = "Loading" }

/** A poster grid filling in: [columns] posters across, as many rows as fit. */
@Composable
fun PosterGridSkeleton(columns: Int, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().loadingLabel().padding(top = 20.dp, start = 8.dp, end = 8.dp)) {
        val gap = JbosSpacing.CardGap
        val posterWidth = (maxWidth - gap * (columns - 1)) / columns
        val rows = (maxHeight / (posterWidth * 1.5f + gap)).toInt() + 1
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(columns) { Box(Modifier.width(posterWidth).aspectRatio(2f / 3f).skeleton(JbosShapes.Card)) }
                }
            }
        }
    }
}

/** Guide rows filling in: a channel name block and programme blocks of varying length. */
@Composable
fun GuideRowsSkeleton(nameWidth: Dp, rowHeight: Dp, modifier: Modifier = Modifier) {
    val lengths = listOf(listOf(0.45f, 0.55f), listOf(0.3f, 0.4f, 0.3f), listOf(0.6f, 0.4f), listOf(0.25f, 0.5f, 0.25f))
    Column(modifier.fillMaxSize().loadingLabel(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(8) { row ->
            Row(Modifier.fillMaxWidth().height(rowHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(nameWidth).fillMaxHeight().skeleton(JbosShapes.Row))
                Row(Modifier.weight(1f).fillMaxHeight()) {
                    lengths[row % lengths.size].forEach { part ->
                        Box(Modifier.weight(part).fillMaxHeight().padding(end = 3.dp).skeleton(JbosShapes.Row))
                    }
                }
            }
        }
    }
}

/** A film or show page filling in: title, facts, buttons and plot where they will be. */
@Composable
fun DetailSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().loadingLabel().padding(start = JbosSpacing.SafeHorizontal, top = 140.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.width(420.dp).height(48.dp).skeleton())
        Box(Modifier.width(260.dp).height(18.dp).skeleton())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(140.dp).height(44.dp).skeleton(JbosShapes.Pill))
            Box(Modifier.width(180.dp).height(44.dp).skeleton(JbosShapes.Pill))
        }
        Spacer(Modifier.height(8.dp))
        listOf(560.dp, 600.dp, 380.dp).forEach { Box(Modifier.width(it).height(16.dp).skeleton()) }
    }
}

/** Search results filling in: two rows of posters under their headers. */
@Composable
fun ResultsSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().loadingLabel().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(2) {
            Box(Modifier.width(160.dp).height(20.dp).skeleton())
            Row(horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap)) {
                repeat(6) { Box(Modifier.width(120.dp).aspectRatio(2f / 3f).skeleton(JbosShapes.Card)) }
            }
        }
    }
}
