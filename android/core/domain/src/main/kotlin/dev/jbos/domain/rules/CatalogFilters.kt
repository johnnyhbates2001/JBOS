package dev.jbos.domain.rules

import dev.jbos.domain.CatalogItem
import dev.jbos.domain.Category
import java.text.Normalizer

object NameCleaner {

    /** Applies rename rules in order, then collapses whitespace and trims dangling separators. */
    fun clean(name: String, rules: List<RenameRule>): String {
        var result = name
        for (rule in rules) {
            val regex = rule.regex ?: continue
            result = runCatching { regex.replace(result, rule.replacement) }.getOrDefault(result)
        }
        result = collapseSpaces(result).trim { it.isWhitespace() || it in EDGE_SEPARATORS }
        return result.ifBlank { name.trim() }
    }

    // Separators left dangling at either end once tags have gone: "Movies  - ".
    private const val EDGE_SEPARATORS = "|:-–—•."

    // By hand rather than a regex: clean runs on every name a list shows, and each regex call is
    // slow on the Stick.
    private fun collapseSpaces(s: String): String {
        if (s.none { it.isWhitespace() && it != ' ' } && !s.contains("  ")) return s
        val out = StringBuilder(s.length)
        var inSpace = false
        for (c in s) {
            if (c.isWhitespace()) {
                if (!inSpace) out.append(' ')
                inSpace = true
            } else {
                out.append(c)
                inSpace = false
            }
        }
        return out.toString()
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

    // The same tokens, longest first, for detectQuality's hand-written search.
    private val tokensByLength: List<Pair<String, Quality>> = Quality.entries
        .flatMap { q -> q.tokens.map { it to q } }
        .sortedByDescending { it.first.length }

    /**
     * The quality a name is tagged with, as the [tokenToQuality] patterns find it: a token not
     * inside a word, in any case. Read by hand: it runs on every copy of every film a genre
     * shows, and thirteen regexes a name were most of the time a genre took to load on the Stick.
     */
    fun detectQuality(name: String): Quality? =
        tokensByLength.firstOrNull { (token, _) -> hasToken(name, token) }?.second

    private fun hasToken(name: String, token: String): Boolean {
        val last = name.length - token.length
        var at = 0
        while (at <= last) {
            if ((at == 0 || !isAsciiWordChar(name[at - 1])) &&
                (at == last || !isAsciiWordChar(name[at + token.length])) &&
                asciiMatchesAt(name, at, token)
            ) return true
            at++
        }
        return false
    }

    private fun asciiMatchesAt(name: String, at: Int, token: String): Boolean {
        for (i in token.indices) {
            val c = name[at + i]
            val upper = if (c in 'a'..'z') c - 32 else c
            if (upper != token[i]) return false
        }
        return true
    }

    private fun isAsciiWordChar(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9'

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
     * stands for the group. A copy named without its year ("EN - The Holiday") joins the copies
     * with one ("NF - The Holiday (2006)") when that is the only year the title comes with; with
     * two years ("The Grinch (2000)", "(2018)") it can't tell which, and stays on its own.
     */
    fun <T : CatalogItem> group(items: List<T>, keyOf: (T) -> String = { key(it.name) }, pick: (List<T>) -> T): List<T> {
        val groups = LinkedHashMap<String, MutableList<T>>()
        items.forEach { groups.getOrPut(keyOf(it)) { mutableListOf() }.add(it) }
        val merged = mergeUndated(groups)
        return merged.map { if (it.size == 1) it[0] else pick(it) }
    }

    /** A year in brackets, as providers write it: "(2006)", "[2006]". Not a year in the title itself ("Blade Runner 2049"). */
    private fun bracketedYear(name: String): String? {
        val n = name.length
        for (open in 0 until n) {
            if (name[open] != '(' && name[open] != '[') continue
            var i = open + 1
            while (i < n && name[i].isRegexSpace()) i++
            if (i + 4 > n) continue
            val y = name.substring(i, i + 4)
            if (!(y.startsWith("19") || y.startsWith("20")) || !y[2].isDigit09() || !y[3].isDigit09()) continue
            i += 4
            while (i < n && name[i].isRegexSpace()) i++
            if (i < n && (name[i] == ')' || name[i] == ']')) return y
        }
        return null
    }

    private fun Char.isRegexSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\u000B' || this == '\u000C' || this == '\r'
    private fun Char.isDigit09() = this in '0'..'9'

    private fun <T : CatalogItem> mergeUndated(groups: LinkedHashMap<String, MutableList<T>>): List<MutableList<T>> {
        // The dated keys, by the key they would have without their year.
        val datedByStem = HashMap<String, MutableList<String>>()
        for ((k, members) in groups) {
            val year = bracketedYear(members[0].name) ?: continue
            if (!k.endsWith(" $year")) continue
            datedByStem.getOrPut(k.removeSuffix(" $year")) { mutableListOf() }.add(k)
        }
        if (datedByStem.isEmpty()) return groups.values.toList()
        val position = HashMap<String, Int>()
        groups.keys.forEachIndexed { i, k -> position[k] = i }
        val into = HashMap<String, String>() // undated key -> the dated key it joins
        for ((stem, dated) in datedByStem) if (dated.size == 1 && stem in groups) into[stem] = dated[0]
        if (into.isEmpty()) return groups.values.toList()
        val out = ArrayList<Pair<Int, MutableList<T>>>(groups.size)
        for ((k, members) in groups) {
            if (k in into) continue
            val joining = into.entries.firstOrNull { it.value == k }?.key
            if (joining == null) out += position.getValue(k) to members
            else {
                // Both lists keep their order; the group sits where its first copy did.
                val first = minOf(position.getValue(k), position.getValue(joining))
                val all = if (position.getValue(joining) < position.getValue(k)) groups.getValue(joining) + members else members + groups.getValue(joining)
                out += first to all.toMutableList()
            }
        }
        return out.sortedBy { it.first }.map { it.second }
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
    fun isLanguageHidden(name: String, rules: CatalogRules): Boolean = hiddenByTag(CategoryGroups.tagOf(name), rules)

    private fun hiddenByTag(tag: String?, rules: CatalogRules): Boolean {
        if (tag == null) return false
        // "EN-CAM" and "AR-SUBS" are in the language before the dash.
        val language = tag.substringBefore('-')
        if (language in CategoryGroups.ENGLISH && CategoryGroups.ENGLISH.any { !rules.isGroupHidden(it) }) return false
        return rules.isGroupHidden(tag) && rules.isGroupHidden(language)
    }

    /** 0: English or untagged; 1: a theme ("MAX - …"); 2: another shown language; 3: a hidden one. */
    fun languageRank(name: String, rules: CatalogRules): Int = rankByTag(CategoryGroups.tagOf(name), rules)

    private fun rankByTag(tag: String?, rules: CatalogRules): Int {
        if (tag == null) return 0
        return when {
            hiddenByTag(tag, rules) -> 3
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
    ): T = bestOf(copies, rules, picks, hasPoster) { CategoryGroups.tagOf(it.name) }

    /**
     * [best], with each copy's tag from [tagOf] and each copy scored once. The checks are
     * regexes: run inside a comparator, again on every comparison, they were most of the time a
     * genre took to load on the Stick.
     */
    private inline fun <T : CatalogItem> bestOf(copies: List<T>, rules: CatalogRules, picks: Set<Long>, hasPoster: (T) -> Boolean, tagOf: (T) -> String?): T {
        copies.firstOrNull { it.id in picks }?.let { return it }
        var best = 0
        var bestScore = Int.MAX_VALUE
        copies.forEachIndexed { i, c ->
            // Language first, then no cinema recording, then a format not hidden, then a poster;
            // ties go to the first listed.
            val score = rankByTag(tagOf(c), rules) * 8 +
                (if (isCinemaRip(c.name)) 4 else 0) +
                (if (isFormatHidden(c.name, rules)) 2 else 0) +
                (if (hasPoster(c)) 0 else 1)
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return copies[best]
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
    ): List<T> {
        // Each copy's tag, read once: for the hidden-language filter, and again to choose a copy.
        val tags = java.util.IdentityHashMap<T, String?>(items.size)
        val shown = items.filter { item ->
            val tag = CategoryGroups.tagOf(item.name)
            tags[item] = tag
            !hiddenByTag(tag, rules)
        }
        return TitleDedupe.group(shown, keyOf) { copies -> bestOf(copies, rules, picks, hasPoster) { tags[it] } }
    }
}
