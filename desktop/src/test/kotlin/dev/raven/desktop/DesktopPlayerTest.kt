package dev.raven.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation.compose.rememberNavController
import dev.raven.android.AppContainer
import dev.raven.core.downloads.MemoryDownloadStore
import dev.raven.core.model.StreamKind
import dev.raven.core.update.UpdateChannel
import dev.raven.mobile.ui.AppActions
import dev.raven.mobile.ui.DesktopPlayer
import dev.raven.mobile.ui.DesktopPlayerSession
import dev.raven.mobile.ui.DesktopPlayerSettings
import dev.raven.mobile.ui.RavenTheme
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The desktop player with a fake mpv (no libmpv in CI): what it asks mpv to play, how it reports to
 * the server, switching tracks, falling back to the server's conversion, and the controls.
 */
@OptIn(ExperimentalTestApi::class)
class DesktopPlayerTest {
    private fun container(server: PlayingServer): AppContainer {
        val home = kotlin.io.path.createTempDirectory("raven-player-test").toFile()
        val platform = DesktopPlatform(DesktopVersion("0.1.0", 1, UpdateChannel.NONE), DesktopFolders(File(home, "data"), File(home, "cache"), File(home, "downloads")))
        return AppContainer(platform, "test", "0", serverOverride = server, downloadStoreOverride = MemoryDownloadStore())
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!check()) {
            if (System.currentTimeMillis() > end) error("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `plays the file as it is from the resume point, reports it, and switches tracks in mpv`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(container(server), reported = true, player = mpv)
        session.load("m1", fromStart = false, startMs = null)
        waitFor("the file") { mpv.loads.isNotEmpty() }
        val media = mpv.loads.single()
        assertTrue(media.url.endsWith("/Videos/m1/stream?static=true"))
        assertEquals(server.authorizationHeader(), media.headers["Authorization"])
        assertEquals(2_100.0, media.startSeconds, "from the resume point")
        assertEquals(1, media.audioId, "English, the server's pick, is the file's first audio")
        // The file's forced "Signs & Songs" track (its second subtitle) goes with English audio: the trusted tag comes before the server's "off".
        assertEquals(2, media.subtitleId)
        assertEquals(listOf("http://192.168.1.20:8096/Videos/m1/Subtitles/9/Stream.srt"), media.subtitleUrls)
        waitFor("the start report") { "start DIRECT_PLAY at 2100000" in server.reports }

        session.selectTrack(StreamKind.AUDIO, 2)
        waitFor("Japanese") { "aid=2" in mpv.calls }
        // The French file comes after the file's two subtitles.
        session.selectTrack(StreamKind.SUBTITLE, 9)
        waitFor("French") { "sid=3" in mpv.calls }
        assertEquals(1, mpv.loads.size, "switched in mpv, never restarted")
        waitFor("the plan") { session.plan.value?.let { it.audioIndex == 2 && it.subtitleIndex == 9 } == true }

        session.release()
        assertTrue(mpv.released)
        assertTrue("stopped DIRECT_PLAY" in server.reports)
    }

    @Test
    fun `clearer dialogue and night are set on mpv for the track playing`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val c = container(server)
        kotlinx.coroutines.runBlocking { c.playbackSettings.update { it.copy(dialogueBoost = true) } }
        val session = DesktopPlayerSession(c, reported = false, player = mpv)
        session.load("m1", fromStart = false, startMs = null)
        waitFor("the sound filter") { mpv.calls.any { it.startsWith("af=lavfi=[") } }
        assertTrue(session.soundProcessing.value.toString().contains("smode_clearer_dialogue"), session.soundProcessing.value.toString())
        // Back to Normal: the filter goes.
        kotlinx.coroutines.runBlocking { c.playbackSettings.update { it.copy(dialogueBoost = false) } }
        waitFor("no filter") { "af= channels=null" in mpv.calls }
        session.release()
    }

