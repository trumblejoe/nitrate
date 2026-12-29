package dev.nitrate.desktop

import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import dev.nitrate.android.AppContainer
import dev.nitrate.mobile.platform.DesktopToasts
import dev.nitrate.mobile.platform.DesktopWindow
import dev.nitrate.mobile.ui.MobileApp
import kotlinx.coroutines.flow.MutableStateFlow
import okio.Path.Companion.toPath

/** The one container for the app run. */
object DesktopApp {
    val version: DesktopVersion by lazy { DesktopVersion.load() }

    /** An item to open once signed in. */
    val openItem = MutableStateFlow<String?>(null)

    /** libmpv, once [registerMpv] has found it. */
    internal var libMpv: dev.nitrate.desktop.mpv.LibMpvLoader.Result.Loaded? = null

    val downloads = DesktopDownloadScheduler { container }

    val platform: DesktopPlatform by lazy {
        val folders = DesktopFolders.system().withEarlierDownloads()
        DesktopPlatform(
            version, folders,
            bitstream = { dev.nitrate.mobile.ui.DesktopPlayerSettings.shared(folders.data.absolutePath).bitstream },
            // A clicked notification: Nitrate comes forward on what it was about.
            tray = DesktopTray { open ->
                if (open != null) openItem.value = open
                DesktopWindow.frame?.let { w ->
                    (w as? java.awt.Frame)?.let { f -> f.extendedState = f.extendedState and java.awt.Frame.ICONIFIED.inv() }
                    w.toFront()
                    w.requestFocus()
                }
            },
            mpv = { libMpv?.let { dev.nitrate.desktop.mpv.JnaMpvApi.create(it) } },
        )
    }

    val container: AppContainer by lazy { AppContainer(platform, clientName = dev.nitrate.core.remote.ClientNames.MAIN, version = version.name) }
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    // The log first, so everything after (and any crash) is in it: %LOCALAPPDATA%\Nitrate\logs on Windows.
    val folders = DesktopApp.platform.folders
    DesktopLog.start(folders.logs, folders.data, DesktopApp.version.name)
    // Did the last run die while playing? Then the window says so and offers a report (LastRunNotice).
    dev.nitrate.mobile.ui.PlayingMarker.folder = folders.logs
    dev.nitrate.mobile.ui.PlayingMarker.takeLast()?.let { println("Raven: the last run ended while playing (${it.title}, ${it.output}, media overlay ${it.mediaOverlay})") }
    // In the log (and so in every report): how this run shows video (and, once the window is up, how it draws).
    println("Raven: picture ${dev.nitrate.mobile.ui.DesktopPlayerSettings.output.name}")
    // Popups and dialogs are drawn inside their window (Compose's own way). The player's controls over
    // mpv's own window go in one overlay window of their own (Player.desktop.kt, PlayerOverlayWindow),
    // not every popup in the app as a window (compose.layers.type=WINDOW: crashed in Compose's
    // drawing of those windows on 1.12, and sized them 1×1 on 1.13).
    registerMpv()
    // Windows' own look for the file dialogs.
    runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    application {
        val state = rememberWindowState(size = DpSize(1280.dp, 800.dp))
        // An error in the window's drawing or input: logged, said, then the app closes (rather than vanishing).
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.window.LocalWindowExceptionHandlerFactory provides LoggingWindowErrors) {
        Window(
            // A quietly downloaded update installs as Nitrate closes (Settings → Updates).
            onCloseRequest = { DesktopApp.container.updater.closing(); exitApplication() },
            title = if (DesktopApp.version.channel == dev.nitrate.core.update.UpdateChannel.BETA) "Raven Beta" else "Raven",
            icon = painterResource("nitrate-icon.png"),
            state = state,
            onPreviewKeyEvent = { windowShortcut(it) },
            // The keys nothing on the page took, even with nothing focused yet (arrows, P, Backspace…).
            onKeyEvent = { dev.nitrate.mobile.ui.PageKeys.handle(it) },
        ) {
            remember(window) {
                DesktopWindow.frame = window
                // What Compose actually draws with (Direct3D on Windows, unless it had to fall back).
                println("Raven: window drawn with ${window.renderApi}")
                window.onRenderApiChanged { println("Raven: window now drawn with ${window.renderApi}") }
                window.minimumSize = java.awt.Dimension(480, 560)
                // Windows' media overlay and the keyboard's media keys reach the player (none elsewhere).
                dev.nitrate.mobile.ui.DesktopMediaControls.system = WindowsMediaControls.create { DesktopWindow.frame }
            }
            FollowFullscreen(state)
            FollowPip(state, window)
            // Theme music never plays while the window is minimised.
            LaunchedEffect(state.isMinimized) {
                DesktopApp.container.themeMusic.let { if (state.isMinimized) it.onAppHidden() else it.onAppShown() }
                if (!state.isMinimized) DesktopApp.container.onAppShown()
            }
            DesktopContent(DesktopApp.container, DesktopApp.openItem, cacheDir = DesktopApp.platform.cacheDir, onMouseBack = { mouseBack(window) })
            LaunchedEffect(Unit) {
                DesktopApp.container.newEpisodes.ensureScheduled()
                DesktopApp.downloads.resume()
            }
        }
        }
    }
}

