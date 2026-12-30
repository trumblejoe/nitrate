package dev.raven.core.pages

import dev.raven.core.words.joined
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.ItemKind
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a custom row shows: a saved search over the library. */
@Serializable
data class ItemQuery(
    /** Limit to one library; null searches all of them. */
    val libraryId: String? = null,
    val types: List<ItemKind> = emptyList(),
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    /** Age ratings, any of ("PG-13", "TV-MA"...). */
    val officialRatings: List<String> = emptyList(),
    val personId: String? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    /** Minimum community rating, 0-10. */
    val minRating: Float? = null,
    val watched: WatchFilter = WatchFilter.ANY,
    val favoritesOnly: Boolean = false,
    val resolution: ResolutionFilter = ResolutionFilter.ANY,
    val sort: QuerySort = QuerySort.DATE_ADDED,
    val descending: Boolean = true,
    val limit: Int = 24,
    /** Names from this one on (sorting by name), for A–Z. */
    val nameFrom: String? = null,
    /** Names before this one, for counting where a letter starts. */
    val nameBefore: String? = null,
    /** Only items with video in one of these codecs ([Codecs.VIDEO] ids); shows count their episodes. */
    val videoCodecs: List<String> = emptyList(),
    /** Only items with audio in one of these codecs ([Codecs.AUDIO] ids). */
    val audioCodecs: List<String> = emptyList(),
    /** Only items with video of one of these bit depths (8, 10, 12). */
    val bitDepths: List<Int> = emptyList(),
    /** Only items with video in one of these ranges ([Codecs.RANGES] ids). */
    val videoRanges: List<String> = emptyList(),
) {
    /** Jellyfin can't filter by codec, bit depth or HDR type: such queries are filtered by Raven. */
    val filtersCodecs: Boolean get() = videoCodecs.isNotEmpty() || audioCodecs.isNotEmpty() || bitDepths.isNotEmpty() || videoRanges.isNotEmpty()

    /** A short description for editors, e.g. "Unwatched · Horror · 1980–1989 · Random". */
    fun describe(): Words = buildList {
        if (types.isNotEmpty()) add(types.map { kindPlural(it) }.joined(Words.plain("/")))
        if (watched != WatchFilter.ANY) add(watched.label)
        if (favoritesOnly) add(words("pg_favorites"))
        if (genres.isNotEmpty()) add(Words.plain(genres.joinToString(", ")))
        if (tags.isNotEmpty()) add(words("pg_tags", tags.joinToString(", ")))
        if (studios.isNotEmpty()) add(Words.plain(studios.joinToString(", ")))
        when {
            yearFrom != null && yearTo != null -> add(Words.plain(if (yearFrom == yearTo) "$yearFrom" else "$yearFrom–$yearTo"))
            yearFrom != null -> add(words("pg_year_from", yearFrom))
            yearTo != null -> add(words("pg_year_to", yearTo))
        }
        minRating?.let { add(Words.plain("★ $it+")) }
        if (resolution != ResolutionFilter.ANY) add(resolution.label)
        if (videoCodecs.isNotEmpty()) add(Words.plain(videoCodecs.joinToString("/") { Codecs.label(it) }))
        if (bitDepths.isNotEmpty()) add(Words.plain(bitDepths.joinToString("/") { "$it-bit" }))
        if (videoRanges.isNotEmpty()) add(Words.plain(videoRanges.joinToString("/") { Codecs.label(it) }))
        if (audioCodecs.isNotEmpty()) add(Words.plain(audioCodecs.joinToString("/") { Codecs.label(it) }))
        add(if (sort != QuerySort.RANDOM && !descending) words("pg_sort_ascending", sort.label) else sort.label)
    }.joined()
}

@Serializable
enum class WatchFilter(val label: Words) { ANY(words("pg_any")), UNWATCHED(words("pg_unwatched")), WATCHED(words("pg_watched")), IN_PROGRESS(words("pg_progress")) }

@Serializable
enum class ResolutionFilter(val label: Words) {
    ANY(words("pg_any")), HD(words("pg_hd_up")), UHD(Words.plain("4K"));
    companion object {
        /** As the filters offer them: Any, then highest first (as decades, newest first). */
        val choices: List<ResolutionFilter> = listOf(ANY, UHD, HD)
        /** The rating filter's steps, the same way: Any (null), then highest first. */
        val ratingSteps: List<Float?> = listOf(null, 8f, 7f, 6f)
    }
}

