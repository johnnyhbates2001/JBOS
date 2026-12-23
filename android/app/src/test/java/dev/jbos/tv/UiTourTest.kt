package dev.jbos.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.jbos.data.db.SeriesEntity
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.series.SeriesDetailScreen
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.theme.JbosTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * A tour of the main screens with made-up films and shows, artwork included (the provider and
 * image hosts are answered by [FakeProvider]): screenshots in build/screenshots/tour_*, to check
 * the look of each screen without a TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class UiTourTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = seededContainer()
        container.fakeNetwork = FakeProvider
        container.titleExtrasLookup = { type, id -> fakeExtras(type, id) }
        val app = compose.activity.application
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app).components { add(OkHttpNetworkFetcherFactory(callFactory = { container.okHttpClient })) }
                .diskCachePolicy(coil3.request.CachePolicy.DISABLED).memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build(),
        )
        runBlocking { seedTour(container) }
    }

    @After fun tearDown() {
        container.fakeNetwork = null
        compose.closeDatabase(container)
    }

    private fun settle(ms: Long = 2_500) {
        compose.waitFor(ms) { false }
    }

    @Test fun home() {
        compose.showSection(container, Section.HOME)
        compose.awaitText("Continue watching", 10_000)
        settle()
        compose.screenshot("tour_1_home")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        settle(1_500)
        compose.screenshot("tour_1b_home_row")
    }

    @Test fun movies() {
        compose.showSection(container, Section.MOVIES)
        compose.awaitText("Action", 10_000)
        settle(1_000)
        repeat(4) { if ("Action" !in compose.focusedTexts()) compose.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.awaitFocusOn("Action")
        settle()
        compose.screenshot("tour_2_movies")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT) // into the posters: the categories fold away
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle()
        compose.screenshot("tour_2b_movies_grid")
    }

    @Test fun movieDetail() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { MovieDetailScreen(streamId = 6101, onPlay = { _, _ -> }, onBack = {}) }
            }
        }
        compose.awaitText("Play", 10_000, substring = true)
        settle(3_500)
        compose.screenshot("tour_3_movie")
    }

    @Test fun seriesDetail() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SeriesDetailScreen(seriesId = 7101, onPlay = { _, _, _ -> }, onBack = {}) }
            }
        }
        compose.awaitText("Season 2", 10_000, substring = true)
        settle(3_500)
        compose.screenshot("tour_4_series")
        // Down to the episodes: the focused card shows whole.
        repeat(2) { compose.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(1_500)
        compose.screenshot("tour_4c_series_episodes")
    }

    @Test fun seriesDetail_inProgress_offersPlayFromStart() {
        val details = runBlocking { container.catalogRepository.seriesDetails(7101) }
        val episode = details.firstEpisode!!
        var played: Long? = null
        runBlocking { container.libraryRepository.saveEpisodePosition(episode, 10 * 60_000L, 45 * 60_000L) }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SeriesDetailScreen(seriesId = 7101, onPlay = { _, start, _ -> played = start }, onBack = {}) }
            }
        }
        compose.awaitText("Resume ${episode.code}", 10_000)
        compose.awaitText("Play from start")
        compose.onNode(androidx.compose.ui.test.hasText("Play from start")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        check(played == 0L) { "played from $played" }
        settle(2_000)
        compose.screenshot("tour_4b_series_resume")
    }

    @Test fun episodeThatWontPlay_offersTheNextEpisode() {
        val details = runBlocking { container.catalogRepository.seriesDetails(7101) }
        val first = details.firstEpisode!!
        val route = dev.jbos.tv.ui.nav.PlayerRoute(
            dev.jbos.tv.ui.nav.PlayerKind.EPISODE, streamId = first.id, title = first.title, containerExtension = "mkv",
            seriesId = 7101, season = first.season, episodeNumber = first.number ?: -1, seriesName = details.series.name,
        )
        container.networkMonitor.forceForTest(true) // online: the stream itself is missing
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { dev.jbos.tv.ui.player.PlayerScreen(route = route, onExit = {}) }
            }
        }
        compose.awaitFocusOn("Retry", timeoutMs = 60_000) // the fake host has no streams
        compose.awaitText("Next episode", 10_000)
        compose.awaitText(first.code!!, 3_000, substring = true) // which episode it is
        compose.screenshot("tour_8_episode_error_next")
        compose.onNode(androidx.compose.ui.test.hasText("Next episode")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitFocusOn("Retry", timeoutMs = 60_000) // the next one can't play either, but it was tried
        compose.awaitText(details.nextAfter(first)!!.code!!, 5_000, substring = true)
        container.networkMonitor.forceForTest(null)
    }

    @Test fun search() {
        compose.showSection(container, Section.SEARCH)
        settle(1_000)
        compose.onNode(hasSetTextAction()).performTextReplacement("harbour")
        settle(3_000)
        compose.screenshot("tour_5_search")
    }

    @Test fun nextEpisodePopUp() {
        compose.setContent {
            JbosTheme {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(0xFF2B4A5C), androidx.compose.ui.graphics.Color(0xFF0E1418))),
                    ),
                ) {
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(48.dp),
                    ) {
                        dev.jbos.tv.ui.player.NextUpCard(
                            dev.jbos.tv.ui.player.NextUpUi(
                                title = "What the Gulls Saw", secondsLeft = 7, code = "S1 E4",
                                imageUrl = "http://img.jbos-test.invalid/still/104.png", showName = "Harbour Lights",
                            ),
                        )
                    }
                }
            }
        }
        settle(2_000)
        compose.screenshot("tour_7_next_episode")
    }

    @Test fun settings() {
        compose.showSection(container, Section.SETTINGS)
        settle(2_000)
        // Settings opens on the page last shown (Account).
        compose.awaitFocusOn("Account")
        compose.screenshot("tour_6_settings")
        // Down the pages to Live TV: moving onto a page shows it.
        repeat(6) { if ("Live TV" !in compose.focusedTexts()) compose.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.awaitFocusOn("Live TV")
        compose.awaitText("Update guide now")
        // Right goes into the page; Left comes back to its own entry, not the one level with the button.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Update guide now")
        settle(1_000)
        compose.screenshot("tour_6b_settings_live")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Live TV")
    }

    @Test fun settingsPlayback() {
        compose.showSection(container, Section.SETTINGS)
        settle(2_000)
        repeat(10) { if ("Playback" !in compose.focusedTexts()) compose.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.awaitFocusOn("Playback")
        compose.awaitText("Next episode")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(1_000)
        compose.screenshot("tour_6c_settings_playback")
        // Down to the new panels: each row of buttons is reachable.
        repeat(8) { if ("Skip button" !in compose.focusedTexts()) compose.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.awaitFocusOn("Skip button")
        settle(1_000)
        compose.screenshot("tour_6d_settings_playback_lower")
    }
}

/** Made-up films and a made-up show, as a provider would list them (tags and all). */
private suspend fun seedTour(container: AppContainer) {
    val acc = TEST_CREDS.accountId
    val films = listOf(
        "EN - The Last Lighthouse (2024)", "4K-EN - Northbound (2022)", "EN - Paper Moons (2023)", "EN - Glass Harbour (2021)",
        "EN - The Quiet Orchard (2024)", "NF - Low Tide (2023)", "EN - Saltwater Kings (2020)", "EN - Ember Road (2024)",
        "EN - A House of Sparrows (2022)", "EN - Copper Sky (2019)",
    )
    container.database.vodStreamDao().upsertAll(
        films.mapIndexed { i, name ->
            val id = 6101L + i
            VodStreamEntity(
                acc, id, name, TitleNormalizer.normalize(name), if (i == 7) null else "http://img.jbos-test.invalid/poster/$id.png", "10",
                6.8 + i * 0.1, 1_800_000_000L - i, TitleNormalizer.extractYear(name), "mkv", -10 + i, 1, TitleDedupe.key(name),
            )
        },
    )
    container.database.seriesDao().upsertAll(
        listOf(
            SeriesEntity(acc, 7101, "EN - Harbour Lights (2022) (UK)", "en harbour lights 2022 uk", "http://img.jbos-test.invalid/poster/7101.png", "20", 8.1, null, 2022, "A coastal town keeps its secrets.", "Drama, Mystery", -1, 1),
            SeriesEntity(acc, 7102, "EN - The Harbour Club (2019)", "en the harbour club 2019", "http://img.jbos-test.invalid/poster/7102.png", "20", 7.2, null, 2019, null, "Comedy", -2, 1),
        ),
    )
    // TMDB ids, so "More like this" finds the films and shows here.
    val now = System.currentTimeMillis()
    container.database.movieGenreDao().upsertAll(
        films.indices.map { i -> dev.jbos.data.db.MovieGenreEntity(acc, 6101L + i, "Drama", now, tmdbId = 900L + i, popularity = 50.0 - i) },
    )
    container.database.seriesTmdbDao().upsertAll(
        listOf(dev.jbos.data.db.SeriesTmdbEntity(acc, 7101, 950, 40.0, now), dev.jbos.data.db.SeriesTmdbEntity(acc, 7102, 951, 20.0, now)),
    )
    val lib = container.libraryRepository
    lib.savePosition(6102, 52 * 60_000L, 118 * 60_000L)
    lib.savePosition(6104, 20 * 60_000L, 101 * 60_000L)
}

/** Made-up TMDB extras: a cast (with photos), a director, recommendations among the seeded titles, a logo. */
private fun fakeExtras(type: String, id: Long): dev.jbos.xtream.tmdb.TmdbExtras {
    val people = listOf("Ada Marsh" to "Nell", "Tomas Reyes" to "Kit", "Imogen Hale" to "Ruth", "Peter Quill" to "The Keeper", "Sana Iqbal" to "Dr Lowe", "Owen Price" to "Jonah", "Mei Lin" to "Harbourmaster")
    return dev.jbos.xtream.tmdb.TmdbExtras(
        cast = people.mapIndexed { i, (name, role) -> dev.jbos.xtream.tmdb.TmdbPerson(name, role, if (i == 4) null else "/person$i.png") },
        directors = listOf(if (type == "tv") "Pat Doe" else "Lena Okafor"),
        recommendations = if (type == "tv") listOf(951L) else (901L..909L).toList(),
        logoPath = "/logo$id.png",
        backdropPath = null,
    )
}

/** Answers get_vod_info, get_series_info and image requests with made-up data. */
private object FakeProvider : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val (type, body) = when {
            url.host == "img.jbos-test.invalid" -> "image/png" to image(url.pathSegments.last().substringBefore('.'), url.pathSegments.first())
            url.host == "image.tmdb.org" && "logo" in url.encodedPath -> "image/png" to logo()
            url.host == "image.tmdb.org" -> "image/png" to image(url.pathSegments.last().substringBefore('.'), "poster")
            url.queryParameter("action") == "get_vod_info" -> "application/json" to vodInfo(url.queryParameter("vod_id")!!.toLong()).toByteArray()
            url.queryParameter("action") == "get_series_info" -> "application/json" to seriesInfo().toByteArray()
            else -> return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not found")
                .body(ByteArray(0).toResponseBody(null)).build()
        }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody(type.toMediaType())).build()
    }

    private fun vodInfo(id: Long) = """
        {"info": {"movie_image": "http://img.jbos-test.invalid/poster/$id.png",
          "backdrop_path": ["http://img.jbos-test.invalid/backdrop/$id.png"],
          "genre": "Drama, Mystery", "plot": "When the keeper of a remote lighthouse vanishes, his estranged daughter returns to the island and finds the logbook he kept for thirty years, and a light that still turns every night.",
          "cast": "Ada Marsh, Tomas Reyes, Imogen Hale, Peter Quill", "rating": "7.8", "director": "Lena Okafor",
          "releasedate": "2024-03-15", "duration_secs": "6840", "name": "The Last Lighthouse"},
         "movie_data": {"stream_id": $id, "name": "EN - The Last Lighthouse (2024)", "container_extension": "mkv", "category_id": "10"}}
    """.trimIndent()

    private fun seriesInfo(): String {
        val titles = listOf("Arrival", "The Tide Table", "Fog Bell", "What the Gulls Saw", "Low Water", "The Keeper's Son", "Night Crossing", "Harbour Lights")
        fun episodes(season: Int, count: Int) = (1..count).joinToString(",") { e ->
            """{"id": ${9100 + season * 20 + e}, "episode_num": $e, "season": $season, "container_extension": "mkv",
               "title": "EN - Harbour Lights - S0${season}E0$e - ${titles[(e - 1) % titles.size]}",
               "info": {"duration_secs": ${2700 + e * 60}, "plot": "A storm cuts the town off, and an old ferry log turns up where it shouldn't.",
                        "movie_image": "http://img.jbos-test.invalid/still/${season * 100 + e}.png"}}"""
        }
        return """
            {"seasons": [{"season_number": 1, "name": "Season 1"}, {"season_number": 2, "name": "Season 2"}, {"season_number": 3, "name": "Season 3"}],
             "info": {"name": "EN - Harbour Lights (2022) (UK)", "cover": "http://img.jbos-test.invalid/poster/7101.png",
                      "backdrop_path": ["http://img.jbos-test.invalid/backdrop/7101.png"],
                      "plot": "In a fishing town on the edge of the North Sea, a detective who left twenty years ago comes home to find the harbour lights going out one by one.",
                      "genre": "Drama, Mystery", "cast": "Ada Marsh, Tomas Reyes", "releaseDate": "2022-09-01", "rating": "8.1"},
             "episodes": {"1": [${episodes(1, 8)}], "2": [${episodes(2, 6)}], "3": [${episodes(3, 6)}]}}
        """.trimIndent()
    }

    /** A title logo: white lettering on transparent, as TMDB's logos are. */
    private fun logo(): ByteArray {
        val bitmap = Bitmap.createBitmap(900, 220, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 120f; isFakeBoldText = true; letterSpacing = 0.12f }
        Canvas(bitmap).drawText("LIGHTHOUSE", 10f, 160f, paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** A gradient picture, colours from [key]: posters tall, the rest wide. */
    private fun image(key: String, kind: String): ByteArray {
        val (w, h) = if (kind == "poster") 300 to 450 else 640 to 360
        val hue = ((key.hashCode().toLong() * 2654435761L) and 0x7fffffff).toInt() % 360
        val a = android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.55f, 0.75f))
        val b = android.graphics.Color.HSVToColor(floatArrayOf(((hue + 60) % 360).toFloat(), 0.7f, 0.25f))
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a, b, Shader.TileMode.CLAMP) })
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
