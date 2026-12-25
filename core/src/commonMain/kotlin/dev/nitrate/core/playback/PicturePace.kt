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
    val decoded: Int,
    /** Pictures coded as interlaced, whatever the file says it is. */
    val interlaced: Int,
    /** The file stores when pictures are decoded, not shown: put in display order here. */
    val reordered: Boolean = false,
    /** What the screen itself says of them; null when it can't. */
    val screen: OnScreen? = null,
    /** How the title started; null when it hasn't yet. */
    val start: Start? = null,
) {
    /**
     * "4100 pictures shown, 3900 of them late (up to 12.4 s behind the sound); decoding took 95 ms a
     * picture (at worst 310 ms) and drawing 6 ms (at worst 40 ms), with 41.7 ms for each". English on purpose: the report.
     */
    fun line(fps: Float?): String = listOfNotNull(
        "$shown pictures shown, " + if (late == 0) "none late" else "$late of them late (up to ${tenth(worstLateMs / 1000.0)} s behind the sound)",
        "decoding took ${tenth(decodeMs)} ms a picture (at worst $worstDecodeMs ms) and drawing ${tenth(drawMs)} ms (at worst $worstDrawMs ms)" +
            (fps?.takeIf { it > 0 }?.let { ", with ${tenth(1000.0 / it)} ms for each" } ?: ""),
        screen?.let {
            "on the screen, ${it.seen} of them followed: ${it.never} never appeared, ${it.uneven} came unevenly, " +
                "on average ${tenth(kotlin.math.abs(it.behindMs))} ms ${if (it.behindMs < 0) "before" else "after"} their moment (at worst ${it.worstBehindMs} ms after), " +
                "${tenth(it.waitedMs)} ms after they were handed over"
        } ?: "the screen doesn't say when they appeared",
        start?.let { "the first picture was drawn after ${it.firstMs} ms, and playback waited ${it.waitedMs} ms more, for ${it.pictures} decoded ahead" },
        "$interlaced of $decoded pictures are coded as interlaced".takeIf { interlaced > 0 },
        "the file stores decoding times, put in display order here".takeIf { reordered },
    ).joinToString("; ")

    /** From opening the decoder to its first picture, and the wait after that for [pictures] decoded ahead. */
    data class Start(val firstMs: Long, val waitedMs: Long, val pictures: Int)

    /** When pictures appeared, as Android reports it: handed over in time isn't yet seen in time. */
    data class OnScreen(
        val seen: Int,
        val never: Int,
        /** Those a refresh or so too soon or too late after the one before. */
        val uneven: Int,
        /** How long after their moment by the sound's clock. */
        val behindMs: Double,
        val worstBehindMs: Long,
        /** Between handing them over and their appearing: under about two refreshes risks coming too late. */
        val waitedMs: Double,
    )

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
