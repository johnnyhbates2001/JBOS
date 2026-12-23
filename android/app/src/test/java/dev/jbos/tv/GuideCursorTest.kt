package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.guide.GuideViewModel
import dev.jbos.tv.ui.guide.GuideViewModel.Companion.MAX_AHEAD_MS
import dev.jbos.tv.ui.guide.GuideViewModel.Companion.WINDOW_MS
import dev.jbos.tv.ui.guide.GuideViewModel.Companion.floorToSlot
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The guide's time cursor and window stay together, whatever order the keys come in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideCursorTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private lateinit var vm: GuideViewModel

    @Before fun setUp() {
        container = seededContainer()
        vm = GuideViewModel(container.catalogRepository, container.epgRepository, container.libraryRepository)
    }
    @After fun tearDown() {
        vm.viewModelScope.cancel() // its flows, before the database closes
        compose.closeDatabase(container)
    }

    private fun assertCursorOnScreen(archiveFromMs: Long?) {
        val start = vm.windowStartMs.value
        val at = vm.cursorMs(archiveFromMs)
        assertTrue("cursor ${at - start} ms from the window's start", at >= start && at < start + WINDOW_MS)
    }

    @Test fun fastForward_neverGoesBack_evenAfterRightToTheEnd() {
        val now = System.currentTimeMillis()
        // Right through empty rows (half an hour a press) to the end of the guide.
        repeat(((MAX_AHEAD_MS / GuideViewModel.SLOT_MS) + 4).toInt()) { vm.moveRight(null) }
        val before = vm.windowStartMs.value
        assertTrue(before > floorToSlot(now) + MAX_AHEAD_MS - WINDOW_MS) // past where paging stops
        vm.pageAhead()
        assertTrue("window went back", vm.windowStartMs.value >= before)
        assertCursorOnScreen(null)
    }

    @Test fun fastForward_inACatchupArchive_keepsTheCursorOnScreen() {
        val archive = System.currentTimeMillis() - 7 * DAY
        repeat(12) { vm.pageBack(archive) } // a day back
        vm.pageAhead(archive)
        assertTrue(vm.windowStartMs.value < System.currentTimeMillis() - 20 * HOUR)
        assertCursorOnScreen(archive)
    }

    @Test fun aRowWithAShorterArchive_bringsTheGuideForwardToIt() {
        val long = System.currentTimeMillis() - 7 * DAY
        val short = System.currentTimeMillis() - 1 * DAY
        repeat(30) { vm.pageBack(long) } // 2.5 days back
        vm.onRowFocused(short)
        assertEquals(floorToSlot(short), vm.windowStartMs.value)
        assertCursorOnScreen(short)
    }

    @Test fun aBigCategory_getsGuideDataForEveryChannel() = runBlocking {
        val now = System.currentTimeMillis()
        val ids = (1..1_200).map { "big$it.uk" }
        container.database.epgDao().insertAll(ids.map {
            EpgProgrammeEntity(accountId = TEST_CREDS.accountId, channelId = it, startEpochMs = now - HOUR, stopEpochMs = now + HOUR, title = "On $it", description = null)
        })
        val page = container.epgRepository.programmes(ids, now, now + WINDOW_MS).first { it.isNotEmpty() }
        assertEquals(1_200, page.size)
        assertEquals(1_200, container.epgRepository.nowNext(ids).first { it.isNotEmpty() }.size)
    }

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DAY = 24 * HOUR
    }
}
