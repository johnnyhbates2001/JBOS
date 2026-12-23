package dev.jbos.tv

import androidx.lifecycle.viewModelScope
import dev.jbos.data.db.CategoryEntity
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.categories.CategoryManagerViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The category manager: quick presses, themes that aren't countries, and adult categories. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoryManagerTest {
    private lateinit var container: AppContainer
    private lateinit var vm: CategoryManagerViewModel
    private val acc = TEST_CREDS.accountId

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            container.database.categoryDao().upsertAll(listOf(
                CategoryEntity(acc, "LIVE", "41", "FOR ADULTS", null, 8, 1),
                CategoryEntity(acc, "LIVE", "44", "4K | Sport", null, 9, 1),
            ))
        }
        vm = CategoryManagerViewModel(ContentType.LIVE, container.catalogRepository)
    }

    @After fun tearDown() {
        vm.viewModelScope.cancel()
        container.database.close()
    }

    private fun state() = runBlocking {
        withTimeout(5_000) {
            while (vm.state.value == null) { ShadowLooper.idleMainLooper(); delay(20) }
            vm.state.value!!
        }
    }

    private fun hiddenNow(id: String) = runBlocking {
        val cat = container.catalogRepository.allCategories(ContentType.LIVE).first().single { it.id == id }
        CategoryFilter.isHidden(cat, container.catalogRepository.catalogRules(ContentType.LIVE).first())
    }

    private fun settle(until: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!until()) { ShadowLooper.idleMainLooper(); delay(20) } }
    }

    @Test fun adultCategories_areNotListed() {
        val s = state()
        assertTrue(s.categoriesByGroup.values.flatten().none { it.category.id == "41" })
        assertEquals(s.categoriesByGroup.values.sumOf { it.size }, s.totalCount)
    }

    @Test fun okTwiceQuickly_onACategory_hidesThenShowsIt() {
        val item = state().categoriesByGroup.values.flatten().first { !it.hidden }
        assertTrue(vm.toggleCategory(item)) // hidden
        assertFalse(vm.toggleCategory(item)) // and shown again, though the screen hadn't caught up
        settle { vm.state.value!!.categoriesByGroup.values.flatten().single { it.category.id == item.category.id }.hidden.not() }
        assertFalse(hiddenNow(item.category.id))
    }

    @Test fun okTwiceQuickly_onAGroup_saysWhatEachPressDid() {
        val uk = state().groups.single { it.key == "UK" }
        assertTrue(vm.toggleGroup(uk))
        assertFalse(vm.toggleGroup(uk))
        settle { !vm.state.value!!.groups.single { it.key == "UK" }.groupHidden }
        assertFalse(hiddenNow(state().categoriesByGroup.getValue("UK").first().category.id))
    }

    @Test fun showOnly_isForCountries_notThemes() {
        val s = state()
        assertFalse(vm.showOnly(s.groups.single { it.key == "4K" }))
        assertTrue(vm.showOnly(s.groups.single { it.key == "UK" }))
        settle { vm.state.value!!.onlyGroups == setOf("UK") }
    }
}
