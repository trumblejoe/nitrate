package dev.nitrate.core.stats

import dev.nitrate.core.admin.bytesLabel
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import kotlin.math.roundToInt

/** The parts of Server stats, each shown when the Companion has its [feature]. */
enum class StatsPart(val label: Words, val feature: String) {
    VIEWING(words("server_stats_part_viewing"), ServerStats.FEATURE),
    LIBRARY(words("server_stats_part_library"), LibraryUse.FEATURE),
    PLAYBACK(words("server_stats_part_playback"), PlaybackStats.FEATURE),
}

/** What genres are put in order by. */
enum class GenreOrder(val label: Words) { LEAST_WATCHED(words("library_use_least_watched")), MOST_TITLES(words("library_use_most_titles")) }

/**
 * A whole split in three, drawn as one bar: [most] (the strongest), [some] and [none], and in words
 * by whole percents that add up to a hundred.
 */
interface UseSplit {
    val titles: Int
    val most: Int
    val some: Int
    val none: Int
}

/** Whole percents of [UseSplit]'s three parts, the largest left over first, so they always make a hundred. */
internal fun UseSplit.percents(): List<Int> = percentsOf(titles, listOf(most, some, none))

/** [parts] of [whole] in whole percents that make a hundred (all 0 of nothing). */
internal fun percentsOf(whole: Int, parts: List<Int>): List<Int> {
    if (whole <= 0) return parts.map { 0 }
    val exact = parts.map { it * 100.0 / whole }
    val given = exact.map { it.toInt() }.toMutableList()
    exact.indices.sortedByDescending { exact[it] - given[it] }.take((100 - given.sum()).coerceIn(0, parts.size)).forEach { given[it]++ }
    return given
}

/** How much of a library ([id]) or a genre gets watched: by anyone in the last year, only before that, or never. A show is one title. */
data class UseLine(val id: String?, val name: String, override val titles: Int, val recent: Int, val earlier: Int, val never: Int, val bytes: Long, val neverBytes: Long) : UseSplit {
    override val most get() = recent
    override val some get() = earlier
    override val none get() = never

    /** "412 titles · 1.2 TB". */
    val size: Words get() = listOf(plural("library_use_titles", titles, titles), bytesLabel(bytes)).joined()

    /** "38% watched in the past year, 22% before that, 40% never (512.0 GB)". */
    val said: Words get() = percents().let { (a, b, c) ->
        if (never > 0) words("library_use_line", a, b, c, bytesLabel(neverBytes)) else words("library_use_line_all", a, b)
    }
}

/** What became of the films or shows added in the last year, once each had had its first month: watched in it, later, or not yet. */
data class AdditionsLine(val kind: ItemKind, override val titles: Int, val soon: Int, val later: Int, val notYet: Int) : UseSplit {
    override val most get() = soon
    override val some get() = later
    override val none get() = notYet

    /** "24 films added". */
    val name: Words get() = if (kind == ItemKind.SERIES) plural("library_use_shows_added", titles, titles) else plural("library_use_films_added", titles, titles)

    /** "50% watched within a month, 12% later, 38% not yet". */
    val said: Words get() = percents().let { (a, b, c) -> words("library_use_additions_line", a, b, c) }
}

/** A show at least two people stopped watching with more of it to watch (never who). */
data class StoppedShow(val id: String, val name: String, val started: Int, val stopped: Int, val after: Int, val episodes: Int) {
    /** "2 of 3 people stopped, after about 4 of 62 episodes". */
    val detail: Words get() = words("library_use_stopped_line", stopped, started, after, episodes)
}

/**
 * What the libraries' films and shows are used for (Companion feature `libraryuse`, admins): totals
 * only, never who, nor a show only one person stopped watching.
 */
data class LibraryUse(
    val libraries: List<UseLine>,
    val genres: List<UseLine>,
    val additions: List<AdditionsLine>,
    /** From when additions are counted: a year ago, or when viewings began to be recorded; null: nothing recorded yet. */
    val addedSinceMs: Long?,
    val stopped: List<StoppedShow>,
) {
    /** The genres least of which was watched in the last year (of those, the largest first), or the largest; at most ten. */
    fun genres(order: GenreOrder): List<UseLine> = when (order) {
        GenreOrder.LEAST_WATCHED -> genres.sortedWith(compareBy<UseLine> { (it.recent * 1000.0 / it.titles).roundToInt() }.thenByDescending { it.titles })
        GenreOrder.MOST_TITLES -> genres.sortedByDescending { it.titles }
    }.take(10)

    companion object {
        const val FEATURE = "libraryuse"
    }
}
