package dev.jbos.tv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import dev.jbos.data.store.PictureMode
import dev.jbos.data.store.SubtitleSize
import dev.jbos.domain.rules.SubtitleLanguage
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.media3.common.text.Cue
import androidx.tv.material3.Text
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIconButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.rememberMinuteClock
import dev.jbos.tv.ui.components.GlassPanel
import dev.jbos.tv.ui.components.LiveBadge
import dev.jbos.tv.ui.components.ProgressLine
import dev.jbos.tv.ui.theme.JbosShapes
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType
import androidx.compose.foundation.border
import androidx.tv.material3.Icon
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.theme.JbosPalette
import kotlinx.coroutines.delay

/**
 * Full-screen player.
 *
 * Remote mapping (overlay hidden):
 *  - Live:   Up/Down or CH+/CH- = previous/next channel in the category · Left = back to the
 *            previous channel (again to return) · Select = the channel list over the picture
 *            (Up/Down, OK tunes, Left = categories, Back closes) · Right = banner + controls
 *  - Movies: Left/Right = skip (10 s, growing with quick repeated presses; one seek after the
 *            last press) · Rewind/Fast-forward = scan at ×10/×30/×120, OK/Play to jump there,
 *            Back to cancel · Select = controls
 *  - Both:   Play/Pause key = toggle · Menu (≡) = audio & subtitles · Back = leave
 *  - Episodes: OK on "Skip recap" or "Skip intro" skips it; on the "Next episode" pop-up OK
 *            plays it now and Back keeps watching. The ≡ menu can mark where the recap and the
 *            intro end.
 * With the overlay visible, the D-pad moves between its buttons and Back hides it.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    route: PlayerRoute,
    onExit: () -> Unit,
    /** Films and episodes: leaves for the film's details or the show's page (null when there is none). */
    onOpenDetails: (() -> Unit)? = null,
    /** How long paused before the pause screen shows; tests shorten it. */
    pauseScreenAfterMs: Long = PAUSE_SCREEN_AFTER_MS,
    /** Live: the channel on screen, which zapping changes without changing [route]. */
    onLiveChannel: (Long) -> Unit = {},
) {
    val vm = jbosViewModel(key = "player-${route.kind}-${route.streamId}") {
        PlayerViewModel(
            app, route, catalogRepository, libraryRepository, epgRepository, settingsStore, playerHttpClient, appScope, networkMonitor.online,
            accountStatus = { accountRepository.refreshStatus() },
            otherServer = { accountRepository.nextServer() },
            useServer = { accountRepository.useServer(it) },
            handedOver = if (route.kind == dev.jbos.tv.ui.nav.PlayerKind.LIVE) previewHandoff.take(route.streamId) else previewHandoff.take(-1),
            trakt = traktRepository.takeIf { it.available },
            skipTimes = skipTimesLookup,
            subtitles = subtitles.takeIf { it.available },
            sleepTimer = sleepTimer,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val liveChannelId = state.channel?.id
    LaunchedEffect(liveChannelId) { if (liveChannelId != null) onLiveChannel(liveChannelId) }
    val canSwitchServer by vm.canSwitchServer.collectAsStateWithLifecycle()
    val sleep by vm.sleep.collectAsStateWithLifecycle()
    val frameRate by vm.frameRate.collectAsStateWithLifecycle()
    val matchFrameRate by dev.jbos.tv.ui.common.LocalAppContainer.current.settingsStore.matchFrameRate.collectAsStateWithLifecycle(initialValue = false)
    MatchDisplayMode(frameRate, matchFrameRate)
    val lifecycleOwner = LocalLifecycleOwner.current

    val rootFocus = remember { FocusRequester() }
    val primaryControlFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    var controlsVisible by remember { mutableStateOf(false) }
    var bannerVisible by remember { mutableStateOf(false) }
    /** Live only: the programme details panel (More info). Back or OK closes it. */
    var infoVisible by remember { mutableStateOf(false) }
    /** Live only: the channel list over the picture (OK), and what it opened on. */
    var panelStart by remember { mutableStateOf<PlayerViewModel.PanelStart?>(null) }
    val panelVisible = panelStart != null
    /** The channel list's categories column (Left); Back closes it before the list. */
    var panelCategories by remember { mutableStateOf(false) }
    LaunchedEffect(panelVisible) { if (!panelVisible) panelCategories = false }
    /** The audio & subtitles dialog, and which column gets focus when it opens. */
    var showTracks by remember { mutableStateOf<TrackSection?>(null) }
    /** The controls' More menu: picture, stream info and the sleep timer. */
    var showMore by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(0L) }
    val toast = rememberToastState()
    /** Paused for a while: the picture is dimmed behind the title and time left. Any key wakes it. */
    var pauseScreen by remember { mutableStateOf(false) }
    /** The key that woke the pause screen: its key-up is swallowed too (so Back doesn't also leave). */
    var wakeKey by remember { mutableStateOf<Int?>(null) }

    fun showControls() {
        controlsVisible = true
        lastInteraction = System.currentTimeMillis()
    }

    // ---- Focus: root when nothing is shown; controls / retry when they are ----
    InitialFocus(rootFocus, key = Triple(controlsVisible, state.error != null, panelVisible), enabled = !controlsVisible && !panelVisible && state.error == null)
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
    LaunchedEffect(state.error) { if (state.error != null) { controlsVisible = false; infoVisible = false; panelStart = null; showMore = false } }
    // The channel list closes by itself after a while without a key press.
    LaunchedEffect(panelVisible, lastInteraction) {
        if (panelVisible) {
            delay(PANEL_TIMEOUT_MS)
            panelStart = null
        }
    }
    // The pause screen: after a while paused, restarting whenever a key is pressed.
    LaunchedEffect(state.playWhenReady, state.error, lastInteraction) {
        pauseScreen = false
        if (!state.playWhenReady && state.error == null) {
            delay(pauseScreenAfterMs)
            controlsVisible = false
            pauseScreen = true
        }
    }

    // Pause when the app goes to the background (Home button), resume when it returns.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // (The sleep timer is turned off by the app's own ON_STOP, in JbosNavHost: this
                // screen's also comes when it closes, and the timer carries on to the next one.)
                // Retries and reconnects while out of sight wait for ON_START too (see onHidden).
                Lifecycle.Event.ON_STOP -> vm.onHidden()
                Lifecycle.Event.ON_START -> vm.onShown()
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
    // The film's details or the show's page: from the controls, or when the stream won't play.
    val detailsLabel = when {
        onOpenDetails == null -> null
        route.kind == dev.jbos.tv.ui.nav.PlayerKind.MOVIE -> "Film details"
        else -> "Series page"
    }
    fun openDetails() {
        if (exiting) return
        exiting = true // stop the focus guard so the next screen can take focus
        onOpenDetails?.invoke()
    }
    /** Leaves once, however often it is asked (Back pressed twice must not close two screens). */
    fun exitOnce() {
        if (exiting) return
        exiting = true
        onExit()
    }
    // The sleep timer ran out with nobody watching: leave, which saves the place and frees the connection.
    LaunchedEffect(state.asleep) { if (state.asleep) exitOnce() }
    // Played to the end with nothing next: back to where it was opened from.
    LaunchedEffect(state.finished) { if (state.finished) exitOnce() }
    // Intros and recaps skipped by themselves (Settings) say so.
    LaunchedEffect(state.skipNotice) { state.skipNotice?.let { toast.show(it.text) } }
    // "Still watching?" must hear the answer: a dialog would take the keys, so it closes.
    val sleepWarning = sleep?.warningSecs != null
    LaunchedEffect(sleepWarning) { if (sleepWarning) { showTracks = null; showMore = false } }
    // Fallback for when no Compose node has focus; normally Back is handled in onPreviewKeyEvent below.
    BackHandler(onBack = ::handleBack)

    // Focus guard: on a TV, losing focus means the remote stops working. Whenever nothing inside the
    // player is focused (e.g. a focused button disappeared while zapping), take focus back.
    var playerHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(playerHasFocus, controlsVisible, state.error, exiting) {
        val isCurrentScreen = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (!playerHasFocus && !exiting && isCurrentScreen && !panelVisible) {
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
                if (it.type == KeyEventType.KeyDown) {
                    lastInteraction = System.currentTimeMillis()
                    vm.noteInteraction()
                }
                // Any key wakes the pause screen and does nothing else, except ▶, which also plays.
                val code = it.nativeKeyEvent.keyCode
                val play = code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY
                // "Still watching?": any key answers yes, turning the sleep timer off, and does nothing else.
                if (sleep?.warningSecs != null && it.type == KeyEventType.KeyDown) {
                    vm.cancelSleepTimer()
                    pauseScreen = false
                    wakeKey = code
                    toast.show(if (sleep?.reason != null) "Carrying on" else "Sleep timer off")
                    return@onPreviewKeyEvent true
                }
                if (pauseScreen && it.type == KeyEventType.KeyDown) {
                    pauseScreen = false
                    if (!play) {
                        wakeKey = code
                        return@onPreviewKeyEvent true
                    }
                }
                if (wakeKey == code) {
                    if (it.type == KeyEventType.KeyUp) wakeKey = null
                    return@onPreviewKeyEvent true
                }
                // Handle Back here, before any child (or Compose's own focus handling) can swallow it.
                if (it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    if (it.type == KeyEventType.KeyUp) {
                        // Back while skipping or scanning cancels it, staying where playback was.
                        when {
                            panelVisible && panelCategories -> panelCategories = false
                            panelVisible -> panelStart = null
                            infoVisible -> infoVisible = false
                            vm.isScrubbing -> vm.cancelScrub()
                            state.nextUp != null && !controlsVisible && state.error == null -> vm.dismissNextUp()
                            else -> handleBack()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                false
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                // The channel list handles its own keys; let focus move within it.
                if (panelVisible) return@onKeyEvent false
                val hasError = state.error != null
                val scrubbing = state.scrub != null
                val repeat = event.nativeKeyEvent.repeatCount > 0
                when (event.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_CHANNEL_UP, AndroidKeyEvent.KEYCODE_PAGE_UP ->
                        if (state.isLive) { vm.zap(+1); true } else false
                    AndroidKeyEvent.KEYCODE_CHANNEL_DOWN, AndroidKeyEvent.KEYCODE_PAGE_DOWN ->
                        if (state.isLive) { vm.zap(-1); true } else false
                    // Remotes with ⏭ / ⏮: channels on live TV; the next episode in a series.
                    AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> when {
                        repeat -> true
                        state.isLive -> { vm.zap(+1); true }
                        state.nextEpisodeTitle != null -> { vm.playNextEpisode(); true }
                        else -> false
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                        if (state.isLive) { if (!repeat) vm.zap(-1); true } else false
                    // Up = next channel, as on most set-top boxes.
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> when {
                        state.isLive -> { vm.zap(+1); true }
                        scrubbing -> true
                        !controlsVisible && !hasError -> { showControls(); true }
                        else -> false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> when {
                        state.isLive -> { vm.zap(-1); true }
                        scrubbing -> true
                        !controlsVisible && !hasError -> { showControls(); true }
                        else -> false
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> when {
                        controlsVisible || hasError -> false
                        state.isLive -> { if (!repeat) vm.previousChannel(); true }
                        else -> { vm.skip(-1, repeat); true }
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> when {
                        controlsVisible || hasError -> false
                        // Live: Right shows the banner and the controls (OK opens the channel list).
                        state.isLive -> { if (!repeat) { infoVisible = false; showControls(); bannerVisible = true }; true }
                        else -> { vm.skip(+1, repeat); true }
                    }
                    // Holding Rewind/Fast-forward doesn't cycle the speeds: only fresh presses count.
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> if (!hasError && !state.isLive) {
                        if (!repeat) { controlsVisible = false; vm.scan(-1) }
                        true
                    } else false
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (!hasError && !state.isLive) {
                        if (!repeat) { controlsVisible = false; vm.scan(+1) }
                        true
                    } else false
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKeyEvent.KEYCODE_MEDIA_PLAY, AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        if (scrubbing) vm.commitScrub(play = true) else { vm.togglePlayPause(); showControls() }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_MENU -> { showTracks = TrackSection.SUBTITLES; true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER ->
                        if (scrubbing) {
                            vm.commitScrub(play = true)
                            true
                        } else if (!controlsVisible && !hasError) {
                            when {
                                infoVisible -> infoVisible = false
                                state.nextUp != null -> vm.playNextEpisode(fromCredits = true)
                                state.skipRecap -> vm.skipRecap()
                                state.skipIntro -> vm.skipIntro()
                                state.isLive -> panelStart = vm.panelStart()
                                else -> showControls()
                            }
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
                    isFocusable = false
                    // PlayerView's internal views must never take focus from Compose.
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    subtitleView?.let(::styleSubtitles)
                    player = vm.player
                }
            },
            update = { view ->
                // Awake while playing (or about to); paused or stuck on an error, the TV's screensaver may come.
                view.keepScreenOn = state.playWhenReady && !state.ended && state.error == null
                view.subtitleView?.setFractionalTextSize(subtitleTextSize(state.subtitlePrefs.size))
                view.resizeMode = when (state.pictureMode) {
                    PictureMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    PictureMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    PictureMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        // Subtitles downloaded from OpenSubtitles: drawn here, in the same style, so their timing can move.
        if (state.online?.on == true) {
            val line by vm.subtitleText.collectAsStateWithLifecycle()
            AndroidView(
                factory = { ctx -> SubtitleView(ctx).also(::styleSubtitles) },
                update = { view ->
                    view.setFractionalTextSize(subtitleTextSize(state.subtitlePrefs.size))
                    view.setCues(line?.let { listOf(Cue.Builder().setText(subtitleSpans(it)).build()) } ?: emptyList())
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (state.isBuffering && state.error == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = JbosPalette.Focus, modifier = Modifier.size(56.dp))
                if (state.reconnecting) {
                    Text(
                        "Reconnecting…",
                        style = JbosType.BodyStrong,
                        color = JbosPalette.Text,
                        modifier = Modifier.padding(top = 16.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Live channel banner (bottom).
        AnimatedVisibility(
            visible = state.isLive && (bannerVisible || controlsVisible) && !infoVisible && !panelVisible && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ChannelBanner(state)
        }

        // Live: the channel list over the picture.
        panelStart?.let { start ->
            LiveChannelPanel(
                vm = vm,
                start = start,
                playingId = state.channel?.id,
                onTune = { categoryId, channels, index ->
                    panelStart = null
                    vm.tuneFromPanel(categoryId, channels, index)
                },
                showCategories = panelCategories,
                onShowCategories = { panelCategories = it },
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        // Live programme details (More info): now and next, with descriptions.
        AnimatedVisibility(
            visible = state.isLive && infoVisible && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ProgrammeInfoPanel(state)
        }

        // Skip / scan bar: shown while the marker moves, and briefly after the jump.
        var shownScrub by remember { mutableStateOf<ScrubUi?>(null) }
        LaunchedEffect(state.scrub) {
            if (state.scrub != null) shownScrub = state.scrub
            else if (shownScrub != null) { delay(1_200); shownScrub = null }
        }
        AnimatedVisibility(
            // Not over the controls: their time bar shows the skip itself.
            visible = shownScrub != null && state.error == null && !controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            shownScrub?.let { ScrubBar(it, state.title) }
        }

        // Episodes: "Skip recap", "Skip intro" and the "Next episode" pop-up, bottom right. OK acts on them.
        var shownSkipLabel by remember { mutableStateOf("Skip intro") }
        LaunchedEffect(state.skipRecap, state.skipIntro) {
            if (state.skipRecap) shownSkipLabel = "Skip recap" else if (state.skipIntro) shownSkipLabel = "Skip intro"
        }
        AnimatedVisibility(
            visible = (state.skipIntro || state.skipRecap) && state.nextUp == null && !controlsVisible && shownScrub == null && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(48.dp),
        ) {
            SkipPill(shownSkipLabel)
        }
        var shownNextUp by remember { mutableStateOf<NextUpUi?>(null) }
        LaunchedEffect(state.nextUp) { state.nextUp?.let { shownNextUp = it } }
        AnimatedVisibility(
            visible = state.nextUp != null && !controlsVisible && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(48.dp),
        ) {
            shownNextUp?.let { NextUpCard(it) }
        }

        // Controls overlay.
        AnimatedVisibility(
            visible = controlsVisible && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(if (state.isLive) Alignment.TopCenter else Alignment.BottomCenter),
        ) {
            Controls(
                state = state,
                player = vm,
                primaryFocus = primaryControlFocus,
                onTracks = { showTracks = it },
                onInfo = {
                    controlsVisible = false
                    infoVisible = true
                },
                onToggleFavorite = {
                    lastInteraction = System.currentTimeMillis()
                    vm.toggleFavorite()?.let { added ->
                        toast.show(if (added) "★ Added to Favourites" else "Removed from Favourites")
                    }
                },
                detailsLabel = detailsLabel,
                onDetails = ::openDetails,
                onMore = { showMore = true },
            )
        }

        // Error panel: readable message, Retry focused, Back to leave.
        state.error?.let { err ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.widthIn(max = 620.dp), strong = true) {
                Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state.isLive && state.channel != null) {
                        Text(state.channel!!.name, style = JbosType.BodyStrong, color = JbosPalette.Secondary)
                        Spacer(Modifier.height(8.dp))
                    } else if (!state.isLive && state.title.isNotBlank()) {
                        // Which film or episode (after one played on by itself, it may not be the one chosen).
                        Text(state.title, style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(err.title, style = JbosType.Headline, color = JbosPalette.Error)
                    Spacer(Modifier.height(12.dp))
                    Text(err.message, style = JbosType.Body, color = JbosPalette.Text)
                    if (state.isLive) {
                        Spacer(Modifier.height(8.dp))
                        Text("Press Up / Down to try another channel.", style = JbosType.Body, color = JbosPalette.Secondary)
                    }
                    Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        JbosButton("Retry", onClick = vm::retry, icon = JbosIcons.Refresh, modifier = Modifier.focusRequester(retryFocus))
                        if (canSwitchServer) JbosButton("Try another server", onClick = vm::tryAnotherServer)
                        detailsLabel?.let { JbosButton(it, onClick = ::openDetails, icon = JbosIcons.Info) }
                        // An episode that won't play: carry on with the next one.
                        if (state.nextEpisodeTitle != null && err != PlaybackErrors.OFFLINE) JbosButton("Next episode", onClick = { vm.playNextEpisode() }, icon = JbosIcons.SkipNext)
                        JbosButton("Back", onClick = ::exitOnce)
                    }
                }
                }
            }
        }
        // Stream info, on the right between the top and bottom bars, until turned off again.
        state.streamInfo?.takeIf { state.error == null }?.let { info ->
            StreamInfoPanel(info, Modifier.align(Alignment.CenterEnd).padding(end = JbosSpacing.SafeHorizontal))
        }
        PauseScreen(
            visible = pauseScreen && state.error == null,
            title = state.title,
            remainingMs = if (state.isLive) null else vm.player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                ?.let { (it - vm.player.currentPosition).coerceAtLeast(0) },
        )
        // The sleep timer's last minute: over everything, until a key answers or time's up.
        sleep?.let { s -> s.warningSecs?.let { StillWatchingCard(it, s.reason) } }
        ToastHost(toast)
    }

    // More: picture, stream info and the sleep timer. It stays open, its labels following each
    // press, so the picture or the timer can be stepped on without opening it again.
    if (showMore) {
        val sleepLabel = when {
            sleep == null -> "Sleep: off"
            sleep!!.atEnd -> "Sleep: at the end"
            else -> "Sleep: ${sleep!!.minutesLeft(System.currentTimeMillis())} min"
        }
        dev.jbos.tv.ui.guide.ChannelMenu(
            name = "More",
            actions = listOf(
                dev.jbos.tv.ui.guide.ChannelMenuAction("⛶  Picture: ${state.pictureMode.label}") {
                    val mode = vm.cyclePictureMode()
                    toast.show("Picture: ${mode.label}" + if (state.isLive) " for this channel" else "")
                },
                dev.jbos.tv.ui.guide.ChannelMenuAction(if (state.streamInfo != null) "Hide stream info" else "Stream info") {
                    vm.toggleStreamInfo()
                },
                dev.jbos.tv.ui.guide.ChannelMenuAction(sleepLabel) {
                    val set = vm.cycleSleepTimer()
                    toast.show(
                        when {
                            set == null -> "Sleep timer off"
                            set.atEnd -> "Sleep timer: playback stops at the end of this " + when (route.kind) {
                                dev.jbos.tv.ui.nav.PlayerKind.EPISODE -> "episode"
                                dev.jbos.tv.ui.nav.PlayerKind.MOVIE -> "film"
                                else -> "programme"
                            }
                            else -> "Sleep timer: playback stops in ${set.minutes} min"
                        },
                    )
                },
            ),
            onDismiss = {
                showMore = false
                showControls()
            },
            dismissLabel = "Done",
        )
    }

    showTracks?.let { section ->
        TracksDialog(
            state = state,
            initialSection = section,
            onSelectAudio = { vm.selectAudioTrack(it); showTracks = null },
            onSelectSubtitles = { option ->
                vm.selectSubtitles(option)
                showTracks = null
                toast.show(if (option == null) "Subtitles off" else "Subtitles: ${option.label}")
            },
            onSize = vm::setSubtitleSize,
            onFindSubtitles = vm::findSubtitles,
            onSelectOnline = {
                vm.selectOnlineSubtitles()
                showTracks = null
                toast.show("Subtitles: ${state.online?.language ?: "downloaded"}")
            },
            onMoveSubtitles = vm::moveSubtitles,
            onMarkIntroEnd = {
                val at = vm.markIntroEnd()
                toast.show(at?.let { "Intro ends at ${Format.clock(it)}. Skip intro will offer this in other episodes." } ?: "Play to the end of the intro first")
                showTracks = null
            },
            onForgetIntro = {
                vm.forgetIntro()
                toast.show("Intro forgotten")
                showTracks = null
            },
            onMarkRecapEnd = {
                val at = vm.markRecapEnd()
                toast.show(at?.let { "Recap ends at ${Format.clock(it)}. Skip recap will offer this in other episodes." } ?: "Play to the end of the recap first")
                showTracks = null
            },
            onForgetRecap = {
                vm.forgetRecap()
                toast.show("Recap forgotten")
                showTracks = null
            },
            onDismiss = { showTracks = null },
        )
    }
}

/** The sleep timer's last minute: any key keeps watching; at 0 playback stops and the player closes. */
@Composable
internal fun StillWatchingCard(secondsLeft: Int, reason: String? = null) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.widthIn(max = 560.dp), strong = true) {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Still watching?", style = JbosType.Headline, color = JbosPalette.Text)
                Spacer(Modifier.height(12.dp))
                reason?.let {
                    Text(it, style = JbosType.Body, color = JbosPalette.Text)
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    if (reason != null) "Stopping in $secondsLeft s" else "Sleep timer: stopping in $secondsLeft s",
                    style = JbosType.BodyStrong,
                    color = JbosPalette.Accent,
                )
                Spacer(Modifier.height(8.dp))
                Text("Press any button to keep watching.", style = JbosType.Body, color = JbosPalette.Secondary)
            }
        }
    }
}

/** More info on live: the programme on now (times, progress, description) and the next one. */
@Composable
private fun ProgrammeInfoPanel(state: PlayerUiState) {
    val channel = state.channel ?: return
    // It stays open until closed: its bar and time left keep up.
    val clock by rememberMinuteClock()
    val now = state.nowNext?.now
    val next = state.nowNext?.next
    Bar {
        Row(verticalAlignment = Alignment.Top) {
            // The channel: its logo, number and name.
            Column(Modifier.width(150.dp)) {
                ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 120.dp, height = 72.dp))
                Text(
                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    style = JbosType.Meta,
                    color = JbosPalette.Secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.width(24.dp))
            if (now == null) {
                Text("No guide information for this channel", style = JbosType.RowHeader, modifier = Modifier.padding(top = 20.dp))
            } else {
                // Now and Next side by side: Now wider, with its progress and time left.
                Column(Modifier.weight(1.4f)) {
                    Text("NOW", style = JbosType.Meta, color = JbosPalette.Live)
                    Text(now.title, style = JbosType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Format.timeRange(now.startMs, now.stopMs), style = JbosType.Body, color = JbosPalette.Secondary)
                        Spacer(Modifier.width(14.dp))
                        val span = (now.stopMs - now.startMs).coerceAtLeast(1)
                        val fraction = ((clock - now.startMs).toFloat() / span).coerceIn(0f, 1f)
                        ProgressLine(fraction, Modifier.width(160.dp), color = JbosPalette.Live)
                        Spacer(Modifier.width(12.dp))
                        Text(Format.timeLeft(clock, now.stopMs), style = JbosType.Body, color = JbosPalette.Secondary)
                    }
                    now.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = JbosType.Body, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                next?.let {
                    Spacer(Modifier.width(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text("NEXT  ·  ${Format.timeRange(it.startMs, it.stopMs)}", style = JbosType.Meta, color = JbosPalette.Secondary)
                        Text(it.title, style = JbosType.RowHeader, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        it.description?.takeIf { d -> d.isNotBlank() }?.let { d ->
                            Text(d, style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The stream's technical details, in a small corner panel. */
@Composable
private fun StreamInfoPanel(info: StreamInfo, modifier: Modifier = Modifier) {
    GlassPanel(modifier.width(360.dp), strong = true) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Stream info", style = JbosType.BodyStrong)
            Spacer(Modifier.height(4.dp))
            for ((label, value) in info.rows()) {
                Row {
                    Text(label, style = JbosType.Meta, color = JbosPalette.Secondary, modifier = Modifier.width(130.dp))
                    Text(value, style = JbosType.Meta, color = JbosPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The live channel list closes after this long without a key press. */
const val PANEL_TIMEOUT_MS = 15_000L

/** How long paused before the pause screen shows. */
const val PAUSE_SCREEN_AFTER_MS = 5 * 60_000L

/** After a while paused: the picture dims slowly behind the title, the time left (and when it would end if you carried on now) and the clock. */
@Composable
internal fun PauseScreen(visible: Boolean, title: String, remainingMs: Long?) {
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(1500)), exit = fadeOut(tween(200))) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(10_000) } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f))) {
            Text(
                Format.time(now),
                style = JbosType.Hero,
                color = JbosPalette.Text,
                modifier = Modifier.align(Alignment.TopEnd).padding(48.dp),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 64.dp, vertical = 56.dp)) {
                Text("Paused", style = JbosType.BodyStrong, color = JbosPalette.Secondary)
                Text(title, style = JbosType.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                remainingMs?.let { Text(pauseTimeLeft(it, now), style = JbosType.BodyStrong, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 6.dp)) }
                Text("Press ▶ to continue", style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 20.dp))
            }
        }
    }
}

@Composable
private fun ChannelBanner(state: PlayerUiState) {
    val channel = state.channel ?: return
    Bar {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 72.dp, height = 44.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    listOfNotNull(channel.number?.toString(), channel.name).joinToString("  "),
                    style = JbosType.Headline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                LiveBadge()
                if (state.isFavorite) Icon(JbosIcons.Star, contentDescription = "Favourite", modifier = Modifier.size(16.dp))
            }
            val nowNext = state.nowNext
            val now = nowNext?.now
            if (now != null) {
                Text(
                    "Now  ${Format.time(now.startMs)}  ${now.title}",
                    style = JbosType.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                nowNext.next?.let {
                    Text(
                        "Next  ${Format.time(it.startMs)}  ${it.title}",
                        style = JbosType.Body,
                        color = JbosPalette.Secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            state.channelPosition?.let {
                Text(it, style = JbosType.BodyStrong, color = JbosPalette.Secondary)
            }
            state.previousChannelName?.let {
                Text(
                    "◀ Previous: $it",
                    style = JbosType.Body,
                    color = JbosPalette.Secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 320.dp),
                )
            }
        }
    }
    state.nowNext?.now?.let { now ->
        val span = (now.stopMs - now.startMs).coerceAtLeast(1)
        ProgressLine(
            ((System.currentTimeMillis() - now.startMs).toFloat() / span).coerceIn(0f, 1f),
            Modifier.padding(top = 10.dp),
            color = JbosPalette.Live,
        )
    }
    }
}

/**
 * A band over the video: a gradient that darkens towards the screen's edge (the bottom, or the
 * top when [fromTop]), with the content in the safe area. No box: the picture stays the star.
 */
@Composable
private fun Bar(
    modifier: Modifier = Modifier,
    fromTop: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val brush = if (fromTop) {
        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.85f), 0.65f to Color.Black.copy(alpha = 0.5f), 1f to Color.Transparent)
    } else {
        Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.5f), 1f to Color.Black.copy(alpha = 0.88f))
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(brush)
            .padding(
                start = JbosSpacing.SafeHorizontal + 8.dp,
                end = JbosSpacing.SafeHorizontal + 8.dp,
                top = if (fromTop) JbosSpacing.SafeVertical else 64.dp,
                bottom = if (fromTop) 64.dp else JbosSpacing.SafeVertical,
            ),
        content = content,
    )
}

@Composable
private fun Controls(
    state: PlayerUiState,
    player: PlayerViewModel,
    primaryFocus: FocusRequester,
    onTracks: (TrackSection) -> Unit,
    onInfo: () -> Unit,
    onToggleFavorite: () -> Unit,
    /** "Film details" or "Series page", or null when there is no page to open. */
    detailsLabel: String? = null,
    onDetails: () -> Unit = {},
    /** Picture, stream info and the sleep timer, in a small menu. */
    onMore: () -> Unit = {},
) {
    val subtitlesLabel = "Subtitles: " + (state.subtitleTracks.firstOrNull { it.selected }?.let { shortLabel(it) } ?: "Off")
    Bar(fromTop = state.isLive) {
        if (!state.isLive) {
            // Episodes: "Show  ·  S1E2  ·  Title": the show small above, the episode large.
            val parts = state.title.split("  ·  ")
            if (state.isEpisode && parts.size > 1) {
                Text(parts.first(), style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(parts.drop(1).joinToString("  ·  "), style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(state.title, style = JbosType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(14.dp))
            // The bar takes focus first: Left/Right skip, OK plays or pauses, Down to the buttons.
            Progress(player, state.scrub, Modifier.focusRequester(primaryFocus))
            Spacer(Modifier.height(18.dp))
        }
        // Scrolls sideways if the buttons outgrow the screen; focus brings each one into view.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isLive) {
                JbosButton("More info", onClick = onInfo, icon = JbosIcons.Info, modifier = Modifier.focusRequester(primaryFocus))
                JbosButton("Audio (${state.audioTracks.size})", onClick = { onTracks(TrackSection.AUDIO) }, icon = JbosIcons.Audio)
                if (state.subtitleTracks.isNotEmpty()) JbosButton(subtitlesLabel, onClick = { onTracks(TrackSection.SUBTITLES) })
                JbosButton(
                    if (state.isFavorite) "Favourite" else "Add to Favourites",
                    onClick = onToggleFavorite,
                    icon = if (state.isFavorite) JbosIcons.Star else JbosIcons.StarOutline,
                    selected = state.isFavorite,
                )
                JbosButton("More", onClick = onMore, icon = JbosIcons.More)
            } else {
                JbosIconButton(JbosIcons.Rewind, "Back 10 seconds", onClick = { player.seekBy(-10_000) })
                JbosIconButton(
                    if (state.isPlaying) JbosIcons.Pause else JbosIcons.Play,
                    if (state.isPlaying) "Pause" else "Play",
                    onClick = player::togglePlayPause,
                    large = true,
                )
                JbosIconButton(JbosIcons.Forward, "Forward 10 seconds", onClick = { player.seekBy(10_000) })
                JbosButton("Audio (${state.audioTracks.size})", onClick = { onTracks(TrackSection.AUDIO) }, icon = JbosIcons.Audio)
                JbosButton(subtitlesLabel, onClick = { onTracks(TrackSection.SUBTITLES) })
                detailsLabel?.let { JbosButton(it, onClick = onDetails, icon = JbosIcons.Info) }
                state.nextEpisodeTitle?.let { JbosButton("Next episode", onClick = { player.playNextEpisode() }, icon = JbosIcons.SkipNext) }
                JbosButton("More", onClick = onMore, icon = JbosIcons.More)
            }
        }
        // Under the buttons, not after them: text takes no focus, so the row never scrolls to it.
        val hint = if (state.isLive) "Up / Down to change channel  ·  OK for the channel list"
        else state.nextEpisodeTitle?.let { "Next: $it" }
        hint?.let {
            Text(it, style = JbosType.Body, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/**
 * The time bar of a film or episode, focusable: Left/Right skip (growing with quick presses, as
 * with the controls hidden), OK plays or pauses (or plays from the spot skipped to). While
 * skipping it shows where playback will go.
 */
@Composable
private fun Progress(vm: PlayerViewModel, scrub: ScrubUi?, modifier: Modifier = Modifier) {
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            position = vm.player.currentPosition
            duration = vm.player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(500)
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shownAt = scrub?.targetMs ?: position
    Column(
        modifier
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val repeat = e.nativeKeyEvent.repeatCount > 0
                when (e.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> { vm.skip(-1, repeat); true }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> { vm.skip(+1, repeat); true }
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (!repeat) { if (vm.isScrubbing) vm.commitScrub(play = true) else vm.togglePlayPause() }
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = interaction)
            .semantics { contentDescription = "Time bar" },
    ) {
        SeekLine(if (duration > 0) shownAt.toFloat() / duration else 0f, focused = focused, originFraction = scrub?.let { s -> if (duration > 0) s.originMs.toFloat() / duration else null })
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                Format.clock(shownAt) + if (scrub != null) "  (" + (if (scrub.targetMs < scrub.originMs) "−" else "+") + Format.clock(kotlin.math.abs(scrub.targetMs - scrub.originMs)) + ")" else "",
                style = JbosType.BodyStrong,
                color = JbosPalette.Text,
            )
            if (focused) {
                Text("   ◀ ▶ skip  ·  OK " + if (scrub != null) "plays from here" else "plays or pauses", style = JbosType.Body, color = JbosPalette.Secondary)
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (duration > 0) {
                    val left = (duration - position).coerceAtLeast(0)
                    "Ends at ${Format.time(System.currentTimeMillis() + left)}  ·  −${Format.clock(left)}"
                } else "--:--",
                style = JbosType.BodyStrong,
                color = JbosPalette.Secondary,
            )
        }
    }
}

/** Where playback is: a thick track, the played part in the accent, and a round handle at the spot. */
@Composable
internal fun SeekLine(fraction: Float, focused: Boolean = false, originFraction: Float? = null) {
    val f = fraction.coerceIn(0f, 1f)
    // Focused: a thicker track and a bigger handle, so it reads as the thing the remote moves.
    val track = if (focused) 8.dp else 6.dp
    val handle = if (focused) 24.dp else 18.dp
    val rest = Color.White.copy(alpha = if (focused) 0.35f else 0.25f)
    // Drawn, not laid out: the position moves twice a second while the controls show, and each move
    // only redraws this (it was a BoxWithConstraints of four boxes, recomposed and relaid out).
    Spacer(
        Modifier.fillMaxWidth().height(24.dp).drawBehind {
            val t = track.toPx()
            val top = (size.height - t) / 2
            val corner = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
            drawRoundRect(rest, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, t), corner)
            if (f > 0f) drawRoundRect(JbosPalette.Accent, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width * f, t), corner)
            // Where playback was before skipping, for reference.
            originFraction?.let { o ->
                val h = t + 6.dp.toPx()
                drawRect(Color.White, androidx.compose.ui.geometry.Offset(size.width * o.coerceIn(0f, 1f), (size.height - h) / 2), androidx.compose.ui.geometry.Size(3.dp.toPx(), h))
            }
            val radius = handle.toPx() / 2
            val centre = androidx.compose.ui.geometry.Offset((size.width * f).coerceIn(radius, size.width - radius), size.height / 2)
            drawCircle(Color.White, radius, centre)
            if (focused) {
                val ring = 3.dp.toPx()
                drawCircle(JbosPalette.Accent, radius - ring / 2, centre, style = androidx.compose.ui.graphics.drawscope.Stroke(ring))
            }
        },
    )
}


/**
 * The skip/scan marker: what's happening ("+1:20", "▶▶ ×30"), the target time, and a bar with
 * the marker and a tick where playback was.
 */
@Composable
private fun ScrubBar(scrub: ScrubUi, title: String) {
    val delta = scrub.targetMs - scrub.originMs
    val headline = when {
        scrub.mode == Scrubber.Mode.SCAN && scrub.speed > 0 -> "▶▶  ×${scrub.speed}"
        scrub.mode == Scrubber.Mode.SCAN && scrub.speed < 0 -> "◀◀  ×${-scrub.speed}"
        else -> (if (delta < 0) "−" else "+") + Format.clock(kotlin.math.abs(delta))
    }
    Bar {
        Text(title, style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)) {
            Text(headline, style = JbosType.Headline, color = JbosPalette.Text)
            Spacer(Modifier.width(20.dp))
            Text(
                Format.clock(scrub.targetMs) + (scrub.durationMs?.let { " / " + Format.clock(it) } ?: ""),
                style = JbosType.RowHeader,
                color = JbosPalette.Secondary,
            )
        }
        val duration = scrub.durationMs
        if (duration != null) {
            val target = (scrub.targetMs.toFloat() / duration).coerceIn(0f, 1f)
            val origin = (scrub.originMs.toFloat() / duration).coerceIn(0f, 1f)
            // Drawn, not laid out: it moves with every skip and scan step.
            Spacer(
                Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)).drawBehind {
                    drawRect(JbosPalette.Accent, size = androidx.compose.ui.geometry.Size(size.width * target, size.height))
                    // Where playback was, for reference.
                    drawRect(Color.White, androidx.compose.ui.geometry.Offset(size.width * origin, 0f), androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height))
                },
            )
        }
        if (scrub.mode == Scrubber.Mode.SCAN) {
            Text(
                "OK to play from here  ·  ◀◀ ▶▶ to change speed  ·  Back to cancel",
                style = JbosType.Body,
                color = JbosPalette.Secondary,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

enum class TrackSection { AUDIO, SUBTITLES }

/** Readable from the sofa: white text with a black outline, whatever the file says. */
@OptIn(UnstableApi::class)
private fun styleSubtitles(view: SubtitleView) {
    view.setStyle(
        CaptionStyleCompat(
            android.graphics.Color.WHITE,
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
            null,
        ),
    )
    view.setApplyEmbeddedFontSizes(false)
    view.setBottomPaddingFraction(0.07f)
}

/** A downloaded line, its <i> and <b> tags made into italics and bold. */
private fun subtitleSpans(line: String): CharSequence =
    if ('<' !in line) line
    else androidx.core.text.HtmlCompat.fromHtml(
        line.replace("&", "&amp;").replace("\n", "<br>"),
        androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY,
    )

/** Each press of Earlier or Later moves downloaded subtitles this far. */
private const val SUBTITLE_STEP_MS = 250L

/** "on time", "0.5 s later", "1.25 s earlier". */
internal fun subtitleOffsetLabel(offsetMs: Long): String {
    if (offsetMs == 0L) return "as downloaded"
    val secs = java.math.BigDecimal(kotlin.math.abs(offsetMs)).divide(java.math.BigDecimal(1000)).stripTrailingZeros().toPlainString()
    return "$secs s " + if (offsetMs > 0) "later" else "earlier"
}

private fun subtitleTextSize(size: SubtitleSize): Float = when (size) {
    SubtitleSize.SMALL -> 0.045f
    SubtitleSize.MEDIUM -> 0.058f
    SubtitleSize.LARGE -> 0.075f
}

/** "English · Forced" -> "English": short enough for a button. */
private fun shortLabel(option: TrackOption): String = option.label.substringBefore(" · ")

/**
 * Audio tracks on the left, subtitles (Off + tracks, then text size) on the right.
 * Focus starts on the selected entry of [initialSection].
 */
@Composable
internal fun TracksDialog(
    state: PlayerUiState,
    initialSection: TrackSection,
    onSelectAudio: (TrackOption) -> Unit,
    onSelectSubtitles: (TrackOption?) -> Unit,
    onSize: (SubtitleSize) -> Unit,
    onFindSubtitles: () -> Unit,
    onSelectOnline: () -> Unit,
    onMoveSubtitles: (Long) -> Unit,
    onMarkIntroEnd: () -> Unit,
    onForgetIntro: () -> Unit,
    onMarkRecapEnd: () -> Unit,
    onForgetRecap: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val audioFocus = remember { FocusRequester() }
        val subtitleFocus = remember { FocusRequester() }
        Column(
            Modifier
                .width(820.dp)
                .background(JbosPalette.Panel, JbosShapes.Panel)
                .border(1.dp, JbosPalette.GlassStroke, JbosShapes.Panel)
                .padding(24.dp),
        ) {
        Row(
            Modifier.heightIn(max = if (state.isEpisode) 320.dp else 460.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Audio", style = JbosType.Headline)
                Spacer(Modifier.height(12.dp))
                if (state.audioTracks.isEmpty()) {
                    Text("No selectable audio tracks for this stream.", color = JbosPalette.Secondary)
                } else {
                    val selected = state.audioTracks.indexOfFirst { it.selected }.coerceAtLeast(0)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(state.audioTracks) { index, option ->
                            TrackRow(option.label, option.selected, { onSelectAudio(option) }, if (index == selected) Modifier.focusRequester(audioFocus) else Modifier)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Subtitles", style = JbosType.Headline)
                Spacer(Modifier.height(12.dp))
                val tracks = state.subtitleTracks
                val online = state.online
                val onlineOn = online?.on == true
                val language = SubtitleLanguage.of(state.subtitlePrefs.online)
                val selected = if (onlineOn) -2 else tracks.indexOfFirst { it.selected } // -1: Off, -2: downloaded
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        TrackRow("Off", selected == -1, { onSelectSubtitles(null) }, if (selected == -1) Modifier.focusRequester(subtitleFocus) else Modifier)
                    }
                    itemsIndexed(tracks) { index, option ->
                        TrackRow(option.label, index == selected, { onSelectSubtitles(option) }, if (index == selected) Modifier.focusRequester(subtitleFocus) else Modifier)
                    }
                    if (online != null) {
                        item {
                            TrackRow("${online.language} · OpenSubtitles", onlineOn, onSelectOnline, if (onlineOn) Modifier.focusRequester(subtitleFocus) else Modifier)
                        }
                    }
                    // None in the chosen language in the stream: look for some online (OpenSubtitles).
                    val inStream = tracks.any { language.matches(it.language) || (it.language == null && language == SubtitleLanguage.ENGLISH) }
                    if (state.canFindSubtitles && !inStream && state.subtitleSearch != SubtitleSearch.SEARCHING) {
                        item { TrackRow("Find ${language.label} subtitles online", false, onFindSubtitles, Modifier) }
                    }
                }
                state.subtitleSearch?.let {
                    Text(it.message(language.label), style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 8.dp))
                }
                if (online != null && onlineOn) {
                    // Downloaded subtitles can be out of step with this copy: move them until they match.
                    Text(
                        "Timing: " + subtitleOffsetLabel(online.offsetMs),
                        style = JbosType.BodyStrong, color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        JbosButton("Earlier", onClick = { onMoveSubtitles(-SUBTITLE_STEP_MS) })
                        JbosButton("Later", onClick = { onMoveSubtitles(SUBTITLE_STEP_MS) })
                        if (online.offsetMs != 0L) JbosButton("Reset", onClick = { onMoveSubtitles(0L) })
                    }
                }
                if (tracks.isEmpty() && online == null) {
                    if (state.subtitleSearch == null) {
                        Text(
                            if (state.canFindSubtitles) "This stream has no subtitles of its own." else "This stream has no subtitles.",
                            style = JbosType.Body, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else {
                    Text("Text size", style = JbosType.BodyStrong, color = JbosPalette.Secondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (size in SubtitleSize.entries) {
                            JbosButton(size.label, onClick = { onSize(size) }, selected = size == state.subtitlePrefs.size)
                        }
                    }
                }
            }
        }
        if (state.isEpisode) {
            // Skip intro learns from your first manual skip; this sets or clears it by hand.
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Intro" + (state.introEndMs?.let { ": ends at ${Format.clock(it)}" } ?: ": not set"),
                    style = JbosType.BodyStrong,
                    color = JbosPalette.Secondary,
                    modifier = Modifier.weight(1f),
                )
                JbosButton("Intro ends here", onClick = onMarkIntroEnd)
                if (state.introEndMs != null) JbosButton("Forget intro", onClick = onForgetIntro)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Recap" + (state.recapEndMs?.let { ": ends at ${Format.clock(it)}" } ?: ": not set"),
                    style = JbosType.BodyStrong,
                    color = JbosPalette.Secondary,
                    modifier = Modifier.weight(1f),
                )
                JbosButton("Recap ends here", onClick = onMarkRecapEnd)
                if (state.recapEndMs != null) JbosButton("Forget recap", onClick = onForgetRecap)
            }
        }
        }
        val audioAvailable = state.audioTracks.isNotEmpty()
        InitialFocus(if (initialSection == TrackSection.AUDIO && audioAvailable) audioFocus else subtitleFocus)
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    ListItem(onClick = onClick, selected = selected, modifier = modifier) {
        Text(if (selected) "✓" else "", modifier = Modifier.width(20.dp))
        Text(label, style = JbosType.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Skip intro" or "Skip recap", bottom right. It isn't focusable: OK skips while it shows, like the pop-up. */
@Composable
private fun SkipPill(label: String) {
    Row(
        Modifier
            .background(JbosPalette.Focus, RoundedCornerShape(28.dp))
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = JbosType.BodyStrong, color = JbosPalette.OnFocus)
        Spacer(Modifier.width(12.dp))
        Text("OK", style = JbosType.Meta, color = JbosPalette.OnFocus.copy(alpha = 0.6f))
    }
}

/**
 * Near the end of an episode: the next one with its picture, a countdown bar that empties until
 * it plays, and what OK and Back do. It isn't focusable: OK plays now, Back keeps watching.
 */
@Composable
internal fun NextUpCard(nextUp: NextUpUi) {
    val total = nextUp.countdownSecs.coerceAtLeast(1)
    // The seconds tick once a second; the bar glides between them. Read only while drawing the bar, so
    // the card (picture and texts) isn't recomposed and laid out each frame over the playing video.
    val left = animateFloatAsState(
        targetValue = ((nextUp.secondsLeft - 1).coerceAtLeast(0).toFloat() / total),
        animationSpec = tween(durationMillis = 1_000, easing = LinearEasing),
        label = "nextUpCountdown",
    )
    Row(
        Modifier
            .width(600.dp) // room for both key hints in the text column ("Keep watching  Back" was cut to "Bac")
            .background(JbosPalette.Panel.copy(alpha = 0.94f), JbosShapes.Panel)
            .border(1.dp, JbosPalette.GlassStroke, JbosShapes.Panel)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(192.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(JbosPalette.PanelHigh),
        ) {
            if (nextUp.imageUrl != null) {
                AsyncImage(
                    model = nextUp.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // A play mark over the picture, and the countdown along its bottom edge.
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(44.dp)
                    .background(JbosPalette.Base.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("▶", style = JbosType.BodyStrong, color = JbosPalette.Text)
            }
            if (nextUp.autoplay) Spacer(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(JbosPalette.Base.copy(alpha = 0.6f))
                    .drawBehind { drawRect(JbosPalette.Accent, size = size.copy(width = size.width * left.value.coerceIn(0f, 1f))) },
            )
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (nextUp.autoplay && nextUp.secondsLeft > 0) "NEXT EPISODE IN ${nextUp.secondsLeft}" else "NEXT EPISODE",
                style = JbosType.Meta.copy(letterSpacing = 0.12.em),
                color = JbosPalette.Accent,
            )
            Spacer(Modifier.height(4.dp))
            val sub = listOfNotNull(nextUp.code, nextUp.showName).joinToString("  ·  ")
            if (sub.isNotEmpty()) {
                Text(sub, style = JbosType.Meta, color = JbosPalette.Secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(nextUp.title, style = JbosType.Headline, color = JbosPalette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                KeyHint(
                    if (!nextUp.autoplay || nextUp.secondsLeft > 0) "Play now" else "Starting…",
                    key = "OK",
                    filled = true,
                )
                KeyHint(if (!nextUp.autoplay && nextUp.secondsLeft == 0L) "Close" else "Keep watching", key = "Back", filled = false)
            }
        }
    }
}

/** A pill naming what a remote key does here, e.g. "Play now · OK". Not focusable. */
@Composable
private fun KeyHint(label: String, key: String, filled: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .then(if (filled) Modifier.background(JbosPalette.Focus, shape) else Modifier.background(JbosPalette.GlassFill, shape).border(1.dp, JbosPalette.GlassStroke, shape))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (filled) JbosPalette.OnFocus else JbosPalette.Text
        Text(label, style = JbosType.BodyStrong, color = color, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Text(key, style = JbosType.Meta, color = color.copy(alpha = 0.55f), maxLines = 1)
    }
}

/** "47 min left  ·  ends at 23:42": what's left, and when it would end if it carried on [now]. */
internal fun pauseTimeLeft(remainingMs: Long, now: Long): String =
    Format.timeLeft(0, remainingMs) + "  ·  ends at " + Format.time(now + remainingMs)
