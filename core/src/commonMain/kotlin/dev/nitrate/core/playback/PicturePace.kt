package dev.nitrate.core.playback

/**
 * How well Nitrate's decoder kept up with a title, counted as it played: the player's count of
 * dropped pictures says nothing when every picture comes late and is shown all the same.
 */
data class PicturePace(
    /** Pictures drawn, and those of them more than 30 ms late. */
    val shown: Int,
    val late: Int,
    /** The furthest any picture was behind the sound. */
    val worstLateMs: Long,
    /** The decoding thread's time for each picture, on average and at worst, and drawing's. */
    val decodeMs: Double,
    val worstDecodeMs: Long,
    val drawMs: Double,
    /** The longest one picture took to draw: long means the screen had no room for it. */
    val worstDrawMs: Long,
    /** Pictures left out because the screen had no refresh for them. */
    val leftOut: Int,
    val decoded: Int,
    /** Pictures coded as interlaced, whatever the file says it is. */
    val interlaced: Int,
    /** The file stores when pictures are decoded, not shown: put in display order here. */
    val reordered: Boolean = false,
) {
    /**
     * "4100 pictures shown, 3900 of them late (up to 12.4 s behind the sound); decoding took 95 ms a
     * picture (at worst 310 ms) and drawing 6 ms (at worst 40 ms), with 41.7 ms for each". English on purpose: the report.
     */
    fun line(fps: Float?): String = listOfNotNull(
        "$shown pictures shown, " + if (late == 0) "none late" else "$late of them late (up to ${tenth(worstLateMs / 1000.0)} s behind the sound)",
        "decoding took ${tenth(decodeMs)} ms a picture (at worst $worstDecodeMs ms) and drawing ${tenth(drawMs)} ms (at worst $worstDrawMs ms)" +
            (fps?.takeIf { it > 0 }?.let { ", with ${tenth(1000.0 / it)} ms for each" } ?: ""),
        "$leftOut left out, as the screen had no refresh for them".takeIf { leftOut > 0 },
        "$interlaced of $decoded pictures are coded as interlaced".takeIf { interlaced > 0 },
        "the file stores decoding times, put in display order here".takeIf { reordered },
    ).joinToString("; ")

    companion object {
        /** Pictures a steady stretch may be short by before any count as missed: where its two looks fell. */
        const val SLACK = 3

        /** Pictures that weren't on screen in time in [ms] of steady play at [fps]: not shown at all, or [late] among those [shown]. */
        fun missed(fps: Float?, ms: Long, shown: Int, late: Int): Int {
            if (fps == null || fps <= 0f) return 0
            val short = (fps * ms / 1000f).toInt() - (shown - late)
            return if (short > SLACK) short else 0
        }

        private fun tenth(v: Double): String {
            val t = kotlin.math.round(v * 10).toLong()
            return "${t / 10}.${t % 10}"
        }
    }
}
