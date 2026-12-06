package dev.nitrate.core.playback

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
data class SheetLine(val group: String, val name: String, val value: String)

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
     * changed, then both readings' raw facts. No names of people, accounts or titles: only the
     * screen's and the devices' own.
     */
    fun log(kept: ScreenSheet?, app: String, device: String): String = buildString {
        appendLine("Nitrate $app screen sheet, ${device.ifBlank { "this device" }}")
        appendLine("Now: $label (at $atMs)" + (kept?.let { " · kept: ${it.label} (at ${it.atMs})" } ?: " · nothing kept"))
        appendLine()
        var group = ""
        compare(kept).forEach { r ->
            if (r.group != group) { group = r.group; appendLine("== $group ==") }
            append("${r.name}: ${r.now.ifEmpty { "-" }}")
            if (kept != null) append("  |  kept: ${r.kept?.ifEmpty { "-" } ?: "-"}" + if (r.changed) "  [CHANGED]" else "")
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

    /** Each line now beside the kept one's ("" where a line is only in one), and whether they differ. */
    fun compare(kept: ScreenSheet?): List<Compared> {
        val old = kept?.lines.orEmpty().associateBy { it.group to it.name }
        val keys = (lines.map { it.group to it.name } + old.keys).distinct()
        val now = lines.associateBy { it.group to it.name }
        return keys.map { k ->
            val n = now[k]?.value.orEmpty()
            val o = old[k]?.value
            Compared(k.first, k.second, n, o, kept != null && o != n)
        }
    }

    data class Compared(val group: String, val name: String, val now: String, val kept: String?, val changed: Boolean)

    companion object {
        const val AT_THE_OTHER_END = "At the other end"
        const val PICTURE = "Picture"
        const val HDR = "HDR"
        const val SOUND = "Sound"

        /** EDID maker ids of common TVs and receivers, by name. */
        private val MAKERS = mapOf(
            "GSM" to "LG", "SAM" to "Samsung", "SNY" to "Sony", "TSB" to "Toshiba", "HEC" to "Hisense", "VIZ" to "Vizio",
            "TCL" to "TCL", "PHL" to "Philips", "PNS" to "Panasonic", "SHP" to "Sharp", "DON" to "Denon", "MJI" to "Marantz",
            "YMH" to "Yamaha", "ONK" to "Onkyo", "PIO" to "Pioneer", "ITG" to "Integra", "ANT" to "Anthem", "BNQ" to "BenQ",
            "EPS" to "Epson", "ACR" to "Acer", "DEL" to "Dell", "AUS" to "Asus", "HWP" to "HP", "MEI" to "Panasonic",
        )

        /** "HDR10" from the HDMI report's Jellyfin names. */
        private fun hdrName(id: String) = when (id) {
            "HDR10" -> "HDR10"
            "HLG" -> "HLG"
            "DOVI" -> "Dolby Vision"
            "HDR10Plus" -> "HDR10+"
            else -> id
        }

        private fun mode(w: Int, h: Int, hz: Float) = "${w}×$h at ${kotlin.math.round(hz).toInt()} Hz"

        fun of(label: String, atMs: Long, display: DisplaySeen?, report: EdidFacts?, output: SoundOutput?, boxModel: String = ""): ScreenSheet {
            // Fire OS names the HDMI output after the box itself ("AFTKRT"): that's not the device at the other end.
            val ownName = { n: String? -> n?.takeIf { it.isNotBlank() && !(boxModel.isNotBlank() && it.equals(boxModel, ignoreCase = true)) } }
            val lines = buildList {
                fun add(group: String, name: String, value: String) = add(SheetLine(group, name, value))
                // Who's at the other end, and where the box sits.
                add(
                    AT_THE_OTHER_END, "Device",
                    ownName(report?.name) ?: ownName(output?.name)
                        ?: if (output?.name?.isNotBlank() == true) "Not named (this box shows its own model, ${output.name})" else "Not named",
                )
                report?.maker?.takeIf { it.isNotBlank() }?.let { add(AT_THE_OTHER_END, "Maker", MAKERS[it.uppercase()] ?: it) }
                report?.address?.takeIf { it.isNotBlank() }?.let { a ->
                    add(
                        AT_THE_OTHER_END, "Plugged into",
                        when (WiringDetect.depth(a)) {
                            1 -> "the TV's input ${a.substringBefore('.')}"
                            null -> "not reported"
                            else -> "a device in front of the TV (input ${a.split('.').getOrNull(1) ?: "?"} of it)"
                        },
                    )
                }
                // The picture.
                if (display != null) {
                    add(PICTURE, "Now", mode(display.width, display.height, display.hz))
                    add(PICTURE, "Largest it takes", mode(display.maxWidth, display.maxHeight, display.maxHz))
                }
                // HDR: what Android acts on, then the HDMI report's own list.
                add(HDR, "HDR the box will send", display?.hdr?.sorted()?.joinToString(", ")?.ifEmpty { "None: HDR goes out as ordinary picture" } ?: "Not known")
                if (report != null) {
                    add(HDR, "HDR the HDMI report lists", report.hdr.map(::hdrName).sorted().joinToString(", ").ifEmpty { "None" })
                    report.hdrMaxNits?.let { add(HDR, "Peak brightness", "$it nits") }
                }
                // Sound.
                if (output != null) {
                    add(SOUND, "Sound goes to", (ownName(output.name) ?: "HDMI") + (output.maxChannels?.let { " · up to $it channels" } ?: ""))
                    add(SOUND, "Untouched audio it takes", output.claims.map(AvSync::outputLabel).map { it.removeSuffix(" untouched") }.distinct().joinToString(", ").ifEmpty { "None: everything is decoded here" })
                }
                if (report != null) {
                    report.speakerLayout?.let { add(SOUND, "Speakers it lists", it.label) }
                    if (report.videoLatencyMs != null || report.audioLatencyMs != null) {
                        add(SOUND, "Delay it reports", listOfNotNull(report.videoLatencyMs?.let { "picture $it ms" }, report.audioLatencyMs?.let { "audio $it ms" }).joinToString(", "))
                    }
                } else {
                    add(AT_THE_OTHER_END, "HDMI report", "This box does not let apps read it: Android's view only")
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
