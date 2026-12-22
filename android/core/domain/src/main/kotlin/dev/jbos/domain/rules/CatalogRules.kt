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
    /**
     * "Show only these countries". When not empty, every *country* group (see
     * [CategoryGroups.isCountry]) outside this set is hidden, including countries the provider
     * adds later. Theme groups ("4K|", "CS| CHRISTMAS") and untagged categories are unaffected.
     */
    val onlyGroups: Set<String> = emptySet(),
    /** Categories in these formats are hidden, e.g. every "ʰᵉᵛᶜ" copy (see [CategoryFormats]). */
    val hiddenFormats: Set<CategoryFormat> = emptySet(),
    /** Shown first, in this order. */
    val pinnedCategoryIds: List<String> = emptyList(),
    /** Hide heading rows such as "#### NEWS ####" (see [SeparatorRows]). */
    val hideSeparators: Boolean = true,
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
         * (channels), "EN - The Hangover (2011)" (movies), "IN-BG: …", "AR-SUBS - …", "PT/BR - …".
         * Case-sensitive and limited to short upper-case tags followed by a separator and a
         * space, so ordinary titles are left alone.
         */
        val COUNTRY_PREFIX = RenameRule("""^\s*[A-Z0-9][A-Z0-9/-]{0,7}\s*(?:\||:|\s-)\s+""", ignoreCase = false)
    }
}

/**
 * Groups categories by their leading tag. Live categories usually look like "UK| NEWS" and
 * movie categories like "EN - ACTION" or "PT/BR - NETFLIX". Most groups are countries or
 * languages; a few are themes ("4K| RELAX", "CS| CHRISTMAS").
 */
object CategoryGroups {
    // "UK| NEWS", "4K| RELAX", "EXYU| 24/7": a short tag before a bar.
    private val barPrefix = Regex("""^\s*([A-Za-z0-9][A-Za-z0-9+&-]{0,5})\s*\|""")

    // "EN - ACTION", "PT/BR - NETFLIX": a short UPPER-CASE tag, then " - ". Case-sensitive, so
    // a title such as "Top - Ten" doesn't become a group.
    // "AR-SUBS - …" and "AR-IN-S - …" (a language tag with suffixes) are allowed too.
    private val dashPrefix = Regex("""^\s*([A-Z0-9]{2,4}(?:[/-][A-Z0-9]{1,5}){0,2})\s+-\s""")

    // "PT/BR SERIE": a pair of country codes, then a space.
    private val pairPrefix = Regex("""^\s*([A-Z]{2,4}/[A-Z]{2,4})\s""")

    // Untagged categories that are still clearly one language: names in Arabic script, and the
    // Nordic words providers use instead of a tag ("SVENSKA BARN", "VIAPLAY ÍSLANDS KRAKKAR").
    private val arabicScript = Regex("""[\u0600-\u06FF]""")
    private val nordicWords = setOf(
        "NORDIC", "SVENSKA", "SVENSK", "DANSKE", "DANSK", "NORGE", "NORSK", "SUOMEN", "SUOMI", "ÍSLANDS",
    )

