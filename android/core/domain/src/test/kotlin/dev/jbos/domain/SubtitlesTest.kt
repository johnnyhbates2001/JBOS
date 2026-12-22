package dev.jbos.domain

import dev.jbos.domain.rules.SubtitleCues
import dev.jbos.domain.rules.SubtitleLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SubtitlesTest {
    private val srt = "\uFEFF1\r\n00:00:01,000 --> 00:00:03,500\r\nHello there.\r\n<i>Second line</i>\r\n\r\n" +
        "2\r\n00:00:05,000 --> 00:00:06,000\r\n<font color=\"#ffff00\">Yellow</font> words\r\n\r\n" +
        "3\n00:01:00.25 --> 00:01:02,000\nNo blank line after\n4\n00:01:03,000 --> 00:01:04,000\nNext block\n"

    @Test fun parsesBlocks_keepingItalics_droppingOtherTags() {
        val cues = SubtitleCues.parseSrt(srt).cues
        assertEquals(4, cues.size)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(3_500L, cues[0].endMs)
        assertEquals("Hello there.\n<i>Second line</i>", cues[0].text)
        assertEquals("Yellow words", cues[1].text)
        assertEquals(60_250L, cues[2].startMs)
        assertEquals("No blank line after", cues[2].text)
        assertEquals("Next block", cues[3].text)
    }

    @Test fun textAt_followsThePosition_andTheOffset() {
        val cues = SubtitleCues.parseSrt(srt)
        assertNull(cues.textAt(500))
        assertEquals("Yellow words", cues.textAt(5_500))
        assertNull(cues.textAt(4_000))
        // Later by 2 s: the first line is still up at 4.5 s, and nothing at 1.5 s.
        assertTrue(cues.textAt(4_500, offsetMs = 2_000)!!.startsWith("Hello"))
        assertNull(cues.textAt(1_500, offsetMs = 2_000))
        // Earlier by 1 s: the second line shows from 4 s.
        assertEquals("Yellow words", cues.textAt(4_000, offsetMs = -1_000))
    }

    @Test fun overlappingLines_showTogether() {
        val cues = SubtitleCues.parseSrt("1\n00:00:01,000 --> 00:00:05,000\nA\n\n2\n00:00:02,000 --> 00:00:03,000\nB\n")
        assertEquals("A\nB", cues.textAt(2_500))
        assertEquals("A", cues.textAt(4_000))
    }

    @Test fun languages_matchTwoAndThreeLetterTags() {
        assertTrue(SubtitleLanguage.FRENCH.matches("fre"))
        assertTrue(SubtitleLanguage.FRENCH.matches("fr-CA"))
        assertTrue(SubtitleLanguage.BRAZILIAN.matches("por"))
        assertFalse(SubtitleLanguage.ENGLISH.matches(null))
        assertEquals(SubtitleLanguage.ENGLISH, SubtitleLanguage.of("xx"))
        assertEquals(SubtitleLanguage.BRAZILIAN, SubtitleLanguage.of("pt-br"))
    }
}
