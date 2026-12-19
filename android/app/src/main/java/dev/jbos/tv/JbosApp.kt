package dev.jbos.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.crossfade
import dev.jbos.tv.di.AppContainer

/**
 * Application = process-wide singleton created before any Activity. We use it as the
 * composition root: it owns the [AppContainer] (our manual dependency injection).
 */
class JbosApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Coil image loader: modest memory cache, as Fire TV Sticks have 1–2 GB RAM. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .crossfade(true)
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .build()
}
