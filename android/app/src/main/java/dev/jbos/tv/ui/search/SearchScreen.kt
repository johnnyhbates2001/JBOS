package dev.jbos.tv.ui.search

import androidx.compose.runtime.getValue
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
import dev.jbos.tv.ui.theme.JbosType
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.ProgrammeCard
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
) {
    val vm = jbosViewModel(key = "search-" + if (sport) "sport" else (scope?.name ?: "all")) { SearchViewModel(catalogRepository, scope, sport) }
    val followedTeams by vm.followedTeams.collectAsStateWithLifecycle()
    if (onBack != null) BackHandler(onBack = onBack)
    val query by vm.query.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    // Right from the box or the keypad lands on the first result (or recent search).
    val firstResult = rememberEntryFocus()
    val keypad = remember { FocusRequester() }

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
                value = query,
                onChange = { vm.query.value = it },
                first = keypad,
                results = firstResult.orDefault(),
                modifier = Modifier.padding(top = 18.dp),
            )
        }
        Spacer(Modifier.width(36.dp))

        Box(Modifier.weight(1f).fillMaxHeight()) {
        when (val state = ui) {
            SearchUi.Idle -> EmptySearch(
                recent, suggestions, firstResult, onPick = { vm.query.value = it }, onClear = vm::clearRecent,
                onOpen = { item -> if (item is Series) onOpenSeries(item) else if (item is Movie) onOpenMovie(item) },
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
                                    val following = team.key in followedTeams
                                    JbosButton(
                                        (if (following) "★ " else "☆ ") + label,
                                        selected = following,
                                        onClick = {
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
                                    Box(Modifier.width(120.dp)) {
                                        PosterTile(m, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenMovie(m) }, onLongClick = {})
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
                        vm.remember()
                        when (top) {
                            is Movie -> onOpenMovie(top)
                            is Series -> onOpenSeries(top)
                            is Channel -> onPlayChannel(top)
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
                                        .entryFocus(firstResult),
                                )
                            }
                        }
                        if (r.channels.isNotEmpty()) {
                            item(key = "channels") {
                                ResultRow("Channels (${r.channels.size})", r.channels, startOf(0), key = { it.id }) { ch ->
                                    ChannelCard(ch, onClick = { vm.remember(); onPlayChannel(ch) })
                                }
                            }
                        }
                        if (r.programmes.isNotEmpty()) {
                            item(key = "programmes") {
                                ResultRow("On TV (${r.programmes.size})", r.programmes, startOf(1), key = { "${it.programme.channelId}:${it.programme.startMs}" }) { hit ->
                                    ProgrammeCard(hit, onClick = {
                                        vm.remember()
                                        // On now: watch it. Later: say when (reminders may come later).
                                        if (hit.programme.isOnAt(System.currentTimeMillis())) onPlayChannel(hit.channel)
                                        else toast.show(programmeLater(hit))
                                    })
                                }
                            }
                        }
                        if (r.movies.isNotEmpty()) {
                            item(key = "movies") {
                                ResultRow("Films (${r.movies.size})", r.movies, startOf(2), key = { it.id }) { m ->
                                    Box(Modifier.width(112.dp)) {
                                        PosterTile(m, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenMovie(m) }, onLongClick = {})
                                    }
                                }
                            }
                        }
                        if (r.series.isNotEmpty()) {
                            item(key = "series") {
                                ResultRow("TV shows (${r.series.size})", r.series, startOf(3), key = { it.id }) { s ->
                                    Box(Modifier.width(112.dp)) {
                                        PosterTile(s, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenSeries(s) }, onLongClick = {})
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
                Box(Modifier.width(112.dp)) {
                    PosterTile(item, isFavorite = false, progress = null, onClick = { onOpen(item) }, onLongClick = {})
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

/** What the search box says it searches. */
internal val ContentType?.searchLabel: String
    get() = when (this) {
        null -> "Search everything"
        ContentType.LIVE -> "Search channels and TV programmes"
        ContentType.MOVIE -> "Search movies"
        ContentType.SERIES -> "Search series"
    }
