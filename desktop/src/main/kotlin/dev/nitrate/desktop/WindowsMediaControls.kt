package dev.nitrate.desktop

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import dev.nitrate.mobile.ui.DesktopMediaControls
import dev.nitrate.mobile.ui.MediaButton
import dev.nitrate.mobile.ui.MediaShown
import dev.nitrate.mobile.ui.SystemMediaControls
import java.util.concurrent.Executors

/**
 * Windows' media overlay (System Media Transport Controls), which the keyboard's media keys and
 * headphones' buttons reach: what's playing (title and second line), playing or paused, and the
 * buttons, pressed back to [DesktopMediaControls.pressed]. Reached through WinRT's own COM
 * interfaces with Nitrate's JNA declarations (indexes into each interface's method table, in the
 * order of the Windows SDK's `windows.media.h`). Every call runs on one thread of its own; any
 * failure (an older Windows, a call refused) switches it off for the rest of the run rather than
 * trying again, and JNA's protected mode turns a bad memory access into an exception there.
 */
class WindowsMediaControls private constructor(private val hwnd: () -> Pointer?) : SystemMediaControls {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "nitrate-media-overlay").apply { isDaemon = true } }
    @Volatile private var broken = false
    private var smtc: Pointer? = null

    // Held for as long as the app runs: Windows calls back into them.
    private val handler = ButtonHandler()

    override fun show(shown: MediaShown) = run {
        val s = smtc ?: open() ?: return@run
        call(s, PUT_IS_ENABLED, 1)
        call(s, PUT_IS_PLAY_ENABLED, 1)
        call(s, PUT_IS_PAUSE_ENABLED, 1)
        call(s, PUT_IS_STOP_ENABLED, 1)
        call(s, PUT_IS_FAST_FORWARD_ENABLED, 1)
        call(s, PUT_IS_REWIND_ENABLED, 1)
        call(s, PUT_IS_NEXT_ENABLED, if (shown.canNext) 1 else 0)
        call(s, PUT_IS_PREVIOUS_ENABLED, if (shown.canPrevious) 1 else 0)
        call(s, PUT_PLAYBACK_STATUS, if (shown.playing) STATUS_PLAYING else STATUS_PAUSED)
        val updater = out(s, GET_DISPLAY_UPDATER)
        try {
            call(updater, UPDATER_PUT_TYPE, TYPE_VIDEO)
            val video = out(updater, UPDATER_GET_VIDEO_PROPERTIES)
            try {
                withString(shown.title) { call(video, VIDEO_PUT_TITLE, it) }
                withString(shown.subtitle.orEmpty()) { call(video, VIDEO_PUT_SUBTITLE, it) }
            } finally {
                release(video)
            }
            call(updater, UPDATER_UPDATE)
        } finally {
            release(updater)
        }
    }

    override fun clear() = run {
        val s = smtc ?: return@run
        call(s, PUT_PLAYBACK_STATUS, STATUS_CLOSED)
        val updater = out(s, GET_DISPLAY_UPDATER)
        try {
            call(updater, UPDATER_CLEAR_ALL)
            call(updater, UPDATER_UPDATE)
        } finally {
            release(updater)
        }
        call(s, PUT_IS_ENABLED, 0)
    }

    /** Runs [block] on the overlay's thread; a failure switches the overlay off. */
    private fun run(block: () -> Unit) {
        if (broken) return
        worker.execute {
            if (broken) return@execute
            try {
                block()
            } catch (e: Throwable) {
                broken = true
                System.err.println("Nitrate: Windows' media overlay switched off: ${e.message}")
            }
        }
    }

    /** The window's controls, registered once with the button handler (on the overlay's thread). */
    private fun open(): Pointer? {
        val window = hwnd() ?: return null
        val init = Combase.INSTANCE.RoInitialize(RO_INIT_MULTITHREADED)
        if (init < 0 && init != RPC_E_CHANGED_MODE) error("RoInitialize ${hex(init)}")
        val factory = PointerByReference()
        withString(CLASS_ID) { name -> check("RoGetActivationFactory", Combase.INSTANCE.RoGetActivationFactory(name, guid(IID_INTEROP), factory)) }
        val interop = factory.value
        try {
            val result = PointerByReference()
            check("GetForWindow", method(interop, INTEROP_GET_FOR_WINDOW).invokeInt(arrayOf(interop, window, guid(IID_SMTC), result)))
            val s = result.value
            val token = Memory(8)
            check("add_ButtonPressed", method(s, ADD_BUTTON_PRESSED).invokeInt(arrayOf(s, handler.self, token)))
            smtc = s
            return s
        } finally {
            release(interop)
        }
    }

    /** The delegate Windows calls when a button is pressed: a tiny COM object of Nitrate's own. */
    private class ButtonHandler {
        interface QueryInterface : Callback { fun invoke(self: Pointer, riid: Pointer, out: Pointer): Int }
        interface Counted : Callback { fun invoke(self: Pointer): Int }
        interface Invoke : Callback { fun invoke(self: Pointer, sender: Pointer?, args: Pointer?): Int }

        private val qi = object : QueryInterface {
            override fun invoke(self: Pointer, riid: Pointer, out: Pointer): Int {
                // Only what this tiny object really is: IUnknown, the button-pressed delegate, and agile
                // (callable from any thread, so Windows needn't marshal it). Anything else (IInspectable,
                // IMarshal, weak references) is refused: answering "yes" would let Windows call methods
                // past the end of its four-entry table, a native crash.
                val asked = riid.getByteArray(0, 16)
                if (ANSWERED.none { it.contentEquals(asked) }) {
                    out.setPointer(0, Pointer.NULL)
                    return E_NOINTERFACE
                }
                out.setPointer(0, self)
                return 0
            }
        }
        private val addRef = object : Counted { override fun invoke(self: Pointer) = 1 }
        private val releaseRef = object : Counted { override fun invoke(self: Pointer) = 1 }
        private val onInvoke = object : Invoke {
            override fun invoke(self: Pointer, sender: Pointer?, args: Pointer?): Int {
                val a = args ?: return 0
                runCatching {
                    val button = Memory(4)
                    if (method(a, ARGS_GET_BUTTON).invokeInt(arrayOf(a, button)) >= 0) {
                        when (button.getInt(0)) {
                            0 -> MediaButton.PLAY
                            1 -> MediaButton.PAUSE
                            2 -> MediaButton.STOP
                            4 -> MediaButton.FAST_FORWARD
                            5 -> MediaButton.REWIND
                            6 -> MediaButton.NEXT
                            7 -> MediaButton.PREVIOUS
                            else -> null
                        }?.let(DesktopMediaControls::pressed)
                    }
                }
                return 0
            }
        }
        private val table = Memory(4L * Native.POINTER_SIZE).apply {
            listOf<Callback>(qi, addRef, releaseRef, onInvoke).forEachIndexed { i, cb -> setPointer(i.toLong() * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(cb)) }
        }
        val self: Memory = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, table) }
    }

    @Suppress("FunctionName")
    private interface Combase : StdCallLibrary {
        fun RoInitialize(type: Int): Int
        fun RoGetActivationFactory(classId: Pointer, iid: Pointer, factory: PointerByReference): Int
        fun WindowsCreateString(source: com.sun.jna.WString, length: Int, string: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int

        companion object {
            val INSTANCE: Combase by lazy { Native.load("combase", Combase::class.java) }
        }
    }

    companion object {
        private const val CLASS_ID = "Windows.Media.SystemMediaTransportControls"
        private const val IID_INTEROP = "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a"
        private const val IID_SMTC = "99fa3ff4-1742-42a6-902e-087d41f965ec"
        private const val IID_IUNKNOWN = "00000000-0000-0000-c000-000000000046"
        private const val IID_IAGILE = "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90"
        // TypedEventHandler<SystemMediaTransportControls, SystemMediaTransportControlsButtonPressedEventArgs> (windows.media.h).
        private const val IID_BUTTON_HANDLER = "0557e996-7b23-5bae-aa81-ea0d671143a4"

        /** The interfaces the button handler answers QueryInterface for. */
        private val ANSWERED: List<ByteArray> by lazy { listOf(IID_IUNKNOWN, IID_IAGILE, IID_BUTTON_HANDLER).map { guid(it).getByteArray(0, 16) } }

        // IUnknown 0–2, IInspectable 3–5; each interface's own methods from 6.
        private const val RELEASE = 2
        private const val INTEROP_GET_FOR_WINDOW = 6
        private const val PUT_PLAYBACK_STATUS = 7
        private const val GET_DISPLAY_UPDATER = 8
        private const val PUT_IS_ENABLED = 11
        private const val PUT_IS_PLAY_ENABLED = 13
        private const val PUT_IS_STOP_ENABLED = 15
        private const val PUT_IS_PAUSE_ENABLED = 17
        private const val PUT_IS_FAST_FORWARD_ENABLED = 21
        private const val PUT_IS_REWIND_ENABLED = 23
        private const val PUT_IS_PREVIOUS_ENABLED = 25
        private const val PUT_IS_NEXT_ENABLED = 27
        private const val ADD_BUTTON_PRESSED = 32
        private const val UPDATER_PUT_TYPE = 7
        private const val UPDATER_GET_VIDEO_PROPERTIES = 13
        private const val UPDATER_CLEAR_ALL = 16
        private const val UPDATER_UPDATE = 17
        private const val VIDEO_PUT_TITLE = 7
        private const val VIDEO_PUT_SUBTITLE = 9
        private const val ARGS_GET_BUTTON = 6

        private const val STATUS_CLOSED = 0
        private const val STATUS_PLAYING = 3
        private const val STATUS_PAUSED = 4
        private const val TYPE_VIDEO = 2
        private const val RO_INIT_MULTITHREADED = 1
        private const val RPC_E_CHANGED_MODE = 0x80010106.toInt()
        private const val E_NOINTERFACE = 0x80004002.toInt()

        /** Windows' overlay for the app's window ([hwnd]), or null off Windows. */
        fun create(hwnd: () -> java.awt.Window?): WindowsMediaControls? {
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return null
            // A bad memory access in a call becomes an exception (Windows only), so a mistake can't take the app down.
            runCatching { Native.setProtected(true) }
            return WindowsMediaControls { hwnd()?.takeIf { it.isDisplayable }?.let { Native.getWindowPointer(it) } }
        }

        private fun hex(hr: Int) = "0x" + Integer.toHexString(hr)

        private fun check(what: String, hr: Int) {
            if (hr < 0) error("$what ${hex(hr)}")
        }

        private fun method(obj: Pointer, index: Int): Function =
            Function.getFunction(obj.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION)

        private fun call(obj: Pointer, index: Int, vararg args: Any) =
            check("call $index", method(obj, index).invokeInt(arrayOf<Any>(obj, *args)))

        private fun out(obj: Pointer, index: Int): Pointer {
            val result = PointerByReference()
            check("get $index", method(obj, index).invokeInt(arrayOf(obj, result)))
            return result.value ?: error("get $index gave nothing")
        }

        private fun release(obj: Pointer?) {
            if (obj != null) method(obj, RELEASE).invokeInt(arrayOf(obj))
        }

        private fun <T> withString(text: String, block: (Pointer) -> T): T {
            val ref = PointerByReference()
            check("WindowsCreateString", Combase.INSTANCE.WindowsCreateString(com.sun.jna.WString(text), text.length, ref))
            try {
                return block(ref.value ?: Pointer.NULL)
            } finally {
                Combase.INSTANCE.WindowsDeleteString(ref.value)
            }
        }

        /** A GUID in memory, as Windows lays it out (the first three parts little-endian). */
        internal fun guid(text: String): Memory {
            val hex = text.replace("-", "")
            require(hex.length == 32) { "Not a GUID: $text" }
            val m = Memory(16)
            m.setInt(0, java.lang.Long.parseLong(hex.substring(0, 8), 16).toInt())
            m.setShort(4, Integer.parseInt(hex.substring(8, 12), 16).toShort())
            m.setShort(6, Integer.parseInt(hex.substring(12, 16), 16).toShort())
            for (i in 0 until 8) m.setByte(8L + i, Integer.parseInt(hex.substring(16 + i * 2, 18 + i * 2), 16).toByte())
            return m
        }
    }
}
