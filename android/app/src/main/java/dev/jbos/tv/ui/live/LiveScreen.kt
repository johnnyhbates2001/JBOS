package dev.jbos.tv.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.Programme
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.GuideProgramme
import dev.jbos.tv.ui.components.GuideRow
import dev.jbos.tv.ui.components.GuideTimeHeader
import dev.jbos.tv.ui.components.LiveBadge
import dev.jbos.tv.ui.components.PillRow
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.components.clockTime
import dev.jbos.tv.ui.components.guideWindowStart
import dev.jbos.tv.ui.player.LivePreviewVideo
import dev.jbos.tv.ui.player.PreviewWhenSettled
import dev.jbos.tv.ui.player.rememberLivePreview
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

/**
 * Live TV guide: a muted preview and now/next for the focused channel at the top, category
 * pills, then one row per channel with its programmes on a two-hour time axis.
 *
 * Focus: Right from the rail lands on the selected pill, or on the last focused channel if you
 * were in the guide. Down from the pills enters the guide; Up from its first row returns.
 * Up/Down move between channels, Select plays, Left returns to the rail.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LiveScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    /** Changes each time the shell is shown again; re-triggers the restore attempt. */
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    onPlay: (Channel) -> Unit,
) {
    val vm = jbosViewModel { LiveViewModel(catalogRepository, epgRepository, settingsStore, libraryRepository) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val channelList by vm.channels.collectAsStateWithLifecycle()
    val programmes by vm.programmes.collectAsStateWithLifecycle()
    val nowMs by vm.nowMs.collectAsStateWithLifecycle()
    val previewsOn by vm.livePreviews.collectAsStateWithLifecycle()
    val favourites by vm.favouriteIds.collectAsStateWithLifecycle()

    val categoryEntry = rememberEntryFocus()
    val firstChannelEntry = rememberEntryFocus()
    val restoreEntry = rememberEntryFocus()
    val preview = rememberLivePreview()

    // Preview the focused channel once focus rests on it.
    var previewUrl by remember { mutableStateOf<String?>(null) }
    val focused = vm.focusedChannel
    LaunchedEffect(focused?.id, previewsOn) {
        previewUrl = if (focused != null && previewsOn) runCatching { vm.streamUrl(focused) }.getOrNull() else null
    }
    PreviewWhenSettled(preview, previewUrl, enabled = previewsOn)

    val play: (Channel) -> Unit = { channel ->
        preview.stop() // free the provider connection before the full-screen player opens
        previewUrl = null
        onPlay(channel)
    }

    val cats = categories
    when {
        cats == null -> return LoadingState()
        cats.isEmpty() -> return MessageState(
            title = "No live channels",
            message = "Your provider returned no live categories. Try syncing again from Settings.",
        )
    }

    // A fresh scroll position per category, but kept across trips to the player.
    val listState = rememberSaveable(selectedId, saver = LazyListState.Saver) { LazyListState() }
    val windowStart = guideWindowStart(nowMs)

    Column(Modifier.fillMaxSize().padding(top = JbosSpacing.SafeVertical - 8.dp)) {
        NowPanel(
            channel = focused,
            programmes = focused?.let { programmes[it.id] }.orEmpty(),
            nowMs = nowMs,
            video = { LivePreviewVideo(preview) },
            modifier = Modifier.padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal),
        )

        PillRow(
            items = cats,
            key = { it.id },
            label = { it.name },
            selectedKey = selectedId,
            onFocused = {
                vm.selectCategory(it.id)
                vm.focusInChannels = false
            },
            onClick = { firstChannelEntry.tryFocus() },
            itemModifier = { _, selected ->
                Modifier
                    .entryFocus(categoryEntry, active = selected)
                    .entryFocus(entry, active = selected && !vm.focusInChannels)
            },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )

        GuideTimeHeader(windowStart, Modifier.padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = channelList
            when {
                list == null || list.categoryId != selectedId -> LoadingState()
                list.channels.isEmpty() -> MessageState(title = "No channels in this category", message = null)
                else -> {
                    // Tell the ViewModel which rows are on screen, for their guide data.
                    LaunchedEffect(list, listState) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long } }
                            .collect(vm::onVisible)
                    }
                    // Restore focus to the channel we came back from (player -> Back).
                    LaunchedEffect(restoreFocus, restoreKey, list) {
                        if (!restoreFocus) return@LaunchedEffect
                        var restored = false
                        val index = list.channels.indexOfFirst { it.id == vm.lastFocusedChannelId }
                        if (index >= 0) {
                            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == index }
                            if (!visible) listState.scrollToItem(index)
                            // Wait until the item is laid out and its requester attached.
                            repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                        }
                        if (!restored) restored = categoryEntry.tryFocus()
                        // If neither worked, leave the flag set: the shell then falls back to the rail.
                        if (restored) onFocusRestored()
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().focusRestorer { firstChannelEntry.orDefault() },
                        contentPadding = PaddingValues(
                            start = JbosSpacing.XL,
                            end = JbosSpacing.SafeHorizontal,
                            top = 6.dp,
                            bottom = JbosSpacing.SafeVertical,
                        ),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(list.channels, key = { _, c -> c.id }) { index, channel ->
                            GuideRow(
                                number = channel.number,
                                name = channel.name,
                                logoUrl = channel.logoUrl,
                                programmes = programmes[channel.id].orEmpty().map { it.toGuide() },
                                windowStart = windowStart,
                                nowMs = nowMs,
                                onClick = { play(channel) },
                                favourite = channel.id in favourites,
                                onLongClick = { vm.toggleFavourite(channel) },
                                modifier = Modifier
                                    // The remote's Menu (≡) key also toggles the favourite.
                                    .onPreviewKeyEvent {
                                        if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                                            vm.toggleFavourite(channel); true
                                        } else false
                                    }
                                    .onFocusChanged {
                                        if (it.isFocused) {
                                            vm.lastFocusedChannelId = channel.id
                                            vm.focusedChannel = channel
                                            vm.focusInChannels = true
                                        }
                                    }
                                    .entryFocus(firstChannelEntry, active = index == 0)
                                    .entryFocus(entry, active = vm.focusInChannels && channel.id == vm.lastFocusedChannelId)
                                    .entryFocus(restoreEntry, active = channel.id == vm.lastFocusedChannelId),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Programme.toGuide() = GuideProgramme(title, startEpochMs, stopEpochMs, description)

/** Preview picture and what's on, for the focused channel. */
@Composable
private fun NowPanel(
    channel: Channel?,
    programmes: List<Programme>,
    nowMs: Long,
    video: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().height(132.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 234.dp, height = 132.dp).clip(JbosShapes.Panel).background(JbosPalette.PanelHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (channel != null) {
                ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 96.dp, height = 60.dp))
                video()
                LiveBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
            } else {
                Text("Choose a channel", style = JbosType.Meta, color = JbosPalette.Tertiary)
            }
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            if (channel == null) {
                Text("Live TV", style = JbosType.Headline.copy(fontSize = JbosType.Headline.fontSize * 1.4f))
                Text("Pick a category, then a channel. Its programmes appear here.", style = JbosType.Body, color = JbosPalette.Secondary)
                return@Column
            }
            Text(
                listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                style = JbosType.Headline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val current = programmes.firstOrNull { it.isOnAt(nowMs) }
            val next = programmes.firstOrNull { it.startEpochMs >= (current?.stopEpochMs ?: nowMs) }
            if (current != null) {
                Text(
                    "${clockTime(current.startEpochMs)} – ${clockTime(current.stopEpochMs)}  ${current.title}",
                    style = JbosType.BodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                ProgressLine(
                    ((nowMs - current.startEpochMs).toFloat() / (current.stopEpochMs - current.startEpochMs)),
                    Modifier.padding(top = 6.dp).width(260.dp),
                    color = JbosPalette.Live,
                )
                current.description?.let {
                    Text(it, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            } else {
                Text("No programme information", style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 4.dp))
            }
            next?.let {
                Text("Next  ${clockTime(it.startEpochMs)}  ${it.title}", style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
            }
            Text("Hold Select or press ≡ to add to or remove from Favourites", style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
