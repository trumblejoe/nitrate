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
import kotlinx.serialization.Serializable

@Serializable
data class PreviousEpisodeSettings(
    val scope: Scope = Scope.PREVIOUS,
    val includeSpecials: Boolean = true,
    val detectGaps: Boolean = true,
    /** Don't ask about an episode that's already part-watched: the user started it on purpose. */
    val skipWhenResuming: Boolean = true,
)

/** Warns before playing an episode when an earlier one is unwatched or missing from the library. */
object PreviousEpisodePlugin : PlaybackGuard {
    override val id = "previous-episode"
    override val name = words("plugin_previous_episode_name")
    override val description = words("plugin_previous_episode_description")
    override val enabledByDefault = true

    private const val MAX_LISTED = 3

    override suspend fun beforePlay(item: MediaItem, host: PluginHost): GuardDecision {
        if (!item.isEpisode) return GuardDecision.Allow
        val seriesId = item.seriesId ?: return GuardDecision.Allow
        val s = host.store.current(id, PreviousEpisodeSettings())
        if (s.skipWhenResuming && item.user.positionMs > 0L) return GuardDecision.Allow

        val episodes = host.server.allEpisodes(seriesId)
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

    private fun MediaItem.toRef() = EpisodeRef(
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

    private fun Gap.describe(): Words = when (this) {
        is Gap.MissingEpisodes -> if (from == to) words("previous_episode_gap_one", season, from) else words("previous_episode_gap_range", season, from, to)
        is Gap.MissingSeason -> words("previous_episode_gap_season", season)
    }
}
