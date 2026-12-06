package dev.nitrate.core.playback

import kotlin.math.roundToInt

/**
 * Styled (ASS/SSA) subtitles, fansubs above all, are kept as made in the smart look unless their
 * dialogue is hard to read: then only the dialogue's style takes the device's (size, colour, outline
 * or box, typeface), in memory, and every sign, song and effect stays as the file has it. Pure.
 */
object FansubReadability {
    /** One style line of a script, the fields this reads by name. */
    data class AssStyle(val name: String, val fields: Map<String, String>) {
        val fontSize: Double get() = fields["fontsize"]?.toDoubleOrNull() ?: 0.0
        val outline: Double get() = fields["outline"]?.toDoubleOrNull() ?: 0.0
        val shadow: Double get() = fields["shadow"]?.toDoubleOrNull() ?: 0.0
        val borderStyle: Int get() = fields["borderstyle"]?.trim()?.toIntOrNull() ?: 1
        val primary: String get() = fields["primarycolour"] ?: "&H00FFFFFF"
    }

    /** Why a dialogue style is hard to read, or null when it isn't. */
    enum class Problem { SMALL, NO_EDGE, DARK }

    /** Dialogue smaller than this share of the picture's height is hard to read on a TV across a room. */
    const val SMALLEST_SHARE = 0.035

    /** Text colours darker than this relative luminance don't stand out without an edge or box. */
    const val DARKEST = 0.35

    /** The script's height in its own units ([Script Info] PlayResY; 288 when it doesn't say, as libass assumes). */
    fun playResY(script: String): Double =
        Regex("""(?im)^\s*PlayResY\s*:\s*(\d+)""").find(script)?.groupValues?.get(1)?.toDoubleOrNull() ?: 288.0