/**
 * Compose's window hands errors it couldn't handle here: written to the log and `last-crash.txt`
 * (Settings → Tools shows it next time), then a plain message saying where, and the app closes.
 */
@OptIn(ExperimentalComposeUiApi::class)
private object LoggingWindowErrors : androidx.compose.ui.window.WindowExceptionHandlerFactory {
    override fun exceptionHandler(window: java.awt.Window) = androidx.compose.ui.window.WindowExceptionHandler { error ->
        DesktopLog.uncaught(Thread.currentThread(), error, DesktopApp.platform.folders.data, DesktopApp.version.name)
        runCatching {
            javax.swing.JOptionPane.showMessageDialog(
                window,
                dev.nitrate.mobile.ui.DesktopWords.crashed(DesktopApp.platform.folders.logs.absolutePath),
                "Raven",
                javax.swing.JOptionPane.ERROR_MESSAGE,
            )
        }
        kotlin.system.exitProcess(1)
    }
}

/** libmpv, when it's beside the app: the player plays through it; without it, the player says what's missing. */
private fun registerMpv() {
    // Refresh-rate matching (Windows): the player switches the display to suit each film.
    WindowsDisplayModes.install()
    when (val lib = dev.nitrate.desktop.mpv.LibMpvLoader.load().also { DesktopApp.libMpv = it as? dev.nitrate.desktop.mpv.LibMpvLoader.Result.Loaded }) {
        is dev.nitrate.desktop.mpv.LibMpvLoader.Result.Loaded -> dev.nitrate.mobile.ui.DesktopMpv.factory = { config ->
            val api = dev.nitrate.desktop.mpv.JnaMpvApi.create(lib) ?: error("libmpv could not start a player")
            dev.nitrate.desktop.mpv.LibMpvPlayer(api, config, windowId = { com.sun.jna.Native.getComponentID(it) }, logFile = DesktopLog.mpvLog())
        }
        is dev.nitrate.desktop.mpv.LibMpvLoader.Result.Missing -> dev.nitrate.mobile.ui.DesktopMpv.missing =
            lib.wrongApi?.let { dev.nitrate.mobile.ui.MpvMissing.WrongVersion(it, lib.detail) } ?: dev.nitrate.mobile.ui.MpvMissing.NotFound(lib.detail)
    }
}

/** Window-wide keys: F11 full screen, Esc leaves it first (then goes back, as Compose handles). */
private fun windowShortcut(event: KeyEvent): Boolean = DesktopWindow.shortcut(event)

@Composable
private fun FollowFullscreen(state: WindowState) {
    val full by DesktopWindow.fullscreen.collectAsState()
    LaunchedEffect(full) { state.placement = if (full) WindowPlacement.Fullscreen else WindowPlacement.Floating }
}

