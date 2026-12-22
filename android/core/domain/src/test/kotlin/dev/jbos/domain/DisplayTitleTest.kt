package dev.jbos.domain

import dev.jbos.domain.rules.DisplayTitle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DisplayTitleTest {
    @Test fun titles_loseTagsYearsAndNotes() {
        assertEquals("Northbound", DisplayTitle.of("4K-EN - Northbound (2022) HEVC"))
        assertEquals("Harbour Lights", DisplayTitle.of("EN - Harbour Lights (2022) (UK)"))
        assertEquals("Mission: Impossible", DisplayTitle.of("Mission: Impossible (1996)"))
        assertEquals("Action Movie 1", DisplayTitle.of("Action Movie 1 (2011)"))
        assertEquals(2022, DisplayTitle.year("EN - Harbour Lights (2022) (UK)"))
    }

    @Test fun episodes_keepOnlyTheirOwnTitle() {
        val show = "EN - Harbour Lights (2022) (UK)"
        assertEquals("Arrival", DisplayTitle.episode("EN - Harbour Lights - S01E01 - Arrival", show))
        assertEquals("Lawnmower Dog", DisplayTitle.episode("Rick and Morty (2013) - S01E02 - Lawnmower Dog", "Rick and Morty (2013) (US)"))
        assertEquals("The Tide Table", DisplayTitle.episode("Harbour Lights 1x02 The Tide Table", show))
        assertEquals("Pilot", DisplayTitle.episode("Pilot", show))
        assertEquals("What the Gulls Saw", DisplayTitle.episode("S01E04 - What the Gulls Saw", show))
    }

    @Test fun episodes_withNothingOfTheirOwn_haveNoTitle() {
        val show = "EN - Harbour Lights (2022) (UK)"
        assertNull(DisplayTitle.episode("EN - Harbour Lights - S01E03", show))
        assertNull(DisplayTitle.episode("Harbour Lights", show))
        assertNull(DisplayTitle.episode("Episode 4", show))
        assertNull(DisplayTitle.episode("", show))
        assertNull(DisplayTitle.episode("3", show))
    }
}
