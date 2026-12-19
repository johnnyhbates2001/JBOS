package dev.jbos.data.sync

import android.util.Xml
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.repo.AccountRepository
import dev.jbos.xtream.XmltvParser

/**
 * Phase 2 building block (not wired into the UI yet): streams xmltv.php straight into Room.
 * The parser emits one programme at a time; we buffer [BATCH] and insert, so a 200 MB feed uses
 * a few MB of memory. [keepChannels] limits storage to channels present in the catalog.
 */
class EpgImporter(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
) {
    suspend fun import(keepChannels: Set<String>? = null): Int {
        val client = accounts.client()
        val accountId = client.credentials.accountId
        val dao = db.epgDao()
        dao.clear(accountId)
        val parser = XmltvParser { Xml.newPullParser() }
        return client.xmltv { input ->
            val buffer = ArrayList<EpgProgrammeEntity>(BATCH)
            var total = 0
            parser.parse(input, channelFilter = keepChannels?.let { set -> { it in set } }) { p ->
                buffer += EpgProgrammeEntity(
                    accountId = accountId,
                    channelId = p.channelId,
                    startEpochMs = p.startEpochMs,
                    stopEpochMs = p.stopEpochMs,
                    title = p.title,
                    description = p.description,
                )
                if (buffer.size >= BATCH) {
                    dao.insertAllBlocking(buffer.toList())
                    total += buffer.size
                    buffer.clear()
                }
            }
            if (buffer.isNotEmpty()) dao.insertAllBlocking(buffer.toList())
            total + buffer.size
        }
    }

    private companion object {
        const val BATCH = 1_000
    }
}
