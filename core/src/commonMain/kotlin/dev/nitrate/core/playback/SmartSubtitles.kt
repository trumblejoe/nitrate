package dev.nitrate.core.playback

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.roundToInt

/**
 * How a title's subtitles look: the player's subtitle look (remembered per show, [LanguageChoice.subtitleLook])
 * over the device's default ([SubtitleStyle.look]). The words for each are in the apps' strings files.
 */
@Serializable
enum class SubtitleLook {
    /** Each line styled by what it is (foreign lines, signs, songs, sound descriptions), in the show's own look; fansub files kept unless hard to read. */
    SMART,

    /** Exactly as the file styles them: plain text as it is, ASS with its own fonts and effects. */
    FILE,

    /** Every line the same, in the device's subtitle style. */
    MINE,

    /** Each line styled by what it is, but in the device's colours and font rather than the show's. */
    SMART_MINE,
}

/**
 * What sound descriptions ("[door slams]") do in the smart looks. [AUTO] (the default) hides them, as
 * fansubs leave them out, except on a hearing-impaired track (chosen for them), where they're dimmed.
 */
@Serializable
enum class SoundDescriptions {
    AUTO, SHOW, DIM, HIDE;

    /** Left out: hidden, or [AUTO] not yet decided for a track (left out, as fansubs do). */
    val hides: Boolean get() = this == HIDE || this == AUTO

    /** What to do on a track whose [cues] they are: [AUTO] decided by whether it's a hearing-impaired track. */
    fun forTrack(cues: List<SmartCue>): SoundDescriptions =
        if (this != AUTO) this else if (SmartSubtitles.isHearingImpaired(cues)) DIM else HIDE
}

/** Whether a speaker's name at the start of a line ("JOHN: …") is kept in the smart looks. */
@Serializable
enum class SpeakerNames { SHOW, HIDE }

/**
 * The typefaces subtitles can be drawn in, shipped with the apps (SIL Open Font License; files under
 * core-android's `assets/subtitle-fonts/`, the Windows app's resources too). [AUTO] picks by the
 * show's genres ([ShowLook.fontFor]).
 */
@Serializable
enum class SubtitleFont(val family: String, val file: String?) {
    AUTO("Noto Sans", null),
    SANS("Noto Sans", "NotoSans"),
    SERIF("Noto Serif", "NotoSerif"),
    PERIOD("EB Garamond", "EBGaramond"),
    TECHNICAL("Exo 2", "Exo2"),
    ROUNDED("Nunito", "Nunito"),
    CONDENSED("Roboto Condensed", "RobotoCondensed"),
    TYPEWRITER("Courier Prime", "CourierPrime"),
    ;

    /** The font files for this family (regular and italic), as named in the apps' assets. */
    val files: List<String> get() = file?.let { listOf("$it-Regular.ttf", "$it-Italic.ttf") }.orEmpty()

    companion object {
        /** Every shipped font file, for loading them all into the subtitle engine. */
        val allFiles: List<String> get() = entries.flatMap { it.files }.distinct()

        /** Where the apps keep them, inside their assets or resources. */
        const val FOLDER = "subtitle-fonts"
    }
}

/**
 * The colours offered for a show's foreign lines and songs in place of its artwork's (stage 4), each
 * light enough to read over a picture; [key] names it in the strings files.
 */
enum class SubtitleAccent(val argb: Long, val key: String) {
    AMBER(0xFFFFC94AL, "amber"),
    EMBER(0xFFFF9F45L, "ember"),
    ROSE(0xFFFF8FAAL, "rose"),
    VIOLET(0xFFC9A8FFL, "violet"),
    SKY(0xFF8CCBFFL, "sky"),
    TEAL(0xFF6FE3CFL, "teal"),
    GREEN(0xFFA6E08AL, "green"),
    IVORY(0xFFF4EBD0L, "ivory"),
    ;

    companion object {
        /** The offered colour [argb] is, if it is one. */
        fun of(argb: Long?): SubtitleAccent? = entries.firstOrNull { it.argb == argb }
    }
}

/**
 * The household's subtitle look for a show (Companion `GET /Nitrate/Looks/{id}`): the [look] and
 * [accent] ("#RRGGBB") most chosen by the [people] who picked one, used by someone who hasn't.
 */
@Serializable
data class HouseholdLook(val look: SubtitleLook? = null, val accent: String? = null, val people: Int = 0)

/** What a subtitle line is, which decides how it looks. */
enum class LineKind { DIALOGUE, FOREIGN, SIGN, SONG, SOUND }

/**
 * One line of a plain text subtitle track, as the file has it: [text] keeps its line breaks and
 * italics (`<i>`), with every other tag removed; [top] when the file places it at the top.
 */
data class SmartCue(val startMs: Long, val endMs: Long, val text: String, val top: Boolean = false)

/**
 * A stretch of time the Companion found (`GET /Nitrate/Tracks/{id}/Lines/{index}`): [kind] "foreign"
 * (spoken in another language) or "lowtext" (writing low in the picture, where subtitles go).
 */
@Serializable
data class LineSpan(val startMs: Long, val endMs: Long, val kind: String) {
    /** How much of [fromMs]–[toMs] this covers, in ms. */
    fun overlap(fromMs: Long, toMs: Long): Long = maxOf(0L, minOf(endMs, toMs) - maxOf(startMs, fromMs))

    companion object {
        const val FOREIGN = "foreign"
        const val LOW_TEXT = "lowtext"
    }
}

/**
 * Where the Companion found a sign line's sign in the picture: its centre ([x], [y], shares of the
 * frame) at the line's start and, for a slow pan, ([x2], [y2]) at its end; the writing's [length]
 * (share of the width) and [thick]ness (share of the height), its [angle] (degrees, clockwise on
 * screen), and its colours ([ink] the writing's, [back] around it, "#RRGGBB").
 */
