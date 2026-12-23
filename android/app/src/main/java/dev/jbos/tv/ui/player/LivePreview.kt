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
import androidx.media3.ui.PlayerView
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import kotlinx.coroutines.flow.filter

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

    /**
     * Gives up the player while it keeps playing [url], for the full-screen player to take over
     * (TODO 38). Null when the preview isn't playing [url] (then it is stopped instead).
     */
    fun handOver(url: String?): ExoPlayer? {
        val p = player
        if (p == null || url == null || url != currentUrl || p.playbackState == androidx.media3.common.Player.STATE_IDLE) {
            stop()
            return null
        }
        player = null
        currentUrl = null
        return p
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
                    DefaultMediaSourceFactory(OkHttpDataSource.Factory(container.playerHttpClient).setUserAgent(AppContainer.USER_AGENT)).setSubtitleParserFactory(SafeSubtitleParserFactory()),
                )
                // The live buffer settings: starts sooner, and hands over well to full screen.
                .setLoadControl(PlayerViewModel.liveLoadControl())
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

/**
 * Carries a preview's player from the guide to the full-screen player, so OK doesn't reopen the
 * stream (TODO 38). Keyed by channel; released if nobody takes it within [TIMEOUT_MS], so the
 * provider connection is never held by a player nobody shows.
 */
class PreviewHandoff {
    private var pending: Pair<Long, ExoPlayer>? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val expire = Runnable { take(-1) }

    fun put(channelId: Long, player: ExoPlayer) {
        take(-1) // drop an older one
        pending = channelId to player
        handler.postDelayed(expire, TIMEOUT_MS)
    }

    /** The preview player of [channelId], or null; anything else waiting is released. */
    fun take(channelId: Long): ExoPlayer? {
        handler.removeCallbacks(expire)
        val (id, player) = pending ?: return null
        pending = null
        if (id == channelId) return player
        player.release()
        return null
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

/** Draws the preview's video; nothing until [LivePreviewState.play] has been called. */
@OptIn(UnstableApi::class)
@Composable
fun LivePreviewVideo(state: LivePreviewState, modifier: Modifier = Modifier) {
    val player = state.player ?: return Box(modifier)
    AndroidView(
        factory = { ctx ->
            // Robolectric can't draw a TextureView: tests get the plain (SurfaceView) one.
            val view = if (android.os.Build.FINGERPRINT == "robolectric") {
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            } else {
                android.view.LayoutInflater.from(ctx).inflate(dev.jbos.tv.R.layout.live_preview_view, null) as PlayerView
            }
            view.apply {
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * The sleep timer running out, for a preview on Home or in the guide: unless a key was pressed
 * lately, since someone still browsing is awake (they see no "Still watching?" here).
 */
@Composable
fun rememberSleepStop(): kotlinx.coroutines.flow.Flow<Unit> {
    val container = dev.jbos.tv.ui.common.LocalAppContainer.current
    return androidx.compose.runtime.remember(container) {
        container.sleepTimer.timeUp.filter { System.currentTimeMillis() - container.lastKeyAtMs > SleepTimer.WARNING_MS }
    }
}

/**
 * Plays [url] in [state] once it has stayed the same for [delayMs] (focus resting on a channel).
 * The preview holds a provider connection, so it stops while the app isn't on screen (Home
 * pressed, the screensaver) and after [maxMs] on the same channel: a muted picture left on all
 * night would hold it, and the bandwidth, for nobody. Moving focus, or coming back, starts it again.
 */
@Composable
fun PreviewWhenSettled(
    state: LivePreviewState,
    url: String?,
    enabled: Boolean,
    delayMs: Long = 800,
    maxMs: Long = PREVIEW_MAX_MS,
    /** The sleep timer running out (set in a player, then Back to here): the preview stops too. */
    stopOn: kotlinx.coroutines.flow.Flow<Unit>? = null,
) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Counts returns to the screen. Nothing recomposes while the app is out of sight, so an on/off
    // flag would go false and back to true unseen, and the preview stay stopped; a count changes.
    var starts by remember { mutableStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                // Stopped here, not by recomposing (see above).
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> state.stop()
                androidx.lifecycle.Lifecycle.Event.ON_START -> starts++
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (stopOn != null) {
        LaunchedEffect(stopOn) {
            stopOn.collect {
                dev.jbos.data.log.JbosLog.i("LivePreview", "Sleep timer ran out: stopping the preview")
                state.stop()
            }
        }
    }
    LaunchedEffect(url, enabled, starts) {
        val onScreen = { lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
        if (!enabled || url == null || !onScreen()) {
            state.stop()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(delayMs)
        if (!onScreen()) return@LaunchedEffect // Home pressed while settling: ON_START starts it again
        state.play(url)
        kotlinx.coroutines.delay(maxMs)
        dev.jbos.data.log.JbosLog.i("LivePreview", "Preview on for ${maxMs / 60_000} min with focus on the same channel: stopping it")
        state.stop()
    }
}

/** How long a preview plays with focus resting on one channel before it stops. */
const val PREVIEW_MAX_MS = 10 * 60_000L
