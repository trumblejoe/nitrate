package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/**
 * How fast a file sends its data, as the Companion measured it overnight
 * (`GET /Nitrate/Timing/{itemId}/Peaks`): its average and the highest rate over each window.
 */
@Serializable
data class BitratePeaks(val averageBps: Long, val peaks: List<Peak> = emptyList()) {
    /** The highest rate ([bps]) over any stretch of [seconds]. */
    @Serializable
    data class Peak(val seconds: Int, val bps: Long)
}

/** A file this device's network can't keep up with: the rate ([rateBps]) over [windowSeconds] (null: on average) against the [usableBps] it carries. */
data class NetworkShortfall(val rateBps: Long, val windowSeconds: Int?, val usableBps: Long) : LowerReason {
    /** "Peaks at 120 Mbps · network about 94", for the player's offer. */
    override val headline: Words get() {
        val rate = formatBitrate(rateBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        val usable = mbpsNumber(usableBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        return if (windowSeconds == null) words("netfit_averages", rate, usable) else words("netfit_peaks", rate, usable)
    }

    /** "Peaks above this network", where there's little room (the phone's prompt). */
    override val short: Words get() = if (windowSeconds == null) words("netfit_averages_short") else words("netfit_peaks_short")

    /** For the playback log. */
    fun describe(): String = "Network check: ${if (windowSeconds == null) "averages" else "peaks at"} ${rateBps / 1_000_000} Mbps, network about ${usableBps / 1_000_000} Mbps" +
        (windowSeconds?.let { " (over $it s, more than the read-ahead covers)" } ?: "")
}

/**
 * Whether this device's network carries a file played as it is, before it stalls: a box on a
 * 100 Mbps port or weak Wi-Fi plays a remux that averages 60 Mbps until a minute at 110 drains its
 * read-ahead. A stretch of [BitratePeaks.Peak.seconds] at its peak takes (peak − network) × seconds
 * more than the network brings; that has to fit in what the player holds ahead ([ReadAhead], and at
 * most [MAX_BUFFER_SECONDS] of the file). Only offers, never lowers by itself.
 */
object NetworkFit {
    /** Media3 holds at most this much of a file ahead, however much memory it may use. */
    const val MAX_BUFFER_SECONDS = 50

    /** Of a Wi-Fi link's rate, what a stream gets (the rest is the radio's own overhead and others). */
    const val WIFI_SHARE = 0.6

    /** Of a wired link's rate, what a stream gets. */
    const val WIRED_SHARE = 0.94

    /**
     * The shortfall of a file of [peaks] (else just its [averageBps], from the server) on a network
     * carrying [usableBps], with [readAheadBytes] held ahead; null when it keeps up or nothing is known.
     */
    fun shortfall(peaks: BitratePeaks?, averageBps: Long?, usableBps: Long?, readAheadBytes: Long): NetworkShortfall? {
        val usable = usableBps?.takeIf { it > 0 } ?: return null
        val average = peaks?.averageBps ?: averageBps ?: return null
        if (average > usable) return NetworkShortfall(average, null, usable)
        val buffer = minOf(readAheadBytes, average / 8 * MAX_BUFFER_SECONDS)
        return peaks?.peaks.orEmpty()
            .filter { (it.bps - usable) / 8 * it.seconds > buffer }
            .maxByOrNull { it.bps }
            ?.let { NetworkShortfall(it.bps, it.seconds, usable) }
    }

    /** The highest rate known for a file: its top peak, else its average. */
    fun top(peaks: BitratePeaks?, averageBps: Long?): Long? = peaks?.peaks?.maxOfOrNull { it.bps } ?: peaks?.averageBps ?: averageBps

    /**
     * What "Lower the quality" offers for a network carrying [usableBps]: Auto's share of it, and
     * under the file's own average ([averageBps]) so the server really converts it to an even rate
     * (a limit above the average would have it sent as it is again, peaks and all).
     */
    fun lowerTo(usableBps: Long, averageBps: Long?): Int {
        val share = TravelQuality.autoLimit(usableBps)
        val under = averageBps?.let { (it * 0.9).toLong() }?.coerceIn(TravelQuality.MIN.toLong(), Int.MAX_VALUE.toLong())?.toInt() ?: share
        return minOf(share, under)
    }

    /** What a link of [linkMbps] carries for a stream: Wi-Fi's share, or a wired one's. */
    fun usable(linkMbps: Int, wired: Boolean): Long = (linkMbps * 1_000_000L * if (wired) WIRED_SHARE else WIFI_SHARE).roundToLong()
}
