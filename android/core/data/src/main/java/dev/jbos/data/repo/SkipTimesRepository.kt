package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.rules.EpisodeTimes
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Each episode's real intro, recap and end-credits times, from IntroDB. The show's IMDb id comes
 * from [findImdbId] (TVmaze, by title and year); IntroDB is then asked with only that id and the
 * season and episode numbers. Answers (and "not known") are kept for the life of the app; a
 * failed lookup is tried again next time.
 */
class SkipTimesRepository(
    private val findImdbId: suspend (title: String, year: Int?) -> String?,
    private val segments: suspend (imdbId: String, season: Int, episode: Int) -> EpisodeTimes?,
) {
    private val imdbIds = HashMap<String, String?>()
    private val episodes = HashMap<String, EpisodeTimes?>()
    private val lock = Mutex()

    /** The episode's times, or null when they aren't known (or the lookup failed). */
    suspend fun times(seriesName: String, year: Int?, season: Int, episode: Int): EpisodeTimes? {
        if (season < 1 || episode < 1) return null
        val title = TitleDedupe.plainTitle(seriesName)
        val showYear = year ?: TitleNormalizer.extractYear(seriesName)
        return try {
            lock.withLock {
                val showKey = "${title.lowercase()}|$showYear"
                val imdb = if (imdbIds.containsKey(showKey)) imdbIds[showKey] else findImdbId(title, showYear).also { imdbIds[showKey] = it }
                imdb ?: return@withLock null
                val episodeKey = "$imdb|$season|$episode"
                if (episodes.containsKey(episodeKey)) episodes[episodeKey] else segments(imdb, season, episode).also { episodes[episodeKey] = it }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't fetch skip times for S$season E$episode", e)
            null
        }
    }

    private companion object {
        const val TAG = "SkipTimes"
    }
}
