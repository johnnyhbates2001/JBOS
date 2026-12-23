package dev.jbos.tv.ui.categories

import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jbos.domain.ContentType
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.ListItem
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.theme.JbosPalette

/**
 * Show or hide categories. Live categories are grouped by their leading tag ("UK| …"), which is
 * usually a country: selecting a group hides or shows all of it, including categories the
 * provider adds later. Selecting a single category hides or shows just that one.
 *
 * Focus: starts on the first group (or the first category when there are no groups). Right moves
 * into the categories, Left back to the groups, Back leaves.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CategoryManagerScreen(type: ContentType, onBack: () -> Unit) {
    val vm = jbosViewModel(key = "categories-${type.name}") { CategoryManagerViewModel(type, catalogRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val selectedGroupKey by vm.selectedGroup.collectAsStateWithLifecycle()
    val toast = rememberToastState()
    BackHandler(onBack = onBack)

    val groupEntry = rememberEntryFocus()
    val categoryEntry = rememberEntryFocus()
    val groupMemory = rememberFocusMemory()
    val categoryMemory = rememberFocusMemory()

    val s = state ?: return LoadingState()
    if (s.totalCount == 0) {
        return MessageState(title = "No categories yet", message = "Sync your catalog first, from Settings.")
    }
    val showGroups = s.groups.size > 1
    val selectedGroup = s.groups.firstOrNull { it.key == selectedGroupKey } ?: s.groups.first()
    val items = s.categoriesByGroup[selectedGroup.key].orEmpty()
    // A fresh scroll position per group.
    val categoryListState = key(selectedGroup.key) { rememberLazyListState() }

    // Initial focus: the first group, or the first category when the groups column isn't shown.
    InitialFocus(if (showGroups) groupEntry.requester else categoryEntry.requester)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when (type) {
                            ContentType.LIVE -> "Live categories"
                            ContentType.MOVIE -> "Movie categories"
                            ContentType.SERIES -> "Series categories"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        when {
                            s.onlyGroups.isNotEmpty() ->
                                "Showing only ${s.onlyGroups.joinToString(", ")}, plus themes and untagged categories " +
                                    "(${s.visibleCount} of ${s.totalCount}). New countries stay hidden."
                            showGroups ->
                                "Showing ${s.visibleCount} of ${s.totalCount}. Select a country to hide or show it. " +
                                    "Hold OK (or press ☰) on one to show only that country."
                            else -> "Showing ${s.visibleCount} of ${s.totalCount}. Select a category to hide or show it."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = JbosPalette.Secondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "Hold OK (or press ☰) on a category to pin it to the top of the list.",
                        style = MaterialTheme.typography.bodySmall,
                        color = JbosPalette.Secondary,
                    )
                }
                JbosButton("Show all", onClick = { vm.showAll(); toast.show("All categories are shown") })
            }

            Row(Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp)) {
                if (showGroups) {
                    LazyColumn(
                        state = rememberLazyListState(),
                        modifier = Modifier.width(280.dp).fillMaxHeight().restoreFocus(groupMemory) { groupEntry.orDefault() },
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(s.groups, key = { _, g -> g.key }) { index, group ->
                            val isSelected = group.key == selectedGroup.key
                            val showOnly = {
                                if (group.key.isEmpty()) {
                                    toast.show("Only a country can be shown on its own")
                                } else {
                                    vm.showOnly(group)
                                    toast.show("Showing only ${group.label}. Other countries are hidden")
                                }
                            }
                            ListItem(
                                selected = isSelected,
                                onClick = {
                                    vm.toggleGroup(group)
                                    val hiding = if (group.key.isEmpty()) group.hiddenCount < group.total else !group.groupHidden
                                    toast.show(if (hiding) "${group.label} hidden" else "Showing ${group.label}")
                                },
                                onLongClick = showOnly,
                                modifier = Modifier
                                    .onMenuKey(showOnly)
                                    .onFocusChanged { if (it.isFocused) vm.selectedGroup.value = group.key }
                                    .rememberedFocus(groupMemory, group.key)
                                    .entryFocus(groupEntry, active = if (selectedGroupKey == null) index == 0 else isSelected),
                            ) {
                                val hidden = group.hiddenCount == group.total
                                Text(
                                    group.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (hidden) LocalContentColor.current.copy(alpha = 0.5f) else LocalContentColor.current,
                                )
                                Text(
                                    when {
                                        hidden -> "Hidden"
                                        group.hiddenCount > 0 -> "${group.hiddenCount} of ${group.total} hidden"
                                        else -> "${group.total}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LocalContentColor.current.copy(alpha = 0.7f),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(24.dp))
                }

                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (selectedGroup.groupHidden) {
                        Text(
                            "All of ${selectedGroup.label} is hidden. Select ${selectedGroup.label} on the left to show it again.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JbosPalette.Secondary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    LazyColumn(
                        state = categoryListState,
                        modifier = Modifier.fillMaxSize().restoreFocus(categoryMemory) { categoryEntry.orDefault() },
                        contentPadding = PaddingValues(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(items, key = { _, c -> c.category.id }) { index, item ->
                                val togglePin = {
                                    val pinned = vm.togglePin(item)
                                    toast.show(if (pinned) "📌 Pinned ${item.displayName} to the top" else "Unpinned ${item.displayName}")
                                }
                            ListItem(
                                onLongClick = togglePin,
                                onClick = {
                                    if (item.hiddenByFormat != null) {
                                        toast.show("${item.hiddenByFormat.label} copies are hidden. Change it in Settings")
                                    } else if (item.hiddenByGroup) {
                                        toast.show("Show ${selectedGroup.label} first, on the left")
                                    } else {
                                        vm.toggleCategory(item)
                                        toast.show(if (item.hidden) "Showing ${item.displayName}" else "${item.displayName} hidden")
                                    }
                                },
                                modifier = Modifier
                                    .onMenuKey(togglePin)
                                    .rememberedFocus(categoryMemory, item.category.id)
                                    .entryFocus(categoryEntry, active = index == 0)
                            ) {
                                Text(
                                    item.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (item.hidden) LocalContentColor.current.copy(alpha = 0.5f) else LocalContentColor.current,
                                )
                                if (item.pinned) {
                                    Text("📌 Pinned", style = MaterialTheme.typography.labelMedium, color = JbosPalette.Text)
                                }
                                Text(
                                    when {
                                        item.hiddenByFormat != null -> "Hidden (${item.hiddenByFormat.label})"
                                        item.hidden -> "Hidden"
                                        else -> "✓ Shown"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (item.hidden) LocalContentColor.current.copy(alpha = 0.6f) else JbosPalette.Success,
                                )
                            }
                        }
                    }
                }
            }
        }
        ToastHost(toast)
    }
}
