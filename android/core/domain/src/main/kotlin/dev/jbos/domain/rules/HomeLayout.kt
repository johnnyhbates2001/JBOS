package dev.jbos.domain.rules

import dev.jbos.domain.ContentType

/** The home page's built-in rows, in their default order. The featured film always stays on top. */
enum class HomeRow(val id: String, val title: String) {
    CONTINUE("continue", "Continue watching"),
    LIVE("live", "Live now"),
    COMING_UP("coming", "Coming up for you"),
    NEW_EPISODES("new", "New episodes"),
    /** Trakt's recommendations the provider has (TODO 26); "for both of you" on Household. */
    FOR_YOU_MOVIES("foryou-movies", "Films for you"),
    FOR_YOU_SERIES("foryou-series", "TV shows for you"),
    RECENT_CHANNELS("recent", "Recent channels"),
    RECENT_MOVIES("movies", "Recently added movies"),
    RECENT_SERIES("series", "Recently updated TV shows"),
    APPS("apps", "Apps"),
    ;

    companion object {
        fun byId(id: String): HomeRow? = entries.firstOrNull { it.id == id }
    }
}

/** One row of the home page: a built-in one, or a Movies or TV Shows category pinned by the user. */
sealed interface HomeSlot {
    /** Stable id, used in settings and as the row's key. */
    val key: String

    data class BuiltIn(val row: HomeRow) : HomeSlot {
        override val key: String get() = row.id
    }

    data class Pinned(val type: ContentType, val categoryId: String) : HomeSlot {
        override val key: String get() = "$PINNED_PREFIX${type.name}:$categoryId"
    }

    companion object {
        const val PINNED_PREFIX = "cat:"

        fun parse(key: String): HomeSlot? {
            if (key.startsWith(PINNED_PREFIX)) {
                val rest = key.removePrefix(PINNED_PREFIX)
                val type = rest.substringBefore(':', "")
                val id = rest.substringAfter(':', "")
                val t = ContentType.entries.firstOrNull { it.name == type } ?: return null
                if (t == ContentType.LIVE || id.isEmpty()) return null
                return Pinned(t, id)
            }
            return HomeRow.byId(key)?.let(::BuiltIn)
        }
    }
}

data class HomeLayoutEntry(val slot: HomeSlot, val visible: Boolean = true)

/**
 * The order of the home page's rows and which are hidden (Settings → Home page, item 31).
 * Stored as comma-separated keys, a hidden one prefixed with "-": "continue,-live,cat:MOVIE:10".
 */
data class HomeLayout(val entries: List<HomeLayoutEntry>) {
    val visible: List<HomeSlot> get() = entries.filter { it.visible }.map { it.slot }

    fun encode(): String = entries.joinToString(",") { (if (it.visible) "" else "-") + it.slot.key }

    /** Moves the row [key] up (-1) or down (+1). */
    fun move(key: String, delta: Int): HomeLayout {
        val i = entries.indexOfFirst { it.slot.key == key }
        val j = i + delta
        if (i < 0 || j !in entries.indices) return this
        val list = entries.toMutableList()
        list.add(j, list.removeAt(i))
        return HomeLayout(list)
    }

    fun setVisible(key: String, visible: Boolean): HomeLayout =
        HomeLayout(entries.map { if (it.slot.key == key) it.copy(visible = visible) else it })

    fun isPinned(type: ContentType, categoryId: String): Boolean =
        entries.any { it.slot == HomeSlot.Pinned(type, categoryId) }

    /** Adds a category row at the end (or shows it again if it was hidden). */
    fun pin(type: ContentType, categoryId: String): HomeLayout {
        val slot = HomeSlot.Pinned(type, categoryId)
        return if (entries.any { it.slot == slot }) setVisible(slot.key, true) else HomeLayout(entries + HomeLayoutEntry(slot))
    }

    fun unpin(type: ContentType, categoryId: String): HomeLayout =
        HomeLayout(entries.filterNot { it.slot == HomeSlot.Pinned(type, categoryId) })

    companion object {
        val DEFAULT = HomeLayout(HomeRow.entries.map { HomeLayoutEntry(HomeSlot.BuiltIn(it)) })

        /**
         * Reads a stored layout. Unknown or repeated keys are dropped; built-in rows missing from it
         * (added in a later version) go in after the row that precedes them by default.
         */
        fun parse(stored: String?): HomeLayout {
            if (stored.isNullOrBlank()) return DEFAULT
            val seen = HashSet<String>()
            val list = stored.split(',').mapNotNull { raw ->
                val token = raw.trim()
                val hidden = token.startsWith("-")
                val slot = HomeSlot.parse(token.removePrefix("-")) ?: return@mapNotNull null
                if (!seen.add(slot.key)) null else HomeLayoutEntry(slot, visible = !hidden)
            }.toMutableList()
            HomeRow.entries.forEachIndexed { i, row ->
                if (row.id in seen) return@forEachIndexed
                val before = HomeRow.entries.take(i).lastOrNull { prev -> list.any { it.slot.key == prev.id } }
                val at = before?.let { b -> list.indexOfFirst { it.slot.key == b.id } + 1 } ?: 0
                list.add(at, HomeLayoutEntry(HomeSlot.BuiltIn(row)))
            }
            return HomeLayout(list)
        }
    }
}
