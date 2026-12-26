package dev.nitrate.core.admin

import dev.nitrate.core.companion.SaidDto
import dev.nitrate.core.playback.Languages
import dev.nitrate.core.playback.formatName
import dev.nitrate.core.playback.languageName
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/**
 * Which audio and subtitle tracks an admin wants kept (Companion feature `unwantedtracks`), by
 * three-letter language code. An empty list leaves that kind of track alone.
 */
@Serializable
data class TrackRules(
    val audio: List<String> = emptyList(),
    val subtitles: List<String> = emptyList(),
    val keepCommentary: Boolean = true,
    val keepSdh: Boolean = true,
    /** The server's own language, from the Companion: kept whatever is chosen, as each title's original language is. Empty: not set. */
    val always: List<String> = emptyList(),
) {
    /** Nothing chosen yet: there is nothing to preview. */
    val empty: Boolean get() = audio.isEmpty() && subtitles.isEmpty()

    /** What no choice here can remove. */
    val floor: Words get() = if (always.isEmpty()) words("unwanted_floor_missing") else words("unwanted_floor", always.map(::languageName).joined(words("words_comma")))

    fun toggleAudio(language: String): TrackRules = copy(audio = audio.toggled(language))

    fun toggleSubtitles(language: String): TrackRules = copy(subtitles = subtitles.toggled(language))

    private fun List<String>.toggled(language: String) = if (language in this) this - language else this + language

    companion object {
        private val OFFERED = listOf("eng", "jpn", "spa", "fra", "deu", "ita", "por", "kor", "zho", "rus", "nld", "swe", "nor", "dan", "fin", "pol", "hin", "ara")

        /** The languages to choose from: those Nitrate has names for, and any other already [chosen]. */
        fun offered(chosen: List<String>): List<String> = OFFERED + chosen.filter { it !in OFFERED }

        /** "English, Japanese", or that these tracks are left alone. */
        fun said(chosen: List<String>): Words = if (chosen.isEmpty()) words("unwanted_left_alone") else chosen.map(::languageName).joined(words("words_comma"))
    }
}

/** An audio or subtitle track inside a file. */
@Serializable
data class FileTrack(
    val index: Int,
    val audio: Boolean,
    val language: String? = null,
    val name: String? = null,
    val codec: String? = null,
    val forced: Boolean = false,
    val sdh: Boolean = false,
    val commentary: Boolean = false,
    val described: Boolean = false,
    val original: Boolean = false,
    val bytes: Long? = null,
) {
    /** "English · TrueHD · Director's commentary". */
    val label: Words get() = listOfNotNull(
        Languages.normal(language)?.let(::languageName) ?: words("unwanted_language_unknown"),
        formatName(codec)?.let(Words::plain),
        words("track_forced").takeIf { forced },
        name?.takeIf { it.isNotBlank() }?.let(Words::plain),
    ).joined()
}

/** What the rules say of one track: whether it would be removed, and why (the Companion's code). */
@Serializable
data class TrackVerdict(val track: FileTrack, val remove: Boolean = false, val why: String = "") {
    /** Why, in words; nothing for a reason a newer Companion gives. */
    val reason: Words? get() = when (why) {
        "language" -> words("unwanted_why_language")
        "server" -> words("unwanted_why_server")
        "original" -> words("unwanted_why_original")
        "unknown_language" -> words("unwanted_why_unknown_language")
        "unrecognized" -> words("unwanted_why_unrecognized")
        "last_audio" -> words("unwanted_why_last_audio")
        "last_subtitles" -> words("unwanted_why_last_subtitles")
        "only_subtitles" -> words("unwanted_why_only_subtitles")
        "not_asked" -> words("unwanted_why_not_asked")
        "unsure" -> words("unwanted_why_unsure")
        "other_language" -> words("unwanted_why_other_language")
        "commentary" -> words("unwanted_why_commentary")
        "sdh" -> words("unwanted_why_sdh")
        else -> null
    }

    /** "Remove · Not a language you keep · 1.2 GB", "Keep · Original language". */
    val said: Words get() = listOfNotNull(
        if (remove) words("unwanted_remove") else words("unwanted_keep"),
        reason,
        track.bytes?.takeIf { remove }?.let { bytesLabel(it) },
    ).joined()
}

