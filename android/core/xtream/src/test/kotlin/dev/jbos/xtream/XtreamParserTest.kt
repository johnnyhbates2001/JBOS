package dev.jbos.xtream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class XtreamParserTest {

    @Test
    fun `parses active account`() {
        val account = XtreamParser.parseAccount(Fixtures.text("account_active.json"))
        with(account.user) {
            assertTrue(authenticated)
            assertTrue(isActive)
            assertEquals(1767225600L, expiresAtEpochSec)
            assertEquals(2, maxConnections)
            assertEquals(0, activeConnections)
            assertFalse(isTrial)
            assertEquals(listOf("m3u8", "ts", "rtmp"), allowedOutputFormats)
        }
        assertEquals("Europe/London", account.server?.timezone)
        assertEquals("8080", account.server?.port)
    }

    @Test
    fun `parses account with inconsistent types`() {
        val account = XtreamParser.parseAccount(Fixtures.text("account_odd_types.json"))
        with(account.user) {
            assertTrue(authenticated) // "1"
            assertFalse(isActive)     // "Expired"
            assertNull(expiresAtEpochSec)
            assertTrue(isTrial)       // 1
            assertEquals(1, maxConnections) // 1.0
            assertEquals(listOf("ts"), allowedOutputFormats) // single string
        }
        assertNull(account.server) // [] instead of object
    }

    @Test
    fun `auth 0, empty body or array means invalid credentials`() {
        assertThrows<XtreamException.InvalidCredentials> { XtreamParser.parseAccount(Fixtures.text("account_auth_failed.json")) }
        assertThrows<XtreamException.InvalidCredentials> { XtreamParser.parseAccount("") }
        assertThrows<XtreamException.InvalidCredentials> { XtreamParser.parseAccount("[]") }
        assertThrows<XtreamException.InvalidCredentials> { XtreamParser.parseAccount("{}") }
    }

    @Test
    fun `html instead of json is a parse error`() {
        assertThrows<XtreamException.Parse> { XtreamParser.parseAccount("<html><body>Not found</body></html>") }
    }

    @Test
    fun `parses categories and skips entries without id`() {
        val cats = XtreamParser.parseList(Fixtures.text("live_categories.json"), XtreamParser::category)
        assertEquals(listOf("1", "2", "3"), cats.map { it.id })
        assertEquals("UK | News", cats[0].name)
        assertNull(cats[0].parentId) // parent 0 = none
        assertEquals("Unnamed", cats[2].name)
    }

    @Test
    fun `parses live streams with mixed types`() {
        val streams = XtreamParser.parseList(Fixtures.stream("live_streams.json"), XtreamParser::liveStream).toList()
        assertEquals(listOf(1001L, 1002L, 1003L), streams.map { it.streamId })

        val news = streams[0]
        assertEquals(1, news.num)
        assertEquals("demonews.uk", news.epgChannelId)
        assertEquals(1700000000L, news.addedEpochSec)
        assertTrue(news.hasArchive)
        assertEquals(7, news.archiveDurationDays)

        val sport = streams[1]
        assertEquals(2, sport.num)            // "2"
        assertNull(sport.icon)                // ""
        assertNull(sport.epgChannelId)        // null
        assertEquals("2", sport.categoryId)   // from category_ids
        assertFalse(sport.hasArchive)         // "0"

        val movies = streams[2]
        assertEquals(3, movies.num)           // 3.0
        assertNull(movies.epgChannelId)       // ""
        assertNull(movies.addedEpochSec)      // ""
    }

    @Test
    fun `parses vod streams with ratings and years`() {
        val vod = XtreamParser.parseList(Fixtures.text("vod_streams.json"), XtreamParser::vodStream)
        assertEquals(4, vod.size)
        assertEquals(7.5, vod[0].rating)
        assertEquals("mkv", vod[0].containerExtension)
        assertEquals(6.0, vod[1].rating)
        assertEquals("10", vod[1].categoryId)
        assertEquals(2021, vod[1].year)
        assertEquals("Titled Only", vod[2].name)
        assertNull(vod[2].rating)
        assertNull(vod[2].containerExtension)
        assertEquals(2015, vod[2].year)
        assertEquals(8.1, vod[3].rating) // "8,1"
    }

    @Test
    fun `top-level error object yields invalid credentials`() {
        assertThrows<XtreamException.InvalidCredentials> {
            XtreamParser.parseList(Fixtures.stream("error_object.json"), XtreamParser::liveStream).toList()
        }
    }

    @Test
    fun `object keyed by index is read as a list`() {
        val cats = XtreamParser.parseList(Fixtures.text("keyed_object_list.json"), XtreamParser::category)
        assertEquals(listOf("Keyed A", "Keyed B"), cats.map { it.name })
    }

    @Test
    fun `empty body, empty object and BOM are handled`() {
        assertTrue(XtreamParser.parseList("", XtreamParser::category).isEmpty())
        assertTrue(XtreamParser.parseList("   ", XtreamParser::category).isEmpty())
        assertTrue(XtreamParser.parseList("{}", XtreamParser::category).isEmpty())
        assertTrue(XtreamParser.parseList("[]", XtreamParser::category).isEmpty())
        val withBom = "\uFEFF[{\"category_id\":\"1\",\"category_name\":\"BOM\"}]"
        assertEquals("BOM", XtreamParser.parseList(withBom, XtreamParser::category).single().name)
    }

    @Test
    fun `parses full vod info`() {
        val info = XtreamParser.parseVodInfo(Fixtures.text("vod_info_full.json"), 2001)
        assertEquals(2001L, info.streamId)
        assertEquals("Example Movie", info.name)
        assertEquals(7080, info.durationSecs)
        assertEquals(2, info.backdropUrls.size)
        assertEquals("mkv", info.containerExtension)
        assertEquals("Director Person", info.director)
        assertEquals("2019-03-15", info.releaseDate)
        assertEquals("10", info.categoryId)
    }

    @Test
    fun `vod info with empty info array falls back to movie_data`() {
        val info = XtreamParser.parseVodInfo(Fixtures.text("vod_info_empty_info.json"), 2002)
        assertEquals("Another Film", info.name)
        assertEquals("mp4", info.containerExtension)
        assertNull(info.plot)
        assertTrue(info.backdropUrls.isEmpty())
    }

    @Test
    fun `vod info with string backdrop and mm-ss duration`() {
        val info = XtreamParser.parseVodInfo(Fixtures.text("vod_info_string_backdrop.json"), 2005)
        assertEquals(listOf("http://img.example.test/bd.jpg"), info.backdropUrls)
        assertEquals(58 * 60 + 30, info.durationSecs)
        assertEquals("http://img.example.test/cover.jpg", info.posterUrl)
    }

    @Test
    fun `vod info for unknown id is not found`() {
        assertThrows<XtreamException.NotFound> { XtreamParser.parseVodInfo("[]", 9) }
        assertThrows<XtreamException.NotFound> { XtreamParser.parseVodInfo("""{"info":[],"movie_data":[]}""", 9) }
    }

    @Test
    fun `parses series list`() {
        val series = XtreamParser.parseList(Fixtures.text("series.json"), XtreamParser::series)
        assertEquals(listOf(3001L, 3002L), series.map { it.seriesId })
        assertEquals(8.0, series[0].rating)
        assertEquals("21", series[1].categoryId)
        assertTrue(series[1].backdropUrls.isEmpty())
    }

    @Test
    fun `parses series info with episodes keyed by season, sorted`() {
        val info = XtreamParser.parseSeriesInfo(Fixtures.text("series_info_object_episodes.json"))
        assertEquals("Example Show", info.name)
        assertEquals(listOf(1, 2), info.seasons.map { it.seasonNumber })
        assertEquals(listOf(4001L, 4002L, 4003L), info.episodes.map { it.id })
        assertEquals(2700, info.episodes[0].durationSecs)
        assertEquals(45 * 60, info.episodes[2].durationSecs)
        assertNull(info.episodes[1].plot) // info: []
    }

    @Test
    fun `parses series info with episodes as array of arrays`() {
        val info = XtreamParser.parseSeriesInfo(Fixtures.text("series_info_array_episodes.json"))
        assertEquals(listOf(5001L, 5002L), info.episodes.map { it.id })
        assertEquals(listOf(1, 2), info.episodes.map { it.season })
    }

    @Test
    fun `duration parsing`() {
        assertEquals(7080, XtreamParser.parseDuration("01:58:00"))
        assertEquals(3510, XtreamParser.parseDuration("58:30"))
        assertEquals(7080, XtreamParser.parseDuration("118 min"))
        assertNull(XtreamParser.parseDuration(""))
        assertNull(XtreamParser.parseDuration("unknown"))
    }
}
