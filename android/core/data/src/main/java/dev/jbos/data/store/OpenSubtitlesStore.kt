package dev.jbos.data.store

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.openSubtitlesDataStore by preferencesDataStore(name = "opensubtitles")

/** The household's OpenSubtitles account, for its larger daily download allowance. */
data class OpenSubtitlesAccount(val username: String, val password: String)

/** The OpenSubtitles sign-in, *encrypted* like the IPTV login (it holds a password). */
class OpenSubtitlesStore(
    context: Context,
    private val cipher: StringCipher = KeystoreCipher("jbos_opensubtitles_v1"),
) {
    private val dataStore = context.applicationContext.openSubtitlesDataStore
    private val key = stringPreferencesKey("account_v1")

    val account: Flow<OpenSubtitlesAccount?> = dataStore.data
        .map { it[key] }
        .distinctUntilChanged()
        .map { it?.let(cipher::decrypt)?.let(::decode) }
        .flowOn(Dispatchers.IO)

    suspend fun current(): OpenSubtitlesAccount? = account.first()

    suspend fun save(account: OpenSubtitlesAccount) {
        val encrypted = cipher.encrypt(JSONObject().put("user", account.username).put("pass", account.password).toString())
        dataStore.safeEdit { it[key] = encrypted }
    }

    suspend fun clear() {
        dataStore.safeEdit { it.remove(key) }
    }

    private fun decode(json: String): OpenSubtitlesAccount? = runCatching {
        val o = JSONObject(json)
        OpenSubtitlesAccount(o.getString("user"), o.getString("pass"))
    }.getOrNull()
}
