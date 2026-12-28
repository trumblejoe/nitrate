package dev.nitrate.core.partners

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.unblurredSpoiler
import dev.nitrate.core.pages.DisplayPrefs

/**
 * One rule for what gives something away, the same on every screen of every app:
 *
 * - Something the user hasn't seen anywhere (not in their own history, not in any of their groups'
 *   records) is a spoiler when "Hide spoilers" is on, and always on a title they watch with a Together
 *   group (watching together is the pact, whatever the setting).
 * - On a show watched with Together partners, an episode the user has seen but a partner hasn't stays
 *   hidden too (unless the user keeps that show to their own spoiler rules).
 * - Whatever a group's schedule locks now is hidden whatever the setting.
 *
 * Hidden means: an episode's picture blurred and its name "Episode 5"; the description of an episode,
 * a film, a season or a show held back (a show or season is seen once all of it is: Jellyfin marks it
 * played then). [safe] makes the copy every screen shows, so no screen has to remember.
 */
object Spoilers {
    /** How strongly a hidden picture is blurred, in dp: the same on every card, page and view of both apps. */
    const val BLUR_DP: Int = 24

    /**
     * Seen in one of the user's playlists (each playlist keeps its own record, apart from the user's own
     * Watched marks): set by the app at sign-in. For spoilers only: seen anywhere is seen.
     */
    var seenInPlaylists: (String) -> Boolean = { false }

    /** Whether the user has seen [item] anywhere: on their own, in a playlist, or with any of their groups. */
    fun seen(item: MediaItem, info: PartnersInfo?): Boolean =
        item.user.played || item.user.seen || seenInPlaylists(item.id) || info?.groups.orEmpty().any { g -> g.ownRecord?.contains(item.id) == true }

    /** Whether [item] is part of a title the user watches with a Together group. */
    fun togetherTitle(item: MediaItem, info: PartnersInfo?): Boolean =
        info?.groups.orEmpty().any { g -> g.together && (g.holds(item.id) || item.seriesId?.let(g::holds) == true) }

    private fun hidden(prefs: DisplayPrefs, item: MediaItem, progress: List<PartnerProgress>, info: PartnersInfo?, locked: Boolean): Boolean {
        if (locked) return true
        if (!prefs.hideSpoilers && !togetherTitle(item, info)) return false
        if (!seen(item, info)) return true
        // Seen, but a Together partner hasn't (only Together groups' progress is given).
        return item.seriesId !in prefs.ownSpoilerShows && progress.any { item.id !in it.watched }
    }

    /** Whether an episode's picture (and name) gives something away. */
    fun picture(prefs: DisplayPrefs, item: MediaItem, progress: List<PartnerProgress>, info: PartnersInfo?, locked: Boolean): Boolean =
        item.spoiler || (item.kind == ItemKind.EPISODE && hidden(prefs, item, progress, info, locked))

    /** Whether the description of an episode, a film, a season or a show gives something away. */
    fun description(prefs: DisplayPrefs, item: MediaItem, progress: List<PartnerProgress>, info: PartnersInfo?, locked: Boolean): Boolean =
        item.spoiler || (item.kind in DESCRIBED && hidden(prefs, item, progress, info, locked))

    /** What a description can give away for: a season's or a show's tells what happens in it too. */
    private val DESCRIBED = setOf(ItemKind.EPISODE, ItemKind.MOVIE, ItemKind.SEASON, ItemKind.SERIES)

    /** The name a hidden episode goes by, in words: "Episode 5" (just "Episode" without a number); [safe] takes them written. */
    fun name(item: MediaItem): dev.nitrate.core.words.Words = item.indexNumber?.let { dev.nitrate.core.words.words("spoiler_episode_n", it) } ?: dev.nitrate.core.words.words("spoiler_episode")

    /**
     * [item] as screens show it: a hidden episode named "Episode 5", without its description and marked
     * to be blurred; a film, season or show whose description would give something away, without it;
     * anything else as it is.
     */
    fun safe(
        item: MediaItem, prefs: DisplayPrefs, progress: List<PartnerProgress>, info: PartnersInfo?,
        /** Whether pictures can be blurred here: where they can't (Android before 12), a spoiler shows the show's picture or none. */
        blurs: Boolean = true,
        /** [name], [TogetherRow.START_NAME] and [TogetherRow.START_ABOUT] written in the app's language. */
        written: (dev.nitrate.core.words.Words) -> String,
        locked: (MediaItem) -> Boolean,
    ): MediaItem {
        if (TogetherRow.isStart(item)) return item.copy(name = written(TogetherRow.START_NAME), overview = written(TogetherRow.START_ABOUT))
        if (dev.nitrate.core.comingup.ComingUp.isCalendar(item)) return item.copy(name = written(dev.nitrate.core.comingup.ComingUp.CALENDAR_NAME), overview = written(dev.nitrate.core.comingup.ComingUp.CALENDAR_ABOUT))
        if (item.spoiler) return item
        val lock = locked(item)
        return when {
            picture(prefs, item, progress, info, lock) -> item.copy(name = written(name(item)), overview = null, spoiler = true).let { if (blurs) it else it.unblurredSpoiler() }
            item.overview != null && description(prefs, item, progress, info, lock) -> item.copy(overview = null)
            else -> item
        }
    }
}