@Serializable
data class SignPlace(
    val startMs: Long,
    val endMs: Long,
    val x: Double,
    val y: Double,
    val length: Double,
    val thick: Double,
    val angle: Double = 0.0,
    val ink: String = "#FFFFFF",
    val back: String = "#000000",
    val x2: Double? = null,
    val y2: Double? = null,
    /** How soft to draw the translation to match the writing (ASS \blur on a 1080-line picture). */
    val blur: Double = 0.6,
    /** The writing is heavy: the translation is bold too. */
    val bold: Boolean = false,
    /** How far the sign is turned in depth (ASS \fry, degrees; 0: facing the viewer). */
    val yaw: Double = 0.0,
    /**
     * A sign followed along a curving move, or partly hidden for a while: each point's time from the
     * line's start (ms), its centre (x, y) and, while something passes in front of it, the part still
     * seen (from, to: shares of its length, left to right).
     */
    val path: List<List<Double>>? = null,
    /** The lettering's style ("mono", "serif", "condensed", "sans"), for the translation's typeface; null: the show's. */
    val face: String? = null,
    /** How deep the lettering curves (a share of the frame's height; above 0 the middle sits lower). */
    val sag: Double = 0.0,
    /** The top of the box or speech bubble the writing sits in (a message, a caption card; a share of the frame's height), if it does. */
    val bubbleTop: Double? = null,
    /** The bottom of that box or bubble. */
    val bubbleBottom: Double? = null,
    /** Not placed for sure: only where the clearest writing was ([x], [y], [thick]), for the side the line's plain place takes. */
    val near: Boolean = false,
) {
    /** The typeface matching the sign's lettering, or null to keep the show's. */
    val font: SubtitleFont? get() = when (face) {
        "mono" -> SubtitleFont.TYPEWRITER
        "serif" -> SubtitleFont.SERIF
        "condensed" -> SubtitleFont.CONDENSED
        "sans" -> SubtitleFont.SANS
        else -> null
    }
}

/**
 * What the Companion knows about a text subtitle track's lines for smart styling: [spans] by kind,
 * the [signs] placed on their sign, and whether the picture has been read ([pictureRead] false: being
 * read now, ask again in a few minutes).
 */
@Serializable
data class SmartLines(
    val spans: List<LineSpan> = emptyList(),
    val signs: List<SignPlace> = emptyList(),
    val pictureRead: Boolean = true,
    /** The scene cuts (ms), for timing lines to them as fansubs do. */
    val cuts: List<Long> = emptyList(),
    /** Whether the cuts have been read (the slowest part, read after the rest). */
    val cutsRead: Boolean = true,
) {
    /** Everything the Companion reads for this track is in (else ask again in a few minutes). */
    val complete: Boolean get() = pictureRead && cutsRead

    val foreign: List<LineSpan> get() = spans.filter { it.kind == LineSpan.FOREIGN }
    val lowText: List<LineSpan> get() = spans.filter { it.kind == LineSpan.LOW_TEXT }

    /** The sign placement read for [cue] (the same line: start and end within a few frames). */
    fun signFor(cue: SmartCue): SignPlace? = signs.firstOrNull { !it.near && abs(it.startMs - cue.startMs) <= 120 && abs(it.endMs - cue.endMs) <= 120 }

    /** Where the writing was for a sign line that couldn't be placed for sure, if any was seen. */
    fun nearFor(cue: SmartCue): SignPlace? = signs.firstOrNull { it.near && abs(it.startMs - cue.startMs) <= 120 && abs(it.endMs - cue.endMs) <= 120 }

    /** Whether writing sits low in the picture for a good part (a third) of [cue]. */
    fun overLowText(cue: SmartCue): Boolean {
        val length = max(1L, cue.endMs - cue.startMs)
        return lowText.sumOf { it.overlap(cue.startMs, cue.endMs) } * 3 >= length
    }

    companion object {
        val NONE = SmartLines()
    }
}

/** A show's own look: the accent for foreign lines, a second for songs, and the typeface. Colours are ARGB. */
data class ShowLook(val accent: Long, val accent2: Long, val font: SubtitleFont) {
    companion object {
        /** Warm white and pale blue: the look when there's no artwork colour to go by. */
        val PLAIN = ShowLook(0xFFFFE9B0, 0xFFBFDFFF, SubtitleFont.SANS)

        /**
         * The look for a show from its genres and its artwork's accent colour ([artworkAccent], ARGB,
         * from the artwork palette the apps already read), lightened until it reads over a picture.
         */
        fun of(genres: List<String>, artworkAccent: Int?): ShowLook {
            val accent = artworkAccent?.let { readable(it.toLong() and 0xFFFFFFFFL) } ?: PLAIN.accent
            return ShowLook(accent, second(accent), fontFor(genres))
        }

        /** The typeface for a show's genres: period pieces in a book serif, science fiction technical, animation rounded. */
        fun fontFor(genres: List<String>): SubtitleFont {
            val g = genres.map { it.lowercase() }
            fun any(vararg words: String) = g.any { genre -> words.any { it in genre } }
            return when {
                any("science fiction", "sci-fi", "cyberpunk") -> SubtitleFont.TECHNICAL
                any("anime", "animation", "family", "kids", "children") -> SubtitleFont.ROUNDED
                any("history", "historical", "war", "western", "period", "fantasy") -> SubtitleFont.PERIOD
                any("thriller", "crime", "mystery", "horror") -> SubtitleFont.CONDENSED
                else -> SubtitleFont.SANS
            }
        }

        /** [argb] made light enough to read over a picture: at least 0.55 relative luminance, its hue kept. */
        fun readable(argb: Long): Long {
            var r = ((argb shr 16) and 0xFF).toInt()
            var g = ((argb shr 8) and 0xFF).toInt()
            var b = (argb and 0xFF).toInt()
            repeat(20) {
                if (luminance(r, g, b) >= 0.55) return@repeat
                r += ((255 - r) * 0.2).roundToInt(); g += ((255 - g) * 0.2).roundToInt(); b += ((255 - b) * 0.2).roundToInt()
            }
            return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
        }

        /** [look] with the colour picked for the show ([accent], ARGB) in place of the artwork's: the song colour follows it. */
        fun withAccent(look: ShowLook, accent: Long): ShowLook = look.copy(accent = readable(accent), accent2 = second(readable(accent)))

        /** The song colour: the accent, paler. */
        private fun second(accent: Long): Long {
            val r = ((accent shr 16) and 0xFF).toInt()
            val g = ((accent shr 8) and 0xFF).toInt()
            val b = (accent and 0xFF).toInt()
            fun pale(c: Int) = c + ((255 - c) * 0.55).roundToInt()
            return 0xFF000000L or (pale(r).toLong() shl 16) or (pale(g).toLong() shl 8) or pale(b).toLong()
        }

        internal fun luminance(r: Int, g: Int, b: Int): Double {
            fun ch(c: Int): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else kotlin.math.exp(2.4 * kotlin.math.ln((v + 0.055) / 1.055)) }
            return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
        }
    }
}

