package dev.jbos.tv.di

import android.app.Application
import android.util.Log
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.store.CredentialStore
import dev.jbos.data.store.SettingsStore
import dev.jbos.data.store.StringCipher
import dev.jbos.data.sync.SyncManager
import dev.jbos.tv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Manual dependency injection: one object that builds and holds the app's singletons.
 *
 * Why not Hilt? There are only a handful of dependencies, and plain constructors are easier to
 * follow while learning Android (no annotation processing, no generated code, faster builds).
 * If the graph grows, every class here already takes its dependencies through its constructor,
 * so moving to Hilt is mechanical.
 */
class AppContainer(
    val app: Application,
    /** Tests pass a fake; production uses the Android Keystore. */
    private val credentialCipher: StringCipher? = null,
) {

    /** Lives as long as the process; used for work that must outlive a screen (sync). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(userAgentInterceptor)
            .apply { if (BuildConfig.DEBUG) addInterceptor(redactingLogInterceptor) }
            .build()
    }

    /** Player gets the same connection pool but a tighter read timeout to detect stalled streams. */
    val playerHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
    }

    val database: JbosDatabase by lazy { JbosDatabase.create(app) }
    val credentialStore: CredentialStore by lazy {
        credentialCipher?.let { CredentialStore(app, it) } ?: CredentialStore(app)
    }
    val settingsStore: SettingsStore by lazy { SettingsStore(app) }
    val accountRepository: AccountRepository by lazy { AccountRepository(credentialStore, okHttpClient) }
    val catalogRepository: CatalogRepository by lazy { CatalogRepository(database, accountRepository, settingsStore) }
    val syncManager: SyncManager by lazy { SyncManager(database, accountRepository, settingsStore, appScope) }

    companion object {
        val USER_AGENT = "JBOS/${BuildConfig.VERSION_NAME} (Android TV)"

        private val userAgentInterceptor = Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }

        /** Debug-only logging that never prints query strings or paths (they contain credentials). */
        private val redactingLogInterceptor = Interceptor { chain ->
            val req = chain.request()
            val start = System.nanoTime()
            val res = chain.proceed(req)
            val ms = (System.nanoTime() - start) / 1_000_000
            Log.d("JBOS-HTTP", "${req.method} ${req.url.host} ${req.url.queryParameter("action") ?: ""} -> ${res.code} (${ms}ms)")
            res
        }
    }
}
