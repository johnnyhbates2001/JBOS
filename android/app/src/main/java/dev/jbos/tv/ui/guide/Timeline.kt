package dev.jbos.tv.ui.guide

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

/**
 * A guide row's programmes on the time axis, from [windowStartMs] for [windowMs]. A child with
 * [timeSpan] is placed and sized by its times. One with an empty span (a point, such as the now
 * line) is placed at that time, as wide as it makes itself. Any other child fills the box.
 *
 * It replaces a BoxWithConstraints per row. That was a subcomposition for every row scrolled
 * into view, and the guide is the screen scrolled most.
 */
@Composable
internal fun TimelineBox(windowStartMs: Long, windowMs: Long, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        fun xOf(ms: Long): Int = ((ms - windowStartMs).toDouble() / windowMs * width).roundToInt().coerceIn(0, width)
        val placed = measurables.map { m ->
            val span = m.parentData as? TimeSpan
            when {
                span == null -> m.measure(Constraints.fixed(width, height)) to 0
                span.stopMs <= span.startMs -> m.measure(Constraints(0, width, height, height)) to xOf(span.startMs)
                else -> {
                    val x = xOf(span.startMs)
                    m.measure(Constraints.fixed((xOf(span.stopMs) - x).coerceAtLeast(0), height)) to x
                }
            }
        }
        layout(width, height) { placed.forEach { (p, x) -> p.place(x, 0) } }
    }
}

/** Where this child of a [TimelineBox] sits: from [startMs] to [stopMs] (the same for a point). */
internal fun Modifier.timeSpan(startMs: Long, stopMs: Long): Modifier = this.then(TimeSpan(startMs, stopMs))

private class TimeSpan(val startMs: Long, val stopMs: Long) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@TimeSpan
    override fun equals(other: Any?) = other is TimeSpan && other.startMs == startMs && other.stopMs == stopMs
    override fun hashCode() = 31 * startMs.hashCode() + stopMs.hashCode()
}
