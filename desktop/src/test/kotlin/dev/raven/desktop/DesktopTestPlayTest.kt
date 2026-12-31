package dev.raven.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation.compose.rememberNavController
import dev.raven.android.AppContainer
import dev.raven.core.downloads.MemoryDownloadStore
import dev.raven.core.playback.ChannelLevel
import dev.raven.core.playback.MpvDecoding
import dev.raven.core.playback.TestPlay
import dev.raven.core.playback.TestPlayResult
import dev.raven.core.update.UpdateChannel
import dev.raven.mobile.ui.AppActions
import dev.raven.mobile.ui.DesktopChannelMeter
import dev.raven.mobile.ui.DesktopMpv
import dev.raven.mobile.ui.DesktopPlayer
import dev.raven.mobile.ui.DesktopPlayerSession
import dev.raven.mobile.ui.DesktopPlayerSettings
import dev.raven.mobile.ui.RavenTheme
import dev.raven.mobile.ui.PlayerScreen
import dev.raven.mobile.ui.SoundLevels
import dev.raven.mobile.ui.runTestPlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The playback overview's test play in the desktop's player, and Info's channel levels, with a fake mpv. */
@OptIn(ExperimentalTestApi::class)
class DesktopTestPlayTest {
    private fun container(server: PlayingServer): AppContainer {
        val home = kotlin.io.path.createTempDirectory("raven-test-play").toFile()
        val platform = DesktopPlatform(DesktopVersion("0.1.0", 1, UpdateChannel.NONE), DesktopFolders(File(home, "data"), File(home, "cache"), File(home, "downloads")))
        return AppContainer(platform, "test", "0", serverOverride = server, downloadStoreOverride = MemoryDownloadStore())
    }

    private val decoding = MpvDecoding(hwdec = "d3d11va", videoCodec = "hevc", audioCodec = "eac3", audioOut = "spdif-eac3", droppedFrames = 2, networkBps = 90_000_000)

    /** Plays on ten times as fast as a clock would, waiting [stallAt] once and failing where told. */
    private fun playing(mpv: FakeMpvPlayer, server: PlayingServer, onLook: (Double) -> Unit = {}): TestPlayResult = runBlocking {
        val c = container(server)
        val session = DesktopPlayerSession(c, reported = false, player = mpv, keepsLog = false, testPlay = true)
        val run = async(Dispatchers.Default) { session.runTestPlay("m1", c.capabilities) { } }
        val end = System.currentTimeMillis() + 60_000
        while (run.isActive && System.currentTimeMillis() < end) {
            delay(50)
            if (mpv.loads.isEmpty() || session.plan.value == null) continue
            if (mpv.state.value.loaded && !mpv.state.value.buffering) mpv.state.update { it.copy(positionSeconds = it.positionSeconds + 0.5) }
            onLook(mpv.state.value.positionSeconds)
        }
        run.await().also { session.release() }
    }

    @Test
    fun `a test play starts a few minutes in, jumps ahead, tells what happened and reports nothing`() {
        val server = PlayingServer()
        val mpv = FakeMpvPlayer().apply { decodes = decoding }
        var stalled = false
        val from = TestPlay.startAt(runBlocking { server.getItem("m1") }.runtimeMs) / 1000.0
        val result = playing(mpv, server) { at ->
            // A wait for the network part-way, before the jump.
            if (!stalled && at > from + 4) { stalled = true; mpv.state.update { it.copy(buffering = true) }; Thread { Thread.sleep(500); mpv.state.update { it.copy(buffering = false) } }.start() }
        }
        assertEquals(from, mpv.loads.single().startSeconds)
        assertTrue("seek=${(from + TestPlay.SEEK_TO_MS / 1000).toLong()}" in mpv.calls, mpv.calls.toString())
        assertNull(result.error)
        assertEquals(2, result.droppedFrames)
        assertTrue(result.playedMs in 28_000..30_000, "${result.playedMs}")
        val smooth = assertNotNull(result.trail).trails.first { it.title.key == "trail_smoothness" }.steps.associateBy { it.step.key }
        assertNotNull(smooth["trail_start"])
        assertNotNull(smooth.getValue("trail_stalls").differs, "the wait is counted")
        assertNull(smooth.getValue("trail_seek").differs)
        assertEquals("trail_surround_still_went_out", smooth.getValue("trail_seek").why?.key)
        assertNull(smooth["trail_sound_picture"], "nothing here watched the sync")
        assertTrue(server.reports.isEmpty(), "never reported: ${server.reports}")
    }

