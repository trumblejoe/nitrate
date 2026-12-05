package dev.nitrate.mobile.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Properties

/** How mpv shows the picture on the desktop. */
enum class VideoOutput(val label: String, val detail: String) {
    /** mpv draws into a native window inside Nitrate's (the GPU end to end: HDR, any size); Windows' default. */
    WINDOW("In its own window", "Full GPU path, HDR on HDR screens"),

    /** mpv draws each frame into memory and Nitrate shows it (works everywhere, costs CPU at 4K, no HDR output). */
    SOFTWARE("Drawn by Nitrate", "Works everywhere; heavier at 4K, SDR only"),
}

/**
 * How Compose draws Nitrate's window (Skia's `skiko.renderApi`, read once at start): the graphics
 * card through Windows' Direct3D (the default), the graphics card through OpenGL, or the processor
 * alone. A PC whose graphics driver crashes in Skia's drawing ([DrawingCrash]) can leave the card out.
 */
enum class WindowDrawing(val label: String, val detail: String, val renderApi: String?) {
    GRAPHICS_CARD("Graphics card", "Direct3D on Windows: the fastest", null),
    OPENGL("OpenGL", "The graphics card another way, for drivers that crash with Direct3D", "OPENGL"),
    PROCESSOR("Processor only", "Never the graphics card: steady on any PC, a little slower", "SOFTWARE"),
}

/**
 * The desktop player's own choices, kept on this PC only (playback settings are per device and
 * never synced): which codecs go to a receiver untouched (off by default), how the picture is
 * shown, and hardware decoding. A small properties file in the app's data folder.
 */
class DesktopPlayerSettings private constructor(private val file: File) {
    data class Values(
        /** Codecs bitstreamed to a receiver (mpv's audio-spdif): a subset of DesktopPlayback.BITSTREAM_CODECS. */
        val bitstream: Set<String> = emptySet(),
        val output: VideoOutput = defaultOutput(),
        /** GPU decoding where the PC has it (mpv's hwdec=auto-safe); off decodes on the CPU. */
        val hardwareDecoding: Boolean = true,
        /** Volume 0–130 (mpv's scale), kept between plays. */
        val volume: Int = 100,
        /** What's playing in Windows' media overlay, and the keyboard's media keys reaching the player. */
        val mediaOverlay: Boolean = true,
        /** How the window is drawn, from the next start. */
        val windowDrawing: WindowDrawing = WindowDrawing.GRAPHICS_CARD,
    )

    /** What's saved; [values] is it with this run's own changes ([forThisRun]) on top. */
    private var saved = load()
    private var thisRun: (Values) -> Values = { it }
    private val _values = MutableStateFlow(saved)
    val values: StateFlow<Values> = _values

    val bitstream: Set<String> get() = _values.value.bitstream

    /** Changes the values for this run only, saving nothing (safe mode, [StartGuard], [DrawingCrash]); kept on top of later [update]s. */
    @Synchronized
    fun forThisRun(change: (Values) -> Values) {
        val before = thisRun
        thisRun = { change(before(it)) }
        _values.value = thisRun(saved)
    }

    /**
     * Changes and saves the values. A change made for this run only ([forThisRun]) is never saved
     * by it, and the person's own change wins over it this run too (it goes on top of it).
     */
    @Synchronized
    fun update(change: (Values) -> Values) {
        val v = change(saved)
        saved = v
        val before = thisRun
        thisRun = { change(before(it)) }
        _values.value = thisRun(v)
        runCatching {
            file.parentFile?.mkdirs()
            Properties().apply {
                setProperty("bitstream", v.bitstream.sorted().joinToString(","))
                setProperty("output", v.output.name)
                setProperty("hwdec", v.hardwareDecoding.toString())
                setProperty("volume", v.volume.toString())
                setProperty("mediaOverlay", v.mediaOverlay.toString())
                setProperty("windowDrawing", v.windowDrawing.name)
            }.let { p -> file.outputStream().use { p.store(it, "Nitrate desktop player (this PC only)") } }
        }
    }

    private fun load(): Values {
        val p = Properties()
        runCatching { file.inputStream().use { p.load(it) } }
        val d = Values()
        return Values(
            bitstream = p.getProperty("bitstream")?.split(',')?.map { it.trim() }?.filter { it in dev.nitrate.core.playback.DesktopPlayback.BITSTREAM_CODECS }?.toSet() ?: d.bitstream,
            output = p.getProperty("output")?.let { n -> VideoOutput.entries.firstOrNull { it.name == n } } ?: d.output,
            hardwareDecoding = p.getProperty("hwdec")?.toBooleanStrictOrNull() ?: d.hardwareDecoding,
            volume = p.getProperty("volume")?.toIntOrNull()?.coerceIn(0, 130) ?: d.volume,
            mediaOverlay = p.getProperty("mediaOverlay")?.toBooleanStrictOrNull() ?: d.mediaOverlay,
            windowDrawing = p.getProperty("windowDrawing")?.let { n -> WindowDrawing.entries.firstOrNull { it.name == n } } ?: d.windowDrawing,
        )
    }

    companion object {
        private val opened = mutableMapOf<String, DesktopPlayerSettings>()

        /** The settings kept in [dataDir] (one instance per folder per run). */
        @Synchronized
        fun shared(dataDir: String): DesktopPlayerSettings = opened.getOrPut(dataDir) { DesktopPlayerSettings(File(dataDir, "player.properties")) }

        /**
         * Whether this run can show the own-window picture: its controls sit over mpv's window only
         * when popups are windows of their own, which `main()` decides once at start
         * (`compose.layers.type=WINDOW`, set when the picture was own-window then).
         */
        val ownWindowThisRun: Boolean get() = System.getProperty("compose.layers.type") == "WINDOW"

        /** The picture this run plays with: the chosen one, except own-window when this run can't show its controls ([ownWindowThisRun]). */
        fun outputThisRun(chosen: VideoOutput): VideoOutput =
            if (chosen == VideoOutput.WINDOW && !ownWindowThisRun) VideoOutput.SOFTWARE else chosen

        /** Starts Nitrate again (the installed app; null when it can't, as when run from Gradle), then this one closes. */
        fun restart(): Boolean {
            val exe = System.getProperty("jpackage.app-path") ?: return false
            return runCatching { ProcessBuilder(exe).start() }.isSuccess.also { if (it) kotlin.system.exitProcess(0) }
        }

        /** Windows embeds mpv's window; elsewhere Nitrate draws the frames (no native window handle to share reliably). */
        fun defaultOutput(): VideoOutput =
            if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) VideoOutput.WINDOW else VideoOutput.SOFTWARE
    }
}
