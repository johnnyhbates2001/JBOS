package dev.jbos.xtream

import dev.jbos.xtream.tvmaze.TvmazeClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** TVmaze lookups (TODO 49), with stored responses in TVmaze's format. */
class TvmazeClientTest {
    private val server = MockWebServer()
    private val client = TvmazeClient(OkHttpClient(), server.url("/").toString().trimEnd('/'))

    @AfterEach fun tearDown() = server.shutdown()

    private val search = """
        [{"score":0.9,"show":{"id":216,"name":"Rick and Morty","premiered":"2013-12-02","network":null,"externals":{"tvrage":1,"thetvdb":2,"imdb":"tt0000001"}}},
         {"score":0.7,"show":{"id":70000,"name":"Rick and Morty: The Anime","premiered":"2024-08-15","externals":{"imdb":null}}}]
    """.trimIndent()

    @Test fun findsTheShowForTheYear_sendingOnlyTheTitle() = runTest {
        server.enqueue(MockResponse().setBody(search))
        assertEquals(70000L, client.findShow("Rick and Morty", 2024)?.id)
        val request = server.takeRequest()
        assertEquals("/search/shows?q=Rick%20and%20Morty", request.path)
        server.enqueue(MockResponse().setBody(search))
        val show = client.findShow("Rick and Morty", null)
        assertEquals(216L, show?.id)
        assertEquals("tt0000001", show?.imdb) // for IntroDB
        server.enqueue(MockResponse().setBody("[]"))
        assertNull(client.findShow("Nothing", null))
    }

    @Test fun episodesSkipSpecials() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"id":1,"name":"Pilot","season":1,"number":1,"airdate":"2013-12-02"},
                    {"id":2,"name":"Special","season":1,"number":null,"airdate":"2014-01-01"},
                    {"id":3,"name":"Lawnmower Dog","season":1,"number":2,"airdate":""}]""",
            ),
        )
        val eps = client.episodes(216)
        assertEquals(listOf(1, 2), eps.map { it.number })
        assertEquals("Pilot", eps[0].name)
        assertNull(eps[1].airdate)
        assertEquals("/shows/216/episodes", server.takeRequest().path)
    }
}
