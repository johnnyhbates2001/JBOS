package dev.jbos.tv

import dev.jbos.domain.AccountStatus
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.home.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Plain logic behind the home page: subscription warnings and "time left". */
class HomeLogicTest {
    private val zone = ZoneOffset.UTC
    private val now = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, zone).toEpochSecond()
    private fun status(active: Boolean = true, expiresInDays: Long? = null, text: String? = "Active") =
        AccountStatus("me", text, active, expiresInDays?.let { now + it * 86_400 }, false, 1, 1, null)

    @Test fun accountWarning() {
        assertNull(HomeViewModel.accountWarning(status(), now, zone))
        assertNull(HomeViewModel.accountWarning(status(expiresInDays = 7), now, zone))
        assertEquals("Your subscription ends tomorrow.", HomeViewModel.accountWarning(status(expiresInDays = 1), now, zone))
        assertEquals("Your subscription ends today.", HomeViewModel.accountWarning(AccountStatus("me", "Active", true, now + 3600, false, 1, 1, null), now, zone))
        assertTrue(HomeViewModel.accountWarning(status(expiresInDays = 3), now, zone)!!.startsWith("Your subscription ends in 3 days, on "))
        assertEquals("Your subscription has expired. Check with your provider.", HomeViewModel.accountWarning(status(expiresInDays = 0), now, zone))
        assertEquals(
            "Your subscription isn't active (Banned). Check with your provider.",
            HomeViewModel.accountWarning(status(active = false, text = "Banned"), now, zone),
        )
    }

    @Test fun timeLeft() {
        val min = 60_000L
        assertEquals("47 min left", Format.timeLeft(30 * min, 77 * min))
        assertEquals("1 min left", Format.timeLeft(0, 60_000))
        assertEquals("Less than a minute left", Format.timeLeft(100 * min, 100 * min + 20_000))
        assertEquals("2 h left", Format.timeLeft(0, 120 * min))
        assertEquals("1 h 17 min left", Format.timeLeft(0, 77 * min))
        assertEquals("Less than a minute left", Format.timeLeft(200 * min, 100 * min))
    }
}
