package dev.jbos.tv.ui.movies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jbos.domain.Movie
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.components.PillRow
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.shell.LocalBackdrop
import dev.jbos.tv.ui.theme.JbosSpacing

/** Number of poster columns: ~112dp posters in the content area beside the collapsed rail. */
const val MOVIE_GRID_COLUMNS = 6

/**
 * Movies: category pills across the top, a poster grid below. Focusing a pill shows that
 * category; selecting a poster opens its details. The focused poster's art is blurred behind.
 *
 * Focus: Right from the rail lands on the selected pill, or on the last focused poster if you
 * were in the grid. Down from the pills enters the grid; Up from its top row returns to them.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MoviesScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    /** Changes each time the shell is shown again; re-triggers the restore attempt. */
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    onOpen: (Movie) -> Unit,
) {
    val vm = jbosViewModel { MoviesViewModel(catalogRepository) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val movieList by vm.movies.collectAsStateWithLifecycle()
    val setBackdrop = LocalBackdrop.current

    val categoryEntry = rememberEntryFocus()
    val firstPosterEntry = rememberEntryFocus()
    val restoreEntry = rememberEntryFocus()

    val cats = categories
    when {
        cats == null -> return LoadingState()
        cats.isEmpty() -> return MessageState(
            title = "No movies",
            message = "Your provider returned no movie categories. Try syncing again from Settings.",
        )
    }

    val gridState = rememberSaveable(selectedId, saver = LazyGridState.Saver) { LazyGridState() }

    Column(Modifier.fillMaxSize().padding(top = JbosSpacing.SafeVertical - 8.dp)) {
        PillRow(
            items = cats,
            key = { it.id },
            label = { it.name },
            selectedKey = selectedId,
            onFocused = {
                vm.selectCategory(it.id)
                vm.focusInGrid = false
            },
            onClick = { firstPosterEntry.tryFocus() },
            itemModifier = { _, selected ->
                Modifier
                    .entryFocus(categoryEntry, active = selected)
                    .entryFocus(entry, active = selected && !vm.focusInGrid)
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = movieList
            when {
                list == null || list.categoryId != selectedId -> LoadingState()
                list.movies.isEmpty() -> MessageState(title = "No movies in this category", message = null)
                else -> {
                    LaunchedEffect(restoreFocus, restoreKey, list) {
                        if (!restoreFocus) return@LaunchedEffect
                        var restored = false
                        val index = list.movies.indexOfFirst { it.id == vm.lastFocusedMovieId }
                        if (index >= 0) {
                            val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == index }
                            if (!visible) gridState.scrollToItem(index)
                            // Wait until the item is laid out and its requester attached.
                            repeat(5) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
                        }
                        if (!restored) restored = categoryEntry.tryFocus()
                        // If neither worked, leave the flag set: the shell then falls back to the rail.
                        if (restored) onFocusRestored()
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(MOVIE_GRID_COLUMNS),
                        modifier = Modifier.fillMaxSize().focusRestorer { firstPosterEntry.orDefault() },
                        // Padding leaves room for the focus lift and scale at the edges.
                        contentPadding = PaddingValues(
                            start = JbosSpacing.XL,
                            end = JbosSpacing.SafeHorizontal,
                            top = 18.dp,
                            bottom = JbosSpacing.SafeVertical,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(list.movies, key = { _, m -> m.id }) { index, movie ->
                            PosterCard(
                                title = movie.name,
                                imageUrl = movie.posterUrl,
                                onClick = { onOpen(movie) },
                                modifier = Modifier
                                    .onFocusChanged {
                                        if (it.hasFocus) {
                                            vm.lastFocusedMovieId = movie.id
                                            vm.focusInGrid = true
                                            setBackdrop(movie.posterUrl)
                                        }
                                    }
                                    .entryFocus(firstPosterEntry, active = index == 0)
                                    .entryFocus(entry, active = vm.focusInGrid && movie.id == vm.lastFocusedMovieId)
                                    .entryFocus(restoreEntry, active = movie.id == vm.lastFocusedMovieId),
                            )
                        }
                    }
                }
            }
        }
    }
}
