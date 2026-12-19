package dev.jbos.xtream.internal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Lenient readers for provider JSON. Xtream panels disagree on types (numbers vs strings,
 * "" vs null, [] vs {}), so instead of strict @Serializable classes we read a JsonObject tree
 * per item and pull fields out with these helpers. Each one returns null rather than throwing.
 */

internal fun JsonElement?.stringOrNull(): String? = when (this) {
    null, JsonNull -> null
    is JsonPrimitive -> content.trim().takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) }
    else -> null
}

internal fun JsonElement?.longOrNull(): Long? {
    val s = stringOrNull() ?: return null
    if (this is JsonPrimitive && !isString) {
        if (s == "true") return 1
        if (s == "false") return 0
    }
    return s.toLongOrNull() ?: s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
}

internal fun JsonElement?.intOrNull(): Int? = longOrNull()?.let {
    if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else null
}

internal fun JsonElement?.doubleOrNull(): Double? =
    stringOrNull()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun JsonElement?.booleanOrFalse(): Boolean = when (stringOrNull()?.lowercase()) {
    "1", "true", "yes" -> true
    else -> false
}

/** Returns the object, or null for [], "", null and anything else (handles `"info": []`). */
internal fun JsonElement?.objectOrNull(): JsonObject? = this as? JsonObject

/**
 * Returns list items whether the provider sent an array or an object keyed by index
 * (`{"0": {...}, "1": {...}}`). Anything else gives an empty list.
 */
internal fun JsonElement?.itemsOrEmpty(): List<JsonElement> = when (this) {
    is JsonArray -> this
    is JsonObject -> values.toList()
    else -> emptyList()
}

/** A list of strings from an array, or a single string (e.g. `backdrop_path`). */
internal fun JsonElement?.stringList(): List<String> = when (this) {
    is JsonArray -> mapNotNull { it.stringOrNull() }
    is JsonPrimitive -> listOfNotNull(stringOrNull())
    else -> emptyList()
}

/** First non-null string among several possible field names. */
internal fun JsonObject.firstString(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { this[it].stringOrNull() }

/** `category_id` with a fallback to the first entry of `category_ids` (newer panels). */
internal fun JsonObject.categoryId(): String? =
    this["category_id"].stringOrNull() ?: this["category_ids"].itemsOrEmpty().firstOrNull().stringOrNull()

/** Extracts a 4-digit year from a date string like "2019-05-01" or "01/05/2019". */
internal fun yearFrom(text: String?): Int? =
    text?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value?.toIntOrNull() }
