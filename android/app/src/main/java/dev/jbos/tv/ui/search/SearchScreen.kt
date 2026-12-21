package dev.jbos.tv.ui.search

import androidx.compose.runtime.getValue
import dev.jbos.tv.ui.components.JbosInputField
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
 * Search across channels, movies and series. Type with the on-screen keyboard; results appear
 * as you type, in one row per kind. Results respect the categories the user has hidden.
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
    val focusManager = LocalFocusManager.current
    // Down from the box lands on the first result (or recent search), not whatever is under it.
    val firstResult = rememberEntryFocus()

    val toast = rememberToastState()
    Box(Modifier.fillMaxSize().then(if (onBack != null) Modifier.background(JbosPalette.Base) else Modifier)) {
    Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = if (onBack != null) 27.dp else 12.dp)) {
        JbosInputField(
            value = query,
            onValueChange = { vm.query.value = it },
            label = if (sport) "Search sport: a team or a match" else scope.searchLabel,
            placeholder = "Press OK to type",
            doneLabel = "Search",
            // Search closes the keyboard and moves to the results.
            onDone = { if (!firstResult.tryFocus()) focusManager.moveFocus(FocusDirection.Down) },
            modifier = Modifier
                .width(640.dp)
                .onPreviewKeyEvent { event ->
                    // Down lands on the first result (or recent search), not whatever is under the box.
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) firstResult.tryFocus() else false
                }
                .entryFocus(entry),
        )

        when (val state = ui) {
            SearchUi.Idle -> RecentSearches(
                recent, firstResult, onPick = { vm.query.value = it }, onClear = vm::clearRecent,
                hint = if (sport) "Press OK on the box above to type a team, like Arsenal or Lakers. Press OK on a team to follow it: its matches go in My teams."
                else "Press OK on the box above to type a name: a channel, a programme, a film or a series.",
            )
            is SearchUi.Sport -> {
                val r = state.results
                if (r.isEmpty) {
                    Text(
                        "No matches or teams found for “${r.query}”. Replays in hidden categories aren't shown.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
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
            SearchUi.Searching -> LoadingState()
            is SearchUi.Results -> {
                val r = state.results
                if (r.isEmpty) {
                    Text(
                        "Nothing found for “${r.query}”. Results in hidden categories aren't shown.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (r.channels.isNotEmpty()) {
                            item(key = "channels") {
                                ResultRow("Channels (${r.channels.size})", r.channels, firstResult, key = { it.id }) { ch ->
                                    ChannelCard(ch, onClick = { vm.remember(); onPlayChannel(ch) })
                                }
                            }
                        }
                        if (r.programmes.isNotEmpty()) {
                            item(key = "programmes") {
                                ResultRow("On TV (${r.programmes.size})", r.programmes, firstResult.takeIf { r.channels.isEmpty() }, key = { "${it.programme.channelId}:${it.programme.startMs}" }) { hit ->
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
                                ResultRow("Movies (${r.movies.size})", r.movies, firstResult.takeIf { r.channels.isEmpty() && r.programmes.isEmpty() }, key = { it.id }) { m ->
                                    Box(Modifier.width(120.dp)) {
                                        PosterTile(m, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenMovie(m) }, onLongClick = {})
                                    }
                                }
                            }
                        }
                        if (r.series.isNotEmpty()) {
                            item(key = "series") {
                                ResultRow("Series (${r.series.size})", r.series, firstResult.takeIf { r.channels.isEmpty() && r.programmes.isEmpty() && r.movies.isEmpty() }, key = { it.id }) { s ->
                                    Box(Modifier.width(120.dp)) {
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
    ToastHost(toast)
    }
}

@Composable
private fun RecentSearches(recent: List<String>, first: EntryFocus, onPick: (String) -> Unit, onClear: () -> Unit, hint: String) {
    Column(Modifier.padding(top = 24.dp)) {
        if (recent.isEmpty()) {
            Text(
                hint,
                style = MaterialTheme.typography.bodyLarge,
                color = JbosPalette.Secondary,
            )
            return
        }
        Text("Recent searches", style = MaterialTheme.typography.titleSmall, color = JbosPalette.Secondary)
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
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun <T> ResultRow(title: String, items: List<T>, first: EntryFocus?, key: (T) -> Any, card: @Composable (T) -> Unit) {
    val memory = rememberFocusMemory()
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 12.dp))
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
        null -> "Search channels, TV programmes, movies and series"
        ContentType.LIVE -> "Search channels and TV programmes"
        ContentType.MOVIE -> "Search movies"
        ContentType.SERIES -> "Search series"
    }
