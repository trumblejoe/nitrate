package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.formatOneDecimal
import kotlinx.serialization.Serializable

/**
 * How real plays went on this device over the last [WINDOW_MS] (Netflix-style quality of
 * experience, from what the player measures anyway): how long they took to start, how often and
 * how long they stopped to buffer, and how often the server converted them. Kept per device
 * ([PlaybackSettings.playQuality]); its lines go in the device summary for the household's admin
 * ([DeviceSummary.quality]). Titles never: counts only.
 */
@Serializable
data class PlayQuality(
    /** When this count began (ms); a count older than [WINDOW_MS] starts afresh. */
    val sinceMs: Long = 0,
    val plays: Int = 0,
    /** Plays whose start was timed, and their start times added up (ms). */
    val timedStarts: Int = 0,
    val startMs: Long = 0,
    /** The slowest start (ms). */
    val slowestStartMs: Long = 0,
    /** Time watched (ms), stops to buffer after the start, and time spent in them (ms). */
    val watchedMs: Long = 0,
    val stalls: Int = 0,
    val stalledMs: Long = 0,
    /** Plays whose picture the server converted, whose sound only, and repackaged only. */
    val pictureConverted: Int = 0,
    val soundConverted: Int = 0,
    val repackaged: Int = 0,
    /** Plays by who decoded the picture ([DecoderTier] names), and how many of them stuttered (frames dropped, `PlayTrouble.jerky`). */
    val decoders: Map<String, Int> = emptyMap(),
    val stuttered: Int = 0,
) {
    val averageStartMs: Long? get() = if (timedStarts == 0) null else startMs / timedStarts

    /** The share of watching spent buffering, in percent. */
    val stalledPercent: Double get() = if (watchedMs <= 0) 0.0 else stalledMs * 100.0 / (watchedMs + stalledMs)

    companion object {
        const val WINDOW_MS = 30L * 24 * 60 * 60 * 1000

        /** Plays shorter than this count for nothing (a peek, a wrong title). */
        const val MIN_PLAY_MS = 60_000L

        /** An average start slower than this, or more than this share of time buffering, is worth the admin's look. */
        const val SLOW_START_MS = 5_000L
        const val STALLED_PERCENT = 1.0

        /** [q] with one play added: [startMs] null when the start wasn't timed. */
        fun record(
            q: PlayQuality, nowMs: Long, startMs: Long?, watchedMs: Long, stalls: Int, stalledMs: Long,
            delivery: PlaybackQuality, decoder: DecoderTier? = null, stuttered: Boolean = false,
        ): PlayQuality {
            if (watchedMs < MIN_PLAY_MS) return q
            val base = if (q.plays == 0 || nowMs - q.sinceMs > WINDOW_MS) PlayQuality(sinceMs = nowMs) else q
            val start = startMs?.takeIf { it in 0..120_000 }
            return base.copy(
                plays = base.plays + 1,
                timedStarts = base.timedStarts + if (start != null) 1 else 0,
                startMs = base.startMs + (start ?: 0),
                slowestStartMs = maxOf(base.slowestStartMs, start ?: 0),
                watchedMs = base.watchedMs + watchedMs,
                stalls = base.stalls + stalls,
                stalledMs = base.stalledMs + stalledMs,
                pictureConverted = base.pictureConverted + if (delivery == PlaybackQuality.PICTURE_CONVERTED) 1 else 0,
                soundConverted = base.soundConverted + if (delivery == PlaybackQuality.SOUND_CONVERTED) 1 else 0,
                repackaged = base.repackaged + if (delivery == PlaybackQuality.REPACKAGED) 1 else 0,
                decoders = decoder?.takeIf { it != DecoderTier.NONE }?.let { d -> base.decoders + (d.name to (base.decoders[d.name] ?: 0) + 1) } ?: base.decoders,
                stuttered = base.stuttered + if (stuttered) 1 else 0,
            )
        }

        /** The summary's lines: "Plays" "14 in 30 days", "Start" "2.1 s on average · slowest 6.0 s", "Buffering" …, "Converted" …. */
        fun lines(q: PlayQuality?, nowMs: Long): List<SummaryLine> {
            if (q == null || q.plays == 0 || nowMs - q.sinceMs > WINDOW_MS) return emptyList()
            val days = ((nowMs - q.sinceMs) / (24 * 60 * 60 * 1000)).coerceAtLeast(1)
            return listOfNotNull(
                SummaryLine(words("quality_plays"), listOf(plural("quality_plays_in_days", days.toInt(), q.plays, days), words("quality_hours_watched", q.watchedMs / 3_600_000)).joined()),
                q.averageStartMs?.let { SummaryLine(words("quality_start"), words("quality_start_average", seconds(it), seconds(q.slowestStartMs))) },
                SummaryLine(words("quality_buffering"), if (q.stalls == 0) words("quality_none") else listOf(plural("quality_times", q.stalls, q.stalls), words("quality_percent_of_watching", formatOneDecimal(q.stalledPercent))).joined()),
                SummaryLine(words("quality_converted"), words("quality_converted_of", q.pictureConverted, q.soundConverted, q.repackaged, q.plays)),
                q.decoders.takeIf { it.isNotEmpty() }?.let { d ->
                    val decoded = d.values.sum()
                    SummaryLine(words("quality_picture_decoded"), (DecoderTier.entries.mapNotNull { t -> d[t.name]?.let { n -> words("quality_decoded_by", n, t.plainLower) } } +
                        words("quality_stuttered_in", q.stuttered, decoded)).joined())
                },
            )
        }

        /** What stands out for the admin: slow starts, a lot of buffering. */
        fun problems(q: PlayQuality?, nowMs: Long): List<Words> = buildList {
            if (q == null || q.plays == 0 || nowMs - q.sinceMs > WINDOW_MS) return@buildList
            q.averageStartMs?.let { avg ->
                if (avg > SLOW_START_MS) add(words("quality_problem_slow_start", formatOneDecimal(avg / 1000.0)))
            }
            if (q.stalls > 0 && q.stalledPercent > STALLED_PERCENT) add(words("quality_problem_buffering", formatOneDecimal(q.stalledPercent)))
            val decoded = q.decoders.values.sum()
            if (decoded > 0 && q.stuttered * 5 > decoded && q.stuttered >= 2) add(words("quality_problem_stuttered", q.stuttered, decoded))
        }

        private fun seconds(ms: Long) = words("quality_seconds", formatOneDecimal(ms / 1000.0))
    }
}
