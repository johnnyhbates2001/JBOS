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

    @Test fun watchedElsewhere_movesContinueWatchingOn_andTicksTheShowPage() = runBlocking {
        signIn()
        val now = System.currentTimeMillis()
        fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()
        // Half-way through Action Movie 5 here, then finished elsewhere: the old place goes.
        container.libraryRepository.savePosition(5005L, 30 * 60_000L, 100 * 60_000L, now - 7_200_000)
        // Action Movie 6 was finished elsewhere before JBOS's own, newer place: that stays.
        container.libraryRepository.savePosition(5006L, 30 * 60_000L, 100 * 60_000L, now - 60_000)
        replies["/sync/playback"] = 200 to "[]"
        replies["/sync/history"] = 200 to """[
            {"id":1,"watched_at":"${iso(now - 3_600_000)}","type":"episode","episode":{"season":1,"number":2},"show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}},
            {"id":2,"watched_at":"${iso(now - 5_000_000)}","type":"episode","episode":{"season":1,"number":1},"show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}},
            {"id":3,"watched_at":"${iso(now - 3_600_000)}","type":"movie","movie":{"title":"Action Movie 5","year":2015,"ids":{"trakt":5}}},
            {"id":4,"watched_at":"${iso(now - 3_600_000)}","type":"movie","movie":{"title":"Action Movie 6","year":2016,"ids":{"trakt":6}}}
        ]"""
        val episodes = (1..3).map { n -> dev.jbos.domain.Episode(8000L + n, 7001L, 1, n, "Episode $n", "mp4", 3000, null, null) }
        val import = dev.jbos.data.repo.TraktPlaybackImport(
            container.traktRepository, container.catalogRepository, container.libraryRepository, container.profileRepository,
            episodesOf = { if (it == 7001L) episodes else emptyList() },
        )
        assertEquals(2, import.run())
        assertTrue("only recent history is asked for", calls.single { it.path.startsWith("/sync/history") }.path.contains("start_at="))
        assertNull(container.libraryRepository.resumePoint(5005L))
        assertEquals(30 * 60_000L, container.libraryRepository.resumePoint(5006L)!!.positionMs)
        // The film finished elsewhere gets its tick; the one being watched again here since doesn't.
        val ticked = container.libraryRepository.watchedMovieIds().first()
        assertTrue("finished elsewhere: ticked", 5005L in ticked)
        assertTrue("watched again here since: no tick", 5006L !in ticked)
        // The latest episode is done, so the show's next one is up.
        val progress = container.libraryRepository.seriesProgress(7001L).first()!!
        assertEquals(8002L, progress.episodeId)
        assertTrue(progress.resumePoint.fraction >= 0.95f)

        // Opening the show's page ticks what Trakt says was watched, wherever.
        replies["/search/show"] = 200 to """[{"type":"show","show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}}]"""
        replies["/shows/71/progress/watched"] = 200 to """{"seasons":[{"number":1,"episodes":[
            {"number":1,"completed":true,"last_watched_at":"${iso(now - 5_000_000)}"},{"number":3,"completed":false}]}]}"""
        val series = container.catalogRepository.seriesItem(7001L)!!
        val details = dev.jbos.domain.SeriesDetails(series, null, null, null, null, null, emptyList(), episodes)
        assertEquals(1, import.tickFromTrakt(details))
        assertEquals(setOf(8001L, 8002L), container.libraryRepository.watchedEpisodeIds().first())
        assertTrue(calls.none { it.path.startsWith("/sync/history/remove") || it.path == "/scrobble/stop" })
    }

    @Test fun tickingAnEpisodeByHand_isSentToTrakt() {
        signIn()
        replies["/search/show"] = 200 to """[{"type":"show","show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}}]"""
        replies["/sync/history"] = 201 to "{}"
        replies["/sync/history/remove"] = 200 to "{}"
        val item = WatchItem.Episode("Drama Series 1", 2021, 1, 2)
        container.traktRepository.setEpisodeWatched(item, true)
        container.traktRepository.setEpisodeWatched(item, false)
        waitUntil("the untick") { calls.any { it.path == "/sync/history/remove" } }
        val add = calls.single { it.path == "/sync/history" }.body
        assertTrue(add, add.contains("\"trakt\":71") && add.contains("\"seasons\":[{\"number\":1") && add.contains("\"number\":2") && add.contains("watched_at"))
        assertTrue(calls.indexOfFirst { it.path == "/sync/history" } < calls.indexOfFirst { it.path == "/sync/history/remove" })
    }

    @Test fun tickingAFilmByHand_isSentToTrakt() {
        signIn()
        replies["/search/movie"] = 200 to """[{"type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071}}}]"""
        replies["/sync/history"] = 201 to "{}"
        replies["/sync/history/remove"] = 200 to "{}"
        val film = WatchItem.Movie("EN - Dune (2021)", 2021)
        container.traktRepository.setMovieWatched(film, true)
        container.traktRepository.setMovieWatched(film, false)
        waitUntil("the untick") { calls.any { it.path == "/sync/history/remove" } }
        val add = calls.single { it.path == "/sync/history" }.body
        assertTrue(add, add.contains("\"movies\"") && add.contains("\"trakt\":287071") && add.contains("watched_at"))
        val remove = calls.single { it.path == "/sync/history/remove" }.body
        assertTrue(remove, remove.contains("\"trakt\":287071") && !remove.contains("watched_at"))
    }

    @Test fun tickingASeason_isOneRequest() {
        signIn()
        replies["/search/show"] = 200 to """[{"type":"show","show":{"title":"Drama Series 1","year":2021,"ids":{"trakt":71}}}]"""
        replies["/sync/history"] = 201 to "{}"
        // Season 1 and the start of season 2: one post with every episode, not one each.
        val items = (1..6).map { WatchItem.Episode("Drama Series 1", 2021, 1, it) } + (1..3).map { WatchItem.Episode("Drama Series 1", 2021, 2, it) }
        container.traktRepository.setEpisodesWatched(items, true)
        waitUntil("the tick") { calls.any { it.path == "/sync/history" } }
        Thread.sleep(300)
        val add = calls.single { it.path == "/sync/history" }.body
        assertTrue(add, add.contains("\"trakt\":71") && add.contains("{\"number\":1,\"episodes\"") && add.contains("{\"number\":2,\"episodes\""))
        assertEquals(9, Regex("watched_at").findAll(add).count())
    }

    @Test fun thumbsAreTraktRatings_andTheQuestionIsOnlyForUnrated() = runBlocking {
        signIn()
        replies["/search/movie"] = 200 to """[{"type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071}}}]"""
        replies["/sync/ratings/movies"] = 200 to """[{"rated_at":"2026-01-01T00:00:00.000Z","rating":9,"type":"movie","movie":{"title":"Dune","year":2021,"ids":{"trakt":287071}}}]"""
        replies["/sync/ratings"] = 201 to "{}"
        replies["/sync/ratings/remove"] = 200 to "{}"
        val trakt = container.traktRepository
        assertEquals(dev.jbos.data.repo.Thumb.UP, trakt.thumbOf("movie", "EN - Dune (2021)", 2021, null))

        // Already rated: no question.
        trakt.askToRate(dev.jbos.data.repo.RatePrompt("movie", 5001L, "EN - Dune (2021)", 2021, null))
        assertNull(trakt.ratePrompt.value)

        trakt.rate("movie", "EN - Dune (2021)", 2021, null, dev.jbos.data.repo.Thumb.DOWN)
        trakt.rate("movie", "EN - Dune (2021)", 2021, null, null)
        waitUntil("the removal") { calls.any { it.path == "/sync/ratings/remove" } }
        val rated = calls.single { it.path == "/sync/ratings" }.body
        assertTrue(rated, rated.contains("\"rating\":3") && rated.contains("\"trakt\":287071"))
        // Not rated any more: now it asks.
        trakt.askToRate(dev.jbos.data.repo.RatePrompt("movie", 5001L, "EN - Dune (2021)", 2021, null))
        assertEquals(5001L, trakt.ratePrompt.value?.contentId)
        trakt.clearRatePrompt()
        assertNull(trakt.ratePrompt.value)
    }

    @Test fun theQuestionComesNearTheEnd() {
        val nearlyDone = dev.jbos.tv.ui.player.PlayerViewModel.Companion::nearlyDone
        val film = 120 * 60_000L
        assertTrue(nearlyDone(111 * 60_000L, film)) // the last 10 minutes
        assertTrue(!nearlyDone(100 * 60_000L, film))
        val epic = 200 * 60_000L
        assertTrue(nearlyDone(181 * 60_000L, epic)) // past 90 %, before the last 10 minutes
        assertTrue(!nearlyDone(2 * 60_000L, 8 * 60_000L)) // a short video, barely started
    }

    @Test fun watchingOnHousehold_countsForEveryoneSignedIn() = runBlocking {
        signIn() // Household: "tok"
        val sam = container.profileRepository.add("Sam")!!
        val alex = container.profileRepository.add("Alex")!! // not signed in
        container.traktStore.save(dev.jbos.domain.rules.Profiles.libraryId(TEST_CREDS.accountId, sam.id),
            TraktSession(TraktTokens("samtok", "ref", System.currentTimeMillis() + 7 * 86_400_000L), "sam"))
        replies["/search/tmdb/329865"] = 200 to """[{"type":"movie","movie":{"title":"Arrival","year":2016,"ids":{"trakt":200000,"tmdb":329865}}}]"""
        replies["/scrobble/stop"] = 201 to "{}"
        container.traktRepository.scrobble(WatchItem.Movie("Arrival", 2016, tmdbId = 329865), ScrobbleAction.STOP, 96.0)
        waitUntil("both stops") { calls.count { it.path == "/scrobble/stop" } == 2 }
        assertEquals(listOf("Bearer tok", "Bearer samtok"), calls.filter { it.path == "/scrobble/stop" }.map { it.auth })

        // Watching on Sam's own profile is Sam's alone.
        calls.clear()
        container.profileRepository.switchTo(sam.id)
        container.traktRepository.scrobble(WatchItem.Movie("Arrival", 2016, tmdbId = 329865), ScrobbleAction.STOP, 96.0)
        waitUntil("the stop") { calls.any { it.path == "/scrobble/stop" } }
        Thread.sleep(300)
        assertEquals(listOf("Bearer samtok"), calls.filter { it.path == "/scrobble/stop" }.map { it.auth })
        assertTrue(alex.name == "Alex")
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
