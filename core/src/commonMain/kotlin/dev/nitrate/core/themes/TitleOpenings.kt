package dev.nitrate.core.themes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.SegmentKind
import dev.nitrate.core.pages.DisplayPrefs

/**
 * Openings behind details pages: a show's opening titles (the intro its first season's episodes mark
 * for Skip Intro) played silently and looping behind the show's, its seasons' and its episodes'
 * details pages, from the episode's own file, nothing made or kept on the server. Always the first
 * season's, so nothing later in the show is given away. A theme video, when on and the title has one,
 * comes first. Off unless chosen (Settings: "Openings behind details pages"), never in Easy mode or
 * with Reduce motion, and only on the server's own network (a 4K file isn't streamed over the
 * internet for a backdrop); nothing is asked of the server while it's off.
 */
object TitleOpenings {
    /** The pages that play one: a show's, and its seasons' and episodes' (the show's opening). */
    val KINDS = setOf(ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE)

    /** Episodes of the first season looked at for a marked opening, in order. */
    const val EPISODES_TRIED = 3

    /** The shortest stretch taken as an opening (shorter marks are a cold open's title card or a mistake). */
    const val SHORTEST_MS = 20_000L

    /** The longest (longer marks take in the episode's first scene too). */
    const val LONGEST_MS = 240_000L

    /** Whether [item]'s details page plays its show's opening behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.titleOpenings && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in KINDS && showOf(item) != null

    /** The show [item] belongs to (itself, for a show). */
    fun showOf(item: MediaItem): String? = if (item.kind == ItemKind.SERIES) item.id else item.seriesId

    /** The show's first season: the lowest numbered one that's there, specials (season 0) last. */
    fun firstSeason(seasons: List<MediaItem>): MediaItem? =
        seasons.filter { !it.isMissing }.minByOrNull { s -> s.indexNumber?.takeIf { it > 0 } ?: Int.MAX_VALUE }

    /** The episodes of the first season to look at, in order, those not on the server left out. */
    fun episodesToTry(episodes: List<MediaItem>): List<MediaItem> =
        episodes.filter { !it.isMissing }.sortedBy { it.indexNumber ?: Int.MAX_VALUE }.take(EPISODES_TRIED)

    /** An episode's opening among its [segments]: its intro, when it's an opening's length. */
    fun opening(segments: List<MediaSegment>): MediaSegment? =
        segments.firstOrNull { it.kind == SegmentKind.INTRO && it.endMs - it.startMs in SHORTEST_MS..LONGEST_MS }
}
