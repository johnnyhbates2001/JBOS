package dev.jbos.tv.ui.guide

import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.jbos.tv.ui.common.FavouriteMenu
import dev.jbos.tv.ui.common.MOVE_HINT
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.jbos.data.repo.GuideState
import dev.jbos.domain.Channel
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.domain.Category
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.JbosListRow
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.theme.JbosColors

private val NameWidth = 236.dp
private val RowHeight = 56.dp

/**
 * TV guide: categories on the left, a channel × time grid on the right.
 *
 * Each channel is one focusable row. Up/Down changes channel, Left/Right steps through that
 * channel's programmes (sliding the time window), Left from what's on now goes back to the
 * categories. Select plays the channel.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GuideScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    onPlay: (Channel, String) -> Unit,
) {
    val vm = jbosViewModel { GuideViewModel(catalogRepository, epgRepository, libraryRepository) }
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val failedIds by vm.failedIds.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()
    /** Hold OK in Favourites: the menu (with how to remove the row), and the favourite being moved. */
    var favouriteMenu by remember { mutableStateOf<Pair<Channel, () -> Unit>?>(null) }
    var movingId by remember { mutableStateOf<Long?>(null) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val channelList by vm.channels.collectAsStateWithLifecycle()
    val page by vm.page.collectAsStateWithLifecycle()
    val windowStart by vm.windowStartMs.collectAsStateWithLifecycle()
    val guideState by vm.guideState.collectAsStateWithLifecycle()
    val updatedAt by vm.updatedAt.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    val categoryEntry = rememberEntryFocus()
    val firstRowEntry = rememberEntryFocus()
    val restoreEntry = rememberEntryFocus()
    val categoryMemory = rememberFocusMemory()
    // Right from a category: the grid starts lower than the category list, so a geometric search
    // would pick the tab bar. Point it at the row to enter instead.
    val gridEntry = rememberEntryFocus()
    var focusedChannel by remember { mutableStateOf<Channel?>(null) }

    val cats = categories
    when {
        cats == null -> return LoadingState()
        cats.isEmpty() -> return MessageState(title = "No live channels", message = "Try syncing again from Settings.")
    }
    // Without guide data the channels are still listed (this is the only channel list), with the
    // guide's state in the info panel.
    val noGuide = updatedAt == null && guideState !is GuideState.Ready

    val canEnterGrid = channelList.let { it != null && it.categoryId == selectedId && it.channels.isNotEmpty() }
    val categoryListState = rememberLazyListState()
    val rowListState = rememberSaveable(selectedId, saver = LazyListState.Saver) { LazyListState() }
    val rowMemory = rememberFocusMemory(selectedId)

    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp)) {
        LazyColumn(
            state = categoryListState,
            modifier = Modifier.width(240.dp).fillMaxHeight().restoreFocus(categoryMemory) { categoryEntry.orDefault() },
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
                                vm.focusInGrid = false
                            }
                        }
                        .focusProperties { right = if (canEnterGrid) gridEntry.orDefault() else FocusRequester.Cancel }
                        .rememberedFocus(categoryMemory, category.id)
                        .entryFocus(categoryEntry, active = isSelected)
                        .entryFocus(entry, active = isSelected && !vm.focusInGrid),
                ) {
                    Text(category.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Spacer(Modifier.width(20.dp))

        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 16.dp)) {
            val list = channelList
            val currentPage = page?.takeIf { list != null && it.categoryId == list.categoryId }

            // Details of the highlighted programme.
            run {
                InfoPanel(
                    channel = focusedChannel?.takeIf { vm.focusInGrid },
                    programme = focusedChannel?.epgChannelId?.let { id -> vm.programmeAtCursor(currentPage?.programmes?.get(id)) },
                    status = when {
                        guideState is GuideState.Updating -> if (noGuide) "Downloading the TV guide…" else "Updating the guide…"
                        guideState is GuideState.Failed -> if (noGuide) "Couldn't download the TV guide. Try again from Settings." else "The last guide update failed"
                        noGuide -> "No TV guide yet. It downloads after each sync, or from Settings."
                        else -> null
                    },
                )
            }
            TimeRuler(windowStart)

            when {
                list == null || list.categoryId != selectedId -> LoadingState()
                list.channels.isEmpty() -> MessageState(title = "No channels in this category", message = null)
                else -> {
                    // Keep a favourite that is being moved on screen.
                    LaunchedEffect(list, movingId) {
                        val index = list.channels.indexOfFirst { it.id == movingId }
                        if (index < 0) return@LaunchedEffect
                        val visible = rowListState.layoutInfo.visibleItemsInfo
                        if (visible.none { it.index == index } || index == visible.first().index || index == visible.last().index) {
                            rowListState.animateScrollToItem((index - 2).coerceAtLeast(0))
                        }
                    }
                    LaunchedEffect(restoreFocus, restoreKey, list) {
                        if (!restoreFocus) return@LaunchedEffect
                        var restored = false
                        val index = list.channels.indexOfFirst { it.id == vm.lastFocusedChannelId }
                        if (index >= 0) {
                            val visible = rowListState.layoutInfo.visibleItemsInfo.any { it.index == index }
                            if (!visible) rowListState.scrollToItem(index)
                            repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                        }
                        if (!restored) restored = categoryEntry.tryFocus()
                        if (restored) onFocusRestored()
                    }
                    val enterAt = list.channels.indexOfFirst { it.id == vm.lastFocusedChannelId }
                        .takeIf { it >= 0 && rowListState.layoutInfo.visibleItemsInfo.any { v -> v.index == it } } ?: rowListState.firstVisibleItemIndex
                    LazyColumn(
                        state = rowListState,
                        modifier = Modifier.fillMaxSize().restoreFocus(rowMemory) { firstRowEntry.orDefault() },
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(list.channels, key = { _, c -> c.id }) { index, channel ->
                            val programmes = channel.epgChannelId?.let { currentPage?.programmes?.get(it) }
                            var focused by remember { mutableStateOf(false) }
                            val removeFavorite = {
                                if (list.categoryId == Category.FAVORITES_ID) {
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
                            // In Favourites, holding OK offers Move or Remove; elsewhere it adds or removes.
                            val toggleFavorite: () -> Unit = {
                                if (list.categoryId == Category.FAVORITES_ID) favouriteMenu = channel to removeFavorite else removeFavorite()
                            }
                            val moving = movingId == channel.id
                            GuideRow(
                                channel = channel,
                                isFavorite = channel.id in favoriteIds,
                                notWorking = channel.id in failedIds,
                                moving = moving,
                                onLongClick = toggleFavorite,
                                programmes = programmes,
                                loading = currentPage == null,
                                windowStartMs = windowStart,
                                highlighted = if (focused) vm.programmeAtCursor(programmes) else null,
                                onClick = { onPlay(channel, list.categoryId) },
                                modifier = Modifier
                                    .onFocusChanged {
                                        focused = it.isFocused
                                        if (it.isFocused) {
                                            focusedChannel = channel
                                            vm.lastFocusedChannelId = channel.id
                                            vm.focusInGrid = true
                                        }
                                    }
                                    .onPreviewKeyEvent { event ->
                                        if (moving) {
                                            // Moving a favourite: Up/Down move it, OK or Back places it.
                                            val down = event.type == KeyEventType.KeyDown
                                            return@onPreviewKeyEvent when (event.key) {
                                                Key.DirectionUp -> { if (down) vm.moveFavorite(channel, -1, list.channels); true }
                                                Key.DirectionDown -> { if (down) vm.moveFavorite(channel, +1, list.channels); true }
                                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> {
                                                    if (!down) { movingId = null; toast.show("Placed ${channel.name}") }
                                                    true
                                                }
                                                else -> true
                                            }
                                        }
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionRight -> { vm.moveRight(programmes); true }
                                            Key.DirectionLeft -> vm.moveLeft(programmes)
                                            // Page the guide 2 hours at a time; Play/Pause comes back to now.
                                            Key.MediaFastForward -> { vm.pageAhead(); true }
                                            Key.MediaRewind -> { vm.pageBack(); true }
                                            Key.MediaPlayPause, Key.MediaPlay -> { vm.resetToNow(); true }
                                            else -> false
                                        }
                                    }
                                    .onMenuKey(toggleFavorite)
                                    .rememberedFocus(rowMemory, channel.id)
                                    .entryFocus(firstRowEntry, active = index == 0)
                                    .entryFocus(gridEntry, active = index == enterAt)
                                    .entryFocus(entry, active = vm.focusInGrid && channel.id == vm.lastFocusedChannelId)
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
    favouriteMenu?.let { (channel, remove) ->
        FavouriteMenu(
            name = channel.name,
            onMove = {
                favouriteMenu = null
                movingId = channel.id
                toast.show(MOVE_HINT)
            },
            onRemove = {
                favouriteMenu = null
                // After the dialog has gone, so focus moves within the guide.
                scope.launch { delay(150); remove() }
            },
            onDismiss = { favouriteMenu = null },
        )
    }
}

@Composable
private fun InfoPanel(channel: Channel?, programme: EpgProgramme?, status: String?) {
    val dim = LocalContentColor.current.copy(alpha = 0.7f)
    Column(Modifier.fillMaxWidth().height(96.dp).padding(bottom = 8.dp)) {
        if (channel == null) {
            Text("TV guide", style = MaterialTheme.typography.titleLarge)
            Text(status ?: "Pick a channel to see what's on. Select plays it; hold Select (or press ☰) to add it to Favourites.", style = MaterialTheme.typography.bodySmall, color = dim)
            return@Column
        }
        Text(
            programme?.title ?: channel.name,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(channel.name, programme?.let { Format.timeRange(it.startMs, it.stopMs) }, status).joinToString("  ·  "),
            style = MaterialTheme.typography.labelMedium,
            color = dim,
            maxLines = 1,
        )
        programme?.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TimeRuler(windowStartMs: Long) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Spacer(Modifier.width(NameWidth))
        BoxWithConstraints(Modifier.weight(1f)) {
            val slots = (GuideViewModel.WINDOW_MS / GuideViewModel.SLOT_MS).toInt()
            for (i in 0 until slots) {
                val at = windowStartMs + i * GuideViewModel.SLOT_MS
                // The day goes on the first label, and on midnight, when it isn't today: "Tomorrow 20:00".
                val day = if (i == 0 || Format.time(at) == "00:00") Format.relativeDay(at) else null
                Text(
                    if (day != null) "$day ${Format.time(at)}" else Format.time(at),
                    style = MaterialTheme.typography.labelMedium,
                    color = JbosColors.Muted,
                    modifier = Modifier.offset(x = maxWidth * i / slots).padding(start = 6.dp),
                )
            }
            NowMarker(windowStartMs, Modifier.height(18.dp))
        }
    }
}

/** A thin line at the current time, when it is inside the window. */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.NowMarker(windowStartMs: Long, modifier: Modifier) {
    val fraction = (System.currentTimeMillis() - windowStartMs).toFloat() / GuideViewModel.WINDOW_MS
    if (fraction in 0f..1f) {
        Box(modifier.offset(x = maxWidth * fraction).width(2.dp).background(JbosColors.Accent))
    }
}

@Composable
private fun GuideRow(
    channel: Channel,
    isFavorite: Boolean,
    /** Failed to play recently: drawn faded, with a note. */
    notWorking: Boolean = false,
    /** Being moved within Favourites. */
    moving: Boolean = false,
    onLongClick: () -> Unit,
    programmes: List<EpgProgramme>?,
    loading: Boolean,
    windowStartMs: Long,
    highlighted: EpgProgramme?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(RowHeight),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = JbosColors.Muted,
            focusedContainerColor = JbosColors.SurfaceHigh,
            focusedContentColor = JbosColors.OnBackground,
        ),
    ) {
        Row(Modifier.fillMaxSize().alpha(if (notWorking) 0.45f else 1f), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(NameWidth).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(width = 44.dp, height = 28.dp).clip(RoundedCornerShape(4.dp)).background(JbosColors.SurfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    channel.logoUrl?.let {
                        AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (notWorking) Text("✕ ", style = MaterialTheme.typography.labelMedium, color = JbosColors.Error)
                if (moving) Text("↕ ", style = MaterialTheme.typography.titleSmall, color = JbosColors.Accent)
                if (isFavorite) Text("★", style = MaterialTheme.typography.labelMedium, color = JbosColors.Accent)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp)) {
                val windowEnd = windowStartMs + GuideViewModel.WINDOW_MS
                val visible = programmes.orEmpty().filter { it.stopMs > windowStartMs && it.startMs < windowEnd }
                if (visible.isEmpty()) {
                    Text(
                        when {
                            channel.epgChannelId.isNullOrBlank() -> "No guide information"
                            loading -> ""
                            else -> "No listings for this time"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.5f),
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp),
                    )
                }
                for (p in visible) {
                    val start = maxOf(p.startMs, windowStartMs)
                    val end = minOf(p.stopMs, windowEnd)
                    val x = maxWidth * ((start - windowStartMs).toFloat() / GuideViewModel.WINDOW_MS)
                    val w = maxWidth * ((end - start).toFloat() / GuideViewModel.WINDOW_MS)
                    val isHighlighted = highlighted != null && p.startMs == highlighted.startMs
                    Box(
                        Modifier
                            .offset(x = x)
                            .width(w)
                            .fillMaxHeight()
                            .padding(end = 2.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isHighlighted) JbosColors.Focused else JbosColors.Surface),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            p.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isHighlighted) JbosColors.OnFocused else LocalContentColor.current,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                }
                NowMarker(windowStartMs, Modifier.fillMaxHeight())
            }
        }
    }
}
