package dev.jbos.tv

import dev.jbos.data.repo.TraktSignIn
import dev.jbos.data.repo.WatchItem
import dev.jbos.data.store.TraktSession
import dev.jbos.tv.di.AppContainer
import dev.jbos.xtream.trakt.ScrobbleAction
import dev.jbos.xtream.trakt.TraktClient
import dev.jbos.xtream.trakt.TraktTokens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** Trakt (TODO 26) against a fake Trakt: signing in, and telling it what is watched, per profile. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TraktTest {
    private data class Call(val path: String, val body: String, val auth: String?)

    private lateinit var container: AppContainer
    private val calls: MutableList<Call> = Collections.synchronizedList(mutableListOf())
    /** Path (without query) -> status and body. */
    private val replies = mutableMapOf<String, Pair<Int, String>>()

    private val fakeTrakt = Interceptor { chain ->
        val req = chain.request()
        val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
        calls += Call(req.url.encodedPath + (req.url.encodedQuery?.let { "?$it" } ?: ""), body, req.header("Authorization"))
        val (code, reply) = replies[req.url.encodedPath] ?: (404 to "")
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .body(reply.toResponseBody("application/json".toMediaType())).build()
    }

    @Before fun setUp() {
        container = seededContainer()
        container.traktClient = TraktClient(
            OkHttpClient.Builder().addInterceptor(fakeTrakt).build(), "cid",
            apiUrl = "https://api.invalid", authUrl = "https://auth.invalid",
        )
        runBlocking { listOf(TEST_CREDS.accountId, "${TEST_CREDS.accountId}#p1").forEach { container.traktStore.clear(it) } }
    }

    @After fun tearDown() { container.database.close() }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            if (System.currentTimeMillis() > until) throw AssertionError("Timed out waiting for $what; calls: ${calls.map { it.path }}")
            Thread.sleep(20)
        }
    }

    private fun signIn(libraryId: String = TEST_CREDS.accountId) = runBlocking {
        container.traktStore.save(libraryId, TraktSession(TraktTokens("tok", "ref", System.currentTimeMillis() + 7 * 86_400_000L), "sam"))
    }

    @Test fun signingInShowsACodeThenSavesTheSignIn() = runBlocking {
        replies["/oauth/device/code"] = 200 to """{"device_code":"dev1","user_code":"ABCD1234","verification_url":"https://auth.trakt.tv/activate","expires_in":600,"interval":0}"""
        replies["/oauth/device/token"] = 400 to ""
        val trakt = container.traktRepository
        trakt.startSignIn()
        waitUntil("the code") { trakt.signIn.value is TraktSignIn.Waiting }
        assertEquals("ABCD1234", (trakt.signIn.value as TraktSignIn.Waiting).code)
        assertNull(trakt.connectedAs.first())

        replies["/users/settings"] = 200 to """{"user":{"username":"sam"}}"""
        replies["/oauth/device/token"] = 200 to """{"access_token":"tok","refresh_token":"ref","expires_in":604800,"created_at":${System.currentTimeMillis() / 1000}}"""
        waitUntil("the sign-in") { trakt.signIn.value == TraktSignIn.Idle }
        assertEquals("sam", trakt.connectedAs.first())
    }

    @Test fun watchingAFilmIsSentWithItsTraktIds_andTheMatchIsRemembered() {
        signIn()
        replies["/search/movie"] = 200 to """[{"type":"movie","movie":{"title":"Dune: Part Two","year":2024,"ids":{"trakt":2}}},{"type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071,"tmdb":438631}}}]"""
        replies["/scrobble/start"] = 201 to "{}"
        replies["/scrobble/stop"] = 201 to "{}"
        val trakt = container.traktRepository
        trakt.scrobble(WatchItem.Movie("4K-TOP - Dune (2021)", 2021), ScrobbleAction.START, 3.0)
        trakt.scrobble(WatchItem.Movie("4K-TOP - Dune (2021)", 2021), ScrobbleAction.STOP, 96.0)
        waitUntil("the stop") { calls.any { it.path == "/scrobble/stop" } }

        val search = calls.single { it.path.startsWith("/search/movie") }
        assertTrue("only the plain title is searched for: ${search.path}", search.path.contains("query=Dune&"))
        val start = calls.first { it.path == "/scrobble/start" }
        assertEquals("Bearer tok", start.auth)
        assertTrue(start.body, start.body.contains("\"trakt\":287071") && start.body.contains("\"progress\":3.0"))
        assertTrue("start goes before stop", calls.indexOf(start) < calls.indexOfFirst { it.path == "/scrobble/stop" })
    }

    @Test fun aFilmWithATmdbIdIsFoundByIt_notByTitle() {
        signIn()
        replies["/search/tmdb/438631"] = 200 to """[{"type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071,"tmdb":438631}}}]"""
        replies["/scrobble/start"] = 201 to "{}"
        container.traktRepository.scrobble(WatchItem.Movie("4K-TOP - Dune (2021)", 2021, tmdbId = 438631), ScrobbleAction.START, 3.0)
        waitUntil("the start") { calls.any { it.path == "/scrobble/start" } }
        assertTrue(calls.any { it.path == "/search/tmdb/438631?type=movie" })
        assertTrue("no title search", calls.none { it.path.startsWith("/search/movie") })
        assertTrue(calls.single { it.path == "/scrobble/start" }.body.contains("\"trakt\":287071"))
    }

    @Test fun aShowWithATmdbIdIsFoundByIt() {
        signIn()
        replies["/search/tmdb/60625"] = 200 to """[{"type":"show","show":{"title":"Rick and Morty","year":2013,"ids":{"trakt":69293,"tmdb":60625}}}]"""
        replies["/scrobble/pause"] = 201 to "{}"
        container.traktRepository.scrobble(WatchItem.Episode("EN - Rick and Morty (2013) (US)", 2013, 1, 1, showTmdbId = 60625), ScrobbleAction.PAUSE, 7.0)
        waitUntil("the pause") { calls.any { it.path == "/scrobble/pause" } }
        assertTrue(calls.any { it.path == "/search/tmdb/60625?type=show" })
        assertTrue("no title search", calls.none { it.path.startsWith("/search/show") })
    }

    @Test fun anEpisodeIsSentAsShowSeasonAndNumber() {
        signIn()
        replies["/search/show"] = 200 to """[{"type":"show","show":{"title":"Rick and Morty","year":2013,"ids":{"trakt":69293}}}]"""
        replies["/scrobble/pause"] = 201 to "{}"
        container.traktRepository.scrobble(WatchItem.Episode("EN - Rick and Morty (2013) (US)", 2013, 7, 5), ScrobbleAction.PAUSE, 40.0)
        waitUntil("the pause") { calls.any { it.path == "/scrobble/pause" } }
        val body = calls.single { it.path == "/scrobble/pause" }.body
        assertTrue(body, body.contains("\"show\"") && body.contains("\"trakt\":69293") && body.contains("\"season\":7") && body.contains("\"number\":5"))
    }

    @Test fun forgettingAShowTakesOnlyItsEpisodesOffTraktsPausedList() {
        signIn()
        replies["/search/show"] = 200 to """[{"type":"show","show":{"title":"Rick and Morty","year":2013,"ids":{"trakt":69293}}}]"""
        replies["/sync/playback"] = 200 to """[
            {"id":11,"progress":7.0,"paused_at":"2026-12-21T13:10:41.000Z","type":"episode","episode":{"season":1,"number":1},"show":{"title":"Rick and Morty","year":2013,"ids":{"trakt":69293}}},
            {"id":12,"progress":1.0,"paused_at":"2026-12-21T12:55:00.000Z","type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071}}},
            {"id":13,"progress":40.0,"paused_at":"2026-12-20T20:00:00.000Z","type":"episode","episode":{"season":7,"number":5},"show":{"title":"Rick and Morty","year":2013,"ids":{"trakt":69293}}}
        ]"""
        replies["/sync/playback/11"] = 204 to ""
        replies["/sync/playback/13"] = 204 to ""
        container.traktRepository.forgetProgress("show", "EN - Rick and Morty (2013) (US)", 2013)
        waitUntil("both removals") { calls.count { it.path.startsWith("/sync/playback/") } == 2 }
        Thread.sleep(200)
        assertEquals(listOf("/sync/playback/11", "/sync/playback/13"), calls.map { it.path }.filter { it.startsWith("/sync/playback/") })
    }

    @Test fun pausedOnTrakt_comesIntoContinueWatching_unlessJbosHasANewerPlace() = runBlocking {
        signIn()
        val now = System.currentTimeMillis()
        fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()
        // JBOS's own place in Action Movie 4 is newer than Trakt's: it stays.
        container.libraryRepository.savePosition(5004L, 30 * 60_000L, 100 * 60_000L, now - 60_000)
        replies["/sync/playback"] = 200 to """[
            {"id":1,"progress":40.0,"paused_at":"${iso(now - 3_600_000)}","type":"movie","movie":{"title":"Action Movie 3","year":2013,"runtime":100,"ids":{"trakt":3}}},
            {"id":2,"progress":50.0,"paused_at":"${iso(now - 7_200_000)}","type":"episode","episode":{"season":1,"number":2,"runtime":60},"show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}},
            {"id":3,"progress":20.0,"paused_at":"${iso(now - 9_000_000)}","type":"episode","episode":{"season":1,"number":1},"show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}},
            {"id":4,"progress":90.0,"paused_at":"${iso(now - 120_000)}","type":"movie","movie":{"title":"Action Movie 4","year":2014,"runtime":100,"ids":{"trakt":4}}},
            {"id":5,"progress":50.0,"paused_at":"${iso(now - 60_000)}","type":"movie","movie":{"title":"Not On This Provider","year":2020,"runtime":100,"ids":{"trakt":5}}}
        ]"""
        val episodes = (1..3).map { n -> dev.jbos.domain.Episode(8000L + n, 7001L, 1, n, "Episode $n", "mp4", 3000, null, null) }
        val import = dev.jbos.data.repo.TraktPlaybackImport(
            container.traktRepository, container.catalogRepository, container.libraryRepository, container.profileRepository,
            episodesOf = { if (it == 7001L) episodes else emptyList() },
        )
        assertEquals(2, import.run())

        // The film, 40 % of Trakt's 100 minutes in, saved as of when it was paused.
        assertEquals(dev.jbos.domain.ResumePoint(40 * 60_000L, 100 * 60_000L), container.libraryRepository.resumePoint(5003L))
        // The show carries on from its most recent episode, 50 % of the provider's 50 minutes.
        val progress = container.libraryRepository.seriesProgress(7001L).first()!!
        assertEquals(8002L, progress.episodeId)
        assertEquals(25 * 60_000L, progress.positionMs)
        // JBOS's newer place wins.
        assertEquals(30 * 60_000L, container.libraryRepository.resumePoint(5004L)!!.positionMs)
        // Only the Trakt calls a sign-in needs; nothing is sent back.
        assertTrue(calls.none { it.path.startsWith("/scrobble") || it.path.startsWith("/sync/playback/") })
        // Not again for a while.
        assertEquals(0, import.run())
    }

    @Test fun aProfileThatIsntSignedInSendsNothing() = runBlocking {
        signIn() // Household only
        val sam = container.profileRepository.add("Sam")!!
        container.profileRepository.switchTo(sam.id)
        assertNull(container.traktRepository.connectedAs.first())
        container.traktRepository.scrobble(WatchItem.Movie("Dune", 2021), ScrobbleAction.START, 1.0)
        Thread.sleep(300)
        assertEquals(emptyList<Call>(), calls.toList())
    }

    @Test fun aNoLongerValidSignInIsDropped() = runBlocking {
        runBlocking { container.traktStore.save(TEST_CREDS.accountId, TraktSession(TraktTokens("old", "ref", System.currentTimeMillis() - 1), null)) }
        replies["/oauth/token"] = 400 to """{"error":"invalid_grant"}"""
        container.traktRepository.scrobble(WatchItem.Movie("Dune", 2021), ScrobbleAction.START, 1.0)
        waitUntil("the refresh") { calls.any { it.path == "/oauth/token" } }
        waitUntil("signing out") { runBlocking { container.traktRepository.connectedAs.first() == null } }
        assertTrue(calls.none { it.path.startsWith("/scrobble") })
    }
}
