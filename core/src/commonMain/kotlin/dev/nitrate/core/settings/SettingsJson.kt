package dev.nitrate.core.settings

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Settings stored as JSON objects that leave defaults out, read and changed one choice at a time: a choice
 * this version can't read costs only itself, what a newer version stored stays, and changes made to
 * different choices of one entry (two devices, two versions) are both kept.
 */
object SettingsJson {
    /** [raw] as [T]; when it can't be read whole, without the fields that can't be. Null when nothing can. */
    fun <T> decode(json: Json, serializer: KSerializer<T>, raw: String): T? {
        val obj = objectOf(raw) ?: return null
        fun read(o: JsonObject) = runCatching { json.decodeFromJsonElement(serializer, o) }
        return read(obj).getOrNull() ?: read(JsonObject(obj.filter { (k, v) -> read(JsonObject(mapOf(k to v))).isSuccess })).getOrNull()
    }

    /** [raw] (null: nothing stored) with only what differs from [before] to [after] changed in it. */
    fun <T> patch(json: Json, serializer: KSerializer<T>, raw: String?, before: T, after: T): String {
        val next = json.encodeToString(serializer, after)
        return raw?.let { merge(json.encodeToString(serializer, before), next, it) } ?: next
    }

    /**
     * [theirs] with every field [mine] changed since [base] (null: nothing before) as [mine] has it, objects
     * within them too; null when one of them isn't an object.
     */
    fun merge(base: String?, mine: String, theirs: String): String? {
        val b = if (base == null) JsonObject(emptyMap()) else objectOf(base) ?: return null
        return merge(b, objectOf(mine) ?: return null, objectOf(theirs) ?: return null).toString()
    }

    private fun merge(base: JsonObject, mine: JsonObject, theirs: JsonObject): JsonObject {
        val out = theirs.toMutableMap()
        for (key in base.keys + mine.keys) {
            val was = base[key]
            val now = mine[key]
            if (now == was) continue
            val other = theirs[key]
            when {
                now == null -> out.remove(key)
                // One of several kinds is a choice of its own: never half of one and half of another.
                now is JsonObject && other is JsonObject && KIND !in now && KIND !in other ->
                    out[key] = merge(was as? JsonObject ?: JsonObject(emptyMap()), now, other)
                else -> out[key] = now
            }
        }
        return JsonObject(out)
    }

    private fun objectOf(raw: String): JsonObject? = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    /** The field kotlinx.serialization names a sealed type's kind in. */
    private const val KIND = "type"
}