    @Test
    fun `a file mpv can't jump in ends the test with that, and one that can't play says why`() {
        val seekless = FakeMpvPlayer().apply { decodes = decoding }
        val stuck = playing(seekless, PlayingServer()) { seekless.state.update { it.copy(seekable = false) } }
        assertEquals("trail_seeking_failed", stuck.trail!!.trails.first { it.title.key == "trail_smoothness" }.steps.first { it.step.key == "trail_seek" }.differs?.key)

        val broken = FakeMpvPlayer().apply { fails = "unsupported codec" }
        val server = PlayingServer()
        val failed = playing(broken, server)
        assertNotNull(failed.error)
        assertEquals(0, failed.playedMs)
        assertTrue(server.resolved.last(), "the server's conversion was tried first, as in any play")
    }

    @Test
    fun `the player counts a test play down, gives its result and goes on`() = runDesktopComposeUiTest(1280, 720) {
        val mpv = FakeMpvPlayer().apply { decodes = decoding }
        val before = DesktopMpv.factory
        DesktopMpv.factory = { mpv }
        try {
            assertTrue(dev.raven.mobile.platform.canTestPlay)
            val server = PlayingServer(segments = listOf(PlayingServer.INTRO.copy(startMs = 0, endMs = 2_000_000)))
            val c = container(server)
            var result: TestPlayResult? = null
            var ended = 0
            setContent {
                RavenTheme {
                    val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                    if (ended == 0) PlayerScreen(actions, "m1", fromStart = true, onExit = {}, onEnded = { ended++ }, local = false, startMs = null, onPlayNext = null, clipEndMs = null, testPlay = { result = it })
                }
            }
            waitUntil(timeoutMillis = 10_000) { mpv.loads.isNotEmpty() }
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("s left", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodes(hasText("Skip intro")).fetchSemanticsNodes().isEmpty(), "nothing offered over a test")
            save("player-test-play")
            waitUntil(timeoutMillis = 60_000) {
                mpv.state.update { it.copy(positionSeconds = it.positionSeconds + 0.2) }
                Thread.sleep(20)
                ended > 0
            }
            assertNull(result?.error)
            assertTrue(result!!.trail != null)
            assertTrue(server.reports.isEmpty(), server.reports.toString())
        } finally {
            DesktopMpv.factory = before
        }
    }

    @Test
    fun `levels show when they're heard, hold their peaks, and fall silent when paused`() {
        val mpv = FakeMpvPlayer()
        var clock = 10_000L
        val meter = DesktopChannelMeter(mpv, CoroutineScope(Dispatchers.Default), now = { clock })
        mpv.sound = SoundLevels(listOf(ChannelLevel(-20.0, -6.0), ChannelLevel(-40.0, -30.0)), "stereo")
        meter.read()
        assertNull(meter.levels(), "measured, not heard yet")
        clock += DesktopChannelMeter.LEAD_MS
        assertEquals(-20.0, meter.levels()!![0].rmsDb)
        mpv.sound = SoundLevels(listOf(ChannelLevel(-50.0, -45.0), ChannelLevel(-40.0, -30.0)), "stereo")
        meter.read()
        clock += DesktopChannelMeter.LEAD_MS
        assertEquals(ChannelLevel(-50.0, -6.0), meter.levels()!![0], "the peak's mark stays")
        mpv.pause()
        meter.read()
        clock += DesktopChannelMeter.LEAD_MS
        assertEquals(-120.0, meter.levels()!![0].rmsDb)
        // Sent untouched: nothing to measure, not old levels.
        mpv.sound = null
        meter.read()
        assertNull(meter.levels())
    }

    @Test
    fun `Info shows each channel's level while it's open`() = runDesktopComposeUiTest(1280, 1000) {
        val c = container(PlayingServer())
        val mpv = FakeMpvPlayer().apply { decodes = decoding.copy(audioOut = "float", audioChannels = 2) }
        mpv.sound = SoundLevels(listOf(-18.0, -20.0, -12.0, -31.0, -27.0, -29.0).map { ChannelLevel(it, it + 9) }, "5.1")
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
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Playback info")).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Playback info"))[0].performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Subwoofer")).fetchSemanticsNodes().isNotEmpty() && onAllNodes(hasText("−3 dB")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("measure=true" in mpv.calls)
        onAllNodes(hasText("Surround right"))[0].performScrollTo()
        save("player-info-levels")
        onAllNodes(hasText("Close"))[0].performClick()
        waitUntil(timeoutMillis = 5_000) { "measure=false" in mpv.calls }
        session.release()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionsProvider.save(name: String) {
        val out = File("build/outputs/desktop").apply { mkdirs() }
        // The dialog is a root of its own, drawn last.
        val roots = onAllNodes(androidx.compose.ui.test.isRoot())
        javax.imageio.ImageIO.write(roots[roots.fetchSemanticsNodes().size - 1].captureToImage().toAwtImage(), "png", File(out, "$name.png"))
    }
}
