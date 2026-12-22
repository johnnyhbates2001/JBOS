package dev.jbos.tv.ui.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.waitFor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A photo's fallback is composed only when there is no photo to wait for, and goes once the photo is up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PhotoOverTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun fallbacks() = compose.onAllNodesWithText("Fallback").fetchSemanticsNodes().size

    @Test fun fallbackGoes_onceThePhotoIsUp() {
        val file = File(compose.activity.cacheDir, "poster.png")
        file.outputStream().use { Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var url by mutableStateOf<String?>(file.absolutePath)
        compose.setContent {
            PhotoOver(url, Modifier.size(100.dp, 150.dp)) { Text("Fallback") }
        }
        compose.waitFor(5_000) { fallbacks() == 0 }
        assertEquals(0, fallbacks())
        url = null
        compose.waitForIdle()
        assertEquals(1, fallbacks())
    }

    @Test fun fallbackShows_whenThePhotoFails() {
        val missing = File(compose.activity.cacheDir, "missing.png").absolutePath
        compose.setContent {
            PhotoOver(missing, Modifier.size(100.dp, 150.dp)) { Text("Fallback") }
        }
        compose.waitFor(5_000) { fallbacks() == 1 }
        assertEquals(1, fallbacks())
    }
}
