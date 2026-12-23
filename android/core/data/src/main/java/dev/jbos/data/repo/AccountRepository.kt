package dev.jbos.data.repo

import dev.jbos.data.store.CredentialStore
import dev.jbos.domain.AccountStatus
import dev.jbos.xtream.XtreamAccount
import dev.jbos.xtream.XtreamClient
import dev.jbos.xtream.XtreamCredentials
import dev.jbos.xtream.XtreamException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

    suspend fun save(credentials: XtreamCredentials) {
        cachedZone = null // another provider may keep another time
        credentialStore.save(credentials)
    }

    suspend fun refreshStatus(): AccountStatus = client().account().toStatus().also { status ->
        status.serverTimezone?.let { tz -> runCatching { java.time.ZoneId.of(tz) }.getOrNull() }?.let { cachedZone = it }
    }

    @Volatile private var cachedZone: java.time.ZoneId? = null

    /**
     * The provider's time zone, which catch-up URLs are written in. Asked once per run; UTC if
     * the provider doesn't say (the usual default for these panels).
     */
    suspend fun serverZone(): java.time.ZoneId {
        cachedZone?.let { return it }
        // The account check failing once mustn't stop catch-up: UTC this time, asked again next.
        runCatching { refreshStatus() }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            return java.time.ZoneOffset.UTC
        }
        return cachedZone ?: java.time.ZoneOffset.UTC.also { cachedZone = it }
    }

    // ---------- The provider's other server URLs (TODO 23) ----------

    /** Every server URL saved for the account; the active one is [credentials]' serverUrl. */
    val servers: Flow<List<String>> = credentialStore.account.map { it?.servers.orEmpty() }

    /**
     * Adds another of the provider's URLs for this account, once it has accepted the same
     * username and password. Returns the URL as saved.
     */
    suspend fun addServer(serverUrl: String): String {
        val creds = currentCredentials()
        val url = XtreamCredentials.normalizeServerUrl(serverUrl) ?: throw XtreamException.InvalidUrl(serverUrl)
        XtreamClient(creds.onServer(url), okHttpClient).account()
        credentialStore.save(creds, servers.first() + url)
        return url
    }

    /** Plays and syncs through [serverUrl] from now on. The account id, and so all its data, stays the same. */
    suspend fun useServer(serverUrl: String) {
        val list = servers.first()
        require(serverUrl in list) { "Not one of this account's servers" }
        credentialStore.save(currentCredentials().onServer(serverUrl), list)
    }

    /** Forgets [serverUrl]; the one in use can't be removed. */
    suspend fun removeServer(serverUrl: String) {
        val creds = currentCredentials()
        if (serverUrl == creds.serverUrl) return
        credentialStore.save(creds, servers.first() - serverUrl)
    }

    /** The server after the active one (wrapping round), or null when there is only one. */
    suspend fun nextServer(): String? {
        val list = servers.first()
        if (list.size < 2) return null
        val i = list.indexOf(currentCredentials().serverUrl)
        return list[(i + 1).mod(list.size)]
    }

    /** How long each server takes to answer an account check, in ms; null if it failed. */
    suspend fun timeServers(): Map<String, Long?> {
        val creds = currentCredentials()
        return servers.first().associateWith { url ->
            val start = System.nanoTime()
            runCatching { XtreamClient(creds.onServer(url), okHttpClient).account() }
                .map { (System.nanoTime() - start) / 1_000_000 }
                .getOrNull()
        }
    }

    suspend fun signOut() {
        cachedClient = null
        cachedZone = null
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
