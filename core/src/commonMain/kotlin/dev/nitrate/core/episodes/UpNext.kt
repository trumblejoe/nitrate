package dev.nitrate.core.episodes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** The episode after another in viewing order, specials included where they're placed. */
object UpNext {
    fun after(current: MediaItem, seriesEpisodes: List<MediaItem>): MediaItem? {
        if (current.kind != ItemKind.EPISODE) return null
        val byId = seriesEpisodes.associateBy { it.id }
        val order = EpisodeOrder.viewingOrder(seriesEpisodes.map { it.toRef() })
        val index = order.indexOfFirst { it.id == current.id }
        if (index < 0) return null
        return order.getOrNull(index + 1)?.let { byId[it.id] }
    }

    /**
     * The next [count] unwatched episodes after the last one watched, for keeping downloads
     * topped up. Specials with no placement are left out.
     */
    fun upcoming(seriesEpisodes: List<MediaItem>, count: Int): List<MediaItem> {
        val byId = seriesEpisodes.associateBy { it.id }
        val order = EpisodeOrder.viewingOrder(seriesEpisodes.map { it.toRef() })
        val lastWatched = order.indexOfLast { it.played }
        return order.drop(lastWatched + 1).filterNot { it.played }.take(count).mapNotNull { byId[it.id] }
    }

    /**
     * A show's episodes in viewing order: by season and number, specials where their "airs
     * before/after" places them; specials with no placement and episodes not in the library left
     * out. Everything that walks a show in order (groups, playlists, Up Next) goes by this.
     */
    fun inOrder(seriesEpisodes: List<MediaItem>): List<MediaItem> {
        val byId = seriesEpisodes.associateBy { it.id }
        return EpisodeOrder.viewingOrder(seriesEpisodes.map { it.toRef() }).mapNotNull { byId[it.id] }.filterNot { it.isMissing }
    }

    /**
     * Where a show stands in viewing order: the episodes after the last one watched, the first being
     * the one to watch next (a show not started begins with whatever comes first, a placed special
     * included); empty when it's all watched. Jellyfin's Next Up skips placed specials, so anything
     * offering a show's next episode goes by this.
     */
    fun fromNext(seriesEpisodes: List<MediaItem>): List<MediaItem> {
        val order = inOrder(seriesEpisodes)
        return order.drop(order.indexOfLast { it.user.played } + 1)
    }

    /** Whether [item] has a place in viewing order: anything but a special with no "airs before/after". */
    fun placed(item: MediaItem): Boolean =
        item.kind != dev.nitrate.core.model.ItemKind.EPISODE || (item.seasonNumber ?: 0) != 0 ||
            item.airsBeforeSeason != null || item.airsAfterSeason != null

    internal fun MediaItem.toRef() = EpisodeRef(
        id = id,
        season = seasonNumber,
        episode = indexNumber,
        episodeEnd = indexNumberEnd,
        airsBeforeSeason = airsBeforeSeason,
        airsBeforeEpisode = airsBeforeEpisode,
        airsAfterSeason = airsAfterSeason,
        played = user.played,
        label = dev.nitrate.core.words.Words.plain(episodeLabel.orEmpty()),
    )
}
