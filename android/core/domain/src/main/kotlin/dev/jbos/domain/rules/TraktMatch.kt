package dev.jbos.domain.rules

/**
 * Picks which of Trakt's search results is the provider's film or show (TODO 26). Trakt's search
 * ignores the year and scores near-matches the same ("Dune" also finds "Dune: Part Two"), so JBOS
 * decides: the title must match exactly (ignoring case, accents and punctuation), and the year
 * picks between remakes. When it can't tell, there is no match: better nothing on Trakt than the
 * wrong film.
 */
object TraktMatch {
    /** The index in [candidates] (title, year) that is [title] from [year], or null. */
    fun pick(title: String, year: Int?, candidates: List<Pair<String, Int?>>): Int? {
        val want = key(title)
        if (want.isEmpty()) return null
        val same = candidates.withIndex().filter { key(it.value.first) == want }
        if (same.isEmpty()) return null
        if (year == null) return same.singleOrNull()?.index
        // The provider's year is sometimes a year out (UK vs US release).
        return same.firstOrNull { it.value.second == year }?.index
            ?: same.filter { c -> c.value.second?.let { kotlin.math.abs(it - year) == 1 } == true }.singleOrNull()?.index
    }

    /** "The Office (US)" and "the office" match; a leading "The" doesn't matter. */
    private fun key(title: String): String =
        TitleNormalizer.normalize(TitleNormalizer.sortKey(TitleDedupe.plainTitle(title))).replace(" ", "")
}
