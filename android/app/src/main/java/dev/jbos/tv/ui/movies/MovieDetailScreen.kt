package dev.jbos.tv.ui.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.components.BlurredBackdrop
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.artRequest
import dev.jbos.tv.ui.components.artScrim
import dev.jbos.tv.ui.components.bottomScrim
import dev.jbos.tv.ui.player.clock
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import java.util.Locale

/**
 * Movie details (fetched on demand with get_vod_info), on full-bleed artwork. Initial focus:
 * Play. If details fail to load, the movie can still be played from the cached catalog entry.
 */
@Composable
fun MovieDetailScreen(streamId: Long, onPlay: (movie: Movie, startPositionMs: Long) -> Unit, onBack: () -> Unit) {
    val vm = jbosViewModel(key = "movie-$streamId") { MovieDetailViewModel(streamId, catalogRepository, libraryRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resume by vm.resume.collectAsStateWithLifecycle()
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

    InitialFocus(playFocus)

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
                .widthIn(max = 560.dp),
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

            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val playable = movie.copy(containerExtension = details?.containerExtension ?: movie.containerExtension)
                val point = resume
                if (point != null) {
                    JbosButton(
                        "Resume from ${clock(point.positionMs)}",
                        icon = JbosIcons.Play,
                        primary = true,
                        onClick = { onPlay(playable, point.positionMs) },
                        modifier = Modifier.focusRequester(playFocus),
                    )
                    JbosButton("Play from start", onClick = { vm.startOver(); onPlay(playable, 0) }, icon = JbosIcons.Rewind)
                } else {
                    JbosButton(
                        "Play",
                        icon = JbosIcons.Play,
                        primary = true,
                        onClick = { onPlay(playable, 0) },
                        modifier = Modifier.focusRequester(playFocus),
                    )
                }
                if (state.error != null) JbosButton("Retry details", onClick = vm::load, icon = JbosIcons.Refresh)
            }

            details?.director?.let { Credit("Director", it) }
            details?.cast?.let { Credit("Cast", it) }
        }
    }
}

@Composable
private fun Credit(label: String, value: String) {
    Row(Modifier.padding(top = 10.dp)) {
        Text("$label  ", style = JbosType.Meta, color = JbosPalette.Tertiary)
        Text(value, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
