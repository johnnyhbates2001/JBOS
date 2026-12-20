package dev.jbos.xtream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ShortEpgParserTest {
    @Test
    fun `decodes base64 titles and sorts by start`() {
        val json = """
            {"epg_listings":[
              {"title":"Q2Fmw6kg4oCUIGxpdmU=","description":"","start_timestamp":"1704106800","stop_timestamp":"1704110400","channel_id":"nn.uk"},
              {"title":"QnJlYWtmYXN0IE5ld3M=","description":"SGVhZGxpbmVzIGFuZCB3ZWF0aGVyLg==","start_timestamp":1704103200,"stop_timestamp":1704106800,"channel_id":"nn.uk"}
            ]}
        """.trimIndent()
        val list = XtreamParser.parseShortEpg(json)
        assertEquals(listOf("Breakfast News", "Café — live"), list.map { it.title })
        assertEquals("Headlines and weather.", list[0].description)
        assertNull(list[1].description)
        assertEquals(1704103200_000L, list[0].startEpochMs)
        assertEquals("nn.uk", list[0].channelId)
    }

    @Test
    fun `keeps plain text titles and drops listings without times`() {
        val json = """
            {"epg_listings":[
              {"title":"Match of the Day","start_timestamp":"1704103200","stop_timestamp":"1704106800"},
              {"title":"No times"},
              {"title":"Backwards","start_timestamp":"1704106800","stop_timestamp":"1704103200"}
            ]}
        """.trimIndent()
        assertEquals(listOf("Match of the Day"), XtreamParser.parseShortEpg(json).map { it.title })
    }

    @Test
    fun `empty listings and odd shapes give an empty list`() {
        assertEquals(emptyList<XtreamEpgListing>(), XtreamParser.parseShortEpg("""{"epg_listings":[]}"""))
        assertEquals(emptyList<XtreamEpgListing>(), XtreamParser.parseShortEpg("""[]"""))
        assertThrows<XtreamException.Parse> { XtreamParser.parseShortEpg("<html>") }
    }
}
