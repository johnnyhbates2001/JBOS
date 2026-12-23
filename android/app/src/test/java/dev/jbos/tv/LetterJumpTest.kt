package dev.jbos.tv

import dev.jbos.tv.ui.movies.letterJump
import dev.jbos.tv.ui.movies.letterOf
import org.junit.Assert.assertEquals
import org.junit.Test

/** ◀◀ ▶▶ in an A–Z grid: a letter at a time. */
class LetterJumpTest {
    private val names = listOf("10 Things", "Alien", "Aliens", "Brave", "Casino", "Cars", "Dune")

    @Test fun lettersOfTitles() {
        assertEquals('#', letterOf("10 Things"))
        assertEquals('A', letterOf("alien"))
    }

    @Test fun forward_goesToTheNextLetter() {
        assertEquals(1, letterJump(names, 0, forward = true)) // # -> A
        assertEquals(3, letterJump(names, 1, forward = true)) // A -> B
        assertEquals(3, letterJump(names, 2, forward = true)) // from the second A, still B
        assertEquals(6, letterJump(names, 6, forward = true)) // the last letter: nowhere to go
    }

    @Test fun back_goesToThisLettersStart_thenTheOneBefore() {
        assertEquals(4, letterJump(names, 5, forward = false)) // second C -> first C
        assertEquals(3, letterJump(names, 4, forward = false)) // first C -> B
        assertEquals(1, letterJump(names, 3, forward = false)) // B -> the first A
        assertEquals(0, letterJump(names, 0, forward = false)) // the first: stays
    }
}