    /** The script's styles, by name. */
    fun styles(script: String): List<AssStyle> {
        var format: List<String>? = null
        val out = mutableListOf<AssStyle>()
        var inStyles = false
        for (raw in script.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[")) { inStyles = line.lowercase().startsWith("[v4"); continue }
            if (!inStyles) continue
            if (line.startsWith("Format:", ignoreCase = true)) format = line.substringAfter(':').split(',').map { it.trim().lowercase() }
            else if (line.startsWith("Style:", ignoreCase = true) && format != null) {
                val values = line.substringAfter(':').split(',', limit = format.size).map { it.trim() }
                val fields = format.zip(values).toMap()
                out += AssStyle(fields["name"] ?: "", fields)
            }
        }
        return out
    }

    /** The style most Dialogue lines use: the script's dialogue (signs use their own styles, and fewer lines). */
    fun dialogueStyle(script: String): String? {
        val counts = mutableMapOf<String, Int>()
        var format: List<String>? = null
        var inEvents = false
        for (raw in script.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[")) { inEvents = line.equals("[Events]", ignoreCase = true); continue }
            if (!inEvents) continue
            if (line.startsWith("Format:", ignoreCase = true)) format = line.substringAfter(':').split(',').map { it.trim().lowercase() }
            else if (line.startsWith("Dialogue:", ignoreCase = true) && format != null) {
                val values = line.substringAfter(':').split(',', limit = format.size)
                val style = values.getOrNull(format.indexOf("style"))?.trim()?.removePrefix("*") ?: continue
                counts[style] = (counts[style] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }?.key
    }

    /** What makes [script]'s dialogue hard to read (empty when it reads well). */
    fun problems(script: String): Set<Problem> {
        val name = dialogueStyle(script) ?: return emptySet()
        val style = styles(script).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return emptySet()
        val out = mutableSetOf<Problem>()
        if (style.fontSize / playResY(script) < SMALLEST_SHARE) out += Problem.SMALL
        val boxed = style.borderStyle == 3
        if (!boxed && style.outline <= 0.0 && style.shadow <= 0.0) out += Problem.NO_EDGE
        val (r, g, b) = rgb(style.primary)
        if (!boxed && ShowLook.luminance(r, g, b) < DARKEST) out += Problem.DARK
        return out
    }

    /**
     * [script] with its dialogue style redrawn in the device's [style] (size, colour, edge or box, and
     * [font] when given), everything else exactly as the file has it. Unchanged when the dialogue
     * can't be found.
     */
    fun restyleDialogue(script: String, style: SubtitleStyle, font: SubtitleFont?): String {
        val name = dialogueStyle(script) ?: return script
        val height = playResY(script)
        var format: List<String>? = null
        var inStyles = false
        return script.lineSequence().joinToString("\n") { raw ->
            val line = raw.trim()
            if (line.startsWith("[")) { inStyles = line.lowercase().startsWith("[v4"); return@joinToString raw }
            if (!inStyles) return@joinToString raw
            if (line.startsWith("Format:", ignoreCase = true)) { format = line.substringAfter(':').split(',').map { it.trim().lowercase() }; return@joinToString raw }
            val f = format
            if (!line.startsWith("Style:", ignoreCase = true) || f == null) return@joinToString raw
            val values = line.substringAfter(':').split(',', limit = f.size).map { it.trim() }.toMutableList()
            if (values.getOrNull(f.indexOf("name"))?.equals(name, ignoreCase = true) != true) return@joinToString raw
            fun set(field: String, value: String) { val i = f.indexOf(field); if (i in values.indices) values[i] = value }
            set("fontsize", (height * SmartSubtitles.SMART_TEXT_SHARE * style.scale).roundToInt().toString())
            set("primarycolour", SmartSubtitles.assColour(style.textColor))
            if (font != null && font != SubtitleFont.AUTO) set("fontname", font.family)
            when {
                style.background != SubtitleBackground.NONE -> {
                    set("borderstyle", "3"); set("outline", (height * 0.006).roundToInt().coerceAtLeast(1).toString()); set("shadow", "0")
                    set("outlinecolour", SmartSubtitles.assColour(if (style.background == SubtitleBackground.SOLID) 0xFF000000L else 0x99000000L))
                }
                style.edge == SubtitleEdge.SHADOW -> { set("borderstyle", "1"); set("outline", "0"); set("shadow", (height * 0.003).roundToInt().coerceAtLeast(1).toString()) }
                else -> {
                // An outline with a slight shadow, as the smart looks draw dialogue, in the script's own units.
                val unit = height / SmartSubtitles.PLAY_RES_Y
                set("borderstyle", "1"); set("outline", SmartSubtitles.number(maxOf(1.0, SmartSubtitles.SMART_OUTLINE * unit)))
                set("shadow", SmartSubtitles.number(SmartSubtitles.SMART_SHADOW * unit)); set("outlinecolour", "&H00000000")
            }
            }
            "Style: " + values.joinToString(",")
        }
    }

    /**
     * The script to draw for a styled track in [look]: the file's own for [SubtitleLook.FILE] (and
     * [SubtitleLook.SMART] when its dialogue reads well), its dialogue restyled in the device's
     * [style] for [SubtitleLook.SMART] when hard to read and always for [SubtitleLook.SMART_MINE].
     * [SubtitleLook.MINE] doesn't come here: every line is drawn alike, as before.
     */
    fun forLook(script: String, look: SubtitleLook, style: SubtitleStyle): String = when (look) {
        SubtitleLook.SMART -> if (problems(script).isEmpty()) script else restyleDialogue(script, style, style.font)
        SubtitleLook.SMART_MINE -> restyleDialogue(script, style, if (style.font == SubtitleFont.AUTO) SubtitleFont.SANS else style.font)
        else -> script
    }

    /** The red, green and blue of an ASS colour (&HAABBGGRR or &HBBGGRR). */
    internal fun rgb(ass: String): Triple<Int, Int, Int> {
        val hex = ass.trim().removePrefix("&H").removePrefix("&h").removeSuffix("&").padStart(8, '0').takeLast(8)
        val v = hex.toLongOrNull(16) ?: 0xFFFFFFL
        return Triple((v and 0xFF).toInt(), ((v shr 8) and 0xFF).toInt(), ((v shr 16) and 0xFF).toInt())
    }
}
