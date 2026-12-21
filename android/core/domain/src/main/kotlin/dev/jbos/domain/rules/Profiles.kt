package dev.jbos.domain.rules

/**
 * A person watching (TODO 10). The household profile ([HOUSEHOLD_ID]) is always there and holds
 * everything saved before profiles existed. Each profile has its own favourites, channel lists,
 * Continue watching and watched episodes; the catalog and settings are shared.
 */
data class Profile(val id: Long, val name: String, val colorIndex: Int = 0) {
    val isHousehold: Boolean get() = id == HOUSEHOLD_ID

    /** The first letter, for the round chip. */
    val initial: String get() = name.trim().firstOrNull()?.uppercase() ?: "?"

    companion object {
        const val HOUSEHOLD_ID = 0L
        val HOUSEHOLD = Profile(HOUSEHOLD_ID, "Household", 0)
    }
}

object Profiles {
    /** How many colours the chips cycle through (the UI owns the actual colours). */
    const val COLORS = 6
    const val MAX_PROFILES = 8
    const val MAX_NAME = 20

    /**
     * Where a profile's own rows are kept: the household keeps the plain account id, so data saved
     * before profiles stays with it; anyone else gets "<account>#p<id>".
     */
    fun libraryId(accountId: String, profileId: Long): String =
        if (profileId == Profile.HOUSEHOLD_ID) accountId else "$accountId#p$profileId"

    /** The profiles saved as one line each, "id|colour|name". The household is not stored. */
    fun encode(profiles: List<Profile>): String =
        profiles.filterNot { it.isHousehold }.joinToString("\n") { "${it.id}|${it.colorIndex}|${it.name.replace('\n', ' ')}" }

    /** Household first, then the saved profiles in the order they were added. */
    fun decode(value: String?): List<Profile> = listOf(Profile.HOUSEHOLD) + value.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size != 3) return@mapNotNull null
        val id = parts[0].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        Profile(id, parts[2], (parts[1].toIntOrNull() ?: 0).mod(COLORS))
    }.distinctBy { it.id }.toList()

    /** A tidied name, or null when there is nothing left. */
    fun cleanName(name: String): String? = name.replace('\n', ' ').replace('|', ' ').trim().take(MAX_NAME).trim().ifEmpty { null }

    /** A new profile called [name], with the next free id and a colour not yet used if there is one. */
    fun add(profiles: List<Profile>, name: String): List<Profile>? {
        val clean = cleanName(name) ?: return null
        if (profiles.size >= MAX_PROFILES) return null
        val id = (profiles.maxOfOrNull { it.id } ?: 0) + 1
        val used = profiles.map { it.colorIndex }.toSet()
        val color = (0 until COLORS).firstOrNull { it !in used } ?: (id.toInt() % COLORS)
        return profiles + Profile(id, clean, color)
    }
}
