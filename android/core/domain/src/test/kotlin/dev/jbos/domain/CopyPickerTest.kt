package dev.jbos.domain

import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.rules.CategoryGroups
import dev.jbos.domain.rules.CopyPicker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** One entry per film and per show (TODO 48), with names from a real catalog. */
class CopyPickerTest {
    private val englishOnly = CatalogRules(onlyGroups = setOf("EN"))

    private fun movie(id: Long, name: String, poster: Boolean = true) =
        Movie(id, name, if (poster) "p$id" else null, null, null, null, null, null, id.toInt())

    @Test fun countryWordsAndLongTagsAreGroups() {
        assertEquals("DE", CategoryGroups.groupOf("GERMANY KINDER"))
        assertEquals("GR", CategoryGroups.groupOf("GREECE KIDS"))
        assertEquals("TR", CategoryGroups.groupOf("TURKSIH SERIES ⁴ᴷ ³⁸⁴⁰ᴾ"))
        assertEquals("ES", CategoryGroups.groupOf("ESPAÑA SERIES"))
        assertEquals("PT/BR", CategoryGroups.groupOf("PT/BR SERIE"))
        assertEquals("ZA", CategoryGroups.groupOf("SOUTH AFRICA SERIES"))
        assertEquals("NORDIC", CategoryGroups.groupOf("NORSK BARN"))
        assertEquals("AR-SUBS", CategoryGroups.groupOf("AR-SUBS - CARTOONS"))
        assertTrue(CategoryGroups.isCountry("AR-SUBS"))
        // English, themes and services stay untagged, so "show only" keeps them.
        assertNull(CategoryGroups.groupOf("ENGLISH KIDS"))
        assertNull(CategoryGroups.groupOf("HBO MAX (ADULT SWIM)"))
        assertNull(CategoryGroups.groupOf("NETFLIX SERIES"))
    }

    @Test fun aTitlesOwnTagIsNotReadFromWords() {
        assertEquals("DE", CategoryGroups.tagOf("DE - Rick and Morty (US)"))
        assertEquals("AR-SUBS", CategoryGroups.tagOf("AR-SUBS -  Rick and Morty (2013) (US)"))
        assertEquals("AR-IN-S", CategoryGroups.tagOf("AR-IN-S - Udta Teer (2026)"))
        assertNull(CategoryGroups.tagOf("Turkish Delight (2020)"))
        assertNull(CategoryGroups.tagOf("Mission: Impossible (1996)"))
    }

    @Test fun rickAndMortyAppearsOncePerShow() {
        val copies = listOf(
            "MAX - Rick and Morty: The Anime (2024) (US)",
            "MAX - Rick and Morty (2013) (US)",
            "EN - Rick and Morty (2013) (US)",
            "GR - Rick and Morty (2013) (US)",
            "SC - Rick and Morty (2013) (US)",
            "IR - Rick and Morty (2013) (US) ریک و مورتی",
            "AR-SUBS -  Rick and Morty (2013) (US)",
            "AR-SUBS - Rick and Morty: The Anime (2024) (US)",
        ).mapIndexed { i, n -> movie(i + 1L, n) }
        val shown = CopyPicker.onePerTitle(copies, englishOnly)
        assertEquals(listOf("MAX - Rick and Morty: The Anime (2024) (US)", "EN - Rick and Morty (2013) (US)"), shown.map { it.name })
    }

    @Test fun picksEnglishThenNoCamThenAllowedFormatThenPoster() {
        val rules = englishOnly.copy(hiddenFormats = setOf(CategoryFormat.HEVC))
        fun pick(vararg m: Movie) = CopyPicker.best(m.toList(), rules) { it.posterUrl != null }.id
        assertEquals(2, pick(movie(1, "DE - Dune (2021)"), movie(2, "EN - Dune (2021)")))
        // A hidden language is worse than a cinema copy.
        assertEquals(1, pick(movie(1, "EN-CAM - Dune (2021)"), movie(2, "FR - Dune (2021)")))
        assertEquals(2, pick(movie(1, "EN - Dune (2021) HDCAM"), movie(2, "EN - Dune (2021)")))
        assertEquals(2, pick(movie(1, "EN - Dune (2021) 4K"), movie(2, "EN - Dune (2021) FHD")))
        assertEquals(2, pick(movie(1, "Dune (2021)", poster = false), movie(2, "Dune (2021)")))
        // Ties keep the first listed.
        assertEquals(1, pick(movie(1, "Dune (2021)"), movie(2, "UK| Dune (2021)")))
    }

    @Test fun aHandPickWins() {
        val copies = listOf(movie(1, "EN - Dune (2021)"), movie(2, "DE - Dune (2021)"))
        assertEquals(2, CopyPicker.best(copies, englishOnly, picks = setOf(2L)).id)
    }

    @Test fun englishTagsCountAsEnglishWhicheverIsShown() {
        val ukOnly = CatalogRules(onlyGroups = setOf("UK"))
        assertFalse(CopyPicker.isLanguageHidden("EN - Dune (2021)", ukOnly))
        assertFalse(CopyPicker.isLanguageHidden("US| Dune (2021)", ukOnly))
        assertTrue(CopyPicker.isLanguageHidden("DE - Dune (2021)", ukOnly))
        // Themes stay.
        assertFalse(CopyPicker.isLanguageHidden("MAX - Rick and Morty (2013) (US)", ukOnly))
        // Nothing is hidden without rules.
        assertFalse(CopyPicker.isLanguageHidden("DE - Dune (2021)", CatalogRules()))
    }
}
