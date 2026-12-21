package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.ForYouList
import dev.jbos.data.store.ForYouPick
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Profile
import dev.jbos.domain.rules.Profiles
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.TraktMatch
import dev.jbos.xtream.trakt.TraktTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "For you" (TODO 26): films and shows the provider has, picked by Trakt for the profile in use.
 *
 * Household, watched together, gets "For both of you" when people have their own Trakt: a blend,
 * leaving out anything Household has watched:
 *  1. titles on more than one person's recommendations, first;
 *  2. Household's own Trakt recommendations;
 *  3. titles like ones everyone rated 👍;
 *  4. titles one person rated 👍 that nobody else has seen ("Sam loved this").
 *
 * Worked out in the background at most twice a day per profile, and kept, so lists open at once.
 * What is sent: only the Trakt calls a signed-in profile already makes.
 */
class TraktRecommendations(
    private val trakt: TraktRepository,
    private val catalog: CatalogRepository,
    private val profiles: ProfileRepository,
    private val settings: SettingsStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()

    /** Works out the profile in use's lists, unless done lately ([force]: anyway). Never throws (except cancellation). */
    suspend fun refresh(force: Boolean = false) = lock.withLock {
        if (!trakt.available) return@withLock
        val library = profiles.currentLibrary()
        if (!force && now() - settings.forYouAt(library.id).first() < EVERY_MS) return@withLock
        try {
            val people = profiles.profiles.first()
            val household = library.id == library.accountId
            for (type in listOf(ContentType.MOVIE, ContentType.SERIES)) {
                val kind = if (type == ContentType.MOVIE) "movie" else "show"
                val (title, wanted) = if (household) blend(library.accountId, people, kind) else ("For you" to personal(library.id, kind))
                val picks = resolve(type, wanted)
                settings.setForYou(library.id, type, ForYouList(title, picks))
                JbosLog.i(TAG, "${title}: ${picks.size} ${kind}s the provider has, of ${wanted.size} suggested")
            }
            settings.setForYouAt(library.id, now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't work out recommendations", e)
        }
    }

    /** A title Trakt suggests, and why (a note for the poster), best first. */
    private data class Wanted(val title: TraktTitle, val note: String? = null)

    private suspend fun personal(libraryId: String, kind: String): List<Wanted> =
        trakt.withToken("read Trakt's recommendations", libraryId) { c, t -> c.recommendations(t, kind) }.orEmpty().map { Wanted(it) }

    /** Household's blend; "For both of you" once two or more people have Trakt. */
    private suspend fun blend(accountId: String, people: List<Profile>, kind: String): Pair<String, List<Wanted>> {
        val signedIn = people.filter { !it.isHousehold }.map { it to Profiles.libraryId(accountId, it.id) }
            .filter { (_, lib) -> trakt.isSignedIn(lib) }
        val householdOn = trakt.isSignedIn(accountId)
        if (signedIn.size < 2) {
            // Not a blend: Household's own picks, else the one person's.
            val own = if (householdOn) personal(accountId, kind) else signedIn.firstOrNull()?.let { personal(it.second, kind) }.orEmpty()
            return "For you" to own
        }
        val seenTogether = if (householdOn) watched(accountId, kind) else emptySet()
        val out = LinkedHashMap<Long, Wanted>()
        fun add(w: Wanted) {
            val id = w.title.ids.trakt ?: return
            if (id !in seenTogether && id !in out) out[id] = w
        }

        // 1. On more than one person's list: best summed place first.
        val lists = signedIn.map { (_, lib) -> personal(lib, kind).map { it.title } }
        val places = HashMap<Long, MutableList<Int>>()
        val titles = HashMap<Long, TraktTitle>()
        lists.forEach { list -> list.forEachIndexed { i, t -> t.ids.trakt?.let { id -> places.getOrPut(id) { mutableListOf() } += i; titles[id] = t } } }
        places.filter { it.value.size > 1 }.entries.sortedBy { it.value.sum() / it.value.size.toDouble() }
            .forEach { add(Wanted(titles.getValue(it.key))) }

        // 2. Household's own.
        if (householdOn) personal(accountId, kind).forEach(::add)

        // 3. Like what everyone rated 👍.
        val liked = signedIn.map { (_, lib) -> liked(lib, kind) }
        val everyone = liked.map { l -> l.mapNotNullTo(HashSet()) { it.ids.trakt } }.reduce { a, b -> a.intersect(b).toHashSet() }
        liked.first().filter { it.ids.trakt in everyone }.take(RELATED_SEEDS).forEach { seed ->
            trakt.withToken("read related titles on Trakt", accountId) { c, _ -> c.related(kind, seed.ids.trakt!!) }.orEmpty().forEach { add(Wanted(it)) }
        }

        // 4. One person loved it; nobody else has seen it.
        val seen = signedIn.map { (_, lib) -> watched(lib, kind) }
        signedIn.forEachIndexed { i, (person, _) ->
            val others = seen.filterIndexed { j, _ -> j != i }.flatten().toHashSet()
            liked[i].filter { it.ids.trakt !in others }.take(LOVED_EACH).forEach { add(Wanted(it, "${person.name} loved this")) }
        }
        return "For both of you" to out.values.toList()
    }

    /** What [libraryId] has watched (Trakt ids). */
    private suspend fun watched(libraryId: String, kind: String): Set<Long> =
        trakt.withToken("read what's been watched on Trakt", libraryId) { c, t -> c.watched(t, kind) }.orEmpty().mapNotNullTo(HashSet()) { it.ids.trakt }

    /** What [libraryId] rated 👍, most recently rated first. */
    private suspend fun liked(libraryId: String, kind: String): List<TraktTitle> =
        trakt.withToken("read ratings from Trakt", libraryId) { c, t -> c.ratings(t, kind) }.orEmpty()
            .filter { Thumb.of(it.rating) == Thumb.UP }.sortedByDescending { it.ratedAtMs }.map { it.title }

    /** The provider's copies of each wanted title, best first: by TMDB id when matched there, else a sure title and year match. */
    private suspend fun resolve(type: ContentType, wanted: List<Wanted>): List<ForYouPick> {
        val out = ArrayList<ForYouPick>()
        var searches = 0
        for (w in wanted) {
            if (out.size >= MAX_PICKS) break
            val t = w.title
            val byId = t.ids.tmdb?.let { id ->
                if (type == ContentType.MOVIE) catalog.moviesWithTmdbId(id).map { it.id } else catalog.seriesWithTmdbId(id).map { it.id }
            }.orEmpty()
            val ids = byId.ifEmpty {
                if (searches++ >= MAX_SEARCHES) return@ifEmpty emptyList()
                val plain = TitleDedupe.plainTitle(t.title)
                if (type == ContentType.MOVIE) {
                    val hits = catalog.searchMovies(plain).also { kotlinx.coroutines.delay(SEARCH_PAUSE_MS) }
                    TraktMatch.pick(t.title, t.year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })
                        ?.let { hits[it] }?.let { found -> catalog.movieVersions(found.id).map { it.movie.id }.ifEmpty { listOf(found.id) } }.orEmpty()
                } else {
                    val hits = catalog.searchSeries(plain).also { kotlinx.coroutines.delay(SEARCH_PAUSE_MS) }
                    TraktMatch.pick(t.title, t.year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })
                        ?.let { hits[it] }?.let { found -> catalog.seriesVersions(found.id).map { it.series.id }.ifEmpty { listOf(found.id) } }.orEmpty()
                }
            }
            if (ids.isNotEmpty() && out.none { p -> p.ids.any { it in ids } }) out += ForYouPick(ids, w.note)
        }
        return out
    }

    private companion object {
        const val TAG = "Trakt"
        /** Worked out again after this. */
        const val EVERY_MS = 12 * 3600_000L
        const val MAX_PICKS = 40
        /** Titles looked for by name (without a TMDB match) per list: each is a catalog search. */
        const val MAX_SEARCHES = 120
        /** A breather after each of those searches, so the screens being browsed get the database and CPU. */
        const val SEARCH_PAUSE_MS = 250L
        const val RELATED_SEEDS = 5
        const val LOVED_EACH = 10
    }
}
