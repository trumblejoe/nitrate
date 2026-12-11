package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** How subtitles are drawn, per device. Colours are ARGB. */
@Serializable
data class SubtitleStyle(
    /** 1.0 is the player's default size. */
    val scale: Float = 1f,
    val textColor: Long = 0xFFFFFFFF,
    val background: SubtitleBackground = SubtitleBackground.NONE,
    val edge: SubtitleEdge = SubtitleEdge.OUTLINE,
    /** Distance from the bottom, as a fraction of the picture height. */
    val bottomMargin: Float = 0.08f,
    /** How styled (ASS/SSA) subtitles look; other subtitles always use this style. */
    val styled: StyledSubtitles = StyledSubtitles.FILE,
    /** The subtitle look on this device, for shows without their own ([LanguageChoice.subtitleLook]). */
    val look: SubtitleLook = SubtitleLook.SMART,
    /** Sound descriptions in the smart looks. */
    val sounds: SoundDescriptions = SoundDescriptions.AUTO,
    /** Speaker names in the smart looks. */
    val speakers: SpeakerNames = SpeakerNames.SHOW,
    /** The typeface: chosen by each show's genres ([SubtitleFont.AUTO]), or one for every show. */
    val font: SubtitleFont = SubtitleFont.AUTO,
    /**
     * Subtitles in the black bars: on a picture narrower in height than the screen (a scope film on
     * a 16:9 screen), lines without a place of their own sit in the bar just below (or above) the
     * picture instead of on it; signs placed on the picture stay there. Off keeps every subtitle
     * inside the picture, for screens that mask or crop the bars (constant-image-height projection).
     */
    val inBars: Boolean = true,
) {
    /**
     * How far beyond the picture, as a share of its height, subtitles may reach into a bar: the
     * bottom margin and two lines at this size, so they sit just below the picture rather than at the
     * bottom of a tall screen (a phone held upright).
     */
    val barRoom: Float get() = bottomMargin + twoLinesShare

    /** Two lines at this size with their spacing, as a share of the picture's height. */
    val twoLinesShare: Float get() = 2 * LINE_SHARE * scale

    /** One line at this size with its spacing, as a share of the picture's height. */
    val lineShare: Float get() = LINE_SHARE * scale

    companion object {
        /** One line's height at scale 1 with its spacing, as a share of the picture's height. */
        private const val LINE_SHARE = 0.08f

        val COLORS = listOf(0xFFFFFFFF to words("subs_colour_white"), 0xFFFFE680 to words("subs_colour_yellow"), 0xFF9EE7FF to words("subs_colour_cyan"), 0xFFB7F5B0 to words("subs_colour_green"))
        val SCALES = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}

/** How ASS/SSA subtitles, which carry their own look, are shown. */
@Serializable
enum class StyledSubtitles(val label: Words, val detail: Words) {
    FILE(words("subs_styled_file"), words("subs_styled_file_detail")),
    SIMPLE(words("subs_styled_simple"), words("subs_styled_simple_detail")),
    EXACT(words("subs_styled_exact"), words("subs_styled_exact_detail")),
    MINE(words("subs_styled_mine"), words("subs_styled_mine_detail")),
}

/**
 * Where subtitles sit around a picture: [above] and [below] are how far their layer reaches into the
 * black bars beyond it, [margin] is how far the lowest of two or more lines sits above the layer's
 * bottom, and [oneLine] how far a line on its own does (just above the middle of a short bar). All in the units
 * the picture was measured in.
 */
data class SubtitleBars(val above: Int, val below: Int, val margin: Int, val oneLine: Int = margin)

/**
 * Where subtitles sit around a picture [pictureHeight] tall whose top is [pictureTop] down a view
 * [viewHeight] tall: into the black bars, at most [SubtitleStyle.barRoom] of the picture's height each
 * way. Nothing when [SubtitleStyle.inBars] is off or the picture doesn't sit inside the view (zoomed to
 * fill). In a bar too short for the margin and two lines (a scope film on a 16:9 screen), the margin
 * shrinks so two lines fit in the bar, never below [MIN_BAR_MARGIN] of the view, and a single line
 * sits just above the bar's middle ([ONE_LINE_BENEATH]); elsewhere both are the user's [SubtitleStyle.bottomMargin] of the picture's height.
 */
fun SubtitleStyle.barsAround(viewHeight: Int, pictureTop: Int, pictureHeight: Int): SubtitleBars {
    val margin = (bottomMargin * pictureHeight).roundToInt()
    if (!inBars || pictureHeight <= 0 || pictureTop < 0 || pictureTop + pictureHeight > viewHeight) return SubtitleBars(0, 0, margin)
    val room = (pictureHeight * barRoom).roundToInt()
    val above = minOf(pictureTop, room)
    val below = minOf(viewHeight - pictureTop - pictureHeight, room)
    if (below <= 0) return SubtitleBars(above, 0, margin)
    val lowest = (viewHeight * MIN_BAR_MARGIN).roundToInt()
    val twoLines = (pictureHeight * twoLinesShare).roundToInt()
    val forTwo = (below - twoLines).coerceIn(minOf(lowest, margin), margin)
    // A line on its own sits a little above the bar's middle (where the eye takes the middle to be),
    // not as low as the second of two.
    val free = below - (pictureHeight * lineShare).roundToInt()
    val forOne = (free * ONE_LINE_BENEATH).roundToInt().coerceIn(forTwo, margin)
    return SubtitleBars(above, below, forTwo, forOne)
}

/**
 * Where subtitles sit for a player that draws them over the video's whole frame (mpv), when the
 * frame carries black bars of its own ([Letterbox]): [bottom] for the lowest of two or more lines,
 * [oneLine] for a line on its own, and [top] for a line placed at the top, each measured from that
 * edge of the frame as a share of its height.
 */
data class FrameMargins(val bottom: Float, val oneLine: Float, val top: Float)

/**
 * The [FrameMargins] that put subtitles in the bars inside a frame ([letterbox]), as [barsAround]
 * places them around a picture; null with the setting off, no bars, or none known.
 */
fun SubtitleStyle.marginsInFrame(letterbox: Letterbox?): FrameMargins? {
    if (!inBars || letterbox == null || (letterbox.top <= 0f && letterbox.bottom <= 0f)) return null
    val h = FRAME_UNITS
    val top = (letterbox.top * h).roundToInt()
    val picture = h - top - (letterbox.bottom * h).roundToInt()
    if (picture <= 0) return null
    val bars = barsAround(h, top, picture)
    if (bars.below <= 0 && bars.above <= 0) return null
    val line = picture * lineShare
    // A top line in the middle of the bar above, as a line on its own below.
    val fromTop = if (bars.above > 0) ((bars.above - line) / 2f).coerceAtLeast(bars.margin.toFloat()) else bars.margin.toFloat()
    return FrameMargins(bars.margin.toFloat() / h, bars.oneLine.toFloat() / h, fromTop / h)
}

private const val FRAME_UNITS = 10_000

/** The least margin under subtitles in a black bar, as a share of the view's height. */
const val MIN_BAR_MARGIN = 0.02f

/** How much of a short bar's free room a line on its own leaves beneath it (the rest above it). */
const val ONE_LINE_BENEATH = 0.78f

/** This style as the player applies it in [look]: My style only shows styled (ASS) files in it too. */
fun SubtitleStyle.forLook(look: SubtitleLook): SubtitleStyle = if (look == SubtitleLook.MINE) copy(styled = StyledSubtitles.MINE) else this

/** Whether a subtitle codec is plain text that smart styling draws (SRT, WebVTT, MP4 text). */
fun isPlainTextSubtitle(codec: String?): Boolean = codec?.lowercase() in setOf("subrip", "srt", "webvtt", "vtt", "mov_text", "tx3g", "text")

/** Whether a subtitle codec carries its own styling (ASS/SSA). */
fun isStyledSubtitle(codec: String?): Boolean = codec?.lowercase() in setOf("ass", "ssa")

@Serializable
enum class SubtitleBackground(val label: Words) { NONE(words("subs_bg_none")), SHADED(words("subs_bg_shaded")), SOLID(words("subs_bg_solid")) }

@Serializable
enum class SubtitleEdge(val label: Words) { NONE(words("subs_edge_none")), OUTLINE(words("subs_edge_outline")), SHADOW(words("subs_edge_shadow")) }

/** A subtitle the server can download from a provider (OpenSubtitles...). */
data class RemoteSubtitle(
    val id: String,
    val name: String,
    val language: String?,
    val provider: String?,
    val format: String?,
    val downloads: Int?,
    val rating: Float?,
    val hashMatch: Boolean,
    val forced: Boolean,
    val hearingImpaired: Boolean,
    val machineTranslated: Boolean,
)

/** Moves every timestamp in an SRT or WebVTT file by [offsetMs] (negative shows them earlier). */
object SubtitleShift {
    private val srtTime = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun shift(text: String, offsetMs: Long): String {
        if (offsetMs == 0L) return text
        val vtt = text.trimStart().startsWith("WEBVTT")
        return text.lines().joinToString("\n") { line ->
            if ("-->" !in line) return@joinToString line
            srtTime.replace(line) { m ->
                val (h, mi, s, ms) = m.destructured
                val total = (h.toLong() * 3_600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + ms.toLong() + offsetMs).coerceAtLeast(0)
                format(total, if (vtt) '.' else ',')
            }
        }
    }

    private fun format(ms: Long, sep: Char): String {
        fun two(v: Long) = v.toString().padStart(2, '0')
        return "${two(ms / 3_600_000)}:${two(ms / 60_000 % 60)}:${two(ms / 1000 % 60)}$sep${(ms % 1000).toString().padStart(3, '0')}"
    }
}
