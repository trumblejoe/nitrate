package dev.nitrate.core.companion

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.formatClock
import kotlinx.serialization.Serializable

/**
 * The admins' skip marks overview (Companion feature `skips`, `/Nitrate/Skips`): how many
 * episodes have an intro, recap and final credits found, by library, show, season and episode,
 * why the others have none, and what Jellyfin holds for each (what every app is given).
 */
object SkipMarks {
    const val FEATURE = "skips"

    /**
     * The libraries ([dev.nitrate.core.MediaServer.skipLibraries]) and a library's shows and films
     * ([dev.nitrate.core.MediaServer.skipNames]) listed at once; a library counted only when asked.
     */
    const val LIBRARIES_FEATURE = "skipslibraries"

    /** An episode as the page names it: "S1 E2 · Chestnut"; a film by its name. */
    fun label(e: SkipEpisode): Words =
        if (e.number == null && e.season == null) Words.plain(e.name) else words("skip_episode_label", e.season ?: 0, e.number ?: 0, e.name)
}

/** One mark's state for one title (an intro, a recap, the final credits). */
@Serializable
data class SkipMark(
    /** [FOUND], [NONE], [REJECTED], [NOT_YET], [MISSING], [UNREADABLE], [ALONE] or [SHORT]. */
    val state: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
    /** Why there's none, in the server's few words (a code the apps word: [reason]). */
    val why: dev.nitrate.core.companion.SaidDto? = null,
) {
    val found get() = state == FOUND

    /** Why there's none, as words. */
    val reason: Words? get() = why?.words()

    /** What the page shows: "1:32–3:20", "None", "Not read yet", "File not on disk"… */
    val words: Words
        get() = when (state) {
            FOUND -> when {
                startMs == null -> words("skip_found")
                endMs == null -> Words.plain(formatClock(startMs))
                else -> words("skip_range", formatClock(startMs), formatClock(endMs))
            }
            NONE -> words("skip_none")
            REJECTED -> words("skip_rejected")
            NOT_YET -> words("skip_not_yet")
            MISSING -> words("skip_missing")
            UNREADABLE -> words("skip_unreadable")
            ALONE -> words("skip_alone")
            SHORT -> words("skip_short")
            else -> Words.plain(state)
        }

    /** A ✓ for found, ⚠ for a problem with the file, else nothing. */
    val mark: String
        get() = when (state) {
            FOUND -> "✓ "
            MISSING, UNREADABLE -> "⚠ "
            else -> ""
        }

    companion object {
        const val FOUND = "found"
        const val NONE = "none"
        const val REJECTED = "rejected"
        const val NOT_YET = "notYet"
        const val MISSING = "missing"
        const val UNREADABLE = "unreadable"
        const val ALONE = "alone"
        const val SHORT = "short"
    }
}

/** How many titles are in each state. */
@Serializable
data class SkipCounts(
    val found: Int = 0,
    val none: Int = 0,
    val notYet: Int = 0,
    val missing: Int = 0,
    val unreadable: Int = 0,
    val rejected: Int = 0,
    val alone: Int = 0,
    val short: Int = 0,
) {
    val total get() = found + none + notYet + missing + unreadable + rejected + alone + short

    /** Titles that could have one (too short and only-episode left out). */
    val possible get() = total - short - alone

    /** "41 of 50" and the others that apply: "41 of 50 · 6 none · 3 not read yet · 1 not on disk". */
    fun summary(): Words = listOfNotNull(
        words("skip_count_of", found, possible),
        none.takeIf { it > 0 }?.let { words("skip_count_none", it) },
        notYet.takeIf { it > 0 }?.let { words("skip_count_not_yet", it) },
        missing.takeIf { it > 0 }?.let { words("skip_count_missing", it) },
        unreadable.takeIf { it > 0 }?.let { words("skip_count_unreadable", it) },
        rejected.takeIf { it > 0 }?.let { words("skip_count_rejected", it) },
        alone.takeIf { it > 0 }?.let { words("skip_count_alone", it) },
    ).joined()

    /** Found as a share of those that could have one (0 when none could). */
    val share: Float get() = if (possible <= 0) 0f else found.toFloat() / possible
}

/** One library's marks. */
@Serializable
data class SkipLibrary(
    val id: String,
    val name: String,
    val films: Int = 0,
    val shows: Int = 0,
    val episodes: Int = 0,
    /** Its episodes' intros (null without episodes). */
    val intros: SkipCounts? = null,
    val recaps: Int = 0,
    val credits: SkipCounts = SkipCounts(),
    /** The Companion is switched off among the library's media segment providers: nothing it finds reaches the apps. */
    val off: Boolean = false,
    /** Films and episodes with a scene during or after their credits. */
    val withScenes: Int = 0,
)

