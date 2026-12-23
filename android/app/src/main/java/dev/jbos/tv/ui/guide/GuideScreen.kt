package dev.jbos.tv.ui.guide

import dev.jbos.tv.ui.components.shownFocused
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.tv.ui.common.programmeWhen
import dev.jbos.tv.ui.common.rememberProgrammeReminders
import dev.jbos.tv.ui.components.LightSurface
import dev.jbos.tv.ui.common.GuideRowsSkeleton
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.MOVE_HINT
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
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
import androidx.tv.material3.Text
import dev.jbos.data.repo.GuideState
import dev.jbos.domain.Channel
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.undoKey
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.domain.Category
import androidx.compose.foundation.layout.size
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import dev.jbos.tv.ui.theme.JbosFocus
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.rememberMinuteClock
import dev.jbos.tv.ui.components.withoutOverlaps
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.LiveBadge
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.components.focusProgress
import dev.jbos.tv.ui.components.jbosFocus
import dev.jbos.tv.ui.player.LivePreviewVideo
import dev.jbos.tv.ui.player.PreviewWhenSettled
import dev.jbos.tv.ui.player.rememberSleepStop
import dev.jbos.tv.ui.player.rememberLivePreview
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon

private val NameWidth = 200.dp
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
    /** OK on a past programme of a catch-up channel (TODO 1). */
    onPlayCatchup: (Channel, EpgProgramme) -> Unit = { _, _ -> },
    /** Opens search for channels and programmes. */
    onSearch: () -> Unit = {},
) {
    val vm = jbosViewModel { GuideViewModel(catalogRepository, epgRepository, libraryRepository, settingsStore) }
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val failedIds by vm.failedIds.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    val reminders = rememberProgrammeReminders { toast.show(it) }
    val scope = rememberCoroutineScope()
    /** Hold OK on a channel: the menu, with how to add or remove it (the row may disappear), and the favourite being moved. */
    data class MenuFor(
        val channel: Channel,
        val inFavourites: Boolean,
        val toggleFavorite: () -> Unit,
        /** Inside one of the user's lists: its id, and how to take the channel out of it. */
        val listId: Long?,
        /** The programme under the cursor, when it hasn't started: a reminder can be set for it. */
        val upcoming: EpgProgramme? = null,
        val removeFromList: () -> Unit,
    )
    var channelMenu by remember { mutableStateOf<MenuFor?>(null) }
    var listPickerFor by remember { mutableStateOf<Pair<Channel, Set<Long>>?>(null) }
    val channelLists by vm.channelLists.collectAsStateWithLifecycle()
    var guideDataFor by remember { mutableStateOf<Channel?>(null) }
    val container = LocalAppContainer.current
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
    val previewsOn by vm.livePreviews.collectAsStateWithLifecycle()
    // The now line, the programme on now and its progress keep up while the guide stays open.
    val now by rememberMinuteClock()
    LaunchedEffect(now) { vm.onClock(now) }

    // A muted preview of the focused channel, once focus rests on it.
    val preview = rememberLivePreview()
    var previewUrl by remember { mutableStateOf<String?>(null) }
    val previewChannel = focusedChannel?.takeIf { vm.focusInGrid }
    LaunchedEffect(previewChannel?.id, previewsOn) {
        previewUrl = if (previewChannel != null && previewsOn) runCatching { vm.streamUrl(previewChannel) }.getOrNull() else null
    }
    PreviewWhenSettled(preview, previewUrl, enabled = previewsOn, stopOn = rememberSleepStop())
    val play: (Channel, String) -> Unit = { channel, categoryId ->
        // The preview already playing this channel goes full screen as it is (TODO 38);
        // any other preview stops first, freeing the provider connection.
        val url = previewUrl.takeIf { channel.id == previewChannel?.id }
        preview.handOver(url)?.let { container.previewHandoff.put(channel.id, it) }
        previewUrl = null
        onPlay(channel, categoryId)
    }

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

    Box(Modifier.fillMaxSize().undoKey(toast)) {
    Row(Modifier.fillMaxSize().padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal)) {
        LazyColumn(
            state = categoryListState,
            modifier = Modifier.width(200.dp).fillMaxHeight().restoreFocus(categoryMemory) { categoryEntry.orDefault() },
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Search channels and programmes, as Movies and Series can, without going back to the rail.
            item(key = "search") {
                ListItem(onClick = onSearch, modifier = Modifier.padding(bottom = 8.dp)) {
                    Icon(JbosIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Search", style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            itemsIndexed(cats.orEmpty(), key = { _, c -> c.id }) { _, category ->
                val isSelected = category.id == selectedId
                ListItem(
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
                    Text(category.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Spacer(Modifier.width(16.dp))

        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 16.dp)) {
            val list = channelList
            val currentPage = page?.takeIf { list != null && it.categoryId == list.categoryId }

            // Details of the highlighted programme.
            run {
                InfoPanel(
                    channel = previewChannel,
                    failed = previewChannel?.id?.let { it in failedIds } == true,
                    previewsOn = previewsOn,
                    video = { LivePreviewVideo(preview) },
                    programme = focusedChannel?.epgChannelId?.let { id -> vm.programmeAtCursor(currentPage?.programmes?.get(id), focusedChannel?.let(vm::archiveFrom)) },
                    catchup = focusedChannel?.let(vm::archiveFrom) != null,
                    now = now,
                    category = categories?.firstOrNull { it.id == selectedId }?.name,
                    channelCount = channelList?.takeIf { it.categoryId == selectedId }?.channels?.size,
                    status = when {
                        guideState is GuideState.Updating -> if (noGuide) "Downloading the TV guide…" else "Updating the guide…"
                        guideState is GuideState.Failed -> if (noGuide) "Couldn't download the TV guide. Try again from Settings." else "The last guide update failed"
                        noGuide -> "No TV guide yet. It downloads after each sync, or from Settings."
                        else -> null
                    },
                )
            }
            TimeRuler(windowStart, now)

            when {
                list == null || list.categoryId != selectedId -> GuideRowsSkeleton(NameWidth, RowHeight)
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
                            val archive = vm.archiveFrom(channel)
                            val listId = Category.channelListOf(list.categoryId)
                            // The row is about to disappear: move focus off it first, or
                            // nothing would be focused and the remote would stop working.
                            val leaveRow = {
                                when {
                                    index < list.channels.lastIndex -> focusManager.moveFocus(FocusDirection.Down)
                                    index > 0 -> focusManager.moveFocus(FocusDirection.Up)
                                    else -> categoryEntry.tryFocus()
                                }
                            }
                            val removeFavorite = {
                                if (list.categoryId == Category.FAVORITES_ID) leaveRow()
                                val added = vm.toggleFavorite(channel)
                                toast.show(if (added) "★ Added ${channel.name} to Favourites" else "Removed ${channel.name} from Favourites", undo = if (added) null else vm::undoFavoriteRemoval)
                            }
                            // Holding OK (or ☰) opens the channel menu: Favourites, Move (in Favourites), Guide data….
                            val toggleFavorite: () -> Unit = {
                                channelMenu = MenuFor(channel, list.categoryId == Category.FAVORITES_ID, removeFavorite, listId) {
                                    leaveRow()
                                    if (listId != null) vm.setInList(listId, channel, false)
                                    toast.show("Removed ${channel.name} from ${categories?.firstOrNull { it.id == list.categoryId }?.name ?: "the list"}")
                                }.copy(upcoming = remindable(vm.programmeAtCursor(programmes, archive), programmes))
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
                                highlighted = if (focused) vm.programmeAtCursor(programmes, archive) else null,
                                remindedStarts = reminders.startsOn(channel.id),
                                catchup = archive != null,
                                now = now,
                                onClick = {
                                    // A programme that has finished, on a catch-up channel, plays from its start.
                                    val past = archive?.let { from ->
                                        vm.programmeAtCursor(programmes, from)
                                            ?.takeIf { it.stopMs <= System.currentTimeMillis() && it.startMs >= from }
                                    }
                                    if (past != null) {
                                        preview.stop()
                                        previewUrl = null
                                        onPlayCatchup(channel, past)
                                    } else {
                                        play(channel, list.categoryId)
                                    }
                                },
                                modifier = Modifier
                                    .onFocusChanged {
                                        focused = it.isFocused
                                        if (it.isFocused) {
                                            vm.onRowFocused(archive)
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
                                                Key.DirectionUp -> { if (down) vm.moveFavorite(channel, -1, list.channels, list.categoryId); true }
                                                Key.DirectionDown -> { if (down) vm.moveFavorite(channel, +1, list.channels, list.categoryId); true }
                                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> {
                                                    if (!down) { movingId = null; toast.show("Placed ${channel.name}") }
                                                    true
                                                }
                                                else -> true
                                            }
                                        }
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionRight -> { vm.moveRight(programmes, archive); true }
                                            Key.DirectionLeft -> vm.moveLeft(programmes, archive)
                                            // Page the guide 2 hours at a time; Play/Pause comes back to now.
                                            Key.MediaFastForward -> { vm.pageAhead(archive); true }
                                            Key.MediaRewind -> { vm.pageBack(archive); true }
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
    channelMenu?.let { menu ->
        val channel = menu.channel
        val upcoming = menu.upcoming?.let { ProgrammeHit(it, channel) }
        val isFavourite = channel.id in favoriteIds
        ChannelMenu(
            name = channel.name,
            actions = listOfNotNull(
                upcoming?.let { hit ->
                    ChannelMenuAction(if (reminders.isSet(hit)) "Cancel reminder" else "🔔 Remind me: ${hit.programme.title}, ${programmeWhen(hit.programme)}") {
                        channelMenu = null
                        reminders.toggle(hit)
                    }
                },
                ChannelMenuAction(if (isFavourite) "Remove from Favourites" else "★ Add to Favourites") {
                    channelMenu = null
                    // After the dialog has gone, so focus moves within the guide.
                    scope.launch { delay(150); menu.toggleFavorite() }
                },
                ChannelMenuAction("↕  Move") {
                    channelMenu = null
                    movingId = channel.id
                    toast.show(MOVE_HINT)
                }.takeIf { menu.inFavourites || menu.listId != null },
                ChannelMenuAction("Remove from this list") {
                    channelMenu = null
                    scope.launch { delay(150); menu.removeFromList() }
                }.takeIf { menu.listId != null },
                ChannelMenuAction("Add to list…") {
                    channelMenu = null
                    scope.launch { listPickerFor = channel to vm.listsContaining(channel) }
                },
                ChannelMenuAction("Guide data…") {
                    channelMenu = null
                    guideDataFor = channel
                },
            ),
            onDismiss = { channelMenu = null },
        )
    }
    listPickerFor?.let { (channel, inLists) ->
        ListPickerDialog(
            channelName = channel.name,
            lists = channelLists,
            inLists = inLists,
            onToggle = { list, add ->
                listPickerFor = null
                vm.setInList(list.id, channel, add)
                toast.show(if (add) "Added ${channel.name} to ${list.name}" else "Removed ${channel.name} from ${list.name}")
            },
            onCreate = { name ->
                listPickerFor = null
                vm.createListWith(name, channel)
                toast.show("Made the list $name, with ${channel.name}")
            },
            onDismiss = { listPickerFor = null },
        )
    }
    guideDataFor?.let { channel ->
        GuideDataDialog(
            channel = channel,
            epg = container.epgRepository,
            scope = container.appScope,
            onDone = { message ->
                guideDataFor = null
                toast.show(message)
            },
            onDismiss = { guideDataFor = null },
        )
    }
}

/** The focused channel: a muted preview, and the programme under the cursor. */
@Composable
private fun InfoPanel(
    channel: Channel?,
    failed: Boolean,
    previewsOn: Boolean,
    video: @Composable () -> Unit,
    programme: EpgProgramme?,
    status: String?,
    /** The channel has catch-up: a finished programme can be played (TODO 1). */
    catchup: Boolean = false,
    now: Long = System.currentTimeMillis(),
    /** The selected category, and how many channels it has: shown while choosing one. */
    category: String? = null,
    channelCount: Int? = null,
) {
    Row(Modifier.fillMaxWidth().height(112.dp).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (channel == null) {
            Column(Modifier.weight(1f)) {
                Text(category ?: "Live TV", style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    status ?: listOfNotNull(
                        channelCount?.let { if (it == 1) "1 channel" else "%,d channels".format(it) },
                        "Select plays a channel; hold OK (or press ☰) for reminders, Favourites and lists.",
                    ).joinToString("  ·  "),
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            return@Row
        }
        Box(
            Modifier.size(width = PreviewWidth, height = 102.dp).clip(JbosShapes.Panel).background(JbosPalette.PanelHigh),
            contentAlignment = Alignment.Center,
        ) {
            ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 84.dp, height = 52.dp))
            if (previewsOn && !failed) video()
            LiveBadge(Modifier.align(Alignment.TopStart).padding(6.dp))
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                programme?.title ?: channel.name,
                style = JbosType.Headline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    channel.name.takeIf { programme != null },
                    programme?.let { p -> (Format.relativeDay(p.startMs)?.let { "$it " }.orEmpty()) + Format.timeRange(p.startMs, p.stopMs) },
                    status ?: "No programme information".takeIf { programme == null },
                    "OK plays it from the start".takeIf { catchup && programme != null && programme.stopMs <= now },
                ).joinToString("  ·  "),
                style = JbosType.Meta,
                color = JbosPalette.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (programme != null && now in programme.startMs until programme.stopMs) {
                ProgressLine(
                    (now - programme.startMs).toFloat() / (programme.stopMs - programme.startMs),
                    Modifier.padding(top = 6.dp).width(220.dp),
                    color = JbosPalette.Live,
                )
            }
            programme?.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** 16:9 beside the panel's height. */
private val PreviewWidth = 182.dp

@Composable
private fun TimeRuler(windowStartMs: Long, now: Long) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        // Over the channel names: the keys that move the guide in time.
        Text(
            "◀◀ ▶▶ 2 hours  ·  ▶ now",
            style = JbosType.Meta,
            color = JbosPalette.Tertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(NameWidth + 8.dp).padding(start = 10.dp),
        )
        BoxWithConstraints(Modifier.weight(1f)) {
            val slots = (GuideViewModel.WINDOW_MS / GuideViewModel.SLOT_MS).toInt()
            var afterDay = false
            for (i in 0 until slots) {
                val at = windowStartMs + i * GuideViewModel.SLOT_MS
                // The day goes on the first label, and on midnight, when it isn't today: "Tomorrow 20:00".
                val day = if (i == 0 || Format.time(at) == "00:00") Format.relativeDay(at) else null
                // A label with a day is wider than its slot: the next label would run into it.
                if (afterDay && day == null) { afterDay = false; continue }
                afterDay = day != null
                Text(
                    if (day != null) "$day ${Format.time(at)}" else Format.time(at),
                    style = JbosType.Meta,
                    color = JbosPalette.Secondary,
                    modifier = Modifier.offset(x = maxWidth * i / slots).padding(start = 6.dp),
                )
            }
            NowMarker(windowStartMs, now, Modifier.height(18.dp))
        }
    }
}

/** A thin red line at the current time, when it is inside the window. */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.NowMarker(windowStartMs: Long, now: Long, modifier: Modifier) {
    val fraction = (now - windowStartMs).toFloat() / GuideViewModel.WINDOW_MS
    if (fraction in 0f..1f) {
        Box(modifier.offset(x = maxWidth * fraction).width(2.dp).background(JbosPalette.Live))
    }
}

/**
 * One channel: a channel cell that turns white when focused, then its programmes on the time
 * axis. The programme under the time cursor is highlighted in the focused row.
 */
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
    /** The channel keeps past programmes to play (TODO 1): they get a ↺ mark. */
    catchup: Boolean = false,
    /** Programmes with a reminder set (their start times): they get a bell. */
    remindedStarts: Set<Long> = emptySet(),
    now: Long = System.currentTimeMillis(),
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    LightSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().height(RowHeight).zIndex(if (focused) 1f else 0f),
        shape = JbosShapes.Row,
        containerColor = Color.Transparent,
        contentColor = JbosPalette.Text,
        focusedContainerColor = Color.Transparent,
        focusedContentColor = JbosPalette.Text,
    ) {
        Row(
            Modifier.fillMaxSize().alpha(if (notWorking) 0.45f else 1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val onCell = if (focused) JbosPalette.OnFocus else JbosPalette.Text
            Row(
                Modifier
                    .width(NameWidth)
                    .fillMaxHeight()
                    .jbosFocus(JbosFocus.Row, p)
                    .clip(JbosShapes.Row)
                    .background(if (focused || moving) JbosPalette.Focus else JbosPalette.GlassFill)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Number, logo (when there is one) and name, each once.
                Text(
                    channel.number?.toString().orEmpty(),
                    style = JbosType.Meta,
                    color = if (focused || moving) JbosPalette.OnFocus.copy(alpha = 0.6f) else JbosPalette.Tertiary,
                    maxLines = 1,
                    modifier = Modifier.widthIn(min = 30.dp).padding(end = 6.dp),
                )
                if (channel.logoUrl != null) {
                    ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 48.dp, height = 30.dp), placeholder = false)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    channel.name,
                    style = JbosType.BodyStrong,
                    color = if (focused || moving) JbosPalette.OnFocus else onCell,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (notWorking) Text("✕ ", style = JbosType.Meta, color = JbosPalette.Error)
                if (moving) Text("↕ ", style = JbosType.BodyStrong, color = JbosPalette.OnFocus)
                if (isFavorite) Icon(
                    JbosIcons.Star,
                    contentDescription = "Favourite",
                    tint = if (focused || moving) JbosPalette.OnFocus else JbosPalette.Secondary,
                    modifier = Modifier.size(14.dp),
                )
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val windowEnd = windowStartMs + GuideViewModel.WINDOW_MS
                val visible = programmes.orEmpty().filter { it.stopMs > windowStartMs && it.startMs < windowEnd }
                if (visible.isEmpty() && !(loading && !channel.epgChannelId.isNullOrBlank())) {
                    // Nothing to show: a striped panel, so the gap reads as "no data", not as a gap.
                    Box(
                        Modifier.fillMaxSize().padding(end = 3.dp).clip(JbosShapes.Row).noDataStripes().padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            if (channel.epgChannelId.isNullOrBlank()) "No guide information" else "No listings for this time",
                            style = JbosType.Meta,
                            color = JbosPalette.Tertiary,
                        )
                    }
                }
                for (spot in withoutOverlaps(visible, { it.startMs }, { it.stopMs })) {
                    val prog = spot.item
                    val start = maxOf(spot.startMs, windowStartMs)
                    val end = minOf(spot.stopMs, windowEnd)
                    val x = maxWidth * ((start - windowStartMs).toFloat() / GuideViewModel.WINDOW_MS)
                    val w = maxWidth * ((end - start).toFloat() / GuideViewModel.WINDOW_MS)
                    val isHighlighted = highlighted != null && prog.startMs == highlighted.startMs
                    val isNow = now in prog.startMs until prog.stopMs
                    Box(
                        Modifier
                            .offset(x = x)
                            .width(w)
                            .fillMaxHeight()
                            .padding(end = 3.dp)
                            .clip(JbosShapes.Row)
                            .background(
                                when {
                                    isHighlighted -> Color.White.copy(alpha = 0.28f)
                                    isNow -> Color.White.copy(alpha = 0.12f)
                                    else -> JbosPalette.GlassFill.copy(alpha = 0.06f)
                                },
                            )
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (prog.startMs in remindedStarts) {
                                Icon(JbosIcons.Bell, contentDescription = "Reminder set", tint = JbosPalette.Accent, modifier = Modifier.padding(end = 6.dp).size(16.dp))
                            }
                            Text(
                                if (catchup && prog.stopMs <= now) "↺ " + prog.title else prog.title,
                                style = if (isNow || isHighlighted) JbosType.BodyStrong else JbosType.Body,
                                color = if (isNow || isHighlighted) JbosPalette.Text else JbosPalette.Secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                NowMarker(windowStartMs, now, Modifier.fillMaxHeight())
            }
        }
    }
}

/** Faint diagonal stripes over a dim panel: where the guide has nothing for a channel. */
private fun Modifier.noDataStripes(): Modifier = drawBehind {
    drawRect(Color.White.copy(alpha = 0.03f))
    val gap = 14.dp.toPx()
    val stroke = 4.dp.toPx()
    val stripe = Color.White.copy(alpha = 0.035f)
    var x = -size.height
    while (x < size.width) {
        drawLine(stripe, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = stroke)
        x += gap
    }
}

/**
 * What "Remind me" in the channel menu is for: the programme under the cursor when it hasn't
 * started, else the channel's next programme, so it's there without moving to it first.
 */
internal fun remindable(atCursor: EpgProgramme?, programmes: List<EpgProgramme>?, now: Long = System.currentTimeMillis()): EpgProgramme? =
    atCursor?.takeIf { it.startMs > now }
        ?: programmes?.filter { it.startMs > now }?.minByOrNull { it.startMs }
