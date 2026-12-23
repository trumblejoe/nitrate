package dev.nitrate.core.pages

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import kotlinx.serialization.Serializable

/** How a library's full list is shown: a grid of posters or of artwork, or a list with details. */
@Serializable
/**
 * How a library's All view lays titles out. [tvOnly] views need the TV's own screen (the phone shows
 * its grid instead); [shared] ones are drawn by the shared `:show-views` module on every app. Both are
 * show views ([isShow]): one title chosen at a time, not a grid (but [STEADY], a grid). New entries go at the end (saved by name;
 * an older app reads one it doesn't know as Posters).
 */
enum class BrowseView(val label: Words, val tvOnly: Boolean = false, val columnChoices: IntRange = IntRange.EMPTY, val shared: Boolean = false) {
    GRID(words("bv_posters"), columnChoices = 4..10), ARTWORK(words("bv_artwork"), columnChoices = 2..6), LIST(words("bv_list"), columnChoices = 1..3),
    /** Posters flying round a box, bouncing off its walls and each other; the one focused stops still. */
    BOUNCE(words("bv_bouncing_box"), tvOnly = true),
    /** One big cover in the middle, its neighbours tilted away either side. */
    COVERFLOW(words("bv_cover_flow"), tvOnly = true),
    /** Book spines on wooden shelves; the chosen one slides out to show its cover. */
    SHELF(words("bv_bookshelf"), tvOnly = true),
    /** A line through the years, each title by its release year. */
    TIMELINE(words("bv_timeline"), tvOnly = true),
    /** A gallery wall of backdrops, panning slowly; the chosen one lifts out. */
    WALL(words("bv_wall_art"), tvOnly = true),
    /** Cards flipping over a drum, one title at a time with its details. */
    ROLODEX(words("bv_rolodex"), tvOnly = true),
    /** Posters drifting towards you out of deep space; the chosen one parked up front. */
    STARFIELD(words("bv_starfield"), tvOnly = true),
    /** A deck of cards: each one dealt off the top with a flick. */
    DECK(words("bv_shuffle_deck"), tvOnly = true),
    /** Curved cards on a spiral into a point of light: fly down the tunnel, OK peels one out. */
    VORTEX(words("bv_vortex"), shared = true),
    /** Each title a book drifting through window light; the chosen one opens, ▲▼ turn its pages. */
    VOLUMES(words("bv_volumes"), shared = true),
    /** An endless board of posters and artwork tied by hairlines (what they share), with a lightbox. */
    COLLAGE(words("bv_collage"), shared = true),
    /** A dark wireframe gallery corridor bending ahead, posters hung on its walls lighting the grid; OK peels one off. */
    CORRIDOR(words("bv_corridor"), shared = true),
    /** A row of glass panes, each a title's artwork; fly through them one by one. */
    PANES(words("bv_panes"), shared = true),
    /** Posters lying in a street in low sun; each peels up as you reach it and blows away as you pass. */
    PAVEMENT(words("bv_pavement"), shared = true),
    /** A page of titles laid out on a composition ([BrowseOptions.composition], per list), sizes following the sort. */
    COMPOSITION(words("bv_composition"), shared = true),
    /** Posters down one side, the focused title's words and artwork always in the same place on the other (core `Steady`); on a phone, the first title large over the rest. A grid. */
    STEADY(words("bv_steady"), columnChoices = 3..7);

    /** One title chosen at a time (not a grid, which has columns to choose): a TV-only or a shared view. */
    val isShow: Boolean get() = (tvOnly || shared) && columnChoices.isEmpty()

    companion object {
        /** The views offered first wherever one is chosen; the rest are a press away, under More views. */
        val RECOMMENDED = listOf(GRID, STEADY, ARTWORK, LIST, COLLAGE)

        /** The views to choose from, the recommended ones first: until [all] are asked for, only those and the [current] one. */
        fun choices(tv: Boolean, current: BrowseView?, all: Boolean): List<BrowseView> =
            (RECOMMENDED + entries.filter { it !in RECOMMENDED && (all || it == current) }).filter { tv || !it.tvOnly }
    }

    /** The grid's own column count (album covers are square, so fit more). */
    fun defaultColumns(music: Boolean): Int = when (this) {
        GRID -> if (music) 6 else 7
        ARTWORK -> if (music) 6 else 4
        LIST -> 2
        STEADY -> 5
        else -> 7
    }
}

/**
 * Sorting, filters and view for browsing one library, saved per library and user (synced like
 * other display settings).
 */
