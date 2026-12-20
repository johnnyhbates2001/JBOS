package dev.jbos.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurTest {
    @Test fun uniformImageStaysUniform() {
        val px = IntArray(40 * 20) { 0xFF336699.toInt() }
        Blur.blur(px, 40, 20, 12)
        px.forEach { assertEquals(0xFF336699.toInt(), it) }
    }

    @Test fun brightPixelSpreadsAndCentreDims() {
        val w = 41; val h = 41
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        px[20 * w + 20] = 0xFFFFFFFF.toInt()
        Blur.blur(px, w, h, 6)
        val centre = px[20 * w + 20] and 0xFF
        val near = px[20 * w + 23] and 0xFF
        val far = px[0] and 0xFF
        assertTrue("centre dims: $centre", centre in 1..254)
        assertTrue("light spreads: $near", near > 0)
        assertTrue("falls off: centre=$centre near=$near", centre >= near)
        assertEquals(0, far)
        // Alpha untouched.
        px.forEach { assertEquals(0xFF, it ushr 24) }
    }
}