    @Test
    fun `when mpv can't play the file, the server converts it once from the same spot`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(container(server), reported = true, player = mpv)
        session.load("m2", fromStart = true, startMs = null)
        waitFor("the file") { mpv.loads.isNotEmpty() }
        mpv.state.update { it.copy(positionSeconds = 30.0, error = "unsupported codec") }
        waitFor("the conversion") { mpv.loads.size == 2 }
        assertEquals(listOf(false, true), server.resolved)
        assertTrue(mpv.loads[1].url.endsWith("master.m3u8"))
        waitFor("reports") { "start TRANSCODE at 30000" in server.reports }
        assertTrue("stopped DIRECT_PLAY" in server.reports)
        session.release()
    }

    @Test
    fun `a skip mpv can't take offers to repackage it, and the log is kept when it closes`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val c = container(server)
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m2", fromStart = true, startMs = null)
        waitFor("the file") { mpv.loads.isNotEmpty() && session.plan.value != null }
        mpv.state.update { it.copy(seekable = false) }
        session.seekBy(30_000)
        assertTrue(session.skipOffer.value, "offers to repackage")
        assertFalse(mpv.calls.any { it.startsWith("seek=") }, "no seek mpv can't take")
        session.repackageForSkipping()
        waitFor("repackaged") { mpv.loads.size == 2 }
        assertEquals(listOf(false, true), server.repackaged)
        assertFalse(session.skipOffer.value)
        session.seekBy(30_000)
        assertTrue(mpv.calls.any { it.startsWith("seek=") }, "the repackaged stream skips")
        session.release()
        waitFor("the kept log") { c.lastPlaybackLog("m2") != null }
        assertTrue(c.lastPlaybackLog("m2")!!.isNotBlank())
    }

    @Test
    fun `a song's lyrics show over the player, and Write opens the writing pane beside the video`() = runDesktopComposeUiTest(1280, 800) {
        val lyrics = dev.raven.core.music.Lyrics(listOf(dev.raven.core.music.LyricLine("The first line of the song", 0)), synced = true)
        val c = container(PlayingServer(songLyrics = mapOf("m1" to lyrics)))
        kotlinx.coroutines.runBlocking { c.plugins.setEnabled(dev.raven.core.writing.WritingPlugin.id, true) }
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            RavenTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        moveMouse()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Lyrics")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Lyrics"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("The first line of the song")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("More"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Write beside the video")).fetchSemanticsNodes().isNotEmpty() }
        save("player-more")
        onAllNodes(hasText("Write beside the video"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Split", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        save("player-writing")
        session.release()
    }

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val out = File("build/outputs/desktop").apply { mkdirs() }
        javax.imageio.ImageIO.write(onAllNodes(androidx.compose.ui.test.isRoot()).onLast().captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }

    @Test
    fun `More picks the sound and Info sends this playback's log, as on the phone`() = runDesktopComposeUiTest(1280, 800) {
        val fake = dev.raven.testing.FakeServer()
        val c = container(PlayingServer(fake))
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            RavenTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        moveMouse()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("More") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("More"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Clearer dialogue")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasText("Send a report…")).fetchSemanticsNodes().isNotEmpty(), "More offers a report")
        onAllNodes(hasText("Clearer dialogue"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { kotlinx.coroutines.runBlocking { dev.raven.core.playback.SoundMode.of(c.playbackSettings.current()) } == dev.raven.core.playback.SoundMode.CLEARER_DIALOGUE }
        onAllNodes(hasText("Close"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Clearer dialogue")).fetchSemanticsNodes().isEmpty() && onAllNodes(hasContentDescription("More") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("More"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Playback info")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Playback info"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Playing")).fetchSemanticsNodes().isNotEmpty() }
        // Info's report is the one report dialog, with this playback in it.
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Send a report…")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Send a report…"))[0].performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Send") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Send") and androidx.compose.ui.test.isEnabled())[0].performClick()
        waitUntil(timeoutMillis = 10_000) { fake.clientLogs.isNotEmpty() }
        assertTrue("This playback" in fake.clientLogs.single(), fake.clientLogs.single().take(200))
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("OK")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("OK"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Path: from the file to the screen")).fetchSemanticsNodes().isNotEmpty() }
        session.release()
    }

    @Test
    fun `Info's fixes convert from here, and play the original again`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val c = container(server)
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        waitFor("the file") { mpv.loads.size == 1 }
        val diagnosis = kotlinx.coroutines.runBlocking { session.diagnosis(c.capabilities) }
        assertTrue(diagnosis != null, "a diagnosis for a streamed play")
        session.applyFix(dev.raven.core.playback.PlaybackFix.Convert(dev.raven.core.words.Words.plain("Have the server convert it"), null))
        waitFor("converted") { mpv.loads.size == 2 }
        assertTrue(server.resolved.last(), "asked the server to convert")
        session.applyFix(dev.raven.core.playback.PlaybackFix.PlayOriginal(dev.raven.core.words.Words.plain("Play the original"), null))
        waitFor("as it is") { mpv.loads.size == 3 }
        assertFalse(server.resolved.last(), "the file as it is again")
        session.release()
    }

    @Test
    fun `More finds subtitles on the server and plays on with the new one, and lists devices to play on`() = runDesktopComposeUiTest(1280, 800) {
        val fake = dev.raven.testing.FakeServer()
        val c = container(PlayingServer(fake))
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            RavenTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        moveMouse()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("More") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("More"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Find subtitles…")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Find subtitles…"))[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Matches this file", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val loadsBefore = mpv.loads.size
        onAllNodes(hasText("Film.2019.1080p.eng"))[0].performClick()
        waitUntil(timeoutMillis = 10_000) { fake.subtitlesDownloaded.isNotEmpty() && mpv.loads.size > loadsBefore }
        // Plays on with the downloaded subtitle.
        waitUntil(timeoutMillis = 5_000) { session.plan.value?.subtitleIndex == 5 }

        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("More") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("More"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Play on…")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Play on…"))[0].performScrollTo().performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Living room TV")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Back"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Find subtitles…")).fetchSemanticsNodes().isNotEmpty() }
        session.release()
    }

    @Test
    fun `the controls fade though the same mouse position keeps being reported, and come back on a real move`() = runDesktopComposeUiTest(1280, 720) {
        val c = container(PlayingServer())
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            RavenTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        fun up() = onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().isNotEmpty()
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        waitForIdle()
        assertTrue(!up(), "hidden as a title starts")
        moveMouse()
        waitUntil(timeoutMillis = 5_000) { up() }
        val still = androidx.compose.ui.geometry.Offset(400f, 300f)
        onNodeWithTag("player").performMouseInput { moveTo(still) }
        // Windows reports "moved" to the same spot while a window over mpv's redraws: not a move.
        repeat(16) {
            onNodeWithTag("player").performMouseInput { moveTo(still) }
            mainClock.advanceTimeBy(250)
        }
        waitUntil(timeoutMillis = 10_000) { !up() }
        onNodeWithTag("player").performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(500f, 360f)) }
        waitUntil(timeoutMillis = 5_000) { up() }
        session.release()
    }

    @Test
    fun `the controls play, pause, jump, skip the intro and pick tracks`() = runDesktopComposeUiTest(1280, 720) {
        val server = PlayingServer(segments = listOf(PlayingServer.INTRO))
        val c = container(server)
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            RavenTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        moveMouse()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("Pause")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("Pause"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { "pause" in mpv.calls }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Play")).fetchSemanticsNodes().isNotEmpty() }

        // The keyboard: Space plays, → jumps 10 seconds.
        onNodeWithTag("player").performKeyInput { pressKey(Key.Spacebar) }
        waitUntil(timeoutMillis = 5_000) { "play" in mpv.calls }
        onNodeWithTag("player").performKeyInput { pressKey(Key.DirectionRight) }
        waitUntil(timeoutMillis = 5_000) { "seek=10" in mpv.calls }

        // In the intro: "Skip intro" jumps to its end.
        mpv.state.update { it.copy(positionSeconds = 70.0) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Skip intro")).fetchSemanticsNodes().isNotEmpty() }
        save("desktop-player")
        val silent = dev.raven.testing.A11y.silent(this)
        check(silent.isEmpty()) { "a screen reader would say nothing for:\n" + silent.joinToString("\n") }
        onAllNodes(hasText("Skip intro"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { "seek=120" in mpv.calls }

        // Audio: the file's tracks, switched in mpv.
        onAllNodes(hasText("Audio"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Japanese", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Japanese", substring = true))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { "aid=2" in mpv.calls }
        session.release()
    }

    @Test
    fun `what was asked as Play was pressed is what plays, and a resumed film may start on a full frame`() {
        val server = PlayingServer()
        val c = container(server)
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        c.playAhead.begin("m1")
        session.load("m1", fromStart = false, startMs = null)
        val end = System.currentTimeMillis() + 10_000
        while (mpv.loads.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals(1, server.resolved.size, "asked once")
        assertEquals(mpv.loads.single().startSeconds > 0, mpv.loads.single().resuming)
        session.release()
    }

    @Test
    fun `the controls take the theme's shapes, and a small window keeps every button`() = runDesktopComposeUiTest(760, 480) {
        val c = container(PlayingServer())
        kotlinx.coroutines.runBlocking { c.displaySettings.savePrefs("user-1", dev.raven.core.pages.DisplayPrefs(appTheme = dev.raven.core.look.AppTheme.POSTER_BOARD)) }
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        setContent {
            dev.raven.mobile.ui.ProvideDisplayPrefs(c, "user-1") {
                RavenTheme {
                    val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                    DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
                }
            }
        }
        waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
        moveMouse()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().isNotEmpty() }
        save("desktop-player-small")
        session.release()
    }

    @Test
    fun `picture in picture shows play and the way back, and Esc leaves it`() = runDesktopComposeUiTest(480, 270) {
        val server = PlayingServer()
        val c = container(server)
        val mpv = FakeMpvPlayer()
        val session = DesktopPlayerSession(c, reported = false, player = mpv)
        session.load("m1", fromStart = true, startMs = null)
        dev.raven.mobile.platform.DesktopWindow.pip.value = true
        try {
            setContent {
                RavenTheme {
                    val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                    DesktopPlayer(actions, session, DesktopPlayerSettings.shared(c.platform.filesDir), local = false, onExit = {}, onEnded = {}, onPlayNext = null, clipEndMs = null)
                }
            }
            waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
            moveMouse()
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Full size")).fetchSemanticsNodes().isNotEmpty() }
            // Only play/pause and the way back: no timeline, no menus.
            assertTrue(onAllNodes(hasContentDescription("Timeline")).fetchSemanticsNodes().isEmpty())
            save("desktop-player-pip")
            val silent = dev.raven.testing.A11y.silent(this)
            check(silent.isEmpty()) { "a screen reader would say nothing for:\n" + silent.joinToString("\n") }
            onNodeWithTag("player").performKeyInput { pressKey(Key.Escape) }
            waitUntil(timeoutMillis = 5_000) { !dev.raven.mobile.platform.DesktopWindow.pip.value }
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Picture in picture")).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            dev.raven.mobile.platform.DesktopWindow.pip.value = false
            session.release()
        }
    }

    @Test
    fun `a quality chosen in More plays on from here, stays for the next episode and goes when the player is left`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer()
        val c = container(server)
        c.playersOpen.value = 1
        val session = DesktopPlayerSession(c, reported = true, player = mpv)
        session.load("m2", fromStart = true, startMs = null)
        waitFor("the file") { mpv.loads.isNotEmpty() && session.plan.value != null }
        assertEquals(null to null, server.limits.last(), "at home the settings' own limit")
        mpv.state.update { it.copy(positionSeconds = 30.0) }
        c.choosePlayerQuality(dev.raven.core.downloads.DownloadQuality.MEDIUM)
        session.qualityChosen()
        waitFor("the smaller stream") { mpv.loads.size == 2 }
        assertEquals(4_160_000 to 720, server.limits.last())
        assertEquals(30.0, mpv.loads[1].startSeconds, "from where it was")
        // The next episode's player opens as this one closes.
        c.playersOpen.value = 0
        Thread.sleep(300)
        c.playersOpen.value = 1
        Thread.sleep(3_500)
        assertEquals(dev.raven.core.downloads.DownloadQuality.MEDIUM, c.playerQuality.value)
        // Automatic again: the settings' limit, not what was chosen.
        c.choosePlayerQuality(null)
        session.qualityChosen()
        waitFor("the file again") { mpv.loads.size == 3 }
        assertEquals(null to null, server.limits.last())
        c.choosePlayerQuality(dev.raven.core.downloads.DownloadQuality.LOW)
        session.release()
        c.playersOpen.value = 0
        waitFor("the player left") { c.playerQuality.value == null }
    }
}
