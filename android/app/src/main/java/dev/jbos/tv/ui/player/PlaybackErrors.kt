package dev.jbos.tv.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource

data class PlayerError(val title: String, val message: String)

/**
 * Turns Media3's error codes into something readable. The player never crashes the app:
 * every error ends up here and is shown with Retry / Back.
 */
object PlaybackErrors {
    /** Shown instead of the provider's error while there is no internet connection. */
    val OFFLINE = PlayerError(
        "No internet connection",
        "Playback will start again by itself when the connection is back.",
    )

    @OptIn(UnstableApi::class)
    fun describe(e: PlaybackException, isLive: Boolean): PlayerError = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val code = (e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            when (code) {
                401, 403 -> PlayerError(
                    "Access denied (HTTP $code)",
                    "The provider refused this stream. Your subscription may have expired, or all your allowed connections are in use. Close other devices and retry.",
                )
                404 -> PlayerError(
                    "Stream not found (HTTP 404)",
                    if (isLive) "This channel is offline at the provider right now." else "The provider doesn't have this file any more.",
                )
                in 500..599 -> PlayerError("Provider error (HTTP $code)", "The provider's server had a problem. Try again in a moment.")
                else -> PlayerError("Stream error (HTTP ${code ?: "?"})", "The provider returned an unexpected response.")
            }
        }

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> PlayerError("Can't reach the stream", "Check the Fire TV's internet connection. The provider may also be overloaded.")

        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
            PlayerError("Insecure connection blocked", "This stream uses plain HTTP, which the device refused.")

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> PlayerError(
            "Unsupported stream format",
            if (isLive) "Try switching the live stream format (TS / HLS) in Settings." else "This file's format isn't supported by the player.",
        )

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        -> PlayerError(
            "This device can't play this video",
            "The video uses a codec or resolution (for example 4K HEVC) this Fire TV can't decode.",
        )

        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        -> PlayerError("Audio problem", "The audio output couldn't start. Try another audio track or retry.")

        else -> PlayerError("Playback error", "${e.errorCodeName}. ${e.message ?: ""}".trim())
    }
}

/**
 * IPTV streams often drop for a moment. Before showing an error, the player reconnects quietly
 * a few times, with growing pauses, for errors that can clear up by themselves.
 */
object ReconnectPolicy {
    /** Pauses before each attempt; their count is the number of attempts. */
    val DELAYS_MS = listOf(1_000L, 2_000L, 4_000L)
    /** After this long playing smoothly, a stream gets its attempts back. */
    const val STABLE_MS = 30_000L

    /**
     * Whether an error can clear up by itself. "Not found", "forbidden" and unsupported
     * formats won't, so they show at once. [httpCode] is set for bad HTTP statuses.
     */
    fun isRecoverable(errorCode: Int, httpCode: Int?, isLive: Boolean): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_TIMEOUT,
        PlaybackException.ERROR_CODE_UNSPECIFIED,
        -> true
        // Overloaded or briefly failing servers.
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpCode != null && (httpCode in 500..599 || httpCode == 429)
        // A live TS stream cut mid-packet looks malformed; a fresh connection usually fixes it.
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> isLive
        else -> false
    }

    /** The pause before attempt number [attempt] (0-based), or null when attempts are used up. */
    fun delayBefore(attempt: Int): Long? = DELAYS_MS.getOrNull(attempt)
}
