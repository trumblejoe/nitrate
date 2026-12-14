package dev.nitrate.core.playback

import dev.nitrate.core.model.formatOneDecimal
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlin.math.roundToInt

/** One figure on the Mix panel: its value, large, and what it is. */
data class MixFigure(val value: Words, val label: Words)

/**
 * What the details page's Mix panel says about a [MixReport]: a few film-wide figures, a line on
 * what they mean, and the chart's ranges. Nothing here names, marks or times a scene, so the
 * panel spoils nothing; the chart is drawn unmarked (core `MixPoint`s by time only).
 */
object MixFacts {
    /** Dialogue this far under the title, or conversations swinging this much, is worth Fuller dialogue. */
    const val QUIET_DB = 6.0
    const val SWING_DB = 10.0

    /** A thin share past this is worth Fuller dialogue too. */
    const val THIN_SHARE = 0.15

    /** The loudness chart's range (LUFS) and the body chart's (dB). */
    const val LOUD_LO = -40.0
    const val LOUD_HI = -10.0
    const val BODY_LO = -12.0
    const val BODY_HI = 8.0

    fun figures(r: MixReport): List<MixFigure> = listOf(
        MixFigure(words("mix_lufs", signed(r.dialogueLufs)), words("mix_dialogue_level")),
        MixFigure(words("mix_db", formatOneDecimal(r.dialogueUnderDb)), words("mix_dialogue_under")),
        MixFigure(words("mix_db", formatOneDecimal(r.spreadDb)), words("mix_spread")),
        MixFigure(words("mix_percent", (r.othersLouder * 100).roundToInt()), words("mix_others_louder")),
    )

    /** Whether Fuller dialogue would help this title's conversations. */
    fun fullerHelps(r: MixReport): Boolean = r.dialogueUnderDb >= QUIET_DB || r.spreadDb >= SWING_DB || r.thinShare >= THIN_SHARE

    /** One line on what the figures mean. */
    fun summary(r: MixReport): Words = when {
        fullerHelps(r) -> words("mix_summary_fuller_helps")
        else -> words("mix_summary_even")
    }

    /** Where speech was found, for the panel's small print. */
    fun source(r: MixReport): Words = if (r.speechFromSubtitles) words("mix_from_subtitles") else words("mix_from_sound")

    /** A level as the panel writes it: one decimal, with a true minus sign. */
    fun signed(v: Double): String = formatOneDecimal(v).replace("-", "−")

    /** The chart's words for a moment, for screen readers: "1:04:30, dialogue −20.9 LUFS". */
    fun spoken(r: MixReport): Words = words("mix_chart_spoken", signed(r.dialogueLufs), formatOneDecimal(r.dialogueUnderDb), formatOneDecimal(r.spreadDb))
}
