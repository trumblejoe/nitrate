package dev.nitrate.mobile

import androidx.activity.ComponentActivity
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import dev.nitrate.android.AppContainer
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.core.model.ExternalSubtitle
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SubtitleDelivery
import dev.nitrate.testing.FakeServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress

/**
 * A file the server can't find (moved or replaced since the library was last scanned) is said as
 * missing rather than handed to the server to convert, which can't read it either; a missing
 * subtitle file only drops the subtitles.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class MissingFileTest {
    private lateinit var http: HttpServer
    private val base get() = "http://127.0.0.1:${http.address.port}"

    /** One second of silent 8 kHz mono WAV. */
    private fun wav(): ByteArray {
        fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        val data = ByteArray(16_000)
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray()); out.write(le32(36 + data.size)); out.write("WAVEfmt ".toByteArray())
        out.write(le32(16)); out.write(le16(1)); out.write(le16(1)); out.write(le32(8000)); out.write(le32(16000)); out.write(le16(2)); out.write(le16(16))
        out.write("data".toByteArray()); out.write(le32(data.size)); out.write(data)
        return out.toByteArray()
    }

    @Before fun start() {
        http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val sound = wav()
        http.createContext("/") { exchange ->
            if (exchange.requestURI.path == "/ok.wav") {
                exchange.responseHeaders.add("Content-Type", "audio/wav")
                exchange.sendResponseHeaders(200, sound.size.toLong())
                exchange.responseBody.use { it.write(sound) }
            } else {
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
            }
        }
        http.start()
    }

    @After fun stop() = http.stop(0)

    private fun plan(url: String, subtitle: Int?) = PlaybackPlan(
        itemId = "m1", url = url, method = PlayMethod.DIRECT_PLAY, playSessionId = null,
        source = MediaSource("s1", "wav", null, listOf(MediaStream(3, StreamKind.SUBTITLE, codec = "subrip", language = "eng", isExternal = true, delivery = SubtitleDelivery.EXTERNAL))),
        isHls = false, audioIndex = null, subtitleIndex = subtitle ?: -1,
        externalSubtitles = if (subtitle == 3) listOf(ExternalSubtitle(3, "$base/Videos/m1/s1/Subtitles/3/Stream.srt", "application/x-subrip", "eng", "English")) else emptyList(),
        transcodeReasons = emptyList(),
    )

    private fun play(server: FakeServer, until: (PlaybackSession) -> Boolean): PlaybackSession {
        var session: PlaybackSession? = null
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            session = PlaybackSession(activity, container.server, container.playbackSettings, "This device", onEnded = {})
            session!!.load("m1", fromStart = true, subtitleIndex = 3)
            val end = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < end && !until(session!!)) {
                ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(10)
            }
        }
        return session!!
    }

    @Test fun aMissingVideoFileIsSaidAsMissingAndNotConverted() {
        val server = FakeServer().apply { playbackPlanFor = { _, _, subtitle -> plan("$base/Videos/m1/stream", subtitle) } }
        val session = play(server) { it.error.value != null }
        println("EVENTS " + session.eventLog().joinToString(" | "))
        assertTrue(session.error.value.orEmpty(), session.error.value.orEmpty().startsWith("This file is missing on the server."))
        // Asked once, never again to convert.
        assertTrue(server.playbackAsks.none { it.first })
        session.release()
    }

    @Test fun aMissingSubtitleFileNeverStopsThePlayOrHasItConverted() {
        val server = FakeServer().apply { playbackPlanFor = { _, _, subtitle -> plan("$base/ok.wav", subtitle) } }
        val session = play(server) { it.error.value != null || it.player.playbackState == Player.STATE_READY || it.player.playbackState == Player.STATE_ENDED }
        println("EVENTS " + session.eventLog().joinToString(" | "))
        assertEquals(null, session.error.value)
        assertTrue(session.player.playbackState == Player.STATE_READY || session.player.playbackState == Player.STATE_ENDED)
        assertTrue(server.playbackAsks.none { it.first })
        session.release()
    }
}
