package dev.jbos.xtream

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The three things a user types in. [serverUrl] is normalised on creation; use [create] to get a
 * validation error instead of an exception from the constructor.
 */
data class XtreamCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
    /**
     * The account's id, fixed when it was first saved, so that switching to another of the
     * provider's server URLs keeps its data (TODO 23). Null: worked out from the URL, as before.
     */
    val fixedAccountId: String? = null,
) {
    /** Parsed base URL; guaranteed valid for instances built via [create]. */
    val baseUrl: HttpUrl
        get() = serverUrl.toHttpUrlOrNull() ?: throw XtreamException.InvalidUrl(serverUrl)

    /** Stable id for this account (used to key cached data in Room). Never contains the password. */
    val accountId: String
        get() = fixedAccountId ?: "${baseUrl.host}:${baseUrl.port}/${username}".lowercase()

    /** The same account on another of the provider's server URLs: same id, same data. */
    fun onServer(serverUrl: String): XtreamCredentials = copy(serverUrl = serverUrl, fixedAccountId = accountId)

    // Keep the password out of logs and crash reports.
    override fun toString(): String = "XtreamCredentials(serverUrl=$serverUrl, username=$username, password=***)"

    companion object {
        fun create(serverUrl: String, username: String, password: String): XtreamCredentials {
            val normalized = normalizeServerUrl(serverUrl) ?: throw XtreamException.InvalidUrl(serverUrl)
            return XtreamCredentials(normalized, username.trim(), password.trim())
        }

        /**
         * Accepts what people paste: missing scheme, trailing slash, or a full player_api.php link.
         * Returns null if it cannot be made into an http(s) URL.
         */
        fun normalizeServerUrl(input: String): String? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "http://$s"
            val url = s.toHttpUrlOrNull() ?: return null
            val segments = url.pathSegments
                .filter { it.isNotEmpty() }
                .filterNot { it.endsWith(".php", ignoreCase = true) }
            val builder = url.newBuilder().query(null).fragment(null).encodedPath("/")
            segments.forEach { builder.addPathSegment(it) }
            return builder.build().toString().trimEnd('/')
        }
    }
}
