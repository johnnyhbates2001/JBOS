package dev.jbos.tv

import dev.jbos.data.repo.Reminder
import dev.jbos.domain.EpgProgramme
import dev.jbos.tv.ui.common.ProgrammeReminders
import dev.jbos.tv.ui.guide.remindable
import dev.jbos.tv.ui.settings.reminderLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guide's bell, "Remind me" for the next programme, and the list of reminders in Settings. */
class ReminderListTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L
    private fun prog(start: Long, title: String) = EpgProgramme("c", start, start + hour, title, null)

    private val onNow = prog(now - hour / 2, "On now")
    private val next = prog(now + hour / 2, "Next")
    private val later = prog(now + hour + hour / 2, "Later")
    private val day = listOf(later, onNow, next)

    @Test
    fun remindMe_isForTheCursorWhenItsAhead_elseTheNextProgramme() {
        assertEquals("Later", remindable(later, day, now)?.title)
        assertEquals("Next", remindable(onNow, day, now)?.title)
        assertEquals("Next", remindable(null, day, now)?.title)
        assertNull(remindable(onNow, listOf(onNow), now))
        assertNull(remindable(null, null, now))
    }

    @Test
    fun bell_isOnlyOnThatChannelsRemindedProgrammes() {
        val reminders = ProgrammeReminders(setOf("12:100", "12:200", "123:300", "bad")) {}
        assertEquals(setOf(100L, 200L), reminders.startsOn(12))
        assertEquals(setOf(300L), reminders.startsOn(123))
        assertTrue(reminders.startsOn(7).isEmpty())
    }

    @Test
    fun settingsLine_saysWhenAndWhere() {
        val r = Reminder(1, now + hour, now + 2 * hour, null, "News 2", "The News")
        val line = reminderLine(r, now)
        assertTrue(line, line.endsWith("·  News 2"))
        assertTrue(line, line.contains("–"))
        val match = r.copy(kickoffMs = now + hour + 15 * 60_000)
        assertTrue(reminderLine(match, now).contains("kick-off"))
    }
}
