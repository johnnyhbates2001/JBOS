package dev.jbos.tv.ui.series

import dev.jbos.tv.ui.components.shownFocused
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import dev.jbos.tv.ui.common.rememberMoved
import dev.jbos.tv.ui.common.trackMoves
import dev.jbos.tv.ui.common.tryRequestFocus
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Episode
import dev.jbos.domain.Series
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.components.PhotoOver
import dev.jbos.tv.ui.components.captionDrop
import dev.jbos.tv.ui.components.photoModel
import dev.jbos.tv.ui.common.DetailSkeleton
import dev.jbos.tv.ui.common.CastRow
import dev.jbos.tv.ui.common.DetailArt
import dev.jbos.tv.ui.common.ExpandablePlot
import dev.jbos.tv.ui.common.stopLeft
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.MetaRow
import dev.jbos.tv.ui.common.PageEnd
import dev.jbos.tv.ui.common.SectionHeader
import dev.jbos.tv.ui.common.TitleArt
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.directorLine
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.qualityBadges
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.components.ArtCard
import dev.jbos.tv.ui.components.ArtFallback
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.JbosTab
import dev.jbos.tv.ui.components.Pill
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.components.focusProgress
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import java.util.Locale

/**
 * A show, laid out like a film's page: full-bleed artwork with the title (TMDB's logo when there
 * is one), meta, the plot and the main button ("Resume S2 E4", "Play S1 E1"), then season tabs
 * and the season's episodes as cards with their stills, titles and plots. Below: the cast and
 * "More like this". Initial focus: the main button. Moving over a season shows its episodes;
 * holding OK (or ☰) on an episode marks it watched.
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
    /** A show from "More like this": open its page. */
    onOpenSeries: (Long) -> Unit = {},
) {
    val vm = jbosViewModel(key = "series-$seriesId") {
        SeriesDetailViewModel(seriesId, catalogRepository, libraryRepository, episodeGuide, traktRepository, traktImport, titleExtras)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val episodeResume by vm.episodeResume.collectAsStateWithLifecycle()
    val watchedIds by vm.watchedIds.collectAsStateWithLifecycle()
    val selectedSeason by vm.selectedSeason.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    val playFocus = remember { FocusRequester() }
    /** Hold OK on an episode: its menu (the episode's code, and the actions). */
    var episodeMenu by remember { mutableStateOf<Pair<String, List<dev.jbos.tv.ui.guide.ChannelMenuAction>>?>(null) }
    val retryFocus = remember { FocusRequester() }
    val seasonEntry = rememberEntryFocus()
    val seasonMemory = rememberFocusMemory()
    val episodeMemory = rememberFocusMemory()
    val episodeEntry = rememberEntryFocus()
    // Once the viewer moves, a late change of the Play button's label mustn't pull focus back to it.
    val moved = rememberMoved()
    // Back from an episode started in the list: focus goes back to that episode, not Play.
    var playedFromList by rememberSaveable { mutableStateOf(false) }
    val returningToEpisode = remember { playedFromList }
    BackHandler(onBack = onBack)

    val series = state.series
    val details = state.details

    if (state.loading && series == null) return DetailSkeleton()
    if (series == null || (details == null && !state.loading)) {
        InitialFocus(retryFocus, key = state.error)
        return MessageState(title = "Couldn't load this series", message = state.error, isError = true) {
            JbosButton("Retry", onClick = vm::load, modifier = Modifier.focusRequester(retryFocus))
            JbosButton("Back", onClick = onBack)
        }
    }

    val target = details?.let { vm.playTarget(it, progress) }
    // The clock, for "ends at": it moves on while the page is open.
    var clock by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); clock = System.currentTimeMillis() } }
    InitialFocus(playFocus, key = target?.label, enabled = !moved.value && !returningToEpisode)
    if (returningToEpisode) {
        LaunchedEffect(Unit) {
            var back = false
            repeat(20) { if (!back) { withFrameNanos { }; back = episodeMemory.entry.tryFocus() } }
            playedFromList = false
            if (back) moved.value = true else playFocus.tryRequestFocus()
        }
    }

    val title = DisplayTitle.of(series.name)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().trackMoves(moved)) {
        DetailArt(
            backdropUrl = extras.backdropUrl ?: details?.backdropUrl,
            posterUrl = series.posterUrl,
            dim = with(density) { scroll.value.toDp().value } / 400f,
        )
        // Room below the focused card for its title and lines.
        dev.jbos.tv.ui.components.EdgeMarginColumn(112.dp, scroll, Modifier.fillMaxSize()) {
            // About the show.
            Column(
                Modifier.padding(start = JbosSpacing.SafeHorizontal, top = 36.dp, end = JbosSpacing.SafeHorizontal).widthIn(max = 640.dp),
            ) {
                TitleArt(title, extras.logoUrl, maxLogoHeight = 96.dp)
                MetaRow(
                    listOfNotNull(
                        series.year?.toString(),
                        details?.seasons?.size?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" },
                        series.rating?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) },
                        (details?.genre ?: series.genre)?.replace(" / ", ", "),
                    ),
                    badges = remember(series.name) { qualityBadges(series.name) },
                    modifier = Modifier.padding(top = 8.dp),
                )
                val credits = listOfNotNull(
                    directorLine(null, extras.directors)?.let { "Created by" to it },
                    (extras.cast.takeIf { it.isNotEmpty() }?.take(6)?.joinToString(", ") { it.name } ?: details?.cast)?.let { "Starring" to it },
                )
                Box(Modifier.padding(top = 6.dp)) {
                    when {
                        state.loading -> Text("Loading episodes…", style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(vertical = 6.dp))
                        state.error != null -> Text("Episodes unavailable: ${state.error}", style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 2, modifier = Modifier.padding(vertical = 6.dp))
                        else -> (details?.plot ?: series.plot)?.let { ExpandablePlot(it, title, maxLines = 2, credits = credits) }
                    }
                }
                // Wider than the text above, but never past the screen's safe edge: the progress on the
                // right gives way when the rating buttons are there too.
                Row(
                    Modifier.padding(top = 12.dp).wrapContentWidth(Alignment.Start, unbounded = true)
                        .widthIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - JbosSpacing.SafeHorizontal * 2)),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (target != null) {
                        JbosButton(
                            target.label,
                            icon = JbosIcons.Play,
                            primary = true,
                            onClick = { playedFromList = false; onPlay(target.episode, target.startPositionMs, series) },
                            modifier = Modifier.focusRequester(playFocus),
                        )
                        // As on a film's page: the episode in progress, from its beginning.
                        if (target.startPositionMs > 0) {
                            JbosButton(
                                "Play from start",
                                icon = JbosIcons.Rewind,
                                onClick = { playedFromList = false; onPlay(target.episode, 0L, series) },
                            )
                        }
                    } else if (state.error != null) {
                        JbosButton("Retry", icon = JbosIcons.Refresh, onClick = vm::load, modifier = Modifier.focusRequester(playFocus))
                    }
                    JbosButton(
                        if (isFavorite) "On your Watchlist" else "Add to Watchlist",
                        icon = if (isFavorite) JbosIcons.Bookmark else JbosIcons.BookmarkOutline,
                        onClick = {
                            val added = vm.toggleFavorite()
                            toast.show(if (added) "Added $title to your Watchlist" else "Removed $title from your Watchlist")
                        },
                        selected = isFavorite,
                        modifier = if (target == null && state.error == null) Modifier.focusRequester(playFocus) else Modifier,
                    )
                    dev.jbos.tv.ui.common.RatingButtons(vm.rating) { toast.show(it) }
                    // Where the user is in the show, beside the button that carries on.
                    val endsAt = target?.let { dev.jbos.tv.ui.movies.endsAt(it.episode.durationSecs, it.remainingMs, clock) }
                    if (target?.progress != null || endsAt != null) {
                        Column(Modifier.weight(1f, fill = false).widthIn(max = 150.dp).padding(start = 4.dp)) {
                            target?.progress?.let { ProgressLine(it) }
                            target?.timeLeft?.let { Text(it, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
                            endsAt?.let { Text(it, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
                        }
                    }
                }
                // Other copies in the user's languages (TODO 48), as chips.
                if (state.versions.size > 1) {
                    Row(
                        Modifier.padding(top = 12.dp).wrapContentWidth(Alignment.Start, unbounded = true),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Versions", style = JbosType.Meta, color = JbosPalette.Tertiary)
                        state.versions.forEachIndexed { index, version ->
                            val current = version.series.id == series.id
                            Pill(
                                listOfNotNull(version.label, version.categoryName).joinToString("  ·  "),
                                selected = current,
                                // Left stops at the first chip, rather than jumping up to Play.
                                modifier = if (index == 0) Modifier.stopLeft() else Modifier,
                                onClick = { if (!current) onOpenVersion(version.series.id) },
                            )
                        }
                    }
                }
            }

            // Seasons: tabs, with what's watched and how to mark it on the right.
            val seasons = details?.seasons.orEmpty()
            val episodes = selectedSeason?.let { details?.episodesIn(it) }.orEmpty()
            val watchedCount = episodes.count { it.id in watchedIds }
            Row(
                Modifier.fillMaxWidth().padding(start = JbosSpacing.SafeHorizontal - 16.dp, end = JbosSpacing.SafeHorizontal, top = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (seasons.size > 1) {
                    LazyRow(
                        modifier = Modifier.weight(1f).restoreFocus(seasonMemory) { seasonEntry.orDefault() },
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(seasons, key = { _, s -> s.number }) { _, season ->
                            val selected = season.number == selectedSeason
                            JbosTab(
                                season.name,
                                selected = selected,
                                onClick = { episodeEntry.tryFocus() },
                                modifier = Modifier
                                    .onFocusChanged { if (it.isFocused) vm.selectedSeason.value = season.number }
                                    .rememberedFocus(seasonMemory, season.number)
                                    .entryFocus(seasonEntry, active = selected),
                            )
                        }
                    }
                } else {
                    Text("Episodes", style = JbosType.RowHeader, modifier = Modifier.weight(1f).padding(start = 16.dp))
                }
                if (episodes.isNotEmpty()) {
                    Text(
                        listOfNotNull(
                            if (watchedCount > 0) "$watchedCount of ${episodes.size} watched" else "${episodes.size} episodes",
                            "Hold OK to mark watched",
                        ).joinToString("  ·  "),
                        style = JbosType.Meta,
                        color = JbosPalette.Tertiary,
                    )
                }
            }
            // Episodes that have aired but this copy lacks (TODO 49).
            val gap = selectedSeason?.let { state.gaps[it] }
            if (gap != null) {
                Row(
                    Modifier.padding(start = JbosSpacing.SafeHorizontal, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("${gap.have} of ${gap.aired} episodes here  ·  missing ${gap.missingLabel}", style = JbosType.Meta, color = JbosPalette.Live)
                    state.gapCopies[gap.season]?.let { copy -> JbosButton(copy.text, onClick = { onOpenVersion(copy.seriesId) }) }
                }
            }
            // The season's episodes; a fresh row (and scroll position) per season.
            key(selectedSeason) {
                val startAt = episodes.indexOfFirst { it.id == progress?.episodeId }.coerceAtLeast(0)
                LazyRow(
                    state = rememberLazyListState(initialFirstVisibleItemIndex = startAt),
                    modifier = Modifier.fillMaxWidth().restoreFocus(episodeMemory) { episodeEntry.orDefault() },
                    contentPadding = PaddingValues(start = JbosSpacing.SafeHorizontal, end = JbosSpacing.SafeHorizontal, top = 10.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(episodes, key = { _, e -> e.id }) { index, episode ->
                        val resume = episodeResume[episode.id]
                        val isCurrent = progress?.episodeId == episode.id
                        val watched = episode.id in watchedIds ||
                            (resume == null && isCurrent && (progress?.resumePoint?.fraction ?: 0f) >= 0.95f)
                        // Hold OK: this episode, everything up to it, or the whole season, watched or not.
                        val toggleWatched = {
                            val upToHere = seasons.filter { s -> s.number < episode.season }.flatMap { s -> details?.episodesIn(s.number).orEmpty() } + episodes.take(index + 1)
                            val seasonDone = episodes.all { it.id in watchedIds }
                            episodeMenu = episode.code to listOfNotNull(
                                dev.jbos.tv.ui.guide.ChannelMenuAction(if (watched) "Mark as not watched" else "✓ Mark as watched") {
                                    episodeMenu = null
                                    val now = vm.toggleWatched(episode)
                                    toast.show(if (now) "✓ Marked ${episode.code} as watched" else "Marked ${episode.code} as not watched")
                                },
                                dev.jbos.tv.ui.guide.ChannelMenuAction("✓ Mark everything up to here as watched") {
                                    episodeMenu = null
                                    vm.setWatched(upToHere, true)
                                    toast.show("✓ Marked everything up to ${episode.code} as watched")
                                }.takeIf { upToHere.size > 1 },
                                dev.jbos.tv.ui.guide.ChannelMenuAction(if (seasonDone) "Mark the season as not watched" else "✓ Mark the season as watched") {
                                    episodeMenu = null
                                    vm.setWatched(episodes, !seasonDone)
                                    toast.show(if (seasonDone) "Marked the season as not watched" else "✓ Marked the season as watched")
                                }.takeIf { episodes.size > 1 },
                            )
                        }
                        EpisodeCard(
                            episode = episode,
                            seriesName = series.name,
                            watched = watched,
                            progress = resume?.fraction,
                            timeLeft = resume?.let { Format.timeLeft(it.positionMs, it.durationMs) },
                            onClick = { playedFromList = true; onPlay(episode, resume?.positionMs ?: 0L, series) },
                            onLongClick = toggleWatched,
                            modifier = Modifier
                                .onMenuKey(toggleWatched)
                                .rememberedFocus(episodeMemory, episode.id)
                                .entryFocus(episodeEntry, active = index == startAt),
                        )
                    }
                    // The missing ones, greyed and not focusable.
                    gap?.missing?.let { missing ->
                        items(missing, key = { "missing-" + it.number }) { m -> MissingEpisodeCard(m.number, m.title) }
                    }
                }
            }

            CastRow(extras.cast, Modifier.padding(top = 18.dp))
            if (extras.moreSeries.isNotEmpty()) {
                SectionHeader("More like this", Modifier.padding(top = 20.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = JbosSpacing.SafeHorizontal, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(extras.moreSeries, key = { it.id }) { other ->
                        PosterCard(other.name, other.posterUrl, onClick = { onOpenSeries(other.id) }, width = 120.dp)
                    }
                }
            }
            PageEnd()
        }
        ToastHost(toast)
        dev.jbos.tv.ui.common.RatePromptDialog(vm.rating) { toast.show(it) }
    }
    episodeMenu?.let { (title, actions) -> dev.jbos.tv.ui.guide.ChannelMenu(name = title, actions = actions, onDismiss = { episodeMenu = null }) }
}

private val EpisodeCardWidth = 260.dp

/**
 * An episode: its still (or a designed fallback), a tick when watched and a bar when partly
 * watched; under it "3 · Fog Bell" (the provider's name without the show and S01E03), the
 * length or time left, and two lines of its plot.
 */
@Composable
private fun EpisodeCard(
    episode: Episode,
    seriesName: String,
    watched: Boolean,
    progress: Float?,
    timeLeft: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused = interaction.shownFocused()
    val p = focusProgress(focused)
    val name = remember(episode.title, seriesName) { DisplayTitle.episode(episode.title, seriesName) }
    val heading = listOfNotNull(episode.number?.toString(), name ?: if (episode.number == null) episode.code else "Episode ${episode.number}")
        .joinToString("  ·  ")
    Column(modifier.width(EpisodeCardWidth).zIndex(if (focused) 1f else 0f)) {
        ArtCard(onClick, onLongClick, interaction, p, Modifier.fillMaxWidth().aspectRatio(16f / 9f), filled = false) {
            PhotoOver(episode.imageUrl) { ArtFallback(name ?: episode.code) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
            if (watched) {
                Text(
                    "✓",
                    style = JbosType.BodyStrong,
                    color = JbosPalette.OnAccent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).background(JbosPalette.Accent, CircleShape).wrapContentWidth(Alignment.CenterHorizontally),
                )
            }
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).padding(10.dp))
        }
        Text(
            heading,
            style = JbosType.BodyStrong,
            color = if (focused) JbosPalette.Text else JbosPalette.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp).captionDrop(p, 4.dp),
        )
        val sub = listOfNotNull(
            timeLeft ?: episode.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
            if (watched && progress == null) "Watched" else null,
        ).joinToString("  ·  ")
        if (sub.isNotEmpty()) Text(sub, style = JbosType.Meta, color = JbosPalette.Tertiary, maxLines = 1, modifier = Modifier.captionDrop(p, 4.dp))
        episode.plot?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp).captionDrop(p, 4.dp))
        }
    }
}

/** An episode that has aired but this copy lacks: a dim outline, not focusable. */
@Composable
private fun MissingEpisodeCard(number: Int, title: String?) {
    Column(Modifier.width(EpisodeCardWidth)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(JbosPalette.Panel.copy(alpha = 0.6f), dev.jbos.tv.ui.theme.JbosShapes.Card),
            contentAlignment = Alignment.Center,
        ) {
            Text("Not in this copy", style = JbosType.Meta, color = JbosPalette.Tertiary)
        }
        Text("$number  ·  ${title ?: "Episode $number"}", style = JbosType.BodyStrong, color = JbosPalette.Tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.size(1.dp))
    }
}
