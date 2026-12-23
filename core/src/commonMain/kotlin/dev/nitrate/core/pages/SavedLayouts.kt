package dev.nitrate.core.pages

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A page layout the user saved under a name of their own, offered in the Look list beside the built-in
 * ones ([LayoutPreset]). Pages take a copy of its [look]: renaming, replacing or deleting it leaves them as they are.
 */
@Serializable
data class SavedLayout(val id: String, val name: String, val look: PageLook)

/**
 * The user's saved layouts, one stored entry each ("mylayout:<id>"), so devices saving at once merge
 * layout by layout. They're the same in every display profile and on every device.
 */
object SavedLayouts {
    const val PREFIX = "mylayout:"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun entry(id: String) = PREFIX + id

    fun encode(layout: SavedLayout): String = json.encodeToString(SavedLayout.serializer(), layout)

    /** The layouts in [entries] (others are passed over), by name. */
    fun read(entries: Map<String, String>): List<SavedLayout> = entries.filterKeys { it.startsWith(PREFIX) }.values
        .mapNotNull { raw -> runCatching { json.decodeFromString(SavedLayout.serializer(), raw) }.getOrNull() }
        .sortedWith(compareBy({ it.name.lowercase() }, { it.id }))

    /** The layout called [name], however it's capitalised, other than [except]. */
    fun named(layouts: List<SavedLayout>, name: String, except: String? = null): SavedLayout? =
        layouts.firstOrNull { it.id != except && it.name.equals(name.trim(), ignoreCase = true) }

    /** The saved layout a page's full [look] is, if it's exactly one of them. */
    fun matching(layouts: List<SavedLayout>, look: PageLook): SavedLayout? = layouts.firstOrNull { it.look == look }
}
