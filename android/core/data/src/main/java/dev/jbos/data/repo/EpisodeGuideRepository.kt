package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.rules.ListedEpisode
import dev.jbos.domain.rules.MissingEpisodes
import dev.jbos.domain.rules.SeasonGap
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * Spots seasons with missing episodes by comparing them with an outside episode list (TODO 49).
 * Only the show's title (and year, to pick the right show) leaves the device. Lists are kept
 * for the life of the app, so each show is looked up once per run.
 */
class EpisodeGuideRepository(
    /** Looks a show up and returns its episodes; null when the show isn't found. */
    private val lookup: suspend (title: String, year: Int?) -> List<ListedEpisode>?,
    private val today: () -> String = { LocalDate.now().toString() },
) {
    private val cache = HashMap<String, List<ListedEpisode>>()
    private val lock = Mutex()

    /** Seasons of [details] with episodes missing, by season number. Empty when unknown or complete. */
    suspend fun gaps(details: SeriesDetails): Map<Int, SeasonGap> {
        val title = TitleDedupe.plainTitle(details.series.name)
        val year = details.series.year ?: TitleNormalizer.extractYear(details.series.name)
        val key = "${title.lowercase()}|$year"
        val listed = lock.withLock {
            cache[key] ?: try {
                (lookup(title, year) ?: emptyList()).also { cache[key] = it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't fetch the episode list for series ${details.series.id}", e)
                return emptyMap()
            }
        }
        if (listed.isEmpty()) return emptyMap()
        return MissingEpisodes.gaps(details.episodes, listed, today())
    }

    private companion object {
        const val TAG = "EpisodeGuide"
    }
}
