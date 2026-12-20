package dev.jbos.tv.ui.live

import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.NowNext
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.JbosListRow
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.theme.JbosColors

/**
 * Live TV: categories on the left, channels on the right. Focusing a category shows its channels;
 * selecting a channel plays it full-screen.
 *
 * Focus: Down from the tab bar lands on the selected category, or on the last focused channel
 * if you were in the channel list.
 * Right moves into the channel list, Left goes back to the categories.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LiveScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    /** Changes each time Home is shown again; re-triggers the restore attempt. */
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    /** The channel, and the category to zap through in the player (may be Favourites). */
    onPlay: (Channel, String) -> Unit,
) {
    val vm = jbosViewModel { LiveViewModel(catalogRepository, libraryRepository, epgRepository) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val channelList by vm.channels.collectAsStateWithLifecycle()
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val nowNext by vm.nowNext.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val toast = rememberToastState()

    val categoryEntry = rememberEntryFocus()
    val firstChannelEntry = rememberEntryFocus()
    val restoreEntry = rememberEntryFocus()
    val categoryMemory = rememberFocusMemory()

    val cats = categories
    when {
        cats == null -> return LoadingState()
        cats.isEmpty() -> return MessageState(
            title = "No live channels",
            message = "Your provider returned no live categories. Try syncing again from Settings.",
        )
    }

    // While the right-hand pane is loading or empty there is nothing to move to. Without this, Right
    // falls through to Android's own focus search, which jumps to the tab bar.
    val canEnterChannels = channelList.let { it != null && it.categoryId == selectedId && it.channels.isNotEmpty() }
    val categoryListState = rememberLazyListState()
    // A fresh scroll position per category, but kept across trips to the player.
    val channelListState = rememberSaveable(selectedId, saver = LazyListState.Saver) { LazyListState() }
    val channelMemory = rememberFocusMemory(selectedId)

    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 48.dp, end = 48.dp),
            // No focus restoring on this outer Row: nesting it around the two lists blocks moving
            // Left/Right between them. The tab bar's Down target (entry) does that job instead.
        ) {
            LazyColumn(
                state = categoryListState,
                modifier = Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .restoreFocus(categoryMemory) { categoryEntry.orDefault() },
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(cats.orEmpty(), key = { _, c -> c.id }) { _, category ->
                    val isSelected = category.id == selectedId
                    JbosListRow(
                        selected = isSelected,
                        onClick = { focusManager.moveFocus(FocusDirection.Right) },
                        modifier = Modifier
                            .onFocusChanged {
                                if (it.isFocused) {
                                    vm.selectCategory(category.id)
                                    vm.focusInChannels = false
                                }
                            }
                            .focusProperties { right = if (canEnterChannels) FocusRequester.Default else FocusRequester.Cancel }
                            .rememberedFocus(categoryMemory, category.id)
                            .entryFocus(categoryEntry, active = isSelected)
                            .entryFocus(entry, active = isSelected && !vm.focusInChannels),
                    ) {
                        Text(
                            category.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.width(24.dp))

            Box(Modifier.weight(1f).fillMaxHeight()) {
                val list = channelList
                when {
                    list == null || list.categoryId != selectedId -> LoadingState()
                    list.channels.isEmpty() && list.categoryId == Category.FAVORITES_ID -> MessageState(
                        title = "No favourite channels yet",
                        message = "Hold Select (or press ≡ Menu) on a channel to add it here.",
                    )
                    list.channels.isEmpty() -> MessageState(title = "No channels in this category", message = null)
                    else -> {
                        // Restore focus to the channel we came back from (player -> Back).
                        LaunchedEffect(restoreFocus, restoreKey, list) {
                            if (!restoreFocus) return@LaunchedEffect
                            var restored = false
                            val index = list.channels.indexOfFirst { it.id == vm.lastFocusedChannelId }
                            if (index >= 0) {
                                val visible = channelListState.layoutInfo.visibleItemsInfo.any { it.index == index }
                                if (!visible) channelListState.scrollToItem(index)
                                // Wait until the item is laid out and its requester attached.
                                repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                            }
                            if (!restored) restored = categoryEntry.tryFocus()
                            // If neither worked, leave the flag set: HomeScreen then falls back to the tab bar.
                            if (restored) onFocusRestored()
                        }
                        LazyColumn(
                            state = channelListState,
                            modifier = Modifier.fillMaxSize().restoreFocus(channelMemory) { firstChannelEntry.orDefault() },
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(list.channels, key = { _, c -> c.id }) { index, channel ->
                                val toggleFavorite = {
                                    val inFavorites = list.categoryId == Category.FAVORITES_ID
                                    if (inFavorites) {
                                        // The row is about to disappear: move focus off it first, or
                                        // nothing would be focused and the remote would stop working.
                                        when {
                                            index < list.channels.lastIndex -> focusManager.moveFocus(FocusDirection.Down)
                                            index > 0 -> focusManager.moveFocus(FocusDirection.Up)
                                            else -> categoryEntry.tryFocus()
                                        }
                                    }
                                    val added = vm.toggleFavorite(channel)
                                    toast.show(if (added) "★ Added ${channel.name} to Favourites" else "Removed ${channel.name} from Favourites")
                                }
                                ChannelRow(
                                    channel = channel,
                                    isFavorite = channel.id in favoriteIds,
                                    nowNext = channel.epgChannelId?.let { nowNext[it] },
                                    onClick = { onPlay(channel, list.categoryId) },
                                    onLongClick = toggleFavorite,
                                    modifier = Modifier
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                vm.lastFocusedChannelId = channel.id
                                                vm.focusInChannels = true
                                            }
                                        }
                                        .rememberedFocus(channelMemory, channel.id)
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
        ToastHost(toast)
    }
}

@Composable
private fun ChannelRow(
    channel: Channel,
    isFavorite: Boolean,
    nowNext: NowNext?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JbosListRow(onClick = onClick, onLongClick = onLongClick, modifier = modifier.onMenuKey(onLongClick)) {
        Text(
            channel.number?.toString() ?: "",
            style = MaterialTheme.typography.labelMedium,
            color = LocalContentColor.current.copy(alpha = 0.6f),
            modifier = Modifier.width(40.dp),
            maxLines = 1,
        )
        Box(
            Modifier
                .size(width = 64.dp, height = 40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(JbosColors.SurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (channel.logoUrl != null) {
                AsyncImage(
                    model = channel.logoUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val now = nowNext?.now
            if (now != null) {
                val dim = LocalContentColor.current.copy(alpha = 0.7f)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        now.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    nowNext?.next?.let {
                        Text(
                            "  ·  ${Format.time(it.startMs)} ${it.title}",
                            style = MaterialTheme.typography.bodySmall,
                            color = dim.copy(alpha = 0.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // How far through the current programme we are.
                Box(Modifier.padding(top = 4.dp).width(160.dp).height(3.dp).background(dim.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(now.progressAt(System.currentTimeMillis())).fillMaxHeight().background(JbosColors.Accent))
                }
            }
        }
        if (isFavorite) Text("★", style = MaterialTheme.typography.titleSmall, color = JbosColors.Accent)
    }
}
