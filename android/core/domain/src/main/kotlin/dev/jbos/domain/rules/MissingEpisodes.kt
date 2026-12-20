package dev.jbos.domain.rules

import dev.jbos.domain.Episode

/** An episode as an outside episode list (TVmaze) gives it. [airDate] is "YYYY-MM-DD". */
data class ListedEpisode(val season: Int, val number: Int, val title: String?, val airDate: String?)

/** A season the provider has fewer episodes of than have aired (TODO 49). */
data class SeasonGap(val season: Int, val have: Int, val aired: Int, val missing: List<ListedEpisode>) {
    /** "E6–E10" or "E2, E5". */
    val missingLabel: String get() = ranges(missing.map { it.number })

    companion object {
        fun ranges(numbers: List<Int>): String {
            val sorted = numbers.distinct().sorted()
            val parts = mutableListOf<String>()
            var i = 0
            while (i < sorted.size) {
                var j = i
                while (j + 1 < sorted.size && sorted[j + 1] == sorted[j] + 1) j++
                parts += if (j - i >= 2) "E${sorted[i]}–E${sorted[j]}" else (i..j).joinToString(", ") { "E${sorted[it]}" }
                i = j + 1
            }
            return parts.joinToString(", ")
        }
    }
}

/**
 * Compares the provider's episodes with an outside list. Only seasons the provider has are
 * checked; specials (season 0) and episodes not aired by [today] are ignored. A season whose
 * provider numbering doesn't fit the list (episode numbers past its end, as with a wrongly
 * matched show or absolute numbering) is skipped rather than reported.
 */
object MissingEpisodes {
    fun gaps(have: List<Episode>, listed: List<ListedEpisode>, today: String): Map<Int, SeasonGap> {
        val aired = listed.filter { it.season > 0 && it.airDate != null && it.airDate <= today }
        val listedBySeason = aired.groupBy { it.season }
        return have.filter { it.season > 0 }.groupBy { it.season }.mapNotNull { (season, eps) ->
            val outside = listedBySeason[season] ?: return@mapNotNull null
            val maxListed = outside.maxOf { it.number }
            val numbers = eps.mapNotNull { it.number }.toSet()
            if (numbers.any { it > maxListed }) return@mapNotNull null
            val missing = if (numbers.size == eps.size) {
                outside.filter { it.number !in numbers }
            } else if (eps.size < outside.size) {
                // Unnumbered episodes: only the count can be compared.
                outside.sortedBy { it.number }.drop(eps.size)
            } else {
                emptyList()
            }
            if (missing.isEmpty()) null else season to SeasonGap(season, eps.size, outside.size, missing.sortedBy { it.number })
        }.toMap()
    }
}
