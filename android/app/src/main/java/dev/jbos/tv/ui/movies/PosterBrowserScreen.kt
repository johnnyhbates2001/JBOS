package dev.jbos.tv.ui.movies

import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import dev.jbos.tv.ui.common.FavouriteMenu
import dev.jbos.tv.ui.common.MOVE_HINT
import kotlinx.coroutines.delay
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.PosterItem
import dev.jbos.domain.rules.SortOrder
import dev.jbos.domain.rules.Sport
import dev.jbos.data.repo.SportTeam
import dev.jbos.data.repo.labelled
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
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
) {
    val vm = jbosViewModel(key = if (sport) "posters-SPORT" else "posters-${type.name}") { PosterBrowserViewModel(type, catalogRepository, libraryRepository, sport) }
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
    val followedTeams by vm.followedTeams.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val movieList by vm.items.collectAsStateWithLifecycle()
    val sortOrder by vm.sortOrder.collectAsStateWithLifecycle()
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
    val canEnterGrid = movieList.let { it != null && it.categoryId == selectedId && it.items.isNotEmpty() }
    val gridState = rememberSaveable(selectedId, saver = LazyGridState.Saver) { LazyGridState() }
    val posterMemory = rememberFocusMemory(selectedId, sortOrder)

    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal),
            // No focus restoring on this outer Row: nesting it around the two lists blocks moving
            // Left/Right between them. The tab bar's Down target (entry) does that job instead.
        ) {
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier
                    .width(200.dp)
                    .fillMaxHeight()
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
                                    posterMemory.entry.attached -> posterMemory.entry.requester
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

            Spacer(Modifier.width(16.dp))

            Box(Modifier.weight(1f).fillMaxHeight()) {
                val list = movieList
                when {
                    list == null || list.categoryId != selectedId -> LoadingState()
                    list.items.isEmpty() && list.categoryId == Category.FAVORITES_ID -> MessageState(
                        title = "No favourite $noun yet",
                        message = "Hold Select (or press ≡ Menu) on a poster to add it here.",
                    )
                    list.items.isEmpty() && sport -> MessageState(title = "No replays here now", message = "Replays come and go as your provider adds and removes them.")
                    list.items.isEmpty() -> MessageState(title = "No $noun in this category", message = null)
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
                            if (index >= 0) {
                                val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == index }
                                if (!visible) gridState.scrollToItem(index)
                                // Wait until the item is laid out and its requester attached.
                                repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                            }
                            if (!restored) restored = categoryEntry.tryFocus()
                            // If neither worked, leave the flag set: HomeScreen then falls back to the tab bar.
                            if (restored) onFocusRestored()
                        }
                        Column(Modifier.fillMaxSize()) {
                        // Sort button: Up from the top row of posters. Cycles the order for every category here.
                        Row(Modifier.padding(top = 12.dp, start = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!sport) ListItem(
                                onClick = {
                                    val next = vm.cycleSort()
                                    toast.show("Sorted by ${next.label}")
                                },
                                modifier = Modifier.width(300.dp),
                            ) {
                                Text("⇅  Sort: ${sortOrder.label}", style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1)
                            }
                            // Search this section without going back to the rail.
                            ListItem(onClick = onSearch, modifier = Modifier.width(220.dp)) {
                                Icon(JbosIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Search $noun", style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1)
                            }
                            if (sport) Text(
                                if (followedTeams.isEmpty()) "Hold OK on a match to follow a team" else "Hold OK on a match to follow or unfollow a team",
                                style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1,
                            )
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(COLUMNS),
                            modifier = Modifier.weight(1f).fillMaxWidth().restoreFocus(posterMemory) { firstPosterEntry.orDefault() },
                            // Extra padding so the focus scale-up isn't clipped at the edges.
                            contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp, start = 8.dp, end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            itemsIndexed(list.items, key = { _, m -> m.id }) { index, movie ->
                                val removeFavorite = {
                                    if (list.categoryId == Category.FAVORITES_ID) {
                                        // The poster is about to disappear: move focus off it first.
                                        when {
                                            index < list.items.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                            index > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                            else -> categoryEntry.tryFocus()
                                        }
                                    }
                                    val added = vm.toggleFavorite(movie)
                                    toast.show(if (added) "★ Added ${movie.name} to Favourites" else "Removed ${movie.name} from Favourites")
                                }
                                // In Favourites, holding OK offers Move or Remove; elsewhere it adds or removes.
                                val toggleFavorite: () -> Unit = {
                                    if (sport) scope.launch {
                                        val teams = vm.teamsOf(movie)
                                        if (teams.isEmpty()) toast.show("This one isn't a match between two teams")
                                        else teamMenu = movie to teams
                                    }
                                    else if (list.categoryId == Category.FAVORITES_ID) favouriteMenu = movie to removeFavorite else removeFavorite()
                                }
                                val moving = movingId == movie.id
                                PosterTile(
                                    movie = movie,
                                    isFavorite = !sport && movie.id in favoriteIds,
                                    newEpisodes = movie.id in newEpisodeIds,
                                    moving = moving,
                                    progress = progress[movie.id],
                                    onClick = { onOpen(movie) },
                                    onLongClick = toggleFavorite,
                                    modifier = Modifier
                                        .onPreviewKeyEvent { event ->
                                            if (!moving) return@onPreviewKeyEvent false
                                            // Moving a favourite: arrows move it (Up/Down by a row), OK or Back places it.
                                            val down = event.type == KeyEventType.KeyDown
                                            val delta = when (event.key) {
                                                Key.DirectionLeft -> -1
                                                Key.DirectionRight -> 1
                                                Key.DirectionUp -> -COLUMNS
                                                Key.DirectionDown -> COLUMNS
                                                else -> 0
                                            }
                                            if (delta != 0) { if (down) vm.moveFavorite(movie, delta, list.items); return@onPreviewKeyEvent true }
                                            if (event.key in setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back) && !down) {
                                                movingId = null
                                                toast.show("Placed ${DisplayTitle.of(movie.name)}")
                                            }
                                            true
                                        }
                                        .onFocusChanged {
                                            if (it.hasFocus) {
                                                vm.lastFocusedId = movie.id
                                                vm.focusInGrid = true
                                                setBackdrop(movie.posterUrl)
                                            }
                                        }
                                        .rememberedFocus(posterMemory, movie.id)
                                        .entryFocus(firstPosterEntry, active = index == 0)
                                        .entryFocus(entry, active = vm.focusInGrid && movie.id == vm.lastFocusedId)
                                        .entryFocus(restoreEntry, active = movie.id == vm.lastFocusedId),
                                )
                            }
                        }
                        }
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
    favouriteMenu?.let { (item, remove) ->
        FavouriteMenu(
            name = item.name,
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

private const val COLUMNS = 5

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
    /** Being moved within Favourites. */
    moving: Boolean = false,
    /** How far through the movie the resume point is, or null if there is none. */
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** A series with episodes the user hasn't seen listed. */
    newEpisodes: Boolean = false,
) {
    PosterCard(
        title = movie.name,
        imageUrl = movie.posterUrl,
        onClick = onClick,
        onLongClick = onLongClick,
        progress = progress,
        modifier = modifier.onMenuKey(onLongClick),
    ) {
        if (newEpisodes && !moving) NewEpisodesBadge()
        if (moving) Badge(Modifier.align(Alignment.TopStart)) {
            Text("↕", style = JbosType.BodyStrong, color = JbosPalette.Text)
        }
        if (isFavorite) Badge(Modifier.align(Alignment.TopEnd)) {
            Icon(JbosIcons.Star, contentDescription = "Favourite", tint = JbosPalette.Text, modifier = Modifier.size(14.dp))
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