@Serializable
data class BrowseOptions(
    val sort: QuerySort = QuerySort.NAME,
    val descending: Boolean = false,
    val watched: WatchFilter = WatchFilter.ANY,
    val favoritesOnly: Boolean = false,
    val genres: List<String> = emptyList(),
    /** First year of a decade (1990 = the 1990s). */
    val decade: Int? = null,
    val minRating: Float? = null,
    val resolution: ResolutionFilter = ResolutionFilter.ANY,
    val view: BrowseView = BrowseView.GRID,
    /** Video codecs, any of ([Codecs.VIDEO] ids). */
    val videoCodecs: List<String> = emptyList(),
    /** Audio codecs, any of ([Codecs.AUDIO] ids). */
    val audioCodecs: List<String> = emptyList(),
    /** Video bit depths, any of. */
    val bitDepths: List<Int> = emptyList(),
    /** Dynamic ranges, any of ([Codecs.RANGES] ids). */
    val videoRanges: List<String> = emptyList(),
    /** Age ratings, any of, as the library has them. */
    val officialRatings: List<String> = emptyList(),
    /** Tags, any of. */
    val tags: List<String> = emptyList(),
    /** Columns chosen for a grid view (by view; missing = [BrowseView.defaultColumns]). */
    val columns: Map<BrowseView, Int> = emptyMap(),
    /** This list's Composition pattern and Collage lines (each section its own, as its columns). */
    val composition: Composition = Composition.HIERARCHICAL,
    val collageLines: CollageLines = CollageLines.GENRE,
    /** Phones, tablets, iPhone, iPad and desktop: the bar pinned or scrolling away with the posters (this list's own). */
    val gridLayout: GridLayout = GridLayout.FIXED,
    /** TV, details and artwork rather than posters first for this list; null: the Default Layout's ([DisplayPrefs.tvGridDetails]). */
    val gridDetails: Boolean? = null,
) {
    /** How many columns [view] shows: the user's choice for it, else its own default. */
    fun columnsFor(view: BrowseView, music: Boolean): Int = columns[view]?.takeIf { it in view.columnChoices } ?: view.defaultColumns(music)

    /** The columns the user chose for [view]; null for Automatic (the app decides, TV by the room there is). */
    fun columnsSet(view: BrowseView): Int? = columns[view]?.takeIf { it in view.columnChoices }

    /** How many filters narrow the list, for a badge on the Filter button. */
    val filterCount: Int
        get() = listOf(watched != WatchFilter.ANY, favoritesOnly, genres.isNotEmpty(), decade != null, minRating != null, resolution != ResolutionFilter.ANY, videoCodecs.isNotEmpty(), audioCodecs.isNotEmpty(), bitDepths.isNotEmpty(), videoRanges.isNotEmpty(), officialRatings.isNotEmpty(), tags.isNotEmpty()).count { it }

    /** A–Z only makes sense when sorted by name. */
    val alphabetical: Boolean get() = sort == QuerySort.NAME

    fun clearFilters() = copy(watched = WatchFilter.ANY, favoritesOnly = false, genres = emptyList(), decade = null, minRating = null, resolution = ResolutionFilter.ANY, videoCodecs = emptyList(), audioCodecs = emptyList(), bitDepths = emptyList(), videoRanges = emptyList(), officialRatings = emptyList(), tags = emptyList())

    /** The query for [libraryId] of [kind]. */
    fun query(libraryId: String, kind: CollectionKind?): ItemQuery = ItemQuery(
        libraryId = libraryId,
        types = Browse.typesFor(kind),
        genres = genres,
        tags = tags,
        officialRatings = officialRatings,
        yearFrom = decade,
        yearTo = decade?.plus(9),
        minRating = minRating,
        watched = watched,
        favoritesOnly = favoritesOnly,
        resolution = resolution,
        videoCodecs = videoCodecs,
        audioCodecs = audioCodecs,
        bitDepths = bitDepths,
        videoRanges = videoRanges,
        sort = sort,
        // Names read best A first; everything else newest/highest first unless flipped.
        descending = descending,
    )

    /** Turns [codec] on or off in the video (or audio) codec filter. */
    fun toggleVideoCodec(codec: String) = copy(videoCodecs = if (codec in videoCodecs) videoCodecs - codec else videoCodecs + codec)
    fun toggleAudioCodec(codec: String) = copy(audioCodecs = if (codec in audioCodecs) audioCodecs - codec else audioCodecs + codec)
    fun toggleBitDepth(depth: Int) = copy(bitDepths = if (depth in bitDepths) bitDepths - depth else bitDepths + depth)
    fun toggleRange(range: String) = copy(videoRanges = if (range in videoRanges) videoRanges - range else videoRanges + range)

    fun toggleRating(r: String) = copy(officialRatings = if (r in officialRatings) officialRatings - r else officialRatings + r)
    fun toggleTag(t: String) = copy(tags = if (t in tags) tags - t else tags + t)
    fun toggleGenre(g: String) = copy(genres = if (g in genres) genres - g else genres + g)

    /** Default direction when picking a sort. */
    fun withSort(newSort: QuerySort) = copy(sort = newSort, descending = newSort != QuerySort.NAME)
}

object Browse {
    /** "#" for names that don't start with a letter, then A to Z. */
    val LETTERS: List<String> = listOf("#") + ('A'..'Z').map(Char::toString)

