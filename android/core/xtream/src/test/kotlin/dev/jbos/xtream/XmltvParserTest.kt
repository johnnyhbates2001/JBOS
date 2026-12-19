package dev.jbos.xtream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.kxml2.io.KXmlParser
import java.time.Instant

class XmltvParserTest {
    private val parser = XmltvParser { KXmlParser() }

    @Test
    fun `streams channels and programmes`() {
        val channels = mutableListOf<XmltvChannel>()
        val programmes = mutableListOf<XmltvProgramme>()
        parser.parse(Fixtures.stream("epg_sample.xml"), onChannel = { channels += it }, onProgramme = { programmes += it })

        assertEquals(listOf("demonews.uk", "demosport.uk"), channels.map { it.id })
        assertEquals("Demo News", channels[0].displayName) // first display-name wins
        assertEquals("http://img.example.test/news.png", channels[0].iconUrl)

        assertEquals(3, programmes.size) // the one with a broken time is skipped
        val first = programmes[0]
        assertEquals("Morning News", first.title)
        assertEquals("Fictional headlines & weather.", first.description)
        assertEquals(Instant.parse("2024-12-19T09:00:00Z").toEpochMilli(), first.startEpochMs)
        assertNull(programmes[1].description)
        // +0100 offset: 10:00 local = 09:00Z
        assertEquals(Instant.parse("2024-12-19T09:00:00Z").toEpochMilli(), programmes[1].startEpochMs)
        assertEquals("Match Day", programmes[2].title)
    }

    @Test
    fun `channel filter skips other programmes`() {
        val programmes = mutableListOf<XmltvProgramme>()
        parser.parse(Fixtures.stream("epg_sample.xml"), channelFilter = { it == "demosport.uk" }) { programmes += it }
        assertEquals(listOf("Match Day"), programmes.map { it.title })
    }

    @Test
    fun `time parsing handles offsets and missing parts`() {
        assertEquals(Instant.parse("2024-12-19T09:00:00Z").toEpochMilli(), XmltvParser.parseTime("20241219090000 +0000"))
        assertEquals(Instant.parse("2024-12-19T14:00:00Z").toEpochMilli(), XmltvParser.parseTime("20241219090000 -0500"))
        assertEquals(Instant.parse("2024-12-19T09:00:00Z").toEpochMilli(), XmltvParser.parseTime("202412190900"))
        assertNull(XmltvParser.parseTime("garbage"))
        assertNull(XmltvParser.parseTime(null))
    }
}
