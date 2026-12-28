package dev.nitrate.core.episodes

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import dev.nitrate.core.episodes.EpisodeOrder.Scope
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.plugins.GuardAction
import dev.nitrate.core.plugins.GuardChoice
import dev.nitrate.core.plugins.GuardDecision
import dev.nitrate.core.plugins.PlaybackGuard
import dev.nitrate.core.plugins.PluginHost
import dev.nitrate.core.plugins.current
import dev.nitrate.core.plugins.update
import dev.nitrate.core.collections.CollectionFacts
import kotlinx.serialization.Serializable

@Serializable
data class PreviousEpisodeSettings(
    val scope: Scope = Scope.PREVIOUS,
    val includeSpecials: Boolean = true,
    val detectGaps: Boolean = true,
    /** Don't ask about an episode that's already part-watched: the user started it on purpose. */
    val skipWhenResuming: Boolean = true,
    /** Ask about what's played from a playlist or collection too, films included, and offer something safe from it. */
    val lists: Boolean = true,
    /** Playlists and collections the user said not to ask about again. */
    val quietLists: Set<String> = emptySet(),
)

/**
 * Warns before playing an episode when an earlier one is unwatched or missing from the library; and, from a
 * playlist or collection, before an episode or film further on in its story than the user has watched, with
 * something safe from that list to play instead ([AheadInList]).
 */
object PreviousEpisodePlugin : PlaybackGuard {
    override val id = "previous-episode"
    override val name = words("plugin_previous_episode_name")
    override val description = words("plugin_previous_episode_description")
    override val enabledByDefault = true

    private const val MAX_LISTED = 3
    private const val SHUFFLE_WAIT_MS = 6_000L

    /** A watch group's play goes by the group's own place, never by a list. */
    override suspend fun beforePlay(item: MediaItem, host: PluginHost, origin: dev.nitrate.core.partners.PlayOrigin?): GuardDecision {
        val list = if (origin is dev.nitrate.core.partners.PlayOrigin.GroupCard) null else host.lists?.listOf(item)?.takeIf { it.holds(item) }
        return if (list == null) beforePlay(item, host) else beforePlayFrom(list, item, host)
    }

