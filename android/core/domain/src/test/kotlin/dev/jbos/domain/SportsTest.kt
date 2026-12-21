package dev.jbos.domain

import dev.jbos.domain.rules.Sport
import dev.jbos.domain.rules.SportTitle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** TODO 50: sport replays found among the films, sorted by sport, and their names tidied. */
class SportsTest {
    @Test fun sportCategoriesAreSpotted_filmCategoriesAreNot() {
        listOf("SOCCER FOOTBALL", "SOCCER AMERICAN FOOTBALL", "EN - WWE", "EN - UFC", "DE - FUSSBALL", "ES - PARTIDOS DE LALIGA",
            "FR - CYCLISME", "FR - F1", "GR - FIFA WORLD CUP 2026", "NORDIC SPORT", "رياضه متنوعه")
            .forEach { assertTrue(Sport.isSportCategory(it), it) }
        listOf("EN - ACTION", "NETFLIX MOVIES", "EN - WORKOUT", "FR - COMBAT FILMS", "EN - CONCERTS", "DE - KINDER FILME", "FOR ADULTS")
            .forEach { assertFalse(Sport.isSportCategory(it), it) }
    }

    @Test fun theCategoryNamesTheSport_elseTheTitle() {
        assertEquals(Sport.AMERICAN_FOOTBALL, Sport.of("SOCCER AMERICAN FOOTBALL", "SOC - Buffalo Bills at Los Angeles Rams 08.12.2024"))
        assertEquals(Sport.FOOTBALL, Sport.of("SOCCER FOOTBALL", "SOC - Roma - Internazionale 10.02.2024"))
        assertEquals(Sport.ICE_HOCKEY, Sport.of("SOCCER HOCKEY", "SOC - Ottawa Senators at Carolina Hurricanes 13.12.2024"))
        assertEquals(Sport.FIGHTING, Sport.of("NORDIC SPORT", "SC - UFC 332: Silva vs. Wang (2026)"))
        assertEquals(Sport.FOOTBALL, Sport.of("NORDIC SPORT", "SC - Brondby IF vs Vikingur UEFA CFL (08.14.2025)"))
        assertEquals(Sport.WRESTLING, Sport.of("EN - WWE", "EN - WWE Raw (01/07/2024)"))
        assertEquals(Sport.OTHER, Sport.of("NORDIC SPORT", "SC - Someone vs. Someone Else (2026)"))
    }

    @Test fun namesAreTidied_withTheDayPlayed() {
        assertEquals(SportTitle("Villarreal vs Atletico Madrid · 24 May 2026", LocalDate.of(2026, 5, 24).toEpochDay()),
            Sport.tidy("SOC - Villarreal vs Atletico Madrid 24.05.2026"))
        assertEquals("WWE SmackDown · 23 Aug 2024", Sport.tidy("EN - WWE SmackDown  (23/08/2024)").title)
        assertEquals("Tottenham vs Copenhagen · 4 Nov 2025", Sport.tidy("SOC - Tottenham vs Copenhagen 04.11.25").title)
        assertEquals("Midtjylland vs Sturm Graz · 24 Sep 2025", Sport.tidy("SC - Midtjylland vs Sturm Graz (2025.09.24)").title)
        assertEquals("Brondby vs Vikingur · 14 Aug 2025", Sport.tidy("SC - Brondby vs Vikingur (08.14.2025)").title)
        // No date: the name as given, without the provider's tag.
        assertEquals(SportTitle("UFC 327: Procházka vs. Ulberg (2026)", null), Sport.tidy("EN - UFC 327: Procházka vs. Ulberg (2026)"))
    }
}
