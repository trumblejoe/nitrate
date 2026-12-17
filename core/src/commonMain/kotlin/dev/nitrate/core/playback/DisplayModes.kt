package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** Whether the TV's refresh rate follows the video's frame rate. */
@Serializable
enum class FrameRateMatch(val label: Words, val detail: Words, val shortLabel: Words) {
    OFF(words("dmode_off"), words("dmode_tv_stays_usual_refresh"), words("dmode_off")),
    SEAMLESS(words("dmode_only_when_seamless"), words("dmode_switches_only_where_tv"), words("dmode_when_seamless")),
    ALWAYS(words("dmode_always"), words("dmode_switches_tv_match_each"), words("dmode_always")),
}

/**
 * How long the TV stays at a film's rate after the player closes, while Nitrate is in use
 * ([keepMs]; null: until Nitrate is left or another video needs a different rate). Never still
 * keeps it a few seconds, so the next episode or an extra doesn't switch twice.
 */
@kotlinx.serialization.Serializable
enum class RefreshHold(val label: Words, val detail: Words, val keepMs: Long?) {
    ALWAYS(words("dmode_always"), words("dmode_stays_film_s_rate"), null),
    FIFTEEN_MINUTES(words("dmode_minutes"), words("dmode_stays_film_s_rate_2"), 15 * 60_000L),
    NEVER(words("dmode_never"), words("dmode_goes_back_tv_s"), 15_000L),
}

/** One display mode a TV offers. */
data class DisplayMode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

/** Picking the display mode that shows a video without judder. */
object DisplayModes {
    /**
     * The mode at [current]'s resolution whose refresh rate is a whole multiple of [fps], the
     * smallest multiple first (23.976 Hz before 47.952 before 119.88), or null when the current mode
     * already fits or none does better. Exact multiples come first (23.976 is shown at 23.976 Hz);
     * when the TV has none, a near one (within [NEAR]: 24.000 Hz for 23.976 fps, one repeated frame
     * every 42 s) still beats a rate that doesn't fit at all (59.94 Hz: 3:2 judder all the time),
     * but never replaces a current mode that's already near.
     */
    fun best(modes: List<DisplayMode>, current: DisplayMode, fps: Float): DisplayMode? {
        if (fps <= 0f) return null
        if (fits(current.refreshRate, fps) != null) return null
        val sameSize = modes.filter { it.width == current.width && it.height == current.height }
        fun pick(test: (Float, Float) -> Int?) = sameSize
            .mapNotNull { mode -> test(mode.refreshRate, fps)?.let { multiple -> mode to multiple } }
            .minWithOrNull(compareBy<Pair<DisplayMode, Int>> { it.second }.thenBy { abs(it.first.refreshRate - it.second * fps) })
            ?.first
        pick(::fits)?.let { return it }
        if (nearFits(current.refreshRate, fps) != null) return null
        return pick(::nearFits)
    }

    /**
     * Whether the device offers no other refresh rate at [current]'s resolution than the one it's at:
     * nothing to switch to whatever the video, which is the device's own setting (Fire TV with a
     * fixed Video Resolution, a box without automatic frame rate), not the video's.
     */
    fun onlyRate(modes: List<DisplayMode>, current: DisplayMode): Boolean =
        modes.filter { it.width == current.width && it.height == current.height }.all { abs(it.refreshRate - current.refreshRate) < 0.01f }

    /** How far off a near match may be: 0.2% (24.000 against 23.976 is 0.1%; 25 against 24 is 4%). */
    const val NEAR = 0.002f

    /** What showing [fps] at [refreshRate] looks like, for explaining it. */
    fun cadence(fps: Float, refreshRate: Float): Cadence = when {
        fps <= 0f || refreshRate <= 0f -> Cadence.UNKNOWN
        fits(refreshRate, fps) != null -> Cadence.EXACT
        nearFits(refreshRate, fps) != null -> Cadence.NEAR
        else -> Cadence.JUDDER
    }

    enum class Cadence { EXACT, NEAR, JUDDER, UNKNOWN }

    /** The whole multiple of [fps] that [refreshRate] nearly is (within [NEAR]), or null. */
    private fun nearFits(refreshRate: Float, fps: Float): Int? {
        val multiple = kotlin.math.round(refreshRate / fps).toInt()
        if (multiple < 1) return null
        return multiple.takeIf { abs(refreshRate - multiple * fps) / (multiple * fps) < NEAR }
    }

    /** The whole multiple of [fps] that [refreshRate] is (within a hair), or null. */
    private fun fits(refreshRate: Float, fps: Float): Int? {
        val multiple = kotlin.math.round(refreshRate / fps).toInt()
        if (multiple < 1) return null
        // 23.976 × 1 against 24.000 is off by 0.024 Hz: a judder every 42 s, so not a fit.
        return multiple.takeIf { abs(refreshRate - multiple * fps) < 0.01f * multiple }
    }
}
