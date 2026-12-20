package dev.jbos.tv.ui.player

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer

/**
 * A small, muted live picture for the guide and Home. One decoder at a time: the ExoPlayer is
 * created on the first [play] and released with the composable.
 *
 * Providers often allow a single connection, so call [stop] before opening the full-screen
 * player: it closes the preview's stream at once, not after the navigation animation.
 */
@Stable
class LivePreviewState internal constructor(private val factory: () -> ExoPlayer) {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    private var currentUrl: String? = null

    fun play(url: String) {
        if (url == currentUrl) return
        val p = player ?: factory().also { player = it }
        currentUrl = url
        p.setMediaItem(MediaItem.fromUri(url))
        p.prepare()
        p.play()
    }

    fun stop() {
        currentUrl = null
        player?.run { stop(); clearMediaItems() }
    }

    internal fun release() {
        currentUrl = null
        player?.release()
        player = null
    }
}

@OptIn(UnstableApi::class)
@Composable
fun rememberLivePreview(): LivePreviewState {
    val context = LocalContext.current.applicationContext
    val container = LocalAppContainer.current
    val state = remember {
        LivePreviewState {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(OkHttpDataSource.Factory(container.playerHttpClient).setUserAgent(AppContainer.USER_AGENT)),
                )
                .build()
                .apply {
                    volume = 0f
                    playWhenReady = true
                    // Previews don't need much quality: cap at 720p to save bandwidth and decoder time.
                    trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).build()
                    setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                }
        }
    }
    DisposableEffect(state) { onDispose { state.release() } }
    return state
}

/** Draws the preview's video; nothing until [LivePreviewState.play] has been called. */
@OptIn(UnstableApi::class)
@Composable
fun LivePreviewVideo(state: LivePreviewState, modifier: Modifier = Modifier) {
    val player = state.player ?: return Box(modifier)
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
        modifier = modifier.fillMaxSize(),
    )
}

/** Plays [url] in [state] once it has stayed the same for [delayMs] (focus resting on a channel). */
@Composable
fun PreviewWhenSettled(state: LivePreviewState, url: String?, enabled: Boolean, delayMs: Long = 800) {
    LaunchedEffect(url, enabled) {
        if (!enabled || url == null) {
            state.stop()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(delayMs)
        state.play(url)
    }
}