/**
 * Picture in picture: the window shrinks to 16:9 in the bottom-right corner of its screen (above the
 * taskbar), stays above other windows, and gets back its size, place and full screen after.
 */
@Composable
private fun FollowPip(state: WindowState, window: androidx.compose.ui.awt.ComposeWindow) {
    val pip by DesktopWindow.pip.collectAsState()
    val saved = remember { arrayOfNulls<Any>(4) }
    LaunchedEffect(pip) {
        if (pip) {
            saved[0] = state.placement; saved[1] = state.size; saved[2] = state.position; saved[3] = DesktopWindow.fullscreen.value
            DesktopWindow.fullscreen.value = false
            state.placement = WindowPlacement.Floating
            window.minimumSize = java.awt.Dimension(PIP_MIN_W, PIP_MIN_H)
            val gc = window.graphicsConfiguration
            val screen = gc.bounds
            val insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
            state.size = DpSize(PIP_W.dp, PIP_H.dp)
            state.position = androidx.compose.ui.window.WindowPosition(
                (screen.x + screen.width - insets.right - PIP_W - PIP_MARGIN).dp,
                (screen.y + screen.height - insets.bottom - PIP_H - PIP_MARGIN).dp,
            )
            window.isAlwaysOnTop = true
        } else if (saved[1] != null) {
            window.isAlwaysOnTop = false
            window.minimumSize = java.awt.Dimension(480, 560)
            state.size = saved[1] as DpSize
            state.position = saved[2] as androidx.compose.ui.window.WindowPosition
            state.placement = saved[0] as WindowPlacement
            DesktopWindow.fullscreen.value = saved[3] as Boolean
            saved.fill(null)
        }
    }
}

private const val PIP_W = 480
private const val PIP_H = 270
private const val PIP_MIN_W = 320
private const val PIP_MIN_H = 180
private const val PIP_MARGIN = 16

/** The mouse's back button goes back like Esc (Compose's back navigation listens for Esc). */
private fun mouseBack(window: java.awt.Window) {
    val target = window.mostRecentFocusOwner ?: window
    val now = System.currentTimeMillis()
    for (id in listOf(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.KEY_RELEASED)) {
        target.dispatchEvent(java.awt.event.KeyEvent(target, id, now, 0, java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.CHAR_UNDEFINED))
    }
}

/**
 * What the window shows: the phone/tablet app (two panes once it's wide), image loading with a
 * disk cache, and a snackbar for the screens' short messages.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopContent(
    container: AppContainer,
    openItem: MutableStateFlow<String?>,
    cacheDir: String,
    /** Dark whatever Windows' own setting is, as video apps on a PC are (tests pass false for the light look). */
    dark: Boolean = true,
    onMouseBack: () -> Unit = {},
) {
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory()) }
            .diskCache { DiskCache.Builder().directory("$cacheDir/images".toPath()).maxSizeBytes(512L * 1024 * 1024).build() }
            .crossfade(true)
            .build()
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { DesktopToasts.messages.collect { snackbar.showSnackbar(it) } }
    // The page's keys (`PageKeys`) once nothing focused on it took them; the window's own handler
    // takes them when nothing in here has focus at all.
    Box(Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press) { e -> if (e.button == PointerButton.Back) onMouseBack() }
        .onKeyEvent { dev.nitrate.mobile.ui.PageKeys.handle(it) }) {
        androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.mobile.ui.LocalForcedDark provides dark) {
            // While a text field takes typed words, letters are its own, never the page's keys.
            androidx.compose.ui.platform.InterceptPlatformTextInput({ request, next ->
                dev.nitrate.mobile.ui.PageKeys.typing++
                try { next.startInputMethod(request) } finally { dev.nitrate.mobile.ui.PageKeys.typing-- }
            }) { MobileApp(container, openItem) }
            // The last run died while playing: said once, with a report to send.
            dev.nitrate.mobile.ui.LastRunNotice(container)
            // Started safely after failed starts: said once, with a report to send.
        }
        // A phone's audio sync check playing its clips here, over everything while it runs.
        dev.nitrate.mobile.ui.DesktopSyncHost(container)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
    }
}
