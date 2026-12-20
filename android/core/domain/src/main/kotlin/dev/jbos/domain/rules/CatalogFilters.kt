package dev.jbos.domain.rules

import dev.jbos.domain.CatalogItem
import dev.jbos.domain.Category
import java.text.Normalizer

object NameCleaner {
    private val whitespace = Regex("""\s+""")
    private val edgeSeparators = Regex("""^[\s|:\-–—•.]+|[\s|:\-–—•.]+$""")

    /** Applies rename rules in order, then collapses whitespace and trims dangling separators. */
    fun clean(name: String, rules: List<RenameRule>): String {
        var result = name
        for (rule in rules) {
            val regex = rule.regex ?: continue
            result = runCatching { regex.replace(result, rule.replacement) }.getOrDefault(result)
        }
        result = result.replace(whitespace, " ").replace(edgeSeparators, "")
        return result.ifBlank { name.trim() }
    }
}

object CategoryFilter {
    /** Hides categories by id, group or raw-name pattern, then applies rename rules to the display name. */
    fun apply(categories: List<Category>, rules: CatalogRules): List<Category> {
        val hidePatterns = rules.hiddenCategoryPatterns.mapNotNull {
            runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull()
        }
        return categories
            .filterNot { isHidden(it, rules) }
            .filterNot { cat -> hidePatterns.any { it.containsMatchIn(cat.rawName) } }
            .map { it.copy(name = NameCleaner.clean(it.rawName, rules.renameRules)) }
    }

    /** Hidden by its own id, or because its whole group is hidden (directly or by "show only"). */
    fun isHidden(category: Category, rules: CatalogRules): Boolean {
        if (category.id in rules.hiddenCategoryIds) return true
        if (rules.hiddenGroups.isEmpty() && rules.onlyGroups.isEmpty()) return false
        val group = CategoryGroups.groupOf(category.rawName) ?: return false
        return rules.isGroupHidden(group)
    }
}

object QualityDedupe {
    // Quality tags as whole words, optionally in brackets: "BBC One HD", "BBC One (FHD)", "BBC One [4K]".
    private val tokenToQuality: List<Pair<Regex, Quality>> = Quality.entries
        .flatMap { q -> q.tokens.map { it to q } }
        .sortedByDescending { it.first.length } // match "FHD" before "HD"
        .map { (token, q) ->
            Regex("""(?<![A-Z0-9])[\[(]?${Regex.escape(token)}[\])]?(?![A-Z0-9])""", RegexOption.IGNORE_CASE) to q
        }

    fun detectQuality(name: String): Quality? =
        tokenToQuality.firstOrNull { (regex, _) -> regex.containsMatchIn(name) }?.second

    /** Name with quality tags removed and normalised, used as the grouping key. */
    fun baseKey(name: String): String {
        var s = name
        tokenToQuality.forEach { (regex, _) -> s = regex.replace(s, " ") }
        return TitleNormalizer.normalize(s)
    }

    /**
     * Keeps one item per base name, choosing by [preference] (items with no quality tag rank
     * after all listed qualities). Output keeps the position of each group's first occurrence.
     */
    fun <T : CatalogItem> dedupe(items: List<T>, preference: List<Quality>): List<T> {
        fun rank(item: T): Int {
            val q = detectQuality(item.name) ?: return preference.size
            return preference.indexOf(q).let { if (it < 0) preference.size + 1 else it }
        }
        val groups = LinkedHashMap<String, MutableList<T>>()
        items.forEach { groups.getOrPut(baseKey(it.name)) { mutableListOf() }.add(it) }
        return groups.values.map { group -> group.minWith(compareBy<T> { rank(it) }.thenBy { it.providerOrder }) }
    }
}

object Sorting {
    fun <T : CatalogItem> sort(items: List<T>, order: SortOrder): List<T> = when (order) {
        SortOrder.PROVIDER -> items.sortedBy { it.providerOrder }
        SortOrder.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { TitleNormalizer.sortKey(it.name) })
        // Unknown values sort last; ties keep provider order.
        SortOrder.ADDED_NEWEST -> items.sortedWith(compareByDescending<T, Long?>(nullsFirst()) { it.addedEpochSec }.thenBy { it.providerOrder })
        SortOrder.RATING -> items.sortedWith(compareByDescending<T, Double?>(nullsFirst()) { it.rating }.thenBy { it.providerOrder })
        SortOrder.YEAR_NEWEST -> items.sortedWith(compareByDescending<T, Int?>(nullsFirst()) { it.year }.thenBy { it.providerOrder })
    }
}

/** Applies the item-level rules (dedupe, then sort). */
fun <T : CatalogItem> applyItemRules(items: List<T>, rules: CatalogRules): List<T> {
    val deduped = if (rules.dedupeQualities) QualityDedupe.dedupe(items, rules.qualityPreference) else items
    return Sorting.sort(deduped, rules.sortOrder)
}

object TitleNormalizer {
    private val diacritics = Regex("""\p{Mn}+""")
    private val nonAlnum = Regex("""[^a-z0-9]+""")
    private val leadingArticle = Regex("""^(the|a|an)\s+""", RegexOption.IGNORE_CASE)
    private val yearRegex = Regex("""[(\[]?\b((?:19|20)\d{2})\b[)\]]?""")

    /** Lower-case, accent-free, punctuation-free: for grouping and (later) search. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(diacritics, "")
            .lowercase()
            .replace(nonAlnum, " ")
            .trim()

    /** "The Matrix" sorts under M. */
    fun sortKey(text: String): String = text.trim().replace(leadingArticle, "")

    /** "Some Movie (2019)" → 2019. Takes the last year-like number, as titles can contain years. */
    fun extractYear(title: String): Int? =
        yearRegex.findAll(title).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
}
