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
import org.json.JSONArray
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

    /** The saved account and all its server URLs (TODO 23). */
    val account: Flow<SavedAccount?> = dataStore.data
        .map { prefs -> prefs[key]?.let(::decode) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    val credentials: Flow<XtreamCredentials?> = account.map { it?.credentials }.distinctUntilChanged()

    /** Saves [credentials]; [servers] are the provider's other URLs for it (the active one is always kept). */
    suspend fun save(credentials: XtreamCredentials, servers: List<String> = listOf(credentials.serverUrl)) {
        val json = JSONObject()
            .put("server", credentials.serverUrl)
            .put("username", credentials.username)
            .put("password", credentials.password)
            .apply { credentials.fixedAccountId?.let { put("id", it) } }
            .put("servers", JSONArray((servers + credentials.serverUrl).distinct()))
            .toString()
        val encrypted = cipher.encrypt(json)
        dataStore.edit { it[key] = encrypted }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(key) }
    }

    /** The last value decoded: every collector of [account] decodes, and Keystore decryption is slow on a Stick. */
    @Volatile private var lastDecoded: Pair<String, SavedAccount>? = null

    private fun decode(encrypted: String): SavedAccount? {
        lastDecoded?.let { (e, account) -> if (e == encrypted) return account }
        val account = cipher.decrypt(encrypted)?.let(::decodeJson)
        if (account != null) lastDecoded = encrypted to account
        return account
    }

    companion object {
        /** Reads both the old form (one server, no id) and the new one. */
        fun decodeJson(json: String): SavedAccount? = runCatching {
            val o = JSONObject(json)
            val server = o.getString("server")
            val credentials = XtreamCredentials(
                server, o.getString("username"), o.getString("password"),
                fixedAccountId = o.optString("id").takeIf { it.isNotEmpty() },
            )
            val list = o.optJSONArray("servers")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            SavedAccount(credentials, (list + server).distinct())
        }.getOrNull()
    }
}

/** The account, with every server URL the provider gave for it; [credentials] use the active one. */
data class SavedAccount(val credentials: XtreamCredentials, val servers: List<String>) {
    // The password is in credentials, whose toString hides it.
    override fun toString(): String = "SavedAccount($credentials, servers=${servers.size})"
}