    // Categories named by country or language instead of a tag: "GERMANY KINDER", "GREECE KIDS",
    // "TURKISH ATV SERIES", "ESPAÑA SERIES". Only the first word counts, so "SOMALIA ENGLISH
    // SERIES" is Somali. English is left out on purpose: those categories stay untagged, so
    // "show only" never hides them.
    private val countryWords: Map<String, String> = buildMap {
        fun add(code: String, vararg words: String) = words.forEach { put(it, code) }
        add("DE", "GERMANY", "GERMAN", "DEUTSCH", "DEUTSCHLAND")
        add("FR", "FRANCE", "FRENCH")
        add("QC", "QUÉBEC", "QUEBEC")
        add("TR", "TURKISH", "TURKSIH", "TURKEY", "TÜRK", "TÜRKIYE")
        add("GR", "GREECE", "GREEK")
        add("IT", "ITALY", "ITALIAN", "ITALIA")
        add("IN", "INDIA", "INDIAN", "HINDI", "TAMIL", "TELUGU", "PUNJABI", "MALAYALAM", "BANGLA")
        add("AL", "ALBANIA", "ALBANIAN")
        add("AFR", "AFRICA", "AFRICAN")
        add("MT", "MALTA")
        add("SO", "SOMALIA", "SOMALI")
        add("PK", "PAKISTAN", "URDU")
        add("NL", "NETHERLANDS", "DUTCH", "HOLLAND")
        add("BE", "BELGIUM")
        add("PL", "POLSKA", "POLAND", "POLISH")
        add("ES", "ESPAÑA", "ESPANA", "SPAIN", "SPANISH")
        add("LATAM", "LATINO", "LATINA")
        add("PT", "PORTUGAL", "PORTUGUESE")
        add("BR", "BRAZIL", "BRASIL")
        add("IR", "PERSIAN", "IRAN", "FARSI")
        add("KU", "KURDISH")
        add("IL", "HEBREW", "ISRAEL")
        add("RO", "ROMANIA", "ROMANIAN")
        add("BG", "BULGARIA", "BULGARIYA", "BULGARIAN")
        add("HU", "HUNGARY", "HUNGARIAN")
        add("RU", "RUSSIA", "RUSSIAN", "RUSSAIN")
        add("CN", "CHINA", "CHINESE")
        add("PH", "PHILIPPINES", "FILIPINO", "TAGALOG")
        add("AR", "ARABIC")
        add("JP", "JAPAN", "JAPANESE")
        add("KR", "KOREA", "KOREAN")
        add("TH", "THAILAND", "THAI")
        add("VN", "VIETNAM", "VIETNAMESE")
        add("CZ", "CZECH")
        add("EXYU", "EXYU", "EX-YU", "BALKAN")
    }

    /**
     * The tag a title carries itself ("DE - Rick and Morty", "AR-SUBS - …", "UK| …"), or null.
     * Unlike [groupOf], words are not read as languages, so "Turkish Delight" has no tag.
     */
    fun tagOf(name: String): String? = (barTag(name) ?: dashTag(name))?.uppercase()