/** A library as the skip marks page lists it before counting anything in it. */
@Serializable
data class SkipLibraryName(
    val id: String,
    val name: String,
    /** The Companion is switched off among the library's media segment providers. */
    val off: Boolean = false,
)

/** A show or film by name, before anything in it is counted. */
@Serializable
data class SkipTitleName(
    val id: String,
    val name: String,
    val year: Int? = null,
    val show: Boolean = false,
)

/** What a show or film has had found, without counting (marks reported wrong don't count). */
@Serializable
data class SkipFinds(
    val id: String,
    val intro: Boolean = false,
    val recap: Boolean = false,
    val credits: Boolean = false,
    val scenes: Boolean = false,
)

/** Every library's marks. */
@Serializable
data class SkipOverview(
    val libraries: List<SkipLibrary> = emptyList(),
    /** Episodes whose credits aren't read yet (read newest first, [creditHoursPerNight] a night). */
    val creditEpisodesWaiting: Int = 0,
    val creditHoursPerNight: Double = 0.0,
)

/** A show or film in the list. */
@Serializable
data class SkipTitle(
    val id: String,
    val name: String,
    val year: Int? = null,
    val show: Boolean = false,
    val episodes: Int = 1,
    val intros: SkipCounts? = null,
    val recaps: Int = 0,
    val credits: SkipCounts = SkipCounts(),
    /** Its episodes (or the film) with a scene during or after the credits. */
    val withScenes: Int = 0,
)

/** A segment Jellyfin holds now (any provider): what the apps are given. */
@Serializable
data class SkipSegment(val kind: String, val startMs: Long, val endMs: Long) {
    val words: Words get() = words("skip_segment", kind, formatClock(startMs), formatClock(endMs))
}

/** One episode's (or a film's) marks. */
@Serializable
data class SkipEpisode(
    val id: String,
    val season: Int? = null,
    val number: Int? = null,
    val name: String = "",
    val runtimeMs: Long = 0,
    val intro: SkipMark? = null,
    val recap: SkipMark? = null,
    val credits: SkipMark = SkipMark(SkipMark.NOT_YET),
    /** Scenes during or after the credits, in order. */
    val scenes: List<SkipScene> = emptyList(),
    /** What Jellyfin holds for it now. */
    val held: List<SkipSegment> = emptyList(),
    val path: String? = null,
)

/** One season as compared (with the specials that aired in it). */
@Serializable
data class SkipSeason(
    val number: Int? = null,
    val name: String = "",
    val intros: SkipCounts = SkipCounts(),
    val recaps: Int = 0,
    val credits: SkipCounts = SkipCounts(),
    val episodes: List<SkipEpisode> = emptyList(),
    /** Its episodes with a scene during or after the credits. */
    val withScenes: Int = 0,
)

/** A show's or film's marks, episode by episode. */
@Serializable
data class SkipDetail(
    val id: String,
    val name: String,
    val year: Int? = null,
    val show: Boolean = false,
    /** Being checked now at an admin's asking. */
    val checking: Boolean = false,
    val off: Boolean = false,
    val seasons: List<SkipSeason> = emptyList(),
    val film: SkipEpisode? = null,
)

/** Why an episode has no intro: the closest its opening came to an episode beside it. */
@Serializable
data class SkipHint(val episodeId: String, val atMs: Long? = null, val sharedMs: Long? = null, val why: dev.nitrate.core.companion.SaidDto = dev.nitrate.core.companion.SaidDto()) {
    /** Why, as words. */
    val reason: Words get() = why.words()
}

/** A scene during or after a title's credits. */
@Serializable
data class SkipScene(
    /** Where the stretch of credits before it starts. */
    val creditsStartMs: Long,
    val sceneStartMs: Long,
    /** After the credits (the last one), rather than during them. */
    val afterCredits: Boolean = false,
    /** The subtitles have someone speaking in it. */
    val spoken: Boolean = false,
) {
    /** "Scene during the credits at 42:15 · spoken", "Scene after the credits at 44:02". */
    val words: Words
        get() = when {
            afterCredits && spoken -> words("skip_scene_after_spoken", formatClock(sceneStartMs))
            afterCredits -> words("skip_scene_after", formatClock(sceneStartMs))
            spoken -> words("skip_scene_during_spoken", formatClock(sceneStartMs))
            else -> words("skip_scene_during", formatClock(sceneStartMs))
        }
}
