package dev.nitrate.core.playback

import dev.nitrate.core.words.joined
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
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
        val wrong = mutableListOf<Words>()
        for ((slot, speaker) in ORDER_51.withIndex()) {
            val row = levels[slot]
            val loudest = row.indices.maxBy { row[it] }
            val own = row[slot]
            val others = row.filterIndexed { i, _ -> i != slot }.max()
            when {
                row[loudest] < SILENT_DB -> wrong += words("placement_silent", speaker.label)
                loudest != slot -> wrong += words("placement_from", speaker.label, ORDER_51.getOrNull(loudest)?.label ?: words("placement_channel", loudest + 1))
                own - others < MARGIN_DB -> wrong += words("placement_also_in", speaker.label, ORDER_51[row.indices.filter { it != slot }.maxBy { row[it] }].label)
            }
        }
        return Placement(wrong.isEmpty(), wrong)
    }

    /** The judgement in a line. */
    fun words(p: Placement?, channels: Int?, inSentence: Boolean = false): Words = when {
        p == null && channels != null && channels < 6 -> if (inSentence) words("placement_mixed_down_lower", channels) else words("placement_mixed_down", channels)
        p == null -> if (inSentence) words("placement_not_checked_lower") else words("placement_not_checked")
        p.placed -> if (inSentence) words("placement_placed_lower") else words("placement_placed")
        else -> p.misplaced.joined(words("words_semicolon")).let { if (inSentence) words("placement_wrong_lower", it) else words("placement_wrong", it) }
    }
}

/** A 5.1 walk's result: [misplaced] in words ("Center from Front left"). */
@Serializable
data class Placement(val placed: Boolean, val misplaced: List<Words> = emptyList())
