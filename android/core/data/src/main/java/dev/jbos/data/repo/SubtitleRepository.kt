package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.OpenSubtitlesAccount
import dev.jbos.data.store.OpenSubtitlesStore
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.xtream.opensubtitles.OpenSubtitlesClient
import dev.jbos.xtream.opensubtitles.OpenSubtitlesLogin
import dev.jbos.xtream.opensubtitles.OpenSubtitlesLoginException
import dev.jbos.xtream.opensubtitles.OpenSubtitlesParser
import dev.jbos.xtream.opensubtitles.SubtitleQuery
import dev.jbos.xtream.opensubtitles.SubtitleQuotaException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** A film ([episode] false, [id] its stream id) or an episode ([id] the episode's id) to find subtitles for. */
data class SubtitleTarget(
    val episode: Boolean,
    val id: Long,
    /** The film's name, or the show's. */
    val title: String,
    val seriesId: Long = 0,
    val season: Int? = null,
    val episodeNumber: Int? = null,
)

sealed interface SubtitleResult {
    data class Found(val file: File) : SubtitleResult
    data object NotFound : SubtitleResult
    data object QuotaUsed : SubtitleResult
    data object Failed : SubtitleResult
}

/**
 * Subtitles from OpenSubtitles (English, or the language chosen in Settings) for films and episodes whose streams have none. A file is
 * downloaded once and kept in [dir]; each download uses one of the day's allowance (larger when
 * the household's account is signed in). Only TMDB or IMDb ids, the title and year, the season
 * and episode numbers and the file's hash are sent.
 */
class SubtitleRepository(
    private val dir: File,
    private val client: OpenSubtitlesClient?,
    private val store: OpenSubtitlesStore?,
    /** TMDB's id for the film or the show, when it has been matched. */
    private val tmdbIdOf: suspend (SubtitleTarget) -> Long?,
    /** The show's IMDb id ("tt…"), by title and year, when TMDB hasn't matched it. */
    private val showImdbIdOf: suspend (String, Int?) -> String?,
) {
    val available: Boolean get() = client != null

    private val lock = Mutex()
    private var login: OpenSubtitlesLogin? = null
    private val notFound = HashSet<String>()

    // English files keep their first name ("m12.srt"); other languages add theirs ("m12.fr.srt").
    private fun key(t: SubtitleTarget, language: String) =
        (if (t.episode) "e${t.id}" else "m${t.id}") + if (language == "en") "" else ".${language.lowercase()}"

    /** The file already downloaded for [target] in [language], if any. */
    fun cached(target: SubtitleTarget, language: String = "en"): File? =
        File(dir, key(target, language) + ".srt").takeIf { it.isFile && it.length() > 0 }

    /** How far the viewer moved [file]'s timing (ms, positive: later); 0 until they do. */
    fun offsetOf(file: File): Long = runCatching { File(file.path + ".offset").readText().trim().toLong() }.getOrDefault(0L)

    /** Remembers [file]'s timing, so it plays in time next time too. */
    fun setOffset(file: File, offsetMs: Long) {
        val f = File(file.path + ".offset")
        runCatching { if (offsetMs == 0L) f.delete() else f.writeText(offsetMs.toString()) }
    }

    /** Finds and downloads subtitles for [target]. [movieHash]: the stream's file hash, when known. */
    suspend fun fetch(target: SubtitleTarget, movieHash: String?, language: String = "en"): SubtitleResult {
        cached(target, language)?.let { return SubtitleResult.Found(it) }
        val api = client ?: return SubtitleResult.NotFound
        val key = key(target, language)
        return lock.withLock {
            if (key in notFound) return@withLock SubtitleResult.NotFound
            try {
                val title = TitleDedupe.plainTitle(target.title)
                val year = TitleNormalizer.extractYear(target.title)
                val tmdb = runCatching { tmdbIdOf(target) }.getOrNull()
                val imdb = if (tmdb == null && target.episode) {
                    runCatching { showImdbIdOf(title, year) }.getOrNull()?.removePrefix("tt")?.toLongOrNull()
                } else null
                val query = SubtitleQuery(
                    episode = target.episode, tmdbId = tmdb, imdbId = imdb, title = title, year = year,
                    season = target.season, episodeNumber = target.episodeNumber, movieHash = movieHash,
                )
                val session = session(api)
                val best = OpenSubtitlesParser.best(api.search(query, language = language, apiHost = session?.apiHost))
                if (best == null) {
                    notFound += key
                    JbosLog.i(TAG, "No $language subtitles found for $key")
                    return@withLock SubtitleResult.NotFound
                }
                val bytes = try {
                    api.download(best.fileId, session?.token, session?.apiHost)
                } catch (e: OpenSubtitlesLoginException) {
                    // The session ran out: sign in again once.
                    login = null
                    val fresh = session(api)
                    api.download(best.fileId, fresh?.token, fresh?.apiHost)
                }
                if (bytes.isEmpty()) return@withLock SubtitleResult.Failed
                dir.mkdirs()
                val tmp = File(dir, "$key.tmp")
                tmp.writeBytes(bytes)
                val file = File(dir, "$key.srt")
                if (!tmp.renameTo(file)) { file.writeBytes(bytes); tmp.delete() }
                prune()
                JbosLog.i(TAG, "Subtitles downloaded for $key" + if (best.hashMatch) " (timed to this copy)" else "")
                SubtitleResult.Found(file)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SubtitleQuotaException) {
                JbosLog.i(TAG, "Today's subtitle downloads are used up")
                SubtitleResult.QuotaUsed
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't fetch subtitles for $key", e)
                SubtitleResult.Failed
            }
        }
    }

    /** The signed-in session, signing in when the account is saved; null without one (or if it is refused). */
    private suspend fun session(api: OpenSubtitlesClient): OpenSubtitlesLogin? {
        login?.let { return it }
        val account = store?.current() ?: return null
        return try {
            api.login(account.username, account.password).also { login = it }
        } catch (e: OpenSubtitlesLoginException) {
            JbosLog.w(TAG, "The saved OpenSubtitles account was refused: downloading without it")
            null
        }
    }

    /** Checks and saves the household's account. False when OpenSubtitles refuses it; throws when it can't be reached. */
    suspend fun signIn(username: String, password: String): Boolean {
        val api = client ?: return false
        val s = store ?: return false
        return lock.withLock {
            try {
                login = api.login(username, password)
                s.save(OpenSubtitlesAccount(username, password))
                JbosLog.i(TAG, "Signed in to OpenSubtitles" + (login?.allowedDownloads?.let { " ($it downloads a day)" } ?: ""))
                true
            } catch (e: OpenSubtitlesLoginException) {
                false
            }
        }
    }

    suspend fun signOut() {
        lock.withLock {
            login = null
            store?.clear()
        }
    }

    /** Keeps the newest [KEEP_FILES] files (about 50 KB each). */
    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".srt") }?.sortedByDescending { it.lastModified() } ?: return
        files.drop(KEEP_FILES).forEach { it.delete(); File(it.path + ".offset").delete() }
    }

    private companion object {
        const val TAG = "Subtitles"
        const val KEEP_FILES = 400
    }
}