/**
 * Smart subtitle styling for plain text tracks (SRT, WebVTT): each line's kind ([LineKind]) from
 * the line itself and the Companion's foreign-language spans, then a whole ASS script in memory
 * that draws each kind its way, in the show's look or the device's. The script goes to the same
 * subtitle engine as fansub files (libass on Android, mpv on Windows); nothing is written anywhere
 * (except an admin's Save as a track). Pure.
 */
object SmartSubtitles {
    /** The script's canvas: positions and sizes are worked out on a 1080-line picture. */
    const val PLAY_RES_X = 1920
    const val PLAY_RES_Y = 1080

    /** The text size at scale 1, as a share of the picture's height (Media3's default). */
    private const val TEXT_SHARE = 0.0533f

    /**
     * The smart looks' dialogue size at scale 1, as a share of the picture's height: a little larger
     * than the plain default, as fansubs set dialogue (about 67 on a 1080-line picture).
     */
    const val SMART_TEXT_SHARE = 0.062f

    /** The smart looks' outline and shadow (on a 1080-line picture), and the softening fansubs give the edge. */
    const val SMART_OUTLINE = 3.5
    const val SMART_SHADOW = 1.5
    const val SMART_BLUR = 0.6

    /** Side margins: long lines wrap before running edge to edge. */
    const val SIDE_MARGIN = 160