/** What a dry run found of a file; [wire] is the Companion's name for it. */
enum class PlanState(val wire: String, val label: Words) {
    CHANGE("change", words("unwanted_state_change")),
    LINKED("linked", words("unwanted_state_linked")),
    UNSURE("unsure", words("unwanted_state_unsure")),
    FAILED("failed", words("unwanted_state_failed")),
    NOTHING("nothing", words("unwanted_state_nothing")),
    ;

    companion object {
        fun of(wire: String): PlanState = entries.firstOrNull { it.wire == wire } ?: FAILED
    }
}

/** What the rules would do to one file; an episode is told by its numbers, never its name. */
@Serializable
data class FilePlan(
    val itemId: String,
    val name: String = "",
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val state: String = "",
    val note: SaidDto? = null,
    val bytes: Long = 0,
    val tracks: List<TrackVerdict> = emptyList(),
    val freedBytes: Long = 0,
    val removed: Int = 0,
) {
    val planState: PlanState get() = PlanState.of(state)

    /** "Dune (2021)", "The Night Reel · Season 2, episode 5". */
    val title: Words get() = when {
        season != null || episode != null -> words("hlabel_episode", name, season ?: 0, episode ?: 0)
        year != null -> words("space_title_year", name, year)
        else -> Words.plain(name)
    }

    /** "Remove 3 tracks · About 1.2 GB", or why it is left alone. */
    val detail: Words get() = note?.words() ?: when (planState) {
        PlanState.NOTHING -> words("unwanted_nothing_to_remove")
        PlanState.LINKED -> listOfNotNull(removal, words("unwanted_waits_for_link")).joined()
        else -> removal
    }

    private val removal: Words get() = listOfNotNull(
        plural("unwanted_remove_tracks", removed, removed),
        freedBytes.takeIf { it > 0 }?.let { words("unwanted_about_bytes", bytesLabel(it)) },
    ).joined()
}

/** A dry run's totals: files by state, and the tracks that would be removed (waiting files included). */
@Serializable
data class DryRunCounts(
    val change: Int = 0,
    val nothing: Int = 0,
    val linked: Int = 0,
    val unsure: Int = 0,
    val failed: Int = 0,
    val tracks: Int = 0,
    val freedBytes: Long = 0,
    val unknownSizes: Int = 0,
) {
    fun of(state: PlanState): Int = when (state) {
        PlanState.CHANGE -> change
        PlanState.LINKED -> linked
        PlanState.UNSURE -> unsure
        PlanState.FAILED -> failed
        PlanState.NOTHING -> nothing
    }

    val files: Int get() = change + nothing + linked + unsure + failed

    /** The states with files to list, in order. */
    val listed: List<PlanState> get() = PlanState.entries.filter { it != PlanState.NOTHING && of(it) > 0 }

    /** "84 tracks would be removed from 31 files, freeing about 42 GB." and how many sizes are missing from that. */
    val summary: Words get() = if (tracks == 0) words("unwanted_summary_none") else listOfNotNull(
        plural("unwanted_summary", tracks, tracks, change + linked, bytesLabel(freedBytes)),
        plural("unwanted_summary_unknown", unknownSizes, unknownSizes).takeIf { unknownSizes > 0 },
    ).joined(words("words_space"))
}

/** How much of a library a dry run checks: its latest titles, or all of it. */
enum class DryRunReach(val newest: Int?, val label: Words) {
    FEW(25, words("unwanted_reach_newest", 25)),
    MORE(100, words("unwanted_reach_newest", 100)),
    ALL(null, words("unwanted_reach_all")),
}

/** A dry run, going or finished, with the page of its [files] asked for. */
@Serializable
data class TrackDryRun(
    val running: Boolean = false,
    val stopped: Boolean = false,
    /** The library checked, and how many of its latest titles (null: all). */
    val parentId: String? = null,
    val newest: Int? = null,
    val rulesChanged: Boolean = false,
    val startedAt: Long = 0,
    val total: Int = 0,
    val done: Int = 0,
    val counts: DryRunCounts = DryRunCounts(),
    val files: List<FilePlan> = emptyList(),
) {
    companion object {
        /** The Companion lists this when it has Unwanted tracks. */
        const val FEATURE = "unwantedtracks"

        /** Files asked for at a time. */
        const val PAGE = 100
    }
}
