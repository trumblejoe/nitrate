package dev.nitrate.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation.compose.rememberNavController
import dev.nitrate.android.AppContainer
import dev.nitrate.core.downloads.MemoryDownloadStore
import dev.nitrate.core.update.UpdateChannel
import dev.nitrate.mobile.ui.AppActions
import dev.nitrate.mobile.ui.DesktopMediaControls
import dev.nitrate.mobile.ui.DesktopMpv
import dev.nitrate.mobile.ui.DesktopPlayer
import dev.nitrate.mobile.ui.DesktopPlayerSession
import dev.nitrate.mobile.ui.DesktopPlayerSettings
import dev.nitrate.mobile.ui.LastRunOffer
import dev.nitrate.mobile.ui.MediaShown
import dev.nitrate.mobile.ui.NitrateTheme
import dev.nitrate.mobile.ui.PlayerScreen
import dev.nitrate.mobile.ui.PlayingMarker
import dev.nitrate.mobile.ui.SystemMediaControls
import dev.nitrate.mobile.ui.VideoOutput
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * When the app dies: its log (the app's output, errors nothing caught, the runtime's crash reports
 * gathered from where Windows' runtime leaves them), the marker that says it died while playing,
 * and the offer at the next start to play the safer way.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopCrashTest {
    private val home = kotlin.io.path.createTempDirectory("nitrate-crash-test").toFile()

    @AfterTest
    fun reset() {
        PlayingMarker.folder = null
        PlayingMarker.lastRun.value = null
        DesktopMpv.factory = null
        DesktopMediaControls.system = null
    }

    private fun container(server: dev.nitrate.core.MediaServer = PlayingServer()): AppContainer {
        val platform = DesktopPlatform(DesktopVersion("0.1.0", 1, UpdateChannel.NONE), DesktopFolders(File(home, "data"), File(home, "cache"), File(home, "downloads"), File(home, "logs")))
        return AppContainer(platform, "test", "0", serverOverride = server, downloadStoreOverride = MemoryDownloadStore())
    }

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val out = File("build/outputs/desktop").apply { mkdirs() }
        // A dialog is a window (a root) of its own: picture the last one, the dialog.
        val root = onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().indices.last()
        javax.imageio.ImageIO.write(onAllNodes(androidx.compose.ui.test.isRoot())[root].captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    @Test
    fun `the runtime's crash reports are gathered once, and the newest becomes the last crash`() {
        val logs = File(home, "logs").apply { mkdirs() }
        val data = File(home, "data").apply { mkdirs() }
        val install = File(home, "install").apply { mkdirs() }
        val temp = File(home, "temp").apply { mkdirs() }
        File(install, "hs_err_pid100.log").apply {
            writeText("#\n# A fatal error has been detected by the Java Runtime Environment:\n#\n#  EXCEPTION_ACCESS_VIOLATION (0xc0000005)\n# Problematic frame:\n# C  [libmpv-2.dll+0x1234]\n")
            setLastModified(System.currentTimeMillis() - 60_000)
        }
        File(temp, "hs_err_pid200.log").writeText("# Problematic frame:\n# C  [combase.dll+0x99]\n")
        // A month and more old: left where it is.
        File(temp, "hs_err_pid1.log").apply { writeText("old"); setLastModified(System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000) }
        File(temp, "unrelated.log").writeText("no")

        val copied = DesktopLog.gatherCrashReports(logs, data, listOf(install, temp, install))
        assertEquals(listOf("hs_err_pid100.log", "hs_err_pid200.log"), copied)
        assertTrue(File(logs, "hs_err_pid200.log").readText().contains("combase.dll"))
        assertFalse(File(logs, "hs_err_pid1.log").exists())
        val crash = File(data, "last-crash.txt").readText()
        assertTrue(crash.startsWith("Nitrate's player or the Java runtime crashed (hs_err_pid200.log"), crash)
        assertTrue("combase.dll" in crash)
        // The next start finds nothing new.
        assertEquals(emptyList(), DesktopLog.gatherCrashReports(logs, data, listOf(install, temp)))
    }

    @Test
    fun `the log keeps the app's output and errors nothing caught, and puts the last run's aside`() {
        val logs = File(home, "logs").apply { mkdirs() }
        val data = File(home, "data").apply { mkdirs() }
        File(logs, DesktopLog.APP_LOG).writeText("the run before\n")
        File(logs, DesktopLog.MPV_LOG).writeText("mpv before\n")
        val out = System.out
        val err = System.err
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        try {
            DesktopLog.start(logs, data, "1.2.3", searchCrashes = emptyList())
            println("Nitrate: hello from the app")
            System.err.println("Nitrate: something went wrong")
            val broken = Thread { error("the player fell over") }.apply { name = "player-thread" }
            broken.start()
            broken.join()
        } finally {
            System.setOut(out)
            System.setErr(err)
            Thread.setDefaultUncaughtExceptionHandler(handler)
        }
        val log = File(logs, DesktopLog.APP_LOG).readText()
        assertTrue(log.startsWith("Nitrate 1.2.3 on "), log)
        assertTrue("hello from the app" in log && "something went wrong" in log)
        assertTrue("the player fell over" in log && "player-thread" in log, log)
        assertEquals("the run before\n", File(logs, DesktopLog.APP_LOG_PREVIOUS).readText())
        assertEquals("mpv before\n", File(logs, DesktopLog.MPV_LOG_PREVIOUS).readText())
        assertFalse(File(logs, DesktopLog.MPV_LOG).exists(), "mpv starts its own each run")
        assertTrue(File(data, "last-crash.txt").readText().contains("the player fell over"))
        assertEquals(File(logs, DesktopLog.MPV_LOG).absolutePath, DesktopLog.mpvLog())

        // "Copy log": this run's, the one before, the player's.
        val text = DesktopLog.files(logs).text()
        assertTrue("===== nitrate.log =====" in text && "===== nitrate-previous.log =====" in text && "===== mpv-previous.log =====" in text, text)
    }

    @Test
    fun `a long log is copied from its end`() {
        val f = File(home, "long.log").apply { writeText("a".repeat(100) + "THE END") }
        assertEquals("…\n" + "a".repeat(3) + "THE END", DesktopLog.tail(f, 10))
        assertEquals(f.readText(), DesktopLog.tail(f, 1_000))
    }

    @Test
    fun `the marker says what was on and is gone after a clean stop`() {
        PlayingMarker.folder = File(home, "logs")
        PlayingMarker.started(PlayingMarker.Note("", VideoOutput.WINDOW, mediaOverlay = true))
        PlayingMarker.titled("The Night Reel, season 2, episode 5")
        PlayingMarker.refreshSwitched()
        val note = assertNotNull(PlayingMarker.takeLast())
        assertEquals("The Night Reel, season 2, episode 5", note.title)
        assertEquals(VideoOutput.WINDOW, note.output)
        assertTrue(note.mediaOverlay && note.refreshSwitched)
        assertEquals(3, note.risky().size)
        assertNull(PlayingMarker.takeLast(), "read once")

        PlayingMarker.started(PlayingMarker.Note("Film", VideoOutput.SOFTWARE, mediaOverlay = false))
        PlayingMarker.stopped()
        assertNull(PlayingMarker.takeLast())
        assertEquals(emptyList(), PlayingMarker.Note("Film", VideoOutput.SOFTWARE, mediaOverlay = false).risky())
    }

    @Test
    fun `the player writes the marker as it starts and clears it when it closes`() = runDesktopComposeUiTest(1280, 720) {
        val c = container()
        val mpv = FakeMpvPlayer()
        DesktopMpv.factory = { mpv }
        PlayingMarker.folder = File(home, "logs")
        val marker = File(home, "logs/playing.properties")
        var playing by mutableStateOf(true)
        setContent {
            NitrateTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                if (playing) PlayerScreen(actions, "m1", fromStart = true, onExit = {}, onEnded = {}, local = false, startMs = null, onPlayNext = null, clipEndMs = null, testPlay = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() && marker.exists() && "title=" in marker.readText() && marker.readText().substringAfter("title=").isNotBlank() }
        playing = false
        waitUntil(timeoutMillis = 5_000) { !marker.exists() }
        assertTrue(mpv.released)
    }

    @Test
    fun `the media overlay is shown only while it's on`() = runDesktopComposeUiTest(1280, 720) {
        val shown = java.util.concurrent.CopyOnWriteArrayList<MediaShown>()
        DesktopMediaControls.system = object : SystemMediaControls {
            override fun show(what: MediaShown) { shown += what }
            override fun clear() {}
        }
        val c = container()
        val settings = DesktopPlayerSettings.shared(c.platform.filesDir)
        settings.update { it.copy(mediaOverlay = false) }
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = false, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            NitrateTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, settings, local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() && session.item.value != null }
        waitForIdle()
        assertTrue(shown.isEmpty(), "off: nothing in Windows' overlay")
        settings.update { it.copy(mediaOverlay = true) }
        waitUntil(timeoutMillis = 5_000) { shown.isNotEmpty() }
        session.release()
    }

    @Test
    fun `after dying while playing, the next start offers the safer way and says what it switched`() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        val settings = DesktopPlayerSettings.shared(c.platform.filesDir)
        settings.update { it.copy(output = VideoOutput.WINDOW, mediaOverlay = true) }
        kotlinx.coroutines.runBlocking { c.playbackSettings.update { it.copy(frameRateMatch = dev.nitrate.core.playback.FrameRateMatch.ALWAYS) } }
        PlayingMarker.lastRun.value = PlayingMarker.Note("Nitrate", VideoOutput.WINDOW, mediaOverlay = true, refreshSwitched = true)
        setContent { NitrateTheme { LastRunOffer(c, settings) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Nitrate closed while playing")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Windows' media overlay", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("Video drawn by Nitrate", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(onAllNodes(hasText("Open log folder")).fetchSemanticsNodes().isNotEmpty())
        save("desktop-last-run-offer")
        val silent = dev.nitrate.testing.A11y.silent(this)
        check(silent.isEmpty()) { "a screen reader would say nothing for:\n" + silent.joinToString("\n") }
        onAllNodes(hasText("Play the safer way"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { PlayingMarker.lastRun.value == null }
        assertFalse(settings.values.value.mediaOverlay)
        assertEquals(VideoOutput.SOFTWARE, settings.values.value.output)
        assertEquals(dev.nitrate.core.playback.FrameRateMatch.SEAMLESS, kotlinx.coroutines.runBlocking { c.playbackSettings.current().frameRateMatch })
    }

    @Test
    fun `nothing is changed when the user keeps it as it is`() = runDesktopComposeUiTest(1280, 800) {
        val c = container()
        val settings = DesktopPlayerSettings.shared(c.platform.filesDir)
        settings.update { it.copy(output = VideoOutput.WINDOW, mediaOverlay = true) }
        PlayingMarker.lastRun.value = PlayingMarker.Note("Nitrate", VideoOutput.WINDOW, mediaOverlay = true)
        setContent { NitrateTheme { LastRunOffer(c, settings) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Keep as it is")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Keep as it is"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { PlayingMarker.lastRun.value == null }
        assertTrue(settings.values.value.mediaOverlay)
        assertEquals(VideoOutput.WINDOW, settings.values.value.output)
    }
}
