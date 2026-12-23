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
import dev.jbos.data.repo.ReminderAlert
import dev.jbos.domain.rules.Fixture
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

    /** The reminders saved, read straight from the settings (repo.reminders() can start empty while the account loads). */
    private fun storedReminders(): List<String> = runBlocking { container.settingsStore.reminderLines(TEST_CREDS.accountId).first() }

    @Test fun reminder_isDueAroundItsStart_only() = runBlocking {
        val hit = weatherWatch()
        val start = hit.programme.startMs
        repo.setReminder(hit, true)
        assertEquals(listOf("1001:$start"), repo.reminders().first().map { it.key })
        assertTrue(repo.dueReminders(now = start - 10 * MIN).isEmpty())
        assertEquals("Weather Watch", repo.dueReminders(now = start - 30_000).single().main.title)
        assertEquals("Weather Watch", repo.dueReminders(now = start + 2 * MIN).single().main.title)
        assertTrue(repo.dueReminders(now = start + 10 * MIN).isEmpty())

        repo.setReminder(hit, false)
        assertTrue(storedReminders().isEmpty())
    }

    @Test fun followedKeywords_popUpToo_unlessTurnedOff_butTeamsOnlyForTheirMatches() = runBlocking {
        val start = weatherWatch().programme.startMs
        assertTrue(repo.dueReminders(now = start - 30_000).isEmpty())
        // A team followed in Sport is not a keyword: a title merely naming it never pops up.
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "football:weather watch", true)
        assertTrue(repo.dueReminders(now = start - 30_000).isEmpty())
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "football:weather watch", false)
        // A followed keyword does.
        repo.setFollowing("weather", true)
        assertEquals("Weather Watch", repo.dueReminders(now = start - 30_000).single().main.title)

        container.settingsStore.setRemindFollows(false)
        assertTrue(repo.dueReminders(now = start - 30_000).isEmpty())
        container.settingsStore.setRemindFollows(true)
        repo.setFollowing("weather", false)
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
        compose.awaitText("STARTS IN 1 MIN", 1_000, substring = true)
        compose.awaitText("News 2", 1_000)
        // Shown once: the reminder is used up.
        assertTrue(storedReminders().isEmpty())
        compose.onNode(hasText("Watch")).performSemanticsAction(SemanticsActions.OnClick)
        // The player opens on News 2 (the fake host can't play it).
        compose.awaitText("News 2", 10_000)
        assertTrue(compose.waitFor(5_000) { compose.onAllNodes(hasText("Not now")).fetchSemanticsNodes().isEmpty() })
    }

    @Test fun outOfSight_aReminderWaits_andPopsUpOnComingBack() {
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
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED) // another app, or the screensaver
        compose.waitFor(8_000) { false } // past the first check
        assertEquals("not used up out of sight", 1, storedReminders().size)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.awaitText("Late Kick-off", 15_000)
        assertTrue(compose.waitFor(5_000) { watchFocused() })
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
        assertTrue(compose.waitFor(3_000) { storedReminders().isEmpty() })
        runBlocking { repo.setFollowing("weather", false) }
    }

    @Test fun popUpCard_looks() {
        val now = System.currentTimeMillis()
        compose.setContent {
            JbosTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    ReminderPopup(
                        ReminderAlert(
                            Reminder(1, now - 25 * MIN, now + 105 * MIN, null, "Sport 1", "Made-up United v Example City", kickoffMs = now + 5 * MIN),
                            listOf(Reminder(2, now, now + 2 * 60 * MIN, null, "Sport 2 HD", "Made-up United v Example City")),
                        ),
                        onWatch = {}, onDismiss = {},
                    )
                }
            }
        }
        // Watch is focused, so OK watches. (Keys go to the activity, not the dialog, in tests.)
        assertTrue(compose.waitFor(3_000) { watchFocused() })
        compose.awaitText("KICK-OFF IN 5 MIN", substring = true)
        compose.awaitText("ALSO ON")
        compose.awaitText("Sport 2 HD")
        compose.awaitText("Not now")
    }

    @Test fun popUpOverSomethingPlaying_isABanner() {
        val now = System.currentTimeMillis()
        compose.setContent {
            JbosTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    ReminderPopup(
                        ReminderAlert(
                            Reminder(1, now - 25 * MIN, now + 105 * MIN, null, "Sport 1", "Made-up United v Example City", kickoffMs = now + 5 * MIN),
                            listOf(Reminder(2, now, now + 2 * 60 * MIN, null, "Sport 2 HD", "Made-up United v Example City")),
                        ),
                        onWatch = {}, onDismiss = {}, compact = true,
                    )
                }
            }
        }
        // Watch, focused; Back carries on watching. No card of buttons over the picture.
        assertTrue(compose.waitFor(3_000) { watchFocused() })
        compose.awaitText("KICK-OFF IN 5 MIN", substring = true)
        compose.awaitText("also on 1 more", substring = true)
        compose.awaitText("Back to carry on", substring = true)
        assertTrue(compose.onAllNodes(hasText("Not now")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun popUpSaysWhen() {
        val start = 1_000_000_000_000L
        val r = Reminder(1, start, start + 60 * MIN, null, "Sport 1", "A match")
        assertTrue(dev.jbos.tv.ui.nav.reminderWhen(r, start - 4 * MIN - 1).startsWith("STARTS IN 5 MIN"))
        assertTrue(dev.jbos.tv.ui.nav.reminderWhen(r, start - 30_000).startsWith("STARTS IN 1 MIN"))
        assertTrue(dev.jbos.tv.ui.nav.reminderWhen(r, start + 10_000).startsWith("STARTING NOW"))
        assertTrue(dev.jbos.tv.ui.nav.reminderWhen(r, start + 3 * MIN).startsWith("STARTED AT"))
        assertTrue(dev.jbos.tv.ui.nav.reminderWhen(r.copy(kickoffMs = start + 30 * MIN), start + 26 * MIN).startsWith("KICK-OFF IN 4 MIN"))
    }

    /** A made-up match on News 1 and News 2, coverage from [start1] and [start2], kick-off at [kickoff]. */
    private fun seedMatch(start1: Long, start2: Long, kickoff: Long, description: String?) = runBlocking {
        container.database.epgDao().insertAll(
            listOf(
                EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = "news1.uk", startEpochMs = start1, stopEpochMs = kickoff + 120 * MIN, title = "Live: Made-up United v Example City", description = description),
                EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = "news2.uk", startEpochMs = start2, stopEpochMs = kickoff + 110 * MIN, title = "Made-up Utd vs Example City", description = null),
            ),
        )
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "FOOTBALL:made-up united", true)
    }

    @Test fun sameMatchOnTwoChannels_isOneAlert_atKickoffFromTheGuidesWords() = runBlocking {
        val now = System.currentTimeMillis()
        val kickoff = now + 90 * MIN
        val clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(kickoff))
        seedMatch(start1 = now + 60 * MIN, start2 = now + 80 * MIN, kickoff = kickoff - kickoff % 60_000, description = "Made-up United host Example City. Kick-off $clock.")
        // Found by a followed keyword (with no fixtures, the followed team alone finds nothing).
        assertTrue(repo.dueReminders(now = kickoff - 4 * MIN).isEmpty())
        repo.setFollowing("example city", true)
        val k = kickoff - kickoff % 60_000
        // Not when the coverage starts on either channel…
        assertTrue(repo.dueReminders(now = now + 60 * MIN).isEmpty())
        assertTrue(repo.dueReminders(now = now + 80 * MIN).isEmpty())
        // …but five minutes before kick-off, once, on both channels.
        val alert = repo.dueReminders(now = k - 4 * MIN).single()
        assertEquals(k, alert.main.kickoffMs)
        assertEquals(setOf(1001L, 1002L), (listOf(alert.main) + alert.others).map { it.streamId }.toSet())
        repo.setFollowing("example city", false)
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "FOOTBALL:made-up united", false)
    }

    @Test fun fixturesFailingOnce_areTriedAgainAtTheNextCheck() = runBlocking {
        val now = System.currentTimeMillis()
        val kickoff = now + 75 * MIN
        var down = true
        repo.fixtures = { team ->
            if (down) error("no network")
            if (team == "FOOTBALL:made-up united") listOf(Fixture("Made-up United", "Example City", kickoff)) else emptyList()
        }
        seedMatch(start1 = now + 30 * MIN, start2 = now + 45 * MIN, kickoff = kickoff, description = null)
        assertTrue(repo.dueReminders(now = kickoff - 4 * MIN).isEmpty())
        down = false
        // Twenty seconds on, not five minutes: the match is found.
        assertEquals(kickoff, repo.dueReminders(now = kickoff - 4 * MIN + 20_000).single().main.kickoffMs)
        repo.fixtures = null
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "FOOTBALL:made-up united", false)
    }

    @Test fun kickoffFromFixtures_andAFavouriteChannelFirst() = runBlocking {
        val now = System.currentTimeMillis()
        val kickoff = now + 75 * MIN
        repo.fixtures = { team -> if (team == "FOOTBALL:made-up united") listOf(Fixture("Made-up United", "Example City", kickoff)) else emptyList() }
        seedMatch(start1 = now + 30 * MIN, start2 = now + 45 * MIN, kickoff = kickoff, description = null)
        container.libraryRepository.setFavorite(dev.jbos.domain.ContentType.LIVE, 1002L, true)
        // The guide never says when, but the fixtures list does.
        val hits = repo.comingUp(listOf("made-up"), now = now + 50 * MIN)
        assertTrue(hits.all { it.kickoffMs == kickoff })
        val alert = repo.dueReminders(now = kickoff - 3 * MIN).single()
        assertEquals(1002L, alert.main.streamId) // the favourite
        assertEquals(listOf(1001L), alert.others.map { it.streamId })
        // Only the fixture: not a programme that merely names the team.
        container.database.epgDao().insertAll(listOf(EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = "news1.uk", startEpochMs = kickoff + 130 * MIN, stopEpochMs = kickoff + 190 * MIN, title = "Made-up United: The Season So Far", description = null)))
        assertEquals(setOf("Live: Made-up United v Example City", "Made-up Utd vs Example City"), repo.comingUp(emptyList(), now = now, teams = true).map { it.programme.title }.toSet())
        repo.fixtures = null
        container.settingsStore.setSportTeam(TEST_CREDS.accountId, "FOOTBALL:made-up united", false)
    }

    @Test fun okTwiceQuickly_setsThenClears() {
        val hit = weatherWatch()
        val toasts = mutableListOf<String>()
        var reminders: dev.jbos.tv.ui.common.ProgrammeReminders? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                reminders = dev.jbos.tv.ui.common.rememberProgrammeReminders { toasts += it }
            }
        }
        compose.waitForIdle()
        // Both presses before the first is saved.
        compose.runOnUiThread {
            reminders!!.toggle(hit)
            reminders!!.toggle(hit)
        }
        assertTrue(toasts[0], toasts[0].startsWith("🔔 Reminder set"))
        assertTrue(toasts[1], toasts[1].startsWith("Reminder removed"))
        // Saved in press order: set (seen briefly, if at all), then cleared.
        compose.waitFor(2_000) { runBlocking { repo.reminders().first().isNotEmpty() } }
        check(compose.waitFor(3_000) { storedReminders().isEmpty() })
        // And the cards show it off throughout.
        check(compose.waitFor(3_000) { reminders!!.keys.isEmpty() }) { reminders!!.keys.toString() }
    }
}
