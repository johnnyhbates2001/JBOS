package dev.jbos.tv.ui.movies

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.common.Isolated
import dev.jbos.tv.ui.common.PosterGridSkeleton
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.jbos.tv.ui.common.FavouriteMenu
import dev.jbos.tv.ui.common.MOVE_HINT
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.CatalogItem
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.PosterItem
import dev.jbos.domain.rules.SortOrder
import dev.jbos.domain.rules.Sport
import dev.jbos.data.repo.SportTeam
import dev.jbos.data.repo.labelled
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.qualityBadges
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.undoKey
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.guide.ChannelMenu
import dev.jbos.tv.ui.guide.ChannelMenuAction
import dev.jbos.tv.ui.components.NewEpisodesBadge
import dev.jbos.tv.ui.shell.LocalBackdrop
import androidx.compose.foundation.layout.size
import androidx.tv.material3.Icon

/**
 * Movies or series: categories on the left, poster grid on the right. Selecting a poster opens
 * its detail screen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PosterBrowserScreen(
    type: ContentType,
    entry: EntryFocus,
    restoreFocus: Boolean,
    /** Changes each time Home is shown again; re-triggers the restore attempt. */
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    onOpen: (PosterItem) -> Unit,
    /** Opens search for this section's type (or sport). */
    onSearch: () -> Unit = {},
    /**
     * The Sport section (TODO 50): sport replays by sport, newest first (so no sort button), and
     * the teams the profile follows. Hold OK on a replay to follow either side.
     */
    sport: Boolean = false,
    /** A category to open, its first poster focused ("See all" on a Home row); null for none. */
    openCategory: String? = null,
    /** The category asked for is open (or can't be): the request is done. */
    onCategoryOpened: () -> Unit = {},
) {
    val vm = jbosViewModel(key = if (sport) "posters-SPORT" else "posters-${type.name}") { PosterBrowserViewModel(type, catalogRepository, libraryRepository, sport, traktRepository) }
    val favoriteIds by vm.favoriteIds.collectAsStateWithLifecycle()
    val newEpisodeIds by vm.newEpisodeIds.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val noun = if (sport) "sport" else if (type == ContentType.SERIES) "series" else "movies"
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()
    /** Hold OK in Favourites: the menu (with how to remove the poster), and the favourite being moved. */
    var categoryMenu by remember { mutableStateOf<Category?>(null) }
    val pinnedCategoryIds by vm.pinnedCategoryIds.collectAsStateWithLifecycle()
    var favouriteMenu by remember { mutableStateOf<Pair<PosterItem, () -> Unit>?>(null) }
    var movingId by remember { mutableStateOf<Long?>(null) }
    /** Sport: hold OK on a replay to follow (or stop following) either team. */
    var teamMenu by remember { mutableStateOf<Pair<PosterItem, List<SportTeam>>?>(null) }
    /** Hold OK on a poster: its menu. */
    var posterMenu by remember { mutableStateOf<PosterItem?>(null) }
    /** The Sort button's list of orders. */
    var choosingSort by remember { mutableStateOf(false) }
    /** Where ◀◀ or ▶▶ last jumped to in the grid. */
    var jumpTo by remember { mutableStateOf<Long?>(null) }
    val jumpEntry = rememberEntryFocus()
    val watchedIds by vm.watchedIds.collectAsStateWithLifecycle()
    val followedTeams by vm.followedTeams.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val movieList by vm.items.collectAsStateWithLifecycle()
    val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
    val hideWatched by vm.hideWatched.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val setBackdrop = LocalBackdrop.current

    val categoryEntry = rememberEntryFocus()
    val firstPosterEntry = rememberEntryFocus()
    val restoreEntry = rememberEntryFocus()
    val categoryMemory = rememberFocusMemory()

    val cats = categories
    when {
        cats == null -> return LoadingState()
        cats.isEmpty() -> return MessageState(
            title = "No $noun",
            message = if (sport) "Your provider's films include no sport replays (or their categories are hidden)."
            else "Your provider returned no $noun categories. Try syncing again from Settings.",
        )
    }

    // While the grid is loading or empty there is nothing to move to. Without this, Right falls
    // through to Android's own focus search, which jumps to the tab bar.
    // For you holds the Watchlist as a row above its picks.
    val forYou = !sport && selectedId == Category.FOR_YOU_ID
    val watchlistState by vm.watchlist.collectAsStateWithLifecycle()
    val watchlist = if (forYou) watchlistState.orEmpty() else emptyList()
    // The list as it is when a Remove runs (after its menu has closed), not when the menu opened.
    val currentWatchlist by rememberUpdatedState(watchlist)
    val watchlistMemory = rememberFocusMemory()
    val firstWatchlistEntry = rememberEntryFocus()
    val canEnterGrid = movieList.let { it != null && it.categoryId == selectedId && (it.items.isNotEmpty() || watchlist.isNotEmpty()) }
    val gridState = rememberSaveable(selectedId, saver = LazyGridState.Saver) { LazyGridState() }
    val posterMemory = rememberFocusMemory(selectedId, sortOrder)
    // Choosing a category: it and five columns of posters. In the posters: seven columns, the
    // categories gone. The switch is one layout pass; the slide after it is drawing only.
    val inGrid = vm.focusInGrid && canEnterGrid
    // 1 with the categories shown, 0 without. Read only while drawing (graphicsLayer): the slide
    // never recomposes or relays out the screen.
    val panelShown = animateFloatAsState(if (inGrid) 0f else 1f, tween(JbosMotion.CrossfadeMs, easing = JbosMotion.Ease), label = "categories")
    val columns = if (inGrid) WIDE_COLUMNS else COLUMNS
    /** The poster with focus, for the header above the grid. */
    var focusedItem by remember { mutableStateOf<PosterItem?>(null) }
    /** Up from the top row of posters: Sort (Search in Sport, which has no Sort). */
    val headerFocus = remember { FocusRequester() }
    // "See all" from Home: that category, focus on its first poster (or its categories, if empty).
    LaunchedEffect(openCategory) {
        val id = openCategory ?: return@LaunchedEffect
        vm.selectCategory(id)
        vm.lastFocusedId = null
        vm.focusInGrid = true
        val loaded = withTimeoutOrNull(5_000) { vm.items.first { it?.categoryId == id } }
        onCategoryOpened()
        if (loaded != null) repeat(10) {
            withFrameNanos { }
            if (firstWatchlistEntry.tryFocus() || firstPosterEntry.tryFocus()) return@LaunchedEffect
        }
        vm.focusInGrid = false
        repeat(5) { withFrameNanos { }; if (categoryEntry.tryFocus()) return@LaunchedEffect }
    }

    /**
     * Left from the posters' first column: the categories show again, then take focus. While
     * hidden they can't be focused, so Left inside the grid never lands on one under the posters.
     */
    fun openCategories() {
        vm.focusInGrid = false
        scope.launch { repeat(5) { withFrameNanos { }; if (categoryEntry.tryFocus()) return@launch } }
    }

    Box(Modifier.fillMaxSize().undoKey(toast)) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal),
        ) {
            // Room for the categories, chosen so a poster is the same size in five columns beside
            // them as in seven without: the switch moves posters, it never resizes (and so never
            // reloads) one.
            val panelSpace = panelSpaceFor(maxWidth)
            val posterWidth = gridPosterWidth(maxWidth)
            val besidePanel = Modifier.padding(start = if (inGrid) 0.dp else panelSpace)
            Box(Modifier.fillMaxSize()) {
                val list = movieList
                when {
                    list == null || list.categoryId != selectedId -> Box(besidePanel) { PosterGridSkeleton(columns) }
                    list.items.isEmpty() && sport -> Box(besidePanel) { MessageState(title = "No replays here now", message = "Replays come and go as your provider adds and removes them.") }
                    list.items.isEmpty() && list.hiddenWatched > 0 -> Box(besidePanel) { MessageState(title = "You've watched every film here", message = "Watched films are hidden: Sort → Show watched films brings them back.") }
                    list.items.isEmpty() && !forYou -> Box(besidePanel) { MessageState(title = "No $noun in this category", message = null) }
                    else -> {
                        LaunchedEffect(list) {
                            if (vm.scrollToTop) {
                                gridState.scrollToItem(0)
                                vm.scrollToTop = false
                            }
                        }
                        LaunchedEffect(restoreFocus, restoreKey, list) {
                            if (!restoreFocus) return@LaunchedEffect
                            var restored = false
                            val index = list.items.indexOfFirst { it.id == vm.lastFocusedId }
                            if (vm.focusInWatchlist && watchlist.any { it.id == vm.lastFocusedId }) {
                                // The Watchlist row is the grid's first item.
                                if (gridState.firstVisibleItemIndex > 0) gridState.scrollToItem(0)
                                repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                            } else if (index >= 0) {
                                // For you: the Watchlist row comes first in the grid.
                                val at = index + if (forYou) 1 else 0
                                val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == at }
                                if (!visible) gridState.scrollToItem(at)
                                // Wait until the item is laid out and its requester attached.
                                repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                            }
                            if (!restored) restored = categoryEntry.tryFocus()
                            // If neither worked, leave the flag set: HomeScreen then falls back to the tab bar.
                            if (restored) onFocusRestored()
                        }
                        Column(Modifier.fillMaxSize()) {
                        // The header: the focused poster's name and facts (posters carry no labels), else
                        // the category. Sort and Search on the right: Up from the top row of posters.
                        // Its own recompose scope: it follows focus, and the rest of the screen needn't.
                        Isolated {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp, start = 8.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val item = focusedItem?.takeIf { f -> inGrid && (list.items.any { it.id == f.id } || watchlist.any { it.id == f.id }) }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item?.let { DisplayTitle.of(it.name) } ?: cats.firstOrNull { it.id == selectedId }?.name.orEmpty(),
                                    style = JbosType.Headline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // With a poster focused: its facts, then where it is ("Action  ·  5 of 340"), as the
                                // categories are out of sight in the posters.
                                val facts = if (item != null) listOf(
                                    posterFacts(item, progress[item.id], item.id in newEpisodeIds),
                                    placeLabel(cats.firstOrNull { it.id == selectedId }?.name, list.items.indexOfFirst { it.id == item.id }, list.items.size),
                                ).filter { it.isNotEmpty() }.joinToString("  ·  ")
                                else countLabel(list.items.size, type, sport)
                                Text(facts, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                when {
                                    !sport -> "Hold OK for options"
                                    followedTeams.isEmpty() -> "Hold OK to follow a team"
                                    else -> "Hold OK to follow or unfollow"
                                },
                                style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1,
                            )
                            if (!sport) ListItem(
                                onClick = { choosingSort = true },
                                modifier = Modifier.width(IntrinsicSize.Max).focusRequester(headerFocus), // as wide as its words: the title gets the rest
                            ) {
                                Text("⇅  Sort: ${sortOrder.label}" + if (hideWatched) "  ·  unwatched" else "", style = JbosType.BodyStrong, maxLines = 1)
                            }
                            // Search this section without going back to the rail.
                            ListItem(onClick = onSearch, modifier = Modifier.width(IntrinsicSize.Max).then(if (sport) Modifier.focusRequester(headerFocus) else Modifier)) {
                                Icon(JbosIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("Search $noun", style = JbosType.BodyStrong, maxLines = 1)
                            }
                        }
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.weight(1f).fillMaxWidth().then(besidePanel)
                                // Slides from where it was before the switch to where it is now (drawing only).
                                .graphicsLayer { translationX = panelSpace.toPx() * if (inGrid) panelShown.value else panelShown.value - 1f }
                                .restoreFocus(posterMemory) { firstPosterEntry.orDefault() }
                                // ◀◀ ▶▶: a screenful at a time, or (A–Z) a letter at a time.
                                .onPreviewKeyEvent { e ->
                                    val forward = when (e.key) { Key.MediaFastForward -> true; Key.MediaRewind -> false; else -> return@onPreviewKeyEvent false }
                                    if (e.type == KeyEventType.KeyDown && !vm.focusInWatchlist) {
                                        val items = list.items
                                        val current = items.indexOfFirst { it.id == vm.lastFocusedId }.coerceAtLeast(0)
                                        val page = ((gridState.layoutInfo.visibleItemsInfo.size / columns).coerceAtLeast(1)) * columns
                                        val target = if (sortOrder == SortOrder.NAME) letterJump(items.map { it.name }, current, forward)
                                        else (current + if (forward) page else -page).coerceIn(0, (items.size - 1).coerceAtLeast(0))
                                        if (target != current && target in items.indices) {
                                            jumpTo = items[target].id
                                            if (sortOrder == SortOrder.NAME) toast.show(letterOf(items[target].name).toString())
                                            scope.launch {
                                                gridState.scrollToItem(target + if (forYou) 1 else 0)
                                                repeat(5) { withFrameNanos { }; if (jumpEntry.tryFocus()) return@launch }
                                            }
                                        }
                                    }
                                    true
                                },
                            // Extra padding so the focus scale-up isn't clipped at the edges.
                            contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp, start = 8.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                            verticalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                        ) {
                            if (forYou) {
                                item(key = "watchlist", span = { GridItemSpan(maxLineSpan) }, contentType = "watchlist") {
                                    WatchlistRow(
                                        items = watchlist,
                                        noun = noun,
                                        posterWidth = posterWidth,
                                        movingId = movingId,
                                        progress = progress,
                                        newEpisodeIds = newEpisodeIds,
                                        memory = watchlistMemory,
                                        firstEntry = firstWatchlistEntry,
                                        isLast = { id -> vm.focusInWatchlist && id == vm.lastFocusedId },
                                        entry = entry,
                                        restoreEntry = restoreEntry,
                                        upTarget = headerFocus,
                                        onLeftEdge = ::openCategories,
                                        // Down into the picks, on the one focused last, else the first.
                                        downTarget = { if (posterMemory.entry.attached) posterMemory.entry.requester else firstPosterEntry.orDefault() },
                                        onOpen = onOpen,
                                        onFocused = { item ->
                                            vm.lastFocusedId = item.id
                                            vm.focusInGrid = true
                                            vm.focusInWatchlist = true
                                            focusedItem = item
                                            setBackdrop(item.posterUrl)
                                        },
                                        onMenu = { item, _ ->
                                            favouriteMenu = item to {
                                                // The poster is about to disappear: move focus off it first.
                                                val now = currentWatchlist
                                                val index = now.indexOfFirst { it.id == item.id }
                                                when {
                                                    index in 0 until now.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                                    index > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                                    list.items.isNotEmpty() -> firstPosterEntry.tryFocus()
                                                    else -> categoryEntry.tryFocus()
                                                }
                                                val undoable = vm.removeFavorite(item)
                                                toast.show("Removed ${DisplayTitle.of(item.name)} from your Watchlist", undo = if (undoable) vm::undoFavoriteRemoval else null)
                                            }
                                        },
                                        onMove = { item, delta -> vm.moveFavorite(item, delta, watchlist) },
                                        onPlaced = { item ->
                                            movingId = null
                                            toast.show("Placed ${DisplayTitle.of(item.name)}")
                                        },
                                    )
                                }
                                if (list.items.isEmpty()) item(key = "no-picks", span = { GridItemSpan(maxLineSpan) }, contentType = "message") {
                                    Text(
                                        "Picks for you appear here once Trakt is connected (Settings → Trakt).",
                                        style = JbosType.Body,
                                        color = JbosPalette.Secondary,
                                        modifier = Modifier.padding(top = 24.dp),
                                    )
                                }
                            }
                            itemsIndexed(list.items, key = { _, m -> m.id }) { index, movie ->
                                // Holding OK opens the poster's menu: the Watchlist, watched (films); in Sport, its teams.
                                val toggleFavorite: () -> Unit = {
                                    if (sport) scope.launch {
                                        val teams = vm.teamsOf(movie)
                                        if (teams.isEmpty()) toast.show("This one isn't a match between two teams")
                                        else teamMenu = movie to teams
                                    }
                                    else posterMenu = movie
                                }
                                PosterTile(
                                    movie = movie,
                                    isFavorite = !sport && movie.id in favoriteIds,
                                    watched = movie.id in watchedIds,
                                    newEpisodes = movie.id in newEpisodeIds,
                                    progress = progress[movie.id],
                                    onClick = { onOpen(movie) },
                                    onLongClick = toggleFavorite,
                                    showTitle = false,
                                    modifier = Modifier
                                        // Left from the first column opens the folded categories, on the selected one.
                                        .then(if (index % columns == 0) Modifier.onPreviewKeyEvent { e -> if (e.key != Key.DirectionLeft) false else { if (e.type == KeyEventType.KeyDown) openCategories(); true } } else Modifier)
                                        // Up from the top row: the Watchlist above (For you), else Sort and Search.
                                        .then(if (index < columns) Modifier.focusProperties { up = if (watchlist.isNotEmpty()) (if (watchlistMemory.entry.attached) watchlistMemory.entry.requester else firstWatchlistEntry.orDefault()) else headerFocus } else Modifier)
                                        // Right stops at the end of a row, rather than jumping up to Sort and Search.
                                        .then(if (index % columns == columns - 1 || index == list.items.lastIndex) Modifier.focusProperties { right = FocusRequester.Cancel } else Modifier)
                                        .onFocusChanged {
                                            if (it.hasFocus) {
                                                vm.lastFocusedId = movie.id
                                                vm.focusInGrid = true
                                                vm.focusInWatchlist = false
                                                focusedItem = movie
                                                setBackdrop(movie.posterUrl)
                                            }
                                        }
                                        .rememberedFocus(posterMemory, movie.id)
                                        .entryFocus(firstPosterEntry, active = index == 0)
                                        .let { m ->
                                            val isJump by remember(movie.id) { derivedStateOf { movie.id == jumpTo } }
                                            m.entryFocus(jumpEntry, active = isJump)
                                        }
                                        .let { m ->
                                            // derivedStateOf: a move recomposes the two posters whose flag changed, not every one on screen.
                                            val isLast by remember(movie.id) { derivedStateOf { movie.id == vm.lastFocusedId } }
                                            m.entryFocus(entry, active = isLast && vm.focusInGrid && !vm.focusInWatchlist).entryFocus(restoreEntry, active = isLast && !vm.focusInWatchlist)
                                        },
                                )
                            }
                        }
                        }
                    }
                }
            }

            // The categories, left of the posters while choosing one; they fade and slide away once in the
            // posters. Only drawing changes as they go, never layout.
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier
                    .width(panelSpace - CategoryPanelGap)
                    .fillMaxHeight()
                    // Level with the posters, under the header.
                    .padding(top = CategoryPanelTop)
                    .graphicsLayer {
                        alpha = panelShown.value
                        translationX = -(1f - panelShown.value) * 48.dp.toPx()
                    }
                    .restoreFocus(categoryMemory) { categoryEntry.orDefault() },
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(cats.orEmpty(), key = { _, c -> c.id }) { _, category ->
                    val isSelected = category.id == selectedId
                    ListItem(
                        selected = isSelected,
                        onClick = { focusManager.moveFocus(FocusDirection.Right) },
                        // Hold OK or ☰: Show on home page.
                        onLongClick = { categoryMenu = category },
                        modifier = Modifier
                            .onMenuKey { categoryMenu = category }
                            .focusProperties { canFocus = !inGrid }
                            .onFocusChanged {
                                if (it.isFocused) {
                                    vm.selectCategory(category.id)
                                    vm.focusInGrid = false
                                }
                            }
                            // Right goes into the posters (the one focused last, else the first), never to
                            // the Sort button above them, which sits level with the top categories.
                            .focusProperties {
                                right = when {
                                    !canEnterGrid -> FocusRequester.Cancel
                                    vm.focusInWatchlist && watchlistMemory.entry.attached -> watchlistMemory.entry.requester
                                    posterMemory.entry.attached -> posterMemory.entry.requester
                                    // For you: the Watchlist first, it is on top.
                                    firstWatchlistEntry.attached -> firstWatchlistEntry.requester
                                    else -> firstPosterEntry.orDefault()
                                }
                            }
                            .rememberedFocus(categoryMemory, category.id)
                            .entryFocus(categoryEntry, active = isSelected)
                            .entryFocus(entry, active = isSelected && !vm.focusInGrid),
                    ) {
                        Text(category.name, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        ToastHost(toast)
    }
    categoryMenu?.let { category ->
        val pinned = category.id in pinnedCategoryIds
        ChannelMenu(
            name = category.name,
            actions = listOf(
                ChannelMenuAction(if (pinned) "Remove from home page" else "Show on home page") {
                    categoryMenu = null
                    val added = vm.togglePinned(category.id)
                    toast.show(if (added) "${category.name} is now a row on Home" else "Removed ${category.name} from Home")
                },
            ),
            onDismiss = { categoryMenu = null },
        )
    }
    teamMenu?.let { (item, teams) ->
        ChannelMenu(
            name = item.name,
            actions = teams.labelled().map { (team, label) ->
                val following = team.key in followedTeams
                ChannelMenuAction(if (following) "Stop following $label" else "★ Follow $label") {
                    teamMenu = null
                    // Unfollowing from a team list can take this match (and the list) away: leave the grid first.
                    if (following && (selectedId == Sport.MY_TEAMS_ID || Sport.teamKeyOf(selectedId) != null)) categoryEntry.tryFocus()
                    vm.setTeamFollowed(team.key, !following)
                    toast.show(if (following) "Stopped following $label" else "★ Following $label: its matches are in My teams")
                }
            },
            onDismiss = { teamMenu = null },
        )
    }
    posterMenu?.let { item ->
        val title = DisplayTitle.of(item.name)
        val onList = item.id in favoriteIds
        val watched = item.id in watchedIds
        ChannelMenu(
            name = title,
            actions = listOfNotNull(
                ChannelMenuAction(if (onList) "Remove from Watchlist" else "Add to Watchlist") {
                    posterMenu = null
                    val added = vm.toggleFavorite(item)
                    toast.show(if (added) "Added $title to your Watchlist" else "Removed $title from your Watchlist", undo = if (added) null else vm::undoFavoriteRemoval)
                },
                ChannelMenuAction(if (watched) "Mark as not watched" else "✓ Mark as watched") {
                    posterMenu = null
                    vm.setWatched(item, !watched)
                    toast.show(if (watched) "Marked $title as not watched" else "✓ Marked $title as watched")
                }.takeIf { type == ContentType.MOVIE },
            ),
            onDismiss = { posterMenu = null },
        )
    }
    if (choosingSort) {
        ChannelMenu(
            name = "Sort by",
            actions = SortOrder.entries.map { order ->
                ChannelMenuAction((if (order == sortOrder) "✓ " else "") + order.label) {
                    choosingSort = false
                    if (order != sortOrder) {
                        vm.setSort(order)
                        toast.show("Sorted by ${order.label}")
                    }
                }
            } + listOfNotNull(
                // Films only: leave out the ones already seen, to find something new.
                ChannelMenuAction(if (hideWatched) "Show watched films" else "Hide watched films") {
                    choosingSort = false
                    vm.setHideWatched(!hideWatched)
                    toast.show(if (hideWatched) "Showing watched films" else "Hiding watched films")
                }.takeIf { type == ContentType.MOVIE && !sport },
            ),
            onDismiss = { choosingSort = false },
        )
    }
    favouriteMenu?.let { (item, remove) ->
        FavouriteMenu(
            name = DisplayTitle.of(item.name),
            onMove = {
                favouriteMenu = null
                movingId = item.id
                toast.show(MOVE_HINT)
            },
            onRemove = {
                favouriteMenu = null
                // After the dialog has gone, so focus moves within the grid.
                scope.launch { delay(150); remove() }
            },
            onDismiss = { favouriteMenu = null },
        )
    }
}

/** Posters per row beside the categories, and once in the posters (the categories gone). */
private const val COLUMNS = 5
private const val WIDE_COLUMNS = 7

/** The gap between the categories and the posters, and how far down the categories start. */
private val CategoryPanelGap = 16.dp

/** A poster's width in a browser [width] wide: seven columns across it, or five beside the categories. */
internal fun gridPosterWidth(width: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    (width - 16.dp - JbosSpacing.CardGap * (WIDE_COLUMNS - 1)) / WIDE_COLUMNS

/**
 * Room for the categories (with the gap after them) in a browser [width] wide: whatever makes a
 * poster as wide in [COLUMNS] beside them as in [WIDE_COLUMNS] without (about 228 dp on a TV).
 * The grid's side padding is 8 dp each side, its gaps [JbosSpacing.CardGap].
 */
internal fun panelSpaceFor(width: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp {
    val gap = JbosSpacing.CardGap
    val poster = gridPosterWidth(width)
    return (width - 16.dp - gap * (COLUMNS - 1) - poster * COLUMNS).coerceAtLeast(180.dp)
}
private val CategoryPanelTop = 64.dp

/** "12 films", "1 show", "3 replays". */
private fun countLabel(n: Int, type: ContentType, sport: Boolean): String {
    val word = when {
        sport -> "replay"
        type == ContentType.SERIES -> "show"
        else -> "film"
    }
    return "%,d %s%s".format(n, word, if (n == 1) "" else "s")
}

/** The header's line about the focused poster: "2024  ·  ★ 7.8  ·  4K  ·  In progress". */
private fun posterFacts(item: PosterItem, progress: Float?, newEpisodes: Boolean): String {
    val c = item as? CatalogItem
    return listOfNotNull(
        c?.year?.toString(),
        c?.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
        qualityBadges(item.name).firstOrNull(),
        if (newEpisodes) "New episodes" else null,
        progress?.let { "${(it * 100).toInt()}% watched" },
    ).joinToString("  ·  ")
}

/** "Action  ·  5 of 340": the category, and where a poster is in it ([index] -1: in the Watchlist row, not the grid). */
internal fun placeLabel(category: String?, index: Int, total: Int): String =
    listOfNotNull(category?.takeIf { it.isNotBlank() }, if (index >= 0 && total > 0) "${index + 1} of $total" else null).joinToString("  ·  ")

/** The words shown on the Sort button and in its toast. */
internal val SortOrder.label: String
    get() = when (this) {
        SortOrder.PROVIDER -> "Provider order"
        SortOrder.NAME -> "A–Z"
        SortOrder.ADDED_NEWEST -> "Recently added"
        SortOrder.RATING -> "Rating"
        SortOrder.YEAR_NEWEST -> "Year"
        SortOrder.POPULAR -> "Popular"
    }

/** A poster in the browser or search: the redesign's card, with favourite and move badges. */
@Composable
internal fun PosterTile(
    movie: PosterItem,
    isFavorite: Boolean,
    /** A film watched to the end, or marked watched: a tick. */
    watched: Boolean = false,
    /** Being moved within Favourites. */
    moving: Boolean = false,
    /** How far through the movie the resume point is, or null if there is none. */
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A series with episodes the user hasn't seen listed. */
    newEpisodes: Boolean = false,
    /** The name under the poster; the browser shows it in its header instead. */
    showTitle: Boolean = true,
) {
    PosterCard(
        title = movie.name,
        imageUrl = movie.posterUrl,
        onClick = onClick,
        onLongClick = onLongClick,
        progress = progress,
        showTitle = showTitle,
        modifier = modifier.onMenuKey(onLongClick),
    ) {
        if (newEpisodes && !moving) NewEpisodesBadge()
        if (moving) Badge(Modifier.align(Alignment.TopStart)) {
            Text("↕", style = JbosType.BodyStrong, color = JbosPalette.Text)
        }
        if (watched && !moving && !newEpisodes) Badge(Modifier.align(Alignment.TopStart)) {
            Icon(JbosIcons.Check, contentDescription = "Watched", tint = JbosPalette.Text, modifier = Modifier.size(14.dp))
        }
        if (isFavorite) Badge(Modifier.align(Alignment.TopEnd)) {
            Icon(JbosIcons.Bookmark, contentDescription = "On your Watchlist", tint = JbosPalette.Text, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun Badge(modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .padding(6.dp)
            .background(JbosPalette.Base.copy(alpha = 0.7f), JbosShapes.Pill)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The letter a title files under in A–Z: its first letter, or # for digits and symbols. */
internal fun letterOf(name: String): Char =
    DisplayTitle.of(name).firstOrNull { !it.isWhitespace() }?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'

/**
 * ◀◀ ▶▶ in A–Z: forward to the first title of the next letter; back to the first of this letter,
 * or of the one before when already there. Returns [current] when there is nowhere to go.
 */
internal fun letterJump(names: List<String>, current: Int, forward: Boolean): Int {
    if (names.isEmpty()) return current
    val letters = names.map(::letterOf)
    val here = letters[current]
    if (forward) {
        return (current + 1 until letters.size).firstOrNull { letters[it] != here } ?: current
    }
    val start = (current downTo 0).takeWhile { letters[it] == here }.last()
    if (start < current) return start
    if (start == 0) return current
    val before = letters[start - 1]
    return (start - 1 downTo 0).takeWhile { letters[it] == before }.last()
}