@Serializable
enum class QuerySort(val label: Words) {
    DATE_ADDED(words("pg_date_added")),
    RELEASE_DATE(words("pg_release_date")),
    NAME(words("pg_name")),
    RATING(words("pg_rating")),
    CRITIC_RATING(words("pg_critic_rating")),
    RUNTIME(words("pg_runtime")),
    DATE_PLAYED(words("pg_last_watched")),
    RANDOM(words("pg_random")),
}

/** Where a row's items come from. */
@Serializable
sealed interface RowSource {
    /** A row the app builds (Continue Watching, Recently Added...), by its stable key. */
    @Serializable @SerialName("builtin")
    data class BuiltIn(val key: String) : RowSource

    @Serializable @SerialName("query")
    data class Query(val query: ItemQuery) : RowSource

    @Serializable @SerialName("collection")
    data class Collection(val id: String, val name: String) : RowSource

    @Serializable @SerialName("playlist")
    data class Playlist(val id: String, val name: String) : RowSource

    /**
     * One of the app's own rows ([dev.raven.core.rows.AppRows]: Continue Watching, Next Up,
     * Because you watched…) placed on any page, from [libraryId] where the row can be narrowed.
     * Its answers are shared with Home's, so having it on two pages costs the server once.
     */
    @Serializable @SerialName("app")
    data class AppRow(val key: String, val libraryId: String? = null) : RowSource
}

/** One row on a page, in the order the user chose. [title] overrides the row's own title. */
@Serializable
data class RowEntry(
    val id: String,
    val source: RowSource,
    val title: String? = null,
    val hidden: Boolean = false,
    /** Display for a custom row (built-in rows keep theirs in the row overrides). */
    val display: RowDisplay? = null,
) {
    val isCustom get() = source !is RowSource.BuiltIn

    /** The row key that display overrides are saved against; stable for the entry's life. */
    val rowKey get() = (source as? RowSource.BuiltIn)?.key ?: "custom/$id"

    companion object {
        fun builtIn(key: String) = RowEntry("builtin:$key", RowSource.BuiltIn(key))
    }
}

/** What a row is called: the user's name for it, else by what it shows (null: the app's own rows, named by the page that has them). */
fun RowEntry.titleBySource(): Words? = title?.takeIf { it.isNotBlank() }?.let { Words.plain(it) } ?: when (val s = source) {
    is RowSource.BuiltIn -> null
    is RowSource.Query -> s.query.genres.firstOrNull()?.let { Words.plain(it) } ?: s.query.describe()
    is RowSource.Collection -> Words.plain(s.name)
    is RowSource.Playlist -> Words.plain(s.name)
    is RowSource.AppRow -> dev.raven.core.rows.AppRows.title(s.key, null)
}

/** A page's rows in the user's order; empty means "as the app lays it out". */
@Serializable
data class PageLayout(val entries: List<RowEntry> = emptyList())

/** A page the user made from their own rows. [pinned] puts it on Home (phones) or the menu (TV). */
@Serializable
data class CustomPage(val id: String, val title: String, val pinned: Boolean = true)

/** Page keys: what layouts are saved against. */
object PageKeys {
    const val HOME = "home"
    /** What every page has until it has its own (its theme, background and title themes: [Atmosphere]). */
    const val EVERY = "every"
    /** Every details page (films, shows, seasons, episodes): one setting for them all. */
    const val DETAILS = "details"
    /** Every playlist's page (for title themes: the entry marked NEXT, or the one in focus). */
    const val PLAYLISTS = "playlists"
    /** Every collection's page (for title themes: the title in focus, or the one marked NEXT). */
    const val COLLECTIONS = "collections"
    /** The "More from <studio/year/person>" pages (one setting for them all). */
    const val MORE_FROM = "more-from"
    fun library(id: String) = "library/$id"
    fun custom(id: String) = "custom/$id"
}

object PageComposer {
    /** Home's rows there are no more, which a saved layout may still name: they're all in the one Continue Watching and Next Up row. */
    private val GONE = setOf("home/continue_playlists", "home/continue_watching", "home/next_up")

    /** Whether [entry] names a row there is no more: one of [GONE], or an app row no longer on offer. */
    private fun gone(entry: RowEntry): Boolean =
        entry.rowKey in GONE || (entry.source as? RowSource.AppRow)?.let { dev.raven.core.rows.AppRows.kind(it.key) == null } == true

