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
        assertEquals(SportTitle("Villarreal vs Atletico Madrid · 24 May 2026", LocalDate.of(2026, 5, 24).toEpochDay(), listOf("Villarreal", "Atletico Madrid")),
            Sport.tidy("SOC - Villarreal vs Atletico Madrid 24.05.2026"))
        assertEquals("WWE SmackDown · 23 Aug 2024", Sport.tidy("EN - WWE SmackDown  (23/08/2024)").title)
        assertEquals("Tottenham vs Copenhagen · 4 Nov 2025", Sport.tidy("SOC - Tottenham vs Copenhagen 04.11.25").title)
        assertEquals("Midtjylland vs Sturm Graz · 24 Sep 2025", Sport.tidy("SC - Midtjylland vs Sturm Graz (2025.09.24)").title)
        assertEquals("Brondby vs Vikingur · 14 Aug 2025", Sport.tidy("SC - Brondby vs Vikingur (08.14.2025)").title)
        // No date: the name as given, without the provider's tag.
        assertEquals(SportTitle("UFC 327: Procházka vs. Ulberg (2026)", null, listOf("Procházka", "Ulberg")), Sport.tidy("EN - UFC 327: Procházka vs. Ulberg (2026)"))
    }

    @Test fun theTwoSidesOfAMatch() {
        assertEquals(listOf("Arsenal", "Chelsea"), Sport.teams("Arsenal - Chelsea"))
        assertEquals(listOf("Dallas Cowboys", "Washington Commanders"), Sport.teams("Dallas Cowboys at Washington Commanders"))
        assertEquals(listOf("Manly", "North Queensland"), Sport.teams("Manly vs. North Queensland"))
        assertEquals(listOf("Newcastle", "Harlequins"), Sport.teams("Newcastle v Harlequins"))
        // College rankings, halves and stray dates aren't part of the name.
        assertEquals(listOf("Clemson Tigers", "Duke Blue Devils"), Sport.teams("20 Clemson Tigers at 4 Duke Blue Devils"))
        assertEquals(listOf("Newcastle United", "Arsenal"), Sport.teams("Newcastle United 1H - Arsenal"))
        assertEquals(listOf("Tottenham Hotspur", "Fulham"), Sport.teams("Tottenham Hotspur 29.10 - Fulham"))
        // Not one match between two.
        listOf("WWE Raw", "Bundesliga - Highlights Show - Matchweek 10", "Formula 1 Belgian Grand Prix Sprint", "NBA All-Star game")
            .forEach { assertEquals(emptyList<String>(), Sport.teams(it), it) }
    }

    @Test fun aTeamIsTheSameTeamHoweverItIsSpelled_withinItsSport() {
        assertEquals(Sport.teamKey(Sport.FOOTBALL, "Bayern Munchen"), Sport.teamKey(Sport.FOOTBALL, "Bayern Munich"))
        assertEquals(Sport.teamKey(Sport.FOOTBALL, "Internazionale"), Sport.teamKey(Sport.FOOTBALL, "Inter Milan"))
        assertEquals(Sport.teamKey(Sport.FOOTBALL, "PSG"), Sport.teamKey(Sport.FOOTBALL, "Paris Saint-Germain"))
        assertEquals(Sport.teamKey(Sport.FOOTBALL, "Atletico Madrid"), Sport.teamKey(Sport.FOOTBALL, "Atlético de Madrid"))
        // Rugby's Newcastle isn't football's, nor basketball's Real Madrid football's.
        assertFalse(Sport.teamKey(Sport.RUGBY, "Newcastle") == Sport.teamKey(Sport.FOOTBALL, "Newcastle"))
        assertFalse(Sport.teamKey(Sport.BASKETBALL, "Real Madrid") == Sport.teamKey(Sport.FOOTBALL, "Real Madrid"))
        assertEquals(Sport.FOOTBALL, Sport.ofTeamKey(Sport.teamKey(Sport.FOOTBALL, "Arsenal")))
        assertEquals("FOOTBALL:arsenal", Sport.teamKeyOf(Sport.teamCategoryId("FOOTBALL:arsenal")))
    }
}
