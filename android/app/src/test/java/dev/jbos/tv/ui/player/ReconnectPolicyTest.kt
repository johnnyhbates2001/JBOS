package dev.jbos.tv.ui.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconnectPolicyTest {
    @Test fun networkDropsAreRetried() {
        assertTrue(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null, isLive = true))
        assertTrue(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null, isLive = false))
        assertTrue(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null, isLive = false))
        assertTrue(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 503, isLive = true))
    }

    @Test fun permanentErrorsShowAtOnce() {
        assertFalse(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404, isLive = true))
        assertFalse(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403, isLive = true))
        assertFalse(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, null, isLive = true))
        // A malformed container is a glitch on live TS, but a broken file for a movie.
        assertTrue(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, null, isLive = true))
        assertFalse(ReconnectPolicy.isRecoverable(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, null, isLive = false))
    }

    @Test fun growingPausesThenGiveUp() {
        assertEquals(1_000L, ReconnectPolicy.delayBefore(0))
        assertEquals(2_000L, ReconnectPolicy.delayBefore(1))
        assertEquals(4_000L, ReconnectPolicy.delayBefore(2))
        assertNull(ReconnectPolicy.delayBefore(3))
    }
}
