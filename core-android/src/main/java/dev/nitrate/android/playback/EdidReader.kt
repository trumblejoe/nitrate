package dev.nitrate.android.playback

import dev.nitrate.core.playback.Edid
import dev.nitrate.core.playback.EdidFacts
import java.io.File

/**
 * The HDMI device's EDID where this box leaves it readable. Android gives apps no way to it, but
 * some boxes keep it in a system file anyone may read (DRM's connector file on many, Amlogic's
 * own as hex text). Most retail boxes (Fire TV, Chromecast) don't: then this answers null and
 * nothing changes. Read when asked, never kept: plugging in another device changes it.
 */
object EdidReader {
    /** Where boxes keep it, binary or hex text. */
    private val FILES = listOf(
        "/sys/class/amhdmitx/amhdmitx0/rawedid",
        "/sys/devices/virtual/amhdmitx/amhdmitx0/rawedid",
        "/sys/class/drm/card0-HDMI-A-1/edid",
        "/sys/class/drm/card1-HDMI-A-1/edid",
    )

    /** The DRM connectors that are HDMI and connected, for boxes that number them otherwise. */
    private fun drmConnectors(): List<File> = runCatching {
        File("/sys/class/drm").listFiles().orEmpty()
            .filter { it.name.contains("HDMI", ignoreCase = true) && runCatching { File(it, "status").readText().trim() == "connected" }.getOrDefault(false) }
            .map { File(it, "edid") }
    }.getOrDefault(emptyList())

    fun read(): EdidFacts? = (FILES.map(::File) + drmConnectors()).distinct().firstNotNullOfOrNull { f ->
        runCatching {
            if (!f.canRead()) return@runCatching null
            val bytes = f.readBytes()
            Edid.parse(bytes) ?: Edid.fromHex(String(bytes, Charsets.US_ASCII))?.let(Edid::parse)
        }.getOrNull()
    }
}
