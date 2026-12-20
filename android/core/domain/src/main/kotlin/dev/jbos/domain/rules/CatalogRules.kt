package dev.jbos.domain.rules

/**
 * User-configurable catalog clean-up. Phase 1 uses [CatalogRules.Default] (no changes beyond
 * whitespace tidying); later phases will persist and edit these. The logic is already tested.
 */
data class CatalogRules(
    /** Applied in order to category names (and optionally item names). */
    val renameRules: List<RenameRule> = emptyList(),
    val hiddenCategoryIds: Set<String> = emptySet(),
    /**
     * Hidden category groups, as given by [CategoryGroups.groupOf] (e.g. "AR" hides every "AR| …"
     * category). Stored as groups, not ids, so categories the provider adds later stay hidden too.
     */
    val hiddenGroups: Set<String> = emptySet(),
    /** Regexes: a category whose *raw* name matches any of these is hidden. */
    val hiddenCategoryPatterns: List<String> = emptyList(),
    /** Collapse "Channel SD / HD / FHD" copies into one entry. */
    val dedupeQualities: Boolean = false,
    /** Which copy wins when deduping: first match in this list. */
    val qualityPreference: List<Quality> = listOf(Quality.FHD, Quality.HD, Quality.UHD, Quality.SD),
    val sortOrder: SortOrder = SortOrder.PROVIDER,
) {
    companion object {
        val Default = CatalogRules()

        /**
         * Strips a leading country or provider tag: "UK| NEWS" (categories), "UK: BBC ONE"
         * (channels), "EN - The Hangover (2011)" (movies), "IN-BG: …", "AR-SUBS - …".
         * Case-sensitive and limited to short upper-case tags followed by a separator and a
         * space, so ordinary titles are left alone.
         */
        val COUNTRY_PREFIX = RenameRule("""^\s*[A-Z0-9][A-Z0-9-]{0,7}\s*(?:\||:|\s-)\s+""", ignoreCase = false)
    }
}

/**
 * Groups categories by their leading tag: "UK| NEWS" → "UK", "4K| RELAX" → "4K". Providers
 * typically tag live categories by country, so a group is usually a country.
 */
object CategoryGroups {
    private val prefix = Regex("""^\s*([A-Za-z0-9][A-Za-z0-9+&-]{0,5})\s*\|""")

    /** The category's group, or null when its name has no leading tag. */
    fun groupOf(rawName: String): String? = prefix.find(rawName)?.groupValues?.get(1)?.uppercase()
}

/**
 * Regex rename, e.g. `RenameRule("^(UK|US)\\s*[|:-]\\s*", "")` turns "UK | News" into "News".
 * [replacement] supports `$1` group references.
 */
data class RenameRule(
    val pattern: String,
    val replacement: String = "",
    val ignoreCase: Boolean = true,
) {
    /** Null when the pattern is invalid; invalid rules are skipped instead of crashing. */
    val regex: Regex? by lazy {
        runCatching {
            if (ignoreCase) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
        }.getOrNull()
    }
    val isValid: Boolean get() = regex != null
}

enum class SortOrder { PROVIDER, NAME, ADDED_NEWEST, RATING, YEAR_NEWEST }

enum class Quality(val tokens: List<String>) {
    SD(listOf("SD", "480P", "LQ")),
    HD(listOf("HD", "720P")),
    FHD(listOf("FHD", "FULLHD", "FULL HD", "1080P", "1080")),
    UHD(listOf("UHD", "4K", "2160P")),
}
