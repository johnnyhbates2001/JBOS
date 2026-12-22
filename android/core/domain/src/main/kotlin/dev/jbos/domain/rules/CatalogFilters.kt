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

/**
 * Adult content: the provider's "FOR ADULTS" categories (films and live channels) are never shown,
 * whatever the user's hide settings, and never listed to show again. "Adult Swim" is cartoons.
 */
object AdultContent {
    private val words = Regex("""(?<![a-z0-9])(?:adults?|xxx|porn\w*|erotic\w*|erotik|18\s*\+|\+\s*18)(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private val adultSwim = Regex("""adult[\s_-]*swim""", RegexOption.IGNORE_CASE)

    fun isAdultCategory(name: String): Boolean = words.containsMatchIn(name) && !adultSwim.containsMatchIn(name)
}

object CategoryFilter {
    /**
     * Hides categories by id, group, format or raw-name pattern, applies rename rules to the
     * display name, and moves pinned categories to the top (in the order they were pinned).
     */
    fun apply(categories: List<Category>, rules: CatalogRules): List<Category> {
        val hidePatterns = rules.hiddenCategoryPatterns.mapNotNull {
            runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull()
        }
        val visible = categories
            .filterNot { isHidden(it, rules) }
            .filterNot { cat -> hidePatterns.any { it.containsMatchIn(cat.rawName) } }
            .map { it.copy(name = NameCleaner.clean(it.rawName, rules.renameRules)) }
        return pinnedFirst(visible, rules.pinnedCategoryIds)
    }

    /** Hidden by its own id, its format ("ʰᵉᵛᶜ" copies), or its whole group (directly or by "show only"). */
    fun isHidden(category: Category, rules: CatalogRules): Boolean {
        if (category.id in rules.hiddenCategoryIds) return true
        if (AdultContent.isAdultCategory(category.rawName)) return true
        if (rules.hiddenFormats.isNotEmpty() && CategoryFormats.of(category.rawName).any { it in rules.hiddenFormats }) return true
        if (rules.hiddenGroups.isEmpty() && rules.onlyGroups.isEmpty()) return false
        val group = CategoryGroups.groupOf(category.rawName) ?: return false
        return rules.isGroupHidden(group)
    }

    /** Pinned categories first, in pin order; the rest keep their order. */
    fun pinnedFirst(categories: List<Category>, pinnedIds: List<String>): List<Category> {
        if (pinnedIds.isEmpty()) return categories
        val byId = categories.associateBy { it.id }
        val pinned = pinnedIds.mapNotNull { byId[it] }
        val pinnedSet = pinned.mapTo(HashSet()) { it.id }
        return pinned + categories.filterNot { it.id in pinnedSet }
    }
}

/** Formats a category can be a copy in, which the user may hide in one go. */
enum class CategoryFormat(val label: String) { HEVC("HEVC"), SD("SD") }

/**
 * Detects format tags in category names: "UK| GENERAL ʰᵉᵛᶜ" is an HEVC copy and "UK| SPORT SD ⱽᴵᴾ"
 * an SD copy of other categories. Providers write tags as plain words or in superscript letters.
 */
object CategoryFormats {
    private val hevc = Regex("""ʰᵉᵛᶜ|ᴴᴱⱽᶜ|(?<![A-Za-z0-9])(HEVC|H\.?265)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val sd = Regex("""ˢᴰ|(?<![A-Za-z0-9])SD(?![A-Za-z0-9])""")

    fun of(rawName: String): Set<CategoryFormat> = buildSet {
        if (hevc.containsMatchIn(rawName)) add(CategoryFormat.HEVC)
        if (sd.containsMatchIn(rawName)) add(CategoryFormat.SD)
    }
}

/**
 * Providers put fake "channels" in lists as headings, e.g. "####### NEWS #######" or
 * "===== SPORTS =====". They can't be played, so they are hidden.
 */
object SeparatorRows {
    private val separator = Regex("""^\s*[#=*~_\-–—•▬■◆●]{3,}""")

    fun isSeparator(name: String): Boolean = separator.containsMatchIn(name)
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
    /** [popularity]: TMDB's score by item id, for [SortOrder.POPULAR]. */
    fun <T : CatalogItem> sort(items: List<T>, order: SortOrder, popularity: Map<Long, Double> = emptyMap()): List<T> = when (order) {
        SortOrder.PROVIDER -> items.sortedBy { it.providerOrder }
        SortOrder.NAME -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { TitleNormalizer.sortKey(it.name) })
        // Unknown values sort last; ties keep provider order.
        SortOrder.ADDED_NEWEST -> items.sortedWith(compareByDescending<T, Long?>(nullsFirst()) { it.addedEpochSec }.thenBy { it.providerOrder })
        SortOrder.RATING -> items.sortedWith(compareByDescending<T, Double?>(nullsFirst()) { it.rating }.thenBy { it.providerOrder })
        SortOrder.YEAR_NEWEST -> items.sortedWith(compareByDescending<T, Int?>(nullsFirst()) { it.year }.thenBy { it.providerOrder })
        SortOrder.POPULAR -> items.sortedWith(compareByDescending<T, Double?>(nullsFirst()) { popularity[it.id] }.thenBy { it.providerOrder })
    }
}

