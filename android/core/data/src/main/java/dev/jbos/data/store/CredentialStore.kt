package dev.jbos.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jbos.xtream.XtreamCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject

// DataStore instances must be singletons per file, hence a top-level delegate.
private val Context.credentialDataStore by preferencesDataStore(name = "credentials")

/**
 * Stores the provider credentials *encrypted* (see [KeystoreCipher]) in a DataStore file.
 * Nothing is ever hardcoded or written in plain text.
 */
class CredentialStore(
    context: Context,
    private val cipher: StringCipher = KeystoreCipher("jbos_credentials_v1"),
) {
    private val dataStore = context.applicationContext.credentialDataStore
    private val key = stringPreferencesKey("account_v1")

    val credentials: Flow<XtreamCredentials?> = dataStore.data
        .map { prefs -> prefs[key]?.let(::decode) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun save(credentials: XtreamCredentials) {
        val json = JSONObject()
            .put("server", credentials.serverUrl)
            .put("username", credentials.username)
            .put("password", credentials.password)
            .toString()
        val encrypted = cipher.encrypt(json)
        dataStore.edit { it[key] = encrypted }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(key) }
    }

    private fun decode(encrypted: String): XtreamCredentials? {
        val json = cipher.decrypt(encrypted) ?: return null
        return runCatching {
            val o = JSONObject(json)
            XtreamCredentials(o.getString("server"), o.getString("username"), o.getString("password"))
        }.getOrNull()
    }
}
