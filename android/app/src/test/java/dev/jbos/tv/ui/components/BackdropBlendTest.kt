package dev.jbos.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An interrupted backdrop crossfade starts again from the frame on screen: the two images blended. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class BackdropBlendTest {
    private fun solid(color: Int) = Bitmap.createBitmap(24, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.asImageBitmap()

    @Test fun blend_isTheCrossfadeFrame() {
        val black = solid(android.graphics.Color.BLACK)
        val white = solid(android.graphics.Color.WHITE)
        val px = blend(black, white, 0.25f).asAndroidBitmap().getPixel(12, 6)
        assertEquals(64.0, android.graphics.Color.red(px).toDouble(), 2.0)
        assertEquals(255, android.graphics.Color.alpha(px))
        // The inputs are untouched: they may still be on screen.
        assertEquals(android.graphics.Color.BLACK, black.asAndroidBitmap().getPixel(12, 6))
    }
}