    /** A TV library's two rows from before they were one: Next Up, and Continue Watching beside it or the one row (a film library still has Continue Watching alone). */
    private fun beforeOneRow(builtIn: List<String>, saved: List<RowEntry>): Set<String> =
        (builtIn + saved.map { it.rowKey }).filter { it.startsWith("library/") && (it.endsWith("/continue_and_next") || it.endsWith("/next_up")) }
            .map { it.substringBeforeLast('/') }.flatMap { listOf("$it/continue_watching", "$it/next_up") }.toSet()

    /**
     * The page's entries: the user's order, plus any built-in rows the layout doesn't mention yet
     * (new in an update, or never edited), placed after the built-in row they follow by default.
     * Built-in rows that are empty right now (nothing to continue) keep their place.
     */
    fun entries(builtIn: List<String>, layout: PageLayout): List<RowEntry> {
        val before = beforeOneRow(builtIn, layout.entries)
        val result = layout.entries.filterNot { gone(it) || it.rowKey in before }.toMutableList()
        val known = result.map { it.rowKey }.toMutableSet()
        builtIn.forEachIndexed { i, key ->
            if (key in known) return@forEachIndexed
            val previous = builtIn.subList(0, i).lastOrNull { it in known }
            val at = if (previous == null) 0 else result.indexOfFirst { it.rowKey == previous } + 1
            result.add(at, RowEntry.builtIn(key))
            known += key
        }
        return result
    }

    /**
     * The rows to show, in order: hidden and empty rows left out, titles replaced where the user
     * renamed them. [custom] holds loaded custom rows by entry id.
     */
    fun rows(entries: List<RowEntry>, builtIn: List<MediaRow>, custom: Map<String, MediaRow>): List<MediaRow> {
        val byKey = builtIn.associateBy { it.key }
        return entries.filterNot { it.hidden }.mapNotNull { e ->
            val row = if (e.isCustom) custom[e.id] else byKey[e.rowKey]
            row?.takeIf { it.items.isNotEmpty() }?.let { r -> if (e.title.isNullOrBlank()) r else r.copy(title = dev.raven.core.words.Words.plain(e.title)) }
        }
    }

    /** Moves the entry [id] by [delta] places (negative is up). */
    fun move(layout: List<RowEntry>, id: String, delta: Int): List<RowEntry> {
        val from = layout.indexOfFirst { it.id == id }
        if (from < 0) return layout
        val to = (from + delta).coerceIn(0, layout.lastIndex)
        return layout.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The entries in the order of these [ids] (dragged into place); any not named, new since, stay after the one they followed. */
    fun arrange(layout: List<RowEntry>, ids: List<String>): List<RowEntry> {
        val byId = layout.associateBy { it.id }
        val result = ids.distinct().mapNotNull { byId[it] }.toMutableList()
        layout.forEachIndexed { i, e -> if (e.id !in ids) result.add(if (i == 0) 0 else result.indexOf(layout[i - 1]) + 1, e) }
        return result
    }

    /** Default display for a custom row: posters, titles off; wide for episodes. */
    fun defaultDisplay(source: RowSource): RowDisplay = when {
        source is RowSource.Query && source.query.types == listOf(ItemKind.EPISODE) -> RowDisplay(RowStyle.WIDE, showTitles = true)
        else -> RowDisplay()
    }
}

/** A kind of title in the plural, as a query's description names it ("Movies"). */
fun kindPlural(kind: ItemKind): Words = when (kind) {
    ItemKind.MOVIE -> words("pg_kind_movie")
    ItemKind.SERIES -> words("pg_kind_series")
    ItemKind.SEASON -> words("pg_kind_season")
    ItemKind.EPISODE -> words("pg_kind_episode")
    ItemKind.VIDEO -> words("pg_kind_video")
    ItemKind.MUSIC_VIDEO -> words("pg_kind_music_video")
    ItemKind.AUDIO -> words("pg_kind_audio")
    ItemKind.MUSIC_ALBUM -> words("pg_kind_music_album")
    ItemKind.MUSIC_ARTIST -> words("pg_kind_music_artist")
    ItemKind.TV_CHANNEL -> words("pg_kind_tv_channel")
    ItemKind.PLAYLIST -> words("pg_kind_playlist")
    ItemKind.BOX_SET -> words("pg_kind_box_set")
    ItemKind.LIBRARY -> words("pg_kind_library")
    ItemKind.FOLDER -> words("pg_kind_folder")
    ItemKind.PERSON -> words("pg_kind_person")
    ItemKind.OTHER -> words("pg_kind_other")
    ItemKind.BOOK -> words("pg_kind_book")
    ItemKind.AUDIOBOOK -> words("pg_kind_audiobook")
}
