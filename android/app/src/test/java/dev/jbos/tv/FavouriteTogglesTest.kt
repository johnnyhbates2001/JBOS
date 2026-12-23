package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.FavouriteToggles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Favourites from a key press: quick presses count from the last one, and Undo puts back the right one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FavouriteTogglesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private lateinit var scope: CoroutineScope
    private lateinit var saved: StateFlow<Set<Long>>
    private lateinit var toggles: FavouriteToggles

    @Before fun setUp() {
        container = seededContainer()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        saved = container.libraryRepository.favoriteIds(ContentType.MOVIE).stateIn(scope, SharingStarted.Eagerly, emptySet())
        toggles = FavouriteToggles(scope, ContentType.MOVIE, container.libraryRepository, saved)
    }
    @After fun tearDown() {
        scope.cancel()
        compose.closeDatabase(container)
    }

    private fun savedSoon(check: (Set<Long>) -> Boolean) = assertTrue("saved: ${saved.value}", compose.waitFor(5_000) { check(saved.value) })

    @Test fun twoQuickPresses_addThenRemove() {
        assertTrue(toggles.toggle(7))
        assertFalse(toggles.toggle(7)) // before the first save is back
        compose.waitFor(1_000) { false }
        savedSoon { 7L !in it }
        assertFalse(toggles.isFavourite(7))
    }

    @Test fun removingTwiceQuickly_keepsTheUndo() {
        toggles.add(7)
        savedSoon { 7L in it }
        toggles.remove(7)
        toggles.remove(7) // a second Remove before the first is saved
        savedSoon { 7L !in it }
        toggles.undo()
        savedSoon { 7L in it }
        assertTrue(toggles.isFavourite(7))
    }

    @Test fun removingAgain_afterAnotherRemoval_offersNoUndo() {
        toggles.add(7); toggles.add(8)
        savedSoon { it.containsAll(listOf(7L, 8L)) }
        assertTrue(toggles.remove(7))
        assertTrue(toggles.remove(8))
        // 7 again, still on its way out: Undo is 8's now, so this Remove offers none.
        assertFalse(toggles.remove(7))
        assertTrue(toggles.remove(8)) // the last removal: its Undo stands
        savedSoon { 7L !in it && 8L !in it }
        toggles.undo()
        savedSoon { 8L in it }
        assertFalse(7L in saved.value)
    }

    @Test fun removeBeforeTheListHasLoaded_neverAdds() {
        toggles.remove(8) // not a favourite, and nothing loaded to say so
        compose.waitFor(1_000) { false }
        assertEquals(emptySet<Long>(), saved.value)
    }
}
