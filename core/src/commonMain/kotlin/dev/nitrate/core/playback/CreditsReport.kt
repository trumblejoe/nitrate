package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.formatClock

/** A stretch that looked like credits and wasn't counted, and why (the server's words). */
data class VetoedStretch(val startMs: Long, val endMs: Long, val why: String)

/**
 * The Companion's Credits check for one title (admins; `GET /Nitrate/Credits/{itemId}/Report`,
 * feature `creditsreport`): what its credits reader decided, for a summary in a few words, and
 * the whole report as the server sent it ([json], one row of features per second) to copy.
 */
data class CreditsReport(
    val runtimeMs: Long,
    /** Where the scanned part starts. */
    val startMs: Long,
    val skips: List<CreditSkip>,
    /** Where the final credits start, when it ends on them. */
    val outroStartMs: Long?,
    /** Viewers marked the final credits wrong: they're not handed out. */
    val outroRejected: Boolean,
    /** Subtitle lines that voted; null when the title has none indexed (pictures decided alone). */
    val dialogueLines: Int?,
    val vetoed: List<VetoedStretch>,
    /** Frames in the report. */
    val rows: Int,
    /** Being read on the server now: ask again in a few minutes. */
    val reading: Boolean,
    /** Why there are no rows, when there aren't. */
    val note: String?,
    val json: String,
    /** How long the server took to read it (null: read before it kept this). */
    val readMs: Long? = null,
    /** Frames it decoded. */
    val framesDecoded: Int? = null,
    /** How far back it read: where decoding started. */
    val readFromMs: Long? = null,
    /** The hardware decoding it used (ffmpeg's `-hwaccel` name); null: software. */
    val hardware: String? = null,
) {
    /** In a few words: where the credits start, any scene during or after them, and why. */
    fun summary(): Words {
        if (reading) return words("creport_reading")
        if (rows == 0) return note?.let { Words.plain(it) } ?: words("creport_not_read")
        val parts = mutableListOf<Words>()
        val creditsStart = (skips.map { it.creditsStartMs } + listOfNotNull(outroStartMs)).minOrNull()
        parts += if (creditsStart == null) words("creport_none_after", formatClock(startMs)) else words("creport_start", formatClock(creditsStart))
        skips.forEach { s ->
            val at = formatClock(s.sceneStartMs)
            parts += when {
                s.afterCredits && s.spoken -> words("creport_after_spoken", at)
                s.afterCredits -> words("creport_after", at)
                s.spoken -> words("creport_during_spoken", at)
                else -> words("creport_during", at)
            }
        }
        if (skips.isNotEmpty() && outroStartMs != null && outroStartMs > skips.maxOf { it.sceneStartMs }) parts += words("creport_final", formatClock(outroStartMs))
        if (outroRejected) parts += words("creport_outro_rejected")
        vetoed.forEach { parts += words("creport_vetoed", formatClock(it.startMs), formatClock(it.endMs), it.why) }
        parts += when (dialogueLines) {
            null -> words("creport_no_subtitles")
            0 -> words("creport_no_lines")
            else -> plural("creport_lines_voted", dialogueLines, dialogueLines)
        }
        readLine()?.let { parts += it }
        return parts.joined(words("words_space"))
    }

    /** How the server read it, in a few words to paste: "Read 11 min back in 9 s, hardware (vaapi)." */
    fun readLine(): Words? {
        val ms = readMs ?: return null
        val back = readFromMs?.let { ((runtimeMs - it) / 60_000.0).let { m -> kotlin.math.round(m).toLong() } }
        val seconds = kotlin.math.round(ms / 1000.0).toLong()
        val how = hardware?.let { words("creport_hardware", it) } ?: words("creport_software")
        val read = if (back != null) words("creport_read_back", back, seconds) else words("creport_read", seconds)
        return framesDecoded?.let { words("creport_read_frames", read, plural("creport_frames", it, it), how) } ?: words("creport_read_how", read, how)
    }

    companion object {
        /** The Companion's feature for the report. */
        const val FEATURE = "creditsreport"

        /** While the server reads the title, ask again this often. */
        const val RECHECK_MS = 15_000L
    }
}
