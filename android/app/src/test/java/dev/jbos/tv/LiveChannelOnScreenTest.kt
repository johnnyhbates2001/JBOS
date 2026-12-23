package dev.jbos.tv

import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.nav.liveChannelOnScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which live channel reminders treat as being watched: the one on screen, not the one the player opened on. */
class LiveChannelOnScreenTest {
    private val live = PlayerRoute(PlayerKind.LIVE, streamId = 11)

    @Test fun openedOn_untilZapped() {
        assertEquals(11L, liveChannelOnScreen(live, "player-a", zapped = null))
    }

    @Test fun afterZapping_theChannelZappedTo() {
        assertEquals(42L, liveChannelOnScreen(live, "player-a", zapped = "player-a" to 42L))
    }

    @Test fun aZapInAnEarlierPlayer_doesNotCarryOver() {
        assertEquals(11L, liveChannelOnScreen(live, "player-b", zapped = "player-a" to 42L))
    }

    @Test fun filmsAndEpisodes_noChannel() {
        assertNull(liveChannelOnScreen(PlayerRoute(PlayerKind.MOVIE, streamId = 7), "player-a", zapped = "player-a" to 42L))
    }
}
