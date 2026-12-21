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

    @Test fun showsAndTrending() = runTest {
        val tmdb = client("0123456789abcdef0123456789abcdef")
        server.enqueue(MockResponse().setBody("""{"results":[{"id":60625,"name":"Rick and Morty","original_name":"Rick and Morty","first_air_date":"2013-12-02","popularity":250.1,"genre_ids":[16]}]}"""))
        assertEquals(dev.jbos.xtream.tmdb.TmdbMovie(60625, "Rick and Morty", "Rick and Morty", 2013, listOf(16), 250.1), tmdb.searchShows("Rick and Morty", 2013).single())
        val path = server.takeRequest().path!!
        assertTrue(path.startsWith("/3/search/tv?query=Rick%20and%20Morty") && "first_air_date_year=2013" in path, path)

        server.enqueue(MockResponse().setBody("""{"page":1,"results":[{"id":1,"title":"A"},{"id":2,"name":"B"}]}"""))
        server.enqueue(MockResponse().setBody("""{"page":2,"results":[{"id":2,"title":"B"},{"id":3,"title":"C"}]}"""))
        assertEquals(listOf(1L, 2L, 3L), tmdb.trending("movie", pages = 2))
        assertTrue(server.takeRequest().path!!.startsWith("/3/trending/movie/week?page=1"))
        assertTrue(server.takeRequest().path!!.startsWith("/3/trending/movie/week?page=2"))
    }

    @Test fun popularityOfOneTitle_andNullWhenTmdbNoLongerHasIt() = runTest {
        val tmdb = client("0123456789abcdef0123456789abcdef")
        server.enqueue(MockResponse().setBody("""{"id":60625,"name":"Rick and Morty","popularity":312.4}"""))
        assertEquals(312.4, tmdb.popularity("tv", 60625))
        assertTrue(server.takeRequest().path!!.startsWith("/3/tv/60625?"))
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(tmdb.popularity("movie", 1))
    }

    @Test fun extras_castDirectorsRecommendationsAndArt_inOneRequest() = runTest {
        val tmdb = client("0123456789abcdef0123456789abcdef")
        server.enqueue(
            MockResponse().setBody(
                """{"id": 7, "backdrop_path": "/bd.jpg",
                   "credits": {"cast": [{"name": "Ada Marsh", "character": "Nell", "profile_path": "/ada.jpg"}, {"name": "Tomas Reyes"}],
                               "crew": [{"name": "Lena Okafor", "job": "Director"}, {"name": "Someone", "job": "Editor"}]},
                   "recommendations": {"results": [{"id": 11}, {"id": 12}]},
                   "images": {"logos": [{"file_path": "/fr.png", "iso_639_1": "fr"}, {"file_path": "/en.png", "iso_639_1": "en"}]}}""",
            ),
        )
        val extras = tmdb.extras("movie", 7)!!
        assertEquals(listOf("Ada Marsh", "Tomas Reyes"), extras.cast.map { it.name })
        assertEquals("/ada.jpg", extras.cast.first().profilePath)
        assertEquals(listOf("Lena Okafor"), extras.directors)
        assertEquals(listOf(11L, 12L), extras.recommendations)
        assertEquals("/en.png", extras.logoPath)
        assertEquals("/bd.jpg", extras.backdropPath)
        val path = server.takeRequest().path!!
        assertTrue(path.startsWith("/3/movie/7?") && "append_to_response=credits%2Crecommendations%2Cimages" in path, path)

        // Shows name their creators instead of a director.
        server.enqueue(MockResponse().setBody("""{"id": 8, "created_by": [{"name": "Pat Doe"}], "credits": {"cast": [], "crew": []}}"""))
        assertEquals(listOf("Pat Doe"), tmdb.extras("tv", 8)!!.directors)
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(tmdb.extras("movie", 9))
    }

    @Test fun rateLimitIsReported() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        assertThrows<TmdbBusyException> { client("k".repeat(32)).searchMovies("Dune", null) }
    }
}
