package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/** One channel now: its level ([rmsDb], the bar) and its highest peak of late ([peakDb], the mark), in dB of full scale. */
data class ChannelLevel(val rmsDb: Double, val peakDb: Double)

/**
 * The player's Info → Channel levels: what each speaker's channel carries as it is heard, after
 * Nitrate's own processing. Only decoded sound can be measured; sound sent untouched is still
 * packed as it leaves the device, so the meters say so instead of standing empty.
 */
object ChannelMeters {
    /** The left end of a meter; anything quieter shows as nothing. */
    const val FLOOR_DB = -60.0

    /** How long a peak's mark stays (ms). */
    const val PEAK_HOLD_MS = 1_500L

    /** How often the meters are read (ms). */
    const val EVERY_MS = 50L

    /** How fast a bar falls once its channel goes quiet (dB per second); it rises at once. */
    const val FALL_DB_PER_S = 40.0

    /** Where [db] falls along a meter: 0 at [FLOOR_DB] and below, 1 at full scale. */
    fun fraction(db: Double): Float = ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()

    /** The speakers of [channels] in the order Android hands them to the output; empty where the order has no fixed names. */
    fun speakers(channels: Int): List<Speaker> = when (channels) {
        2 -> listOf(Speaker.FL, Speaker.FR)
        3 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC)
        4 -> listOf(Speaker.FL, Speaker.FR, Speaker.SL, Speaker.SR)
        5 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.SL, Speaker.SR)
        6 -> ChannelPlacement.ORDER_51
        8 -> listOf(Speaker.FL, Speaker.FR, Speaker.FC, Speaker.LFE, Speaker.BL, Speaker.BR, Speaker.SL, Speaker.SR)
        else -> emptyList()
    }

    /** Channel [index]'s name among [channels]. */
    fun name(index: Int, channels: Int): Words = when {
        channels == 1 -> words("meters_mono")
        else -> speakers(channels).getOrNull(index)?.label ?: words("meters_channel", index + 1)
    }

    /** The bar's next level: up at once, down no faster than [FALL_DB_PER_S]. */
    fun fall(shown: Double, now: Double, elapsedMs: Long): Double =
        maxOf(now, shown - FALL_DB_PER_S * elapsedMs / 1000).coerceAtLeast(FLOOR_DB)

    /** The peak in words: "−18 dB", or "Silent". */
    fun peakWords(db: Double): Words {
        if (db <= FLOOR_DB) return words("meters_silent")
        val below = kotlin.math.round(-db).toInt().coerceAtLeast(0)
        return words("meters_db", if (below == 0) "0" else "−$below")
    }
}
