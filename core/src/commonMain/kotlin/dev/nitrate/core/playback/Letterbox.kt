package dev.nitrate.core.playback

/**
 * Black bars inside a video's own frame ([top] and [bottom] as shares of the frame's height): a scope
 * film encoded 16:9 with the bars part of the picture, which the player can't tell from its size.
 */
data class Letterbox(val top: Float, val bottom: Float)

/**
 * Finds the black bars a video carries inside its frame from small copies of frames taken now and
 * then ([add]: each row's brightest pixel, 0–255, top to bottom). A row is bar only while it has been
 * dark in every frame with something to see; dark frames (a night scene, a fade) count for nothing,
 * so a bar only shrinks as the film goes on, never grows. Nothing is reported until [MIN_FRAMES]
 * frames agree on bars at least [MIN_SHARE] of the height at both top and bottom, about the same size.
 */
class LetterboxFinder(private val rows: Int) {
    private val dark = BooleanArray(rows) { true }
    /** Frames added that had something to see. */
    var frames = 0
        private set

    /** Adds one frame's rows (their brightest pixel each); one with too little to see is skipped. */
    fun add(brightest: IntArray) {
        if (brightest.size != rows) return
        // Mostly dark: tells nothing about where the picture ends.
        if (brightest.count { it > DARK } < rows / 3) return
        frames++
        for (i in 0 until rows) if (brightest[i] > DARK) dark[i] = false
    }

    /** The bars found so far, or null (none, not sure yet, or not a letterbox's even pair). */
    val letterbox: Letterbox?
        get() {
            if (frames < MIN_FRAMES) return null
            val top = dark.indexOfFirst { !it }.takeIf { it >= 0 } ?: return null
            val bottom = rows - 1 - dark.indexOfLast { !it }
            val least = (rows * MIN_SHARE).toInt()
            if (top < least || bottom < least) return null
            if (kotlin.math.abs(top - bottom) > maxOf(2, (rows * UNEVEN_SHARE).toInt())) return null
            // The row where picture meets bar is blended in a small copy: counted as picture.
            return Letterbox(top.toFloat() / rows, bottom.toFloat() / rows)
        }

    /**
     * Once [MIN_FRAMES] frames had something to see: the bars found, or 0 and 0 for none (a full
     * picture, or not an even pair); null before that.
     */
    val sure: Letterbox?
        get() = if (frames < MIN_FRAMES) null else letterbox ?: Letterbox(0f, 0f)

    companion object {
        /** Brightest a bar's row may be (compression noise in black). */
        const val DARK = 40
        const val MIN_FRAMES = 4
        /** The least bar worth placing subtitles in, as a share of the frame's height. */
        const val MIN_SHARE = 0.04f
        /** How much the two bars may differ, as a share of the frame's height. */
        const val UNEVEN_SHARE = 0.03f
    }
}
