package dev.nitrate.core.pages

import dev.nitrate.core.model.LibraryFilters
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * One part of a list's Sort & filter panel, a line in its left column: what it is and whether it
 * takes several choices at once (any of) or one.
 */
enum class FilterPart(val label: Words, val many: Boolean) {
    SORT(words("filter_sort_by"), false),
    ORDER(words("filter_order"), false),
    WATCHED(words("filter_watched"), false),
    FAVOURITES(words("filter_favourites"), false),
    QUALITY(words("filter_quality"), false),
    RATING(words("filter_rating"), false),
    DECADE(words("filter_decade"), false),
    AGE_RATING(words("filter_age_rating"), true),
    GENRES(words("filter_genres"), true),
    VIDEO_CODEC(words("filter_video_codec"), true),
    BIT_DEPTH(words("filter_bit_depth"), true),
    DYNAMIC_RANGE(words("filter_dynamic_range"), true),
    AUDIO_CODEC(words("filter_audio_codec"), true),
    TAGS(words("filter_tags"), true),
}

/** A choice in the right column: its words, whether it's on, and the options with it picked (or, for an any-of choice, turned over). */
class FilterChoice(val label: Words, val chosen: Boolean, val pick: (BrowseOptions) -> BrowseOptions)

/** A part as the panel shows it: its choices, what it's set to now (the left column's second line), and whether it narrows the list. */
class FilterSection(val part: FilterPart, val choices: List<FilterChoice>, val value: Words, val narrows: Boolean)

/** A filter that's on, as a chip at the panel's top: its words, and the options without it. */
class ActiveFilter(val label: Words, val remove: (BrowseOptions) -> BrowseOptions)

/**
 * The Sort & filter panel every app draws the same way (TV `FilterDialog`, phone `FilterSheet`):
 * the parts in order (the sort first, the codec ones just above the tags at the bottom), each
 * part's choices, and the filters that are on.
 */
object FilterPanel {
    /** The sorts offered for a library's list. */
    val SORTS: List<QuerySort> = listOf(QuerySort.NAME, QuerySort.DATE_ADDED, QuerySort.RELEASE_DATE, QuerySort.RATING, QuerySort.CRITIC_RATING, QuerySort.RUNTIME, QuerySort.DATE_PLAYED)

    /**
     * The parts for a list with [genres] and [available] age ratings, years and tags; the codec
     * ones only when [codecs] (Nitrate reads them from the files). Tags list only the chosen ones:
     * a library can have hundreds, so the apps open a panel of their own for the rest.
     */
    fun sections(o: BrowseOptions, genres: List<String>, available: LibraryFilters, codecs: Boolean): List<FilterSection> = buildList {
        val byName = o.sort == QuerySort.NAME
        add(one(FilterPart.SORT, SORTS.map { s -> FilterChoice(s.label, o.sort == s) { it.withSort(s) } }, narrows = false))
        add(one(FilterPart.ORDER, listOf(
            FilterChoice(if (byName) words("filter_a_to_z") else words("filter_lowest_first"), !o.descending) { it.copy(descending = false) },
            FilterChoice(if (byName) words("filter_z_to_a") else words("filter_highest_first"), o.descending) { it.copy(descending = true) },
        ), narrows = false))
        add(one(FilterPart.WATCHED, WatchFilter.entries.map { w -> FilterChoice(w.label, o.watched == w) { it.copy(watched = w) } }))
        add(one(FilterPart.FAVOURITES, listOf(
            FilterChoice(words("filter_everything"), !o.favoritesOnly) { it.copy(favoritesOnly = false) },
            FilterChoice(words("filter_favourites_only"), o.favoritesOnly) { it.copy(favoritesOnly = true) },
        )))
        add(one(FilterPart.QUALITY, ResolutionFilter.choices.map { r -> FilterChoice(r.label, o.resolution == r) { it.copy(resolution = r) } }))
        add(one(FilterPart.RATING, ResolutionFilter.ratingSteps.map { r -> FilterChoice(ratingWords(r), o.minRating == r) { it.copy(minRating = r) } }))
        add(one(FilterPart.DECADE, listOf(FilterChoice(words("pg_any"), o.decade == null) { it.copy(decade = null) }) +
            Browse.decadesFor(available.years).map { d -> FilterChoice(decadeWords(d), o.decade == d) { it.copy(decade = if (it.decade == d) null else d) } }))
        if (available.officialRatings.isNotEmpty()) add(many(FilterPart.AGE_RATING, available.officialRatings.map { r -> FilterChoice(Words.plain(r), r in o.officialRatings) { it.toggleRating(r) } }))
        if (genres.isNotEmpty()) add(many(FilterPart.GENRES, genres.map { g -> FilterChoice(Words.plain(g), g in o.genres) { it.toggleGenre(g) } }))
        if (codecs) {
            // Video choices combine per stream: codec, bit depth and range all on the same video.
            add(many(FilterPart.VIDEO_CODEC, Codecs.VIDEO.map { (id, label) -> FilterChoice(Words.plain(label), id in o.videoCodecs) { it.toggleVideoCodec(id) } }))
            add(many(FilterPart.BIT_DEPTH, Codecs.BIT_DEPTHS.map { d -> FilterChoice(bitDepthWords(d), d in o.bitDepths) { it.toggleBitDepth(d) } }))
            add(many(FilterPart.DYNAMIC_RANGE, Codecs.RANGES.map { (id, label) -> FilterChoice(Words.plain(label), id in o.videoRanges) { it.toggleRange(id) } }))
            add(many(FilterPart.AUDIO_CODEC, Codecs.AUDIO.map { (id, label) -> FilterChoice(Words.plain(label), id in o.audioCodecs) { it.toggleAudioCodec(id) } }))
        }
        if (available.tags.isNotEmpty() || o.tags.isNotEmpty()) add(many(FilterPart.TAGS, o.tags.map { t -> FilterChoice(Words.plain(t), true) { it.toggleTag(t) } }))
    }

