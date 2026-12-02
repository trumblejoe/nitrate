package dev.nitrate.desktop

import com.sun.jna.Native
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import dev.nitrate.core.playback.DisplayMode
import dev.nitrate.mobile.ui.DisplayModeSwitcher

/**
 * The main display's modes on Windows, through user32's `EnumDisplaySettingsW` and
 * `ChangeDisplaySettingsExW` (Nitrate's own JNA declarations from the Windows SDK's headers). A
 * change is made for this session only (no `CDS_UPDATEREGISTRY`), so Windows' own mode comes back
 * at sign-in whatever happens.
 */
class WindowsDisplayModes : DisplayModeSwitcher {
    /** DEVMODEW, 220 bytes, the display fields only named (the printer ones kept as padding). */
    @Structure.FieldOrder(
        "dmDeviceName", "dmSpecVersion", "dmDriverVersion", "dmSize", "dmDriverExtra", "dmFields",
        "dmPositionX", "dmPositionY", "dmDisplayOrientation", "dmDisplayFixedOutput",
        "dmColor", "dmDuplex", "dmYResolution", "dmTTOption", "dmCollate", "dmFormName",
        "dmLogPixels", "dmBitsPerPel", "dmPelsWidth", "dmPelsHeight", "dmDisplayFlags", "dmDisplayFrequency",
        "dmICMMethod", "dmICMIntent", "dmMediaType", "dmDitherType", "dmReserved1", "dmReserved2", "dmPanningWidth", "dmPanningHeight",
    )
    class DevMode : Structure() {
        @JvmField var dmDeviceName = CharArray(32)
        @JvmField var dmSpecVersion: Short = 0
        @JvmField var dmDriverVersion: Short = 0
        @JvmField var dmSize: Short = 0
        @JvmField var dmDriverExtra: Short = 0
        @JvmField var dmFields: Int = 0
        @JvmField var dmPositionX: Int = 0
        @JvmField var dmPositionY: Int = 0
        @JvmField var dmDisplayOrientation: Int = 0
        @JvmField var dmDisplayFixedOutput: Int = 0
        @JvmField var dmColor: Short = 0
        @JvmField var dmDuplex: Short = 0
        @JvmField var dmYResolution: Short = 0
        @JvmField var dmTTOption: Short = 0
        @JvmField var dmCollate: Short = 0
        @JvmField var dmFormName = CharArray(32)
        @JvmField var dmLogPixels: Short = 0
        @JvmField var dmBitsPerPel: Int = 0
        @JvmField var dmPelsWidth: Int = 0
        @JvmField var dmPelsHeight: Int = 0
        @JvmField var dmDisplayFlags: Int = 0
        @JvmField var dmDisplayFrequency: Int = 0
        @JvmField var dmICMMethod: Int = 0
        @JvmField var dmICMIntent: Int = 0
        @JvmField var dmMediaType: Int = 0
        @JvmField var dmDitherType: Int = 0
        @JvmField var dmReserved1: Int = 0
        @JvmField var dmReserved2: Int = 0
        @JvmField var dmPanningWidth: Int = 0
        @JvmField var dmPanningHeight: Int = 0

        init {
            dmSize = size().toShort()
        }
    }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun EnumDisplaySettingsW(device: String?, mode: Int, devMode: DevMode): Boolean
        fun ChangeDisplaySettingsExW(device: String?, devMode: DevMode?, hwnd: com.sun.jna.Pointer?, flags: Int, param: com.sun.jna.Pointer?): Int
    }

    private val user32: User32? by lazy { runCatching { Native.load("user32", User32::class.java, W32APIOptions.UNICODE_OPTIONS) }.getOrNull() }

    /** Every mode at the current size and colour depth, numbered by Windows' own index. */
    override fun modes(): List<DisplayMode> {
        val u = user32 ?: return emptyList()
        val now = current() ?: return emptyList()
        val out = mutableListOf<DisplayMode>()
        var i = 0
        while (i < 1000) {
            val m = DevMode()
            if (!u.EnumDisplaySettingsW(null, i, m)) break
            if (m.dmPelsWidth == now.width && m.dmPelsHeight == now.height && m.dmBitsPerPel >= 24 && (m.dmDisplayFlags and DM_INTERLACED) == 0) {
                out += DisplayMode(i, m.dmPelsWidth, m.dmPelsHeight, m.dmDisplayFrequency.toFloat())
            }
            i++
        }
        return out.distinctBy { it.refreshRate }
    }

    override fun current(): DisplayMode? {
        val m = DevMode()
        if (user32?.EnumDisplaySettingsW(null, ENUM_CURRENT_SETTINGS, m) != true) return null
        return DisplayMode(ENUM_CURRENT_SETTINGS, m.dmPelsWidth, m.dmPelsHeight, m.dmDisplayFrequency.toFloat())
    }

    /** Windows' saved mode back (a null mode restores the registry's). */
    fun backToSaved() {
        runCatching { user32?.ChangeDisplaySettingsExW(null, null, null, 0, null) }
    }

    override fun set(mode: DisplayMode): Boolean {
        val u = user32 ?: return false
        val m = DevMode()
        if (!u.EnumDisplaySettingsW(null, ENUM_CURRENT_SETTINGS, m)) return false
        m.dmPelsWidth = mode.width
        m.dmPelsHeight = mode.height
        m.dmDisplayFrequency = mode.refreshRate.toInt()
        m.dmFields = DM_PELSWIDTH or DM_PELSHEIGHT or DM_DISPLAYFREQUENCY
        return u.ChangeDisplaySettingsExW(null, m, null, CDS_FULLSCREEN, null) == DISP_CHANGE_SUCCESSFUL
    }

    companion object {
        private const val ENUM_CURRENT_SETTINGS = -1
        private const val DM_PELSWIDTH = 0x00080000
        private const val DM_PELSHEIGHT = 0x00100000
        private const val DM_DISPLAYFREQUENCY = 0x00400000
        private const val DM_INTERLACED = 0x00000002
        /** For this session only: not written to the registry. */
        private const val CDS_FULLSCREEN = 0x00000004
        private const val DISP_CHANGE_SUCCESSFUL = 0

        /** On Windows only; Windows' own mode is put back when the app quits, whatever was switched. */
        fun install() {
            if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
                val modes = WindowsDisplayModes()
                dev.nitrate.mobile.ui.DesktopRefresh.switcher = modes
                Runtime.getRuntime().addShutdownHook(Thread { modes.backToSaved() })
            }
        }
    }
}
