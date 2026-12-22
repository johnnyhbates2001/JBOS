package dev.jbos.domain

import dev.jbos.domain.rules.ContinueDedupe
import dev.jbos.domain.rules.TitleDedupe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Continue watching with a show started on one provider copy and carried on with another. */
class ContinueDedupeTest {
    private fun show(id: Long, name: String) = Series(id, name, null, null, null, null, null, null, null, 0)
    private fun film(id: Long, name: String) = Movie(id, name, null, null, null, null, null, null, 0)

    private fun watching(s: Series, season: Int, at: Long) =
        ContinueItem.SeriesItem(s, SeriesProgress(s.id, 1, season, 1, "", null, 0, 1), at)

    private fun watching(m: Movie, at: Long) = ContinueItem.MovieItem(m, ResumePoint(10, 100), at)

    private val keys = mapOf(
        1L to "EN - Pickle Lab (2013) (US)",
        2L to "MX - Pickle Lab (2013) (US)",
        3L to "EN - Garden Wars (2019)",
        4L to "EN - Pickle Lab (2013) (US)", // a film of the same name stays apart from the show
    )

    private fun keyOf(item: ContinueItem) = when (item) {
        is ContinueItem.SeriesItem -> TitleDedupe.key(keys.getValue(item.series.id))
        is ContinueItem.MovieItem -> TitleDedupe.key(keys.getValue(item.movie.id))
        is ContinueItem.LiveChannel -> null
    }

    @Test fun twoCopiesOfAShow_showOnce_atTheNewestPlace() {
        val newest = watching(show(2, keys.getValue(2)), season = 7, at = 300)
        val older = watching(show(1, keys.getValue(1)), season = 6, at = 100)
        val film = watching(film(3, keys.getValue(3)), at = 200)

        val out = ContinueDedupe.oneEachTitle(listOf(newest, film, older), ::keyOf)

        assertEquals(listOf("series:2", "movie:3"), out.map { it.key })
        val kept = out[0] as ContinueItem.SeriesItem
        assertEquals(7, kept.progress.season)
        // Removing the card clears the copy behind it too.
        assertEquals(listOf(1L), kept.olderCopies)
    }

    @Test fun aFilmAndAShowWithOneName_bothStay() {
        val s = watching(show(1, keys.getValue(1)), season = 1, at = 200)
        val m = watching(film(4, keys.getValue(4)), at = 100)

        val out = ContinueDedupe.oneEachTitle(listOf(s, m), ::keyOf)

        assertEquals(listOf("series:1", "movie:4"), out.map { it.key })
    }
}
