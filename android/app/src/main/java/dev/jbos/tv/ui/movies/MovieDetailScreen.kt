package dev.jbos.tv.ui.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Movie
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.theme.JbosColors
import java.util.Locale

/**
 * Movie details (fetched on demand with get_vod_info). Initial focus: Play.
 * If details fail to load, the movie can still be played from the cached catalog entry.
 */
@Composable
fun MovieDetailScreen(streamId: Long, onPlay: (Movie) -> Unit, onBack: () -> Unit) {
    val vm = jbosViewModel(key = "movie-$streamId") { MovieDetailViewModel(streamId, catalogRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val playFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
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

    Box(Modifier.fillMaxSize()) {
        details?.backdropUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Darken the backdrop so text stays readable.
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to JbosColors.Background,
                    0.55f to JbosColors.Background.copy(alpha = 0.85f),
                    1f to Color.Transparent,
                ),
            ),
        )

        Row(
            Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 200.dp, height = 300.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(JbosColors.SurfaceHigh),
            ) {
                (details?.posterUrl ?: movie.posterUrl)?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(40.dp))
            Column(Modifier.widthIn(max = 560.dp)) {
                Text(
                    details?.title ?: movie.name,
                    style = MaterialTheme.typography.displaySmall,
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
                    Text(meta, style = MaterialTheme.typography.titleSmall, color = JbosColors.Muted, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(16.dp))
                when {
                    state.loading -> Text("Loading details…", color = JbosColors.Muted)
                    state.error != null -> Text("Details unavailable: ${state.error}", color = JbosColors.Muted, maxLines = 2)
                    else -> details?.plot?.let {
                        Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                }
                details?.director?.let { Credit("Director", it) }
                details?.cast?.let { Credit("Cast", it) }

                Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    JbosButton("▶  Play", onClick = {
                        onPlay(movie.copy(containerExtension = details?.containerExtension ?: movie.containerExtension))
                    }, modifier = Modifier.focusRequester(playFocus))
                    if (state.error != null) JbosButton("Retry details", onClick = vm::load)
                }
            }
        }
    }
}

@Composable
private fun Credit(label: String, value: String) {
    Row(Modifier.padding(top = 10.dp)) {
        Text("$label  ", style = MaterialTheme.typography.bodyMedium, color = JbosColors.Muted)
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
