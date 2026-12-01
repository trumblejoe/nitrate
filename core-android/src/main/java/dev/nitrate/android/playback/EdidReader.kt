package dev.nitrate.android.playback

import dev.nitrate.core.playback.Edid
import dev.nitrate.core.playback.EdidFacts
import java.io.File
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.debounce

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

    /**
     * Each time the HDMI setup may have changed: Android's HDMI audio plug broadcast (a device
     * plugged in or out, a receiver switching inputs, its formats changing) and display changes (a
     * TV turning on or off, another mode), settled for a moment so a burst counts once. Counts from
     * 0 at once, so a reader also reads at the start.
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun changes(context: android.content.Context): kotlinx.coroutines.flow.Flow<Int> {
        val app = context.applicationContext
        return kotlinx.coroutines.flow.callbackFlow {
            var n = 0
            trySend(n)
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { trySend(++n) }
            }
            androidx.core.content.ContextCompat.registerReceiver(
                app, receiver, android.content.IntentFilter(android.media.AudioManager.ACTION_HDMI_AUDIO_PLUG), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            val displays = app.getSystemService(android.hardware.display.DisplayManager::class.java)
            val listener = object : android.hardware.display.DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) { trySend(++n) }
                override fun onDisplayRemoved(id: Int) { trySend(++n) }
                override fun onDisplayChanged(id: Int) { trySend(++n) }
            }
            displays?.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
            awaitClose {
                runCatching { app.unregisterReceiver(receiver) }
                displays?.unregisterDisplayListener(listener)
            }
        }.debounce(1_500)
    }

    fun read(): EdidFacts? = (FILES.map(::File) + drmConnectors()).distinct().firstNotNullOfOrNull { f ->
        runCatching {
            if (!f.canRead()) return@runCatching null
            val bytes = f.readBytes()
            Edid.parse(bytes) ?: Edid.fromHex(String(bytes, Charsets.US_ASCII))?.let(Edid::parse)
        }.getOrNull()
    }
}
