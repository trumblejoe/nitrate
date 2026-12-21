package dev.nitrate.core.admin

import dev.nitrate.core.model.AirDates
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.WordsException
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/** How long nobody has watched it ([days]); [NEVER]: nobody ever has, and it was added over a year ago. */
enum class SpaceAge(val days: Int, val label: Words, val never: Boolean = false) {
    HALF_YEAR(182, words("space_age_half_year")),
    YEAR(365, words("space_age_year")),
    TWO_YEARS(730, words("space_age_two_years")),
    NEVER(365, words("space_age_never"), never = true),
}

/** What Free up space is asked for: a library (null: every one), how long unwatched, and [watched]: only what someone watched at least once. */
data class SpaceAsk(val libraryId: String? = null, val age: SpaceAge = SpaceAge.YEAR, val limit: Int = 200, val watched: Boolean = false) {
    /** Another age; Never watched turns [watched] off, since nothing could be both. */
    fun aged(to: SpaceAge): SpaceAsk = copy(age = to, watched = watched && !to.never)

    /** [watched] on or off; on, it leaves Never watched for a year. */
    fun toggleWatched(): SpaceAsk = copy(watched = !watched, age = if (!watched && age.never) SpaceAge.YEAR else age)
}

/**
 * A film or a whole show nobody has watched for that long, and nobody is keeping; [bytes] is what
 * its files take. It says when it was last watched, never by whom.
 */
data class SpaceTitle(
    val id: String,
    val name: String,
    val kind: ItemKind,
    val year: Int?,
    val bytes: Long,
    val files: Int,
    val addedMs: Long?,
    val watched: Boolean,
    val watchedMs: Long?,
    /** This account may delete it (its own permission in Jellyfin). */
    val deletable: Boolean,
) {
    /** "Dune (2021)". */
    val title: Words get() = if (year != null) words("space_title_year", name, year) else Words.plain(name)

    /** "Show · 42 files · Last watched 4 Mar 2018 · Added 2 Jan 2017", "Film · Never watched · Added 2 Jan 2017". */
    val detail: Words get() = listOfNotNull(
        if (kind == ItemKind.SERIES) words("space_show") else words("space_film"),
        plural("space_files", files, files).takeIf { files > 1 },
        when {
            !watched -> words("space_never_watched")
            watchedMs != null -> words("space_last_watched", AirDates.full(watchedMs))
            else -> words("space_watched")
        },
        addedMs?.let { words("space_added", AirDates.full(it)) },
    ).joined()
}

/** Free up space (Companion feature `space`, admins): what could go, biggest first. */
data class SpaceOverview(
    val bytes: Long,
    val items: Int,
    val freeBytes: Long,
    val freeItems: Int,
    /** Titles old enough that someone is keeping: in a playlist, a watch group, Continue Watching or a favourite. */
    val kept: Int,
    val titles: List<SpaceTitle>,
) {
    /** "12 titles, out of 412 films and shows taking 8.2 TB". */
    val summary: Words get() = plural("space_summary", freeItems, freeItems, items, bytesLabel(bytes))

    /** The overview once [titleId] is gone. */
    fun without(titleId: String): SpaceOverview {
        val gone = titles.firstOrNull { it.id == titleId } ?: return this
        return copy(bytes = bytes - gone.bytes, items = items - 1, freeBytes = freeBytes - gone.bytes, freeItems = freeItems - 1, titles = titles - gone)
    }

    companion object {
        /** The Companion lists this when it has Free up space. */
        const val FEATURE = "space"
    }
}

/** The server wouldn't delete a title, and why. */
class SpaceRefused(why: Words) : WordsException(why)