/** Applies the item-level rules (heading rows, dedupe, then sort). */
fun <T : CatalogItem> applyItemRules(items: List<T>, rules: CatalogRules, popularity: Map<Long, Double> = emptyMap()): List<T> {
    val real = if (rules.hideSeparators) items.filterNot { SeparatorRows.isSeparator(it.name) } else items
    val deduped = if (rules.dedupeQualities) QualityDedupe.dedupe(real, rules.qualityPreference) else real
    return Sorting.sort(deduped, rules.sortOrder, popularity)
}

object TitleNormalizer {
    private val diacritics = Regex("""\p{Mn}+""")
    private val nonAlnum = Regex("""[^a-z0-9]+""")
    private val leadingArticle = Regex("""^(the|a|an)\s+""", RegexOption.IGNORE_CASE)
    private val yearRegex = Regex("""[(\[]?\b((?:19|20)\d{2})\b[)\]]?""")

    /** Lower-case, accent-free, punctuation-free: for grouping and (later) search. */
    fun normalize(text: String): String =
        // Plain ASCII needs no accent stripping, and skipping it is much quicker on a Stick.
        (if (text.all { it.code < 128 }) text else Normalizer.normalize(text, Normalizer.Form.NFD))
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

/**
 * Spots the same title listed several times: providers repeat a film per language, country
 * or quality ("IN - Udta Teer (2026)", "AR-IN-S - Udta Teer (2026)", "Udta Teer (2026) 4K").
 */
object TitleDedupe {
    // Leading provider tags: "UK|", "4K | ", "IN - ", "AR-IN-S - ", "IN-CAM - ", "4K-D+ - ", "NF: ".
    // Dash and colon tags must be upper case, so titles like "Mission: Impossible" survive.
    private val leadingTags = listOf(
        Regex("""^\s*[A-Za-z0-9+&]{1,6}(?:[-/][A-Za-z0-9]{1,6})*\s*\|\s*"""),
        Regex("""^\s*[A-Z0-9+]{1,6}(?:[-/][A-Z0-9+]{1,6})*\s+[-–]\s+"""),
        Regex("""^\s*[A-Z0-9]{2,4}\s*:\s+"""),
    )

    private val bracketed = Regex("""\s*[(\[][^)\]]*[)\]]""")

    // A list position before the title: "EN-TOP - 250. Laapataa Ladies (2024)".
    private val rank = Regex("""^\s*\d{1,3}\.\s+""")

