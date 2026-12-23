package dev.jbos.tv.ui.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format as MediaFormat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.rules.DisplayTitle
import dev.jbos.domain.rules.FrameRateMatch
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.SubtitleRepository
import dev.jbos.data.repo.SubtitleResult
import dev.jbos.data.repo.SubtitleTarget
import dev.jbos.data.store.SettingsStore
import dev.jbos.data.store.PictureMode
import dev.jbos.data.store.SubtitlePrefs
import dev.jbos.data.store.SubtitleSize
import dev.jbos.domain.AccountStatus
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.data.repo.epgIds
import kotlinx.coroutines.flow.Flow
import dev.jbos.domain.Channel
import dev.jbos.domain.Episode
import dev.jbos.domain.NowNext
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.rules.EpisodeMarkers
import dev.jbos.domain.rules.EpisodeTimes
import dev.jbos.domain.rules.ShowMarkers
import dev.jbos.domain.rules.SubtitleCues
import dev.jbos.domain.rules.SubtitleLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale

/** One selectable audio or subtitle track of the current stream. */
data class TrackOption(
    val group: Tracks.Group,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
    /** IETF language tag, or null when the stream doesn't say. */
    val language: String?,
)

/** How looking for subtitles online went. */
enum class SubtitleSearch {
    SEARCHING, NOT_FOUND, QUOTA_USED, FAILED;

    /** What to say, for subtitles in [language] ("English"). */
    fun message(language: String): String = when (this) {
        SEARCHING -> "Looking for $language subtitles…"
        NOT_FOUND -> "No $language subtitles found online for this one."
        QUOTA_USED -> "Today's subtitle downloads are used up. More are free tomorrow; signing in to OpenSubtitles in Settings gives more."
        FAILED -> "Couldn't reach OpenSubtitles. Try again later."
    }
}

/**
 * Subtitles downloaded from OpenSubtitles for this item, drawn by the app: [on] when showing,
 * moved by [offsetMs] (positive: later) when the viewer fixed their timing.
 */
data class OnlineSubtitlesUi(val language: String, val on: Boolean, val offsetMs: Long)

/** The skip/scan marker, while the viewer is moving it. */
data class ScrubUi(
    val mode: Scrubber.Mode,
    val originMs: Long,
    val targetMs: Long,
    /** null when the stream's length is unknown. */
    val durationMs: Long?,
    /** Scan speed (times real time, negative = rewind); 0 when still. */
    val speed: Int,
)

data class PlayerUiState(
    val title: String = "",
    val isLive: Boolean = false,
    val channel: Channel? = null,
    /** Position in the zapping list, e.g. "12 / 140". */
    val channelPosition: String? = null,
    /** Bumped on every channel change so the UI can flash the channel banner. */
    val channelChangeCount: Int = 0,
    val isBuffering: Boolean = true,
    val isPlaying: Boolean = false,
    /** False once the user paused (as opposed to waiting for data). */
    val playWhenReady: Boolean = true,
    /** Played to its end (or the stream stopped): nothing is moving, so the screen may sleep. */
    val ended: Boolean = false,
    val error: PlayerError? = null,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    /** The remembered subtitle choice and text size. */
    val subtitlePrefs: SubtitlePrefs = SubtitlePrefs(),
    /** Films and episodes: subtitles can be looked for online when the stream has none. */
    val canFindSubtitles: Boolean = false,
    /** The online subtitle search, while it runs or when it found nothing. */
    val subtitleSearch: SubtitleSearch? = null,
    /** Subtitles downloaded for this item, when there are some. */
    val online: OnlineSubtitlesUi? = null,
    /** Live: whether the current channel is a favourite. */
    val isFavorite: Boolean = false,
    /** Live: what's on the current channel now and next, from the TV guide. */
    val nowNext: NowNext? = null,
    /** Episodes: the title of the next episode, when there is one. */
    val nextEpisodeTitle: String? = null,
    /** Movies and episodes: the skip/scan marker, while it is in use. */
    val scrub: ScrubUi? = null,
    val isEpisode: Boolean = false,
    /** Episodes: show "Skip intro" (OK skips) now. */
    val skipIntro: Boolean = false,
    /** Episodes: where the show's intro is known to end, or null. */
    val introEndMs: Long? = null,
    /** Episodes: show "Skip recap" (OK skips) now. */
    val skipRecap: Boolean = false,
    /** Episodes: where the show's "Previously on…" recap is known to end, or null. */
    val recapEndMs: Long? = null,
    /** Episodes: the "Next episode" pop-up near the end, or null. */
    val nextUp: NextUpUi? = null,
    /** Reconnecting quietly after the stream dropped (see [ReconnectPolicy]). */
    val reconnecting: Boolean = false,
    /** Live: the channel Left jumps back to, if any. */
    val previousChannelName: String? = null,
    /** Fit / Zoom / Stretch: per live channel, and one for movies and episodes. */
    val pictureMode: PictureMode = PictureMode.FIT,
    /** The Info panel (resolution, codecs, dropped frames), while it's shown; null when hidden. */
    val streamInfo: StreamInfo? = null,
    /** The sleep timer ran out: playback stopped and the player should close. */
    val asleep: Boolean = false,
    /** A film, the last episode or a catch-up programme played to its end: the player should close. */
    val finished: Boolean = false,
    /** Shown as a toast: "Intro skipped". The id tells one notice from the next. */
    val skipNotice: SkipNotice? = null,
)

/** A toast from the player itself, e.g. "Intro skipped"; [id] makes each one new. */
data class SkipNotice(val id: Long, val text: String)

/**
 * The "Next episode" pop-up: the episode's [code] ("S8 E5"), [title] and picture, and the seconds
 * left before it plays (of [countdownSecs]).
 */
data class NextUpUi(
    val title: String,
    val secondsLeft: Long,
    val code: String? = null,
    val imageUrl: String? = null,
    val showName: String? = null,
    val countdownSecs: Long = EpisodeMarkers.COUNTDOWN_MS / 1000,
    /** False when Settings has autoplay off: no countdown, OK plays it. */
    val autoplay: Boolean = true,
)

