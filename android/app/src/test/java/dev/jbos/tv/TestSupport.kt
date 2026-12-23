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
import androidx.compose.ui.test.performSemanticsAction
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.jbos.data.db.CategoryEntity
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.db.SeriesEntity
import dev.jbos.data.db.LiveStreamEntity
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.data.store.StringCipher
import dev.jbos.tv.di.AppContainer
import dev.jbos.xtream.XtreamCredentials
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Plain-text "cipher": Robolectric has no Android Keystore. Test-only. */
object PlainCipher : StringCipher {
    override fun encrypt(plain: String) = plain
    override fun decrypt(encoded: String) = encoded
}

val TEST_CREDS = XtreamCredentials.create("http://jbos-test.invalid", "demo", "demo")

/**
 * Ends a test: destroys the activity first, so its view models stop watching the database,
 * then closes the database. Closing it under a live screen lets a watching query run after the
 * close, and its error lands in the next test.
 */
fun AndroidComposeTestRule<androidx.test.ext.junit.rules.ActivityScenarioRule<ComponentActivity>, ComponentActivity>.closeDatabase(container: AppContainer) {
    activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
    container.database.close()
}

/** A container with fake credentials and a small seeded catalog (all fake data). */
fun seededContainer(): AppContainer = runBlocking {
    val container = AppContainer(RuntimeEnvironment.getApplication(), PlainCipher, ownSettingsFile = true)
    dev.jbos.tv.ui.theme.JbosMotion.ambient = false // no banner rotation or slow zoom: the clock settles
    container.episodeLookup = { _, _ -> null } // never TVmaze from tests
    container.skipTimesLookup = null // nor IntroDB
    container.fixturesLookup = null // nor TheSportsDB
    container.openSubtitlesClient = null // nor OpenSubtitles
    container.movieGenreLookup = null // nor TMDB
    container.titleExtrasLookup = null // no TMDB cast, logos or recommendations either
    // Most tests are about the provider's categories; GenreCategoriesTest switches genres on.
    container.settingsStore.setProviderCategories(TEST_CREDS.accountId, true)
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
            CategoryEntity(acc, "SERIES", "20", "Drama", null, 0, 1),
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
    db.seriesDao().upsertAll(
        (1..3).map { i -> SeriesEntity(acc, 7000L + i, "Drama Series $i", "drama series $i", null, "20", 7.0, null, 2020 + i, null, null, i, 1) },
    )
    // A small guide for News 1 and News 2, around the current time.
    val now = System.currentTimeMillis()
    db.epgDao().insertAll(
        listOf(
            EpgProgrammeEntity(accountId = acc, channelId = "news1.uk", startEpochMs = now - MIN * 10, stopEpochMs = now + MIN * 20, title = "Morning Bulletin", description = "The headlines."),
            EpgProgrammeEntity(accountId = acc, channelId = "news1.uk", startEpochMs = now + MIN * 20, stopEpochMs = now + MIN * 50, title = "Weather Watch", description = null),
            EpgProgrammeEntity(accountId = acc, channelId = "news2.uk", startEpochMs = now - MIN * 30, stopEpochMs = now + MIN * 60, title = "Business Hour", description = null),
        ),
    )
    // Marks the guide as freshly downloaded, so Home doesn't try to fetch it from the fake server.
    container.settingsStore.setEpgImportedAt(acc, now)
    // DataStore outlives the test database: forget the last channel an earlier test played.
    container.settingsStore.setLastChannel(acc, null, 0)
    container.settingsStore.removeRecentChannel(acc, null)
    container.settingsStore.updateHomeLayout(acc) { dev.jbos.domain.rules.HomeLayout.DEFAULT }
    container.settingsStore.setFollows(acc, emptyList())
    // Nothing trending, and the default sort, whatever an earlier test set.
    listOf(dev.jbos.domain.ContentType.MOVIE, dev.jbos.domain.ContentType.SERIES).forEach { type ->
        container.settingsStore.setTrending(type, emptyList(), 0L)
        container.settingsStore.setSortOrder(acc, type, dev.jbos.domain.rules.SortOrder.POPULAR)
    }
    // No teams followed in Sport (TODO 50).
    for (team in container.settingsStore.sportTeams(acc).first()) container.settingsStore.setSportTeam(acc, team, false)
    // No Trakt recommendations worked out, for anyone (TODO 26).
    for (lib in listOf(acc, "$acc#p1", "$acc#p2", "$acc#p3")) container.settingsStore.clearForYou(lib)
    // Only the household profile, in use (TODO 10).
    container.settingsStore.updateProfiles(acc) { listOf(dev.jbos.domain.rules.Profile.HOUSEHOLD) }
    container.settingsStore.setActiveProfile(acc, dev.jbos.domain.rules.Profile.HOUSEHOLD_ID)
    // Hidden categories are kept in DataStore too: show every seeded one again.
    listOf("LIVE" to "1", "LIVE" to "2", "LIVE" to "3", "MOVIE" to "10", "MOVIE" to "11", "SERIES" to "20").forEach { (type, id) ->
        container.catalogRepository.setCategoryHidden(dev.jbos.domain.ContentType.valueOf(type), id, false)
    }
    container
}

