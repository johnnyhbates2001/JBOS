package dev.jbos.tv

import dev.jbos.tv.ui.movies.placeLabel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The grid header's "where am I": the category, and the poster's place in it. */
class PlaceLabelTest {
    @Test fun categoryAndPlace() {
        assertEquals("Action  ·  5 of 340", placeLabel("Action", 4, 340))
        assertEquals("Action  ·  1 of 1", placeLabel("Action", 0, 1))
    }

    @Test fun inTheWatchlistRow_onlyTheCategory() {
        assertEquals("For you", placeLabel("For you", -1, 12))
    }

    @Test fun noCategory_onlyThePlace() {
        assertEquals("3 of 9", placeLabel(null, 2, 9))
        assertEquals("", placeLabel(" ", -1, 0))
    }
}
