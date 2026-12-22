package dev.jbos.tv

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.jbos.data.log.JbosLog
import androidx.work.Configuration
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.sync.NightlySync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Application = process-wide singleton created before any Activity. We use it as the
 * composition root: it owns the [AppContainer] (our manual dependency injection).
 */
class JbosApp : Application(), SingletonImageLoader.Factory, Configuration.Provider {

    /** WorkManager starts on first use with this (its own start-up entry is removed in the manifest). */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        JbosLog.i(
            "App",
            "Starting JBOS ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE}) on " +
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        )
        container = AppContainer(this)
        // Carry on looking films' genres up on TMDB once startup has settled (nothing without a key).
        if (container.movieGenreLookup != null) {
            container.appScope.launch {
                kotlinx.coroutines.delay(30_000)
                container.movieGenres.refreshTrending()
                container.movieGenres.fetch()
                container.movieGenres.fetchShows()
                container.movieGenres.refreshPopularity()
            }
        }
        // Keep the nightly sync scheduled (or cancelled) as Settings says.
        container.appScope.launch {
            runCatching { NightlySync.apply(this@JbosApp, container.settingsStore.nightlySync.first()) }
                .onFailure { JbosLog.w("App", "Couldn't schedule the nightly sync", it) }
        }
    }

    /**
     * Coil image loader: modest memory cache, as Fire TV Sticks have 1–2 GB RAM, and on Android 7
     * its bitmaps share the Java heap with everything else. Posters are RGB_565 (see photoModel),
     * so 12% still holds about a hundred of them.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(true)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.12).build() }
            .build()
}
