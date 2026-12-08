package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/**
 * One thing wrong with how a file was made that can put sound and picture out of step, as the
 * Companion plugin's "Check file timing" found it: [kind] is "start-offset", "audio-gap",
 * "video-gap", "audio-backwards", "video-backwards", "variable-frame-rate" or "no-seek-index"
 * (an MKV players can't skip through).
 */
@Serializable
data class TimingIssue(val kind: String, val atMs: Long? = null, val amountMs: Long? = null, val text: String)

/** A title's file and what the server found wrong with its timing. */
data class FileTiming(val itemId: String, val issues: List<TimingIssue>)

object FileTimings {
    /** The Companion feature that checks files' timing. */
    const val FEATURE = "timing"

    /** A short label for an issue, for lists ("Sound starts 0.42 s late"). */
    fun label(issue: TimingIssue): Words {
        val amount = issue.amountMs?.let { kotlin.math.abs(it) / 1000.0 }?.let { dev.nitrate.core.model.formatOneDecimal(it) + " s" }
        return when (issue.kind) {
            "start-offset" -> when {
                amount == null -> words("timing_out_of_step")
                (issue.amountMs ?: 0) > 0 -> words("timing_starts_late", amount)
                else -> words("timing_starts_early", amount)
            }
            "audio-gap" -> amount?.let { words("timing_audio_gap_of", it) } ?: words("timing_audio_gap")
            "video-gap" -> amount?.let { words("timing_video_gap_of", it) } ?: words("timing_video_gap")
            "audio-backwards", "video-backwards" -> words("timing_faulty_timestamps")
            "variable-frame-rate" -> words("timing_variable_rate")
            "no-seek-index" -> words("timing_no_seeking")
            else -> Words.plain(issue.kind)
        }
    }

    /** The Library health heading an issue goes under. */
    fun check(issue: TimingIssue): HealthCheck = when (issue.kind) {
        "variable-frame-rate" -> HealthCheck.VARIABLE_RATE
        "no-seek-index" -> HealthCheck.NO_SEEKING
        else -> HealthCheck.TIMING
    }
}
