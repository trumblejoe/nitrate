package dev.nitrate.core.diagnostics

import dev.nitrate.core.companion.said
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import kotlinx.serialization.Serializable

/**
 * The admin tools that change files (Companion feature `trackfixes`): an MKV file's default and
 * forced tags fixed in place, and forced tracks made beside a video. Every change is kept on the
 * Companion and can be undone.
 */
object TrackFixes {
    const val FEATURE = "trackfixes"

    /** Kinds of track made by earlier releases (still listed under the changes made). */
    const val SIGNS = "signs"
    const val FOREIGN = "foreign"
    /** A smart-styled track saved beside a title (Save as a track). */
    const val STYLED = "styled"
    /**
     * The one kind of track made now: forced subtitles for an audio track, made from a full text
     * track (its signs, songs not sung in the audio's language, and lines spoken in another
     * language) or from a Blu-ray picture track (PGS: the subtitles it marks forced inside itself).
     */
    const val FORCED = "forced"
    /** The Companion makes tracks for many titles at once (`TrackFixes/Batch`). */
    const val BATCH_FEATURE = "trackbatch"

    /** Picture subtitle codecs the forced subtitles can be taken from. */
    fun isPgs(codec: String?): Boolean = codec?.lowercase() in setOf("pgssub", "pgs", "hdmv_pgs_subtitle", "sup")

    /**
     * The audio a forced track made from subtitle track [subtitleIndex] goes with unless the admin
     * picks another, as the Companion chooses it: audio in the subtitles' own language (the default
     * one first), else the default audio, else the first.
     */
    fun audioFor(source: dev.nitrate.core.model.MediaSource, subtitleIndex: Int?): Int? {
        val language = source.streams.firstOrNull { it.index == subtitleIndex }?.language
        val audio = source.streams.filter { it.kind == dev.nitrate.core.model.StreamKind.AUDIO }
        return (audio.filter { dev.nitrate.core.playback.Languages.same(it.language, language) }.sortedByDescending { it.isDefault }.firstOrNull()
            ?: audio.firstOrNull { it.isDefault } ?: audio.firstOrNull())?.index
    }

    /** The places in [preview]'s list of the lines not in [kept], for Make track to leave out. */
    fun leftOut(preview: TrackPreview, kept: Set<Int>): List<Int> = preview.lines.indices.filter { it !in kept }
}

/**
 * Tracks being made for many titles at once (a season or a show) on the Companion: how far it has
 * got ([done] of [total], [made] of them), the title it is on ([current]), and each title refused
 * with the Companion's reason.
 */
@kotlinx.serialization.Serializable
data class TrackBatch(
    val running: Boolean,
    val kind: String,
    val language: String? = null,
    val total: Int = 0,
    val done: Int = 0,
    val made: Int = 0,
    val current: String? = null,
    val refused: List<BatchRefusal> = emptyList(),
)

/** A title a batch made no track for, and the Companion's reason. */
@kotlinx.serialization.Serializable
data class BatchRefusal(val itemId: String, val message: String)

/** One track's new tags (null: unchanged), with its name for the confirmation ("English · Full"). */
@Serializable
data class TagChange(val index: Int, val default: Boolean? = null, val forced: Boolean? = null, val label: Words = Words.NONE) {
    /** "Forced → not forced", "Default → not default", in words for the confirmation. */
    val describe: Words
        get() = listOfNotNull(
            forced?.let { if (it) words("tagchange_to_forced") else words("tagchange_from_forced") },
            default?.let { if (it) words("tagchange_to_default") else words("tagchange_from_default") },
        ).joined()

    /** "English · Full: Forced → not forced". */
    val line: Words get() = words("tagchange_line", label, describe)
}

/** One track's tags before and after a fix, as the Companion kept them. */
@Serializable
data class TagChangeMade(val index: Int, val defaultBefore: Boolean, val forcedBefore: Boolean, val defaultAfter: Boolean, val forcedAfter: Boolean)


/** One line a track would have: when it shows, its words, why it was picked (the Companion's words), and what it is ([PreviewGroup]'s codes). */
@Serializable
data class TrackPreviewLine(val startMs: Long, val endMs: Long, val text: String, val why: List<dev.nitrate.core.companion.SaidDto> = emptyList(), val group: String = "") {
    /** Why it was picked, in words ("reads like a sign, no voice under it"). */
    val reason: Words get() = why.said(words("words_comma")) ?: Words.NONE

    /** What the line is, when the apps know the code. */
    val kind: PreviewGroup? get() = PreviewGroup.entries.firstOrNull { it.code == group }
}

/** What a line of a forced track is; the admin can leave a whole group out before it is made. */
enum class PreviewGroup(val code: String) {
    /** A sign or other writing on screen. */
    SIGN("sign"),

    /** A song's lyrics, not sung in the audio's language. */
    SONG("song"),

    /** A line spoken in another language than the audio's. */
    FOREIGN("foreign"),

    /** A Blu-ray picture track's own forced subtitle. */
    FORCED("forced"),
}

/**
 * The lines a track would have before it is written: [id] makes the track from these same lines
 * ([dev.nitrate.core.MediaServer.makeTrack] with it), [evidence] counts the lines per reason, and
 * [note] says what the admin should know (untranslated lines left out, audio not listened to).
 */
@Serializable
data class TrackPreview(
    val id: String,
    val lines: List<TrackPreviewLine> = emptyList(),
    val evidence: Map<String, Int> = emptyMap(),
    /** What the admin should know, a sentence each. */
    val notes: List<dev.nitrate.core.companion.SaidDto> = emptyList(),
) {
    /** [notes] as one paragraph; null when there are none. */
    val note: Words? get() = notes.said()
}

/** A change made to a file, or a track made beside it (`GET /Nitrate/TrackFixes`). */
@Serializable
data class TrackFix(
    val id: String,
    val at: Long,
    val user: String,
    val itemId: String,
    /** "tags", "signs" or "foreign". */
    val kind: String,
    val changes: List<TagChangeMade> = emptyList(),
    val madeFile: String? = null,
    val lines: Int = 0,
    val evidence: Map<String, Int>? = null,
    val undone: Boolean = false,
    /** For a made track: how many lines the full track it was made from has (0 for tracks made before this was kept). */
    val sourceLines: Int = 0,
    /** For a made track still in place: what is wrong with it ([TrackProblem]'s codes; the apps' strings files say it in words). */
    val problems: List<String> = emptyList(),
) {
    /** A made track still in place with something wrong with it: Remove takes it away (an undo). */
    val flagged: Boolean get() = !undone && madeFile != null && problems.isNotEmpty()

    /** [problems] the apps know. */
    val knownProblems: List<TrackProblem> get() = problems.mapNotNull { code -> TrackProblem.entries.firstOrNull { it.code == code } }
}

/** What can be wrong with a made track (`Problems` in `GET /Nitrate/TrackFixes`). */
enum class TrackProblem(val code: String) {
    /** The file is no longer there. */
    GONE("gone"),

    /** It holds most of the full track's lines: a copy rather than part of it. */
    COPY("copy"),

    /** A newer track of the same kind and language is beside it. */
    DUPLICATE("duplicate"),
}

/** The Companion refused a fix; [message] says why, in words for the admin. */
class TrackFixRefused(why: dev.nitrate.core.words.Words) : dev.nitrate.core.words.WordsException(why)

/** What a fix run over a finding's files did: the changes made, and each file refused with the reason ("Show · S2 E5" to the message). */
data class TrackFixOutcome(val done: List<TrackFix>, val refused: List<Pair<Words, Words>>)
