package dev.raven.core.pages

import dev.raven.core.playlists.PlaylistRecord
import dev.raven.core.playlists.PlaylistRecords
import dev.raven.core.settings.SettingsJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Synced entries that hold a list: two devices that each changed one since they last synced keep both's
 * changes (a title added to a watchlist on the TV and another on the phone; episodes of a playlist watched
 * on each), not only the later device's whole copy.
 */
internal object ListEntries {
    private val json = Json { ignoreUnknownKeys = true }

    /** Entry [name] with what [mine] and [theirs] each changed since [base]; null when it isn't one of these, or can't be read. */
    fun merge(name: String, base: String?, mine: String, theirs: String): String? = runCatching {
        when {
            name.startsWith(DisplayProfiles.PLAYLIST_RECORD) -> {
                val record = PlaylistRecords.merge(base?.let(::record), record(mine), record(theirs))
                json.encodeToString(PlaylistRecord.serializer(), record)
            }
            name.startsWith(DisplayProfiles.WATCHLIST) -> {
                fun titles(raw: String?) = raw?.let { (json.parseToJsonElement(it) as JsonObject)[TITLES] as? JsonArray }.orEmpty()
                val whole = json.parseToJsonElement(SettingsJson.merge(base, mine, theirs) ?: return null) as JsonObject
                JsonObject(whole + (TITLES to JsonArray(byId(titles(base), titles(mine), titles(theirs))))).toString()
            }
            name.startsWith(DisplayProfiles.BOOKMARKS) -> {
                fun marks(raw: String?) = raw?.let { json.parseToJsonElement(it) as JsonArray }.orEmpty()
                JsonArray(byId(marks(base), marks(mine), marks(theirs)).sortedBy { ((it as JsonObject)["positionMs"] as? JsonPrimitive)?.longOrNull ?: 0 }).toString()
            }
            else -> null
        }
    }.getOrNull()

    private fun record(raw: String) = json.decodeFromString(PlaylistRecord.serializer(), raw)

    /** [theirs] without what [mine] took out since [base], and with what it changed or added. */
    private fun byId(base: List<JsonElement>, mine: List<JsonElement>, theirs: List<JsonElement>): List<JsonElement> {
        val before = base.associateBy(::id)
        val here = mine.associateBy(::id)
        val changed = here.filter { (id, item) -> before[id] != item }
        val there = theirs.associateBy(::id)
        return theirs.filter { id(it) !in before || id(it) in here }.map { changed[id(it)] ?: it } + changed.filterKeys { it !in there }.values
    }

    private fun id(item: JsonElement): String = ((item as JsonObject)["id"] as JsonPrimitive).contentOrNull!!

    private const val TITLES = "titles"
}