    private val time = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})|(\d{1,2}):(\d{2})[.](\d{3})""")
    private val topTag = Regex("""\{\\an[789]\}""")
    private val anyBrace = Regex("""\{[^}]*\}""")
    private val keepItalics = Regex("""</?i>""", RegexOption.IGNORE_CASE)
    private val anyTag = Regex("""<[^>]+>""")
    private val bracketed = Regex("""\[[^\]]*\]|\([^)]*\)""")
    private val speaker = Regex("""^(-\s*)?([A-Z][A-Z0-9 .'&-]{0,24}):\s+""")

    /** The lines of an SRT or WebVTT file, italics and top placement kept. */
    fun parse(text: String): List<SmartCue> {
        val out = mutableListOf<SmartCue>()
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))
        for (block in blocks) {
            val lines = block.lines().filter { it.isNotBlank() }
            val at = lines.indexOfFirst { "-->" in it }
            if (at < 0) continue
            val found = time.findAll(lines[at]).toList()
            if (found.size < 2) continue
            val times = found.map { ms(it) }
            // WebVTT cue settings follow the times ("line:0" puts it at the top).
            val settings = lines[at].substring(found.last().range.last + 1).lowercase()
            val raw = lines.drop(at + 1).joinToString("\n")
            val top = topTag.containsMatchIn(raw) || Regex("""line:\s*0""").containsMatchIn(settings) || Regex("""line:\s*[0-9]%""").containsMatchIn(settings)
            val cleaned = raw.replace(anyBrace, "").replace(Regex("<(?!/?i>)[^>]+>", RegexOption.IGNORE_CASE), "").trim()
            if (cleaned.isEmpty()) continue
            out += SmartCue(times[0], times[1], cleaned, top)
        }
        return out.sortedBy { it.startMs }
    }

    private fun ms(m: MatchResult): Long {
        val g = m.groupValues
        return if (g[1].isNotEmpty()) g[1].toLong() * 3_600_000 + g[2].toLong() * 60_000 + g[3].toLong() * 1000 + g[4].toLong()
        else g[5].toLong() * 60_000 + g[6].toLong() * 1000 + g[7].toLong()
    }

    /**
     * Whether [cues] are a hearing-impaired track: sound descriptions ("[door slams]") in at least
     * [HEARING_IMPAIRED_SOUNDS] of its lines, the measure the track kinds use.
     */
    fun isHearingImpaired(cues: List<SmartCue>): Boolean =
        cues.isNotEmpty() && cues.count { bracketed.containsMatchIn(plain(it.text)) } >= cues.size * HEARING_IMPAIRED_SOUNDS

    /** The share of lines with sound descriptions that marks a hearing-impaired track ([TrackKinds]' measure). */
    const val HEARING_IMPAIRED_SOUNDS = 0.08

    /** [text] without tags, for telling what a line is. */
    fun plain(text: String): String = text.replace(anyTag, "").trim()

    /**
     * What [cue] is: another language where the Companion's [foreign] spans cover at least half of it;
     * a song (♪); a sound description (only brackets or parentheses); a sign (placed at the top by the
     * file, or a short line in capitals without sentence punctuation); else dialogue.
     */
    fun kindOf(cue: SmartCue, foreign: List<LineSpan>): LineKind = kindOf(cue, SmartLines(foreign))

    /** What [cue] is, as [kindOf], and a sign wherever the Companion placed it on a sign in the picture. */
    fun kindOf(cue: SmartCue, lines: SmartLines): LineKind {
        val plain = plain(cue.text)
        val length = max(1L, cue.endMs - cue.startMs)
        if (lines.foreign.any { it.overlap(cue.startMs, cue.endMs) >= length / 2 }) return LineKind.FOREIGN
        // Placed on a sign, or a sign line with writing seen at the time (only its side known).
        if ((lines.signFor(cue) != null || lines.nearFor(cue) != null) && '♪' !in plain && '♫' !in plain) return LineKind.SIGN
        if ('♪' in plain || '♫' in plain) return LineKind.SONG
        if (plain.replace(bracketed, "").replace(Regex("[\\s-]"), "").isEmpty()) return LineKind.SOUND
        if (cue.top) return LineKind.SIGN
        val words = plain.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val letters = plain.filter { it.isLetter() }
        if (letters.length >= 2 && letters == letters.uppercase() && words.size <= 5 && plain.none { it in "?!,…" } && speaker.find(plain) == null) return LineKind.SIGN
        return LineKind.DIALOGUE
    }

    /**
     * The ASS script drawing [cues] in [look] ([SubtitleLook.SMART] or [SubtitleLook.SMART_MINE]): dialogue in
     * the device's [style], foreign lines and songs in [show]'s colours (or the device's for SMART_MINE),
     * signs smaller in a box at the top, sound descriptions dimmed or hidden, speaker names kept or
     * dropped, and a song that meets dialogue moved to the top.
     */
    fun toAss(cues: List<SmartCue>, foreign: List<LineSpan>, style: SubtitleStyle, look: SubtitleLook, show: ShowLook): String =
        toAss(cues, SmartLines(foreign), style, look, show)

    /**
     * The ASS script for [cues] as [toAss], with what the picture says ([lines]): signs typeset on
     * their sign (its place, slant and colours, following a slow pan; [typeset]), and lines moved to
     * the top while writing sits low in the picture.
     */
    fun toAss(original: List<SmartCue>, lines: SmartLines, chosen: SubtitleStyle, look: SubtitleLook, show: ShowLook, frame: FrameMargins? = null): String {
        // Sound descriptions as chosen, or by default as the track is (hearing-impaired or not).
        val style = chosen.copy(sounds = chosen.sounds.forTrack(original))
        val mine = look == SubtitleLook.SMART_MINE
        val font = when {
            mine || style.font != SubtitleFont.AUTO -> if (style.font == SubtitleFont.AUTO) SubtitleFont.SANS else style.font
            else -> show.font
        }
        val size = (PLAY_RES_Y * SMART_TEXT_SHARE * style.scale).roundToInt()
        // [frame]: the frame carries black bars of its own, and the lines go in them (mpv draws over the whole frame).
        val marginV = ((frame?.bottom ?: style.bottomMargin) * PLAY_RES_Y).roundToInt()
        val text = style.textColor
        val accent = if (mine) text else show.accent
        val accent2 = if (mine) text else show.accent2
        // An outline with a slight shadow under it, as fansubs draw dialogue; a box or a shadow alone when picked.
        val (border, outline, shadow) = when {
            style.background != SubtitleBackground.NONE -> Triple(3, 6.0, 0.0)
            style.edge == SubtitleEdge.OUTLINE -> Triple(1, SMART_OUTLINE, SMART_SHADOW)
            style.edge == SubtitleEdge.SHADOW -> Triple(1, 0.0, 3.0)
            else -> Triple(1, 0.0, 0.0)
        }
        val back = when (style.background) { SubtitleBackground.SOLID -> 0xFF000000L; SubtitleBackground.SHADED -> 0x99000000L; else -> 0xFF000000L }
        fun line(name: String, colour: Long, italic: Boolean, scale: Float = 1f, align: Int = 2, b: Int = border, o: Double = outline, s: Double = shadow, box: Long = back) =
            "Style: $name,${font.family},${(size * scale).roundToInt()},${assColour(colour)},&H000000FF,${assColour(if (b == 3) box else 0xFF000000L)},${assColour(0x80000000L)}," +
                "0,${if (italic) -1 else 0},0,0,100,100,0,0,$b,${number(o)},${number(s)},$align,$SIDE_MARGIN,$SIDE_MARGIN,$marginV,1"
        val styles = listOf(
            line("Dialogue", text, false),
            line("Foreign", accent, true),
            line("Song", accent2, true),
            line("Sound", 0xFFB8B8B8L, true, 0.9f),
            // A sign not placed on its sign: caption lettering in the show's font and accent, not a plain box.
            line("Sign", accent, false, 0.8f, align = 8, b = 1, o = 3.5, s = 1.5),
            // A translation beside a message bubble or caption card, in a box of its colours (set per line).
            line("Bubble", 0xFFFFFFFFL, false, 0.72f, align = 8, b = 3, o = 12.0, s = 0.0, box = 0xD9000000L),
            line("Typeset", 0xFFFFFFFFL, false, 0.8f, align = 5, b = 1, o = 3.0, s = 0.0),
        )
        val kinds = original.map { kindOf(it, lines) }
        // Fansub timing: tiny gaps closed, brief lines held (signs keep theirs).
        // Fansub line breaks where the file's would wrap badly, then fansub timing.
        val broken = original.mapIndexed { i, cue -> if (kinds[i] == LineKind.SIGN) cue else cue.copy(text = FansubPractice.rebreak(cue.text, FansubPractice.capacity(style.scale))) }
        val cues = FansubPractice.retime(broken, kinds, lines.cuts)
        // Two people at once: the second line goes to the top.
        val bottomFlow = { i: Int -> (kinds[i] == LineKind.DIALOGUE || kinds[i] == LineKind.FOREIGN || kinds[i] == LineKind.SOUND) && !cues[i].top && !lines.overLowText(cues[i]) }
        val interrupting = FansubPractice.overlapping(cues, bottomFlow)
        val talking = cues.indices.filter { kinds[it] == LineKind.DIALOGUE || kinds[it] == LineKind.FOREIGN }.map { cues[it] }
        val events = cues.indices.mapNotNull { i ->
            val cue = cues[i]
            val kind = kinds[i]
            if (kind == LineKind.SOUND && style.sounds == SoundDescriptions.HIDE) return@mapNotNull null
            // A line that is only a sound description takes the Sound style whole, not dimmed again inside.
            var body = assText(cue.text, if (kind == LineKind.SOUND) style.copy(sounds = SoundDescriptions.SHOW) else style)
            if (body.isBlank()) return@mapNotNull null
            val name = when (kind) {
                LineKind.DIALOGUE -> "Dialogue"
                LineKind.FOREIGN -> "Foreign"
                LineKind.SONG -> "Song"
                LineKind.SOUND -> if (style.sounds == SoundDescriptions.DIM) "Sound" else "Dialogue"
                LineKind.SIGN -> "Sign"
            }
            // A sign the Companion found in the picture is typeset on it, or beside its bubble.
            if (kind == LineKind.SIGN) lines.signFor(cue)?.let { place ->
                if (place.bubbleTop != null && place.bubbleBottom != null) return@mapNotNull bubbleEvent(place, cue, body, (size * 0.72f).roundToInt(), look == SubtitleLook.SMART_MINE)
                return@mapNotNull typesetEvents(place, cue, body, look == SubtitleLook.SMART_MINE, lines.cuts).joinToString("\n")
            }
            // Not placed for sure: a speaker's name ("KARUBE:") smaller above the words, on the side the writing was.
            if (kind == LineKind.SIGN) {
                val signed = smallLabel(body, (size * 0.8f).roundToInt())
                val place = lines.nearFor(cue)?.let { nearPlace(it) } ?: ""
                return@mapNotNull "Dialogue: 0,${assTime(cue.startMs)},${assTime(cue.endMs)},Sign,,0,0,0,,${if (place.isEmpty()) "" else "{$place}"}$signed"
            }
            // A song while someone speaks goes to the top, out of the dialogue's way; so does a line the
            // file put there, and any line while writing sits low in the picture.
            val meetsTalk = kind == LineKind.SONG && talking.any { it.startMs < cue.endMs && it.endMs > cue.startMs }
            val top = kind != LineKind.SIGN && (meetsTalk || cue.top || lines.overLowText(cue) || i in interrupting)
            // The edge softened a little, as fansubs do (not on a box).
            val soft = if (border != 3 && kind != LineKind.SIGN) "\\blur$SMART_BLUR" else ""
            if (top || soft.isNotEmpty()) body = "{$soft${if (top) "\\an8" else ""}}$body"
            // In bars inside the frame: a top line in the bar above, a line on its own higher than two.
            val ownMargin = when {
                frame == null -> 0
                top -> (frame.top * PLAY_RES_Y).roundToInt().coerceAtLeast(1)
                "\\N" !in body -> (frame.oneLine * PLAY_RES_Y).roundToInt().coerceAtLeast(1)
                else -> 0
            }
            "Dialogue: 0,${assTime(cue.startMs)},${assTime(cue.endMs)},$name,,0,0,$ownMargin,,$body"
        }
        return buildString {
            append("[Script Info]\nScriptType: v4.00+\nPlayResX: $PLAY_RES_X\nPlayResY: $PLAY_RES_Y\nScaledBorderAndShadow: yes\nWrapStyle: 0\n\n")
            append("[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
            styles.forEach { append(it).append('\n') }
            append("\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n")
            events.forEach { append(it).append('\n') }
        }
    }

    /** The second subtitles' text, as a share of the script's height ([SMART_TEXT_SHARE] scaled down, as their line is beside the main one). */
    const val SECOND_TEXT_SHARE = 0.05f

    /** How far from the top the second subtitles sit, as a share of the script's height. */
    const val SECOND_TOP_SHARE = 0.035f

    /**
     * [script] (an ASS script: a smart look's, or a styled file's) with the second subtitles' [cues]
     * added as their own top-centred lines in a shaded box, so the one renderer draws both and keeps
     * them apart: libass stacks lines that share the top (a sign or a line the file puts there) instead
     * of laying one over the other. Signs typeset on their sign keep their place. Null when [script]
     * has no ASS styles section to add to (an old SSA script): the apps then draw the second line
     * themselves, as before.
     */
    fun withSecond(script: String, cues: List<Cue>, scale: Float, font: SubtitleFont = SubtitleFont.SANS): String? {
        val lines = script.replace("\r\n", "\n").lines().toMutableList()
        val stylesAt = lines.indexOfFirst { it.trim().equals("[V4+ Styles]", ignoreCase = true) }
        val eventsAt = lines.indexOfFirst { it.trim().equals("[Events]", ignoreCase = true) }
        if (stylesAt < 0 || eventsAt < 0) return null
        val styleFormat = (stylesAt + 1 until lines.size).firstOrNull { lines[it].trimStart().startsWith("Format:", ignoreCase = true) } ?: return null
        val eventFormat = (eventsAt + 1 until lines.size).firstOrNull { lines[it].trimStart().startsWith("Format:", ignoreCase = true) } ?: return null
        val playResY = Regex("""(?im)^\s*PlayResY\s*:\s*(\d+)""").find(script)?.groupValues?.get(1)?.toIntOrNull() ?: 288
        val playResX = Regex("""(?im)^\s*PlayResX\s*:\s*(\d+)""").find(script)?.groupValues?.get(1)?.toIntOrNull() ?: (playResY * 4 / 3)
        val side = SIDE_MARGIN * playResX / PLAY_RES_X
        val size = (playResY * SECOND_TEXT_SHARE * scale).roundToInt().coerceAtLeast(8)
        val top = (playResY * SECOND_TOP_SHARE).roundToInt()
        val pad = (size * 0.18).roundToInt().coerceAtLeast(1)
        // White in a shaded box, as the apps drew the second line on their own.
        val style = "Style: NitrateSecond,${font.family},$size,${assColour(0xFFFFFFFFL)},&H000000FF,${assColour(0x99000000L)},${assColour(0x99000000L)}," +
            "0,0,0,0,100,100,0,0,3,$pad,0,8,$side,$side,$top,1"
        // Layer 0, where the main lines are: libass keeps lines on the same layer from overlapping.
        val events = cues.map { c ->
            val text = c.text.replace("{", "(").replace("}", ")").replace("\\", "/").replace("\n", "\\N")
            "Dialogue: 0,${assTime(c.startMs)},${assTime(c.endMs)},NitrateSecond,,0,0,0,,$text"
        }
        // Events first (further down), so the styles' place doesn't move.
        lines.addAll(eventFormat + 1, events)
        lines.add(styleFormat + 1, style)
        return lines.joinToString("\n")
    }

    /** A speaker's name on its own line before a sign's words ("KARUBE:"), as captions of messages and calls give it. */
    private val labelLine = Regex("""^([A-Z0-9][A-Z0-9 .'’-]{0,24}:)\s*\\N""")

    /**
     * [body] (a sign line's ASS text) with a speaker's name on its first line set smaller ([size]
     * the line's own size), so the words read first; unchanged without one.
     */
    fun smallLabel(body: String, size: Int): String {
        val m = labelLine.find(body) ?: return body
        return "{\\fs${(size * 0.7).roundToInt()}}${m.groupValues[1]}{\\fs$size}\\N" + body.substring(m.range.last + 1)
    }

    /**
     * Where a sign line that couldn't be placed for sure goes ([near]: where the clearest writing
     * was), as an override: at the top on the writing's side (left, centre or right), or, with the
     * writing itself near the top, just under it.
     */
    fun nearPlace(near: SignPlace): String {
        val margin = SIDE_MARGIN.toDouble()
        if (near.y < 0.3) {
            val x = (near.x * PLAY_RES_X).coerceIn(margin + 200, PLAY_RES_X - margin - 200).roundToInt()
            val y = ((near.y + near.thick / 2) * PLAY_RES_Y + 24).roundToInt()
            return "\\an8\\pos($x,$y)"
        }
        return when {
            near.x < 0.34 -> "\\an7"
            near.x > 0.66 -> "\\an9"
            else -> ""
        }
    }

    /**
     * A sign line whose writing sits in a box or speech bubble ([place]: a message on a phone, a
     * caption card): the translation in a box of the bubble's own colours, just under it (or over
     * it when there's no room below), centred on the writing, so the original stays readable.
     */
    fun bubbleEvent(place: SignPlace, cue: SmartCue, body: String, size: Int, mine: Boolean): String {
        val top = place.bubbleTop ?: place.y
        val bottom = place.bubbleBottom ?: place.y
        val gap = 18
        val below = bottom * PLAY_RES_Y + gap + size * 2 <= PLAY_RES_Y * 0.95
        val x = (place.x * PLAY_RES_X).coerceIn(SIDE_MARGIN + 160.0, PLAY_RES_X - SIDE_MARGIN - 160.0).roundToInt()
        val y = if (below) (bottom * PLAY_RES_Y + gap).roundToInt() else (top * PLAY_RES_Y - gap).roundToInt()
        val ink = if (mine) 0xFFFFFFFFL else hexColour(place.ink, 0xFFFFFFFFL)
        val box = if (mine) 0xFF000000L else hexColour(place.back, 0xFF000000L)
        val colours = "\\c${assColour(ink)}\\3c${assColour(box)}\\3a&H26&"
        val text = smallLabel(body, size)
        return "Dialogue: 0,${assTime(cue.startMs)},${assTime(cue.endMs)},Bubble,,0,0,0,,{\\an${if (below) 8 else 2}\\pos($x,$y)$colours\\fad($SIGN_FADE_MS,$SIGN_FADE_MS)}$text"
    }

    /** A typeset sign fades in or out over this long, unless it appears or goes with a cut. */
    const val SIGN_FADE_MS = 150

    /** A cut this close to a sign's start or end means the sign appears or goes with the shot. */
    const val ON_CUT_MS = 120L

    /**
     * The events typesetting a sign line's translation on its sign ([place]), as typesetters finish
     * it: beside the writing (below it, or above when there is no room), slanted and turned in depth
     * with it, sized to it, as soft as it and bold when it is, moving with it (a straight pan in one
     * event, a curving move followed in one event per stretch), fading in and out unless it starts or
     * ends on a scene cut ([cuts]), in the sign's own colours (the writing's edged with the sign's),
     * or white edged in black with [mine] (Smart styling, my colours).
     */
    fun typesetEvents(place: SignPlace, cue: SmartCue, body: String, mine: Boolean, cuts: List<Long> = emptyList()): List<String> {
        val chars = max(1, plain(body.replace(anyBrace, "")).length)
        val writingHeight = place.thick * PLAY_RES_Y
        val fits = max(place.length * PLAY_RES_X * 1.3, 260.0) / (chars * 0.55)
        val size = min((writingHeight * 0.6).coerceIn(26.0, 72.0), fits).coerceAtLeast(24.0)
        val radians = place.angle * PI / 180
        // Along the writing, and across it downwards on screen.
        val ax = cos(radians)
        val ay = sin(radians)
        val nx = -sin(radians)
        val ny = cos(radians)
        val gap = writingHeight / 2 + size * 0.7
        val side = if (place.y * PLAY_RES_Y + gap + size <= PLAY_RES_Y * 0.92) 1 else -1
        fun at(x: Double, y: Double) = (x * PLAY_RES_X + nx * gap * side).roundToInt() to (y * PLAY_RES_Y + ny * gap * side).roundToInt()
        val ink = if (mine) 0xFFFFFFFFL else hexColour(place.ink, 0xFFFFFFFFL)
        val edge = if (mine) 0xFF000000L else hexColour(place.back, 0xFF000000L)
        val typeface = place.font?.let { "\\fn${it.family}" } ?: ""
        val finish = "\\fs${size.roundToInt()}$typeface\\c${assColour(ink)}\\3c${assColour(edge)}\\bord3\\shad0\\blur${number(place.blur)}\\b${if (place.bold) 1 else 0}\\i0"
        val yaw = if (place.yaw == 0.0) "" else "\\fry${degrees(place.yaw)}"
        fun turn(angle: Double) = (if (angle == 0.0) "" else "\\frz${degrees(-angle)}") + yaw
        fun onCut(t: Long) = cuts.any { abs(it - t) <= ON_CUT_MS }
        val fadeIn = if (onCut(cue.startMs)) 0 else SIGN_FADE_MS
        val fadeOut = if (onCut(cue.endMs)) 0 else SIGN_FADE_MS
        fun fade(first: Boolean, last: Boolean): String {
            val i = if (first) fadeIn else 0
            val o = if (last) fadeOut else 0
            return if (i == 0 && o == 0) "" else "\\fad($i,$o)"
        }
        fun event(from: Long, to: Long, position: String, first: Boolean, last: Boolean, angle: Double = place.angle, clip: String = "", text: String = body) =
            "Dialogue: 1,${assTime(from)},${assTime(to)},Typeset,,0,0,0,,{\\an5$position$clip${fade(first, last)}${turn(angle)}$finish}$text"

        // While something passes in front of the sign, the translation is cut where the sign is hidden.
        fun clipFor(point: List<Double>): String {
            if (point.size < 5 || (point[3] <= 0.0 && point[4] >= 1.0)) return ""
            val start = point[1] - place.length / 2
            val from = if (point[3] <= 0.0) 0 else ((start + point[3] * place.length) * PLAY_RES_X).roundToInt()
            val to = if (point[4] >= 1.0) PLAY_RES_X else ((start + point[4] * place.length) * PLAY_RES_X).roundToInt()
            return "\\clip($from,0,$to,$PLAY_RES_Y)"
        }

        val path = place.path?.filter { it.size >= 3 }?.sortedBy { it[0] }
        if (path != null && path.size >= 2) {
            // One event per stretch of the followed move, each moving from one point to the next.
            val stretches = path.zipWithNext().filter { (a, b) -> b[0] > a[0] }
            return stretches.mapIndexed { i, (a, b) ->
                val (x1, y1) = at(a[1], a[2])
                val (x2, y2) = at(b[1], b[2])
                val from = cue.startMs + a[0].toLong()
                val to = if (i == stretches.lastIndex) cue.endMs else cue.startMs + b[0].toLong()
                val position = if (x1 == x2 && y1 == y2) "\\pos($x1,$y1)" else "\\move($x1,$y1,$x2,$y2)"
                event(from, to, position, i == 0, i == stretches.lastIndex, clip = clipFor(a))
            }
        }
        val (x1, y1) = at(place.x, place.y)
        val moving = place.x2 != null && place.y2 != null
        if (place.sag != 0.0 && !moving) {
            // Lettering on a curved surface: the translation set letter by letter along the same curve,
            // each letter turned with it (as typesetters set text on a bottle or a banner).
            val letters = plain(body.replace(anyBrace, ""))
            val advance = size * (if (place.font == SubtitleFont.TYPEWRITER) 0.6 else 0.56)
            val width = advance * letters.length
            val signWidth = max(place.length * PLAY_RES_X, width)
            // The sign's curve (its sag over its own width), followed across the translation's width.
            val curve = 4 * place.sag * PLAY_RES_Y / (signWidth * signWidth)
            val ownSag = curve * width * width / 4
            return letters.mapIndexedNotNull { k, ch ->
                if (ch.isWhitespace()) return@mapIndexedNotNull null
                val u = (k + 0.5) * advance - width / 2
                // Across the writing: deepest in the middle for a smile (sag above 0), centred on the anchor.
                val d = curve * (width * width / 4 - u * u) - ownSag / 2
                val x = (x1 + ax * u + nx * d).roundToInt()
                val y = (y1 + ay * u + ny * d).roundToInt()
                val slope = place.angle + kotlin.math.atan(-2 * curve * u) * 180 / PI
                event(cue.startMs, cue.endMs, "\\pos($x,$y)", first = true, last = true, angle = slope, text = ch.toString())
            }
        }
        val position = if (moving) {
            val (x2, y2) = at(place.x2!!, place.y2!!)
            "\\move($x1,$y1,$x2,$y2)"
        } else "\\pos($x1,$y1)"
        return listOf(event(cue.startMs, cue.endMs, position, first = true, last = true))
    }

    /** A size or width as ASS writes it: whole when it is, else one decimal. */
    internal fun number(v: Double): String {
        val tenths = (v * 10).roundToInt()
        return if (tenths % 10 == 0) (tenths / 10).toString() else (tenths / 10.0).toString()
    }

    private fun degrees(a: Double): String {
        val tenths = (a * 10).roundToInt()
        return if (tenths % 10 == 0) (tenths / 10).toString() else (tenths / 10.0).toString()
    }

    /** "#RRGGBB" as an opaque ARGB colour; [fallback] when it isn't one. */
    fun hexColour(hex: String, fallback: Long): Long =
        hex.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { 0xFF000000L or it } ?: fallback

    /** A piece of a line as drawn by a player that draws its own subtitles (iPhone): its words, italic, dimmed. */
    data class Piece(val text: String, val italic: Boolean, val dim: Boolean)

    /**
     * [cue]'s text in pieces for a player that draws subtitles itself (the iPhone's): speaker names and
     * sound descriptions handled as [style] says, italics kept; empty when nothing is left to show.
     * Whole sound lines are hidden with [SoundDescriptions.HIDE] and dimmed otherwise.
     */
    fun pieces(cue: SmartCue, kind: LineKind, style: SubtitleStyle): List<Piece> {
        if (kind == LineKind.SOUND) {
            return if (style.sounds.hides) emptyList() else listOf(Piece(plain(cue.text), italic = true, dim = style.sounds == SoundDescriptions.DIM))
        }
        var t = cue.text
        if (style.speakers == SpeakerNames.HIDE) t = t.lines().joinToString("\n") { speaker.replace(it) { m -> m.groupValues[1] } }
        if (style.sounds.hides) {
            t = t.lines().map { it.replace(bracketed, "").replace(Regex("\\s{2,}"), " ").trim() }.filter { it.isNotEmpty() && it != "-" }.joinToString("\n")
        }
        val out = mutableListOf<Piece>()
        var italic = false
        val tokens = Regex("""</?i>|\[[^\]]*\]|\([^)]*\)""", RegexOption.IGNORE_CASE)
        var at = 0
        fun text(upTo: Int, dim: Boolean = false) {
            if (upTo > at) out += Piece(t.substring(at, upTo).replace(anyTag, ""), italic || dim, dim)
        }
        for (m in tokens.findAll(t)) {
            text(m.range.first)
            when {
                m.value.equals("<i>", ignoreCase = true) -> italic = true
                m.value.equals("</i>", ignoreCase = true) -> italic = false
                else -> out += Piece(m.value, italic = true, dim = style.sounds == SoundDescriptions.DIM)
            }
            at = m.range.last + 1
        }
        text(t.length)
        return out.filter { it.text.isNotEmpty() }
    }

    /** A line's text as ASS: italics as override tags, braces made harmless, sound descriptions inside dialogue dimmed or dropped, speaker names kept or dropped. */
    internal fun assText(text: String, style: SubtitleStyle): String {
        var t = text.replace("{", "(").replace("}", ")")
        if (style.speakers == SpeakerNames.HIDE) t = t.lines().joinToString("\n") { speaker.replace(it) { m -> m.groupValues[1] } }
        t = when (style.sounds) {
            // Decided per track before this (forTrack); left out if not, as fansubs do.
            SoundDescriptions.AUTO, SoundDescriptions.HIDE -> t.lines().map { it.replace(bracketed, "").replace(Regex("\\s{2,}"), " ").trim() }.filter { it.isNotEmpty() && it != "-" }.joinToString("\n")
            SoundDescriptions.DIM -> t.replace(bracketed) { "{\\i1\\alpha&H60&}${it.value}{\\r}" }
            SoundDescriptions.SHOW -> t
        }
        return t.replace(keepItalics) { if (it.value.startsWith("</")) "{\\i0}" else "{\\i1}" }.replace(anyTag, "").replace("\n", "\\N")
    }

    /** ARGB as ASS's &HAABBGGRR (ASS alpha counts transparency). */
    fun assColour(argb: Long): String {
        val a = 255 - ((argb shr 24) and 0xFF).toInt()
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        fun h(v: Int) = v.toString(16).uppercase().padStart(2, '0')
        return "&H${h(a)}${h(b)}${h(g)}${h(r)}"
    }

    /** Milliseconds as ASS's h:mm:ss.cc. */
    fun assTime(ms: Long): String {
        val cs = ms.coerceAtLeast(0) / 10
        val h = cs / 360_000
        val m = (cs / 6000) % 60
        val s = (cs / 100) % 60
        fun two(v: Long) = v.toString().padStart(2, '0')
        return "$h:${two(m)}:${two(s)}.${two(cs % 100)}"
    }
}

