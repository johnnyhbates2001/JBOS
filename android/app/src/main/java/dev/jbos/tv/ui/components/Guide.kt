package dev.jbos.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One programme in the guide (UI model; core:data maps EPG rows onto it). */
data class GuideProgramme(val title: String, val startMs: Long, val stopMs: Long, val description: String? = null) {
    fun progressAt(nowMs: Long): Float =
        if (stopMs <= startMs) 0f else ((nowMs - startMs).toFloat() / (stopMs - startMs)).coerceIn(0f, 1f)
    fun isOnAt(nowMs: Long) = nowMs in startMs until stopMs
}

const val GUIDE_SLOT_MS = 30 * 60 * 1000L
/** The guide shows 2 hours: the current half hour and three more. */
const val GUIDE_WINDOW_MS = 4 * GUIDE_SLOT_MS
val GuideChannelColumn = 220.dp
val GuideRowHeight = 48.dp

/** Start of the guide window: the current time rounded down to the half hour. */
fun guideWindowStart(nowMs: Long): Long = nowMs - Math.floorMod(nowMs, GUIDE_SLOT_MS)

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
fun clockTime(epochMs: Long): String = timeFormat.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

/** Time labels over the timeline, every half hour. */
@Composable
fun GuideTimeHeader(windowStart: Long, modifier: Modifier = Modifier, channelColumn: Dp = GuideChannelColumn) {
    Row(modifier.fillMaxWidth().height(22.dp)) {
        Spacer(Modifier.width(channelColumn + 8.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            val slotWidth = maxWidth / (GUIDE_WINDOW_MS / GUIDE_SLOT_MS).toInt()
            for (i in 0 until (GUIDE_WINDOW_MS / GUIDE_SLOT_MS).toInt()) {
                Text(
                    clockTime(windowStart + i * GUIDE_SLOT_MS),
                    style = JbosType.Meta,
                    color = JbosPalette.Secondary,
                    modifier = Modifier.offset(x = slotWidth * i).padding(start = 6.dp),
                )
            }
        }
    }
}

/**
 * One channel in the guide: the channel cell and its programmes laid out on the time axis.
 * The whole row is one focus stop (Up/Down move between channels, Select plays): programmes
 * can't be played in the future, so stepping through them would only add presses.
 */
@Composable
fun GuideRow(
    number: Int?,
    name: String,
    logoUrl: String?,
    programmes: List<GuideProgramme>,
    windowStart: Long,
    nowMs: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    favourite: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    channelColumn: Dp = GuideChannelColumn,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().height(GuideRowHeight).zIndex(if (focused) 1f else 0f),
        shape = JbosShapes.Row,
        containerColor = Color.Transparent,
        contentColor = JbosPalette.Text,
        focusedContainerColor = Color.Transparent,
        focusedContentColor = JbosPalette.Text,
    ) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Channel cell: turns white when the row is focused.
            Row(
                Modifier
                    .width(channelColumn)
                    .fillMaxHeight()
                    .jbosFocus(JbosFocus.Row, p)
                    .clip(JbosShapes.Row)
                    .background(if (focused) JbosPalette.Focus else JbosPalette.GlassFill)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val textColor = if (focused) JbosPalette.OnFocus else JbosPalette.Text
                Text(number?.toString() ?: "", style = JbosType.Meta, color = if (focused) JbosPalette.OnFocus else JbosPalette.Tertiary, modifier = Modifier.width(30.dp), maxLines = 1)
                ChannelLogo(name, logoUrl, Modifier.size(width = 44.dp, height = 28.dp))
                Text(name, style = JbosType.BodyStrong, color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (favourite) Icon(JbosIcons.Star, contentDescription = "Favourite", tint = if (focused) JbosPalette.OnFocus else JbosPalette.Secondary, modifier = Modifier.size(14.dp))
            }
            // Timeline.
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val windowEnd = windowStart + GUIDE_WINDOW_MS
                val visible = programmes.filter { it.stopMs > windowStart && it.startMs < windowEnd }
                if (visible.isEmpty()) {
                    ProgrammeCell("No programme information", highlighted = focused, now = false, modifier = Modifier.fillMaxSize())
                } else {
                    withoutOverlaps(visible, { it.startMs }, { it.stopMs }).forEach { spot ->
                        val prog = spot.item
                        val start = spot.startMs.coerceAtLeast(windowStart)
                        val stop = spot.stopMs.coerceAtMost(windowEnd)
                        val x = maxWidth * ((start - windowStart).toFloat() / GUIDE_WINDOW_MS)
                        val w = maxWidth * ((stop - start).toFloat() / GUIDE_WINDOW_MS)
                        ProgrammeCell(
                            prog.title,
                            highlighted = focused && prog.isOnAt(nowMs),
                            now = prog.isOnAt(nowMs),
                            modifier = Modifier.offset(x = x).width(w).fillMaxHeight().padding(end = 3.dp),
                        )
                    }
                }
                // Now line.
                val nowX = maxWidth * ((nowMs - windowStart).toFloat() / GUIDE_WINDOW_MS).coerceIn(0f, 1f)
                Box(Modifier.offset(x = nowX).width(2.dp).fillMaxHeight().background(JbosPalette.Live))
            }
        }
    }
}

@Composable
private fun ProgrammeCell(title: String, highlighted: Boolean, now: Boolean, modifier: Modifier) {
    Box(
        modifier
            .clip(JbosShapes.Row)
            .background(
                when {
                    highlighted -> Color.White.copy(alpha = 0.28f)
                    now -> Color.White.copy(alpha = 0.12f)
                    else -> JbosPalette.GlassFill.copy(alpha = 0.06f)
                },
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            title,
            style = if (now) JbosType.BodyStrong else JbosType.Body,
            color = if (now) JbosPalette.Text else JbosPalette.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Where a programme sits on a row: [startMs] can be later than the programme's own start. */
data class TimelineSpot<T>(val item: T, val startMs: Long, val stopMs: Long)

/**
 * [items] placed on one row without overlaps. Guide data can list programmes that overlap (two
 * sources, or old and new data while the guide updates), and their titles were drawn over each
 * other: a programme starting inside an earlier one now starts where that one ends, and one
 * wholly inside an earlier one is left out.
 */
fun <T> withoutOverlaps(items: List<T>, startOf: (T) -> Long, stopOf: (T) -> Long): List<TimelineSpot<T>> {
    val out = ArrayList<TimelineSpot<T>>(items.size)
    var end = Long.MIN_VALUE
    for (item in items.sortedBy(startOf)) {
        val stop = stopOf(item)
        if (stop <= end) continue
        out += TimelineSpot(item, maxOf(startOf(item), end), stop)
        end = stop
    }
    return out
}
