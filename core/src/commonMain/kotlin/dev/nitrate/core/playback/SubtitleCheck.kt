package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * The kinds of subtitles the playback test checks, each a track in the bundled subtitle clip
 * (`subtitles.mkv`, tools/generate-test-clips.sh). [formats] are Jellyfin's codec names for the kind
 * (what the server profile lists); [id] is what results and [PlaybackSettings.burnInSubtitles] keep.
 */
enum class SubtitleKind(val id: String, val label: String, val formats: List<String>, val picture: Boolean, val trackTitle: String) {
    SRT("srt", "SRT", listOf("srt", "subrip"), false, "SRT"),
    WEBVTT("webvtt", "WebVTT", listOf("vtt", "webvtt"), false, "WebVTT"),
    ASS("ass", "ASS/SSA (styled)", listOf("ass", "ssa"), false, "ASS"),
    PGS("pgs", "PGS (Blu-ray pictures)", listOf("pgssub"), true, "PGS"),
    VOBSUB("vobsub", "VobSub (DVD pictures)", listOf("dvdsub"), true, "VobSub");

    companion object {
        fun of(id: String): SubtitleKind? = entries.firstOrNull { it.id == id }

        /** The kind a Jellyfin subtitle codec name belongs to. */
        fun ofFormat(format: String): SubtitleKind? = entries.firstOrNull { format.lowercase() in it.formats }
    }
}

/** How a subtitle came onto the screen in the playback test ([SubtitleCheck]). */
enum class SubtitleDrawer(val words: String) {
    /** Media3's text cues, drawn by its subtitle view. */
    TEXT("Media3's text drawing"),

    /** Media3's picture cues (PGS, VobSub), drawn by its subtitle view. */
    PICTURES("Media3's picture drawing"),

    /** Nitrate's libass layer, styled as the file says. */
    LIBASS("libass, styled"),
}

/**
 * Whether a subtitle track was really drawn, not just accepted: the playback test plays the
 * subtitle clip once per kind with that track chosen and, every [SAMPLE_MS], notes whether anything
 * was on screen from the app's subtitle path (Media3's cues reaching its view, or libass handing
 * pictures to its layer). Each of [CUES] must have been drawn inside its time, and nothing well
 * outside them.
 */
object SubtitleCheck {
    /** The clip's cues (ms), as tools/generate-test-clips.sh writes them on every track. */
    val CUES = listOf(500L..1500L, 2000L..3000L)

    /** The clip's length. */
    const val CLIP_MS = 4000L

    /** How often the screen is looked at while it plays. */
    const val SAMPLE_MS = 100L

    /** Within this of a cue's edges, either answer counts (the player's clock and the view's drawing are a frame or two apart). */
    const val EDGE_MS = 200L

    /** What was on screen at one moment of the clip. */
    data class Sample(val atMs: Long, val drawn: Boolean, val drawer: SubtitleDrawer? = null)

    data class Verdict(val outcome: Outcome, val detail: Words, val drawer: SubtitleDrawer?) {
        val drawn get() = outcome == Outcome.PASSED
    }

    fun judge(kind: SubtitleKind, samples: List<Sample>): Verdict {
        val inside = { s: Sample, c: LongRange -> s.atMs >= c.first + EDGE_MS && s.atMs <= c.last - EDGE_MS }
        val outside = { s: Sample -> CUES.none { s.atMs >= it.first - EDGE_MS && s.atMs <= it.last + EDGE_MS } }
        val shown = CUES.count { c -> samples.any { inside(it, c) && it.drawn } }
        val looked = CUES.count { c -> samples.any { inside(it, c) } }
        val lingered = samples.count { outside(it) && it.drawn }
        val drawer = samples.filter { it.drawn }.groupingBy { it.drawer }.eachCount().maxByOrNull { it.value }?.key
        return when {
            looked < CUES.size -> Verdict(Outcome.FAILED, words("subcheck_too_short"), drawer)
            shown == 0 -> Verdict(Outcome.FAILED, words("subcheck_never"), null)
            shown < CUES.size -> Verdict(Outcome.FAILED, drawer?.let { words("subcheck_some_by", shown, CUES.size, it.words) } ?: words("subcheck_some", shown, CUES.size), drawer)
            // One stray look is the view catching up; more is a line left up after its time.
            lingered > 1 -> Verdict(Outcome.FAILED, drawer?.let { words("subcheck_lingered_by", it.words) } ?: words("subcheck_lingered"), drawer)
            else -> Verdict(Outcome.PASSED, drawer?.let { words("subcheck_on_time_by", it.words) } ?: words("subcheck_on_time"), drawer)
        }
    }

}