    /**
     * The server's name range for titles filed under [letter] (by sort name, so "The Office" is
     * under O), as (from, before): "#" is everything before A, "Z" everything from Z on (names in
     * other alphabets with it), null everything.
     */
    fun letterRange(letter: String?): Pair<String?, String?> = when (letter) {
        null -> null to null
        "#" -> null to "A"
        "Z" -> "Z" to null
        else -> letter to LETTERS.getOrNull(LETTERS.indexOf(letter) + 1)
    }

    /** Decades offered as filters. */
    fun decades(fromYear: Int = 1920, toYear: Int = 2020): List<Int> = (fromYear..toYear step 10).toList().reversed()

    /** Everything from one studio or network, newest first. */
    fun byStudio(name: String) = ItemQuery(types = listOf(ItemKind.MOVIE, ItemKind.SERIES), studios = listOf(name), sort = QuerySort.RELEASE_DATE, descending = true, limit = 200)

    /** Everything from one year, best rated first. */
    fun byYear(year: Int) = ItemQuery(types = listOf(ItemKind.MOVIE, ItemKind.SERIES), yearFrom = year, yearTo = year, sort = QuerySort.RATING, descending = true, limit = 200)

    /** The decades a library actually has titles from (newest first), or the usual list if unknown. */
    fun decadesFor(years: List<Int>): List<Int> = years.map { it / 10 * 10 }.distinct().sortedDescending().ifEmpty { decades() }

    fun typesFor(kind: CollectionKind?): List<ItemKind> = when (kind) {
        CollectionKind.MOVIES -> listOf(ItemKind.MOVIE)
        CollectionKind.TV_SHOWS -> listOf(ItemKind.SERIES)
        CollectionKind.BOX_SETS -> listOf(ItemKind.BOX_SET)
        CollectionKind.MUSIC_VIDEOS -> listOf(ItemKind.MUSIC_VIDEO)
        CollectionKind.MUSIC -> listOf(ItemKind.MUSIC_ALBUM)
        else -> listOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.VIDEO)
    }

    /**
     * The query counting what comes before [letter], whose total is where that letter starts
     * in a name-sorted list ("#" starts at 0).
     */
    fun before(query: ItemQuery, letter: String): ItemQuery? =
        if (letter == "#") null else query.copy(nameBefore = letter, nameFrom = null)

    /** Which letter the item at the top of the list belongs to, for highlighting the A–Z bar. */
    /** The letter [item] files under: by the server's sort name when known, else its name. */
    fun letterOf(item: MediaItem): String = letterOf(item.sortName ?: item.name)

    /**
     * Where [letter]'s first title is in [items] (sorted by name, [descending] or not), starting
     * from the server's count [estimate] and moving to the edge of the letter's titles. The count
     * alone can land inside or after the letter when the server counts differently than it sorts.
     * Returns `items.size` when every loaded title comes before the letter.
     */
    fun firstOfLetter(items: List<MediaItem>, letter: String, estimate: Int, descending: Boolean): Int {
        val target = LETTERS.indexOf(letter)
        fun rank(i: Int) = LETTERS.indexOf(letterOf(items[i]))
        // Titles at or past the letter, in list order.
        fun reached(i: Int) = if (descending) rank(i) <= target else rank(i) >= target
        var i = estimate.coerceIn(0, items.size)
        while (i > 0 && reached(i - 1)) i--
        while (i < items.size && !reached(i)) i++
        return i
    }

    fun letterOf(name: String): String {
        val first = name.trim().removePrefix("The ").removePrefix("An ").removePrefix("A ").firstOrNull()?.uppercaseChar() ?: return "#"
        return if (first in 'A'..'Z') first.toString() else "#"
    }
}

/**
 * How a page of rows (Home, a pinned page, a library's Recommended, Genres, Studios, Decades or own
 * tab) is shown on TV: as its rows (each with its own look), or its titles together in one of the
 * All tab's views, with the grids' column choice. Saved per page with `saveView`.
 */
@Serializable
data class TabView(
    val rows: Boolean = true,
    val view: BrowseView = BrowseView.GRID,
    val columns: Map<BrowseView, Int> = emptyMap(),
    /** This tab's Composition pattern and Collage lines. */
    val composition: Composition = Composition.HIERARCHICAL,
    val collageLines: CollageLines = CollageLines.GENRE,
    /** TV, details and artwork rather than posters first for this tab's grid; null: the Default Layout's ([DisplayPrefs.tvGridDetails]). */
    val gridDetails: Boolean? = null,
) {
    fun columnsFor(music: Boolean): Int = columns[view]?.takeIf { it in view.columnChoices } ?: view.defaultColumns(music)

    /** The columns chosen for the view; null for Automatic. */
    val columnsSet: Int? get() = columns[view]?.takeIf { it in view.columnChoices }
}
