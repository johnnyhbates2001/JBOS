package dev.jbos.xtream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class XtreamCredentialsTest {

    @Test
    fun `normalizes common server url inputs`() {
        val n = XtreamCredentials::normalizeServerUrl
        assertEquals("http://example.test:8080", n("example.test:8080"))
        assertEquals("http://example.test:8080", n(" http://example.test:8080/ "))
        assertEquals("http://example.test:8080", n("http://example.test:8080/player_api.php?username=a&password=b"))
        assertEquals("https://example.test/sub/path", n("https://example.test/sub/path/"))
        assertEquals("http://example.test", n("http://example.test:80"))
        assertNull(n(""))
        assertNull(n("ftp://example.test"))
    }

    @Test
    fun `create trims fields and rejects bad urls`() {
        val c = XtreamCredentials.create(" example.test:8080 ", " user ", " pass ")
        assertEquals("http://example.test:8080", c.serverUrl)
        assertEquals("user", c.username)
        assertEquals("pass", c.password)
        assertEquals("example.test:8080/user", c.accountId)
        assertThrows<XtreamException.InvalidUrl> { XtreamCredentials.create("not a url ::", "u", "p") }
    }

    @Test
    fun `toString hides the password`() {
        val c = XtreamCredentials.create("example.test", "user", "s3cret")
        assertFalse(c.toString().contains("s3cret"))
    }

    @Test
    fun `stream urls encode credentials and default extensions`() {
        val urls = StreamUrlBuilder(XtreamCredentials.create("http://example.test:8080", "us er", "p@ss/word"))
        assertEquals("http://example.test:8080/live/us%20er/p@ss%2Fword/1001.ts", urls.live(1001))
        assertEquals("http://example.test:8080/live/us%20er/p@ss%2Fword/1001.m3u8", urls.live(1001, LiveFormat.HLS))
        assertEquals("http://example.test:8080/movie/us%20er/p@ss%2Fword/2001.mkv", urls.movie(2001, "mkv"))
        assertEquals("http://example.test:8080/movie/us%20er/p@ss%2Fword/2002.mp4", urls.movie(2002, ""))
        assertEquals("http://example.test:8080/series/us%20er/p@ss%2Fword/4001.mp4", urls.episode(4001, ".mp4"))
    }

    @Test
    fun `stream urls keep a base sub-path`() {
        val urls = StreamUrlBuilder(XtreamCredentials.create("https://example.test/iptv", "u", "p"))
        assertEquals("https://example.test/iptv/live/u/p/5.ts", urls.live(5))
    }

    @Test
    fun `a playlist link gives the server and the login`() {
        val f = XtreamCredentials::fromLink
        assertEquals(Triple("http://example.test:8080", "alice", "s3cret"), f("http://example.test:8080/get.php?username=alice&password=s3cret&type=m3u_plus&output=ts"))
        assertEquals(Triple("http://example.test", "alice", "s3cret"), f("example.test/player_api.php?username=alice&password=s3cret"))
        // Without both, it's just a server address.
        assertNull(f("http://example.test:8080"))
        assertNull(f("http://example.test:8080/get.php?username=alice"))
    }
}
