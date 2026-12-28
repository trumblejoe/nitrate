package dev.nitrate.core.jellyfin

import dev.nitrate.core.collections.CollectionDetail
import dev.nitrate.core.collections.CollectionSection
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.NamedTitles
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.ItemImages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable

@Serializable internal data class CollectedTitleDto(
    val id: String,
    val type: String = "Movie",
    val name: String = "",
    val sortName: String? = null,
    val year: Int? = null,
    val premiereMs: Long? = null,
    val runtimeMs: Long? = null,
    val played: Boolean = false,
    val positionMs: Long = 0,
    val unplayed: Int? = null,
    val episodes: Int? = null,
    val lastPlayedMs: Long? = null,
    val primary: String? = null,
    val backdrop: String? = null,
) {
    fun state() = UserState(
        played = played, positionMs = positionMs, unplayedCount = unplayed, lastPlayedMs = lastPlayedMs,
        playedPercentage = when {
            episodes != null -> if (episodes > 0) (episodes - (unplayed ?: 0)) * 100.0 / episodes else null
            positionMs > 0 && runtimeMs != null && runtimeMs > 0 -> positionMs * 100.0 / runtimeMs
            else -> null
        },
    )

    fun item() = MediaItem(
        normalizeId(id), name, itemKind(type), sortName = sortName, productionYear = year, premiereDateMs = premiereMs, runtimeMs = runtimeMs,
        user = state(), images = ItemImages(primary = primary, backdrops = listOfNotNull(backdrop)),
    )
}
@Serializable internal data class ShelvedCollectionDto(val id: String, val kind: String = "own", val titles: List<Int> = emptyList(), val missing: Int = 0)
@Serializable internal data class MissingTitleDto(val key: String, val type: String = "Movie", val name: String? = null, val released: String? = null) {
    fun item(): MediaItem = MediaItem(
        key, name.orEmpty(), itemKind(type), productionYear = released?.take(4)?.toIntOrNull(), isMissing = true,
        // A date sorts among the others' dates; a year alone, before that year's dated ones.
        premiereDateMs = released?.let { r -> runCatching { kotlin.time.Instant.parse((if (r.length == 4) "$r-01-01" else r) + "T00:00:00Z").toEpochMilliseconds() }.getOrNull() },
    )
}
@Serializable internal data class NamedTitlesDto(val name: String, val titles: List<String> = emptyList())
@Serializable internal data class CollectionDto(
    val kind: String = "own",
    val titles: List<CollectedTitleDto> = emptyList(),
    val missing: List<MissingTitleDto> = emptyList(),
    val parts: List<NamedTitlesDto> = emptyList(),
    val orders: List<NamedTitlesDto> = emptyList(),
) {
    fun toModel() = CollectionDetail(
        CollectionSection.of(kind), missing.map { it.item() }, parts.map(::named), orders.map(::named),
        titles.associate { normalizeId(it.id) to it.state() },
    )

    private val keys by lazy { missing.map { it.key }.toSet() }
    private fun named(n: NamedTitlesDto) = NamedTitles(n.name, n.titles.map { if (it in keys) it else normalizeId(it) })
}
@Serializable internal data class CollectionShelfDto(val titles: List<CollectedTitleDto> = emptyList(), val collections: List<ShelvedCollectionDto> = emptyList()) {
    /** With [sets], Jellyfin's own list of them (their names and artwork); one it doesn't list is left out. */
    fun on(sets: List<MediaItem>): CollectionShelf {
        val items = titles.map { it.item() }
        val known = collections.associateBy { normalizeId(it.id) }
        return CollectionShelf(
            // Nothing in it for this account (or only just made): not shown.
            sets.mapNotNull { set ->
                known[set.id]?.let { c -> ShelfCollection(set, CollectionPages.inOrder(c.titles.mapNotNull(items::getOrNull)), CollectionSection.of(c.kind), c.missing) }
            },
            detailed = true,
        )
    }
}

/** The Companion's Collections page (`/Nitrate/Collections`); outside the OpenAPI contract test. */
internal class JellyfinCollections(private val client: JellyfinClient) {
    suspend fun shelf(): CollectionShelfDto = with(client) { get("Nitrate", "Collections").decode() }

    suspend fun detail(id: String): CollectionDetail? = try {
        with(client) { get("Nitrate", "Collections", id).decode<CollectionDto>() }.toModel()
    } catch (e: ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    companion object {
        const val FEATURE = "collections"
    }
}