    /** The filters that are on, in the panel's order, each removable on its own. */
    fun active(o: BrowseOptions): List<ActiveFilter> = buildList {
        if (o.watched != WatchFilter.ANY) add(ActiveFilter(o.watched.label) { it.copy(watched = WatchFilter.ANY) })
        if (o.favoritesOnly) add(ActiveFilter(words("filter_favourites_only")) { it.copy(favoritesOnly = false) })
        if (o.resolution != ResolutionFilter.ANY) add(ActiveFilter(o.resolution.label) { it.copy(resolution = ResolutionFilter.ANY) })
        o.minRating?.let { r -> add(ActiveFilter(ratingWords(r)) { it.copy(minRating = null) }) }
        o.decade?.let { d -> add(ActiveFilter(decadeWords(d)) { it.copy(decade = null) }) }
        o.officialRatings.forEach { r -> add(ActiveFilter(Words.plain(r)) { it.toggleRating(r) }) }
        o.genres.forEach { g -> add(ActiveFilter(Words.plain(g)) { it.toggleGenre(g) }) }
        o.videoCodecs.forEach { id -> add(ActiveFilter(Words.plain(labelOf(Codecs.VIDEO, id))) { it.toggleVideoCodec(id) }) }
        o.bitDepths.forEach { d -> add(ActiveFilter(bitDepthWords(d)) { it.toggleBitDepth(d) }) }
        o.videoRanges.forEach { id -> add(ActiveFilter(Words.plain(labelOf(Codecs.RANGES, id))) { it.toggleRange(id) }) }
        o.audioCodecs.forEach { id -> add(ActiveFilter(Words.plain(labelOf(Codecs.AUDIO, id))) { it.toggleAudioCodec(id) }) }
        o.tags.forEach { t -> add(ActiveFilter(Words.plain(t)) { it.toggleTag(t) }) }
    }

    private fun one(part: FilterPart, choices: List<FilterChoice>, narrows: Boolean = true): FilterSection {
        val on = choices.firstOrNull { it.chosen }
        return FilterSection(part, choices, on?.label ?: choices.first().label, narrows && on != null && on != choices.first())
    }

    private fun many(part: FilterPart, choices: List<FilterChoice>): FilterSection {
        val on = choices.filter { it.chosen }
        val value = when (on.size) {
            0 -> words("pg_any")
            1 -> on.single().label
            else -> plural("filter_chosen", on.size, on.size)
        }
        return FilterSection(part, choices, value, on.isNotEmpty())
    }

    private fun ratingWords(r: Float?): Words = r?.let { words("filter_rating_at_least", it.toInt()) } ?: words("pg_any")
    private fun decadeWords(d: Int): Words = words("filter_decade_label", d)
    private fun bitDepthWords(d: Int): Words = words("filter_bit_depth_label", d)
    private fun labelOf(list: List<Pair<String, String>>, id: String): String = list.firstOrNull { it.first == id }?.second ?: id
}
