package dev.jbos.tv.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.rules.CategoryFormats
import dev.jbos.domain.rules.CategoryGroups
import dev.jbos.domain.rules.NameCleaner
import dev.jbos.domain.rules.isGroupHidden
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.rules.AdultContent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A group of categories sharing a leading tag ("UK", "AR"…), usually a country. */
data class GroupUi(
    /** The tag, or "" for categories without one. */
    val key: String,
    val label: String,
    val total: Int,
    val hiddenCount: Int,
    /** The whole group is hidden (including categories the provider adds later). */
    val groupHidden: Boolean,
) {
    /** Every category in it is hidden (for untagged ones, which can't be hidden as a group). */
    val isHidden: Boolean get() = if (key.isEmpty()) hiddenCount == total else groupHidden

    /** A country, which can be shown on its own; not a theme like "4K". */
    val isCountry: Boolean get() = key.isNotEmpty() && CategoryGroups.isCountry(key)
}

data class CategoryUi(
    val category: Category,
    val displayName: String,
    val hidden: Boolean,
    /** Hidden because its group is, not by itself. */
    val hiddenByGroup: Boolean,
    /** Hidden because copies in this format are hidden in Settings. */
    val hiddenByFormat: CategoryFormat? = null,
    /** Pinned to the top of the category list. */
    val pinned: Boolean = false,
)

data class ManagerState(
    val groups: List<GroupUi>,
    val categoriesByGroup: Map<String, List<CategoryUi>>,
    val visibleCount: Int,
    val totalCount: Int,
    /** "Show only" countries, in the order chosen; empty when off. */
    val onlyGroups: Set<String> = emptySet(),
)

class CategoryManagerViewModel(
    val type: ContentType,
    private val repo: CatalogRepository,
) : ViewModel() {

    /** null while loading. */
    val state: StateFlow<ManagerState?> = combine(repo.allCategories(type), repo.catalogRules(type), ::buildState)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The group whose categories are listed on the right. */
    val selectedGroup = MutableStateFlow<String?>(null)

    // What was pressed but isn't saved yet, so a quick second press undoes the first (and its
    // toast says so) rather than repeating it. Dropped once the saved rules agree.
    private val pendingGroups = ConcurrentHashMap<String, Boolean>()
    private val pendingHidden = ConcurrentHashMap<String, Boolean>()
    private val pendingPinned = ConcurrentHashMap<String, Boolean>()

    /** Hides the group, or shows it again. Returns whether it is now hidden. */
    fun toggleGroup(group: GroupUi): Boolean {
        val hide = !(pendingGroups[group.key] ?: group.isHidden)
        pendingGroups[group.key] = hide
        save(pendingGroups, group.key) {
            if (group.key.isNotEmpty()) {
                repo.setGroupHidden(type, group.key, hide)
            } else {
                // Untagged categories can't be hidden as a group: hide or show each one.
                val items = state.value?.categoriesByGroup?.get("").orEmpty()
                repo.setCategoriesHidden(type, items.map { it.category.id }, hide)
            }
        }
        return hide
    }

    /** Hides every other country. Only a country can be shown on its own (not "4K", say). */
    fun showOnly(group: GroupUi): Boolean {
        if (!group.isCountry) return false
        viewModelScope.launch { runCatching { repo.showOnlyGroup(type, group.key) }.onFailure { JbosLog.w(TAG, "Couldn't save show-only", it) } }
        return true
    }

    /** Hides the category, or shows it again. Returns whether it is now hidden. */
    fun toggleCategory(item: CategoryUi): Boolean {
        val id = item.category.id
        val hide = !(pendingHidden[id] ?: item.hidden)
        pendingHidden[id] = hide
        save(pendingHidden, id) { repo.setCategoryHidden(type, id, hide) }
        return hide
    }

    /** Pins the category to the top of the list, or unpins it. Returns whether it is now pinned. */
    fun togglePin(item: CategoryUi): Boolean {
        val id = item.category.id
        val pin = !(pendingPinned[id] ?: item.pinned)
        pendingPinned[id] = pin
        save(pendingPinned, id) { repo.setPinned(type, id, pin) }
        return pin
    }

    fun showAll() {
        pendingGroups.clear(); pendingHidden.clear()
        viewModelScope.launch { runCatching { repo.showAllCategories(type) }.onFailure { JbosLog.w(TAG, "Couldn't show all", it) } }
    }

    private fun save(pending: MutableMap<String, Boolean>, key: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure {
                pending.remove(key)
                JbosLog.w(TAG, "Couldn't save a category change", it)
            }
        }
    }

    private fun buildState(categories: List<Category>, rules: CatalogRules): ManagerState {
        val items = categories
            // Adult categories are always hidden, and aren't listed here at all.
            .filterNot { AdultContent.isAdultCategory(it.rawName) }
            .map { cat ->
            val byGroup = CategoryGroups.groupOf(cat.rawName)?.let { rules.isGroupHidden(it) } == true
            CategoryUi(
                category = cat,
                displayName = NameCleaner.clean(cat.rawName, rules.renameRules),
                hidden = CategoryFilter.isHidden(cat, rules),
                hiddenByGroup = byGroup,
                hiddenByFormat = CategoryFormats.of(cat.rawName).firstOrNull { it in rules.hiddenFormats },
                pinned = cat.id in rules.pinnedCategoryIds,
            )
        }
        // Groups in the provider's order of first appearance.
        val byGroup = LinkedHashMap<String, MutableList<CategoryUi>>()
        items.forEach { byGroup.getOrPut(CategoryGroups.groupOf(it.category.rawName).orEmpty()) { mutableListOf() }.add(it) }
        val onlyOneGroup = byGroup.size == 1
        val groups = byGroup.map { (key, list) ->
            GroupUi(
                key = key,
                label = when {
                    key.isNotEmpty() -> key
                    onlyOneGroup -> "All categories"
                    else -> "Other"
                },
                total = list.size,
                hiddenCount = list.count { it.hidden },
                groupHidden = key.isNotEmpty() && rules.isGroupHidden(key),
            )
        }
        // Presses the saved rules now agree with are done.
        val itemById = items.associateBy { it.category.id }
        pendingHidden.entries.removeIf { (id, hide) -> itemById[id]?.hidden ?: hide == hide }
        pendingPinned.entries.removeIf { (id, pin) -> itemById[id]?.pinned ?: pin == pin }
        pendingGroups.entries.removeIf { (key, hide) -> groups.firstOrNull { it.key == key }?.isHidden ?: hide == hide }
        return ManagerState(
            groups = groups,
            categoriesByGroup = byGroup,
            visibleCount = items.count { !it.hidden },
            totalCount = items.size,
            onlyGroups = rules.onlyGroups,
        )
    }

    private companion object {
        const val TAG = "Categories"
    }
}
