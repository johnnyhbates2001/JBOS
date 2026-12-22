package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.data.repo.Reminder
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.nav.ReminderPopup
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Reminders: set on a programme that hasn't started, they pop up as it starts; so do followed teams and keywords. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ReminderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private val repo get() = container.catalogRepository

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            container.settingsStore.setRemindFollows(true)
            val acc = TEST_CREDS.accountId
            container.settingsStore.updateReminderLines(acc) { emptyList() }
        }
    }
    @After fun tearDown() { compose.closeDatabase(container) }

    /** "Weather Watch" on News 1, which the test data puts 20 minutes from now. */
    private fun weatherWatch(): ProgrammeHit = runBlocking { repo.searchProgrammes("Weather Watch").first() }

    private fun watchFocused() = compose.onAllNodes(hasText("Watch") and androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().isNotEmpty()

    @Test fun reminder_isDueAroundItsStart_only() = runBlocking {
        val hit = weatherWatch()
        val start = hit.programme.startMs
        repo.setReminder(hit, true)
        assertEquals(listOf("1001:$start"), repo.reminders().first().map { it.key })
        assertTrue(repo.dueReminders(now = start - 10 * MIN).isEmpty())
        assertEquals("Weather Watch", repo.dueReminders(now = start - 30_000).single().title)
        assertEquals("Weather Watch", repo.dueReminders(now = start + 2 * MIN).single().title)
        assertTrue(repo.dueReminders(now = start + 10 * MIN).isEmpty())

        repo.setReminder(hit, false)
        assertTrue(repo.reminders().first().isEmpty())
    }

    @Test fun followedKeywordsAndTeams_popUpToo_unlessTurnedOff() = runBlocking {
        val start = weatherWatch().programme.startMs
        assertTrue(repo.dueReminders(now = start - 30_000).isEmpty())
        // A team followed in Sport, by its key: its name is looked for in the guide.
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "football:weather watch", true)
        assertEquals(listOf("weather watch"), repo.followedTeamNames().first())
        assertEquals("Weather Watch", repo.dueReminders(now = start - 30_000).single().title)

        container.settingsStore.setRemindFollows(false)
        assertTrue(repo.dueReminders(now = start - 30_000).isEmpty())
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "football:weather watch", false)
    }

    @Test fun reminderLines_roundTrip() {
        val r = Reminder(1001, 10_000, 20_000, "1", "News\t1", "A title\nwith a break")
        val back = Reminder.decode(r.encode())!!
        assertEquals(r.copy(channelName = "News 1", title = "A title with a break"), back)
        assertNull(Reminder.decode("not a reminder"))
    }

    @Test fun popUp_showsAndWatchTunes() {
        // A programme starting in 30 seconds, with a reminder set.
        val now = System.currentTimeMillis()
        runBlocking {
            container.database.epgDao().insertAll(
                listOf(EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = "news2.uk", startEpochMs = now + 30_000, stopEpochMs = now + 60 * MIN, title = "Late Kick-off", description = null)),
            )
            repo.setReminder(repo.searchProgrammes("Late Kick-off").first(), true)
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitText("Late Kick-off", 15_000)
        assertTrue(compose.waitFor(5_000) { watchFocused() })
        compose.awaitText("News 2  ·  ", 1_000, substring = true)
        // Shown once: the reminder is used up.
        assertTrue(runBlocking { repo.reminders().first() }.isEmpty())
        compose.onNode(hasText("Watch")).performSemanticsAction(SemanticsActions.OnClick)
        // The player opens on News 2 (the fake host can't play it).
        compose.awaitText("News 2", 10_000)
        assertTrue(compose.waitFor(5_000) { compose.onAllNodes(hasText("Not now")).fetchSemanticsNodes().isEmpty() })
    }

    @Test fun homeComingUp_okOnALaterProgramme_setsAReminder() {
        runBlocking { repo.setFollowing("weather", true) }
        compose.showSection(container, Section.HOME)
        compose.awaitText("Coming up for you", 10_000)
        compose.onNode(hasText("Weather Watch")).performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("🔔 Reminder set: Weather Watch", 3_000, substring = true)
        assertTrue(compose.waitFor(3_000) { runBlocking { repo.reminders().first() }.size == 1 })
        compose.awaitText("🔔 ", 3_000, substring = true) // the bell on the card
        compose.onNode(hasText("Weather Watch")).performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(compose.waitFor(3_000) { runBlocking { repo.reminders().first() }.isEmpty() })
        runBlocking { repo.setFollowing("weather", false) }
    }

    @Test fun popUpCard_looks() {
        val now = System.currentTimeMillis()
        compose.setContent {
            JbosTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    ReminderPopup(Reminder(1, now + 45_000, now + 45_000 + 105 * MIN, null, "Sport 1", "Made-up United v Example City"), onWatch = {}, onDismiss = {})
                }
            }
        }
        // Watch is focused, so OK watches. (Keys go to the activity, not the dialog, in tests.)
        assertTrue(compose.waitFor(3_000) { watchFocused() })
        compose.awaitText("STARTING AT", substring = true)
        compose.awaitText("Not now")
    }
}