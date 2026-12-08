package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/** What Android says of the screen the box is plugged into: the mode now, the largest it takes, the HDR kinds. */
data class DisplaySeen(
    val width: Int,
    val height: Int,
    val hz: Float,
    val maxWidth: Int = width,
    val maxHeight: Int = height,
    val maxHz: Float = hz,
    /** "HDR10", "HLG", "Dolby Vision", "HDR10+". */
    val hdr: Set<String> = emptySet(),
    /** Every mode Android lists ("3840×2160 at 60 Hz"), for the log. */
    val modes: List<String> = emptyList(),
    /** It lists a 24 Hz (or 23.976) mode, so films can play at their own rate; null: not known. */
    val filmRate: Boolean? = null,
)


/** One line of the sheet: what it's about and what the screen says. */
@Serializable
data class SheetLine(val group: Words, val name: Words, val value: Words)

/**
 * What the screen (through whatever sits between) tells the box it takes, in plain lines: who's at
 * the other end, the picture, HDR and sound, from Android's view ([DisplaySeen], the sound output)
 * and the HDMI report itself where the box lets apps read it ([EdidFacts]). One can be kept
 * ([PlaybackSettings.sheetKept], with a label such as "Box → receiver → TV") and compared with the
 * reading now, after a cable, input or setting change, line by line.
 */
