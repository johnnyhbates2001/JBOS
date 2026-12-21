package dev.jbos.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jbos.xtream.trakt.TraktIds
import dev.jbos.xtream.trakt.TraktTitle
import dev.jbos.xtream.trakt.TraktTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.traktDataStore by preferencesDataStore(name = "trakt")

/** A profile's Trakt sign-in. */
data class TraktSession(val tokens: TraktTokens, val username: String?)

/** What JBOS found on Trakt for a title: [title] null means Trakt has no match (asked at [checkedAtMs]). */
data class TraktMatchEntry(val title: TraktTitle?, val checkedAtMs: Long)

/**
 * Trakt sign-ins, one per profile library id (TODO 26), *encrypted* like the IPTV login: the
 * tokens let anyone post to that Trakt account. Also remembers which Trakt title each film or
 * show is, so a title is only searched for once.
 */
class TraktStore(
    context: Context,
    private val cipher: StringCipher = KeystoreCipher("jbos_trakt_v1"),
) {
    private val dataStore = context.applicationContext.traktDataStore
    private fun sessionKey(libraryId: String) = stringPreferencesKey("session:$libraryId")
    private fun matchKey(kind: String, key: String) = stringPreferencesKey("match:$kind:$key")

    fun session(libraryId: String): Flow<TraktSession?> = dataStore.data
        .map { prefs -> prefs[sessionKey(libraryId)] }
        .distinctUntilChanged()
        .map { it?.let(cipher::decrypt)?.let(::decodeSession) }
        .flowOn(Dispatchers.IO)

    suspend fun save(libraryId: String, session: TraktSession) {
        val json = JSONObject()
            .put("access", session.tokens.accessToken)
            .put("refresh", session.tokens.refreshToken)
            .put("expires", session.tokens.expiresAtMs)
            .apply { session.username?.let { put("user", it) } }
            .toString()
        val encrypted = cipher.encrypt(json)
        dataStore.edit { it[sessionKey(libraryId)] = encrypted }
    }

    suspend fun clear(libraryId: String) {
        dataStore.edit { it.remove(sessionKey(libraryId)) }
    }

    /** [kind] is "movie" or "show"; [key] the title's normalised key and year. */
    suspend fun match(kind: String, key: String): TraktMatchEntry? =
        dataStore.data.first()[matchKey(kind, key)]?.let(::decodeMatch)

    suspend fun saveMatch(kind: String, key: String, title: TraktTitle?, atMs: Long = System.currentTimeMillis()) {
        val json = JSONObject().put("at", atMs)
        if (title != null) {
            json.put("title", title.title)
            title.year?.let { json.put("year", it) }
            title.ids.trakt?.let { json.put("trakt", it) }
            title.ids.slug?.let { json.put("slug", it) }
            title.ids.imdb?.let { json.put("imdb", it) }
            title.ids.tmdb?.let { json.put("tmdb", it) }
        }
        dataStore.edit { it[matchKey(kind, key)] = json.toString() }
    }

    private fun decodeSession(json: String): TraktSession? = runCatching {
        val o = JSONObject(json)
        TraktSession(
            TraktTokens(o.getString("access"), o.getString("refresh"), o.getLong("expires")),
            o.optString("user").ifBlank { null },
        )
    }.getOrNull()

    private fun decodeMatch(json: String): TraktMatchEntry? = runCatching {
        val o = JSONObject(json)
        val title = if (o.has("title")) {
            TraktTitle(
                o.getString("title"),
                if (o.has("year")) o.getInt("year") else null,
                TraktIds(
                    trakt = if (o.has("trakt")) o.getLong("trakt") else null,
                    slug = o.optString("slug").ifBlank { null },
                    imdb = o.optString("imdb").ifBlank { null },
                    tmdb = if (o.has("tmdb")) o.getLong("tmdb") else null,
                ),
            )
        } else null
        TraktMatchEntry(title, o.getLong("at"))
    }.getOrNull()
}
