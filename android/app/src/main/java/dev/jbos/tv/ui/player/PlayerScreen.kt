package dev.jbos.tv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.theme.JbosPalette
import kotlinx.coroutines.delay

/**
 * Full-screen player.
 *
 * Remote mapping (overlay hidden):
 *  - Live:   Up/Down or CH+/CH- = previous/next channel in the category · Select = info + controls
 *  - Movies: Left/Right = seek ∓10 s · FF/RW = ∓30 s · Select = controls
 *  - Both:   Play/Pause key = toggle · Menu (≡) = audio tracks · Back = leave
 * With the overlay visible, the D-pad moves between its buttons and Back hides it.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(route: PlayerRoute, onExit: () -> Unit) {
    val vm = jbosViewModel(key = "player-${route.kind}-${route.streamId}") {
        PlayerViewModel(app, route, catalogRepository, playerHttpClient, epgRepository, libraryRepository, appScope)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    val rootFocus = remember { FocusRequester() }
    val primaryControlFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    var controlsVisible by remember { mutableStateOf(false) }
    var bannerVisible by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var infoExpanded by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(0L) }

    fun showControls() {
        controlsVisible = true
        lastInteraction = System.currentTimeMillis()
    }

    // ---- Focus: root when nothing is shown; controls / retry when they are ----
    InitialFocus(rootFocus, key = controlsVisible to (state.error != null), enabled = !controlsVisible && state.error == null)
    InitialFocus(primaryControlFocus, key = controlsVisible, enabled = controlsVisible && state.error == null)
    InitialFocus(retryFocus, key = state.error, enabled = state.error != null)

    // Auto-hide controls after 5 s without input (playback only, not while paused on a movie).
    LaunchedEffect(controlsVisible, lastInteraction, state.isPlaying) {
        if (controlsVisible && (state.isPlaying || state.isLive)) {
            delay(5_000)
            controlsVisible = false
        }
    }
    // Flash the channel banner on every channel change.
    LaunchedEffect(state.channelChangeCount) {
        if (state.isLive && state.channelChangeCount > 0) {
            bannerVisible = true
            delay(4_000)
            bannerVisible = false
        }
    }
    LaunchedEffect(state.error) { if (state.error != null) controlsVisible = false }

    // Pause when the app goes to the background (Home button), resume when it returns.
    DisposableEffect(lifecycleOwner) {
        var wasPlaying = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> { wasPlaying = vm.player.playWhenReady; vm.player.pause(); vm.saveProgress() }
                Lifecycle.Event.ON_START -> if (wasPlaying) {
                    if (state.isLive) vm.player.seekToDefaultPosition() // jump back to the live edge
                    vm.player.play()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var exiting by remember { mutableStateOf(false) }
    fun handleBack() {
        if (exiting) return
        if (controlsVisible) {
            controlsVisible = false
        } else {
            exiting = true // stop the focus guard so the previous screen can take focus
            onExit()
        }
    }
    // Fallback for when no Compose node has focus; normally Back is handled in onPreviewKeyEvent below.
    BackHandler(onBack = ::handleBack)

    // Focus guard: on a TV, losing focus means the remote stops working. Whenever nothing inside the
    // player is focused (e.g. a focused button disappeared while zapping), take focus back.
    var playerHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(playerHasFocus, controlsVisible, state.error, exiting) {
        val isCurrentScreen = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (!playerHasFocus && !exiting && isCurrentScreen) {
            delay(100)
            when {
                state.error != null -> retryFocus.tryRequestFocus()
                controlsVisible -> primaryControlFocus.tryRequestFocus()
                else -> rootFocus.tryRequestFocus()
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onFocusChanged { playerHasFocus = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) lastInteraction = System.currentTimeMillis()
                // Handle Back here, before any child (or Compose's own focus handling) can swallow it.
                if (it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    if (it.type == KeyEventType.KeyUp) handleBack()
                    return@onPreviewKeyEvent true
                }
                false
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val hasError = state.error != null
                when (event.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP ->
                        if (state.isLive) { vm.zap(+1); true } else false
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN ->
                        if (state.isLive) { vm.zap(-1); true } else false
                    // Up = next channel, as on most set-top boxes.
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> when {
                        state.isLive -> { vm.zap(+1); true }
                        !controlsVisible && !hasError -> { showControls(); true }
                        else -> false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> when {
                        state.isLive -> { vm.zap(-1); true }
                        !controlsVisible && !hasError -> { showControls(); true }
                        else -> false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> if (!controlsVisible && !hasError && !state.isLive) { vm.seekBy(-10_000); true } else false
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> if (!controlsVisible && !hasError && !state.isLive) { vm.seekBy(10_000); true } else false
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> { vm.seekBy(-30_000); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { vm.seekBy(30_000); true }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        vm.togglePlayPause(); vm.saveProgress(); showControls(); true
                    }
                    AndroidKeyEvent.KEYCODE_MENU -> { showTracks = true; true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER ->
                        if (!controlsVisible && !hasError) {
                            showControls()
                            if (state.isLive) bannerVisible = true
                            true
                        } else false
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable(),
    ) {
        // The video surface: Media3's classic View, hosted in Compose. Its own controller is
        // disabled; we draw TV-friendly controls in Compose instead.
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    // PlayerView's internal views must never take focus from Compose.
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    player = vm.player
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        if (state.isBuffering && state.error == null) {
            CircularProgressIndicator(color = JbosPalette.Text, modifier = Modifier.align(Alignment.Center).size(56.dp))
        }

        val overlayVisible = state.error == null && (controlsVisible || (state.isLive && bannerVisible))
        AnimatedVisibility(visible = overlayVisible, enter = fadeIn(), exit = fadeOut()) { PlayerScrim() }

        // Bottom glass bar: film controls, or the live channel bar (also flashed on channel change).
        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (state.isLive) {
                LiveBar(
                    state = state,
                    showActions = controlsVisible,
                    primaryFocus = primaryControlFocus,
                    infoExpanded = infoExpanded,
                    onGuide = { exiting = true; onExit() },
                    onTracks = { showTracks = true },
                    onInfo = { infoExpanded = !infoExpanded; showControls() },
                    favourite = state.favourite,
                    onToggleFavourite = { vm.toggleFavourite(); showControls() },
                )
            } else {
                FilmBar(state = state, vm = vm, primaryFocus = primaryControlFocus, onTracks = { showTracks = true })
            }
        }

        state.error?.let { err ->
            PlayerErrorPanel(state, err, retryFocus, onRetry = vm::retry, onBack = onExit)
        }
    }

    if (showTracks) {
        AudioTrackDialog(
            options = state.audioTracks,
            onSelect = { vm.selectAudioTrack(it); showTracks = false },
            onDismiss = { showTracks = false },
        )
    }
}
