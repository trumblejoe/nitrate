package dev.nitrate.mobile.platform

import dev.nitrate.android.words.string
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import dev.nitrate.android.writing.asTransferDocs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.window.DialogProperties
import coil3.toBitmap
import dev.nitrate.core.playback.SoundOutput
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.platform_desktop_choose_picture
import dev.nitrate.mobile.ui.res.platform_desktop_copied
import dev.nitrate.mobile.ui.res.platform_desktop_export_failed
import dev.nitrate.mobile.ui.res.platform_desktop_exported
import dev.nitrate.mobile.ui.res.platform_desktop_open
import dev.nitrate.mobile.ui.res.platform_desktop_read_failed
import dev.nitrate.mobile.ui.res.platform_desktop_save
import org.jetbrains.compose.resources.stringResource

// The desktop (Windows first; Linux and macOS run the same code): AWT/Swing and java.* stand in
// for what Android and iOS give the shared screens.

actual fun formatDate(ms: Long, style: DateStyle): String = DateFormat.getDateInstance(
    when (style) {
        DateStyle.SHORT -> DateFormat.SHORT
        DateStyle.MEDIUM -> DateFormat.MEDIUM
        DateStyle.LONG -> DateFormat.LONG
    },
).format(Date(ms))

actual fun formatTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

actual fun formatDateTime(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

actual fun formatPattern(ms: Long, pattern: String): String = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(Date(ms))

actual val pictureBlurWorks: Boolean = true

actual fun timeZoneOffsetMs(): Long = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()

actual fun timeZoneOffsetMsAt(ms: Long): Long = java.util.TimeZone.getDefault().getOffset(ms).toLong()

actual fun formatDecimal(value: Double, decimals: Int): String = "%.${decimals}f".format(value)

/** Messages for the window's snackbar (the desktop has no toasts); the app's window shows them. */
object DesktopToasts {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    fun show(message: String) {
        _messages.tryEmit(message)
    }
}

/** Opens [url] in the default browser (or [file] in its app); false when the system can't. */
fun openInBrowser(url: String): Boolean = runCatching {
    val desktop = java.awt.Desktop.getDesktop()
    if (!desktop.isSupported(java.awt.Desktop.Action.BROWSE)) return false
    desktop.browse(java.net.URI(url))
}.isSuccess

@Composable
actual fun rememberPlatformActions(): PlatformActions {
    val copiedNote = stringResource(Res.string.platform_desktop_copied)
    return remember {
        PlatformActions(
            openUrl = ::openInBrowser,
            copy = { text, _ ->
                runCatching {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
                    DesktopToasts.show(copiedNote)
                }
            },
            toast = DesktopToasts::show,
            // The PC's own volume is the user's; Nitrate's player has its own (mpv's volume).
            adjustVolume = { command -> DesktopVolume.handler?.invoke(command) },
            pressKey = DesktopWindow::press,
            showApp = DesktopWindow::show,
        )
    }
}

/** Volume commands from other apps (the phone as a remote), passed to the player while one plays. */
object DesktopVolume {
    @Volatile var handler: ((String) -> Unit)? = null
}

/**
 * Back on the desktop is Esc (and the mouse's back button, which the window turns into Esc):
 * Compose's own back navigation, so the innermost handler wins and the screens' navigation pops
 * when none takes it.
 */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    androidx.compose.ui.backhandler.BackHandler(enabled, onBack)
}

// The desktop needs no permission to show notifications (the tray's, while Nitrate runs).
@Composable
actual fun rememberNotificationPermission(onGranted: () -> Unit): (proceed: () -> Unit) -> Unit = remember { { proceed -> proceed() } }

@Composable
actual fun rememberNotificationsAllowed(): suspend () -> Boolean = remember { { true } }

@Composable
actual fun rememberOpenNotificationSettings(): () -> Unit = remember { {} }

/** The window the app runs in (set by :desktop): file dialogs open over it, the player makes it full screen. */
object DesktopWindow {
    @Volatile var frame: java.awt.Frame? = null

    /** Full screen (F11, or F and double-click in the player); the window follows it. */
    val fullscreen = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * The window's own keys, wherever focus is (the main window, or the player's overlay window
     * over mpv's): F11 full screen, Escape out of it.
     */
    fun shortcut(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return false
        return when {
            event.key == androidx.compose.ui.input.key.Key.F11 -> { toggleFullscreen(); true }
            event.key == androidx.compose.ui.input.key.Key.Escape && fullscreen.value -> { fullscreen.value = false; true }
            // [ ] over a row of a page: that row's look.
            else -> dev.nitrate.mobile.ui.RowStyleKeys.key(event)
        }
    }

