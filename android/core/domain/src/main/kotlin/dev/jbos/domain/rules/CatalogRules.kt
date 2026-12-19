package dev.jbos.domain.rules

/**
 * User-configurable catalog clean-up. Phase 1 uses [CatalogRules.Default] (no changes beyond
 * whitespace tidying); later phases will persist and edit these. The logic is already tested.
 */
data class CatalogRules(
    /** Applied in order to category names (and optionally item names). */
    val renameRules: List<RenameRule> = emptyList(),
    val hiddenCategoryIds: Set<String> = emptySet(),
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
    }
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
