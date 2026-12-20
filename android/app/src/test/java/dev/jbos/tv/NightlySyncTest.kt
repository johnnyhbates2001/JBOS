package dev.jbos.tv

import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.jbos.tv.sync.NightlySync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NightlySyncTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val london = ZoneId.of("Europe/London")

    @Before fun setUp() { WorkManagerTestInitHelper.initializeTestWorkManager(context) }

    @Test fun nextRunIsTheComingFourAm() {
        assertEquals(Duration.ofHours(5), NightlySync.delayUntilNext(ZonedDateTime.of(2026, 12, 20, 23, 0, 0, 0, london)))
        assertEquals(Duration.ofMinutes(30), NightlySync.delayUntilNext(ZonedDateTime.of(2026, 12, 21, 3, 30, 0, 0, london)))
        // Exactly 4:00 or later: tomorrow's.
        assertEquals(Duration.ofHours(24), NightlySync.delayUntilNext(ZonedDateTime.of(2026, 12, 21, 4, 0, 0, 0, london)))
        assertEquals(Duration.ofHours(23), NightlySync.delayUntilNext(ZonedDateTime.of(2026, 12, 21, 5, 0, 0, 0, london)))
    }

    private fun work(): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(NightlySync.WORK_NAME).get()

    @Test fun schedulesOnceAndCancels() {
        NightlySync.apply(context, true)
        NightlySync.apply(context, true) // keeps the existing schedule
        val scheduled = work()
        assertEquals(1, scheduled.size)
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.single().state)
        assertTrue(scheduled.single().constraints.requiresDeviceIdle())

        NightlySync.apply(context, false)
        assertEquals(WorkInfo.State.CANCELLED, work().single().state)
    }
}
