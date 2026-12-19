package dev.jbos.xtream

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class XtreamClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: XtreamClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer().apply { start() }
        val base = server.url("/").toString()
        client = XtreamClient(XtreamCredentials.create(base, "demo", "p&ss"), OkHttpClient())
    }

    @AfterEach
    fun tearDown() = server.shutdown()

    @Test
    fun `account call sends credentials as query params`() = runTest {
        server.enqueue(MockResponse().setBody(Fixtures.text("account_active.json")))
        val account = client.account()
        assertEquals(2, account.user.maxConnections)
        val req = server.takeRequest()
        assertEquals("/player_api.php", req.requestUrl!!.encodedPath)
        assertEquals("demo", req.requestUrl!!.queryParameter("username"))
        assertEquals("p&ss", req.requestUrl!!.queryParameter("password"))
        assertEquals(null, req.requestUrl!!.queryParameter("action"))
    }

    @Test
    fun `streams live streams with action and category`() = runTest {
        server.enqueue(MockResponse().setBody(Fixtures.text("live_streams.json")))
        val count = client.liveStreams(categoryId = "1") { seq -> seq.count() }
        assertEquals(3, count)
        val url = server.takeRequest().requestUrl!!
        assertEquals("get_live_streams", url.queryParameter("action"))
        assertEquals("1", url.queryParameter("category_id"))
    }

    @Test
    fun `vod info sends vod_id`() = runTest {
        server.enqueue(MockResponse().setBody(Fixtures.text("vod_info_full.json")))
        assertEquals("Example Movie", client.vodInfo(2001).name)
        assertEquals("2001", server.takeRequest().requestUrl!!.queryParameter("vod_id"))
    }

    @Test
    fun `http 403 maps to invalid credentials, 500 to http error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows<XtreamException.InvalidCredentials> { client.account() }
        server.enqueue(MockResponse().setResponseCode(500))
        val e = assertThrows<XtreamException.Http> { client.liveCategories() }
        assertEquals(500, e.code)
    }

    @Test
    fun `unreachable server maps to network error`() = runTest {
        server.shutdown()
        assertThrows<XtreamException.Network> { client.account() }
    }
}
