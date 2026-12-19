package dev.jbos.tv.ui.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format as MediaFormat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.domain.Channel
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale

data class AudioTrackOption(
    val group: Tracks.Group,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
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
    val error: PlayerError? = null,
    val audioTracks: List<AudioTrackOption> = emptyList(),
)

/**
 * Owns the ExoPlayer instance. It lives in the ViewModel so it survives recomposition and is
 * released exactly once, in [onCleared], when the player screen leaves the back stack.
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    context: Context,
    private val route: PlayerRoute,
    private val repo: CatalogRepository,
    httpClient: OkHttpClient,
) : ViewModel() {

    private val _state = MutableStateFlow(
        PlayerUiState(title = route.title.orEmpty(), isLive = route.kind == PlayerKind.LIVE),
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            // OkHttp follows http<->https redirects, which IPTV load balancers commonly use.
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(httpClient).setUserAgent(AppContainer.USER_AGENT),
            ),
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            /* handleAudioFocus = */ true,
        )
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private var zapList: List<Channel> = emptyList()
    private var zapIndex = -1
    private var tuneJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlayerError(error: PlaybackException) {
            // A live stream that fell behind its window just needs to jump back to the live edge.
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            _state.update { it.copy(error = PlaybackErrors.describe(error, it.isLive), isBuffering = false) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            _state.update { it.copy(audioTracks = audioOptions(tracks)) }
        }
    }

    init {
        player.addListener(listener)
        player.playWhenReady = true
        viewModelScope.launch { start() }
    }

    private suspend fun start() {
        try {
            when (route.kind) {
                PlayerKind.LIVE -> {
                    val current = repo.channel(route.streamId)
                    val categoryId = route.categoryId ?: current?.categoryId
                    zapList = categoryId?.let { repo.channelsInCategory(it) }.orEmpty()
                    zapIndex = zapList.indexOfFirst { it.id == route.streamId }
                    if (zapIndex < 0 && current != null) {
                        zapList = listOf(current)
                        zapIndex = 0
                    }
                    val channel = zapList.getOrNull(zapIndex)
                    showChannel(channel)
                    tune(channel?.id ?: route.streamId, channel?.name ?: route.title.orEmpty())
                }
                PlayerKind.MOVIE -> {
                    val url = repo.movieStreamUrl(route.streamId, route.containerExtension)
                    setMedia(url, route.title.orEmpty())
                }
            }
        } catch (e: Exception) {
            _state.update { it.copy(error = PlayerError("Can't start playback", Format.error(e)), isBuffering = false) }
        }
    }

    // ---------- Live TV ----------

    /** +1 = channel up (next in list), -1 = channel down. Wraps around the category. */
    fun zap(delta: Int) {
        if (zapList.size < 2) return
        zapIndex = Math.floorMod(zapIndex + delta, zapList.size)
        val channel = zapList[zapIndex]
        showChannel(channel)
        // Debounce: pressing Up five times quickly tunes once, to the final channel.
        tuneJob?.cancel()
        tuneJob = viewModelScope.launch {
            delay(350)
            tune(channel.id, channel.name)
        }
    }

    private fun showChannel(channel: Channel?) {
        _state.update {
            it.copy(
                channel = channel,
                title = channel?.name ?: it.title,
                channelPosition = if (zapList.size > 1) "${zapIndex + 1} / ${zapList.size}" else null,
                channelChangeCount = it.channelChangeCount + 1,
                error = null,
            )
        }
    }

    private suspend fun tune(streamId: Long, title: String) {
        try {
            setMedia(repo.liveStreamUrl(streamId), title)
        } catch (e: Exception) {
            _state.update { it.copy(error = PlayerError("Can't start playback", Format.error(e)), isBuffering = false) }
        }
    }

    // ---------- Common ----------

    private fun setMedia(url: String, title: String) {
        _state.update { it.copy(error = null, isBuffering = true, audioTracks = emptyList()) }
        // Clear any manual audio choice from the previous item.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .build()
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                .build(),
        )
        player.prepare()
        player.play()
    }

    fun retry() {
        _state.update { it.copy(error = null, isBuffering = true) }
        if (player.currentMediaItem == null) {
            viewModelScope.launch { start() }
        } else {
            if (_state.value.isLive) player.seekToDefaultPosition()
            player.prepare()
            player.play()
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekBy(ms: Long) {
        if (_state.value.isLive || !player.isCurrentMediaItemSeekable) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0, duration))
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    private fun audioOptions(tracks: Tracks): List<AudioTrackOption> {
        val options = mutableListOf<AudioTrackOption>()
        tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                options += AudioTrackOption(group, i, audioLabel(group, i, options.size + 1), group.isTrackSelected(i))
            }
        }
        return options
    }

    private fun audioLabel(group: Tracks.Group, index: Int, ordinal: Int): String {
        val f = group.getTrackFormat(index)
        val language = f.language
            ?.takeUnless { it == C.LANGUAGE_UNDETERMINED || it.isBlank() }
            ?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
        val name = f.label ?: language ?: "Track $ordinal"
        val channels = when (f.channelCount) {
            1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; MediaFormat.NO_VALUE -> null; else -> "${f.channelCount} ch"
        }
        val codec = when (f.sampleMimeType) {
            "audio/ac3" -> "Dolby Digital"
            "audio/eac3", "audio/eac3-joc" -> "Dolby Digital+"
            "audio/mp4a-latm" -> "AAC"
            "audio/mpeg", "audio/mpeg-L2" -> "MPEG"
            "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
            else -> null
        }
        return listOfNotNull(name, codec, channels).joinToString(" · ")
    }

    override fun onCleared() {
        player.removeListener(listener)
        player.release()
    }
}
