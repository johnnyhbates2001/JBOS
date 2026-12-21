package dev.jbos.domain.rules

import dev.jbos.domain.ContentType

/**
 * JBOS's own categories (TODO 43): Netflix-style genres for Movies and TV Shows, Sky-guide-style
 * genres for Live TV, in place of the provider's source-and-country categories.
 *
 * Each genre is matched by words: in the provider's category name ("EN - ACTION", "UK| SPORTS"),
 * in a series' genre string ("Animation / Comedy", "Komödie, Krimi") and in a channel's name
 * ("Sky Sports Main Event"). Words are matched on [TitleNormalizer.normalize]d text, at word
 * as whole words, so "news" doesn't match "Newsround", but "sport" matches "sports".
 */
enum class Genre(val type: ContentType, val label: String, internal val words: List<String>) {
    // Movies and TV Shows (one list for both; [forType] gives each its own copy).
    ACTION(ContentType.MOVIE, "Action & Adventure", listOf("action", "adventure", "abenteuer", "aventure", "aventura", "avventura", "azione", "accion", "acao", "superhero", "marvel", "war", "western", "krieg", "guerre", "guerra")),
    COMEDY(ContentType.MOVIE, "Comedy", listOf("comedy", "comedie", "comedia", "commedia", "komodie", "komedie", "komedi", "sitcom")),
    DRAMA(ContentType.MOVIE, "Drama", listOf("drama", "dramma", "drame", "soap", "telenovela", "novela", "dizi", "diziler")),
    THRILLER(ContentType.MOVIE, "Thriller & Mystery", listOf("thriller", "mystery", "suspense", "mystere", "misterio", "mistero")),
    HORROR(ContentType.MOVIE, "Horror", listOf("horror", "horreur", "terror", "terrore")),
    SCIFI(ContentType.MOVIE, "Sci-Fi & Fantasy", listOf("sci fi", "science fiction", "scifi", "fantasy", "fantastique", "fantasia", "fantastico", "fantasie")),
    ROMANCE(ContentType.MOVIE, "Romance", listOf("romance", "romantic", "romantik", "romantique", "romantico", "liebe")),
    CRIME(ContentType.MOVIE, "Crime", listOf("crime", "krimi", "policier", "crimen", "crimine", "policial", "gangster")),
    DOCUMENTARY(ContentType.MOVIE, "Documentaries", listOf("documentary", "documentaries", "docu", "doku", "dokumentation", "documentaire", "documental", "documentario", "documentari", "history", "nature")),
    ANIMATION(ContentType.MOVIE, "Animation & Anime", listOf("animation", "animated", "anime", "animi", "animacion", "animacao", "animazione", "cartoon", "cartoons", "dessin anime")),
    KIDS(ContentType.MOVIE, "Kids & Family", listOf("kids", "kid", "family", "familie", "famille", "familia", "famiglia", "children", "kinder", "enfants", "infantil", "infantiles", "bambini", "barn", "born", "lapset", "cocuklar", "disney junior", "nickelodeon", "cbbc", "cbeebies")),
    REALITY(ContentType.MOVIE, "Reality & Talk", listOf("reality", "talk", "game show", "tv show", "realite")),
    // Kinds of programme rather than film genres: the provider's category decides (TODO 50).
    MUSIC(ContentType.MOVIE, "Music & Concerts", listOf("music", "musik", "musique", "musica", "musical", "concert", "konzert", "music video")),
    STAGE(ContentType.MOVIE, "Stand-up & Stage", listOf("stand up", "standup", "theater", "theatre", "theatro", "teatro", "spectacle", "cabaret", "kabarett")),

