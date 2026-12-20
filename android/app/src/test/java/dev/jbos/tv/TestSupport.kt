package dev.jbos.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.test.hasText
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.jbos.data.db.CategoryEntity
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.db.LiveStreamEntity
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.data.store.StringCipher
import dev.jbos.tv.di.AppContainer
import dev.jbos.xtream.XtreamCredentials
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Plain-text "cipher": Robolectric has no Android Keystore. Test-only. */
object PlainCipher : StringCipher {
    override fun encrypt(plain: String) = plain
    override fun decrypt(encoded: String) = encoded
}

val TEST_CREDS = XtreamCredentials.create("http://jbos-test.invalid", "demo", "demo")

/** A container with fake credentials and a small seeded catalog (all fake data). */
fun seededContainer(): AppContainer = runBlocking {
    val container = AppContainer(RuntimeEnvironment.getApplication(), PlainCipher)
    container.credentialStore.save(TEST_CREDS)
    val acc = TEST_CREDS.accountId
    val db = container.database
    db.categoryDao().upsertAll(
        listOf(
            CategoryEntity(acc, "LIVE", "1", "UK | News", null, 0, 1),
            CategoryEntity(acc, "LIVE", "2", "UK | Sport", null, 1, 1),
            CategoryEntity(acc, "LIVE", "3", "Kids", null, 2, 1),
            CategoryEntity(acc, "MOVIE", "10", "Action", null, 0, 1),
            CategoryEntity(acc, "MOVIE", "11", "Comedy", null, 1, 1),
        ),
    )
    db.liveStreamDao().upsertAll(
        (1..12).map { i -> live(acc, 1000L + i, i, "News $i", "1", i) } +
            (1..5).map { i -> live(acc, 2000L + i, 100 + i, "Sport $i", "2", 100 + i) },
    )
    db.vodStreamDao().upsertAll(
        (1..12).map { i ->
            VodStreamEntity(acc, 5000L + i, "Action Movie $i (20${10 + i})", "action movie $i", null, "10", 6.5, 1_700_000_000L + i, 2010 + i, "mp4", i, 1)
        },
    )
    // A little guide data for the first channels (the fake server can't serve any).
    val now = System.currentTimeMillis()
    val half = 30 * 60_000L
    val slot = now - Math.floorMod(now, half)
    db.epgDao().insertAll(
        (1001L..1004L).flatMap { id ->
            val shift = (id - 1001) * 10 * 60_000L
            listOf(
                EpgProgrammeEntity(accountId = acc, channelId = "s:$id", startEpochMs = slot - half + shift, stopEpochMs = slot + half + shift, title = "Morning Report ${id - 1000}", description = "Headlines, business and sport."),
                EpgProgrammeEntity(accountId = acc, channelId = "s:$id", startEpochMs = slot + half + shift, stopEpochMs = slot + 3 * half + shift, title = "Panel Discussion", description = null),
                EpgProgrammeEntity(accountId = acc, channelId = "s:$id", startEpochMs = slot + 3 * half + shift, stopEpochMs = slot + 5 * half + shift, title = "World Tonight", description = null),
            )
        },
    )
    container
}

private fun live(acc: String, id: Long, num: Int, name: String, cat: String, idx: Int) =
    LiveStreamEntity(acc, id, num, name, name.lowercase(), null, cat, null, null, false, idx, 1)

/** Text of the currently focused node (merged semantics), for readable assertions. */
fun ComposeTestRule.focusedTexts(): List<String> =
    onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

/**
 * Presses a remote button: a real Android KeyEvent (down + up) from a D-pad source, dispatched
 * through the Activity exactly like a Fire TV remote's input. Back therefore also reaches the
 * OnBackPressedDispatcher.
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.press(keyCode: Int, times: Int = 1) {
    repeat(times) {
        runOnUiThread {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                activity.dispatchKeyEvent(
                    KeyEvent(now, now, action, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD),
                )
            }
        }
        waitFor(150) { false } // let focus moves, scrolling and short delays settle
    }
}

/**
 * Robolectric's main-thread clock only moves when told to, so coroutine delays (debounce, banners)
 * would never fire. This advances it in small steps while polling [condition].
 */
fun ComposeTestRule.waitFor(timeoutMs: Long = 5_000, condition: () -> Boolean): Boolean {
    val step = 50L
    var waited = 0L
    while (waited <= timeoutMs) {
        waitForIdle()
        if (runCatching(condition).getOrDefault(false)) return true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
        mainClock.advanceTimeBy(step)
        Thread.sleep(5) // let real background threads (Room, OkHttp) make progress
        waited += step
    }
    return false
}

fun ComposeTestRule.awaitText(text: String, timeoutMs: Long = 5_000, substring: Boolean = false) {
    if (!waitFor(timeoutMs) { onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }) {
        (this as? AndroidComposeTestRule<*, out ComponentActivity>)?.screenshot("FAILED_waiting_for_text")
        throw AssertionError("Text \"$text\" never appeared")
    }
}

/** Waits until the focused node has [text]. */
fun ComposeTestRule.awaitFocusOn(text: String, timeoutMs: Long = 5_000) {
    if (!waitFor(timeoutMs) { text in focusedTexts() }) {
        val actual = runCatching { focusedTexts() }.getOrElse { listOf("<no focused node: ${it.message}>") }
        runCatching {
            (this as? AndroidComposeTestRule<*, out ComponentActivity>)?.screenshot("FAILED_focus_${text.filter { it.isLetterOrDigit() }}")
        }
        throw AssertionError("Expected focus on \"$text\" but focus is on $actual")
    }
}

/**
 * Saves a PNG of the activity window to app/build/screenshots. (Compose's captureToImage waits for
 * a frame callback Robolectric never delivers, so we draw the window into a bitmap ourselves.)
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.screenshot(name: String) {
    waitForIdle()
    val dir = File(System.getProperty("user.dir"), "build/screenshots").apply { mkdirs() }
    lateinit var bitmap: Bitmap
    runOnUiThread {
        val view = activity.window.decorView
        bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
    }
    File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

