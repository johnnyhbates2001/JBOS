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
)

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

    fun toggleGroup(group: GroupUi) {
        viewModelScope.launch {
            if (group.key.isNotEmpty()) {
                repo.toggleGroup(type, group.key)
            } else {
                // Untagged categories can't be hidden as a group: hide or show each one.
                val items = state.value?.categoriesByGroup?.get("").orEmpty()
                val hide = items.any { !it.hidden }
                repo.setCategoriesHidden(type, items.map { it.category.id }, hide)
            }
        }
    }

    /** Hides every other country. Untagged categories can't be a "show only" target. */
    fun showOnly(group: GroupUi) {
        if (group.key.isEmpty()) return
        viewModelScope.launch { repo.showOnlyGroup(type, group.key) }
    }

    fun toggleCategory(item: CategoryUi) {
        viewModelScope.launch { repo.setCategoryHidden(type, item.category.id, !item.hidden) }
    }

    /** Pins the category to the top of the list, or unpins it. Returns whether it is now pinned. */
    fun togglePin(item: CategoryUi): Boolean {
        val pin = !item.pinned
        viewModelScope.launch { repo.setPinned(type, item.category.id, pin) }
        return pin
    }

    fun showAll() {
        viewModelScope.launch { repo.showAllCategories(type) }
    }

    private fun buildState(categories: List<Category>, rules: CatalogRules): ManagerState {
        val items = categories.map { cat ->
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
        return ManagerState(
            groups = groups,
            categoriesByGroup = byGroup,
            visibleCount = items.count { !it.hidden },
            totalCount = items.size,
            onlyGroups = rules.onlyGroups,
        )
    }
}