    /**
     * The phone remote's arrow pad (`PlatformActions.pressKey`): the key pressed in Nitrate's own
     * window, as the mouse's back button presses Esc. The player's overlay window (or another window
     * of Nitrate's over the main one) takes it while it shows, since the player's keys are there.
     * Only Nitrate sees these keys: nothing goes to other apps or to Windows.
     */
    fun press(command: String) {
        val code = when (command) {
            "MoveUp" -> java.awt.event.KeyEvent.VK_UP
            "MoveDown" -> java.awt.event.KeyEvent.VK_DOWN
            "MoveLeft" -> java.awt.event.KeyEvent.VK_LEFT
            "MoveRight" -> java.awt.event.KeyEvent.VK_RIGHT
            "Select" -> java.awt.event.KeyEvent.VK_ENTER
            "Back" -> java.awt.event.KeyEvent.VK_ESCAPE
            else -> return
        }
        java.awt.EventQueue.invokeLater {
            val main = frame ?: return@invokeLater
            val window = main.ownedWindows.lastOrNull { it.isShowing } ?: main
            val target = window.mostRecentFocusOwner ?: window
            val now = System.currentTimeMillis()
            for (id in listOf(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.KEY_RELEASED)) {
                target.dispatchEvent(java.awt.event.KeyEvent(target, id, now, 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED))
            }
        }
    }

    /** Out of the taskbar and in front (`PlatformActions.showApp`), for a page the phone's remote chose. */
    fun show() {
        java.awt.EventQueue.invokeLater {
            val main = frame ?: return@invokeLater
            if (main.extendedState and java.awt.Frame.ICONIFIED != 0) main.extendedState = main.extendedState and java.awt.Frame.ICONIFIED.inv()
            main.toFront()
        }
    }

    fun toggleFullscreen() {
        // From picture in picture, back to the size it was first.
        if (pip.value) {
            pip.value = false
            return
        }
        fullscreen.value = !fullscreen.value
    }

    /**
     * Picture in picture: the window small in a corner of the screen, above other windows, showing
     * the video with play/pause and the way back (:desktop's window follows it, and puts back the
     * size, place and full screen it had).
     */
    val pip = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun togglePip() {
        pip.value = !pip.value
    }
}

/** Asks for a file with the system's own dialog (AWT's FileDialog: the native one on Windows and macOS). */
internal fun chooseFile(title: String, save: Boolean, suggested: String? = null, filter: ((String) -> Boolean)? = null): java.io.File? {
    val dialog = java.awt.FileDialog(DesktopWindow.frame, title, if (save) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD)
    suggested?.let { dialog.file = it }
    if (filter != null) dialog.setFilenameFilter { _, name -> filter(name) }
    dialog.isVisible = true
    val name = dialog.file ?: return null
    return java.io.File(dialog.directory, name)
}

private val IMAGE_TYPES = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif")

@Composable
actual fun rememberImagePicker(onPicked: (bytes: ByteArray, mime: String) -> Unit): () -> Unit {
    val picked = rememberUpdatedState(onPicked)
    val chooseTitle = stringResource(Res.string.platform_desktop_choose_picture)
    return remember {
        {
            val file = chooseFile(chooseTitle, save = false) { it.substringAfterLast('.').lowercase() in IMAGE_TYPES }
            if (file != null) runCatching { file.readBytes() }.getOrNull()?.let { bytes ->
                picked.value(bytes, IMAGE_TYPES[file.extension.lowercase()] ?: "image/jpeg")
            }
        }
    }
}

@Composable
actual fun rememberFilePickers(onOpened: (ByteArray) -> Unit, onResult: (String) -> Unit): FilePickers {
    val opened = rememberUpdatedState(onOpened)
    val result = rememberUpdatedState(onResult)
    val saveTitle = stringResource(Res.string.platform_desktop_save)
    val openTitle = stringResource(Res.string.platform_desktop_open)
    val exported = stringResource(Res.string.platform_desktop_exported)
    val exportFailed = stringResource(Res.string.platform_desktop_export_failed)
    val readFailed = stringResource(Res.string.platform_desktop_read_failed)
    return remember {
        FilePickers(
            save = { fileName, _, bytes ->
                val file = chooseFile(saveTitle, save = true, suggested = fileName)
                if (file != null) runCatching { file.writeBytes(bytes) }
                    .onSuccess { result.value(exported) }
                    .onFailure { result.value(exportFailed) }
            },
            open = {
                val file = chooseFile(openTitle, save = false)
                if (file != null) runCatching { file.readBytes() }.getOrNull()?.let(opened.value) ?: run { if (file != null) result.value(readFailed) }
            },
        )
    }
}

// The speakers question is Android's (its upmixer); mpv plays what Windows' sound settings ask for.
@Composable
actual fun rememberSoundOutput(): State<SoundOutput?> = remember { mutableStateOf(null) }