/**
 * Owns the ExoPlayer instance. It lives in the ViewModel so it survives recomposition and is
 * released exactly once, in [onCleared], when the player screen leaves the back stack.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModel(
    context: Context,
    private val route: PlayerRoute,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    private val epg: EpgRepository,
    private val settings: SettingsStore,
    httpClient: OkHttpClient,
    /** Outlives this ViewModel: the final resume point is saved after the player screen closes. */
    private val appScope: CoroutineScope,
    /** Whether there is an internet connection. Offline errors wait for it, then retry by themselves. */
    private val online: StateFlow<Boolean> = MutableStateFlow(true),
    /** Fresh account status (connections in use), to explain a refused stream. Null when unknown. */
    private val accountStatus: suspend () -> AccountStatus? = { null },
    /** The provider's next server URL for this account, if it has more than one (TODO 23). */
    private val otherServer: suspend () -> String? = { null },
    /** Switches the account to that server URL. */
    private val useServer: suspend (String) -> Unit = {},
    /** The guide's preview player already playing this channel, to carry on with (TODO 38). */
    handedOver: ExoPlayer? = null,
    /** Tells the profile's Trakt what is being watched (TODO 26); null in tests and without Trakt. */
    private val trakt: dev.jbos.data.repo.TraktRepository? = null,
    /** Episodes: the real intro, recap and credits times by (series name, year, season, episode); null in tests. */
    private val skipTimes: (suspend (String, Int?, Int, Int) -> EpisodeTimes?)? = null,
    /** Films and episodes: subtitles from OpenSubtitles when the stream has none; null in tests and without a key. */
    private val subtitles: SubtitleRepository? = null,
    /** The app's sleep timer (it outlives this player); tests get their own. */
    private val sleepTimer: SleepTimer = SleepTimer(appScope),
) : ViewModel() {

    /** For the subtitle file hash: two small range reads of the stream. */
    private val hashClient: OkHttpClient = httpClient

    /** Set while [player] is the guide's preview, still playing the channel: its first tune keeps it going. */
    private var continuingPreview = handedOver != null

    /** Set when playback stopped because the connection was down: retried when it comes back. */
    private var waitingForNetwork = false

    /** Live channels that failed recently: zapping skips them, and playing one clears it. */
    private val failedChannels: StateFlow<Set<Long>> = library.failedChannelIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private fun showOffline() {
        JbosLog.i(TAG, "Playback stopped: no internet connection; will retry when it's back")
        reconnectJob?.cancel()
        waitingForNetwork = true
        _state.update { it.copy(reconnecting = false, isBuffering = false, error = PlaybackErrors.OFFLINE) }
    }

    private val _state = MutableStateFlow(
        PlayerUiState(
            title = route.title.orEmpty().let { if (route.kind == PlayerKind.MOVIE) DisplayTitle.of(it) else it },
            isLive = route.kind == PlayerKind.LIVE,
            isEpisode = route.kind == PlayerKind.EPISODE,
        ),
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val audioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

    val player: ExoPlayer = handedOver?.apply {
        // The preview was muted, capped at 720p and cropped: make it a full-screen player.
        volume = 1f
        setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        setWakeMode(C.WAKE_MODE_NETWORK)
        setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
        trackSelectionParameters = trackSelectionParameters.buildUpon().clearVideoSizeConstraints().build()
    } ?: ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            // OkHttp follows http<->https redirects, which IPTV load balancers commonly use.
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(httpClient).setUserAgent(AppContainer.USER_AGENT),
            ).setSubtitleParserFactory(SafeSubtitleParserFactory()),
        )
        .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setLoadControl(if (route.kind == PlayerKind.LIVE) liveLoadControl() else vodLoadControl())
        .build()

    /** Episodes: the episode playing, and the series details (loaded in the background) for "next". */
    private var episode: Episode? = if (route.kind == PlayerKind.EPISODE) {
        Episode(
            id = route.streamId,
            seriesId = route.seriesId,
            season = route.season,
            number = route.episodeNumber.takeIf { it >= 0 },
            title = route.title.orEmpty(),
            containerExtension = route.containerExtension,
            durationSecs = null,
            plot = null,
            imageUrl = null,
        )
    } else {
        null
    }
    private var seriesDetails: SeriesDetails? = null

    /**
     * Episodes: what was learned about the show's intro and credits, this episode's real times
     * (IntroDB, when known), the markers in use (the two together), and whether the pop-up was
     * dismissed for this episode.
     */
    private var learned = ShowMarkers()
    private var episodeTimes: EpisodeTimes? = null
    private var timesJob: Job? = null
    private var markers = ShowMarkers()
    private var nextUpDismissed = false
    /** Settings → Playback → Next episode: off, the pop-up waits for OK instead of counting down. */
    private var autoplayNext = true
    /** Settings → Playback → Intros and recaps: skipped by themselves, each once an episode. */
    private var autoSkip = false
    private var autoSkippedIntro = false
    private var autoSkippedRecap = false

    private var zapList: List<Channel> = emptyList()
    private var zapIndex = -1

    /** The category the zap list comes from (a provider category, Favourites or one of the user's lists). */
    private var zapCategoryId: String? = null

    /** A channel within the list it zaps through. */
    private data class ZapPosition(val list: List<Channel>, val index: Int, val categoryId: String? = null) {
        val channel: Channel? get() = list.getOrNull(index)
    }
    /** Live: the channel actually tuned (not just shown while zapping), and the one before it. */
    private var tuned: ZapPosition? = null
    private var previous: ZapPosition? = null
    private var tuneJob: Job? = null
    /** When Up/Down was last pressed (elapsed ms): a press after a pause tunes at once. */
    private var lastZapAt = Long.MIN_VALUE / 2

    /** When the current item was set ([System.nanoTime]); 0 once it has been reported ready. */
    private var mediaSetAt = 0L
    private var loggedVideoFormat: String? = null

    // Skip/scan marker state (declared before init: setMedia resets it).
    private val scrubber = Scrubber()
    private var commitJob: Job? = null
    private var scanJob: Job? = null
    private var playAfterScanCancel = false

    // Quiet reconnects after a dropped stream.
    private var reconnectAttempts = 0
    /** The remembered audio language (see [selectAudioTrack]). */
    private var preferredAudioLanguage: String? = null
    private var reconnectJob: Job? = null
    private var stableJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING, ended = playbackState == Player.STATE_ENDED) }
            when (playbackState) {
                Player.STATE_READY -> {
                    if (mediaSetAt != 0L) {
                        JbosLog.i(TAG, "Ready to play after ${JbosLog.msSince(mediaSetAt)} ms")
                        mediaSetAt = 0L
                    }
                    // A channel marked as not working plays again: unmark it.
                    _state.value.channel?.id?.takeIf { _state.value.isLive && it in failedChannels.value }?.let { id ->
                        JbosLog.i(TAG, "Channel $id plays again")
                        appScope.launch { library.clearChannelFailure(id) }
                    }
                    if (_state.value.reconnecting) {
                        JbosLog.i(TAG, "Reconnected")
                        _state.update { it.copy(reconnecting = false) }
                    }
                    // Playing smoothly for a while earns the stream its reconnect attempts back.
                    if (reconnectAttempts > 0 && stableJob?.isActive != true) {
                        stableJob = viewModelScope.launch {
                            delay(ReconnectPolicy.STABLE_MS)
                            reconnectAttempts = 0
                        }
                    }
                }
                Player.STATE_BUFFERING -> if (mediaSetAt == 0L) JbosLog.i(TAG, "Rebuffering")
                Player.STATE_ENDED -> {
                    JbosLog.i(TAG, "Playback ended")
                    tellTrakt(dev.jbos.xtream.trakt.ScrobbleAction.STOP, finished = true)
                    // Watched to the end: nothing left to resume.
                    // The saves run in the app scope: the player may close straight after.
                    when (route.kind) {
                        PlayerKind.MOVIE -> {
                            // Really over: off the Watchlist too. A stream that stopped early keeps
                            // its place to resume from.
                            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                            val position = player.currentPosition
                            appScope.launch {
                                when {
                                    duration == 0L -> library.clearPosition(route.streamId)
                                    nearlyDone(position, duration) -> library.markMovieWatched(route.streamId)
                                    else -> library.savePosition(route.streamId, position, duration)
                                }
                            }
                            finished()
                            endSleepTimer()
                        }
                        PlayerKind.EPISODE -> episode?.let { ep ->
                            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 1L
                            appScope.launch { library.markEpisodeWatched(ep, duration) }
                            // The last one, or the series never loaded: nothing can play next, so close.
                            val last = seriesDetails?.nextAfter(ep) == null
                            when {
                                last -> { finished(); endSleepTimer() }
                                // The sleep timer was set for this episode: stop here, if it really
                                // ended (a stream that stopped early stays, as a film's does).
                                sleepAtEnd -> if (nearlyDone(player.currentPosition, duration)) {
                                    JbosLog.i(TAG, "Sleep timer: the episode ended, stopping")
                                    sleepTimer.endReached()
                                } else {
                                    JbosLog.w(TAG, "Ended at ${Format.clock(player.currentPosition)} of ${Format.clock(duration)} with the sleep timer at the end: staying")
                                    updateEpisodeMarkers()
                                }
                                autoplayNext -> autoplayNextEpisode(fromCredits = false)
                                else -> updateEpisodeMarkers()
                            }
                        }
                        PlayerKind.CATCHUP -> { finished(); endSleepTimer() }
                        // A live channel never ends: the provider dropped it. Tune it again, as after an error.
                        PlayerKind.LIVE -> reconnectAfterLiveEnded()
                    }
                }
                else -> Unit
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            _state.update { it.copy(playWhenReady = playWhenReady) }
            if (!playWhenReady && traktPlaying) tellTrakt(dev.jbos.xtream.trakt.ScrobbleAction.PAUSE)
            if (playWhenReady) reopenAfterLongPause() else closeAfterLongPause()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            // Started or unpaused (a rebuffer doesn't count: playWhenReady stays on).
            if (isPlaying && !traktPlaying) tellTrakt(dev.jbos.xtream.trakt.ScrobbleAction.START)
            // Pausing (or the app going to the background) is a natural point to save.
            if (!isPlaying) saveResumePoint(viewModelScope)
        }

        /** The provider closed a live stream: reconnect at the live edge, a few times, then say so. */
        private fun reconnectAfterLiveEnded() {
            if (!online.value) return showOffline()
            val pause = ReconnectPolicy.delayBefore(reconnectAttempts)
            if (pause == null) {
                _state.update { it.copy(reconnecting = false, isBuffering = false, error = PlaybackErrors.LIVE_ENDED) }
                return
            }
            reconnectAttempts++
            stableJob?.cancel()
            JbosLog.i(TAG, "Live stream ended: reconnecting (attempt $reconnectAttempts of ${ReconnectPolicy.DELAYS_MS.size}) in $pause ms")
            _state.update { it.copy(reconnecting = true, isBuffering = true) }
            reconnectJob?.cancel()
            reconnectJob = viewModelScope.launch {
                delay(pause)
                if (!online.value) return@launch showOffline()
                // An ended player ignores prepare(): stop it first, so the stream is opened again, not replayed.
                player.stop()
                player.seekToDefaultPosition()
                player.prepare()
                playUnlessHidden()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // A live stream that fell behind its window just needs to jump back to the live edge.
            JbosLog.w(TAG, "Playback error ${error.errorCodeName}", error.cause ?: error)
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                JbosLog.i(TAG, "Fell behind the live window: jumping back to the live edge")
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            if (!online.value) return showOffline()
            val httpCode = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            // A film or episode that can't be read from here reads the same way again: say so, not "connection".
            val readingFault = !_state.value.isLive &&
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED && PlaybackErrors.isReadingFault(error)
            val pause = if (!readingFault && ReconnectPolicy.isRecoverable(error.errorCode, httpCode, _state.value.isLive)) {
                ReconnectPolicy.delayBefore(reconnectAttempts)
            } else {
                null
            }
            if (pause != null) {
                reconnectAttempts++
                stableJob?.cancel()
                JbosLog.i(TAG, "Reconnecting (attempt $reconnectAttempts of ${ReconnectPolicy.DELAYS_MS.size}) in $pause ms")
                _state.update { it.copy(reconnecting = true, isBuffering = true) }
                reconnectJob?.cancel()
                reconnectJob = viewModelScope.launch {
                    delay(pause)
                    if (!online.value) return@launch showOffline()
                    // Live picks up at the live edge; movies and episodes where they stopped.
                    if (_state.value.isLive) player.seekToDefaultPosition()
                    player.prepare()
                    playUnlessHidden()
                }
                return
            }
            _state.update { it.copy(reconnecting = false) }
            val shown = if (readingFault) PlaybackErrors.UNREADABLE else PlaybackErrors.describe(error, _state.value.isLive)
            _state.update { it.copy(error = shown, isBuffering = false) }
            if (!readingFault && PlaybackErrors.mightBeConnectionLimit(error.errorCode, httpCode)) explainConnectionLimit(shown)
            // Retries didn't help: grey the channel out in the guide until it plays again.
            _state.value.channel?.id?.takeIf { _state.value.isLive }?.let { id ->
                JbosLog.i(TAG, "Channel $id failed to play: marking it as not working")
                appScope.launch { library.recordChannelFailure(id) }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val subtitles = trackOptions(tracks, C.TRACK_TYPE_TEXT)
            _state.update { it.copy(audioTracks = trackOptions(tracks, C.TRACK_TYPE_AUDIO), subtitleTracks = subtitles) }
            logSubtitles(subtitles)
            if (!tracks.isEmpty) {
                tracksKnown = true
                maybeShowOnlineSubtitles()
                maybeFindSubtitles(subtitles)
            }
            logVideoFormat(tracks)
        }
    }

    /** The latest download speed estimate, for the Info panel. */
    private var bandwidthBps: Long? = null
    private val analytics = object : AnalyticsListener {
        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            bandwidthBps = bitrateEstimate
        }
    }
    private var streamInfoJob: Job? = null

    /** Shows or hides the Info panel; while shown it is refreshed every second. */
    fun toggleStreamInfo(): Boolean {
        if (streamInfoJob?.isActive == true) {
            streamInfoJob?.cancel()
            _state.update { it.copy(streamInfo = null) }
            return false
        }
        streamInfoJob = viewModelScope.launch {
            while (true) {
                _state.update { it.copy(streamInfo = readStreamInfo()) }
                delay(1_000)
            }
        }
        return true
    }

    private fun readStreamInfo(): StreamInfo {
        val video = player.videoFormat
        val audio = player.audioFormat
        val counters = player.videoDecoderCounters?.also { it.ensureUpdated() }
        fun Int.known() = takeIf { it != MediaFormat.NO_VALUE }
        return StreamInfo(
            width = video?.width?.known(),
            height = video?.height?.known(),
            frameRate = video?.frameRate?.takeIf { it != MediaFormat.NO_VALUE.toFloat() },
            videoMime = video?.sampleMimeType,
            audioMime = audio?.sampleMimeType,
            audioChannels = audio?.channelCount?.known(),
            bitrateBps = (video?.bitrate?.known() ?: video?.averageBitrate?.known())?.plus(audio?.bitrate?.known() ?: 0),
            bandwidthBps = bandwidthBps,
            droppedFrames = counters?.droppedBufferCount,
            renderedFrames = counters?.renderedOutputBufferCount,
        )
    }

    init {
        player.addAnalyticsListener(analytics)
        viewModelScope.launch {
            online.collect { isOnline ->
                if (isOnline && waitingForNetwork) {
                    waitingForNetwork = false
                    JbosLog.i(TAG, "Internet connection is back: retrying")
                    retry()
                }
            }
        }
        player.addListener(listener)
        player.playWhenReady = true
        viewModelScope.launch {
            // The subtitle choice must be known before the first stream opens.
            _state.update { it.copy(subtitlePrefs = settings.subtitles.first()) }
            preferredAudioLanguage = runCatching { settings.audioLanguage.first() }.getOrNull()
            start()
        }
        viewModelScope.launch {
            settings.subtitles.collect { prefs -> _state.update { it.copy(subtitlePrefs = prefs) } }
        }
        if (route.kind == PlayerKind.EPISODE) {
            viewModelScope.launch { settings.autoplayNext.collect { autoplayNext = it } }
            viewModelScope.launch { settings.autoSkipIntros.collect { autoSkip = it } }
        }
        if (route.kind != PlayerKind.LIVE) {
            viewModelScope.launch {
                val mode = runCatching { repo.pictureMode(null) }.getOrDefault(PictureMode.FIT)
                _state.update { it.copy(pictureMode = mode) }
            }
            // Save the resume point regularly too, in case the app is killed mid-movie.
            viewModelScope.launch {
                while (true) {
                    delay(SAVE_INTERVAL_MS)
                    if (player.isPlaying) saveResumePoint(viewModelScope)
                }
            }
        }
        if (route.kind == PlayerKind.EPISODE) {
            viewModelScope.launch {
                seriesDetails = runCatching { repo.seriesDetails(route.seriesId) }
                    .onFailure { JbosLog.w(TAG, "Couldn't load series ${route.seriesId} for next episode", it) }
                    .getOrNull()
                updateNextEpisode()
                episode?.let(::loadEpisodeTimes)
            }
            viewModelScope.launch {
                learned = runCatching { repo.showMarkers(route.seriesId) }.getOrDefault(ShowMarkers())
                markers = EpisodeMarkers.forEpisode(learned, episodeTimes)
                _state.update { it.copy(introEndMs = markers.introEndMs, recapEndMs = markers.recapEndMs) }
                // Follow playback for "Skip intro" and the "Next episode" pop-up.
                while (true) {
                    updateEpisodeMarkers()
                    delay(MARKER_TICK_MS)
                }
            }
        }
        if (route.kind == PlayerKind.LIVE) {
            // Keep the favourite star and the guide in step with the channel on screen.
            viewModelScope.launch {
                library.favoriteIds(ContentType.LIVE)
                    .combine(_state.map { it.channel?.id }.distinctUntilChanged()) { favs, id -> id != null && id in favs }
                    .collect { fav -> _state.update { it.copy(isFavorite = fav) } }
            }
            viewModelScope.launch {
                _state.map { it.channel?.epgChannelId }.distinctUntilChanged()
                    .flatMapLatest { id -> if (id.isNullOrBlank()) flowOf(null) else epg.nowNext(listOf(id)).map { it[id] } }
                    .collect { nn -> _state.update { it.copy(nowNext = nn) } }
            }
        }
    }

    /**
     * A refused stream may mean the account's connections are all in use elsewhere. Checks the
     * account and, if so, replaces [shown] with a clear message (unless the error changed meanwhile).
     */
    private fun explainConnectionLimit(shown: PlayerError) {
        viewModelScope.launch {
            val status = runCatching { accountStatus() }
                .onFailure { JbosLog.w(TAG, "Couldn't check the account's connections", it) }
                .getOrNull()
            val limit = PlaybackErrors.connectionLimit(status)
            JbosLog.i(TAG, "Account connections: ${status?.activeConnections ?: "?"} of ${status?.maxConnections ?: "?"}")
            if (limit != null) {
                // Not the channel's fault: don't mark it as not working.
                _state.value.channel?.id?.let { id -> appScope.launch { library.clearChannelFailure(id) } }
                _state.update { if (it.error == shown) it.copy(error = limit) else it }
            }
        }
    }

    /** Live: adds or removes the current channel from Favourites; returns whether it is now one. */
    fun toggleFavorite(): Boolean? {
        val channel = _state.value.channel ?: return null
        val nowFavorite = !_state.value.isFavorite
        viewModelScope.launch { library.setFavorite(ContentType.LIVE, channel.id, nowFavorite) }
        return nowFavorite
    }

    // ---------- Sleep timer ----------

    init {
        viewModelScope.launch {
            sleepTimer.timeUp.collect {
                JbosLog.i(TAG, "Sleep timer: time's up, stopping")
                player.pause()
                _state.update { it.copy(asleep = true) }
            }
        }
    }
    /** The sleep timer, while one is set. */
    val sleep: StateFlow<SleepTimer.State?> = sleepTimer.state

    /** Off, (at the end of this one,) 30, 60, 90, 120 minutes, off: returns the new choice (null: off). */
    fun cycleSleepTimer(): SleepTimer.State? = sleepTimer.cycle(canEnd = route.kind != PlayerKind.LIVE)

    /** The sleep timer is set to stop at the end of this film, episode or programme: nothing plays on. */
    private val sleepAtEnd get() = sleepTimer.state.value?.atEnd == true

    /** Plays the next episode by itself: on in Settings, and no sleep timer stopping at the end. */
    private val autoplayOn get() = autoplayNext && !sleepAtEnd

    /** Still watching: turns the sleep timer off. */
    fun cancelSleepTimer() = sleepTimer.cancel()

    /** Episodes that started by themselves since the last key press. */
    private var autoplayedInARow = 0

    /** When a key was last pressed in the player (or it opened). */
    private var lastInteractionAt = System.currentTimeMillis()

    /** A key was pressed: someone is watching. */
    fun noteInteraction() {
        autoplayedInARow = 0
        lastInteractionAt = System.currentTimeMillis()
    }

    init {
        // Live never ends by itself: after hours with no key pressed, ask (unless a timer is set already).
        if (route.kind == PlayerKind.LIVE) {
            viewModelScope.launch {
                while (true) {
                    delay(LIVE_IDLE_CHECK_MS)
                    val idle = System.currentTimeMillis() - lastInteractionAt
                    if (idle >= LIVE_IDLE_MS && sleepTimer.state.value == null && player.isPlaying) {
                        JbosLog.i(TAG, "Live for ${idle / 60_000} min with no key pressed: asking if still watching")
                        sleepTimer.warnNow("No buttons pressed for ${LIVE_IDLE_MS / 3_600_000} hours.")
                        lastInteractionAt = System.currentTimeMillis()
                    }
                }
            }
        }
    }

    /**
     * The next episode, started by itself (the countdown ran out, or the episode ended). After
     * [AUTOPLAY_CHECK_AFTER] in a row with no key pressed, it asks "Still watching?" too: nobody
     * answering stops playback rather than playing on all night.
     */
    private fun autoplayNextEpisode(fromCredits: Boolean) {
        val before = episode
        playNextEpisode(fromCredits)
        if (episode === before) return // the last one: nothing played
        autoplayedInARow++
        // Not over a sleep timer the user set: that already stops it, and asking would replace it.
        if (autoplayedInARow >= AUTOPLAY_CHECK_AFTER && sleepTimer.state.value == null) {
            JbosLog.i(TAG, "$autoplayedInARow episodes in a row with no key pressed: asking if still watching")
            sleepTimer.warnNow("$autoplayedInARow episodes have played in a row.")
            autoplayedInARow = 0
        }
    }

    // ---------- Trakt (TODO 26) ----------

    /** Whether Trakt was last told this film or episode is playing. */
    private var traktPlaying = false
    /** Started on Trakt and not stopped yet (paused counts as open): leaving sends the stop. */
    private var traktOpen = false

    /**
     * Tells Trakt (if this profile is signed in) that the film or episode started, paused or
     * stopped, with how far through it is. Stopping below 80 % leaves it part-watched on Trakt;
     * at 80 % or more Trakt counts it as watched. [finished]: it played to the end.
     */
    private fun tellTrakt(action: dev.jbos.xtream.trakt.ScrobbleAction, finished: Boolean = false) {
        val trakt = trakt ?: return
        if (route.kind != PlayerKind.MOVIE && route.kind != PlayerKind.EPISODE) return
        traktPlaying = action == dev.jbos.xtream.trakt.ScrobbleAction.START
        traktOpen = action != dev.jbos.xtream.trakt.ScrobbleAction.STOP
        val duration = durationOrNull()
        val progress = when {
            finished -> 100.0
            duration == null -> return
            else -> player.currentPosition * 100.0 / duration
        }
        val ep = episode
        trakt.scrobble({
            when (route.kind) {
                PlayerKind.MOVIE -> repo.movie(route.streamId)?.let { dev.jbos.data.repo.WatchItem.Movie(it.name, it.year, repo.tmdbId(it.id)) }
                    ?: route.title?.let { dev.jbos.data.repo.WatchItem.Movie(it, null) }
                PlayerKind.EPISODE -> ep?.number?.let { number ->
                    val series = repo.seriesItem(route.seriesId)
                    (series?.name ?: route.seriesName)?.let { dev.jbos.data.repo.WatchItem.Episode(it, series?.year, ep.season, number, repo.showTmdbId(route.seriesId)) }
                }
                else -> null
            }
        }, action, progress)
    }

    /**
     * Leaving a nearly finished film (the last 10 minutes, or past 90 %), or the last episode of a
     * season: its page asks for a 👍 / 👎 for Trakt, unless already rated (TODO 26).
     */
    private fun askToRate() {
        val trakt = trakt ?: return
        val duration = durationOrNull() ?: return
        val position = if (player.playbackState == Player.STATE_ENDED) duration else player.currentPosition
        if (!nearlyDone(position, duration)) return
        when (route.kind) {
            PlayerKind.MOVIE -> appScope.launch {
                val movie = repo.movie(route.streamId) ?: return@launch
                trakt.askToRate(dev.jbos.data.repo.RatePrompt("movie", movie.id, movie.name, movie.year, repo.tmdbId(movie.id)))
            }
            PlayerKind.EPISODE -> {
                val ep = episode ?: return
                val lastInSeason = seriesDetails?.episodesIn(ep.season)?.mapNotNull { it.number }?.maxOrNull()
                if (ep.number == null || ep.number != lastInSeason) return
                appScope.launch {
                    val series = repo.seriesItem(route.seriesId) ?: return@launch
                    val year = series.year ?: dev.jbos.domain.rules.TitleNormalizer.extractYear(series.name)
                    trakt.askToRate(dev.jbos.data.repo.RatePrompt("show", series.id, series.name, year, repo.showTmdbId(series.id)))
                }
            }
            else -> Unit
        }
    }

    /** Movies and episodes: stores how far playback got. The repository ignores positions too close to either end. */
    private fun saveResumePoint(scope: CoroutineScope) {
        if (route.kind == PlayerKind.LIVE || route.kind == PlayerKind.CATCHUP || player.currentMediaItem == null) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val position = player.currentPosition
        if (player.playbackState == Player.STATE_ENDED) return // handled as "watched"
        when (route.kind) {
            PlayerKind.MOVIE -> scope.launch { library.savePosition(route.streamId, position, duration) }
            PlayerKind.EPISODE -> episode?.let { ep -> scope.launch { library.saveEpisodePosition(ep, position, duration) } }
            PlayerKind.LIVE, PlayerKind.CATCHUP -> Unit
        }
    }

    // ---------- Episodes ----------

    /**
     * Plays the episode after the current one, if the series has one. [fromCredits]: moving on
     * from the end credits (the pop-up), so the current episode counts as watched.
     */
    fun playNextEpisode(fromCredits: Boolean = false) {
        val current = episode ?: return
        val next = seriesDetails?.nextAfter(current) ?: return
        // Only ever by hand with "at the end of this episode" set (it stops autoplay): someone's awake
        // and moving on, and the episode it was for is done with.
        if (sleepAtEnd) {
            JbosLog.i(TAG, "Sleep timer at the end: off, the next episode was chosen")
            sleepTimer.cancel()
        }
        val duration = durationOrNull()
        val remaining = duration?.let { it - player.currentPosition }
        val inCredits = fromCredits || (remaining != null && remaining <= EpisodeMarkers.MAX_CREDITS_MS)
        when {
            player.playbackState == Player.STATE_ENDED -> Unit // already marked watched
            inCredits && duration != null -> {
                // Pressed "Next episode" before the pop-up appeared: that's how long this show's credits are.
                if (!fromCredits && episodeTimes == null && remaining != null && remaining > EpisodeMarkers.creditsLength(markers, duration)) {
                    EpisodeMarkers.learnCredits(markers, remaining)?.let {
                        JbosLog.i(TAG, "Credits learned: ${Format.clock(remaining)} before the end")
                        saveMarkers(it)
                    }
                }
                appScope.launch { library.markEpisodeWatched(current, duration) }
            }
            // Leaving the current episode before its end: remember how far it got.
            else -> saveResumePoint(viewModelScope)
        }
        if (traktOpen) tellTrakt(dev.jbos.xtream.trakt.ScrobbleAction.STOP)
        episode = next
        val title = episodeTitle(next)
        _state.update { it.copy(title = title) }
        updateNextEpisode()
        episodeTimes = null
        markers = learned
        _state.update { it.copy(introEndMs = markers.introEndMs, recapEndMs = markers.recapEndMs) }
        loadEpisodeTimes(next)
        viewModelScope.launch {
            try {
                val url = repo.episodeStreamUrl(next.id, next.containerExtension)
                setMedia(url, title, "episode ${next.id}")
            } catch (e: Exception) {
                JbosLog.w(TAG, "Can't start episode ${next.id}", e)
                _state.update { it.copy(error = PlayerError("Can't start playback", Format.error(e)), isBuffering = false) }
            }
        }
    }

    /** Uses [updated] for this episode and keeps it for the show (without this episode's own credits time). */
    private fun saveMarkers(updated: ShowMarkers) {
        markers = updated
        learned = updated.copy(creditsStartMs = null, introExact = false, recapExact = false)
        _state.update { it.copy(introEndMs = updated.introEndMs, recapEndMs = updated.recapEndMs) }
        val keep = learned
        appScope.launch { runCatching { repo.setShowMarkers(route.seriesId, keep) } }
    }

    /** Looks up [ep]'s real intro, recap and credits times; they replace the learned ones when they come. */
    private fun loadEpisodeTimes(ep: Episode) {
        val lookup = skipTimes ?: return
        val number = ep.number ?: return
        val name = seriesDetails?.series?.name ?: route.seriesName ?: return
        val year = seriesDetails?.series?.year
        timesJob?.cancel()
        timesJob = viewModelScope.launch {
            val times = lookup(name, year, ep.season, number) ?: return@launch
            if (episode?.id != ep.id) return@launch
            episodeTimes = times
            markers = EpisodeMarkers.forEpisode(learned, times)
            _state.update { it.copy(introEndMs = markers.introEndMs, recapEndMs = markers.recapEndMs) }
            JbosLog.i(
                TAG,
                "Skip times for ${ep.code}: intro ${span(times.introStartMs, times.introEndMs)}, recap ${span(times.recapStartMs, times.recapEndMs)}, " +
                    "credits from ${times.creditsStartMs?.let(Format::clock) ?: "unknown"}",
            )
        }
    }

    private fun span(start: Long?, end: Long?) = if (start != null && end != null) "${Format.clock(start)}-${Format.clock(end)}" else "unknown"

    private fun updateEpisodeMarkers() {
        val duration = durationOrNull()
        val ended = player.playbackState == Player.STATE_ENDED
        // With autoplay off, the pop-up stays up after the episode ends, waiting for OK.
        val usable = duration != null && player.currentMediaItem != null && _state.value.error == null &&
            (!ended || !autoplayOn) && !scrubber.isActive
        val position = player.currentPosition
        val skipIntro = usable && !ended && EpisodeMarkers.showSkipIntro(markers, position)
        val skipRecap = usable && !ended && EpisodeMarkers.showSkipRecap(markers, position)
        val nextTitle = _state.value.nextEpisodeTitle
        val countdown = when {
            !usable || nextTitle == null -> null
            // Over (autoplay off): it asks again even if dismissed in the credits, or nothing would.
            ended -> 0L
            nextUpDismissed -> null
            else -> EpisodeMarkers.nextUpCountdown(markers, position, duration!!)
        }
        _state.update { it.copy(skipIntro = skipIntro, skipRecap = skipRecap, nextUp = countdown?.let { s -> nextUpUi(nextTitle!!, s).copy(autoplay = autoplayOn) }) }
        if (autoSkip && player.isPlaying) {
            when {
                skipIntro && !autoSkippedIntro -> { autoSkippedIntro = true; skipIntro(); notice("Intro skipped") }
                skipRecap && !autoSkippedRecap -> { autoSkippedRecap = true; skipRecap(); notice("Recap skipped") }
            }
        }
        if (autoplayOn && countdown == 0L && player.isPlaying) {
            JbosLog.i(TAG, "Countdown finished: next episode")
            autoplayNextEpisode(fromCredits = true)
        }
    }

    private fun notice(text: String) {
        _state.update { it.copy(skipNotice = SkipNotice((it.skipNotice?.id ?: 0) + 1, text)) }
    }

    /** Episodes: OK on "Skip intro". */
    fun skipIntro() {
        val end = markers.introEndMs ?: return
        JbosLog.i(TAG, "Skip intro: ${Format.clock(player.currentPosition)} to ${Format.clock(end)}")
        player.seekTo(end)
        _state.update { it.copy(skipIntro = false) }
    }

    /** Episodes: OK on "Skip recap". */
    fun skipRecap() {
        val end = markers.recapEndMs ?: return
        JbosLog.i(TAG, "Skip recap: ${Format.clock(player.currentPosition)} to ${Format.clock(end)}")
        player.seekTo(end)
        _state.update { it.copy(skipRecap = false) }
    }

    /** Episodes, from the menu: the recap ends at the current position. */
    fun markRecapEnd(): Long? {
        if (route.kind != PlayerKind.EPISODE) return null
        val position = player.currentPosition
        if (position < MIN_INTRO_MARK_MS) return null
        saveMarkers(EpisodeMarkers.markRecapEnd(markers, position))
        JbosLog.i(TAG, "Recap end marked at ${Format.clock(position)}")
        return position
    }

    fun forgetRecap() {
        saveMarkers(EpisodeMarkers.forgetRecap(markers))
        JbosLog.i(TAG, "Recap forgotten")
    }

    /** Episodes: Back on the pop-up keeps watching. The episode was still going, so later episodes show it later. */
    fun dismissNextUp() {
        nextUpDismissed = true
        _state.update { it.copy(nextUp = null) }
        // The episode is over: nothing to keep watching, so the player closes.
        if (player.playbackState == Player.STATE_ENDED) { _state.update { it.copy(finished = true) }; return }
        val remaining = durationOrNull()?.let { it - player.currentPosition } ?: return
        if (episodeTimes?.creditsStartMs != null) return // the credits are timed: nothing to learn
        saveMarkers(EpisodeMarkers.creditsDismissed(markers, remaining))
        JbosLog.i(TAG, "Next episode pop-up dismissed with ${Format.clock(remaining)} left")
    }

    /** Episodes, from the menu: the intro ends at the current position. */
    fun markIntroEnd(): Long? {
        if (route.kind != PlayerKind.EPISODE) return null
        val position = player.currentPosition
        if (position < MIN_INTRO_MARK_MS) return null // nothing has played yet
        saveMarkers(EpisodeMarkers.markIntroEnd(markers, position))
        JbosLog.i(TAG, "Intro end marked at ${Format.clock(position)}")
        return position
    }

    fun forgetIntro() {
        saveMarkers(EpisodeMarkers.forgetIntro(markers))
        JbosLog.i(TAG, "Intro forgotten")
    }

    /** The pop-up for the episode after this one: its own title and picture when the series is loaded. */
    private fun nextUpUi(fallbackTitle: String, secondsLeft: Long): NextUpUi {
        val next = episode?.let { seriesDetails?.nextAfter(it) }
            ?: return NextUpUi(fallbackTitle, secondsLeft)
        val show = DisplayTitle.of(seriesDetails?.series?.name ?: route.seriesName.orEmpty()).takeIf { it.isNotBlank() }
        return NextUpUi(
            title = DisplayTitle.episode(next.title, route.seriesName) ?: next.number?.let { "Episode $it" } ?: fallbackTitle,
            secondsLeft = secondsLeft,
            code = next.code,
            imageUrl = next.imageUrl ?: seriesDetails?.series?.posterUrl,
            showName = show,
        )
    }

    private fun updateNextEpisode() {
        val next = episode?.let { seriesDetails?.nextAfter(it) }
        _state.update { it.copy(nextEpisodeTitle = next?.let { n -> listOfNotNull(n.code, DisplayTitle.episode(n.title, route.seriesName)).joinToString(" · ") }) }
    }

    private fun episodeTitle(ep: Episode): String =
        listOfNotNull(route.seriesName?.let(DisplayTitle::of), ep.code, DisplayTitle.episode(ep.title, route.seriesName)).joinToString("  ·  ")

    // ---------- The video's frame rate, for the TV's refresh rate (TODO 41) ----------

    private val _frameRate = MutableStateFlow<Float?>(null)
    /**
     * The playing video's frame rate once known. It stays at the last value while a new channel
     * is measured, so zapping between channels with the same rate doesn't switch the TV again.
     */
    val frameRate: StateFlow<Float?> = _frameRate.asStateFlow()
    private var frameRateJob: Job? = null

    /** Frames the decoder has put out so far (shown, skipped or dropped). */
    private fun framesOut(): Int? = player.videoDecoderCounters?.let { c ->
        c.ensureUpdated()
        c.renderedOutputBufferCount + c.skippedOutputBufferCount + c.droppedBufferCount
    }

    /** Finds the frame rate: from the stream if it says (films usually do), otherwise by counting frames for 2 s. */
    private fun measureFrameRate() {
        frameRateJob?.cancel()
        frameRateJob = viewModelScope.launch {
            while (!(player.playbackState == Player.STATE_READY && player.isPlaying)) delay(250)
            val stated = player.videoFormat?.frameRate?.takeIf { it > 0 && FrameRateMatch.smoothRates(it).isNotEmpty() }
            val fps = stated ?: run {
                delay(1_000) // past the first frames, which come in a burst
                val f1 = framesOut() ?: return@launch
                val t1 = android.os.SystemClock.elapsedRealtime()
                delay(2_000)
                val f2 = framesOut() ?: return@launch
                FrameRateMatch.measured(f2 - f1, android.os.SystemClock.elapsedRealtime() - t1)
            }
            JbosLog.i(TAG, "Frame rate: " + (fps?.let { "$it fps" + if (stated != null) "" else " (measured)" } ?: "unknown"))
            if (fps != null) _frameRate.value = fps
        }
    }

    private val _canSwitchServer = MutableStateFlow(false)
    /** Whether the error panel offers "Try another server". */
    val canSwitchServer: StateFlow<Boolean> = _canSwitchServer.asStateFlow()

    init {
        viewModelScope.launch { _canSwitchServer.value = runCatching { otherServer() }.getOrNull() != null }
    }

    /** After a failure: switch to the provider's next server URL and reopen what was playing (TODO 23). */
    fun tryAnotherServer() {
        viewModelScope.launch {
            val next = runCatching { otherServer() }.getOrNull() ?: return@launch
            if (runCatching { useServer(next) }.isFailure) return@launch
            // The URL isn't logged: the log only ever names what is played.
            JbosLog.i(TAG, "Switched to another of the provider's servers")
            reconnectJob?.cancel()
            reconnectAttempts = 0
            _state.update { it.copy(error = null, isBuffering = true) }
            val position = player.currentPosition
            if (route.kind == PlayerKind.LIVE) {
                val channel = _state.value.channel
                tune(channel?.id ?: route.streamId, channel?.name ?: route.title.orEmpty())
            } else {
                start(startPositionMs = position.takeIf { it > 0 } ?: route.startPositionMs)
            }
        }
    }

    private suspend fun start(startPositionMs: Long = route.startPositionMs) {
        try {
            when (route.kind) {
                PlayerKind.LIVE -> {
                    val current = repo.channel(route.streamId)
                    val categoryId = route.categoryId ?: current?.categoryId
                    zapCategoryId = categoryId
                    zapList = categoryId?.let { repo.channelsInCategory(it) }.orEmpty()
                    zapIndex = zapList.indexOfFirst { it.id == route.streamId }
                    if (zapIndex < 0 && current != null) {
                        zapList = listOf(current)
                        zapIndex = 0
                    }
                    val channel = zapList.getOrNull(zapIndex)
                    // The channel watched before this one (maybe in another category) is "previous".
                    previous = runCatching { previousFromHistory(channel?.id ?: route.streamId) }.getOrNull()
                    tuned = ZapPosition(zapList, zapIndex, zapCategoryId)
                    showChannel(channel)
                    tune(channel?.id ?: route.streamId, channel?.name ?: route.title.orEmpty())
                }
                PlayerKind.CATCHUP -> {
                    val url = repo.catchupUrl(route.streamId, route.catchupStartMs, route.catchupEndMs - route.catchupStartMs)
                    setMedia(url, route.title.orEmpty(), "catch-up on channel ${route.streamId}", startPositionMs = startPositionMs)
                }
                PlayerKind.MOVIE -> {
                    val url = repo.movieStreamUrl(route.streamId, route.containerExtension)
                    setMedia(url, route.title.orEmpty(), "movie ${route.streamId}", startPositionMs = startPositionMs)
                }
                PlayerKind.EPISODE -> {
                    val ep = episode ?: return
                    val title = episodeTitle(ep)
                    _state.update { it.copy(title = title) }
                    val url = repo.episodeStreamUrl(ep.id, ep.containerExtension)
                    setMedia(url, title, "episode ${ep.id}", startPositionMs = startPositionMs)
                }
            }
        } catch (e: Exception) {
            JbosLog.w(TAG, "Can't start ${route.kind} ${route.streamId}", e)
            _state.update { it.copy(error = PlayerError("Can't start playback", Format.error(e)), isBuffering = false) }
        }
    }

    // ---------- Live TV ----------

    /** +1 = channel up (next in list), -1 = channel down. Wraps around the category. */
    fun zap(delta: Int) {
        if (zapList.size < 2) return
        // Skip channels that didn't play recently, unless every channel here failed.
        val failed = failedChannels.value
        val target = (1 until zapList.size)
            .map { step -> Math.floorMod(zapIndex + delta * step, zapList.size) }
            .firstOrNull { zapList[it].id !in failed }
        zapIndex = target ?: Math.floorMod(zapIndex + delta, zapList.size)
        val channel = zapList[zapIndex]
        showChannel(channel)
        // A single press tunes at once (TODO 37). Presses in quick succession are debounced:
        // pressing Up five times quickly tunes the final channel, not each one on the way.
        val now = android.os.SystemClock.elapsedRealtime()
        val wait = if (now - lastZapAt < ZAP_DEBOUNCE_MS) ZAP_DEBOUNCE_MS else 0L
        lastZapAt = now
        tuneJob?.cancel()
        tuneJob = viewModelScope.launch {
            if (wait > 0) delay(wait)
            rememberTuned(ZapPosition(zapList, zapIndex, zapCategoryId))
            tune(channel.id, channel.name)
        }
    }

    /** Live, Left: back to the previous channel; pressing again returns. */
    fun previousChannel() {
        val target = previous?.takeIf { it.channel != null } ?: return
        tuneJob?.cancel()
        zapList = target.list
        zapIndex = target.index
        zapCategoryId = target.categoryId
        val channel = target.channel!!
        JbosLog.i(TAG, "Previous channel")
        rememberTuned(target)
        showChannel(channel)
        tuneJob = viewModelScope.launch { tune(channel.id, channel.name) }
    }

    // ---------- The channel list over live TV (OK) ----------

    /** What the channel panel opens on: the zap list, its category, and the playing channel's place in it. */
    data class PanelStart(val categoryId: String?, val channels: List<Channel>, val playingIndex: Int)

    fun panelStart(): PanelStart = PanelStart(zapCategoryId, zapList, zapIndex)

    /** Live categories for the panel's second column (Favourites and the user's lists included). */
    fun liveCategories(): Flow<List<Category>> = repo.categories(ContentType.LIVE)

    suspend fun channelsIn(categoryId: String): List<Channel> = repo.channelsInCategory(categoryId)

    /** What's on now and next for the panel's channels. */
    fun nowNextFor(channels: List<Channel>): Flow<Map<String, NowNext>> = epg.nowNext(channels.epgIds())

    /** Tunes [channels][index] from the panel; Up/Down then zap through [channels] ([categoryId]). */
    fun tuneFromPanel(categoryId: String?, channels: List<Channel>, index: Int) {
        val channel = channels.getOrNull(index) ?: return
        tuneJob?.cancel()
        zapList = channels
        zapIndex = index
        zapCategoryId = categoryId
        JbosLog.i(TAG, "Channel list: channel ${channel.id}")
        rememberTuned(ZapPosition(channels, index, categoryId))
        showChannel(channel)
        tuneJob = viewModelScope.launch { tune(channel.id, channel.name) }
    }

    private fun rememberTuned(position: ZapPosition) {
        val current = tuned
        if (current?.channel?.id != position.channel?.id) previous = current
        tuned = position
        _state.update { it.copy(previousChannelName = previous?.channel?.takeIf { p -> p.id != position.channel?.id }?.name) }
    }

    /** The last channel watched before [currentId], positioned in its own category. */
    private suspend fun previousFromHistory(currentId: Long): ZapPosition? {
        val lastId = repo.lastChannelId()?.takeIf { it != currentId } ?: return null
        val inList = zapList.indexOfFirst { it.id == lastId }
        if (inList >= 0) return ZapPosition(zapList, inList, zapCategoryId)
        val channel = repo.channel(lastId) ?: return null
        val list = channel.categoryId?.let { repo.channelsInCategory(it) }.orEmpty()
        val index = list.indexOfFirst { it.id == lastId }
        return if (index >= 0) ZapPosition(list, index, channel.categoryId) else ZapPosition(listOf(channel), 0)
    }

    private fun showChannel(channel: Channel?) {
        _state.update {
            it.copy(
                channel = channel,
                title = channel?.name ?: it.title,
                channelPosition = if (zapList.size > 1) "${zapIndex + 1} / ${zapList.size}" else null,
                previousChannelName = previous?.channel?.takeIf { p -> p.id != channel?.id }?.name,
                channelChangeCount = it.channelChangeCount + 1,
                error = null,
            )
        }
    }

    private suspend fun tune(streamId: Long, title: String) {
        try {
            setMedia(repo.liveStreamUrl(streamId), title, "channel $streamId")
            val mode = runCatching { repo.pictureMode(streamId) }.getOrDefault(PictureMode.FIT)
            _state.update { it.copy(pictureMode = mode) }
            // For Continue watching on the home page.
            appScope.launch { runCatching { repo.setLastChannel(streamId) } }
        } catch (e: Exception) {
            JbosLog.w(TAG, "Can't tune channel $streamId", e)
            _state.update { it.copy(error = PlayerError("Can't start playback", Format.error(e)), isBuffering = false) }
        }
    }

    // ---------- Common ----------

    /** [logLabel] identifies the item in the log, e.g. "channel 123". Never log [url]: it holds the credentials. */
    private fun setMedia(url: String, title: String, logLabel: String, startPositionMs: Long = 0) {
        val format = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "unknown")
        JbosLog.i(TAG, "Opening $logLabel ($format)" + if (startPositionMs > 0) " from ${Format.clock(startPositionMs)}" else "")
        mediaSetAt = System.nanoTime()
        loggedVideoFormat = null
        resetScrub()
        nextUpDismissed = false
        autoSkippedIntro = false
        autoSkippedRecap = false
        reconnectJob?.cancel()
        stableJob?.cancel()
        reconnectAttempts = 0
        _state.update { it.copy(reconnecting = false) }
        _state.update { it.copy(error = null, isBuffering = true, audioTracks = emptyList(), subtitleTracks = emptyList(), skipIntro = false, skipRecap = false, nextUp = null) }
        // Clear any manual audio or subtitle pick from the previous item, then apply the remembered
        // subtitle choice: off, or the same language as last time.
        val subs = _state.value.subtitlePrefs
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredAudioLanguage(preferredAudioLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subs.enabled)
            .setPreferredTextLanguage(subs.language)
            // Many IPTV files don't label their subtitle languages: pick those when "on".
            .setSelectUndeterminedTextLanguage(subs.enabled)
            .build()
        loggedSubtitles = null
        if (continuingPreview && player.currentMediaItem?.localConfiguration?.uri?.toString() == url) {
            // Already playing from the guide's preview: carry on without reopening the stream.
            continuingPreview = false
            JbosLog.i(TAG, "Carrying on from the guide's preview")
            if (player.playbackState == Player.STATE_READY) {
                mediaSetAt = 0L
                _state.update { it.copy(isBuffering = false) }
            }
            listener.onTracksChanged(player.currentTracks) // already known: it won't fire again
            playUnlessHidden()
            measureFrameRate()
            return
        }
        continuingPreview = false
        currentUrl = url
        subtitleSearchJob?.cancel()
        autoSubtitlesTried = false
        clearOnlineSubtitles()
        val downloaded = subtitleTarget()?.let { subtitles?.cached(it, onlineLanguage.code) }
        _state.update { it.copy(subtitleSearch = null, canFindSubtitles = subtitles?.available == true && subtitleTarget() != null && downloaded == null) }
        downloaded?.let { file -> viewModelScope.launch { loadOnlineSubtitles(file, url) } }
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                .build(),
            /* startPositionMs = */ startPositionMs,
        )
        player.prepare()
        playUnlessHidden()
        measureFrameRate()
    }

    // ---------- Out of sight (Home button, screensaver) ----------

    /** The app is out of sight: nothing may start playing until it is back. */
    private var hidden = false
    /** Playing (or meant to be) when it went out of sight, or a retry wanted to start meanwhile. */
    private var playWhenShown = false

    /** Retries, reconnects and new streams start here: not behind the screensaver or the Home screen. */
    private fun playUnlessHidden() {
        if (hidden) {
            JbosLog.i(TAG, "Ready to play, but out of sight: waiting until it's back")
            player.pause()
            playWhenShown = true
        } else {
            player.play()
        }
    }

    /** The screen went out of sight: pause, remembering whether it was playing. */
    fun onHidden() {
        hidden = true
        playWhenShown = player.playWhenReady
        player.pause()
    }

    /** Back in sight: carry on if it was playing (live at the live edge). */
    fun onShown() {
        hidden = false
        if (!playWhenShown) return
        playWhenShown = false
        if (_state.value.isLive) player.seekToDefaultPosition()
        player.play()
    }

    fun retry() {
        JbosLog.i(TAG, "Retry")
        reconnectJob?.cancel()
        reconnectAttempts = 0
        mediaSetAt = System.nanoTime()
        _state.update { it.copy(error = null, isBuffering = true) }
        if (player.currentMediaItem == null) {
            viewModelScope.launch { start() }
        } else {
            if (_state.value.isLive) player.seekToDefaultPosition()
            player.prepare()
            playUnlessHidden()
        }
    }

    /** Cycles Fit → Zoom → Stretch, remembered for this channel (live) or for all movies and episodes. */
    fun cyclePictureMode(): PictureMode {
        val mode = _state.value.pictureMode.next()
        _state.update { it.copy(pictureMode = mode) }
        val channelId = if (_state.value.isLive) _state.value.channel?.id ?: route.streamId else null
        appScope.launch { runCatching { repo.setPictureMode(channelId, mode) } }
        JbosLog.i(TAG, "Picture: ${mode.label}")
        return mode
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    // A paused stream (film or live) keeps its connection to the provider open (the player only stops reading), and
    // the account may allow just one: after a long pause the stream is closed, keeping the place,
    // and opened again on play.
    private var longPauseJob: Job? = null
    private var closedForPause = false

    private fun closeAfterLongPause() {
        longPauseJob?.cancel()
        longPauseJob = viewModelScope.launch {
            delay(LONG_PAUSE_MS)
            val state = player.playbackState
            if (player.playWhenReady || state == Player.STATE_IDLE || state == Player.STATE_ENDED) return@launch
            JbosLog.i(TAG, "Paused for ${LONG_PAUSE_MS / 60_000} min: closing the stream to free the connection")
            closedForPause = true
            player.stop() // keeps the item and the position
        }
    }

    private fun reopenAfterLongPause() {
        longPauseJob?.cancel()
        if (!closedForPause) return
        closedForPause = false
        if (player.playbackState == Player.STATE_IDLE) {
            JbosLog.i(TAG, "Playing again after a long pause: opening the stream")
            // Live picks up at the live edge, as after any long break; films where they stopped.
            if (_state.value.isLive) player.seekToDefaultPosition()
            player.prepare()
        }
    }

    // ---------- Skipping and scanning (movies and episodes) ----------

    private fun durationOrNull(): Long? = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }

    private fun canScrub(): Boolean =
        !_state.value.isLive && _state.value.error == null && player.currentMediaItem != null && player.isCurrentMediaItemSeekable

    private fun publishScrub() {
        _state.update {
            it.copy(
                scrub = if (!scrubber.isActive) null
                else ScrubUi(scrubber.mode, scrubber.originMs, scrubber.targetMs, durationOrNull(), scrubber.speed),
            )
        }
    }

    /** Left (-1) / Right (+1). Steps grow with quick repeated presses; one seek after the last press. */
    fun skip(direction: Int, repeat: Boolean = false) {
        if (!canScrub()) return
        if (!scrubber.skip(direction, player.currentPosition, durationOrNull(), SystemClock.elapsedRealtime(), repeat)) return
        publishScrub()
        if (scrubber.mode == Scrubber.Mode.SKIP) {
            commitJob?.cancel()
            commitJob = viewModelScope.launch {
                delay(Scrubber.COMMIT_DELAY_MS)
                commitScrub(play = false)
            }
        }
    }

    /** Rewind (-1) / Fast-forward (+1): pauses and moves the marker at speed until OK or Back. */
    fun scan(direction: Int) {
        if (!canScrub()) return
        if (scrubber.mode != Scrubber.Mode.SCAN) {
            commitJob?.cancel()
            playAfterScanCancel = player.playWhenReady
            player.pause()
        }
        scrubber.scan(direction, player.currentPosition)
        publishScrub()
        if (scanJob?.isActive != true) {
            scanJob = viewModelScope.launch {
                while (true) {
                    delay(Scrubber.TICK_MS)
                    scrubber.tick(Scrubber.TICK_MS, durationOrNull())
                    publishScrub()
                }
            }
        }
    }

    val isScrubbing: Boolean get() = scrubber.isActive

    /** Jumps to the marker. After a scan (or with [play]) playback resumes. */
    fun commitScrub(play: Boolean) {
        if (!scrubber.isActive) return
        val wasScan = scrubber.mode == Scrubber.Mode.SCAN
        commitJob?.cancel()
        scanJob?.cancel()
        val from = scrubber.originMs
        val target = scrubber.finish()
        JbosLog.i(TAG, "${if (wasScan) "Scanned" else "Skipped"} from ${Format.clock(from)} to ${Format.clock(target)}")
        player.seekTo(target)
        if (route.kind == PlayerKind.EPISODE) {
            // A forward skip early on is probably the recap or the intro: offer to skip it next time.
            EpisodeMarkers.learnSkip(markers, from, target)?.takeIf { episodeTimes == null }?.let {
                if (it.recapEndMs != markers.recapEndMs) {
                    JbosLog.i(TAG, "Recap learned: ${Format.clock(it.recapStartMs ?: 0)} to ${Format.clock(it.recapEndMs ?: 0)}")
                }
                if (it.introEndMs != markers.introEndMs) {
                    JbosLog.i(TAG, "Intro learned: ${Format.clock(it.introStartMs ?: 0)} to ${Format.clock(it.introEndMs ?: 0)}")
                }
                saveMarkers(it)
            }
        }
        if (play || wasScan) player.play()
        publishScrub()
    }

    /** Back while scrubbing: stay where playback was. */
    fun cancelScrub() {
        if (!scrubber.isActive) return
        val wasScan = scrubber.mode == Scrubber.Mode.SCAN
        commitJob?.cancel()
        scanJob?.cancel()
        scrubber.cancel()
        if (wasScan && playAfterScanCancel) player.play()
        publishScrub()
    }

    private fun resetScrub() {
        commitJob?.cancel()
        scanJob?.cancel()
        if (scrubber.isActive) scrubber.cancel()
        _state.update { it.copy(scrub = null) }
    }

    fun seekBy(ms: Long) {
        if (_state.value.isLive || !player.isCurrentMediaItemSeekable) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0, duration))
    }

    /**
     * Plays [option]'s audio. Its language is remembered, so later movies, episodes and channels
     * start in the same language when they have it. Unlabelled tracks change nothing.
     */
    fun selectAudioTrack(option: TrackOption) {
        val language = option.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
        if (language != null && language != preferredAudioLanguage) {
            preferredAudioLanguage = language
            appScope.launch { runCatching { settings.setAudioLanguage(language) } }
            JbosLog.i(TAG, "Audio language remembered: $language")
        }
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    // ---------- Subtitles from OpenSubtitles ----------

    /** The stream playing (never logged: it holds the credentials), for the subtitle file hash. */
    private var currentUrl: String? = null
    private var subtitleSearchJob: Job? = null
    /** Whether this item has already looked for subtitles by itself. */
    private var autoSubtitlesTried = false

    /** What to look subtitles up as: the film, or the episode playing. Null for live TV and catch-up. */
    private fun subtitleTarget(): SubtitleTarget? = when (route.kind) {
        PlayerKind.MOVIE -> SubtitleTarget(episode = false, id = route.streamId, title = route.title.orEmpty())
        PlayerKind.EPISODE -> episode?.let { ep ->
            SubtitleTarget(
                episode = true, id = ep.id, title = seriesDetails?.series?.name ?: route.seriesName.orEmpty(),
                seriesId = route.seriesId, season = ep.season, episodeNumber = ep.number,
            )
        }
        else -> null
    }?.takeIf { it.title.isNotBlank() }

    /** The language Settings asks for online (English unless changed). */
    private val onlineLanguage: SubtitleLanguage get() = SubtitleLanguage.of(_state.value.subtitlePrefs.online)

    // Downloaded subtitles are drawn by the app (see [subtitleText]), not added to the stream:
    // turning them on, or moving their timing, then never reopens the stream.
    private var onlineCues: SubtitleCues? = null
    private var onlineFile: java.io.File? = null
    private var onlineTicker: Job? = null
    /** Whether this item's track list has arrived (then whether to show them can be decided). */
    private var tracksKnown = false
    /** Whether this item has decided by itself whether to show downloaded subtitles. */
    private var onlineDecided = false
    private val _subtitleText = MutableStateFlow<String?>(null)
    /** The downloaded subtitle line to show now, or null. */
    val subtitleText: StateFlow<String?> = _subtitleText.asStateFlow()

    private fun clearOnlineSubtitles() {
        onlineTicker?.cancel()
        onlineCues = null
        onlineFile = null
        tracksKnown = false
        onlineDecided = false
        _subtitleText.value = null
        _state.update { it.copy(online = null) }
    }

    /** Reads [file] (off the main thread); [url]: the item it is for, in case playback moved on. */
    private suspend fun loadOnlineSubtitles(file: java.io.File, url: String?, show: Boolean? = null) {
        val repo = subtitles ?: return
        val loaded = withContext(Dispatchers.IO) {
            runCatching { SubtitleCues.parseSrt(file.readText()) to repo.offsetOf(file) }.getOrNull()
        }
        if (currentUrl != url) return
        if (loaded == null || loaded.first.isEmpty) {
            JbosLog.w(TAG, "Downloaded subtitles couldn't be read")
            return
        }
        onlineCues = loaded.first
        onlineFile = file
        _state.update { it.copy(online = OnlineSubtitlesUi(onlineLanguage.label, on = false, offsetMs = loaded.second)) }
        if (show != null) showOnlineSubtitles(show) else maybeShowOnlineSubtitles()
    }

    /**
     * Once per item: with subtitles on and no track of the online language in the stream, shows
     * the downloaded ones.
     */
    private fun maybeShowOnlineSubtitles() {
        if (onlineDecided || onlineCues == null || !tracksKnown) return
        onlineDecided = true
        if (_state.value.subtitlePrefs.enabled && !streamHas(onlineLanguage)) showOnlineSubtitles(true)
    }

    /** Whether the stream has subtitles in [language] (unlabelled ones count as English). */
    private fun streamHas(language: SubtitleLanguage): Boolean = _state.value.subtitleTracks.any {
        language.matches(it.language) || (it.language == null && language == SubtitleLanguage.ENGLISH)
    }

    private fun showOnlineSubtitles(on: Boolean) {
        val cues = onlineCues ?: return
        onlineDecided = true
        onlineTicker?.cancel()
        _subtitleText.value = null
        _state.update { s -> s.copy(online = s.online?.copy(on = on)) }
        if (!on) return
        // The stream's own subtitles go off while these show.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        onlineTicker = viewModelScope.launch {
            while (true) {
                val offset = _state.value.online?.offsetMs ?: 0L
                _subtitleText.value = cues.textAt(player.currentPosition, offset)
                delay(SUBTITLE_TICK_MS)
            }
        }
    }

    /** Subtitles menu: shows the downloaded subtitles, and remembers subtitles as on in their language. */
    fun selectOnlineSubtitles() {
        if (onlineCues == null) return
        showOnlineSubtitles(true)
        JbosLog.i(TAG, "Subtitles on: downloaded ${onlineLanguage.code}")
        val language = onlineLanguage.base
        appScope.launch { settings.setSubtitles(true, language) }
    }

    /** Moves the downloaded subtitles [deltaMs] later (negative: earlier); 0 puts them back as they came. */
    fun moveSubtitles(deltaMs: Long) {
        val current = _state.value.online ?: return
        val offset = if (deltaMs == 0L) 0L else (current.offsetMs + deltaMs).coerceIn(-MAX_SUBTITLE_OFFSET_MS, MAX_SUBTITLE_OFFSET_MS)
        _state.update { it.copy(online = current.copy(offsetMs = offset)) }
        onlineCues?.let { _subtitleText.value = it.textAt(player.currentPosition, offset) }
        val file = onlineFile ?: return
        val repo = subtitles ?: return
        appScope.launch(Dispatchers.IO) { repo.setOffset(file, offset) }
    }

    /**
     * With subtitles on and none in the chosen language in the stream, looks for some online by
     * itself, once per item.
     */
    private fun maybeFindSubtitles(tracks: List<TrackOption>) {
        if (autoSubtitlesTried || !_state.value.canFindSubtitles || !_state.value.subtitlePrefs.enabled) return
        if (streamHas(onlineLanguage)) return
        autoSubtitlesTried = true
        JbosLog.i(TAG, "No ${onlineLanguage.code} subtitles in the stream: looking online")
        findSubtitles()
    }

    /** Looks for subtitles in the chosen language online and, when found, shows them. */
    fun findSubtitles() {
        val repo = subtitles ?: return
        val target = subtitleTarget() ?: return
        if (subtitleSearchJob?.isActive == true) return
        val url = currentUrl
        val language = onlineLanguage
        _state.update { it.copy(subtitleSearch = SubtitleSearch.SEARCHING) }
        subtitleSearchJob = viewModelScope.launch {
            val hash = url?.let { runCatching { dev.jbos.xtream.opensubtitles.MovieHash.fetch(hashClient, it) }.getOrNull() }
            when (val result = repo.fetch(target, hash, language.code)) {
                is SubtitleResult.Found -> {
                    if (currentUrl != url) return@launch // moved on to another item meanwhile
                    _state.update { it.copy(subtitleSearch = null, canFindSubtitles = false) }
                    loadOnlineSubtitles(result.file, url, show = true)
                    JbosLog.i(TAG, "Subtitles added at ${Format.clock(player.currentPosition)}")
                    appScope.launch { settings.setSubtitles(true, language.base) }
                }
                SubtitleResult.NotFound -> _state.update { it.copy(subtitleSearch = SubtitleSearch.NOT_FOUND) }
                SubtitleResult.QuotaUsed -> _state.update { it.copy(subtitleSearch = SubtitleSearch.QUOTA_USED) }
                SubtitleResult.Failed -> _state.update { it.copy(subtitleSearch = SubtitleSearch.FAILED) }
            }
        }
    }

    /**
     * Shows [option]'s subtitles, or none when null. The choice is remembered: later movies and
     * episodes start with subtitles in the same language (or off).
     */
    fun selectSubtitles(option: TrackOption?) {
        if (_state.value.online?.on == true) showOnlineSubtitles(false)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, option == null)
            if (option != null) {
                setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
                setPreferredTextLanguage(option.language)
                setSelectUndeterminedTextLanguage(true)
            }
        }.build()
        JbosLog.i(TAG, if (option == null) "Subtitles off" else "Subtitles on: ${option.language ?: "unlabelled"} track")
        appScope.launch { settings.setSubtitles(option != null, option?.language) }
    }

    fun setSubtitleSize(size: SubtitleSize) {
        appScope.launch { settings.setSubtitleSize(size) }
    }

    private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
        val options = mutableListOf<TrackOption>()
        tracks.groups.filter { it.type == type }.forEach { group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val language = group.getTrackFormat(i).language?.takeUnless { it == C.LANGUAGE_UNDETERMINED || it.isBlank() }
                val label = if (type == C.TRACK_TYPE_AUDIO) audioLabel(group, i, options.size + 1) else subtitleLabel(group, i, options.size + 1)
                options += TrackOption(group, i, label, group.isTrackSelected(i), language)
            }
        }
        return options
    }

    private fun languageName(f: MediaFormat): String? = f.language
        ?.takeUnless { it == C.LANGUAGE_UNDETERMINED || it.isBlank() }
        ?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }

    private fun subtitleLabel(group: Tracks.Group, index: Int, ordinal: Int): String {
        val f = group.getTrackFormat(index)
        val name = listOfNotNull(languageName(f), f.label?.takeIf { it != languageName(f) }).joinToString(" · ").ifBlank { "Subtitles $ordinal" }
        val notes = listOfNotNull(
            "Forced".takeIf { f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 },
            "SDH".takeIf { f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0 },
        )
        return (listOf(name) + notes).joinToString(" · ")
    }

    private var loggedSubtitles: String? = null

    /** Logs which subtitle tracks the stream has (languages only), once per item. */
    private fun logSubtitles(options: List<TrackOption>) {
        if (options.isEmpty()) return
        val summary = options.joinToString { (it.language ?: "unlabelled") + if (it.selected) " (on)" else "" }
        if (summary != loggedSubtitles) {
            loggedSubtitles = summary
            JbosLog.i(TAG, "Subtitle tracks: $summary")
        }
    }

    private fun audioLabel(group: Tracks.Group, index: Int, ordinal: Int): String {
        val f = group.getTrackFormat(index)
        val name = f.label ?: languageName(f) ?: "Track $ordinal"
        val channels = when (f.channelCount) {
            1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; MediaFormat.NO_VALUE -> null; else -> "${f.channelCount} ch"
        }
        val codec = StreamInfo.audioCodecName(f.sampleMimeType)?.takeIf { f.sampleMimeType in NAMED_AUDIO }
        return listOfNotNull(name, codec, channels).joinToString(" · ")
    }

    /** Logs the selected video track once per item, e.g. "Video 1920x1080 video/avc 25.0 fps". */
    private fun logVideoFormat(tracks: Tracks) {
        val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected } ?: return
        val f = (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let(group::getTrackFormat) ?: return
        val description = buildString {
            append("${f.width}x${f.height} ${f.sampleMimeType ?: "unknown codec"}")
            if (f.frameRate != MediaFormat.NO_VALUE.toFloat()) append(" ${f.frameRate} fps")
            if (f.bitrate != MediaFormat.NO_VALUE) append(" ${f.bitrate / 1000} kbps")
        }
        if (description != loggedVideoFormat) {
            loggedVideoFormat = description
            JbosLog.i(TAG, "Video $description")
        }
    }

    /** Closing at the end anyway: a sleep timer set for the end of it is done (only if it really ended). */
    private fun endSleepTimer() {
        if (_state.value.finished && sleepAtEnd) sleepTimer.cancel()
    }

    /** Played to the end with nothing after it: rather than sit on the last frame, the player closes. */
    private fun finished() {
        val duration = durationOrNull()
        if (duration != null && !nearlyDone(player.currentPosition, duration)) {
            JbosLog.w(TAG, "Ended at ${Format.clock(player.currentPosition)} of ${Format.clock(duration)}: staying")
            return
        }
        JbosLog.i(TAG, "Nothing more to play: closing")
        _state.update { it.copy(finished = true) }
    }

    override fun onCleared() {
        JbosLog.i(TAG, "Player closed")
        // "At the end of this one" means this player's: it doesn't carry on to what plays next.
        if (sleepAtEnd) sleepTimer.cancel()
        // viewModelScope is already cancelled here, so the last save runs in the app scope.
        saveResumePoint(appScope)
        if (traktOpen) tellTrakt(dev.jbos.xtream.trakt.ScrobbleAction.STOP)
        askToRate()
        player.removeListener(listener)
        player.removeAnalyticsListener(analytics)
        player.release()
    }

    internal companion object {
        const val TAG = "Player"

        /** Nearly done, for the rating question: the last 10 minutes, or past 90 %, whichever comes first. */
        fun nearlyDone(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && positionMs >= durationMs / 2 && (positionMs >= durationMs - 10 * 60_000L || positionMs >= durationMs * 0.9)
        const val SAVE_INTERVAL_MS = 15_000L
        /** Episodes in a row playing by themselves before "Still watching?" is asked. */
        const val AUTOPLAY_CHECK_AFTER = 3
        /** Live TV with no key pressed for this long asks "Still watching?"; checked this often. */
        const val LIVE_IDLE_MS = 4 * 3_600_000L
        const val LIVE_IDLE_CHECK_MS = 60_000L
        /** Paused this long, a stream is closed (see closeAfterLongPause). */
        const val LONG_PAUSE_MS = 10 * 60_000L
        const val ZAP_DEBOUNCE_MS = 350L
        /** How often downloaded subtitles check the position: well under a frame of reading time. */
        const val SUBTITLE_TICK_MS = 100L
        /** How far their timing can be moved, either way. */
        const val MAX_SUBTITLE_OFFSET_MS = 60_000L

        /**
         * Live TV starts once 1 s is buffered (ExoPlayer's default waits for 2.5 s) and resumes
         * after a stall at 2 s (default 5 s) (TODO 37). At most [LIVE_BUFFER_BYTES] buffered (see
         * [vodLoadControl]). Previews use it too, as their player can go on full screen.
         */
        fun liveLoadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000,
            )
            .setTargetBufferBytes(LIVE_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        /**
         * Films and episodes: the default time limits, but at most [VOD_BUFFER_BYTES] buffered.
         * ExoPlayer's default allows 50 s of video up to 131 MB, and on Android 7 (the Fire TV
         * Stick 4K) those bytes live in the same 192 MB Java heap as the whole UI.
         */
        fun vodLoadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
            .setTargetBufferBytes(VOD_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        /** 32 MB: still 15-30 s of 1080p or 4K, 50 s of SD. */
        const val VOD_BUFFER_BYTES = 32 * 1024 * 1024
        const val LIVE_BUFFER_BYTES = 24 * 1024 * 1024
        /** How often "Skip intro" and the "Next episode" pop-up follow playback. */
        const val MARKER_TICK_MS = 250L
        const val MIN_INTRO_MARK_MS = 5_000L
        /** Audio codecs named on the track buttons (others stay unnamed, as before). */
        val NAMED_AUDIO = setOf("audio/ac3", "audio/eac3", "audio/eac3-joc", "audio/mp4a-latm", "audio/mpeg", "audio/mpeg-L2", "audio/vnd.dts", "audio/vnd.dts.hd")
    }
}
