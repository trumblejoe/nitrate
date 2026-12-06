package dev.nitrate.mobile.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Properties
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.desktop_player_settings_software
import dev.nitrate.mobile.ui.res.desktop_player_settings_software_detail
import dev.nitrate.mobile.ui.res.desktop_player_settings_window
import dev.nitrate.mobile.ui.res.desktop_player_settings_window_detail
import org.jetbrains.compose.resources.StringResource

/**
 * How mpv shows the picture: not a choice, each system has one ([DesktopPlayerSettings.output]).
 * Windows embeds mpv's own window (the GPU end to end, HDR out); elsewhere Nitrate draws the frames.
 */
enum class VideoOutput(val label: StringResource, val detail: StringResource) {
    /** mpv draws into a native window inside Nitrate's (the GPU end to end: HDR, any size); Windows' default. */
    WINDOW(Res.string.desktop_player_settings_window, Res.string.desktop_player_settings_window_detail),

    /** mpv draws each frame into memory and Nitrate shows it (works everywhere, costs CPU at 4K, no HDR output). */
    SOFTWARE(Res.string.desktop_player_settings_software, Res.string.desktop_player_settings_software_detail),
}

/**
 * The desktop player's own choices, kept on this PC only (playback settings are per device and
 * never synced): which codecs go to a receiver untouched (off by default), hardware decoding, the
 * volume and the media overlay. A small properties file in the app's data folder.
 */
class DesktopPlayerSettings private constructor(private val file: File) {
    data class Values(
        /** Codecs bitstreamed to a receiver (mpv's audio-spdif): a subset of DesktopPlayback.BITSTREAM_CODECS. */
        val bitstream: Set<String> = emptySet(),
        /** GPU decoding where the PC has it (mpv's hwdec=auto-safe); off decodes on the CPU. */
        val hardwareDecoding: Boolean = true,
        /** Volume 0–130 (mpv's scale), kept between plays. */
        val volume: Int = 100,
        /** What's playing in Windows' media overlay, and the keyboard's media keys reaching the player. */
        val mediaOverlay: Boolean = true,
    )

    private val _values = MutableStateFlow(load())
    val values: StateFlow<Values> = _values

    val bitstream: Set<String> get() = _values.value.bitstream

    @Synchronized
    fun update(change: (Values) -> Values) {
        val v = change(_values.value)
        _values.value = v
        runCatching {
            file.parentFile?.mkdirs()
            Properties().apply {
                setProperty("bitstream", v.bitstream.sorted().joinToString(","))
                setProperty("hwdec", v.hardwareDecoding.toString())
                setProperty("volume", v.volume.toString())
                setProperty("mediaOverlay", v.mediaOverlay.toString())
            }.let { p -> file.outputStream().use { p.store(it, "Nitrate desktop player (this PC only)") } }
        }
    }

    private fun load(): Values {
        val p = Properties()
        runCatching { file.inputStream().use { p.load(it) } }
        val d = Values()
        return Values(
            bitstream = p.getProperty("bitstream")?.split(',')?.map { it.trim() }?.filter { it in dev.nitrate.core.playback.DesktopPlayback.BITSTREAM_CODECS }?.toSet() ?: d.bitstream,
            hardwareDecoding = p.getProperty("hwdec")?.toBooleanStrictOrNull() ?: d.hardwareDecoding,
            volume = p.getProperty("volume")?.toIntOrNull()?.coerceIn(0, 130) ?: d.volume,
            mediaOverlay = p.getProperty("mediaOverlay")?.toBooleanStrictOrNull() ?: d.mediaOverlay,
        )
    }

    companion object {
        private val opened = mutableMapOf<String, DesktopPlayerSettings>()

        /** The settings kept in [dataDir] (one instance per folder per run). */
        @Synchronized
        fun shared(dataDir: String): DesktopPlayerSettings = opened.getOrPut(dataDir) { DesktopPlayerSettings(File(dataDir, "player.properties")) }

        /**
         * The picture on this system: Windows embeds mpv's own window (HDR out; the controls in
         * the player's overlay window); elsewhere Nitrate draws the frames (no native window handle
         * to share reliably). Not a setting: one way per system, so every report is about the same one.
         */
        val output: VideoOutput =
            if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) VideoOutput.WINDOW else VideoOutput.SOFTWARE
    }
}