    private suspend fun beforePlayFrom(list: PlayedList, item: MediaItem, host: PluginHost): GuardDecision {
        val s = host.store.current(id, PreviousEpisodeSettings())
        if (!s.lists || list.id in s.quietLists || (s.skipWhenResuming && item.user.positionMs > 0L)) return GuardDecision.Allow
        val ahead = AheadInList(host.server, host.lists!!, list, s.scope, s.includeSpecials)
        val before = ahead.before(item)
        if (before.isEmpty()) return GuardDecision.Allow
        // Something from the list; failing that, where its own story goes on.
        val instead = runCatching { ahead.insteadOf(item) }.getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e else null } ?: before.first()
        val lines = before.take(MAX_LISTED).map { words("previous_episode_unwatched", nameOf(it, item)) } +
            listOfNotNull((before.size - MAX_LISTED).takeIf { it > 0 }?.let { words("previous_episode_more", it) })
        return GuardDecision.Ask(
            words("ahead_title"), lines.joined(words("words_newline")),
            listOf(
                GuardChoice(words("previous_episode_play_instead", CollectionFacts.next(instead)), GuardAction.PlayInstead(instead)),
                GuardChoice(words("previous_episode_play_anyway", nameOf(item, item)), GuardAction.PlayAnyway),
                GuardChoice(plural("previous_episode_mark_and_play", before.size, before.size), GuardAction.MarkWatchedThenPlay(before.map { it.id })),
                GuardChoice(if (list.isPlaylist) words("ahead_quiet_playlist") else words("ahead_quiet_collection"), GuardAction.RunThenPlay { quiet(list, host) }),
                GuardChoice(words("previous_episode_cancel"), GuardAction.Cancel),
            ),
        )
    }

    override suspend fun beforeShuffle(items: List<MediaItem>, host: PluginHost, ask: suspend (GuardDecision.Ask) -> GuardAction): List<MediaItem>? {
        val list = items.firstOrNull()?.let { host.lists?.listOf(it) } ?: return items
        val s = host.store.current(id, PreviousEpisodeSettings())
        if (!s.lists || list.id in s.quietLists) return items
        // A very long list on a slow server plays as asked rather than keep the user waiting.
        val safe = kotlinx.coroutines.withTimeoutOrNull(SHUFFLE_WAIT_MS) { AheadInList(host.server, host.lists!!, list, s.scope, s.includeSpecials).safe(items) } ?: return items
        val ahead = items.size - safe.size
        if (ahead == 0) return items
        var chosen: List<MediaItem>? = items
        val action = ask(GuardDecision.Ask(
            words("ahead_title"), plural("ahead_shuffle_message", ahead, ahead, items.size),
            listOfNotNull(
                GuardChoice(plural("ahead_shuffle_safe", safe.size, safe.size), GuardAction.RunThenPlay { chosen = safe }).takeIf { safe.isNotEmpty() },
                GuardChoice(words("ahead_shuffle_all"), GuardAction.PlayAnyway),
                GuardChoice(if (list.isPlaylist) words("ahead_quiet_playlist") else words("ahead_quiet_collection"), GuardAction.RunThenPlay { quiet(list, host) }),
                GuardChoice(words("previous_episode_cancel"), GuardAction.Cancel),
            ),
        ))
        return when (action) {
            GuardAction.Cancel -> null
            is GuardAction.RunThenPlay -> { action.run(); chosen }
            else -> chosen
        }
    }

    private suspend fun quiet(list: PlayedList, host: PluginHost) =
        host.store.update(id, PreviousEpisodeSettings()) { it.copy(quietLists = it.quietLists + list.id) }

    /** An episode by its number, a film by its name. */
    private fun nameOf(part: MediaItem, of: MediaItem): Words = if (part.isEpisode && of.isEpisode) part.toRef().label else CollectionFacts.next(part)

    override suspend fun beforePlay(item: MediaItem, host: PluginHost): GuardDecision {
        if (!item.isEpisode) return GuardDecision.Allow
        val seriesId = item.seriesId ?: return GuardDecision.Allow
        val s = host.store.current(id, PreviousEpisodeSettings())
        if (s.skipWhenResuming && item.user.positionMs > 0L) return GuardDecision.Allow

        val episodes = host.server.episodesForPlay(seriesId)
        val byId = episodes.associateBy { it.id }
        val check = EpisodeOrder.check(episodes.map { it.toRef() }, item.id, s.scope, s.includeSpecials, s.detectGaps)
        if (check.clear) return GuardDecision.Allow

        val lines = buildList {
            check.unwatched.take(MAX_LISTED).forEach { add(words("previous_episode_unwatched", it.label)) }
            if (check.unwatched.size > MAX_LISTED) add(words("previous_episode_more", check.unwatched.size - MAX_LISTED))
            check.gaps.forEach { add(it.describe()) }
        }
        val choices = buildList {
            check.unwatched.firstOrNull()?.let { first ->
                byId[first.id]?.let { add(GuardChoice(words("previous_episode_play_instead", first.label), GuardAction.PlayInstead(it))) }
            }
            if (check.unwatched.isNotEmpty()) {
                val mark = plural("previous_episode_mark_and_play", check.unwatched.size, check.unwatched.size)
                add(GuardChoice(mark, GuardAction.MarkWatchedThenPlay(check.unwatched.map { it.id })))
            }
            add(GuardChoice(words("previous_episode_play_anyway", item.toRef().label), GuardAction.PlayAnyway))
            add(GuardChoice(words("previous_episode_cancel"), GuardAction.Cancel))
        }
        val title = if (check.unwatched.isNotEmpty()) words("previous_episode_missed_title") else words("previous_episode_missing_title")
        return GuardDecision.Ask(title, lines.joined(words("words_newline")), choices)
    }

    private fun Gap.describe(): Words = when (this) {
        is Gap.MissingEpisodes -> if (from == to) words("previous_episode_gap_one", season, from) else words("previous_episode_gap_range", season, from, to)
        is Gap.MissingSeason -> words("previous_episode_gap_season", season)
    }
}

internal fun MediaItem.toRef() = EpisodeRef(
    id = id,
    season = seasonNumber,
    episode = indexNumber,
    episodeEnd = indexNumberEnd,
    airsBeforeSeason = airsBeforeSeason,
    airsBeforeEpisode = airsBeforeEpisode,
    airsAfterSeason = airsAfterSeason,
    played = user.played,
    // By number only, as everywhere: a special's name can give its plot away ("Special 3").
    label = dev.nitrate.core.details.DetailsFacts.label(this),
)
