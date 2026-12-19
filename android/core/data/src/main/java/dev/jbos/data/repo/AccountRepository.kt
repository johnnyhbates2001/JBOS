package dev.jbos.data.repo

import dev.jbos.data.store.CredentialStore
import dev.jbos.domain.AccountStatus
import dev.jbos.xtream.XtreamAccount
import dev.jbos.xtream.XtreamClient
import dev.jbos.xtream.XtreamCredentials
import dev.jbos.xtream.XtreamException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

/** Thrown when a screen needs the provider but no account has been set up yet. */
class NotConfiguredException : IllegalStateException("No IPTV account configured")

/**
 * Owns "who are we logged in as". Hands out an [XtreamClient] for the saved credentials,
 * caching it until the credentials change.
 */
class AccountRepository(
    private val credentialStore: CredentialStore,
    private val okHttpClient: OkHttpClient,
) {
    val credentials: Flow<XtreamCredentials?> = credentialStore.credentials

    @Volatile private var cachedClient: XtreamClient? = null

    suspend fun currentCredentials(): XtreamCredentials =
        credentials.first() ?: throw NotConfiguredException()

    suspend fun client(): XtreamClient {
        val creds = currentCredentials()
        cachedClient?.takeIf { it.credentials == creds }?.let { return it }
        return XtreamClient(creds, okHttpClient).also { cachedClient = it }
    }

    /** Checks credentials against the server without saving them. */
    suspend fun validate(serverUrl: String, username: String, password: String): Pair<XtreamCredentials, AccountStatus> {
        if (username.isBlank() || password.isBlank()) throw XtreamException.InvalidCredentials()
        val creds = XtreamCredentials.create(serverUrl, username, password)
        val account = XtreamClient(creds, okHttpClient).account()
        return creds to account.toStatus()
    }

    suspend fun save(credentials: XtreamCredentials) = credentialStore.save(credentials)

    suspend fun refreshStatus(): AccountStatus = client().account().toStatus()

    suspend fun signOut() {
        cachedClient = null
        credentialStore.clear()
    }
}

internal fun XtreamAccount.toStatus() = AccountStatus(
    username = user.username,
    status = user.status,
    isActive = user.isActive,
    expiresAtEpochSec = user.expiresAtEpochSec,
    isTrial = user.isTrial,
    activeConnections = user.activeConnections,
    maxConnections = user.maxConnections,
    serverTimezone = server?.timezone,
)
