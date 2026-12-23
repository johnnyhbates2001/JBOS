package dev.jbos.tv.ui.common

import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.TraktRepository
import dev.jbos.data.repo.WatchItem

/**
 * Marks a film watched or not by hand (its page, a poster's menu, Continue watching). Here that's its
 * tick, resume point and Watchlist; on Trakt too, when the profile is signed in, as episodes are.
 */
class FilmWatched(
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    /** Null in tests and without Trakt. */
    private val trakt: TraktRepository?,
) {
    suspend fun set(movieId: Long, watched: Boolean) {
        library.setMovieWatched(movieId, watched)
        val t = trakt ?: return
        val movie = catalog.movie(movieId) ?: return
        t.setMovieWatched(WatchItem.Movie(movie.name, movie.year, catalog.tmdbId(movieId)), watched)
    }
}
