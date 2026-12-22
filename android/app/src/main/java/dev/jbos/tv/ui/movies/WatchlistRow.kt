package dev.jbos.tv.ui.movies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.domain.PosterItem
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.FocusMemory
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosSpacing
import dev.jbos.tv.ui.theme.JbosType

/**
 * For you's first row: the Watchlist, the films or shows the user means to watch, in their own
 * order. Posters are the size of the grid's below. Hold OK (or ☰) on one to move it or take it off;
 * while moving, Left and Right move it and OK or Back places it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun WatchlistRow(
    items: List<PosterItem>,
    noun: String,
    columns: Int,
    movingId: Long?,
    progress: Map<Long, Float>,
    newEpisodeIds: Set<Long>,
    memory: FocusMemory,
    firstEntry: EntryFocus,
    /** Whether the poster with this id had focus last (in the row). */
    isLast: (Long) -> Boolean,
    entry: EntryFocus,
    restoreEntry: EntryFocus,
    upTarget: FocusRequester,
    leftTarget: () -> FocusRequester,
    downTarget: () -> FocusRequester,
    onOpen: (PosterItem) -> Unit,
    onFocused: (PosterItem) -> Unit,
    onMenu: (PosterItem, Int) -> Unit,
    onMove: (PosterItem, Int) -> Unit,
    onPlaced: (PosterItem) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(WATCHLIST, style = JbosType.RowHeader, modifier = Modifier.padding(bottom = 10.dp))
        if (items.isEmpty()) {
            Text(
                "Nothing yet. Hold Select (or press ☰) on any of the $noun below, or anywhere in ${noun.replaceFirstChar { it.uppercase() }}, to add it here.",
                style = JbosType.Body,
                color = JbosPalette.Secondary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            return@Column
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // As wide as one of the grid's posters, so the row lines up with it.
            val posterWidth = (maxWidth - JbosSpacing.CardGap * (columns - 1)) / columns
            LazyRow(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxWidth().restoreFocus(memory) { firstEntry.orDefault() },
                horizontalArrangement = Arrangement.spacedBy(JbosSpacing.CardGap),
                contentPadding = PaddingValues(end = posterWidth),
            ) {
                itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                    val moving = movingId == item.id
                    PosterTile(
                        movie = item,
                        isFavorite = false,
                        moving = moving,
                        newEpisodes = item.id in newEpisodeIds,
                        progress = progress[item.id],
                        onClick = { onOpen(item) },
                        onLongClick = { onMenu(item, index) },
                        showTitle = false,
                        modifier = Modifier
                            .width(posterWidth)
                            .focusProperties {
                                up = upTarget
                                down = downTarget()
                                if (index == 0) left = leftTarget()
                                if (index == items.lastIndex) right = FocusRequester.Cancel
                            }
                            .onPreviewKeyEvent { event ->
                                if (!moving) return@onPreviewKeyEvent false
                                val down = event.type == KeyEventType.KeyDown
                                when (event.key) {
                                    Key.DirectionLeft -> { if (down) onMove(item, -1) }
                                    Key.DirectionRight -> { if (down) onMove(item, 1) }
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> { if (!down) onPlaced(item) }
                                    else -> {}
                                }
                                true
                            }
                            .onFocusChanged { if (it.hasFocus) onFocused(item) }
                            .rememberedFocus(memory, item.id)
                            .entryFocus(firstEntry, active = index == 0)
                            .entryFocus(entry, active = isLast(item.id))
                            .entryFocus(restoreEntry, active = isLast(item.id)),
                    )
                }
            }
        }
    }
}

/** The row's (and the list's) name. */
internal const val WATCHLIST = "Watchlist"