    // Live TV.
    LIVE_ENTERTAINMENT(ContentType.LIVE, "Entertainment", listOf("entertainment", "general", "generalist", "unterhaltung", "divertissement", "intrattenimento")),
    LIVE_MOVIES(ContentType.LIVE, "Movies", listOf("movie", "movies", "cinema", "film", "films", "kino", "cine", "premiere")),
    LIVE_SPORT(ContentType.LIVE, "Sport", listOf("sport", "sports", "soccer", "football", "futbol", "fussball", "calcio", "f1", "formula 1", "nba", "nfl", "nhl", "mlb", "ufc", "boxing", "golf", "tennis", "cricket", "rugby", "racing", "wwe", "dazn", "espn", "eurosport", "eleven", "premier league", "laliga", "ppv")),
    LIVE_NEWS(ContentType.LIVE, "News", listOf("news", "nachrichten", "info", "noticias", "notizie", "actualite", "cnn", "bbc news", "sky news", "al jazeera", "bloomberg", "cnbc")),
    LIVE_KIDS(ContentType.LIVE, "Kids", listOf("kids", "kid", "children", "kinder", "enfants", "infantil", "bambini", "barn", "cartoon", "cartoons", "nickelodeon", "nick jr", "disney", "cbbc", "cbeebies", "boomerang", "baby")),
    LIVE_MUSIC(ContentType.LIVE, "Music", listOf("music", "musik", "musique", "musica", "mtv", "vh1", "radio", "hits", "concert")),
    LIVE_DOCUMENTARIES(ContentType.LIVE, "Documentaries", listOf("documentary", "documentaries", "docu", "doku", "discovery", "national geographic", "nat geo", "history", "animal planet", "science", "nature", "investigation")),
    LIVE_LIFESTYLE(ContentType.LIVE, "Lifestyle", listOf("lifestyle", "food", "cooking", "travel", "home", "fashion", "tlc", "hgtv", "shopping", "quest", "really")),
    LIVE_RELIGION(ContentType.LIVE, "Religion", listOf("religion", "religious", "islam", "islamic", "quran", "christian", "church", "god", "gospel", "catholic", "bible")),
    ;

    /**
     * A kind of programme (concerts, stand-up) more than a film genre: a title is in it when its
     * category says so, whatever genres TMDB gives it (TMDB files a concert under Documentary).
     */
    val byCategory: Boolean get() = this == MUSIC || this == STAGE

    /** The category id this genre has in the lists. Movies and TV Shows share genres. */
    fun categoryId(type: ContentType): String = "jbos:genre:${type.name.lowercase()}:$name"

    // One regex per genre: whole words, with an optional plural s ("sport" matches "sports", "war" not "warner").
    private val pattern: Regex by lazy {
        Regex("""(?<![a-z0-9])(?:""" + words.joinToString("|") { Regex.escape(it) } + """)s?(?![a-z0-9])""")
    }

    /** True when [text] (a category name, genre string or channel name) names this genre. */
    fun matches(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return matchesNormalized(TitleNormalizer.normalize(text))
    }

    /** As [matches], for text already [TitleNormalizer.normalize]d: normalise once, test every genre. */
    fun matchesNormalized(normalized: String): Boolean = pattern.containsMatchIn(normalized)

