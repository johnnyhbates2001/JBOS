package dev.jbos.domain

import dev.jbos.domain.rules.TraktMatch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TraktMatchTest {
    private val dunes = listOf("Dune: Part Three" to 2026, "Dune: Part Two" to 2024, "Dune" to 2021, "Dune" to 1984)

    @Test fun `the exact title and year win over near matches`() {
        assertEquals(2, TraktMatch.pick("Dune", 2021, dunes))
        assertEquals(3, TraktMatch.pick("Dune", 1984, dunes))
        assertEquals(1, TraktMatch.pick("Dune: Part Two", 2024, dunes))
    }

    @Test fun `remakes without a year are left alone`() {
        assertNull(TraktMatch.pick("Dune", null, dunes))
        assertEquals(0, TraktMatch.pick("Severance", null, listOf("Severance" to 2022, "Severance 2" to null)))
    }

    @Test fun `a year out is accepted only when it is the only one`() {
        assertEquals(0, TraktMatch.pick("Arrival", 2017, listOf("Arrival" to 2016)))
        assertNull(TraktMatch.pick("Arrival", 2019, listOf("Arrival" to 2016)))
    }

    @Test fun `case, punctuation and a leading The don't matter`() {
        assertEquals(0, TraktMatch.pick("Spider-Man: No Way Home", 2021, listOf("Spider-Man: No Way Home" to 2021)))
        assertEquals(0, TraktMatch.pick("the office", 2005, listOf("The Office" to 2005)))
        assertEquals(0, TraktMatch.pick("Rick and Morty (US)", 2013, listOf("Rick and Morty" to 2013)))
    }

    @Test fun `nothing matching means no match`() {
        assertNull(TraktMatch.pick("Udta Teer", 2026, listOf("Udta Punjab" to 2016)))
        assertNull(TraktMatch.pick("", 2026, listOf("" to 2026)))
    }
}
