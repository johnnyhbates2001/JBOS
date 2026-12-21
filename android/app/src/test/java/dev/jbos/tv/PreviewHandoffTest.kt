package dev.jbos.tv

import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import dev.jbos.tv.ui.player.PreviewHandoff
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.time.Duration

/** The guide's preview going full screen without reopening the stream (TODO 38). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PreviewHandoffTest {
    private fun newPlayer() = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()

    /** ExoPlayer has no public "released" flag: read its own. */
    private fun ExoPlayer.isReleased(): Boolean =
        javaClass.getDeclaredField("playerReleased").apply { isAccessible = true }.getBoolean(this)

    @Test fun theSameChannelGetsThePlayer() {
        val handoff = PreviewHandoff()
        val player = newPlayer()
        handoff.put(1001, player)
        assertSame(player, handoff.take(1001))
        assertNull("taken once only", handoff.take(1001))
        player.release()
    }

    @Test fun anotherChannelReleasesIt() {
        val handoff = PreviewHandoff()
        val player = newPlayer()
        handoff.put(1001, player)
        assertNull(handoff.take(1002))
        assertTrue(player.isReleased())
    }

    @Test fun nobodyTakingItReleasesIt() {
        val handoff = PreviewHandoff()
        val player = newPlayer()
        handoff.put(1001, player)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        assertNull(handoff.take(1001))
        assertTrue(player.isReleased())
    }
}
