package dev.jbos.tv.ui.player

import androidx.media3.common.PlaybackException
import dev.jbos.domain.AccountStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLimitTest {
    private fun status(active: Int?, max: Int?) = AccountStatus("me", "Active", true, null, false, active, max, null)

    @Test fun refusalsThatCanMeanTheLimitTriggerACheck() {
        for (code in listOf(401, 403, 429, 458, 509)) {
            assertTrue("HTTP $code", PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, code))
        }
        assertTrue(PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null))
        assertTrue(PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, null))
    }

    @Test fun otherErrorsDont() {
        assertFalse(PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404))
        assertFalse(PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 500))
        assertFalse(PlaybackErrors.mightBeConnectionLimit(PlaybackException.ERROR_CODE_DECODING_FAILED, null))
    }

    @Test fun aFullAccountGetsTheClearMessage() {
        val error = PlaybackErrors.connectionLimit(status(1, 1))!!
        assertEquals("Too many devices", error.title)
        assertEquals("Your account is already streaming on another device (1 of 1). Stop it there, then press Retry.", error.message)
        assertEquals("Your account is already streaming on another device (3 of 2). Stop it there, then press Retry.", PlaybackErrors.connectionLimit(status(3, 2))!!.message)
    }

    @Test fun roomLeftOrUnknownKeepsTheOriginalError() {
        assertNull(PlaybackErrors.connectionLimit(status(1, 2)))
        assertNull(PlaybackErrors.connectionLimit(status(null, 1)))
        assertNull(PlaybackErrors.connectionLimit(status(1, null)))
        assertNull(PlaybackErrors.connectionLimit(status(0, 0))) // some panels send 0 for "unlimited"
        assertNull(PlaybackErrors.connectionLimit(null))
    }
}
