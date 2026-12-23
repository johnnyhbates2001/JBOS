package dev.jbos.tv.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import dev.jbos.tv.ui.components.JbosInputField
import dev.jbos.tv.ui.common.ResultsSkeleton
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.domain.PosterItem
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.guide.ChannelMenu
import dev.jbos.tv.ui.guide.ChannelMenuAction
import dev.jbos.tv.ui.theme.JbosType
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.ProgrammeCard
import dev.jbos.tv.ui.common.rememberProgrammeReminders
import dev.jbos.tv.ui.common.programmeLater
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.movies.PosterTile
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.components.ChannelTile
import dev.jbos.data.repo.labelled

/**
 * Search across channels, movies and series, side by side: the box and a keypad on the left,
 * results on the right as you type (the best match first, large). OK on the box opens the full
 * keyboard instead. With nothing typed: recent searches, and what's trending. Results respect
 * the categories the user has hidden.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SearchScreen(
    entry: EntryFocus,
    onPlayChannel: (Channel) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Series) -> Unit,
    /** Search only movies, only series or only live TV (opened from that section); null for all. */
    scope: ContentType? = null,
    /** Opened on its own (not as a shell section): Back leaves. */
    onBack: (() -> Unit)? = null,
    /** Search sport replays and teams only (from the Sport section); OK on a team follows it. */
    sport: Boolean = false,
    /** Focus the search box when the screen opens (it opened on its own, not as a shell section). */
    focusBoxOnOpen: Boolean = false,
    /** Called before opening a result: the shell then expects focus back on it afterwards. */
    beforeLeave: () -> Unit = {},
    /** Focus went back to the result opened last. */
    onFocusRestored: () -> Unit = {},
) {
    val vm = jbosViewModel(key = "search-" + if (sport) "sport" else (scope?.name ?: "all")) { SearchViewModel(catalogRepository, scope, sport, libraryRepository, traktRepository) }
    val followedTeams by vm.followedTeams.collectAsStateWithLifecycle()
    if (onBack != null) BackHandler(onBack = onBack)
    val query by vm.query.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val movieWatchlist by vm.movieWatchlist.collectAsStateWithLifecycle()
    val seriesWatchlist by vm.seriesWatchlist.collectAsStateWithLifecycle()
    val watchedMovies by vm.watchedMovieIds.collectAsStateWithLifecycle()
    // Hold OK on a film or show: the Watchlist, and watched for films (as in the Movies and Series grids).
    var posterMenu by remember { mutableStateOf<PosterItem?>(null) }
    /** A film or show result: its Watchlist badge and watched tick, and its menu on hold OK. */
    @Composable fun Poster(item: PosterItem, onClick: () -> Unit) = PosterTile(
        item,
        isFavorite = item.id in (if (item is Series) seriesWatchlist else movieWatchlist),
        watched = item !is Series && item.id in watchedMovies,
        progress = null,
        onClick = onClick,
        onLongClick = { posterMenu = item },
    )
    val focusManager = LocalFocusManager.current
    // Right from the box or the keypad lands on the first result (or recent search).
    val firstResult = rememberEntryFocus()
    val keypad = remember { FocusRequester() }
    // Back from a result's page: focus that result again (once), else the box when asked to.
    val reopened = rememberEntryFocus()
    val opened = vm.lastOpened
    LaunchedEffect(Unit) {
        if (opened != null) {
            var back = false
            repeat(15) { if (!back) { withFrameNanos { }; back = reopened.tryFocus() } }
            vm.lastOpened = null
            if (back) { onFocusRestored(); return@LaunchedEffect }
        }
        if (focusBoxOnOpen) repeat(10) { if (entry.tryFocus()) return@LaunchedEffect else withFrameNanos { } }
    }
    /** Opens a result, remembering it (as [key]) so Back returns focus to it. */
    fun leaveFor(key: String, open: () -> Unit) {
        vm.remember()
        vm.lastOpened = key
        beforeLeave()
        open()
    }
    /** On a result card: where focus goes back to after its page. */
    @Composable fun Modifier.reopenTarget(key: String): Modifier = entryFocus(reopened, active = opened == key)

    // A recent search picked, or the list cleared: the button pressed is gone, so focus the
    // first result once there is one (or the box).
    var refocus by remember { mutableIntStateOf(0) }
    var awaitResults by remember { mutableStateOf(false) }
    LaunchedEffect(refocus) {
        if (refocus == 0) return@LaunchedEffect
        if (awaitResults) withTimeoutOrNull(5_000) { snapshotFlow { ui }.first { it is SearchUi.Results || it is SearchUi.Sport } }
        repeat(10) { withFrameNanos { }; if (firstResult.tryFocus()) return@LaunchedEffect }
        entry.tryFocus()
    }
    // Teams followed or not, as pressed, until saved: a quick second OK undoes the first.
    var followPending by remember { mutableStateOf(mapOf<String, Boolean>()) }
    LaunchedEffect(followedTeams) { followPending = followPending.filter { (k, on) -> (k in followedTeams) != on } }
    val toast = rememberToastState()
    Box(Modifier.fillMaxSize().then(if (onBack != null) Modifier.background(JbosPalette.Base) else Modifier)) {
    Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = if (onBack != null) 27.dp else 12.dp)) {
        Column(Modifier.width(KeypadWidth)) {
            JbosInputField(
                value = query,
                onValueChange = { vm.query.value = it },
                label = if (sport) "Search sport: a team or a match" else scope.searchLabel,
                placeholder = "Type below, or OK for a keyboard",
                doneLabel = "Search",
                // Search closes the keyboard and moves to the results.
                onDone = { if (!firstResult.tryFocus()) focusManager.moveFocus(FocusDirection.Right) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> runCatching { keypad.requestFocus() }.isSuccess
                            Key.DirectionRight -> firstResult.tryFocus()
                            else -> false
                        }
                    }
                    .entryFocus(entry),
            )
            SearchKeypad(
                onEdit = { edit -> vm.query.update(edit) },
                first = keypad,
                results = firstResult.orDefault(),
                modifier = Modifier.padding(top = 18.dp),
            )
        }
        Spacer(Modifier.width(36.dp))

        Box(Modifier.weight(1f).fillMaxHeight()) {
        when (val state = ui) {
            SearchUi.Idle -> EmptySearch(
                recent, suggestions, firstResult, onPick = { vm.query.value = it; awaitResults = true; refocus++ }, onClear = { vm.clearRecent(); awaitResults = false; refocus++ },
                onOpen = { item -> leaveFor(resultKey(item)) { if (item is Series) onOpenSeries(item) else if (item is Movie) onOpenMovie(item) } },
                reopen = reopened, opened = opened,
                poster = { item, open -> Poster(item, open) },
                hint = if (sport) "Type a team, like Arsenal or Lakers. OK on a team follows it: its matches go in My teams."
                else "Type a channel, a programme, a film or a series.",
            )
            is SearchUi.Sport -> {
                val r = state.results
                if (r.isEmpty) {
                    Text(
                        "No matches or teams found for “${r.query}”. Replays in hidden categories aren't shown.",
                        style = JbosType.Body,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (r.teams.isNotEmpty()) {
                            item(key = "teams") {
                                ResultRow("Teams: OK to follow", r.teams.labelled(), firstResult, key = { it.first.key }) { (team, label) ->
                                    val following = followPending[team.key] ?: (team.key in followedTeams)
                                    JbosButton(
                                        (if (following) "★ " else "☆ ") + label,
                                        selected = following,
                                        onClick = {
                                            followPending = followPending + (team.key to !following)
                                            vm.setTeamFollowed(team.key, !following)
                                            toast.show(if (following) "Stopped following $label" else "★ Following $label: its matches are in My teams")
                                        },
                                    )
                                }
                            }
                        }
                        if (r.games.isNotEmpty()) {
                            item(key = "games") {
                                ResultRow("Matches (${r.games.size})", r.games, firstResult.takeIf { r.teams.isEmpty() }, key = { it.id }) { m ->
                                    Box(Modifier.width(120.dp).reopenTarget(resultKey(m))) {
                                        PosterTile(m, isFavorite = false, progress = null, onClick = { leaveFor(resultKey(m)) { onOpenMovie(m) } }, onLongClick = {})
                                    }
                                }
                            }
                        }
                    }
                }
            }
            SearchUi.Searching -> ResultsSkeleton()
            is SearchUi.Results -> {
                val r = state.results
                if (r.isEmpty) {
                    Text(
                        "Nothing found for “${r.query}”. Results in hidden categories aren't shown.",
                        style = JbosType.Body,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    val top = topResult(r)
                    // Down from the top result goes to the start of the row under it, not the card under its middle.
                    val rowStart = rememberEntryFocus()
                    val firstRow = listOf(r.channels, r.programmes, r.movies, r.series).indexOfFirst { it.isNotEmpty() }
                    fun startOf(row: Int): EntryFocus? = if (row != firstRow) null else if (top == null) firstResult else rowStart
                    val openTop: () -> Unit = {
                        leaveFor(TOP_KEY) {
                            when (top) {
                                is Movie -> onOpenMovie(top)
                                is Series -> onOpenSeries(top)
                                is Channel -> onPlayChannel(top)
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp, end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (top != null) {
                            item(key = "top") {
                                TopResultCard(
                                    top,
                                    onClick = openTop,
                                    modifier = Modifier
                                        .padding(start = 8.dp, top = 6.dp, bottom = 6.dp)
                                        .focusProperties { down = rowStart.orDefault() }
                                        .entryFocus(firstResult)
                                        .reopenTarget(TOP_KEY),
                                )
                            }
                        }
                        if (r.channels.isNotEmpty()) {
                            item(key = "channels") {
                                ResultRow("Channels (${r.channels.size})", r.channels, startOf(0), key = { it.id }) { ch ->
                                    Box(Modifier.reopenTarget("c${ch.id}")) { ChannelCard(ch, onClick = { leaveFor("c${ch.id}") { onPlayChannel(ch) } }) }
                                }
                            }
                        }
                        if (r.programmes.isNotEmpty()) {
                            item(key = "programmes") {
                                val reminders = rememberProgrammeReminders { toast.show(it) }
                                ResultRow("On TV (${r.programmes.size})", r.programmes, startOf(1), key = { "${it.programme.channelId}:${it.programme.startMs}" }) { hit ->
                                    val pKey = "p${hit.programme.channelId}:${hit.programme.startMs}"
                                    Box(Modifier.reopenTarget(pKey)) { ProgrammeCard(hit, onClick = {
                                        vm.remember()
                                        // On now: watch it. Later: a reminder as it starts (OK again clears it).
                                        val now = System.currentTimeMillis()
                                        if (hit.programme.isOnAt(now)) leaveFor(pKey) { onPlayChannel(hit.channel) }
                                        else if (hit.programme.stopMs <= now) toast.show("“${hit.programme.title}” has finished")
                                        else reminders.toggle(hit)
                                    }, reminded = reminders.isSet(hit)) }
                                }
                            }
                        }
                        if (r.movies.isNotEmpty()) {
                            item(key = "movies") {
                                ResultRow("Films (${r.movies.size})", r.movies, startOf(2), key = { it.id }) { m ->
                                    Box(Modifier.width(112.dp).reopenTarget(resultKey(m))) {
                                        Poster(m) { leaveFor(resultKey(m)) { onOpenMovie(m) } }
                                    }
                                }
                            }
                        }
                        if (r.series.isNotEmpty()) {
                            item(key = "series") {
                                ResultRow("TV shows (${r.series.size})", r.series, startOf(3), key = { it.id }) { s ->
                                    Box(Modifier.width(112.dp).reopenTarget(resultKey(s))) {
                                        Poster(s) { leaveFor(resultKey(s)) { onOpenSeries(s) } }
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
    posterMenu?.let { item ->
        val title = DisplayTitle.of(item.name)
        val onList = vm.onWatchlist(item)
        val watched = item !is Series && item.id in watchedMovies
        ChannelMenu(
            name = title,
            actions = listOfNotNull(
                ChannelMenuAction(if (onList) "Remove from Watchlist" else "Add to Watchlist") {
                    posterMenu = null
                    val added = vm.toggleWatchlist(item)
                    toast.show(if (added) "Added $title to your Watchlist" else "Removed $title from your Watchlist", undo = if (added) null else { { vm.undoWatchlistRemoval(item) } })
                },
                ChannelMenuAction(if (watched) "Mark as not watched" else "✓ Mark as watched") {
                    posterMenu = null
                    vm.setWatched(item, !watched)
                    toast.show(if (watched) "Marked $title as not watched" else "✓ Marked $title as watched")
                }.takeIf { item !is Series },
            ),
            onDismiss = { posterMenu = null },
        )
    }
    ToastHost(toast)
    }
}

/** Nothing typed: recent searches to pick again, and a row of trending (or new) titles. */
@Composable
private fun EmptySearch(
    recent: List<String>,
    suggestions: Suggestions,
    first: EntryFocus,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
    onOpen: (PosterItem) -> Unit,
    hint: String,
    /** Draws a title's poster (with its badges and menu). */
    poster: @Composable (PosterItem, () -> Unit) -> Unit,
    /** Where focus returns after a title's page, and the title opened last. */
    reopen: EntryFocus? = null,
    opened: String? = null,
) {
    Column {
        if (recent.isEmpty() && suggestions.items.isEmpty()) {
            Text(hint, style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 12.dp))
            return
        }
        if (recent.isNotEmpty()) {
            Text("Recent searches", style = JbosType.RowHeader, color = JbosPalette.Secondary)
            LazyRow(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
            ) {
                itemsIndexed(recent) { i, q ->
                    JbosButton(q, onClick = { onPick(q) }, modifier = if (i == 0) Modifier.entryFocus(first) else Modifier)
                }
                item { JbosButton("Clear", onClick = onClear) }
            }
        }
        if (suggestions.items.isNotEmpty()) {
            ResultRow(suggestions.title, suggestions.items, first.takeIf { recent.isEmpty() }, key = { (if (it is Series) "s" else "m") + it.id }) { item ->
                Box(Modifier.width(112.dp).then(if (reopen != null) Modifier.entryFocus(reopen, active = opened == resultKey(item)) else Modifier)) {
                    poster(item) { onOpen(item) }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun <T> ResultRow(title: String, items: List<T>, first: EntryFocus?, key: (T) -> Any, card: @Composable (T) -> Unit) {
    val memory = rememberFocusMemory()
    Column {
        Text(title, style = JbosType.RowHeader, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 12.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth().restoreFocus(memory),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            // Room for the focus scale-up.
            contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
        ) {
            itemsIndexed(items, key = { _, it -> key(it) }) { index, item ->
                Box((if (first != null && index == 0) Modifier.entryFocus(first) else Modifier).rememberedFocus(memory, key(item))) { card(item) }
            }
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, onClick: () -> Unit) {
    ChannelTile(name = channel.name, logoUrl = channel.logoUrl, onClick = onClick, number = channel.number, width = 200.dp)
}

/** A result's key for returning focus to it: "m12" for a film, "s34" for a series. */
private fun resultKey(item: PosterItem): String = (if (item is Series) "s" else "m") + item.id

private const val TOP_KEY = "top"

/** What the search box says it searches. */
internal val ContentType?.searchLabel: String
    get() = when (this) {
        null -> "Search everything"
        ContentType.LIVE -> "Search channels and TV programmes"
        ContentType.MOVIE -> "Search movies"
        ContentType.SERIES -> "Search series"
    }
