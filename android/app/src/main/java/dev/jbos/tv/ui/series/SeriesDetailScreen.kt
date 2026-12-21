package dev.jbos.tv.ui.series

import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Episode
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.theme.JbosPalette
import java.util.Locale

/**
 * A series: details on the left with Continue / Play, seasons and episodes on the right.
 * Initial focus: the main play button. Moving over a season shows its episodes.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SeriesDetailScreen(
    seriesId: Long,
    /** The episode, where to start, and the series (for the player's title). */
    onPlay: (Episode, Long, Series) -> Unit,
    onBack: () -> Unit,
    /** Another copy of the same show was picked: show its page instead. */
    onOpenVersion: (Long) -> Unit = {},
) {
    var showVersions by remember { mutableStateOf(false) }
    val vm = jbosViewModel(key = "series-$seriesId") { SeriesDetailViewModel(seriesId, catalogRepository, libraryRepository, episodeGuide, traktRepository, traktImport) }
    val state by vm.state.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val episodeResume by vm.episodeResume.collectAsStateWithLifecycle()
    val watchedIds by vm.watchedIds.collectAsStateWithLifecycle()
    val selectedSeason by vm.selectedSeason.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    val playFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val seasonEntry = rememberEntryFocus()
    val seasonMemory = rememberFocusMemory()
    val episodeMemory = rememberFocusMemory()
    val episodeEntry = rememberEntryFocus()
    BackHandler(onBack = onBack)

    val series = state.series
    val details = state.details

    if (state.loading && series == null) return LoadingState()
    if (series == null || (details == null && !state.loading)) {
        InitialFocus(retryFocus, key = state.error)
        return MessageState(title = "Couldn't load this series", message = state.error, isError = true) {
            JbosButton("Retry", onClick = vm::load, modifier = Modifier.focusRequester(retryFocus))
            JbosButton("Back", onClick = onBack)
        }
    }

    val target = details?.let { vm.playTarget(it, progress) }
    InitialFocus(playFocus, key = target?.label)

    Box(Modifier.fillMaxSize()) {
        details?.backdropUrl?.let {
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to JbosPalette.Base,
                    0.6f to JbosPalette.Base.copy(alpha = 0.92f),
                    1f to JbosPalette.Base.copy(alpha = 0.75f),
                ),
            ),
        )

        Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 32.dp, top = 32.dp, bottom = 16.dp)) {
            // Left: poster, title, plot, buttons.
            Column(Modifier.width(400.dp).fillMaxHeight()) {
                Row {
                    Box(
                        Modifier.size(width = 120.dp, height = 180.dp).clip(RoundedCornerShape(10.dp)).background(JbosPalette.PanelHigh),
                    ) {
                        series.posterUrl?.let {
                            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.width(20.dp))
                    Column {
                        Text(series.name, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val meta = listOfNotNull(
                            series.year?.toString(),
                            details?.seasons?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" },
                            series.rating?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) },
                        ).joinToString("  ·  ")
                        if (meta.isNotEmpty()) {
                            Text(meta, style = MaterialTheme.typography.titleSmall, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 6.dp))
                        }
                        (details?.genre ?: series.genre)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = JbosPalette.Secondary, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                when {
                    state.loading -> Text("Loading episodes…", color = JbosPalette.Secondary)
                    state.error != null -> Text("Episodes unavailable: ${state.error}", color = JbosPalette.Secondary, maxLines = 2)
                    else -> (details?.plot ?: series.plot)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (target != null) {
                        JbosButton(
                            target.label,
                            onClick = { onPlay(target.episode, target.startPositionMs, series) },
                            modifier = Modifier.focusRequester(playFocus),
                        )
                    } else if (state.error != null) {
                        JbosButton("Retry", onClick = vm::load, modifier = Modifier.focusRequester(playFocus))
                    }
                    JbosButton(
                        if (isFavorite) "★" else "☆  Favourite",
                        onClick = {
                            val added = vm.toggleFavorite()
                            toast.show(if (added) "★ Added ${series.name} to Favourites" else "Removed ${series.name} from Favourites")
                        },
                        selected = isFavorite,
                        modifier = if (target == null && state.error == null) Modifier.focusRequester(playFocus) else Modifier,
                    )
                    dev.jbos.tv.ui.common.RatingButtons(vm.rating) { toast.show(it) }
                    // Other copies in the user's languages (TODO 48), behind a button.
                    if (state.versions.size > 1) {
                        JbosButton("Other versions", onClick = { showVersions = !showVersions }, selected = showVersions)
                    }
                }
                if (showVersions && state.versions.size > 1) {
                    Row(
                        Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        state.versions.forEach { version ->
                            val current = version.series.id == series.id
                            JbosButton(
                                listOfNotNull(version.label, version.categoryName).joinToString("  ·  "),
                                onClick = { if (!current) onOpenVersion(version.series.id) },
                                selected = current,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(32.dp))

            // Right: seasons, then the selected season's episodes.
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val seasons = details?.seasons.orEmpty()
                if (seasons.size > 1) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().restoreFocus(seasonMemory) { seasonEntry.orDefault() },
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
                    ) {
                        itemsIndexed(seasons, key = { _, s -> s.number }) { _, season ->
                            val selected = season.number == selectedSeason
                            JbosButton(
                                season.name,
                                onClick = { episodeEntry.tryFocus() },
                                selected = selected,
                                modifier = Modifier
                                    .onFocusChanged { if (it.isFocused) vm.selectedSeason.value = season.number }
                                    .rememberedFocus(seasonMemory, season.number)
                                    .entryFocus(seasonEntry, active = selected),
                            )
                        }
                    }
                }
                val episodes = selectedSeason?.let { details?.episodesIn(it) }.orEmpty()
                val watchedCount = episodes.count { it.id in watchedIds }
                if (episodes.isNotEmpty()) {
                    Text(
                        (if (watchedCount > 0) "$watchedCount of ${episodes.size} watched  ·  " else "") + "Hold OK (or press ☰) to mark watched",
                        style = MaterialTheme.typography.labelMedium,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                // Episodes that have aired but this copy lacks (TODO 49).
                val gap = selectedSeason?.let { state.gaps[it] }
                if (gap != null) {
                    Text(
                        "${gap.have} of ${gap.aired} episodes here  ·  missing ${gap.missingLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = JbosPalette.Live,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                    state.gapCopies[gap.season]?.let { copy ->
                        JbosButton(copy.text, onClick = { onOpenVersion(copy.seriesId) }, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                // A fresh list (and scroll position) per season.
                key(selectedSeason) {
                    LazyColumn(
                        state = rememberLazyListState(),
                        modifier = Modifier.fillMaxSize().restoreFocus(episodeMemory) { episodeEntry.orDefault() },
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(episodes, key = { _, e -> e.id }) { index, episode ->
                            val resume = episodeResume[episode.id]
                            val isCurrent = progress?.episodeId == episode.id
                            val watched = episode.id in watchedIds
                            val toggleWatched = {
                                val now = vm.toggleWatched(episode)
                                toast.show(if (now) "✓ Marked ${episode.code} as watched" else "Marked ${episode.code} as not watched")
                            }
                            ListItem(
                                onClick = { onPlay(episode, resume?.positionMs ?: 0L, series) },
                                onLongClick = toggleWatched,
                                selected = isCurrent,
                                modifier = Modifier
                                    .onMenuKey(toggleWatched)
                                    .rememberedFocus(episodeMemory, episode.id)
                                    .entryFocus(episodeEntry, active = index == 0),
                            ) {
                                Text(
                                    episode.number?.toString() ?: "•",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.width(32.dp),
                                )
                                Text(
                                    if (watched) "✓" else "",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = JbosPalette.Text,
                                    modifier = Modifier.width(24.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(episode.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val sub = listOfNotNull(
                                        episode.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
                                        resume?.let { Format.timeLeft(it.positionMs, it.durationMs) },
                                        if (resume == null && (watched || (isCurrent && (progress?.resumePoint?.fraction ?: 0f) >= 0.95f))) "Watched" else null,
                                    ).joinToString("  ·  ")
                                    if (sub.isNotEmpty()) {
                                        Text(sub, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.7f))
                                    }
                                    resume?.let {
                                        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).background(JbosPalette.PanelHigh)) {
                                            Box(Modifier.fillMaxWidth(it.fraction).fillMaxHeight().background(JbosPalette.Text))
                                        }
                                    }
                                }
                            }
                        }
                        // The missing ones, greyed and not focusable.
                        gap?.missing?.let { missing ->
                            items(missing.size, key = { "missing-" + missing[it].number }) { i ->
                                val m = missing[i]
                                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                    Text(m.number.toString(), style = MaterialTheme.typography.titleSmall, color = JbosPalette.Tertiary, modifier = Modifier.width(56.dp))
                                    Text(
                                        (m.title ?: "Episode ${m.number}") + "  ·  not in this copy",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = JbosPalette.Tertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        ToastHost(toast)
        dev.jbos.tv.ui.common.RatePromptDialog(vm.rating) { toast.show(it) }
    }
}

