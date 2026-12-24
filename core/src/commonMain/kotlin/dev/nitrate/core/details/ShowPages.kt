package dev.nitrate.core.details

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import dev.nitrate.core.model.MediaItem

/** A show's and a season's pages: what Play says, and how far through each season is (no I/O). */
object ShowPages {
    /**
     * Which of [seasons] a show's page opens on for its next episode [next]: its own season, or for a
     * special placed in the watch order the season it airs in (whose list holds it); -1 when none.
     */
    fun seasonIndexOf(seasons: List<MediaItem>, next: MediaItem): Int {
        val placedIn = next.takeIf { it.seasonNumber == 0 }?.let { it.airsBeforeSeason ?: it.airsAfterSeason }
        if (placedIn != null) seasons.indexOfFirst { (it.indexNumber ?: it.seasonNumber) == placedIn }.takeIf { it >= 0 }?.let { return it }
        return seasons.indexOfFirst { it.id == next.seasonId }
    }

    /**
     * A show's seasons as its pages list them: Specials (season 0) after the numbered seasons, since
     * they're extras rather than where the show starts; the rest in the server's order.
     */
    fun specialsLast(seasons: List<MediaItem>): List<MediaItem> = seasons.filter { it.indexNumber != 0 } + seasons.filter { it.indexNumber == 0 }

    /** A show's or season's Play: "Continue S2:E4" when that episode is under way, else "Play S2:E4". */
    fun playLabel(target: MediaItem): String {
        val where = "S${target.seasonNumber ?: "?"}:E${target.indexNumber ?: "?"}"
        return (if (target.user.positionMs > 0 && !target.user.played) "Continue " else "Play ") + where
    }

    /**
     * [seasons] with their counts taken from the show's own episodes ([episodes], all of them): the server
     * counts files, so a double episode would be one ("8 of 9 watched" on episode 10). A season none of
     * them belongs to (or all of them, before the episodes are known) keeps the server's counts.
     */
    fun counted(seasons: List<MediaItem>, episodes: List<MediaItem>): List<MediaItem> {
        if (episodes.isEmpty()) return seasons
        val bySeason = episodes.groupBy { it.seasonId }
        return seasons.map { season ->
            val (seen, total) = DetailsFacts.counts(bySeason[season.id].orEmpty())
            if (total == 0) season
            else season.copy(childCount = total, user = season.user.copy(played = seen == total, unplayedCount = total - seen))
        }
    }

    /** Episodes watched in [season], of how many (null: the server didn't say how many it holds). */
    fun watched(season: MediaItem): Pair<Int, Int>? {
        val total = season.childCount ?: return null
        if (total <= 0) return null
        val left = season.user.unplayedCount
        val seen = when {
            season.user.played -> total
            // Just marked unwatched here: the count it had still says none left, but none are watched.
            left == 0 -> 0
            left != null -> (total - left).coerceIn(0, total)
            else -> return null
        }
        return seen to total
    }

    /** A season card's line: "Watched", "6 episodes" (not started), "3 of 6 watched" (or "3 to watch" when the total isn't known). */
    fun seasonLine(season: MediaItem): Words {
        watched(season)?.let { (seen, total) ->
            return when (seen) {
                total -> words("season_watched")
                0 -> plural("season_episodes", total, total)
                else -> words("season_seen_of", seen, total)
            }
        }
        return when {
            season.user.played -> words("season_watched")
            (season.user.unplayedCount ?: 0) > 0 -> words("season_to_watch", season.user.unplayedCount ?: 0)
            else -> Words.NONE
        }
    }

    /** How far through [season] (0–1), for its card's bar; null when not started, watched, or unknown. */
    fun seasonProgress(season: MediaItem): Float? {
        val (seen, total) = watched(season) ?: return season.user.playedPercentage?.toFloat()?.div(100f)?.takeIf { it > 0f && it < 1f }
        return (seen.toFloat() / total).takeIf { it > 0f && it < 1f }
    }

    /** [season] as its card draws it: the bar at how far through it is ([withProgress] off: no bar). */
    fun seasonCard(season: MediaItem, withProgress: Boolean = true): MediaItem =
        season.copy(user = season.user.copy(playedPercentage = seasonProgress(season)?.takeIf { withProgress }?.let { it * 100.0 }))

    /** A season card's line without how far through it is: "6 episodes" (or nothing when not known). */
    fun seasonSize(season: MediaItem): Words = season.childCount?.takeIf { it > 0 }?.let { plural("season_episodes", it, it) } ?: Words.NONE
}
