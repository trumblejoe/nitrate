package dev.nitrate.core.family

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import kotlinx.serialization.Serializable

/**
 * This device's lock on grown-up titles (Settings → Family → Locked titles): titles rated above
 * [aboveAge] (and, with [lockUnrated], films and shows with no rating) need the parent PIN before
 * they play, and are hidden until unlocked. Kept on this device only, like profile PINs: it belongs
 * to the shared TV, whichever account or profile is signed in.
 */
@Serializable
data class TitleLockSettings(
    /** Titles rated above this age are locked; null: the lock is off. */
    val aboveAge: Int? = null,
    val lockUnrated: Boolean = false,
) {
    val on: Boolean get() = aboveAge != null
}

/** What's unlocked right now (memory only, gone when the device sleeps or the app restarts). */
data class Unlocks(
    /** Everything is unlocked until this time (ms), from "Everything for 2 hours" or "Show locked titles". */
    val everythingUntilMs: Long = 0,
    /** Titles unlocked one at a time ("Just this title"): ids of films, shows and episodes. */
    val titles: Set<String> = emptySet(),
) {
    fun everything(nowMs: Long) = nowMs < everythingUntilMs
    fun covers(item: MediaItem, nowMs: Long): Boolean =
        everything(nowMs) || item.id in titles || (item.seriesId != null && item.seriesId in titles)

    fun withTitle(item: MediaItem) = copy(titles = titles + (TitleLock.titleId(item)))
    fun withEverything(nowMs: Long, forMs: Long = TitleLock.EVERYTHING_MS) = copy(everythingUntilMs = nowMs + forMs)

    companion object { val NONE = Unlocks() }
}

/** One rule for every screen and every way a title can start. */
object TitleLock {
    /** "Everything for 2 hours". */
    const val EVERYTHING_MS = 2 * 60 * 60 * 1000L

    /** Kinds a rating applies to. Folders, music, books and channels are never locked. */
    private val RATED = setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO, ItemKind.BOX_SET)

    /** Kinds that count as unrated when they carry no rating (home videos, collections and extras never do). */
    private val NEEDS_RATING = setOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE)

    /** Seasons and episodes usually carry no rating of their own: they take their show's. */
    fun needsSeriesRating(item: MediaItem): Boolean =
        ownRating(item) == null && item.seriesId != null &&
            (item.kind == ItemKind.EPISODE || item.kind == ItemKind.SEASON)

    /** An item's own rating: an admin's Custom rating first, else the official one. */
    fun ownRating(item: MediaItem): String? = item.customRating?.takeIf { it.isNotBlank() } ?: item.officialRating?.takeIf { it.isNotBlank() }

    /** The rating that applies: the item's own, else (seasons and episodes) its show's. */
    fun ratingOf(item: MediaItem, seriesRating: String? = null): String? =
        ownRating(item) ?: seriesRating?.takeIf { needsSeriesRating(item) && it.isNotBlank() }

    /** The id an unlock of "just this title" is kept against: an episode or season unlocks its whole show. */
    fun titleId(item: MediaItem): String = item.seriesId ?: item.id

    /**
     * Whether [item] is locked on this device. [seriesRating] is its show's rating where [needsSeriesRating];
     * an extra or trailer is checked with [ownerRating], the rating of the title it belongs to.
     */
    fun isLocked(
        item: MediaItem,
        settings: TitleLockSettings,
        scale: RatingScale,
        unlocks: Unlocks = Unlocks.NONE,
        nowMs: Long = 0,
        seriesRating: String? = null,
        ownerRating: String? = null,
    ): Boolean {
        val limit = settings.aboveAge ?: return false
        if (item.kind !in RATED) return false
        if (unlocks.covers(item, nowMs)) return false
        val rating = ratingOf(item, seriesRating) ?: ownerRating?.takeIf { it.isNotBlank() }
        val age = scale.ageOf(rating)
        if (age == null) return settings.lockUnrated && (rating != null || item.kind in NEEDS_RATING || ownerRating != null)
        return age > limit
    }

    /** The words for a locked title's rating: "Rated 15", or "Not rated". */
    fun ratedLabel(item: MediaItem, seriesRating: String? = null): Words =
        ratingOf(item, seriesRating)?.let { words("lock_rated", it) } ?: words("lock_not_rated")

    /** The choices of age the setting offers, with how each reads. */
    val AGES: List<Pair<Int, Words>> = listOf(
        0 to words("lock_age_everyone"), 7 to Words.plain("7"), 10 to Words.plain("10 (PG)"), 12 to Words.plain("12"),
        13 to Words.plain("13 (PG-13)"), 14 to Words.plain("14 (TV-14)"), 15 to Words.plain("15"), 16 to Words.plain("16"),
    )
}
