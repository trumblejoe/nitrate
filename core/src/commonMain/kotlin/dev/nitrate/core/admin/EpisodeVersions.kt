package dev.nitrate.core.admin

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * One of the orders the Nitrate Metadata DB numbers a show's episodes in, some of them versions cut
 * differently (`GET /NitrateMetadataDb/Series/{id}/Orderings`): Netflix's re-cut, a DVD order, a fan cut.
 */
data class EpisodeVersion(
    /** The plugin's name for it (`aired`, `netflix`), stored on the show when it has to be named ([EpisodeOrders.KEY]). */
    val key: String,
    /** `aired`, `dvd`, `absolute`, `digital`, `tv`, `alternate`, `regional` or `fan`. */
    val type: String,
    /** The one Jellyfin's own episode order setting means by its [type]. */
    val isDefault: Boolean,
    /** Its name and description by language; an order such as the aired one often has none. */
    val names: Map<String, String> = emptyMap(),
    val descriptions: Map<String, String> = emptyMap(),
    val madeBy: List<String> = emptyList(),
    /** How many episodes each season has, by its number (0: specials). */
    val seasons: List<Pair<Int, Int>> = emptyList(),
) {
    val name: Words
        get() = names.told()?.let(Words::plain)
            ?: EpisodeNumbering.entries.firstOrNull { it.wire == type }?.label
            ?: if (type == AIRED) words("episode_order_aired") else Words.plain(key)

    /** What tells it from the others by the files at hand: "Episodes per season: 13, 9, 8, 8, 10". */
    val counts: Words
        get() {
            val regular = seasons.filter { it.first > 0 }.sortedBy { it.first }
            return if (regular.size in 1..MOST_LISTED) words("episode_order_per_season", regular.joinToString(", ") { it.second.toString() })
            else regular.sumOf { it.second }.let { plural("episode_order_total", it, it) }
        }

    /** What it is, else who made it. */
    val about: Words? get() = descriptions.told()?.let(Words::plain) ?: madeBy.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { words("episode_order_made_by", it.joinToString(", ")) }

    private fun Map<String, String>.told() = (this["en"] ?: values.firstOrNull())?.takeIf { it.isNotBlank() }

    companion object {
        const val AIRED = "aired"
        /** More seasons than this are told by their total: a row of numbers no longer helps. */
        private const val MOST_LISTED = 15
    }
}

/** One line of the Episode order list: what choosing it makes of the show ([ItemMetadata] with it chosen). */
data class OrderChoice(
    val id: String,
    val name: Words,
    val chosen: Boolean,
    /** The database's version it is, or null for one of Jellyfin's orders the database has nothing for. */
    val version: EpisodeVersion?,
    val result: ItemMetadata,
)

/**
 * The orders a show can be set to: the database's own versions of it ([EpisodeVersion]), then Jellyfin's
 * for whatever other providers know. The plugin reads two things on the show, as here: the version named in
 * [KEY] if it has that one, else its default of the type Jellyfin's episode order names, else the aired.
 */
object EpisodeOrders {
    /** The show's id field naming a version. The plugin's own: never change it. */
    const val KEY = "NitrateDbOrder"

    fun choices(versions: List<EpisodeVersion>, meta: ItemMetadata): List<OrderChoice> {
        val current = current(versions, meta)
        val plain = meta.copy(providerIds = meta.providerIds.filterKeys { !it.equals(KEY, ignoreCase = true) })
        val ours = versions.sortedWith(compareBy({ it.type != EpisodeVersion.AIRED }, { it.type == FAN }, { !it.isDefault }, { it.key })).map { v ->
            // Jellyfin's setting goes along where it has one for the type, so that other providers follow too.
            val order = v.type.takeIf { t -> t != EpisodeVersion.AIRED && EpisodeNumbering.entries.any { it.wire == t } }
            val ids = if (v.isDefault) plain.providerIds else plain.providerIds + (KEY to v.key)
            OrderChoice("version:${v.key}", v.name, v == current, v, meta.copy(displayOrder = order, providerIds = ids))
        }
        val offered = versions.filter { it.isDefault }.map { it.type }.toSet()
        val aired = OrderChoice("order:aired", words("episode_order_aired"), current == null && meta.displayOrder == null, null, plain.copy(displayOrder = null))
        val others = EpisodeNumbering.entries.filter { it.wire !in offered }.map {
            OrderChoice("order:${it.wire}", it.label, current == null && meta.displayOrder == it.wire, null, plain.copy(displayOrder = it.wire))
        }
        return ours + listOfNotNull(aired.takeIf { EpisodeVersion.AIRED !in offered }) + others
    }

    /** The version in use, or null when the show is set to an order the database has none for. */
    private fun current(versions: List<EpisodeVersion>, meta: ItemMetadata): EpisodeVersion? =
        named(meta)?.let { key -> versions.firstOrNull { it.key == key } }
            ?: versions.firstOrNull { it.isDefault && it.type == (meta.displayOrder ?: EpisodeVersion.AIRED) }

    private fun named(meta: ItemMetadata) = meta.providerIds.entries.firstOrNull { it.key.equals(KEY, ignoreCase = true) }?.value?.trim()?.takeIf { it.isNotEmpty() }

    /** Whether saving [after] over [before] gives the show's files other episodes. */
    fun changed(before: ItemMetadata?, after: ItemMetadata): Boolean = before?.displayOrder != after.displayOrder || before?.let(::named) != named(after)

    /** Whether that has to be followed by a refresh: Jellyfin fetches the show again by itself only when its own setting changed. */
    fun needsRefresh(before: ItemMetadata?, after: ItemMetadata): Boolean = changed(before, after) && before?.displayOrder == after.displayOrder

    private const val FAN = "fan"
}
