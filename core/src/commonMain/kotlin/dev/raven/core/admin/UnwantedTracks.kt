package dev.raven.core.admin

import dev.raven.core.companion.SaidDto
import dev.raven.core.playback.Languages
import dev.raven.core.playback.formatName
import dev.raven.core.playback.languageName
import dev.raven.core.playback.saysMore
import dev.raven.core.words.Words
import dev.raven.core.words.joined
import dev.raven.core.words.plural
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/**
 * Which audio and subtitle tracks an admin wants kept (Companion feature `unwantedtracks`), by
 * three-letter language code, besides the server's language and each title's original one.
 */
@Serializable
data class TrackRules(
    val audio: List<String> = emptyList(),
    val subtitles: List<String> = emptyList(),
    val keepCommentary: Boolean = true,
    val keepSdh: Boolean = true,
    /** No audio goes for its language. */
    val allAudio: Boolean = false,
    /** No subtitles go for their language. */
    val allSubtitles: Boolean = false,
    /** The server's own language, from the Companion: kept whatever is chosen. Empty: not set, and nothing can be checked. */
    val always: List<String> = emptyList(),
) {
    /**
     * The lines to tick for audio (else subtitles): those always kept first, ticked and fixed, then
     * all languages, then (unless all are kept) each one offered, with any in [seen] so that one
     * unticked stays in the open list.
     */
    fun lines(audio: Boolean, seen: List<String> = emptyList()): List<LanguageLine> {
        val chosen = if (audio) this.audio else subtitles
        val all = if (audio) allAudio else allSubtitles
        return always.map { LanguageLine(it, languageName(it), ticked = true, fixed = true) } +
            LanguageLine(ORIGINAL, words("unwanted_original_language"), ticked = true, fixed = true) +
            LanguageLine(ALL, words("unwanted_all_languages"), ticked = all, fixed = false) +
            (OFFERED + seen + chosen).distinct().filter { it !in always && !all }.map { LanguageLine(it, languageName(it), ticked = it in chosen, fixed = false) }
    }

    /** Ticks or unticks the line [key]. */
    fun toggle(audio: Boolean, key: String): TrackRules = when {
        key == ALL -> if (audio) copy(allAudio = !allAudio) else copy(allSubtitles = !allSubtitles)
        audio -> copy(audio = this.audio.toggled(key))
        else -> copy(subtitles = subtitles.toggled(key))
    }

    /** "English, Original language, Japanese", or that all are kept. */
    fun said(audio: Boolean): Words =
        if (if (audio) allAudio else allSubtitles) words("unwanted_all_languages")
        else (always.map(::languageName) + words("unwanted_original_language") + (if (audio) this.audio else subtitles).filter { it !in always }.map(::languageName)).joined(words("words_comma"))

    private fun List<String>.toggled(language: String) = if (language in this) this - language else this + language

    companion object {
        private const val ORIGINAL = "original"
        private const val ALL = "all"
        private val OFFERED = listOf("eng", "jpn", "spa", "fra", "deu", "ita", "por", "kor", "zho", "rus", "nld", "swe", "nor", "dan", "fin", "pol", "hin", "ara")
    }
}

