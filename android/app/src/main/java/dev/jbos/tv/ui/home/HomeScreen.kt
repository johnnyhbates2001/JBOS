package dev.jbos.tv.ui.home

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import dev.jbos.domain.rules.DisplayTitle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.ContinueItem
import dev.jbos.domain.Movie
import dev.jbos.domain.NowNext
import dev.jbos.tv.ui.common.Isolated
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.ProgrammeCard
import dev.jbos.tv.ui.common.rememberProgrammeReminders
import dev.jbos.domain.Series
import dev.jbos.domain.rules.HomeRow
import dev.jbos.domain.rules.HomeSlot
import androidx.compose.runtime.key
import dev.jbos.tv.ui.components.NewEpisodesBadge
import dev.jbos.tv.ui.common.programmeLater
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.undoKey
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.components.AppTile
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.SeeAllCard
import dev.jbos.tv.ui.guide.ChannelMenu
import dev.jbos.tv.ui.guide.ChannelMenuAction
import dev.jbos.domain.ContentType
import dev.jbos.domain.Category
import dev.jbos.domain.rules.Genre
import dev.jbos.domain.PosterItem
import dev.jbos.tv.ui.components.rememberMinuteClock
import dev.jbos.tv.ui.components.ChannelTile
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.JbosRow
import dev.jbos.tv.ui.components.LandscapeCard
import dev.jbos.tv.ui.components.LivePreviewTile
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.LivePreviewVideo
import dev.jbos.tv.ui.player.PreviewWhenSettled
import dev.jbos.tv.ui.player.rememberSleepStop
import dev.jbos.tv.ui.player.rememberLivePreview
import dev.jbos.tv.ui.shell.LocalBackdrop
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Columns don't scroll to the focused child: Home scrolls whole rows to the top itself. */
@OptIn(ExperimentalFoundationApi::class)
private object NoBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * Home: a rotating banner, Continue watching, Live now (the last channel as a small preview, then
 * favourite channels), Recent channels, recently added movies and TV shows, and the apps row.
 * Rows without data are left out.
 *
 * Focus: initial focus is the first Continue watching card, else the banner's Play. Up/Down move
 * between rows and the focused row scrolls to the top; each row remembers its card. Returning from
 * the player or details puts focus back on the item you left. ▶ anywhere resumes the first
 * Continue watching item; holding OK (or ☰) on a Continue watching or recent item removes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    beforeLeave: () -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Long) -> Unit,
    /** "See all" at the end of a category's row: that category in Movies or Series. */
    onOpenCategory: (ContentType, String) -> Unit = { _, _ -> },
) {
    val vm = jbosViewModel {
        HomeViewModel(catalogRepository, libraryRepository, epgRepository, accountRepository, networkMonitor.online, settingsStore, InstalledApps(app), traktRepository.takeIf { it.available }, traktImport.takeIf { traktRepository.available }, traktRecommendations.takeIf { traktRepository.available }, titleExtras, pendingRemovals)
    }
    val loaded by vm.continueWatching.collectAsStateWithLifecycle()
    val heroSlides by vm.heroSlides.collectAsStateWithLifecycle()
    val heroArt by vm.heroArt.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val favourites by vm.favouriteChannels.collectAsStateWithLifecycle()
    val recentChannels by vm.recentChannels.collectAsStateWithLifecycle()
    val comingUp by vm.comingUp.collectAsStateWithLifecycle()
    val failed by vm.failedChannelIds.collectAsStateWithLifecycle()
    val nowNext by vm.nowNext.collectAsStateWithLifecycle()
    val recentMovies by vm.recentMovies.collectAsStateWithLifecycle()
    val recentSeries by vm.recentSeries.collectAsStateWithLifecycle()
    val recentSeeAll by vm.recentSeeAll.collectAsStateWithLifecycle()
    val forYouMovies by vm.forYouMovies.collectAsStateWithLifecycle()
    val forYouSeries by vm.forYouSeries.collectAsStateWithLifecycle()
    val newEpisodes by vm.newEpisodes.collectAsStateWithLifecycle()
    val layout by vm.layout.collectAsStateWithLifecycle()
    val pinnedRows by vm.pinnedRows.collectAsStateWithLifecycle()
    val apps by vm.installedApps.collectAsStateWithLifecycle()
    val previewsOn by vm.livePreviews.collectAsStateWithLifecycle()
    val warning by vm.accountWarning.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val setBackdrop = LocalBackdrop.current
    val focusManager = LocalFocusManager.current
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()

    // Keep the TV guide fresh, and fetch series for catalogs synced before series support.
    // Offline, this waits until the connection is back.
    LaunchedEffect(Unit) {
        container.networkMonitor.online.first { it }
        container.epgRepository.refreshIfStale()
        container.syncManager.syncSeriesIfMissing()
    }

    val items = loaded.orEmpty()
    // The last channel is Live now's preview; films and shows are Continue watching.
    val lastChannel = items.filterIsInstance<ContinueItem.LiveChannel>().firstOrNull()?.channel
    val continueItems = items.filterNot { it is ContinueItem.LiveChannel }
    val liveTiles = favourites.filter { it.id != lastChannel?.id }

    val preview = rememberLivePreview()
    var previewFocused by remember { mutableStateOf(false) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastChannel?.id, previewFocused, previewsOn) {
        previewUrl = if (lastChannel != null && previewFocused && previewsOn) {
            runCatching { vm.streamUrl(lastChannel) }.getOrNull()
        } else null
    }
    PreviewWhenSettled(preview, previewUrl, enabled = previewsOn, stopOn = rememberSleepStop())

    // Every focusable item's key, row by row.
    fun rowKeys(slot: HomeSlot): List<String> = when (slot) {
        is HomeSlot.Pinned -> pinnedRows[slot.key]?.items.orEmpty().map { "${slot.key}:${it.id}" }.let { if (it.isEmpty()) it else it + "${slot.key}:all" }
        is HomeSlot.BuiltIn -> when (slot.row) {
            HomeRow.CONTINUE -> continueItems.map { "continue:${it.key}" }
            HomeRow.LIVE -> listOfNotNull(lastChannel?.let { "live:preview" }) + liveTiles.map { "fav:${it.id}" }
            HomeRow.COMING_UP -> comingUp.map { "coming:${it.key}" }
            HomeRow.NEW_EPISODES -> newEpisodes.map { "new:${it.id}" }
            HomeRow.FOR_YOU_MOVIES -> forYouMovies.items.map { "foryou-movies:${it.id}" }.let { if (it.isEmpty()) it else it + "foryou-movies:all" }
            HomeRow.FOR_YOU_SERIES -> forYouSeries.items.map { "foryou-series:${it.id}" }.let { if (it.isEmpty()) it else it + "foryou-series:all" }
            HomeRow.RECENT_CHANNELS -> recentChannels.map { "recent:${it.id}" }
            HomeRow.RECENT_MOVIES -> recentMovies.map { "movie:${it.id}" }.let { if (it.isEmpty() || !recentSeeAll) it else it + "movie:all" }
            HomeRow.RECENT_SERIES -> recentSeries.map { "series:${it.id}" }.let { if (it.isEmpty() || !recentSeeAll) it else it + "series:all" }
            HomeRow.APPS -> apps.map { "app:${it.packageName}" }
        }
    }
    val continueSlot = HomeSlot.BuiltIn(HomeRow.CONTINUE)
    // The first is where focus lands by default: Continue watching (if shown), else the banner.
    // The banner's keys depend on the slide showing, read only in [keysNow]: the slides rotate every
    // few seconds, and reading the index here would recompose the whole page each time.
    val continueKeys = if (continueSlot in layout.visible) rowKeys(continueSlot) else emptyList()
    val rowKeysAfter = layout.visible.filterNot { it == continueSlot }.flatMap { rowKeys(it) }
    val slidesNow = rememberUpdatedState(heroSlides)
    fun keysNow(): List<String> = buildList {
        addAll(continueKeys)
        val slides = slidesNow.value
        slides.getOrNull(vm.heroIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0)))?.let { s ->
            add("feature:play")
            if (s.item is Movie) add("feature:details")
        }
        addAll(rowKeysAfter)
    }
    if (loaded == null || !ready) return
    if (continueKeys.isEmpty() && heroSlides.isEmpty() && rowKeysAfter.isEmpty()) {
        return MessageState(
            title = "Welcome to JBOS",
            message = "Films you start, channels you watch and your favourites will gather here. Pick Live, Movies or Series to begin.",
        )
    }
    // The item focus returns to. Read only inside each item (through derivedStateOf), so a focus
    // move recomposes the two items whose flag changed, not the whole page.
    val keysState = rememberUpdatedState(::keysNow)
    val current = remember { derivedStateOf { keysState.value().let { keys -> vm.lastFocusedKey?.takeIf { it in keys } ?: keys.firstOrNull() } } }
    val restoreEntry = rememberEntryFocus()
    // Entering a row for the first time lands on its first card, not the geometrically nearest.
    val rowFirst = remember { mutableMapOf<String, EntryFocus>() }
    fun firstOf(row: String): EntryFocus = rowFirst.getOrPut(row) { EntryFocus() }

    /** Marks [key]'s item as the shell's way in and the restore target, and records focus. */
    @Composable
    fun Modifier.homeItem(key: String, first: EntryFocus? = null, onFocus: () -> Unit = {}): Modifier = this
        .then(if (first != null) Modifier.entryFocus(first) else Modifier)
        .onFocusChanged {
            if (it.isFocused) {
                vm.lastFocusedKey = key
                onFocus()
            }
        }
        .let { m ->
            val isCurrent by remember(key) { derivedStateOf { current.value == key } }
            m.entryFocus(entry, active = isCurrent).entryFocus(restoreEntry, active = isCurrent)
        }

    val leave: () -> Unit = {
        beforeLeave()
        preview.stop() // free the provider connection before the player opens
        previewUrl = null
    }
    val open: (ContinueItem) -> Unit = { item ->
        scope.launch {
            leave()
            when (val t = vm.target(item)) {
                is HomeTarget.Play -> onPlay(t.route)
                is HomeTarget.OpenSeries -> onOpenSeries(t.seriesId)
            }
        }
    }

    // Hold OK (or ☰) on anything on Home: its menu, a title and its actions.
    var menu by remember { mutableStateOf<Pair<String, List<ChannelMenuAction>>?>(null) }
    /** Runs [block] once the menu has gone, so focus moves within Home rather than the dialog. */
    fun afterMenu(block: () -> Unit) { scope.launch { delay(150); block() } }
    /** A film or show's menu: the Watchlist, then [extra]. */
    fun posterMenu(item: PosterItem, extra: List<ChannelMenuAction> = emptyList()) {
        val title = DisplayTitle.of(item.name)
        val onList = vm.onWatchlist(item)
        menu = title to listOf(
            ChannelMenuAction(if (onList) "Remove from Watchlist" else "Add to Watchlist") {
                menu = null
                val added = vm.toggleWatchlist(item)
                toast.show(if (added) "Added $title to your Watchlist" else "Removed $title from your Watchlist")
            },
        ) + extra
    }

    LaunchedEffect(restoreFocus, restoreKey) {
        if (!restoreFocus) return@LaunchedEffect
        var restored = false
        repeat(10) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
        if (restored) onFocusRestored()
    }

    val scroll = rememberScrollState()
    val rowTops = remember { mutableMapOf<String, Int>() } // read only in callbacks: no snapshot writes per layout
    // The banner and the row just below it share the first screen; later rows scroll to the top.
    val firstRow = layout.visible.firstOrNull { rowKeys(it).isNotEmpty() }?.key
    fun Modifier.homeRow(id: String): Modifier = this
        .onGloballyPositioned { rowTops[id] = it.positionInParent().y.toInt() }
        .onFocusChanged { state ->
            if (state.hasFocus) {
                val top = if (heroSlides.isNotEmpty() && id == firstRow) 0 else rowTops[id] ?: return@onFocusChanged
                scope.launch { scroll.animateScrollTo(top, JbosMotion.scroll()) }
            }
        }

    // Moving around Home: the banner's slow zoom rests meanwhile (see HomeHero). Not read here,
    // so key presses never recompose the page.
    var moving by remember { mutableStateOf(false) }
    val keyPresses = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    LaunchedEffect(Unit) { keyPresses.collectLatest { moving = true; delay(HERO_REST_MS); moving = false } }
    Box(
        Modifier
            .fillMaxSize()
            .undoKey(toast)
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) keyPresses.tryEmit(Unit); false }
            // Quick resume: ▶ anywhere on Home carries on with the first Continue watching item.
            .onPreviewKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                val isPlay = code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                if (!isPlay) return@onPreviewKeyEvent false
                val first = items.firstOrNull() ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) open(first)
                true
            },
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoView) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical + 120.dp),
                verticalArrangement = Arrangement.spacedBy(JbosSpacing.RowGap),
            ) {
                warning?.let { text ->
                    Text(
                        "⚠  $text",
                        style = JbosType.BodyStrong,
                        color = JbosPalette.Error,
                        modifier = Modifier
                            .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal)
                            .background(JbosPalette.Error.copy(alpha = 0.12f), JbosShapes.Row)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                // Its own recompose scope: only the banner follows the slide index as it rotates.
                if (heroSlides.isNotEmpty()) Isolated {
                    val heroBackdrop = { s: HeroSlide -> heroArt[s.key]?.backdropUrl ?: s.item.posterUrl }
                    val currentSlide = heroSlides[vm.heroIndex.coerceIn(0, heroSlides.lastIndex)]
                    HomeHero(
                        slides = heroSlides,
                        art = heroArt,
                        index = vm.heroIndex,
                        moving = { moving },
                        onIndex = { vm.heroIndex = it; setBackdrop(heroBackdrop(heroSlides[it])) },
                        onLoad = vm::loadHeroArt,
                        onPlay = { s -> (s.item as? Movie)?.let { leave(); onPlay(vm.movieRoute(it)) } },
                        onDetails = { s ->
                            leave()
                            when (val item = s.item) {
                                is Movie -> onOpenMovie(item)
                                is Series -> onOpenSeries(item.id)
                                else -> Unit
                            }
                        },
                        primary = Modifier.homeItem("feature:play") { setBackdrop(heroBackdrop(currentSlide)) },
                        secondary = Modifier.homeItem("feature:details") { setBackdrop(heroBackdrop(currentSlide)) },
                        modifier = Modifier
                            .homeRow("feature")
                            .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal),
                    )
                }

                layout.visible.forEach { slot ->
                    key(slot.key) {
                        when (slot) {
                            is HomeSlot.Pinned -> pinnedRows[slot.key]?.takeIf { it.items.isNotEmpty() }?.let { row ->
                                val first = firstOf(slot.key)
                                val memory = rememberFocusMemory()
                                JbosRow(row.title, Modifier.homeRow(slot.key), fallback = { first.orDefault() }, memory = memory) {
                                    itemsIndexed(row.items, key = { _, it -> it.id }) { i, item ->
                                        // Hold OK: the Watchlist, or this row off Home.
                                        val openMenu = {
                                            posterMenu(item, listOf(ChannelMenuAction("Remove this row from Home") {
                                                menu = null
                                                afterMenu {
                                                    // The row is about to go: to the row above (or below) first.
                                                    if (!focusManager.moveFocus(FocusDirection.Up)) focusManager.moveFocus(FocusDirection.Down)
                                                    vm.unpin(slot)
                                                    toast.show("Removed ${row.title} from Home")
                                                }
                                            }))
                                        }
                                        PosterCard(
                                            title = item.name,
                                            imageUrl = item.posterUrl,
                                            width = 128.dp,
                                            onClick = {
                                                leave()
                                                when (item) {
                                                    is Movie -> onOpenMovie(item)
                                                    is Series -> onOpenSeries(item.id)
                                                    else -> Unit
                                                }
                                            },
                                            onLongClick = openMenu,
                                            modifier = Modifier
                                                .onMenuKey(openMenu)
                                                .rememberedFocus(memory, item.id)
                                                .homeItem("${slot.key}:${item.id}", first.takeIf { i == 0 }) { setBackdrop(item.posterUrl) },
                                        )
                                    }
                                    item(key = "all") {
                                        SeeAllCard(
                                            onClick = { leave(); onOpenCategory(slot.type, slot.categoryId) },
                                            modifier = Modifier
                                                .rememberedFocus(memory, "all")
                                                .homeItem("${slot.key}:all") { setBackdrop(null) },
                                        )
                                    }
                                }
                            }
                            is HomeSlot.BuiltIn -> when (slot.row) {
                                HomeRow.CONTINUE -> {
                                        if (continueItems.isNotEmpty()) {
                                            val first = firstOf("continue")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Continue watching", Modifier.homeRow("continue"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(continueItems, key = { _, it -> it.key }) { i, item ->
                                                    // The card is about to disappear: move focus off it first.
                                                    val moveOff = {
                                                        when {
                                                            i < continueItems.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                                            i > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                                            else -> focusManager.moveFocus(FocusDirection.Down)
                                                        }
                                                    }
                                                    // Hold OK: take it off the row, or (a film) mark it watched.
                                                    val openMenu = {
                                                        menu = continueTitle(item) to listOfNotNull(
                                                            ChannelMenuAction("Remove from Continue watching") {
                                                                menu = null
                                                                afterMenu {
                                                                    moveOff()
                                                                    toast.show("Removed ${continueTitle(item)} from Continue watching", undo = vm.remove(item))
                                                                }
                                                            },
                                                            (item as? ContinueItem.MovieItem)?.let { film ->
                                                                ChannelMenuAction("✓ Mark as watched") {
                                                                    menu = null
                                                                    afterMenu {
                                                                        moveOff()
                                                                        vm.markWatched(film)
                                                                        toast.show("✓ Marked ${continueTitle(item)} as watched")
                                                                    }
                                                                }
                                                            },
                                                        )
                                                    }
                                                    // Films and shows: the wide artwork the banner uses, once fetched (the poster till then).
                                                    val wideArt = when (item) {
                                                        is ContinueItem.MovieItem -> HeroSlide(item.movie, "")
                                                        is ContinueItem.SeriesItem -> HeroSlide(item.series, "")
                                                        else -> null
                                                    }
                                                    if (wideArt != null) LaunchedEffect(wideArt.key) { vm.loadHeroArt(wideArt) }
                                                    ContinueCard(
                                                        item = item,
                                                        art = wideArt?.let { heroArt[it.key]?.backdropUrl },
                                                        onClick = { open(item) },
                                                        onLongClick = openMenu,
                                                        modifier = Modifier
                                                            .onMenuKey(openMenu)
                                                            .rememberedFocus(memory, item.key)
                                                            .homeItem("continue:${item.key}", first.takeIf { i == 0 }) { setBackdrop(continueArt(item)) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.LIVE -> {
                                        if (lastChannel != null || liveTiles.isNotEmpty()) {
                                            val first = firstOf("live")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Live now", Modifier.homeRow("live"), fallback = { first.orDefault() }, memory = memory) {
                                                lastChannel?.let { channel ->
                                                    item(key = "preview") {
                                                        val now = channel.epgChannelId?.let { nowNext[it] }?.now
                                                        // The bar moves on while Home stays open.
                                                        val clock by rememberMinuteClock()
                                                        val forget = {
                                                            menu = channel.name to listOf(
                                                                ChannelMenuAction("Remove from Continue watching") {
                                                                    menu = null
                                                                    afterMenu {
                                                                        // The tile is about to go: to a favourite beside it, else the row below or above.
                                                                        if (liveTiles.isNotEmpty()) focusManager.moveFocus(FocusDirection.Right)
                                                                        else if (!focusManager.moveFocus(FocusDirection.Down)) focusManager.moveFocus(FocusDirection.Up)
                                                                        toast.show("Removed ${channel.name} from Continue watching", undo = vm.remove(ContinueItem.LiveChannel(channel, 0)))
                                                                    }
                                                                },
                                                            )
                                                        }
                                                        LivePreviewTile(
                                                            channelName = channel.name,
                                                            nowTitle = if (channel.id in failed) "✕ Didn't play last time" else now?.title,
                                                            nowProgress = now?.progressAt(clock),
                                                            onClick = { leave(); onPlay(vm.recentRoute(channel)) },
                                                            onLongClick = forget,
                                                            onFocusChanged = { previewFocused = it },
                                                            width = 240.dp,
                                                            modifier = Modifier
                                                                .onMenuKey(forget)
                                                                .rememberedFocus(memory, "preview")
                                                                .homeItem("live:preview", first) { setBackdrop(null) },
                                                        ) {
                                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                                ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 96.dp, height = 60.dp))
                                                                LivePreviewVideo(preview)
                                                            }
                                                        }
                                                    }
                                                }
                                                itemsIndexed(liveTiles, key = { _, it -> it.id }) { i, channel ->
                                                    // Hold OK: take it out of Favourites.
                                                    val openMenu = {
                                                        menu = channel.name to listOf(
                                                            ChannelMenuAction("Remove from Favourites") {
                                                                menu = null
                                                                afterMenu {
                                                                    when {
                                                                        i < liveTiles.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                                                        i > 0 || lastChannel != null -> focusManager.moveFocus(FocusDirection.Left)
                                                                        else -> if (!focusManager.moveFocus(FocusDirection.Down)) focusManager.moveFocus(FocusDirection.Up)
                                                                    }
                                                                    vm.removeFavouriteChannel(channel)
                                                                    toast.show("Removed ${channel.name} from Favourites")
                                                                }
                                                            },
                                                        )
                                                    }
                                                    ChannelCard(
                                                        channel = channel,
                                                        nowNext = channel.epgChannelId?.let { nowNext[it] },
                                                        notWorking = channel.id in failed,
                                                        onClick = { leave(); onPlay(vm.favouriteRoute(channel)) },
                                                        onLongClick = openMenu,
                                                        modifier = Modifier
                                                            .onMenuKey(openMenu)
                                                            .rememberedFocus(memory, channel.id)
                                                            .homeItem("fav:${channel.id}", first.takeIf { i == 0 && lastChannel == null }) { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.COMING_UP -> {
                                        if (comingUp.isNotEmpty()) {
                                            val first = firstOf("coming")
                                            val memory = rememberFocusMemory()
                                            val reminders = rememberProgrammeReminders { toast.show(it) }
                                            JbosRow("Coming up for you", Modifier.homeRow("coming"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(comingUp, key = { _, it -> it.key }) { i, hit ->
                                                    ProgrammeCard(
                                                        hit,
                                                        onClick = {
                                                            // On now: watch it. Later: a reminder as it starts (OK again clears it).
                                                            if (hit.programme.isOnAt(System.currentTimeMillis())) { leave(); onPlay(vm.programmeRoute(hit)) }
                                                            else reminders.toggle(hit)
                                                        },
                                                        reminded = reminders.isSet(hit),
                                                        modifier = Modifier
                                                            .rememberedFocus(memory, hit.key)
                                                            .homeItem("coming:${hit.key}", first.takeIf { i == 0 }) { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.NEW_EPISODES -> {
                                        if (newEpisodes.isNotEmpty()) {
                                            val first = firstOf("new")
                                            val memory = rememberFocusMemory()
                                            JbosRow("New episodes", Modifier.homeRow("new"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(newEpisodes, key = { _, it -> it.id }) { i, series ->
                                                    PosterCard(
                                                        title = series.name,
                                                        imageUrl = series.posterUrl,
                                                        width = 128.dp,
                                                        onClick = { leave(); onOpenSeries(series.id) },
                                                        onLongClick = { posterMenu(series) },
                                                        modifier = Modifier
                                                            .onMenuKey { posterMenu(series) }
                                                            .rememberedFocus(memory, series.id)
                                                            .homeItem("new:${series.id}", first.takeIf { i == 0 }) { setBackdrop(series.posterUrl) },
                                                    ) { NewEpisodesBadge() }
                                                }
                                            }
                                        }
                                }
                                HomeRow.RECENT_CHANNELS -> {
                                        if (recentChannels.isNotEmpty()) {
                                            val first = firstOf("recent")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Recent channels", Modifier.homeRow("recent"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(recentChannels, key = { _, it -> it.id }) { i, channel ->
                                                    // Hold OK: take it off the row.
                                                    val remove = {
                                                        menu = channel.name to listOf(
                                                            ChannelMenuAction("Remove from Recent channels") {
                                                                menu = null
                                                                afterMenu {
                                                                    // The card is about to go: move focus to a neighbour first.
                                                                    when {
                                                                        i < recentChannels.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                                                        i > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                                                        else -> focusManager.moveFocus(FocusDirection.Up)
                                                                    }
                                                                    toast.show("Removed ${channel.name} from Recent channels", undo = vm.removeRecent(channel))
                                                                }
                                                            },
                                                        )
                                                    }
                                                    ChannelCard(
                                                        channel = channel,
                                                        nowNext = channel.epgChannelId?.let { nowNext[it] },
                                                        notWorking = channel.id in failed,
                                                        onClick = { leave(); onPlay(vm.recentRoute(channel)) },
                                                        onLongClick = remove,
                                                        modifier = Modifier
                                                            .onMenuKey(remove)
                                                            .rememberedFocus(memory, channel.id)
                                                            .homeItem("recent:${channel.id}", first.takeIf { i == 0 }) { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.FOR_YOU_MOVIES, HomeRow.FOR_YOU_SERIES -> {
                                        val films = slot.row == HomeRow.FOR_YOU_MOVIES
                                        val row = if (films) forYouMovies else forYouSeries
                                        if (row.items.isNotEmpty()) {
                                            val rowKey = slot.row.id
                                            val first = firstOf(rowKey)
                                            val memory = rememberFocusMemory()
                                            // "Films for you", "TV shows for both of you".
                                            val title = (if (films) "Films " else "TV shows ") + row.title.replaceFirstChar { it.lowercase() }
                                            JbosRow(title, Modifier.homeRow(rowKey), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(row.items, key = { _, it -> it.id }) { i, item ->
                                                    PosterCard(
                                                        title = item.name,
                                                        imageUrl = item.posterUrl,
                                                        width = 128.dp,
                                                        onClick = {
                                                            leave()
                                                            when (item) {
                                                                is Movie -> onOpenMovie(item)
                                                                is Series -> onOpenSeries(item.id)
                                                                else -> Unit
                                                            }
                                                        },
                                                        onLongClick = { posterMenu(item) },
                                                        modifier = Modifier
                                                            .onMenuKey { posterMenu(item) }
                                                            .rememberedFocus(memory, item.id)
                                                            .homeItem("$rowKey:${item.id}", first.takeIf { i == 0 }) { setBackdrop(item.posterUrl) },
                                                        badges = {
                                                            // "Sam loved this" (For both of you).
                                                            row.notes[item.id]?.let { note ->
                                                                Text(
                                                                    "♥ $note",
                                                                    style = JbosType.Meta,
                                                                    color = JbosPalette.Text,
                                                                    maxLines = 1,
                                                                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                                                        .background(JbosPalette.Base.copy(alpha = 0.75f), JbosShapes.Pill)
                                                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                                                )
                                                            }
                                                        },
                                                    )
                                                }
                                                item(key = "all") {
                                                    SeeAllCard(
                                                        onClick = { leave(); onOpenCategory(if (films) ContentType.MOVIE else ContentType.SERIES, Category.FOR_YOU_ID) },
                                                        modifier = Modifier
                                                            .rememberedFocus(memory, "all")
                                                            .homeItem("$rowKey:all") { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.RECENT_MOVIES -> {
                                        if (recentMovies.isNotEmpty()) {
                                            val first = firstOf("movies")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Recently added movies", Modifier.homeRow("movies"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(recentMovies, key = { _, it -> it.id }) { i, movie ->
                                                    PosterCard(
                                                        title = movie.name,
                                                        imageUrl = movie.posterUrl,
                                                        width = 128.dp,
                                                        onClick = { leave(); onOpenMovie(movie) },
                                                        onLongClick = { posterMenu(movie) },
                                                        modifier = Modifier
                                                            .onMenuKey { posterMenu(movie) }
                                                            .rememberedFocus(memory, movie.id)
                                                            .homeItem("movie:${movie.id}", first.takeIf { i == 0 }) { setBackdrop(movie.posterUrl) },
                                                    )
                                                }
                                                if (recentSeeAll) item(key = "all") {
                                                    SeeAllCard(
                                                        onClick = { leave(); onOpenCategory(ContentType.MOVIE, Genre.recentId(ContentType.MOVIE)) },
                                                        modifier = Modifier
                                                            .rememberedFocus(memory, "all")
                                                            .homeItem("movie:all") { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.RECENT_SERIES -> {
                                        if (recentSeries.isNotEmpty()) {
                                            val first = firstOf("series")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Recently updated TV shows", Modifier.homeRow("series"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(recentSeries, key = { _, it -> it.id }) { i, series ->
                                                    PosterCard(
                                                        title = series.name,
                                                        imageUrl = series.posterUrl,
                                                        width = 128.dp,
                                                        onClick = { leave(); onOpenSeries(series.id) },
                                                        onLongClick = { posterMenu(series) },
                                                        modifier = Modifier
                                                            .onMenuKey { posterMenu(series) }
                                                            .rememberedFocus(memory, series.id)
                                                            .homeItem("series:${series.id}", first.takeIf { i == 0 }) { setBackdrop(series.posterUrl) },
                                                    )
                                                }
                                                if (recentSeeAll) item(key = "all") {
                                                    SeeAllCard(
                                                        onClick = { leave(); onOpenCategory(ContentType.SERIES, Genre.recentId(ContentType.SERIES)) },
                                                        modifier = Modifier
                                                            .rememberedFocus(memory, "all")
                                                            .homeItem("series:all") { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                                HomeRow.APPS -> {
                                        if (apps.isNotEmpty()) {
                                            val first = firstOf("apps")
                                            val memory = rememberFocusMemory()
                                            JbosRow("Apps", Modifier.homeRow("apps"), fallback = { first.orDefault() }, memory = memory) {
                                                itemsIndexed(apps, key = { _, it -> it.packageName }) { i, app ->
                                                    AppTile(
                                                        label = app.label,
                                                        banner = app.banner,
                                                        icon = JbosIcons.Apps,
                                                        onClick = { vm.launchApp(app.packageName) },
                                                        modifier = Modifier
                                                            .rememberedFocus(memory, app.packageName)
                                                            .homeItem("app:${app.packageName}", first.takeIf { i == 0 }) { setBackdrop(null) },
                                                    )
                                                }
                                            }
                                        }
                                }
                            }
                        }
                    }
                }
            }
        }
        ToastHost(toast)
    }
    menu?.let { (title, actions) -> ChannelMenu(name = title, actions = actions, onDismiss = { menu = null }) }
}

private fun continueTitle(item: ContinueItem): String = when (item) {
    is ContinueItem.LiveChannel -> item.channel.name
    is ContinueItem.MovieItem -> DisplayTitle.of(item.movie.name)
    is ContinueItem.SeriesItem -> DisplayTitle.of(item.series.name)
}

private fun continueArt(item: ContinueItem): String? = when (item) {
    is ContinueItem.LiveChannel -> null
    is ContinueItem.MovieItem -> item.movie.posterUrl
    is ContinueItem.SeriesItem -> item.series.posterUrl
}

/** [art]: wide artwork for a film or show (the banner's), else its poster is used. */
@Composable
private fun ContinueCard(item: ContinueItem, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier, art: String? = null) {
    when (item) {
        is ContinueItem.LiveChannel -> LandscapeCard(
            title = item.channel.name,
            imageUrl = item.channel.logoUrl,
            subtitle = "Live",
            isLogo = true,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier,
        )
        is ContinueItem.MovieItem -> LandscapeCard(
            title = item.movie.name,
            imageUrl = art ?: item.movie.posterUrl,
            subtitle = Format.timeLeft(item.resume.positionMs, item.resume.durationMs),
            progress = item.resume.fraction,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier,
        )
        is ContinueItem.SeriesItem -> {
            val p = item.progress
            val code = p.episodeNumber?.let { "S${p.season} E$it" } ?: "Season ${p.season}"
            val finished = p.resumePoint.fraction >= HomeViewModel.FINISHED_FRACTION
            LandscapeCard(
                title = item.series.name,
                imageUrl = art ?: item.series.posterUrl,
                subtitle = if (finished) "Next episode after $code" else "$code  ·  " + Format.timeLeft(p.positionMs, p.durationMs),
                progress = if (finished) null else p.resumePoint.fraction,
                onClick = onClick,
                onLongClick = onLongClick,
                modifier = modifier,
            )
        }
    }
}

/** A favourite or recent channel: what's on now, faded with a note when it didn't play last time. */
@Composable
private fun ChannelCard(
    channel: Channel,
    nowNext: NowNext?,
    notWorking: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val programme = nowNext?.now
    // The bar moves on while Home stays open (each minute).
    val now by rememberMinuteClock()
    ChannelTile(
        name = channel.name,
        logoUrl = channel.logoUrl,
        number = channel.number,
        nowTitle = when {
            notWorking -> "✕ Didn't play last time"
            // Just what's on: the bar shows how far in (a start time read like one still to come).
            programme != null -> programme.title
            channel.epgChannelId.isNullOrBlank() -> "No guide information"
            else -> "Nothing listed now"
        },
        nowProgress = programme?.progressAt(now),
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = if (notWorking) modifier.alpha(0.5f) else modifier,
    )
}

/** A stable key for one airing. */
private val dev.jbos.data.repo.ProgrammeHit.key: String get() = "${programme.channelId}:${programme.startMs}"

/** How long after the last key press the banner's zoom carries on. */
private const val HERO_REST_MS = 1_200L
