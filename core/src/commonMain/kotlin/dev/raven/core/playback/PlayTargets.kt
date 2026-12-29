package dev.raven.core.playback

import dev.raven.core.MediaServer
import dev.raven.core.episodes.UpNext
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem

/**
 * What Play on a card means for things that aren't played themselves: a show plays its next
 * episode in watch order (resuming; a special placed before it included), else, all watched, the first in watch order; a season its first episode not
 * watched yet, else its first. Anything else plays as it is.
 */
object PlayTargets {
    /** Whether Play on [item] picks an episode first. */
    fun needsEpisode(item: MediaItem): Boolean = item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON

    /** Whether Play on [item] opens the video player (songs, audiobooks and books open their own). */
    fun opensPlayer(item: MediaItem): Boolean =
        needsEpisode(item) || (item.isPlayable && item.kind != ItemKind.AUDIO && item.kind != ItemKind.AUDIOBOOK)

    suspend fun episodeFor(server: MediaServer, item: MediaItem): MediaItem? = when (item.kind) {
        ItemKind.SERIES -> {
            val episodes = runCatching { server.episodesForPlay(item.id) }.getOrDefault(emptyList())
            if (episodes.isNotEmpty()) UpNext.fromNext(episodes).firstOrNull() ?: UpNext.inOrder(episodes).firstOrNull()
            // The episodes couldn't be read: the server's Next Up, else the first numbered season's first.
            else runCatching { server.nextUpFor(item.id) }.getOrNull()
                ?: firstOf(server, item.id, dev.raven.core.details.ShowPages.specialsLast(runCatching { server.seasons(item.id) }.getOrDefault(emptyList())).firstOrNull()?.id)
        }
        ItemKind.SEASON -> {
            val seriesId = item.seriesId ?: return null
            val episodes = runCatching { server.episodes(seriesId, item.id) }.getOrDefault(emptyList()).filterNot { it.isMissing }
            pick(episodes)
        }
        else -> item
    }

    /**
     * A show's next episode in watch order (resuming one partway; a special placed before it
     * included), null when it's all watched. Jellyfin's Next Up skips placed specials, so it's
     * asked only when the episodes can't be read. Everything offering a show's next episode goes by this.
     */
    suspend fun nextOf(server: MediaServer, seriesId: String): MediaItem? =
        nextOf(server, seriesId, runCatching { server.allEpisodes(seriesId) }.getOrDefault(emptyList()))

    /** [nextOf] for a caller that has read the show's [episodes] already (empty: they couldn't be read). */
    suspend fun nextOf(server: MediaServer, seriesId: String, episodes: List<MediaItem>): MediaItem? {
        return if (episodes.isNotEmpty()) UpNext.fromNext(episodes).firstOrNull() else runCatching { server.nextUpFor(seriesId) }.getOrNull()
    }

    private suspend fun firstOf(server: MediaServer, seriesId: String, seasonId: String?): MediaItem? {
        seasonId ?: return null
        return pick(runCatching { server.episodes(seriesId, seasonId) }.getOrDefault(emptyList()).filterNot { it.isMissing })
    }

    /** The first not yet watched (it resumes if part way), else the first. */
    fun pick(episodes: List<MediaItem>): MediaItem? = episodes.firstOrNull { !it.user.played } ?: episodes.firstOrNull()
}