    // barPrefix and dashPrefix read by hand. tagOf runs on every copy of every film a list
    // shows, and each regex call on Android goes through ICU: on the Stick the two regexes were
    // much of the time a genre of films took to load. They must stay in step with the patterns.
    private fun isRegexSpace(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r'
    private fun isAsciiLetterOrDigit(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9'
    private fun isUpperOrDigit(c: Char) = c in 'A'..'Z' || c in '0'..'9'

    /** [barPrefix]'s tag: "UK| …", "4K | …". */
    private fun barTag(s: String): String? {
        val n = s.length
        var i = 0
        while (i < n && isRegexSpace(s[i])) i++
        val start = i
        if (i >= n || !isAsciiLetterOrDigit(s[i])) return null
        i++
        var run = 0
        while (i < n && (isAsciiLetterOrDigit(s[i]) || s[i] == '+' || s[i] == '&' || s[i] == '-')) { i++; run++ }
        if (run > 5) return null
        val end = i
        while (i < n && isRegexSpace(s[i])) i++
        return if (i < n && s[i] == '|') s.substring(start, end) else null
    }

    /** [dashPrefix]'s tag: "EN - …", "PT/BR - …", "AR-IN-S - …". */
    private fun dashTag(s: String): String? {
        val n = s.length
        var i = 0
        while (i < n && isRegexSpace(s[i])) i++
        val start = i
        while (i < n && isUpperOrDigit(s[i])) i++
        if (i - start !in 2..4) return null
        var parts = 0
        while (parts < 2 && i < n && (s[i] == '/' || s[i] == '-')) {
            var j = i + 1
            while (j < n && isUpperOrDigit(s[j])) j++
            if (j - (i + 1) !in 1..5) break
            i = j
            parts++
        }
        val end = i
        val spaceStart = i
        while (i < n && isRegexSpace(s[i])) i++
        if (i == spaceStart || i >= n || s[i] != '-') return null
        return if (i + 1 < n && isRegexSpace(s[i + 1])) s.substring(start, end) else null
    }

    /** The category's group, or null when it has no leading tag and no recognisable language. */
    fun groupOf(rawName: String): String? {
        (barPrefix.find(rawName) ?: dashPrefix.find(rawName))?.let { return it.groupValues[1].uppercase() }
        pairPrefix.find(rawName)?.groupValues?.get(1)?.takeIf { isCountry(it) }?.let { return it }
        val words = rawName.trim().uppercase().split(' ').filter { it.isNotEmpty() }
        if (words.size >= 2 && words[0] == "SOUTH" && words[1] == "AFRICA") return "ZA"
        words.firstOrNull()?.let { countryWords[it] }?.let { return it }
        if (arabicScript.containsMatchIn(rawName)) return "AR"
        if (words.any { it in nordicWords }) return "NORDIC"
        return null
    }

    /**
     * True when [group] names a country, region or language ("UK", "AR", "EXYU", "PT/BR",
     * "AR-SUBS"), as opposed to a theme ("4K", "CS" for Christmas, "TS" for tennis). "Show only"
     * hides other countries but keeps themes. Based on ISO 3166 codes plus tags IPTV providers
     * commonly use. A suffix after a dash ("AR-SUBS", "IN-CAM") doesn't change the country.
     */
    fun isCountry(group: String): Boolean = group.split('/').all { it.substringBefore('-') in COUNTRY_CODES }

    /** English tags: a copy tagged with one of these counts as English if any of them is shown. */
    val ENGLISH: Set<String> = setOf("EN", "UK", "GB", "US", "IE", "CA", "AU", "NZ")

    private val COUNTRY_CODES: Set<String> = (
        "AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ " +
            "BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK " +
            "DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ " +
            "GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH " +
            "KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM " +
            "MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF " +
            "PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM " +
            "SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US " +
            "UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW " +
            // Tags IPTV providers use: UK, languages, regions and former country codes.
            "UK EN ARB LAT LATAM ASIA AFR EXYU EX YU KU QC SU NORDIC SCAN"
        ).split(' ').toSet()
}

/** Whether every category in [group] is hidden, by an explicit hide or by "show only". */
fun CatalogRules.isGroupHidden(group: String): Boolean =
    group in hiddenGroups ||
        (onlyGroups.isNotEmpty() && group !in onlyGroups && CategoryGroups.isCountry(group))

/** "Show only [group]": every other country is hidden; themes and untagged categories stay. */
fun CatalogRules.showingOnly(group: String): CatalogRules =
    copy(onlyGroups = setOf(group), hiddenGroups = hiddenGroups - group)

/** Hides a shown group or shows a hidden one, whether "show only" is on or not. */
fun CatalogRules.withGroupToggled(group: String): CatalogRules =
    if (isGroupHidden(group)) {
        val hiddenByOnly = onlyGroups.isNotEmpty() && group !in onlyGroups && CategoryGroups.isCountry(group)
        copy(
            hiddenGroups = hiddenGroups - group,
            onlyGroups = if (hiddenByOnly) onlyGroups + group else onlyGroups,
        )
    } else if (group in onlyGroups && onlyGroups.size > 1) {
        copy(onlyGroups = onlyGroups - group)
    } else {
        // Removing the last "show only" country would show every country again, so hide it instead.
        copy(hiddenGroups = hiddenGroups + group)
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

/** [POPULAR]: by TMDB's popularity score, titles without one after the rest. */
enum class SortOrder { PROVIDER, NAME, ADDED_NEWEST, RATING, YEAR_NEWEST, POPULAR }

enum class Quality(val tokens: List<String>) {
    SD(listOf("SD", "480P", "LQ")),
    HD(listOf("HD", "720P")),
    FHD(listOf("FHD", "FULLHD", "FULL HD", "1080P", "1080")),
    UHD(listOf("UHD", "4K", "2160P")),
}
