package dev.jbos.tv.ui.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Movie
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.components.BlurredBackdrop
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.components.artRequest
import dev.jbos.tv.ui.components.artScrim
import dev.jbos.tv.ui.components.bottomScrim
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import java.util.Locale

/**
 * Movie details (fetched on demand with get_vod_info), on full-bleed artwork. Initial focus:
 * Resume when there is a resume point, else Play. If details fail to load, the movie can still be
 * played from the cached catalog entry. Other copies of the title (language, country, quality)
 * are listed under Versions.
 */
@Composable
fun MovieDetailScreen(
    streamId: Long,
    /** The movie and where to start (0 = beginning). */
    onPlay: (Movie, Long) -> Unit,
    onBack: () -> Unit,
    /** Another copy of the same title was picked: show its page instead. */
    onOpenVersion: (Long) -> Unit = {},
) {
    val vm = jbosViewModel(key = "movie-$streamId") { MovieDetailViewModel(streamId, catalogRepository, libraryRepository, traktRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    var showVersions by remember { mutableStateOf(false) }
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val resumePoint by vm.resumePoint.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    val playFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    val movie = state.movie
    val details = state.details

    if (state.loading && movie == null) return LoadingState()
    if (movie == null) {
        InitialFocus(retryFocus, key = state.error)
        return MessageState(title = "Couldn't load this movie", message = state.error, isError = true) {
            JbosButton("Retry", onClick = vm::load, modifier = Modifier.focusRequester(retryFocus))
            JbosButton("Back", onClick = onBack)
        }
    }

    // Re-run when the resume point arrives: it swaps the Play button for Resume.
    InitialFocus(playFocus, key = resumePoint != null)

    val poster = details?.posterUrl ?: movie.posterUrl
    val backdrop = details?.backdropUrl
    Box(Modifier.fillMaxSize()) {
        // Full-bleed artwork: the backdrop if the provider has one, else the poster, blurred.
        if (backdrop != null) {
            AsyncImage(
                model = artRequest(context, backdrop),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BlurredBackdrop(poster, dim = 0.35f)
            if (poster != null) {
                AsyncImage(
                    model = poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 96.dp)
                        .size(width = 220.dp, height = 330.dp)
                        .clip(JbosShapes.Panel),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(artScrim()))
        Box(Modifier.fillMaxSize().background(bottomScrim()))

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = JbosSpacing.SafeHorizontal, bottom = JbosSpacing.SafeVertical + 8.dp)
                .widthIn(max = 600.dp),
        ) {
            Text(
                details?.title ?: movie.name,
                style = JbosType.Hero,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                (details?.year ?: movie.year)?.toString(),
                details?.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
                (details?.rating ?: movie.rating)?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) },
                details?.genre,
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) {
                Text(meta, style = JbosType.BodyStrong, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 8.dp))
            }
            Box(Modifier.padding(top = 12.dp)) {
                when {
                    state.loading -> Text("Loading details…", style = JbosType.Body, color = JbosPalette.Secondary)
                    state.error != null -> Text("Details unavailable: ${state.error}", style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 2)
                    else -> details?.plot?.let {
                        Text(it, style = JbosType.Body.copy(fontSize = JbosType.Body.fontSize * 1.1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            resumePoint?.let { resume ->
                Column(Modifier.padding(top = 16.dp).widthIn(max = 320.dp)) {
                    ProgressLine(resume.fraction)
                    Text(
                        Format.timeLeft(resume.positionMs, resume.durationMs),
                        style = JbosType.Meta,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            // Allowed past the text column's width, so a fourth button doesn't wrap.
            Row(
                Modifier.padding(top = 20.dp).wrapContentWidth(Alignment.Start, unbounded = true),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                    if (isFavorite) "Favourite" else "Add to Favourites",
                    icon = if (isFavorite) JbosIcons.Star else JbosIcons.StarOutline,
                    onClick = {
                        val added = vm.toggleFavorite()
                        toast.show(if (added) "★ Added to Favourites" else "Removed from Favourites")
                    },
                    selected = isFavorite,
                )
                dev.jbos.tv.ui.common.RatingButtons(vm.rating) { toast.show(it) }
                if (state.error != null) JbosButton("Retry details", icon = JbosIcons.Refresh, onClick = vm::load)
                // Other copies in the user's languages (TODO 48): JBOS already picked one, so
                // they wait behind a button. Nothing when this is the only copy.
                if (state.versions.size > 1) {
                    JbosButton(
                        "Other versions",
                        onClick = { showVersions = !showVersions },
                        selected = showVersions,
                    )
                }
            }

            // Other copies of this title: language, country or quality.
            if (showVersions && state.versions.size > 1) {
                Text(
                    "Versions",
                    style = JbosType.Meta,
                    color = JbosPalette.Secondary,
                    modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.versions.forEach { version ->
                        val current = version.movie.id == movie.id
                        JbosButton(
                            listOfNotNull(version.label, version.categoryName).joinToString("  ·  "),
                            onClick = {
                                if (!current) {
                                    vm.pickVersion(version)
                                    onOpenVersion(version.movie.id)
                                }
                            },
                            selected = current,
                        )
                    }
                }
            }

            details?.director?.let { Credit("Director", it) }
            details?.cast?.let { Credit("Cast", it) }
        }
        ToastHost(toast)
        dev.jbos.tv.ui.common.RatePromptDialog(vm.rating) { toast.show(it) }
    }
}

@Composable
private fun Credit(label: String, value: String) {
    Row(Modifier.padding(top = 10.dp)) {
        Text("$label  ", style = JbosType.Meta, color = JbosPalette.Tertiary)
        Text(value, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
