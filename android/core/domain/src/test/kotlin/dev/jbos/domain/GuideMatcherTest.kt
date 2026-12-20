package dev.jbos.domain

import dev.jbos.domain.rules.GuideMatcher
import dev.jbos.domain.rules.GuideMatcher.Channel
import dev.jbos.domain.rules.GuideMatcher.FeedChannel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Channel names as real catalogs write them, against typical XMLTV feeds. */
class GuideMatcherTest {
    private val feed = listOf(
        FeedChannel("SkySpMainEv.uk", "Sky Sports Main Event"),
        FeedChannel("BBCOne.uk", "BBC One"),
        FeedChannel("BBCOneHD.uk", "BBC One HD"), // a second id for the same name: ambiguous
        FeedChannel("ITV1.uk", "ITV1"),
        FeedChannel("Channel4.uk", null), // no display name: only its id can match
        FeedChannel("SkyOnePlus1.uk", "Sky One +1"),
        FeedChannel("SkyOne.uk", "Sky One"),
    )

    @Test fun cleansTagsAndQualities() {
        assertEquals("sky sports main event", GuideMatcher.cleanName("UK: Sky Sports Main Event FHD"))
        assertEquals("sky sports main event", GuideMatcher.cleanName("UK | SKY SPORTS MAIN EVENT ᴴᴰ RAW"))
        assertEquals("itv1", GuideMatcher.cleanName("[UK] ITV1 HEVC"))
        assertEquals("sky one 1", GuideMatcher.cleanName("UK - Sky One +1"))
    }

    @Test fun matchesUniqueNames() {
        val result = GuideMatcher.match(
            listOf(
                Channel(1, "UK: Sky Sports Main Event FHD"),
                Channel(2, "UK | ITV1 HD"),
                Channel(3, "UK: Channel 4"), // matched by the id stem
                Channel(4, "UK: Sky One"),
                Channel(5, "UK: Sky One +1"), // +1 channels stay separate
            ),
            feed,
        )
        assertEquals(mapOf(1L to "SkySpMainEv.uk", 2L to "ITV1.uk", 3L to "Channel4.uk", 4L to "SkyOne.uk", 5L to "SkyOnePlus1.uk"), result)
    }

    @Test fun neverGuessesBetweenTwo() {
        // "BBC One" and "BBC One HD" both clean to "bbc one": two ids, so no match.
        assertEquals(emptyMap<Long, String>(), GuideMatcher.match(listOf(Channel(1, "UK: BBC One")), feed))
        // Unknown channels stay unmatched.
        assertEquals(emptyMap<Long, String>(), GuideMatcher.match(listOf(Channel(2, "DE: Das Erste")), feed))
    }

    @Test fun wordOrderDoesNotMatter() {
        val result = GuideMatcher.match(listOf(Channel(1, "Main Event Sky Sports")), feed)
        assertEquals(mapOf(1L to "SkySpMainEv.uk"), result)
    }
}