    companion object {
        /** The genres shown for [type]: the Netflix-style list for Movies and TV Shows, the Sky-style one for Live. */
        fun forType(type: ContentType): List<Genre> =
            entries.filter { if (type == ContentType.LIVE) it.type == ContentType.LIVE else it.type == ContentType.MOVIE }

        /** The genre behind a category id from [categoryId], or null. */
        fun fromCategoryId(categoryId: String?): Pair<ContentType, Genre>? {
            if (categoryId == null || !categoryId.startsWith(PREFIX)) return null
            val parts = categoryId.removePrefix(PREFIX).split(':')
            if (parts.size != 2) return null
            val type = ContentType.entries.firstOrNull { it.name.lowercase() == parts[0] } ?: return null
            val genre = entries.firstOrNull { it.name == parts[1] } ?: return null
            return type to genre
        }

        /** "Recently added": every visible title, newest first. */
        fun recentId(type: ContentType): String = "jbos:genre:${type.name.lowercase()}:RECENT"

        fun isRecent(categoryId: String?): Boolean = categoryId != null && categoryId.startsWith(PREFIX) && categoryId.endsWith(":RECENT")

        /** Live channels that fit no genre. */
        fun otherId(): String = "jbos:genre:live:OTHER"

        fun isGenreId(categoryId: String?): Boolean = categoryId != null && categoryId.startsWith(PREFIX)

        /**
         * The genres of a title or channel, from its provider category name, its own genre string
         * (series) and its name (channels). A channel's name decides when it names a genre
         * ("Sky Sports 1" in a "UK| GENERAL" category is Sport); otherwise its category does.
         */
        // Every genre word or phrase -> its genres, per list: a lookup instead of a regex per genre,
        // which matters with tens of thousands of channel names on a Stick.
        private val byWord: Map<Boolean, Map<String, List<Genre>>> by lazy {
            listOf(true, false).associateWith { live ->
                entries.filter { (it.type == ContentType.LIVE) == live }
                    .flatMap { g -> g.words.map { it to g } }
                    .groupBy({ it.first }, { it.second })
            }
        }

        /**
         * Lower-case words of [text], as [TitleNormalizer.normalize] would give them, but by hand:
         * accented Latin letters lose their accents, anything else that isn't a letter or digit
         * (superscript tags like ᴴᴰ, other scripts) separates words. Genre words are all Latin.
         */
        private fun words(text: String): List<String> {
            val out = ArrayList<String>(8)
            val word = StringBuilder()
            for (c in text) {
                if (c in 'a'..'z' || c in '0'..'9') word.append(c)
                else if (c in 'A'..'Z') word.append(c + 32)
                else if (c.code in 0xC0..0x24F && c.isLetter()) word.append(fold(c))
                else if (word.isNotEmpty()) { out += word.toString(); word.setLength(0) }
            }
            if (word.isNotEmpty()) out += word.toString()
            return out
        }

        private val folded = HashMap<Char, String>()

        /** "Ö" -> "o". */
        private fun fold(c: Char): String = synchronized(folded) {
            folded.getOrPut(c) { TitleNormalizer.normalize(c.toString()) }
        }

        /** The genres [text] names (whole words or phrases, plural s allowed), in list order. */
        fun named(type: ContentType, text: String?): List<Genre> {
            if (text.isNullOrBlank()) return emptyList()
            val words = words(text)
            val table = byWord.getValue(type == ContentType.LIVE)
            val found = HashSet<Genre>()
            for (i in words.indices) {
                var phrase = ""
                for (j in i until minOf(i + 3, words.size)) {
                    phrase = if (j == i) words[j] else phrase + " " + words[j]
                    table[phrase]?.let(found::addAll)
                    if (phrase.endsWith('s')) table[phrase.dropLast(1)]?.let(found::addAll)
                }
            }
            return if (found.isEmpty()) emptyList() else forType(type).filter { it in found }
        }

        fun of(type: ContentType, categoryName: String?, genre: String? = null, name: String? = null): Set<Genre> {
            return if (type == ContentType.LIVE) {
                named(type, name).ifEmpty { named(type, categoryName) }.toSet()
            } else {
                (named(type, categoryName) + named(type, genre)).toSet()
            }
        }

        /** TMDB's film genre ids -> JBOS genres. History, music and TV-film have no genre of their own. */
        fun fromTmdb(ids: List<Int>): Set<Genre> = ids.mapNotNull { TMDB[it] }.toSet()

        private val TMDB = mapOf(
            28 to ACTION, 12 to ACTION, 10752 to ACTION, 37 to ACTION,
            35 to COMEDY, 18 to DRAMA, 53 to THRILLER, 9648 to THRILLER, 27 to HORROR,
            878 to SCIFI, 14 to SCIFI, 10749 to ROMANCE, 80 to CRIME, 99 to DOCUMENTARY,
            16 to ANIMATION, 10751 to KIDS,
        )

        /** Stored form of a film's genres: "|ACTION|COMEDY|" (so a LIKE '%|ACTION|%' finds it); "" for none. */
        fun encode(genres: Set<Genre>): String = if (genres.isEmpty()) "" else genres.joinToString("|", "|", "|") { it.name }

        fun decode(stored: String?): Set<Genre> =
            stored.orEmpty().split('|').mapNotNull { n -> entries.firstOrNull { it.name == n } }.toSet()

        private const val PREFIX = "jbos:genre:"
    }
}
