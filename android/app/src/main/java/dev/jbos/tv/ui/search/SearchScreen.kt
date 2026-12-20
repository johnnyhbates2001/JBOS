package dev.jbos.tv.ui.search

import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.ToastHost
import androidx.compose.foundation.layout.Spacer
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.movies.PosterCard
import dev.jbos.tv.ui.theme.JbosPalette
import androidx.compose.material3.Text as M3Text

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
) {
    val vm = jbosViewModel { SearchViewModel(catalogRepository) }
    val query by vm.query.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    // Down from the box lands on the first result (or recent search), not whatever is under it.
    val firstResult = rememberEntryFocus()

    val toast = rememberToastState()
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 12.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            label = { M3Text("Search channels, TV programmes, movies and series") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            // "Search" on the keyboard closes it and moves to the results.
            keyboardActions = KeyboardActions(onSearch = { focusManager.moveFocus(FocusDirection.Down) }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = JbosPalette.Text,
                unfocusedTextColor = JbosPalette.Text,
                focusedBorderColor = JbosPalette.Focus,
                unfocusedBorderColor = JbosPalette.PanelHigh,
                focusedLabelColor = JbosPalette.Focus,
                unfocusedLabelColor = JbosPalette.Secondary,
                cursorColor = JbosPalette.Text,
                focusedContainerColor = JbosPalette.Panel,
                unfocusedContainerColor = JbosPalette.Panel,
            ),
            modifier = Modifier
                .width(640.dp)
                // A one-line box has no use for Up/Down, and the text field would otherwise keep
                // them (it only lets go for some remotes): always move focus.
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> { if (!firstResult.tryFocus()) focusManager.moveFocus(FocusDirection.Down); true }
                        Key.DirectionUp -> { focusManager.moveFocus(FocusDirection.Up); true }
                        else -> false
                    }
                }
                .entryFocus(entry),
        )

        when (val state = ui) {
            SearchUi.Idle -> RecentSearches(recent, firstResult, onPick = { vm.query.value = it }, onClear = vm::clearRecent)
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
                                        else toast.show("${hit.programme.title} is on ${hit.channel.name} ${whenText(hit.programme)}")
                                    })
                                }
                            }
                        }
                        if (r.movies.isNotEmpty()) {
                            item(key = "movies") {
                                ResultRow("Movies (${r.movies.size})", r.movies, firstResult.takeIf { r.channels.isEmpty() && r.programmes.isEmpty() }, key = { it.id }) { m ->
                                    Box(Modifier.width(120.dp)) {
                                        PosterCard(m, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenMovie(m) }, onLongClick = {})
                                    }
                                }
                            }
                        }
                        if (r.series.isNotEmpty()) {
                            item(key = "series") {
                                ResultRow("Series (${r.series.size})", r.series, firstResult.takeIf { r.channels.isEmpty() && r.programmes.isEmpty() && r.movies.isEmpty() }, key = { it.id }) { s ->
                                    Box(Modifier.width(120.dp)) {
                                        PosterCard(s, isFavorite = false, progress = null, onClick = { vm.remember(); onOpenSeries(s) }, onLongClick = {})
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
private fun RecentSearches(recent: List<String>, first: EntryFocus, onPick: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        if (recent.isEmpty()) {
            Text(
                "Select the box above and type a name: a channel, a programme, a film or a series.",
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

/** "now, until 21:30", "at 20:00" or "Tomorrow at 20:00". */
private fun whenText(p: EpgProgramme): String {
    val now = System.currentTimeMillis()
    if (p.isOnAt(now)) return "now, until ${Format.time(p.stopMs)}"
    return (Format.relativeDay(p.startMs)?.let { "$it " } ?: "") + "at ${Format.time(p.startMs)}"
}

/** A guide programme: its title, the channel, and when ("Now" in the accent colour). */
@Composable
private fun ProgrammeCard(hit: ProgrammeHit, onClick: () -> Unit) {
    val p = hit.programme
    val onNow = p.isOnAt(System.currentTimeMillis())
    Card(
        onClick = onClick,
        modifier = Modifier.size(width = 260.dp, height = 112.dp),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, JbosPalette.Focus), shape = RoundedCornerShape(10.dp)),
        ),
        colors = CardDefaults.colors(containerColor = JbosPalette.PanelHigh),
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Text(
                if (onNow) "● Now, until ${Format.time(p.stopMs)}" else (Format.relativeDay(p.startMs)?.let { "$it " } ?: "") + Format.timeRange(p.startMs, p.stopMs),
                style = MaterialTheme.typography.labelMedium,
                color = if (onNow) JbosPalette.Text else JbosPalette.Secondary,
                maxLines = 1,
            )
            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.weight(1f))
            Text(hit.channel.name, style = MaterialTheme.typography.bodySmall, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.size(width = 200.dp, height = 112.dp),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, JbosPalette.Focus), shape = RoundedCornerShape(10.dp)),
        ),
        colors = CardDefaults.colors(containerColor = JbosPalette.PanelHigh),
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                channel.logoUrl?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(48.dp))
                }
            }
            Text(
                channel.name,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