/**
 * The device's subtitle style as mpv's options (Windows, iPhone's mpv): typeface, size, colour,
 * outline, shadow or box, height, and for [SubtitleLook.MINE] styled files drawn in it too. The
 * smart looks draw from a script made on the device ([SmartSubtitles.toAss]) and use these only for
 * what that script doesn't set. [fontsDir]: the folder of the bundled fonts.
 */
object MpvSubtitleOptions {
    /** mpv's own size for subtitles at scale 1 (its default, on a 720-line canvas). */
    private const val MPV_SIZE = 55.0

    /** [frame]: the video carries black bars of its own ([SubtitleStyle.marginsInFrame]): lines go in them. */
    fun of(style: SubtitleStyle, look: SubtitleLook, fontsDir: String?, frame: FrameMargins? = null): List<Pair<String, String>> {
        fun colour(argb: Long): String {
            val a = ((argb shr 24) and 0xFF).toInt()
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            fun h(v: Int) = v.toString(16).uppercase().padStart(2, '0')
            return "#${h(a)}${h(r)}${h(g)}${h(b)}"
        }
        val font = if (style.font == SubtitleFont.AUTO) SubtitleFont.SANS else style.font
        val boxed = style.background != SubtitleBackground.NONE
        return listOfNotNull(
            "sub-font" to font.family,
            "sub-font-size" to fmt(MPV_SIZE * style.scale),
            "sub-color" to colour(style.textColor),
            "sub-border-style" to if (boxed) "background-box" else "outline-and-shadow",
            "sub-back-color" to colour(if (style.background == SubtitleBackground.SOLID) 0xFF000000L else 0x99000000L),
            "sub-border-size" to if (!boxed && style.edge == SubtitleEdge.OUTLINE) "3" else "0",
            "sub-shadow-offset" to if (!boxed && style.edge == SubtitleEdge.SHADOW) "2" else "0",
            "sub-margin-y" to ((frame?.bottom ?: style.bottomMargin) * 720).toInt().toString(),
            // Subtitles in the black bars (plain and styled alike), or kept inside the picture.
            "sub-use-margins" to if (style.inBars) "yes" else "no",
            "sub-ass-use-margins" to if (style.inBars) "yes" else "no",
            // My style only: styled (ASS) files in this style too; otherwise they keep their own.
            "sub-ass-override" to if (look == SubtitleLook.MINE) "force" else "yes",
            fontsDir?.let { "sub-fonts-dir" to it },
        )
    }

    private fun fmt(v: Double): String = ((v * 10).toInt() / 10.0).toString()
}