const val MIN = 60_000L

private fun live(acc: String, id: Long, num: Int, name: String, cat: String, idx: Int) =
    LiveStreamEntity(acc, id, num, name, name.lowercase(), null, cat, if (id in 1001L..1002L) "news${id - 1000}.uk" else null, null, false, idx, 1)

/** Text of the currently focused node (merged semantics), for readable assertions. */
/**
 * The focused node's texts. With a dialog open, the screen behind keeps its own focused node too:
 * the texts of each are returned.
 */
fun ComposeTestRule.focusedTexts(): List<String> =
    onAllNodes(isFocused()).fetchSemanticsNodes().flatMap { n -> n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() }

/**
 * Presses a remote button: a real Android KeyEvent (down + up) from a D-pad source, dispatched
 * through the Activity exactly like a Fire TV remote's input. Back therefore also reaches the
 * OnBackPressedDispatcher.
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.press(keyCode: Int, times: Int = 1, settleMs: Long = 150) {
    repeat(times) {
        runOnUiThread {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                activity.dispatchKeyEvent(
                    KeyEvent(now, now, action, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD),
                )
            }
        }
        if (settleMs > 0) waitFor(settleMs) { false } // let focus moves, scrolling and short delays settle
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


/**
 * Shows the app shell (side rail and sections) opened at [section], with focus going into its
 * content once it has loaded, as when you pick a section and press Right. Live channels are
 * passed to [onPlayChannel] with the category to zap through.
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.showSection(
    container: AppContainer,
    section: dev.jbos.tv.ui.shell.Section,
    onPlayChannel: (channelId: Long, categoryId: String?) -> Unit = { _, _ -> },
    onPlay: (dev.jbos.tv.ui.nav.PlayerRoute) -> Unit = {},
    onOpenMovie: (dev.jbos.domain.Movie) -> Unit = {},
    onOpenSeries: (Long) -> Unit = {},
) {
    setContent {
        androidx.compose.runtime.CompositionLocalProvider(dev.jbos.tv.ui.common.LocalAppContainer provides container) {
            dev.jbos.tv.ui.theme.JbosTheme {
                dev.jbos.tv.ui.shell.AppShell(
                    onPlay = { route ->
                        if (route.kind == dev.jbos.tv.ui.nav.PlayerKind.LIVE) onPlayChannel(route.streamId, route.categoryId)
                        onPlay(route)
                    },
                    onOpenMovie = onOpenMovie,
                    onOpenSeries = onOpenSeries,
                    onChangeAccount = {},
                    onResync = {},
                    onManageCategories = {},
                    onSignedOut = {},
                    initialSection = section,
                )
            }
        }
    }
}

/** Presses a button in a menu dialog once it shows (key presses go to the screen behind a dialog). */
fun ComposeTestRule.clickInMenu(text: String, timeoutMs: Long = 5_000) {
    awaitText(text, timeoutMs)
    onNode(hasText(text)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
}