@Composable
actual fun rememberLicenceText(name: String): String? = remember(name) {
    // Bundled by :desktop from core-android's licences folder, as resources under licenses/.
    runCatching {
        (Thread.currentThread().contextClassLoader ?: DesktopToasts::class.java.classLoader)
            .getResourceAsStream("licenses/$name")?.use { it.readBytes().decodeToString() }
    }.getOrNull()
}

actual fun fullScreenDialog() = DialogProperties(usePlatformDefaultWidth = false)

/** This PC's IPv4 address on the local network, for the transfer page's link. */
internal fun lanAddress(): String? = runCatching {
    java.net.NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

/** The transfer page, served from this PC (the same small server every app uses). */
@Composable
actual fun rememberScriptTransfer(store: dev.nitrate.android.writing.WritingStore, settings: suspend () -> dev.nitrate.core.writing.WritingSettings): ScriptTransfer? = remember(store) {
    val server = dev.nitrate.core.writing.TransferServer(store.asTransferDocs(settings)) { it.string() }
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
    object : ScriptTransfer {
        override val state = kotlinx.coroutines.flow.MutableStateFlow(TransferState()).also { out ->
            scope.launch { server.state.collect { s -> out.value = TransferState(s.running, s.address, s.pin, s.note) } }
        }
        override fun start() = server.start(lanAddress())
        override fun stop(note: dev.nitrate.core.words.Words?) = server.stop(note)
    }
}

actual fun toImageBitmap(image: coil3.Image): androidx.compose.ui.graphics.ImageBitmap = image.toBitmap().asComposeImageBitmap()

actual fun softwareImage(builder: coil3.request.ImageRequest.Builder): coil3.request.ImageRequest.Builder = builder

// In mpv, where it loaded (DesktopTestPlay).
actual val canTestPlay: Boolean get() = dev.nitrate.mobile.ui.DesktopMpv.available

// Chromecasts from the PC over the open Cast protocol (DesktopCast), to Jellyfin's receiver as on the phone.
@Composable
actual fun rememberCast(): CastControl? {
    val container = dev.nitrate.mobile.ui.LocalAppContainer.current
    return remember(container) {
        DesktopCast.shared.also { cast -> container?.let { c -> cast.parse = { c.server.castStatus(it) } } }
    }
}

// Windows' media overlay for another device's playback comes later.
@Composable
actual fun rememberRemoteFollower(): (sessionId: String) -> Unit = remember { { _ -> } }

actual val hasMobileData: Boolean = false

actual fun readDisplaySeen(hdr: Set<String>): dev.nitrate.core.playback.DisplaySeen? = runCatching {
    val device = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
    val now = device.displayMode
    val modes = device.displayModes.toList()
    val biggest = modes.maxWithOrNull(compareBy<java.awt.DisplayMode>({ it.width * it.height }, { it.refreshRate })) ?: now
    dev.nitrate.core.playback.DisplaySeen(
        now.width, now.height, now.refreshRate.toFloat(), biggest.width, biggest.height, biggest.refreshRate.toFloat(), hdr,
        modes.map { "${it.width}×${it.height} at ${it.refreshRate} Hz" }.distinct(),
        filmRate = modes.takeIf { it.isNotEmpty() }?.any { it.refreshRate in 23..24 },
    )
}.getOrNull()

// The JVM has no portable way to ask, so it is taken as on: the desktop's pages never hide their words.
@Composable
actual fun rememberScreenReaderOn(): Boolean = true

@androidx.compose.runtime.Composable
actual fun subtitleFont(font: dev.nitrate.core.playback.SubtitleFont?): androidx.compose.ui.text.font.FontFamily? = androidx.compose.runtime.remember(font) {
    val files = font?.files.orEmpty().takeIf { it.size == 2 } ?: return@remember null
    val loader = dev.nitrate.mobile.ui.DesktopSubtitleFonts::class.java.classLoader
    runCatching {
        fun face(name: String, style: androidx.compose.ui.text.font.FontStyle) = androidx.compose.ui.text.platform.Font(
            name, loader.getResourceAsStream("${dev.nitrate.core.playback.SubtitleFont.FOLDER}/$name")!!.use { it.readBytes() }, style = style,
        )
        androidx.compose.ui.text.font.FontFamily(face(files[0], androidx.compose.ui.text.font.FontStyle.Normal), face(files[1], androidx.compose.ui.text.font.FontStyle.Italic))
    }.getOrNull()
}

actual val showsFadeInAccess: Boolean = false

@Composable
actual fun rememberFadeInState(account: String): () -> FadeInState = { FadeInState(signedIn = false, online = false) }

@Composable
actual fun FadeInAccessPage(account: String, modifier: androidx.compose.ui.Modifier, onFile: (ByteArray) -> Unit) = Unit
