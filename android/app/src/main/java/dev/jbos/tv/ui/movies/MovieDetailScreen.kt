package dev.jbos.tv.ui.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.Movie
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.tv.ui.common.DetailSkeleton
import dev.jbos.tv.ui.common.CastRow
import dev.jbos.tv.ui.common.DetailArt
import dev.jbos.tv.ui.common.ExpandablePlot
import dev.jbos.tv.ui.common.stopLeft
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.common.rememberMoved
import dev.jbos.tv.ui.common.trackMoves
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.MetaRow
import dev.jbos.tv.ui.common.PageEnd
import dev.jbos.tv.ui.common.SectionHeader
import dev.jbos.tv.ui.common.TitleArt
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.directorLine
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.qualityBadges
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.Pill
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import java.util.Locale

/**
 * A film, on full-bleed artwork (details fetched on demand with get_vod_info). The first screen
 * is the title (TMDB's logo when there is one), meta and quality badges, the plot (OK opens it in
 * full), Resume / Play and the other actions, and the other copies of the title as chips. Below,
 * reached by moving down: the cast with photos and "More like this" (TMDB, when the owner has a
 * key). Initial focus: Resume when there is a resume point, else Play. If details fail to load,
 * the film can still be played from the cached catalog entry.
 */
@Composable
fun MovieDetailScreen(
    streamId: Long,
    /** The movie and where to start (0 = beginning). */
    onPlay: (Movie, Long) -> Unit,
    onBack: () -> Unit,
    /** Another copy of the same title was picked: show its page instead. */
    onOpenVersion: (Long) -> Unit = {},
    /** A film from "More like this": open its page. */
    onOpenMovie: (Long) -> Unit = {},
) {
    val vm = jbosViewModel(key = "movie-$streamId") { MovieDetailViewModel(streamId, catalogRepository, libraryRepository, traktRepository, titleExtras) }
    val state by vm.state.collectAsStateWithLifecycle()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val resumePoint by vm.resumePoint.collectAsStateWithLifecycle()
    val isWatched by vm.isWatched.collectAsStateWithLifecycle()
    // The clock, for "ends at": it moves on while the page is open.
    var clock by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); clock = System.currentTimeMillis() } }
    val toast = rememberToastState()
    val playFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    // Once the viewer moves, the resume point arriving late mustn't pull focus back to Play.
    val moved = rememberMoved()

    val movie = state.movie
    val details = state.details

    if (state.loading && movie == null) return DetailSkeleton()
    if (movie == null) {
        InitialFocus(retryFocus, key = state.error)
        return MessageState(title = "Couldn't load this movie", message = state.error, isError = true) {
            JbosButton("Retry", onClick = vm::load, modifier = Modifier.focusRequester(retryFocus))
            JbosButton("Back", onClick = onBack)
        }
    }

    // Re-run when the resume point arrives: it swaps the Play button for Resume.
    InitialFocus(playFocus, key = resumePoint != null, enabled = !moved.value)

    val title = DisplayTitle.of(details?.title ?: movie.name)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().trackMoves(moved)) {
        val screenHeight = maxHeight
        // The artwork stays put while the page scrolls, darkening as the rows come up.
        DetailArt(
            backdropUrl = extras.backdropUrl ?: details?.backdropUrl,
            posterUrl = details?.posterUrl ?: movie.posterUrl,
            dim = with(density) { scroll.value.toDp().value } / 400f,
        )
        val hasRows = extras.cast.isNotEmpty() || extras.moreMovies.isNotEmpty()
        // Room below the focused card for its title and lines.
        dev.jbos.tv.ui.components.EdgeMarginColumn(112.dp, scroll, Modifier.fillMaxSize()) {
            // The first screen: everything about the film, at the bottom left.
            Box(Modifier.fillMaxWidth().height(screenHeight - if (hasRows) 36.dp else 0.dp)) {
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = JbosSpacing.SafeHorizontal, bottom = JbosSpacing.SafeVertical)
                        .widthIn(max = 620.dp),
                ) {
                    TitleArt(title, extras.logoUrl)
                    MetaRow(
                        listOfNotNull(
                            (details?.year ?: movie.year)?.toString(),
                            details?.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
                            // From the start; with a place to resume, the end time goes beside the time left.
                            if (resumePoint == null) endsAt(details?.durationSecs, null, clock) else null,
                            (details?.rating ?: movie.rating)?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) },
                            details?.genre,
                        ),
                        badges = remember(movie.name) { qualityBadges(movie.name) },
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    val credits = listOfNotNull(
                        directorLine(details?.director, extras.directors)?.let { "Directed by" to it },
                        (extras.cast.takeIf { it.isNotEmpty() }?.take(6)?.joinToString(", ") { it.name } ?: details?.cast)?.let { "Starring" to it },
                    )
                    Box(Modifier.padding(top = 8.dp)) {
                        when {
                            state.loading -> Text("Loading details…", style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(vertical = 6.dp))
                            state.error != null -> Text("Details unavailable: ${state.error}", style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 2, modifier = Modifier.padding(vertical = 6.dp))
                            else -> details?.plot?.let { ExpandablePlot(it, title, credits = credits) }
                        }
                    }
                    // Who made it, in one quiet line.
                    credits.firstOrNull()?.let { (label, value) ->
                        Row(Modifier.padding(top = 4.dp)) {
                            Text("$label  ", style = JbosType.Meta, color = JbosPalette.Tertiary)
                            Text(value, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    resumePoint?.let { resume ->
                        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProgressLine(resume.fraction, Modifier.widthIn(max = 220.dp))
                            Text(
                                listOfNotNull(Format.timeLeft(resume.positionMs, resume.durationMs), endsAt(null, resume.durationMs - resume.positionMs, clock)).joinToString(" · "),
                                style = JbosType.Meta,
                                color = JbosPalette.Secondary,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }

                    // Allowed past the text column's width, so a fourth button doesn't wrap.
                    Row(
                        Modifier.padding(top = 16.dp).wrapContentWidth(Alignment.Start, unbounded = true),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        // Centred: the round watched button is taller than the pills.
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val playable = movie.copy(containerExtension = details?.containerExtension ?: movie.containerExtension)
                        val resume = resumePoint
                        // The first button gets the initial focus: Resume when there is a resume point.
                        if (resume != null) {
                            JbosButton(
                                "Resume",
                                icon = JbosIcons.Play,
                                primary = true,
                                onClick = { onPlay(playable, resume.positionMs) },
                                modifier = Modifier.focusRequester(playFocus),
                            )
                            JbosButton("Play from start", icon = JbosIcons.Rewind, onClick = { onPlay(playable, 0L) })
                        } else {
                            JbosButton(
                                "Play",
                                icon = JbosIcons.Play,
                                primary = true,
                                onClick = { onPlay(playable, 0L) },
                                modifier = Modifier.focusRequester(playFocus),
                            )
                        }
                        JbosButton(
                            if (isFavorite) "On your Watchlist" else "Add to Watchlist",
                            icon = if (isFavorite) JbosIcons.Bookmark else JbosIcons.BookmarkOutline,
                            onClick = {
                                val added = vm.toggleFavorite()
                                toast.show(if (added) "Added to your Watchlist" else "Removed from your Watchlist")
                            },
                            selected = isFavorite,
                        )
                        // Watched (a tick on its poster), or not: one round button, as the row is full; focused, it says what it does.
                        dev.jbos.tv.ui.components.JbosIconButton(
                            dev.jbos.tv.ui.components.JbosIcons.Check,
                            if (isWatched) "Watched: OK to unmark" else "Mark as watched",
                            onClick = {
                                val now = vm.toggleWatched()
                                toast.show(if (now) "✓ Marked as watched" else "Marked as not watched")
                            },
                            selected = isWatched,
                            labelOnFocus = true,
                        )
                        dev.jbos.tv.ui.common.RatingButtons(vm.rating) { toast.show(it) }
                        if (state.error != null) JbosButton("Retry details", icon = JbosIcons.Refresh, onClick = vm::load)
                    }

                    // The other copies of this title (language, country, quality), as chips: the
                    // current one is selected; picking another opens it (and remembers the choice).
                    if (state.versions.size > 1) {
                        Row(
                            Modifier.padding(top = 14.dp).wrapContentWidth(Alignment.Start, unbounded = true),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Versions", style = JbosType.Meta, color = JbosPalette.Tertiary)
                            state.versions.forEachIndexed { index, version ->
                                val current = version.movie.id == movie.id
                                Pill(
                                    listOfNotNull(version.label, version.categoryName).joinToString("  ·  "),
                                    selected = current,
                                    // Left stops at the first chip, rather than jumping up to Play.
                                    modifier = if (index == 0) Modifier.stopLeft() else Modifier,
                                    onClick = {
                                        if (!current) {
                                            vm.pickVersion(version)
                                            onOpenVersion(version.movie.id)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Below the fold: the people in it, and films like it that this provider has.
            CastRow(extras.cast, Modifier.padding(top = 8.dp))
            if (extras.moreMovies.isNotEmpty()) {
                SectionHeader("More like this", Modifier.padding(top = 20.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = JbosSpacing.SafeHorizontal, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(extras.moreMovies, key = { it.id }) { other ->
                        PosterCard(other.name, other.posterUrl, onClick = { onOpenMovie(other.id) }, width = 120.dp)
                    }
                }
            }
            if (hasRows) PageEnd()
        }
        ToastHost(toast)
        dev.jbos.tv.ui.common.RatePromptDialog(vm.rating) { toast.show(it) }
    }
}

/** "ends at 23:42": when it would end if started (or resumed, [remainingMs] left) at [now]; null without a length. */
internal fun endsAt(durationSecs: Int?, remainingMs: Long?, now: Long): String? {
    val left = remainingMs?.takeIf { it > 0 } ?: durationSecs?.takeIf { it > 0 }?.let { it * 1000L } ?: return null
    return "ends at " + Format.time(now + left)
}
