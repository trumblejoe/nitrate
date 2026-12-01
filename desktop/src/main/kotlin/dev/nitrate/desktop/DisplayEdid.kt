package dev.nitrate.desktop

import dev.nitrate.core.playback.Edid
import dev.nitrate.core.playback.EdidFacts
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The connected displays' EDIDs on a computer, which (unlike most Android TV boxes) every desktop
 * system lets a program read: Windows keeps them in the registry (`reg query`, no admin rights),
 * Linux in DRM's files, macOS in the I/O registry (`ioreg`). Of several displays, the one that
 * says most about HDMI (lip-sync latencies, then sound formats or an HDMI address: a TV or a
 * receiver rather than a plain monitor) is the one to go by.
 */
object DisplayEdid {
    @Volatile private var last: Pair<Long, EdidFacts?>? = null

    /** [read], kept a minute: it runs a system tool on Windows and macOS. */
    fun cached(): EdidFacts? {
        val now = System.currentTimeMillis()
        last?.takeIf { now - it.first < 60_000 }?.let { return it.second }
        return read().also { last = now to it }
    }

    fun read(os: String = System.getProperty("os.name").orEmpty()): EdidFacts? = runCatching {
        val all = when {
            os.startsWith("Windows", ignoreCase = true) -> run("reg", "query", "HKLM\\SYSTEM\\CurrentControlSet\\Enum\\DISPLAY", "/s")?.let(::fromRegistry).orEmpty()
            os.startsWith("Mac", ignoreCase = true) ->
                (run("ioreg", "-lw0", "-r", "-c", "AppleCLCD2")?.let(::fromIoreg).orEmpty() +
                    run("ioreg", "-lw0", "-r", "-c", "IODisplayConnect")?.let(::fromIoreg).orEmpty())
            else -> fromDrm(File("/sys/class/drm"))
        }
        best(all.mapNotNull(Edid::parse))
    }.getOrNull()

    /** Of several displays, the one that says most about HDMI. */
    fun best(displays: List<EdidFacts>): EdidFacts? = displays.maxByOrNull { f ->
        // Lip-sync latencies first, then the most sound formats and channels (a receiver over a stereo TV), then an HDMI address.
        (if (f.videoLatencyMs != null) 1000 else 0) + f.formats.size * 10 + (f.pcmChannels ?: 0) + (if (f.address.isNotEmpty()) 1 else 0)
    }

    /**
     * `reg query …\Enum\DISPLAY /s`: every display Windows has seen, each EDID under its instance's
     * "Device Parameters"; only those connected now have a "Control" key beside it.
     */
    fun fromRegistry(text: String): List<ByteArray> {
        var key = ""
        val connected = mutableSetOf<String>()
        val edids = mutableMapOf<String, ByteArray>()
        for (line in text.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("HKEY_", ignoreCase = true) -> {
                    key = t
                    if (t.endsWith("\\Control", ignoreCase = true)) connected += t.substringBeforeLast('\\').uppercase()
                }
                t.startsWith("EDID", ignoreCase = true) && t.contains("REG_BINARY") && key.endsWith("\\Device Parameters", ignoreCase = true) ->
                    Edid.fromHex(t.substringAfter("REG_BINARY").trim())?.let { edids[key.substringBeforeLast('\\').uppercase()] = it }
            }
        }
        return edids.filterKeys { it in connected }.values.toList()
    }

    /** `ioreg -lw0`: each display's `"EDID" = <hex>` (Apple silicon) or `"IODisplayEDID" = <hex>` (Intel Macs). */
    fun fromIoreg(text: String): List<ByteArray> =
        Regex("\"(?:IODisplay)?EDID\" = <([0-9a-fA-F]+)>").findAll(text).mapNotNull { Edid.fromHex(it.groupValues[1]) }.toList()

    /** DRM's connectors that are connected, each with its `edid` file. */
    fun fromDrm(drm: File): List<ByteArray> = drm.listFiles().orEmpty()
        .filter { it.name.startsWith("card") && it.name.contains('-') && runCatching { File(it, "status").readText().trim() == "connected" }.getOrDefault(false) }
        .mapNotNull { runCatching { File(it, "edid").readBytes() }.getOrNull()?.takeIf { b -> b.size >= 128 } }

    private fun run(vararg command: String): String? = runCatching {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroy(); null } else out
    }.getOrNull()
}
