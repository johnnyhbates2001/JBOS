package dev.jbos.tv.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import dev.jbos.domain.AccountStatus

data class PlayerError(val title: String, val message: String)

/**
 * Turns Media3's error codes into something readable. The player never crashes the app:
 * every error ends up here and is shown with Retry / Back.
 */
object PlaybackErrors {
    /** A live channel the provider kept closing, even after reconnecting. */
    val LIVE_ENDED = PlayerError(
        "The channel stopped",
        "The provider stopped sending this channel and it didn't come back. Retry, or pick another channel.",
    )

    /** The file arrived but couldn't be read from this point: a fault in the file, not the connection. */
    val UNREADABLE = PlayerError(
        "This video couldn't be read",
        "Part of this file is damaged or in a form the player can't read. Try starting it from the beginning, or another version.",
    )

    /**
     * Whether an "I/O" error is really a fault reading the file: the player reports a crash while
     * reading (a [RuntimeException] somewhere in the causes) as unspecified I/O. Reconnecting
     * reads the same bytes again, and it says nothing about the account's connections.
     */
    fun isReadingFault(error: Throwable): Boolean {
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth++ < 10) {
            if (cause is RuntimeException && cause !is PlaybackException) return true
            cause = cause.cause
        }
        return false
    }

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

    /**
     * Whether a final playback error could be the provider refusing because the account's
     * connection limit is reached. Providers differ: some answer 401/403, some the non-standard
     * 458 or 509, some just close the connection. When this is true the player checks the
     * account's connections (see [connectionLimit]).
     */
    fun mightBeConnectionLimit(errorCode: Int, httpCode: Int?): Boolean = when (errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> httpCode in LIMIT_HTTP_CODES
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        -> true
        else -> false
    }

    private val LIMIT_HTTP_CODES = setOf(401, 403, 429, 458, 509)

    /**
     * The "too many devices" message when the account's streams are all in use, else null. The
     * refused stream itself isn't counted by the provider, so "in use" means other devices.
     */
    fun connectionLimit(status: AccountStatus?): PlayerError? {
        val max = status?.maxConnections?.takeIf { it > 0 } ?: return null
        val active = status.activeConnections ?: return null
        if (active < max) return null
        return PlayerError(
            "Too many devices",
            "Your account is already streaming on another device ($active of $max). Stop it there, then press Retry.",
        )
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