    // Video codec and encoding tags: "Spiderhead (2022) HEVC", "Dune x265 10bit".
    private val codec = Regex("""(?<![A-Za-z0-9])[\[(]?(?:HEVC|[HX]\.?26[45]|AVC|10[ -]?BIT)[\])]?(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    // Quality tags left at the end of a title once the year has gone: "Dune 4K", "Dune UHD".
    private val trailingQuality = Regex("""(?:\s+[\[(]?(?:SD|HD|FHD|UHD|FULL ?HD|4K|480P|720P|1080P|2160P)[\])]?)+\s*$""", RegexOption.IGNORE_CASE)

    /** The name without leading provider tags ("SOC - ", "4K-D+ - "): what the provider calls it. */
    fun withoutTags(name: String): String {
        var s = name
        repeat(2) { leadingTags.forEach { tag -> s = tag.replaceFirst(s, "") } }
        return s
    }

    /** The name without leading provider tags and list positions. */
    private fun untagged(name: String): String {
        var s = name
        repeat(2) { leadingTags.forEach { tag -> s = tag.replaceFirst(s, "") } }
        return s.replaceFirst(rank, "")
    }

    /**
     * The title as a person would type it: "EN - Rick and Morty (2013) (US)" -> "Rick and Morty".
     * Used to look titles up elsewhere (TVmaze, TMDB, Trakt), so tags, list positions, years,
     * bracketed notes, codecs and quality go.
     */
    fun plainTitle(name: String): String {
        val s = untagged(name).replace(bracketed, "").replace(codec, " ").replace(Regex("""\s+"""), " ").trim()
        return s.replace(trailingQuality, "").trim().ifBlank { s }.ifBlank { name.trim() }
    }

    /** The title without provider, codec and quality tags, normalised: equal keys mean the same title. */
    fun key(name: String): String =
        QualityDedupe.baseKey(untagged(name).replace(codec, " ")).ifBlank { TitleNormalizer.normalize(name) }

    /**
     * What tells this copy apart from the others: its provider tags and quality, e.g. "IN-CAM",
     * "AR-IN-S" or "UK · UHD". Null for an untagged copy.
     */
    fun versionLabel(name: String): String? {
        val tags = mutableListOf<String>()
        var s = name
        repeat(2) {
            leadingTags.forEach { tag ->
                tag.find(s)?.let { m ->
                    tags += m.value.trim().trimEnd('|', '-', '–', ':').trim()
                    s = s.substring(m.range.last + 1)
                }
            }
        }
        QualityDedupe.detectQuality(s)?.let { tags += it.name }
        codec.find(s)?.let { tags += it.value.trim('[', ']', '(', ')').uppercase() }
        return tags.filter { it.isNotBlank() }.distinct().joinToString(" · ").ifBlank { null }
    }

    /**
     * One item per title, at the position of the title's first copy; [pick] chooses which copy
     * stands for the group.
     */
    fun <T : CatalogItem> group(items: List<T>, keyOf: (T) -> String = { key(it.name) }, pick: (List<T>) -> T): List<T> {
        val groups = LinkedHashMap<String, MutableList<T>>()
        items.forEach { groups.getOrPut(keyOf(it)) { mutableListOf() }.add(it) }
        return groups.values.map { if (it.size == 1) it[0] else pick(it) }
    }

    /** Keeps the first item of each title (so the newest, when [items] are newest first). */
    fun <T : CatalogItem> distinct(items: Sequence<T>): Sequence<T> = items.distinctBy { key(it.name) }
}

/**
 * Chooses which copy of a title stands for it and plays (TODO 48). Providers list a film or
 * show once per language, country and quality; the user sees one entry and JBOS picks:
 * a copy picked by hand first, then English or untagged copies, then other shown languages;
 * then no cinema recordings (CAM/TS); then a format the user hasn't hidden; then one with a
 * poster; then the first listed.
 */
object CopyPicker {
    // Cinema recordings: "IN-CAM - …", "… HDCAM", "(TS)". Upper case only, so words survive.
    private val cinemaRip = Regex("""(?<![A-Za-z])(?:HD)?(?:CAM|TS|TC|TELESYNC|TELECINE)(?![A-Za-z])""")
    private val hevc = Regex("""(?<![A-Za-z0-9])(HEVC|H\.?265|x265)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    /** True when [name]'s own tag ("DE - …", "AR-SUBS - …") is a language or country the user hides. */
    fun isLanguageHidden(name: String, rules: CatalogRules): Boolean {
        val tag = CategoryGroups.tagOf(name) ?: return false
        // "EN-CAM" and "AR-SUBS" are in the language before the dash.
        val language = tag.substringBefore('-')
        if (language in CategoryGroups.ENGLISH && CategoryGroups.ENGLISH.any { !rules.isGroupHidden(it) }) return false
        return rules.isGroupHidden(tag) && rules.isGroupHidden(language)
    }

    /** 0: English or untagged; 1: a theme ("MAX - …"); 2: another shown language; 3: a hidden one. */
    fun languageRank(name: String, rules: CatalogRules): Int {
        val tag = CategoryGroups.tagOf(name) ?: return 0
        return when {
            isLanguageHidden(name, rules) -> 3
            tag.substringBefore('-') in CategoryGroups.ENGLISH -> 0
            !CategoryGroups.isCountry(tag) -> 1
            else -> 2
        }
    }

    fun isCinemaRip(name: String): Boolean = cinemaRip.containsMatchIn(name)

    /** In a format the user hides: HEVC (4K copies usually are) or SD. */
    fun isFormatHidden(name: String, rules: CatalogRules): Boolean {
        if (rules.hiddenFormats.isEmpty()) return false
        val quality = QualityDedupe.detectQuality(name)
        if (CategoryFormat.HEVC in rules.hiddenFormats && (hevc.containsMatchIn(name) || quality == Quality.UHD)) return true
        return CategoryFormat.SD in rules.hiddenFormats && quality == Quality.SD
    }

    /** The copy to show and play among [copies] (all one title). */
    fun <T : CatalogItem> best(
        copies: List<T>,
        rules: CatalogRules,
        picks: Set<Long> = emptySet(),
        hasPoster: (T) -> Boolean = { true },
    ): T {
        copies.firstOrNull { it.id in picks }?.let { return it }
        return copies.withIndex().minWith(
            compareBy<IndexedValue<T>>(
                { languageRank(it.value.name, rules) },
                { if (isCinemaRip(it.value.name)) 1 else 0 },
                { if (isFormatHidden(it.value.name, rules)) 1 else 0 },
                { if (hasPoster(it.value)) 0 else 1 },
                { it.index },
            ),
        ).value
    }

    /**
     * One entry per title across [items] (Search, lists that mix categories): copies in hidden
     * languages are dropped, the rest grouped by [TitleDedupe.key], each group shown by its best
     * copy at the position of its first.
     */
    fun <T : CatalogItem> onePerTitle(
        items: List<T>,
        rules: CatalogRules,
        picks: Set<Long> = emptySet(),
        /** Each item's [TitleDedupe.key]: pass the one stored at sync when there is one, as working it out is slow on a Stick. */
        keyOf: (T) -> String = { TitleDedupe.key(it.name) },
        hasPoster: (T) -> Boolean = { true },
    ): List<T> = TitleDedupe.group(items.filterNot { isLanguageHidden(it.name, rules) }, keyOf) { best(it, rules, picks, hasPoster) }
}
