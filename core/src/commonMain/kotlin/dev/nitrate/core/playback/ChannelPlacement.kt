package dev.nitrate.core.playback

import kotlinx.serialization.Serializable

/**
 * Whether a 5.1 clip's speakers came out of their own channels: the playback test's 5.1 walks
 * (`opus_51.mka`, `aac_51.m4a`) sound one channel at a time for [SLOT_MS] each, in the order Android
 * hands channels to the sound output ([ORDER_51]), and the test listens to the decoded sound before
 * it leaves the device (a tap in the player's sound path), measuring each channel's level in each
 * slot. A slot whose loudest channel isn't its own is a speaker in the wrong place: the decoder's
 * fault, before the TV or receiver. What those do afterwards only a listener can tell (the
 * Audio channel test, or the phone's speaker walk for a missing speaker).
 */
object ChannelPlacement {
    /** Each speaker's turn (ms): must match tools/generate-test-clips.sh. */
    const val SLOT_MS = 500L

    /** Android's 5.1 channel order (front left, front right, centre, subwoofer, then the two surrounds). */
    val ORDER_51 = listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE, Speaker.SL, Speaker.SR)

    /** How much louder a slot's own channel must be than any other (dB) to count as placed. */
    const val MARGIN_DB = 12.0

    /** Below this (dB, full scale) a slot's loudest channel counts as silence. */
    const val SILENT_DB = -60.0

    /**
     * [levels]: for each slot, each channel's level (dB, full scale). Null when the decoder's
     * channels can't be told apart (fewer than six: mixed down to stereo before the tap).
     */
    fun judge(levels: List<List<Double>>): Placement? {
        if (levels.size < ORDER_51.size || levels.any { it.size < ORDER_51.size }) return null
        val wrong = mutableListOf<String>()
        for ((slot, speaker) in ORDER_51.withIndex()) {
            val row = levels[slot]
            val loudest = row.indices.maxBy { row[it] }
            val own = row[slot]
            val others = row.filterIndexed { i, _ -> i != slot }.max()
            when {
                row[loudest] < SILENT_DB -> wrong += "${speaker.label}: silent"
                loudest != slot -> wrong += "${speaker.label} from ${ORDER_51.getOrNull(loudest)?.label ?: "channel ${loudest + 1}"}"
                own - others < MARGIN_DB -> wrong += "${speaker.label}: also in ${ORDER_51[row.indices.filter { it != slot }.maxBy { row[it] }].label}"
            }
        }
        return Placement(wrong.isEmpty(), wrong)
    }

    /** The judgement in a line. */
    fun words(p: Placement?, channels: Int?): String = when {
        p == null && channels != null && channels < 6 -> "Mixed down to $channels channels before leaving the device, so placement could not be checked"
        p == null -> "Placement not checked"
        p.placed -> "Every speaker on its own channel"
        else -> "Speakers in the wrong place: " + p.misplaced.joinToString("; ")
    }
}

/** A 5.1 walk's result: [misplaced] in words ("Center from Front left"). */
@Serializable
data class Placement(val placed: Boolean, val misplaced: List<String> = emptyList())
