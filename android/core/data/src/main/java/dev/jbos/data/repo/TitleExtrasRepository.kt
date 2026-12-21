package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.xtream.tmdb.TmdbExtras
import dev.jbos.xtream.tmdb.TmdbMovie

/** Someone in the cast, with a photo address when TMDB has one. */
data class CastMember(val name: String, val role: String?, val photoUrl: String?)

/**
 * What a film or show page adds to the provider's data, from TMDB: the cast with photos, who
 * directed or created it, the title's logo and a sharp backdrop, and "More like this" (TMDB's
 * recommendations that this provider has, in categories the user shows).
 */
data class TitleExtras(
    val cast: List<CastMember> = emptyList(),
    val directors: List<String> = emptyList(),
    val logoUrl: String? = null,
    val backdropUrl: String? = null,
    val moreMovies: List<Movie> = emptyList(),
    val moreSeries: List<Series> = emptyList(),
)

/**
 * TMDB extras for detail pages and Home's featured titles. A title is found by its stored TMDB
 * id, else by a search on its plain title and year (only those, and ids, are sent). Results are
 * kept for the session; nothing without the owner's TMDB key.
 */
class TitleExtrasRepository(
    private val catalog: CatalogRepository,
    /** TMDB's extras for ("movie" or "tv", id); null without a key. */
    private val extrasLookup: (suspend (String, Long) -> TmdbExtras?)?,
    /** TMDB's search for ("movie" or "tv", title, year). */
    private val search: (suspend (String, String, Int?) -> List<TmdbMovie>)?,
) {
    private val cache = object : LinkedHashMap<String, TitleExtras>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TitleExtras>?) = size > MAX_CACHED
    }

    val available: Boolean get() = extrasLookup != null

    suspend fun movie(movie: Movie): TitleExtras? =
        extras(ContentType.MOVIE, movie.id, movie.name, movie.year) { catalog.tmdbId(movie.id) }

    suspend fun series(series: Series): TitleExtras? =
        extras(ContentType.SERIES, series.id, series.name, series.year) { catalog.seriesTmdbId(series.id) }

    private suspend fun extras(type: ContentType, id: Long, name: String, year: Int?, storedId: suspend () -> Long?): TitleExtras? {
        val lookup = extrasLookup ?: return null
        val key = "${type.name}:$id"
        synchronized(cache) { cache[key] }?.let { return it }
        val kind = if (type == ContentType.SERIES) "tv" else "movie"
        return runCatching {
            val tmdbId = storedId() ?: findId(kind, name, year) ?: return null
            val found = lookup(kind, tmdbId) ?: return null
            val more = found.recommendations.take(MAX_RECOMMENDATIONS)
            TitleExtras(
                cast = found.cast.take(MAX_CAST).map { CastMember(it.name, it.character, TmdbExtras.imageUrl(it.profilePath, "w185")) },
                directors = found.directors.take(3),
                logoUrl = TmdbExtras.imageUrl(found.logoPath, "w500"),
                backdropUrl = TmdbExtras.imageUrl(found.backdropPath, "w1280"),
                moreMovies = if (type == ContentType.MOVIE) more.mapNotNull { catalog.moviesWithTmdbId(it).firstOrNull() }.filter { it.id != id } else emptyList(),
                moreSeries = if (type == ContentType.SERIES) more.mapNotNull { catalog.seriesWithTmdbId(it).firstOrNull() }.filter { it.id != id } else emptyList(),
            ).also { synchronized(cache) { cache[key] = it } }
        }.onFailure { JbosLog.w(TAG, "Couldn't get TMDB extras for a ${type.name.lowercase()}", it) }.getOrNull()
    }

    /** TMDB's id for a title not matched yet: only a result with the same title and year counts. */
    private suspend fun findId(kind: String, name: String, year: Int?): Long? {
        val find = search ?: return null
        val title = TitleDedupe.plainTitle(name)
        val want = TitleNormalizer.normalize(title)
        return find(kind, title, year).firstOrNull { r ->
            (TitleNormalizer.normalize(r.title) == want || r.originalTitle?.let(TitleNormalizer::normalize) == want) &&
                (year == null || r.year == null || kotlin.math.abs(r.year!! - year) <= 1)
        }?.id
    }

    private companion object {
        const val TAG = "Extras"
        const val MAX_CACHED = 40
        const val MAX_CAST = 15
        const val MAX_RECOMMENDATIONS = 20
    }
}
