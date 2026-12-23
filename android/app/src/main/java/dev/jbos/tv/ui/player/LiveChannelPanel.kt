package dev.jbos.tv.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.rowSecondary
import dev.jbos.tv.ui.components.rowTrack
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.launch

/**
 * OK during live TV: a slim list of the zapping category's channels over the picture, with what's
 * on now. Focus starts on the playing channel. Up/Down move, OK tunes (and closes the panel),
 * Left opens the categories (OK or Right picks one); Back closes them, or else the panel.
 */
@Composable
internal fun LiveChannelPanel(
    vm: PlayerViewModel,
    start: PlayerViewModel.PanelStart,
    playingId: Long?,
    onTune: (categoryId: String?, channels: List<Channel>, index: Int) -> Unit,
    /** The categories column is shown (the player keeps this, as Back reaches it first). */
    showCategories: Boolean,
    onShowCategories: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var categoryId by remember { mutableStateOf(start.categoryId) }
    var channels by remember { mutableStateOf(start.channels) }
    /** Which row takes focus when the channel column is shown: the playing channel, or the first. */
    var focusIndex by remember { mutableStateOf(start.playingIndex.coerceAtLeast(0)) }
    // The categories column: shown with Left; Back (in the player) hides it again.
    val categories by remember { vm.liveCategories() }.collectAsState(initial = emptyList())
    val nowNext by remember(channels) { vm.nowNextFor(channels) }.collectAsState(initial = emptyMap())
    val channelFocus = remember { FocusRequester() }
    val categoryFocus = remember { FocusRequester() }
    /** The focused channel row, for the "next" line; read only by that line, so moving focus recomposes nothing else. */
    val focusedChannel = remember { mutableStateOf<Channel?>(null) }
    val listState = remember(categoryId) { LazyListState((focusIndex - 3).coerceAtLeast(0)) }

    fun pick(category: Category) {
        scope.launch {
            val loaded = runCatching { vm.channelsIn(category.id) }.getOrDefault(emptyList())
            if (loaded.isEmpty()) return@launch
            focusIndex = loaded.indexOfFirst { it.id == playingId }.coerceAtLeast(0)
            listState.scrollToItem((focusIndex - 3).coerceAtLeast(0))
            channels = loaded
            categoryId = category.id
            onShowCategories(false)
        }
    }

    InitialFocus(channelFocus, key = Triple(categoryId, channels.size, showCategories), enabled = !showCategories && channels.isNotEmpty())
    InitialFocus(categoryFocus, key = showCategories, enabled = showCategories)

    GlassPanel(modifier.fillMaxHeight().padding(start = JbosSpacing.SafeHorizontal, top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical), strong = true) {
        Row(Modifier.fillMaxHeight().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (showCategories) {
                val selected = categories.indexOfFirst { it.id == categoryId }.coerceAtLeast(0)
                LazyColumn(
                    Modifier.width(240.dp).fillMaxHeight(),
                    state = remember { LazyListState((selected - 3).coerceAtLeast(0)) },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(categories, key = { _, c -> c.id }) { i, category ->
                        ListItem(
                            onClick = { pick(category) },
                            selected = category.id == categoryId,
                            modifier = (if (i == selected) Modifier.focusRequester(categoryFocus) else Modifier)
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { pick(category); true } else false
                                },
                        ) {
                            Text(category.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Column(Modifier.width(420.dp)) {
                Text(
                    categories.firstOrNull { it.id == categoryId }?.name ?: "Channels",
                    style = JbosType.RowHeader,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("OK to watch · ◀ categories · Back to close", style = JbosType.Meta, color = JbosPalette.Secondary)
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    itemsIndexed(channels, key = { _, c -> c.id }) { i, channel ->
                        val now = channel.epgChannelId?.let { nowNext[it] }?.now
                        ListItem(
                            onClick = { onTune(categoryId, channels, i) },
                            selected = channel.id == playingId,
                            modifier = (if (i == focusIndex) Modifier.focusRequester(channelFocus) else Modifier)
                                .onFocusChanged { if (it.isFocused) focusedChannel.value = channel }
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft && !showCategories) { onShowCategories(true); true } else false
                                },
                        ) {
                            ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 56.dp, height = 36.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                                    style = JbosType.BodyStrong,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (now != null) {
                                    Text(now.title, style = JbosType.Meta, color = rowSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val span = (now.stopMs - now.startMs).coerceAtLeast(1)
                                    ProgressLine(
                                        ((System.currentTimeMillis() - now.startMs).toFloat() / span).coerceIn(0f, 1f),
                                        Modifier.fillMaxWidth().padding(top = 4.dp),
                                        color = JbosPalette.Live,
                                        track = rowTrack,
                                    )
                                }
                            }
                            if (channel.id == playingId) {
                                Text("▶", style = JbosType.BodyStrong, color = JbosPalette.Live, modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp))
                            }
                        }
                    }
                }
                NextLine { focusedChannel.value?.epgChannelId?.let { nowNext[it] }?.next }
            }
        }
    }
    LaunchedEffect(Unit) { listState.scrollToItem((focusIndex - 3).coerceAtLeast(0)) }
}

/**
 * "NEXT  ·  20:20  Weather Watch" for the focused channel, under the list: what's coming without
 * leaving the picture for the guide. Its line is always there (blank without a guide), so the
 * list never changes height as focus moves.
 */
@Composable
private fun NextLine(next: () -> EpgProgramme?) {
    val programme = next()
    Text(
        programme?.let { nextLabel(it) }.orEmpty(),
        style = JbosType.Meta,
        color = JbosPalette.Secondary,
        maxLines = 1,
        minLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 8.dp),
    )
}

internal fun nextLabel(programme: EpgProgramme): String = "NEXT  ·  ${Format.time(programme.startMs)}  ${programme.title}"
