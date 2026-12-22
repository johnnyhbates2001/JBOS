package dev.jbos.xtream

import dev.jbos.xtream.opensubtitles.MovieHash
import dev.jbos.xtream.opensubtitles.OpenSubtitlesClient
import dev.jbos.xtream.opensubtitles.OpenSubtitlesLoginException
import dev.jbos.xtream.opensubtitles.OpenSubtitlesParser
import dev.jbos.xtream.opensubtitles.SubtitleFile
import dev.jbos.xtream.opensubtitles.SubtitleQuery
import dev.jbos.xtream.opensubtitles.SubtitleQuotaException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** OpenSubtitles lookups, with made-up answers in its format. */
class OpenSubtitlesClientTest {
    private val server = MockWebServer()
    private val base = server.url("/api/v1").toString()
    private val client = OpenSubtitlesClient(OkHttpClient(), "test-key", "JBOS v0", base)

    @AfterEach fun tearDown() = server.shutdown()

    private val results = """
        {"total_count":2,"data":[
          {"id":"1","attributes":{"language":"en","download_count":900,"hearing_impaired":false,"from_trusted":true,"foreign_parts_only":false,
           "ai_translated":false,"machine_translated":false,"moviehash_match":false,"files":[{"file_id":111,"file_name":"a.srt"}]}},
          {"id":"2","attributes":{"language":"en","download_count":50,"hearing_impaired":true,"from_trusted":false,"foreign_parts_only":false,
           "ai_translated":false,"machine_translated":false,"moviehash_match":true,"files":[{"file_id":222,"file_name":"b.srt"}]}}
        ]}
    """.trimIndent()

    @Test fun episodeSearch_sendsTheShowIdAndNumbers_inAlphabeticalOrder() = runTest {
        server.enqueue(MockResponse().setBody(results))
        val files = client.search(SubtitleQuery(episode = true, tmdbId = 42, title = "Made Up", season = 2, episodeNumber = 3, movieHash = "00ff00ff00ff00ff"))
        assertEquals(listOf(111L, 222L), files.map { it.fileId })
        val request = server.takeRequest()
        assertEquals(
            "/api/v1/subtitles?episode_number=3&languages=en&moviehash=00ff00ff00ff00ff&parent_tmdb_id=42&season_number=2&type=episode",
            request.path,
        )
        assertEquals("test-key", request.getHeader("Api-Key"))
        assertEquals("JBOS v0", request.getHeader("User-Agent"))
    }

    @Test fun filmSearch_withoutIds_sendsTheTitleAndYear() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        assertEquals(emptyList<SubtitleFile>(), client.search(SubtitleQuery(episode = false, title = "Made Up Film", year = 2020)))
        assertEquals("/api/v1/subtitles?languages=en&query=made%20up%20film&type=movie&year=2020", server.takeRequest().path)
    }

    @Test fun download_asksForALink_thenFetchesIt_withTheSession() = runTest {
        val link = server.url("/files/abc.srt").toString()
        server.enqueue(MockResponse().setBody("""{"link":"$link","file_name":"abc.srt","requests":1,"remaining":19}"""))
        server.enqueue(MockResponse().setBody("1\n00:00:01,000 --> 00:00:02,000\nHello\n"))
        val bytes = client.download(111, token = "session-token")
        assertTrue(String(bytes).contains("Hello"))
        val ask = server.takeRequest()
        assertEquals("/api/v1/download", ask.path)
        assertEquals("Bearer session-token", ask.getHeader("Authorization"))
        assertTrue(ask.body.readUtf8().contains("\"file_id\":111"))
        assertEquals("/files/abc.srt", server.takeRequest().path)
    }

    @Test fun download_overTheDailyLimit_saysSo() = runTest {
        server.enqueue(MockResponse().setResponseCode(406).setBody("""{"requests":6,"remaining":-1,"message":"limit","reset_time":"11 hours"}"""))
        val e = assertThrows<SubtitleQuotaException> { client.download(111) }
        assertEquals("11 hours", e.resetTime)
    }

    @Test fun login_returnsTheToken_orRefuses() = runTest {
        server.enqueue(MockResponse().setBody("""{"user":{"allowed_downloads":20},"base_url":"vip.example","token":"t0k","status":200}"""))
        val login = client.login("someone", "secret")
        assertEquals("t0k", login.token)
        assertEquals("vip.example", login.apiHost)
        assertEquals(20, login.allowedDownloads)
        server.takeRequest()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Error, invalid username/password combination"}"""))
        assertThrows<OpenSubtitlesLoginException> { client.login("someone", "wrong") }
    }

    @Test fun best_prefersPeople_thenThisCopy_thenTrusted_thenMostDownloaded() {
        fun f(id: Long, downloads: Int = 0, hi: Boolean = false, trusted: Boolean = false, machine: Boolean = false, foreign: Boolean = false, hash: Boolean = false) =
            SubtitleFile(id, "en", downloads, hi, trusted, machine, foreign, hash)
        assertEquals(2L, OpenSubtitlesParser.best(listOf(f(1, downloads = 900, trusted = true), f(2, downloads = 5, hash = true)))?.fileId)
        assertEquals(1L, OpenSubtitlesParser.best(listOf(f(1, downloads = 10), f(2, downloads = 900, machine = true, hash = true)))?.fileId)
        assertEquals(2L, OpenSubtitlesParser.best(listOf(f(1, downloads = 900, foreign = true), f(2)))?.fileId)
        assertEquals(1L, OpenSubtitlesParser.best(listOf(f(1, downloads = 10, trusted = true), f(2, downloads = 900)))?.fileId)
        assertEquals(1L, OpenSubtitlesParser.best(listOf(f(1, downloads = 10), f(2, downloads = 900, hi = true)))?.fileId)
        assertNull(OpenSubtitlesParser.best(emptyList()))
    }

    @Test fun movieHash_isTheSizePlusTheSumsOfBothEnds() {
        val size = 300_000L
        val file = ByteArray(size.toInt()) { (it * 31 + 7).toByte() }
        val head = file.copyOfRange(0, MovieHash.CHUNK)
        val tail = file.copyOfRange(file.size - MovieHash.CHUNK, file.size)
        fun sum(b: ByteArray): Long {
            val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
            var t = 0L
            while (buf.hasRemaining()) t += buf.get()
            return t
        }
        assertEquals("%016x".format(size + sum(head) + sum(tail)), MovieHash.of(size, head, tail))
        assertNull(MovieHash.of(1_000, ByteArray(1_000), ByteArray(1_000)))
    }

    @Test fun movieHash_readsBothEndsWithRanges() = runTest {
        val size = 200_000
        val file = ByteArray(size) { (it % 251).toByte() }
        val head = file.copyOfRange(0, MovieHash.CHUNK)
        val tail = file.copyOfRange(size - MovieHash.CHUNK, size)
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-65535/$size").setBody(Buffer().write(head)))
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes ${size - 65536}-${size - 1}/$size").setBody(Buffer().write(tail)))
        assertEquals(MovieHash.of(size.toLong(), head, tail), MovieHash.fetch(OkHttpClient(), server.url("/movie/x.mkv").toString()))
        assertEquals("bytes=0-65535", server.takeRequest().getHeader("Range"))
        assertEquals("bytes=${size - 65536}-${size - 1}", server.takeRequest().getHeader("Range"))
        // A server that ignores ranges: no hash.
        server.enqueue(MockResponse().setBody("whole file"))
        assertNull(MovieHash.fetch(OkHttpClient(), server.url("/live/x.ts").toString()))
    }
}
