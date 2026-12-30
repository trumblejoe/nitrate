package dev.raven.mobile

import androidx.activity.ComponentActivity
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import dev.raven.android.AppContainer
import dev.raven.android.playback.PlaybackSession
import dev.raven.core.model.MediaSource
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.testing.FakeServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.net.InetSocketAddress

/**
 * A converted stream whose third piece holds film from much later, as if it came next: playback
 * goes back to where it was, never gives the false place, and the log says which piece was wrong.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class LeapTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()
    private lateinit var http: HttpServer

    /** What to answer for piece [n] of stream s: the piece whose bytes are sent. */
    private var answer: (stream: String, n: Int) -> Int = { _, n -> n }

    private fun bytes(n: Int) = javaClass.classLoader!!.getResourceAsStream("pieces/$n.ts")!!.readBytes()

    @Before fun start() {
        // As much sound as each frame really holds (1024 samples, as float): the player's clock runs on it.
        org.robolectric.shadows.ShadowMediaCodec.addDecoder(
            "media3.audio.aac", org.robolectric.shadows.ShadowMediaCodec.CodecConfig(50_000, 50_000) { _, out -> out.put(ByteArray(1024 * 4)) },
        )
        http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val body = if (path.endsWith(".m3u8")) (
                "#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n" +
                    (0 until PIECES).joinToString("") { "#EXTINF:2.0,\nhls1/main/$it.ts?runtimeTicks=${it * 20_000_000L}\n" } + "#EXT-X-ENDLIST\n"
                ).toByteArray()
            else bytes(answer(path.split('/')[1], path.substringAfterLast('/').removeSuffix(".ts").toInt()))
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
    }

    @After fun stop() = http.stop(0)

    /** Plays to [untilMs] and gives the log, the places it gave on the way, and how often the server was asked how to play. */
    private fun play(untilMs: Long): Triple<List<String>, List<Long>, Int> {
        var streams = 0
        val places = mutableListOf<Long>()
        var log = emptyList<String>()
        val server = FakeServer().apply {
            playbackPlanFor = { _, _, _ ->
                streams++
                PlaybackPlan(
                    itemId = "m1", url = "http://127.0.0.1:${http.address.port}/s$streams/main.m3u8", method = PlayMethod.TRANSCODE, playSessionId = "p$streams",
                    source = MediaSource("s1", "mkv", null, emptyList()), isHls = true, audioIndex = null, subtitleIndex = -1,
                    externalSubtitles = emptyList(), transcodeReasons = emptyList(),
                )
            }
        }
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            val session = PlaybackSession(activity, container.server, container.playbackSettings, "This device", onEnded = {})
            session.load("m1", fromStart = true)
            val end = System.currentTimeMillis() + 60_000
            while (System.currentTimeMillis() < end && session.error.value == null && (places.lastOrNull() ?: 0) < untilMs) {
                ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(10)
                places += session.player.currentPosition
            }
            log = session.eventLog()
            println("EVENTS " + log.joinToString("\n"))
            assertEquals(null, session.error.value)
            session.release()
        }
        return Triple(log, places, streams)
    }

    @Test fun aWrongPieceIsPlayedAgainFromWhereItWas() {
        var wrong = 1
        answer = { _, n -> if (n == 2 && wrong-- > 0) 14 else n }
        val (log, places, streams) = play(9_000)
        assertTrue(places.max().toString(), places.max() < 15_000)
        assertTrue(log.any { "Playback leaped" in it && "loading it again" in it })
        assertTrue(log.any { "Piece 2 for 0:00:04" in it && "holds 0:00:28 of the film" in it })
        assertEquals(1, streams)
    }

    @Test fun wrongAgainAsksForANewStream() {
        answer = { stream, n -> if (n == 2 && stream == "s1") 14 else n }
        val (log, places, streams) = play(9_000)
        assertTrue(places.max().toString(), places.max() < 15_000)
        assertTrue(log.any { "a new stream" in it })
        assertEquals(2, streams)
    }

    private companion object { const val PIECES = 20 }
}
