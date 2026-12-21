package dev.jbos.xtream

import dev.jbos.xtream.tmdb.TmdbBusyException
import dev.jbos.xtream.tmdb.TmdbClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** TMDB film search (TODO 43), with responses in TMDB's format. */
class TmdbClientTest {
    private val server = MockWebServer()
    private fun client(key: String) = TmdbClient(OkHttpClient(), key, server.url("/3").toString())

    @AfterEach fun tearDown() = server.shutdown()

    @Test fun searchesByTitleAndYear_withAV3Key() = runTest {
        server.enqueue(MockResponse().setBody("""{"page":1,"results":[{"id":438631,"title":"Dune","original_title":"Dune","release_date":"2021-09-15","popularity":61.5,"genre_ids":[878,12]},{"id":841,"title":"Dune","release_date":"1984-12-14","genre_ids":[28]}]}"""))
        val found = client("0123456789abcdef0123456789abcdef").searchMovies("Dune", 2021)
        assertEquals(listOf(438631L, 841L), found.map { it.id })
        assertEquals(dev.jbos.xtream.tmdb.TmdbMovie(438631, "Dune", "Dune", 2021, listOf(878, 12), 61.5), found.first())
        assertEquals(1984, found[1].year)
        val path = server.takeRequest().path!!
        assertTrue(path.startsWith("/3/search/movie?query=Dune"), path)
        assertTrue("year=2021" in path && "api_key=0123456789abcdef0123456789abcdef" in path, path)
    }

    @Test fun aReadTokenGoesInTheHeader_andNoMatchIsNull() = runTest {
        server.enqueue(MockResponse().setBody("""{"page":1,"results":[]}"""))
        val token = "eyJ" + "a".repeat(60)
        assertEquals(emptyList<Any>(), client(token).searchMovies("Nothing", null))
        val request = server.takeRequest()
        assertEquals("Bearer $token", request.getHeader("Authorization"))
        assertTrue("api_key" !in request.path!!)
    }

    @Test fun rateLimitIsReported() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        assertThrows<TmdbBusyException> { client("k".repeat(32)).searchMovies("Dune", null) }
    }
}
