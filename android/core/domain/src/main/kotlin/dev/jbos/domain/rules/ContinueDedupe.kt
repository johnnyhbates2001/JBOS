package dev.jbos.domain.rules

import dev.jbos.domain.ContinueItem

/**
 * Continue watching shows each film and show once. Progress is saved per provider copy, so a show
 * started on one copy (say, brought in from Trakt) and carried on with another would otherwise
 * show twice, at two different places. The newest stays; the copies it hides are kept on it, so
 * removing it removes them too.
 */
object ContinueDedupe {
    /** [items] newest first; [keyOf] is a film's or show's title key ([TitleDedupe.key]). */
    fun oneEachTitle(items: List<ContinueItem>, keyOf: (ContinueItem) -> String?): List<ContinueItem> {
        val kept = LinkedHashMap<Any, ContinueItem>()
        for (item in items) {
            val title = keyOf(item)?.takeIf { it.isNotBlank() }
            val slot: Any = when (item) {
                is ContinueItem.MovieItem -> if (title != null) "movie:$title" else item.key
                is ContinueItem.SeriesItem -> if (title != null) "series:$title" else item.key
                is ContinueItem.LiveChannel -> item.key
            }
            val newer = kept[slot]
            kept[slot] = when {
                newer == null -> item
                newer is ContinueItem.MovieItem && item is ContinueItem.MovieItem -> newer.copy(olderCopies = newer.olderCopies + item.movie.id)
                newer is ContinueItem.SeriesItem && item is ContinueItem.SeriesItem -> newer.copy(olderCopies = newer.olderCopies + item.series.id)
                else -> newer
            }
        }
        return kept.values.toList()
    }
}