/** A language to keep, as a line to tick; [fixed] ones can't be changed. */
data class LanguageLine(val key: String, val name: Words, val ticked: Boolean, val fixed: Boolean)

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
    /** Picture subtitles with more lines than the others in their language: probably SDH, which their words can't confirm. */
    val sdhLikely: Boolean = false,
) {
    /** "English · TrueHD · Director's commentary". */
    val label: Words get() = listOfNotNull(
        Languages.normal(language)?.let(::languageName) ?: words("unwanted_language_unknown"),
        formatName(codec)?.let(Words::plain),
        words("track_forced").takeIf { forced },
        words("unwanted_sdh_mark").takeIf { sdh },
        words("unwanted_sdh_likely_mark").takeIf { sdhLikely },
        name?.takeIf { it.isNotBlank() && saysMore(it, language, codec, forced, sdh) }?.let(Words::plain),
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
        "plain_unread" -> words("unwanted_why_plain_unread")
        "plain_untagged" -> words("unwanted_why_plain_untagged")
        "only_subtitles" -> words("unwanted_why_only_subtitles")
        "sdh_likely" -> words("unwanted_why_sdh_likely")
        "all" -> words("unwanted_why_all")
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
    val title: Words get() = titled(name, year, season, episode)

    /** "Remove 3 tracks · About 1.2 GB", or why it is left alone. */
    val detail: Words get() = note?.words() ?: when (planState) {
        PlanState.NOTHING -> words("unwanted_nothing_to_remove")
        PlanState.LINKED -> listOfNotNull(removal, words("unwanted_waits_for_link")).joined()
        else -> removal
    }

    /** The file's tracks as lines to copy: its title, what would happen, then each track and why. */
    val copied: List<Words> get() = listOf(title, detail) + tracks.map { words("unwanted_copied_track", it.track.label, it.said) }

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

/** What the server's two tasks for unwanted tracks may do. */
@Serializable
data class TrackTasks(
    /** Media files may be changed; off until an admin turns it on. */
    val allowed: Boolean = false,
    /** The libraries checked. */
    val libraries: List<String> = emptyList(),
    /** Only this many of each one's titles, the latest added; null: all of them. */
    val newest: Int? = null,
    /** Also from new titles as they arrive, while [allowed]; off until an admin turns it on. */
    val newTitles: Boolean = false,
) {
    val reach: DryRunReach get() = DryRunReach.entries.firstOrNull { it.newest == newest } ?: DryRunReach.ALL

    fun toggle(library: String) = copy(libraries = if (library in libraries) libraries - library else libraries + library)

    companion object {
        /** The category Jellyfin lists the Companion's tasks under. */
        const val CATEGORY = "Raven Companion"

        /** The task that lists what would be removed, and changes no file. */
        const val CHECK = "RavenCheckUnwantedTracks"

        /** The task that changes files. */
        const val REMOVE = "RavenRemoveUnwantedTracks"
    }
}

/** How much of each library a check goes through: its latest titles, or all of it. */
enum class DryRunReach(val newest: Int?, val label: Words) {
    FEW(25, words("unwanted_reach_newest", 25)),
    MORE(100, words("unwanted_reach_newest", 100)),
    ALL(null, words("unwanted_reach_all")),
}

/** A check (a dry run), going or finished, with the page of its [files] asked for. */
@Serializable
data class TrackDryRun(
    val running: Boolean = false,
    val stopped: Boolean = false,
    /** The tracks to keep or the libraries have changed since: nothing is removed from it. */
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

/** A title in a list of files, told by its numbers when it's an episode, never its name. */
private fun titled(name: String, year: Int?, season: Int?, episode: Int?): Words = when {
    season != null || episode != null -> words("hlabel_episode", name, season ?: 0, episode ?: 0)
    year != null -> words("space_title_year", name, year)
    else -> Words.plain(name)
}

/** A file asked for that was left as it is, and why. */
@Serializable
data class LeftAlone(val itemId: String = "", val name: String = "", val year: Int? = null, val season: Int? = null, val episode: Int? = null, val note: SaidDto? = null) {
    val title: Words get() = titled(name, year, season, episode)
}

/** Removing tracks, going or finished: files done, and how far the current one has got. */
@Serializable
data class RemovalRun(
    val running: Boolean = false,
    val stopped: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val percent: Int = 0,
    val changed: Int = 0,
    val left: List<LeftAlone> = emptyList(),
    /** Why it ended early, when nobody stopped it: no room, or the day's limit. */
    val note: SaidDto? = null,
    /** The self-test before any file is changed: "running", or "passed"; an undo has none. */
    val test: String? = null,
) {
    /** How the self-test went; why it failed is the [note]. */
    val tested: Words? get() = when (test) {
        "running" -> words("unwanted_testing").takeIf { running }
        "passed" -> words("unwanted_test_passed")
        else -> null
    }

    val part: Float get() = if (total > 0) (done + percent / 100f) / total else 0f
}

/** A file that had tracks removed; they are kept for a while and can be put back. */
@Serializable
data class TrackRemoval(
    val id: String,
    val itemId: String = "",
    val name: String = "",
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val at: Long = 0,
    val tracks: List<FileTrack> = emptyList(),
    val freedBytes: Long = 0,
    val keptUntil: Long = 0,
    val state: String = "",
) {
    val title: Words get() = titled(name, year, season, episode)

    /** Its tracks can be put back. */
    val undoable: Boolean get() = state == "kept"

    /** "French · AC3; German · PGS". */
    val removed: Words get() = tracks.map { it.label }.joined(Words.plain("; "))

    /** "480 MB smaller · Undo for 6 more days". */
    fun detail(nowMs: Long): Words = listOfNotNull(
        words("unwanted_smaller", bytesLabel(freedBytes)).takeIf { state != "undone" },
        when (state) {
            "kept" -> ((keptUntil - nowMs + DAY_MS - 1) / DAY_MS).toInt().coerceAtLeast(1).let { plural("unwanted_undo_days", it, it) }
            "undone" -> words("unwanted_put_back")
            else -> words("unwanted_undo_over")
        },
    ).joined()

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}

/** How much room removing may take: the most written in a day (0: no limit), and the free space always left. */
@Serializable
data class TrackSpace(val dayBytes: Long = 100 * GB, val leaveFree: Long = 50 * GB) {
    companion object {
        private const val GB = 1_000_000_000L
        val DAY = listOf(100 * GB, 200 * GB, 500 * GB, 0L)
        val FREE = listOf(50 * GB, 100 * GB, 200 * GB)

        fun dayLabel(bytes: Long): Words = if (bytes == 0L) words("unwanted_no_limit") else bytesLabel(bytes)
        fun freeLabel(bytes: Long): Words = bytesLabel(bytes)
    }
}

/** Removing going or last done ([run]), every file [changed], the latest first, and the size of what is kept to undo them. */
@Serializable
data class TrackRemovals(val run: RemovalRun? = null, val changed: List<TrackRemoval> = emptyList(), val space: TrackSpace = TrackSpace(), val keptBytes: Long = 0) {
    val kept: Words get() = bytesLabel(keptBytes)
}
