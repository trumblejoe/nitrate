package dev.nitrate.core.admin

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/** Whether a show is still being made, by Jellyfin's `SeriesStatus` names ([wire]). */
enum class SeriesState(val wire: String, val label: Words) {
    CONTINUING("Continuing", words("series_state_continuing")),
    ENDED("Ended", words("series_state_ended")),
    UNRELEASED("Unreleased", words("series_state_unreleased"));

    companion object {
        /** The states to choose from: what's stored, and its name. */
        val choices: List<Pair<String, Words>> = entries.map { it.wire to it.label }
    }
}

/**
 * The order a show's files are numbered in, by Jellyfin's `DisplayOrder` values ([wire]), which its
 * providers look the episodes up by: those TheMovieDb has, then TheTVDB's own. None set is as aired.
 */
enum class EpisodeNumbering(val wire: String, val label: Words) {
    ORIGINAL_AIR_DATE("originalAirDate", words("episode_order_original_air_date")),
    ABSOLUTE("absolute", words("episode_order_absolute")),
    DVD("dvd", words("episode_order_dvd")),
    DIGITAL("digital", words("episode_order_digital")),
    STORY_ARC("storyArc", words("episode_order_story_arc")),
    PRODUCTION("production", words("episode_order_production")),
    TV("tv", words("episode_order_tv")),
    ALTERNATE("alternate", words("episode_order_alternate")),
    REGIONAL("regional", words("episode_order_regional")),
    ALTERNATE_DVD("altdvd", words("episode_order_alternate_dvd"));

    companion object {
        /** The orders to choose from besides as aired: what's stored, and its name. */
        val choices: List<Pair<String, Words>> = entries.map { it.wire to it.label }
    }
}