@Serializable
data class ScreenSheet(
    val label: String,
    val atMs: Long,
    val lines: List<SheetLine>,
    /** The raw facts behind the lines (every mode, the HDMI report's fields, the sound claims), for the log only. */
    val raw: List<String> = emptyList(),
) {
    /**
     * The comparison as a log for the server (Dashboard → Logs): each line now and kept, what
     * changed, then both readings' raw facts, the lines put into words by [say]. No names of
     * people, accounts or titles: only the screen's and the devices' own.
     */
    suspend fun log(kept: ScreenSheet?, app: String, device: String, say: suspend (Words) -> String): String {
        val rows = compare(kept).map { r -> listOf(say(r.group), say(r.name), say(r.now), r.kept?.let { say(it) }, r.changed) }
        return buildString {
            appendLine("Nitrate $app screen sheet, ${device.ifBlank { "this device" }}")
            appendLine("Now: $label (at $atMs)" + (kept?.let { " · kept: ${it.label} (at ${it.atMs})" } ?: " · nothing kept"))
            appendLine()
            var group = ""
            rows.forEach { (g, name, now, old, changed) ->
                if (g != group) { group = g as String; appendLine("== $group ==") }
                append("$name: ${(now as String).ifEmpty { "-" }}")
                if (kept != null) append("  |  kept: ${(old as String?)?.ifEmpty { "-" } ?: "-"}" + if (changed == true) "  [CHANGED]" else "")
                appendLine()
            }
            appendLine()
            appendLine("== Raw now ==")
            raw.forEach { appendLine(it) }
            if (kept != null) {
                appendLine()
                appendLine("== Raw kept ==")
                kept.raw.forEach { appendLine(it) }
            }
        }
    }

    /** Each line now beside the kept one's ([Words.NONE] where a line is only in one), and whether they differ. */
    fun compare(kept: ScreenSheet?): List<Compared> {
        val old = kept?.lines.orEmpty().associateBy { it.group to it.name }
        val keys = (lines.map { it.group to it.name } + old.keys).distinct()
        val now = lines.associateBy { it.group to it.name }
        return keys.map { k ->
            val n = now[k]?.value ?: Words.NONE
            val o = old[k]?.value
            Compared(k.first, k.second, n, o, kept != null && o != n)
        }
    }

    data class Compared(val group: Words, val name: Words, val now: Words, val kept: Words?, val changed: Boolean)

    companion object {
        val AT_THE_OTHER_END = words("sheet_group_other_end")
        val PICTURE = words("sheet_group_picture")
        val HDR = words("sheet_group_hdr")
        val SOUND = words("sheet_group_sound")

        /** EDID maker ids of common TVs and receivers, by name. */
        private val MAKERS = mapOf(
            "GSM" to "LG", "SAM" to "Samsung", "SNY" to "Sony", "TSB" to "Toshiba", "HEC" to "Hisense", "VIZ" to "Vizio",
            "TCL" to "TCL", "PHL" to "Philips", "PNS" to "Panasonic", "SHP" to "Sharp", "DON" to "Denon", "MJI" to "Marantz",
            "YMH" to "Yamaha", "ONK" to "Onkyo", "PIO" to "Pioneer", "ITG" to "Integra", "ANT" to "Anthem", "BNQ" to "BenQ",
            "EPS" to "Epson", "ACR" to "Acer", "DEL" to "Dell", "AUS" to "Asus", "HWP" to "HP", "MEI" to "Panasonic",
        )

        /** "HDR10" from the HDMI report's Jellyfin names (brand names, the same in every language). */
        private fun hdrName(id: String) = when (id) {
            "HDR10" -> "HDR10"
            "HLG" -> "HLG"
            "DOVI" -> "Dolby Vision"
            "HDR10Plus" -> "HDR10+"
            else -> id
        }

        private fun mode(w: Int, h: Int, hz: Float) = words("sheet_mode", w, h, kotlin.math.round(hz).toInt())

        /** Names as a list in a line ("HDR10, HLG"). */
        private fun names(items: List<Any>) = items.joinedAll(words("words_comma"))

        fun of(label: String, atMs: Long, display: DisplaySeen?, report: EdidFacts?, output: SoundOutput?, boxModel: String = ""): ScreenSheet {
            // Fire OS names the HDMI output after the box itself ("AFTKRT"): that's not the device at the other end.
            val ownName = { n: String? -> n?.takeIf { it.isNotBlank() && !(boxModel.isNotBlank() && it.equals(boxModel, ignoreCase = true)) } }
            val lines = buildList {
                fun add(group: Words, name: Words, value: Words) = add(SheetLine(group, name, value))
                // Who's at the other end, and where the box sits.
                add(
                    AT_THE_OTHER_END, words("sheet_device"),
                    (ownName(report?.name) ?: ownName(output?.name))?.let { Words.plain(it) }
                        ?: if (output?.name?.isNotBlank() == true) words("sheet_device_own_model", output.name) else words("sheet_device_not_named"),
                )
                report?.maker?.takeIf { it.isNotBlank() }?.let { add(AT_THE_OTHER_END, words("sheet_maker"), Words.plain(MAKERS[it.uppercase()] ?: it)) }
                report?.address?.takeIf { it.isNotBlank() }?.let { a ->
                    add(
                        AT_THE_OTHER_END, words("sheet_plugged_into"),
                        when (WiringDetect.depth(a)) {
                            1 -> words("sheet_plugged_tv", a.substringBefore('.'))
                            null -> words("sheet_not_reported")
                            else -> words("sheet_plugged_device", a.split('.').getOrNull(1) ?: "?")
                        },
                    )
                }
                // The picture.
                if (display != null) {
                    add(PICTURE, words("sheet_now"), mode(display.width, display.height, display.hz))
                    add(PICTURE, words("sheet_largest"), mode(display.maxWidth, display.maxHeight, display.maxHz))
                }
                // HDR: what Android acts on, then the HDMI report's own list.
                add(
                    HDR, words("sheet_hdr_sent"),
                    display?.hdr?.sorted()?.let { if (it.isEmpty()) words("sheet_hdr_none_sent") else names(it) } ?: words("sheet_not_known"),
                )
                if (report != null) {
                    add(HDR, words("sheet_hdr_listed"), report.hdr.map(::hdrName).sorted().let { if (it.isEmpty()) words("sheet_none") else names(it) })
                    report.hdrMaxNits?.let { add(HDR, words("sheet_peak"), words("sheet_nits", it)) }
                }
                // Sound.
                if (output != null) {
                    val to = ownName(output.name)?.let { Words.plain(it) } ?: Words.plain("HDMI")
                    add(SOUND, words("sheet_sound_to"), output.maxChannels?.let { words("sheet_sound_to_channels", to, it) } ?: to)
                    val untouched = output.claims.map(AvSync::outputLabel).map { it.removeSuffix(" untouched") }.distinct()
                    add(SOUND, words("sheet_untouched"), if (untouched.isEmpty()) words("sheet_untouched_none") else names(untouched))
                }
                if (report != null) {
                    report.speakerLayout?.let { add(SOUND, words("sheet_speakers"), it.label) }
                    if (report.videoLatencyMs != null || report.audioLatencyMs != null) {
                        add(
                            SOUND, words("sheet_delay"),
                            listOfNotNull(report.videoLatencyMs?.let { words("sheet_delay_picture", it) }, report.audioLatencyMs?.let { words("sheet_delay_audio", it) }).joined(words("words_comma")),
                        )
                    }
                } else {
                    add(AT_THE_OTHER_END, words("sheet_hdmi_report"), words("sheet_hdmi_unreadable"))
                }
            }
            val raw = buildList {
                display?.let { d ->
                    add("Android display: ${d.width}x${d.height} @ ${d.hz} Hz · HDR ${d.hdr.sorted().ifEmpty { listOf("none") }.joinToString(",")}")
                    d.modes.forEach { add("Android mode: $it") }
                } ?: add("Android display: not read")
                output?.let { o -> add("Sound output: ${o.kind} '${o.name}' max ${o.maxChannels ?: "?"} ch · untouched ${o.claims.ifEmpty { listOf("none") }.joinToString(",")}") } ?: add("Sound output: not read")
                report?.let { r -> add("HDMI report: $r") } ?: add("HDMI report: not readable on this box")
            }
            return ScreenSheet(label, atMs, lines, raw)
        }
    }
}
