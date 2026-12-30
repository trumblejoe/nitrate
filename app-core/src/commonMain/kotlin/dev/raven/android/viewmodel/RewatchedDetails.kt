package dev.raven.android.viewmodel

import dev.raven.core.details.ShowPages
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.core.playlists.PlaylistRecord
import dev.raven.core.playlists.PlaylistRecords
import dev.raven.core.playlists.Rewatches

/**
 * What the page's Watched button is about: the season on a season's page ([seasonPage]: its item is the
 * show), else the title itself.
 */
fun DetailsState.marks(seasonPage: Boolean): MediaItem? =
    if (seasonPage && item?.kind == ItemKind.SERIES) seasons.getOrNull(selectedSeason) ?: item else item

/** What comes next in [record]: a rewatch's ends with the show, a watchlist's goes back for what was passed over. */
fun apartNext(record: PlaylistRecord, episodes: List<MediaItem>): MediaItem? =
    if (dev.raven.core.playlists.PlaylistRuns.isListed(record.playlistId)) dev.raven.core.playlists.Watchlists.next(record, episodes) else Rewatches.next(record, episodes)

/**
 * The page as its show's rewatch or a watchlist ([record]) has it: the title's, its seasons' and its episodes' marks, resume
 * points and what's next, in place of the user's own. Everything drawn from the state follows, in every
 * layout; what's done to the user's own marks goes by the state itself.
 */
fun DetailsState.inRewatch(record: PlaylistRecord): DetailsState {
    // Its place alone (just started, or moved by a mark) isn't a viewing: no "Last watched today" for it.
    fun over(list: List<MediaItem>) = PlaylistRecords.apply(list, record).map { e ->
        if (e.user.played || e.user.positionMs > 0) e else e.copy(user = e.user.copy(lastPlayedMs = null))
    }
    val all = over(allEpisodes)
    val seen = all.count { it.user.played }
    // A show or season: watched once all of it is, in the rewatch.
    fun whole(own: UserState) = own.copy(played = false, playedPercentage = null, positionMs = 0, unplayedCount = null, lastPlayedMs = null, seen = own.seen || own.played)
    return copy(
        item = item?.let { i ->
            if (i.kind == ItemKind.SERIES) i.copy(user = whole(i.user).copy(played = all.isNotEmpty() && seen == all.size, unplayedCount = if (all.isEmpty()) null else all.size - seen))
            else over(listOf(i)).single()
        },
        seasons = ShowPages.counted(seasons.map { it.copy(user = whole(it.user)) }, all),
        episodes = over(episodes),
        allEpisodes = all,
        nextUp = apartNext(record, all),
        // How often it was finished, and when, stay the user's own.
    )
}
