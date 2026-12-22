package dev.nitrate.mobile

import androidx.media3.common.text.Cue
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.pgs.PgsParser
import dev.nitrate.android.playback.PictureFetch
import dev.nitrate.android.playback.PictureSubtitleView
import dev.nitrate.android.playback.PictureTrack
import dev.nitrate.core.playback.SupFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A .sup file as the server hands PGS out (Media3's own decoder draws it, PictureSubtitleView):
 * split into display sets by core SupFile, each set decodes to a picture cue where the disc put it,
 * and a set with no picture clears the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PictureSubtitlesTest {
    /** Frames come as the test moves its clock on: left alone, each frame would bring the next one and the looper never rest. */
    @org.junit.Before fun framesFollowTheClock() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
    }

    private fun segment(ptsMs: Long, type: Int, data: ByteArray): ByteArray {
        val pts = ptsMs * 90
        return byteArrayOf('P'.code.toByte(), 'G'.code.toByte(),
            (pts shr 24).toByte(), (pts shr 16).toByte(), (pts shr 8).toByte(), pts.toByte(), 0, 0, 0, 0,
            type.toByte(), (data.size shr 8).toByte(), data.size.toByte()) + data
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** Presentation: a 1920x1080 plane, one object at (x, y); no objects clears. */
    private fun pcs(objects: Int, x: Int = 0, y: Int = 0) = bytes(0x07, 0x80, 0x04, 0x38, 0x10, 0, 1, 0x80, 0, 0, objects) +
        (if (objects > 0) bytes(0, 0, 0, 0, x shr 8, x and 0xFF, y shr 8, y and 0xFF) else ByteArray(0))

    /** Palette: colour 1 white and opaque. */
    private val pds = bytes(0, 0, 1, 235, 128, 128, 255)

    /** One 4x2 picture of colour 1, run-length coded: four pixels then end of line, twice. */
    private val ods = run {
        val rle = bytes(1, 1, 1, 1, 0, 0, 1, 1, 1, 1, 0, 0)
        val total = rle.size + 4
        bytes(0, 0, 0, 0xC0, total shr 16, (total shr 8) and 0xFF, total and 0xFF, 0, 4, 0, 2) + rle
    }

    private fun decode(parsed: SupFile.Parsed, set: SupFile.DisplaySet): List<Cue> {
        val out = mutableListOf<Cue>()
        PgsParser().parse(parsed.sections, set.offset, set.length, SubtitleParser.OutputOptions.allCues()) { out += it.cues }
        return out
    }

    @Test fun aSupFileDecodesToPicturesWhereTheDiscPutThem() {
        val file = segment(2_000, 0x16, pcs(1, x = 960, y = 540)) + segment(2_000, 0x14, pds) + segment(2_000, 0x15, ods) + segment(2_000, 0x80, ByteArray(0)) +
            segment(4_000, 0x16, pcs(0)) + segment(4_000, 0x80, ByteArray(0))
        val parsed = SupFile.parse(file)
        assertEquals(listOf(2_000L, 4_000L), parsed.sets.map { it.startMs })
        val cue = decode(parsed, parsed.sets[0]).single()
        assertNotNull(cue.bitmap)
        val bitmap = cue.bitmap!!
        assertEquals(4, bitmap.width)
        assertEquals(2, bitmap.height)
        assertEquals(0.5f, cue.position, 0.001f)
        assertEquals(0.5f, cue.line, 0.001f)
        // The next set has no picture: the screen clears.
        assertTrue(decode(parsed, parsed.sets[1]).isEmpty())
    }

    /** The first ask fails the way a server still copying does; the view asks again and gets the file. */
    @Test fun aFileNotReadyYetIsAskedForAgain() {
        val file = segment(2_000, 0x16, pcs(0)) + segment(2_000, 0x80, ByteArray(0))
        val asks = java.util.concurrent.atomic.AtomicInteger()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { call ->
            if (asks.incrementAndGet() == 1) call.sendResponseHeaders(504, -1)
            else { call.sendResponseHeaders(200, file.size.toLong()); call.responseBody.use { it.write(file) } }
            call.close()
        }
        server.start()
        try {
            val heard = java.util.concurrent.LinkedBlockingQueue<PictureFetch>()
            val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
            val view = PictureSubtitleView(activity)
            activity.setContentView(view)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            view.setTrack(PictureTrack("a", "http://127.0.0.1:${server.address.port}/", emptyMap(), heard = { heard += it }))
            assertEquals(PictureFetch.Again("HTTP 504"), heard.poll(10, java.util.concurrent.TimeUnit.SECONDS))
            val ready = heard.poll(20, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue("$ready", ready is PictureFetch.Ready && ready.sets == 1)
            view.setTrack(null)
        } finally {
            server.stop(0)
        }
    }

    /** With the Companion: asked for from where the film is, and again from where a jump lands. */
    @Test fun subtitlesComeFromWhereTheFilmIs() {
        val asked = java.util.concurrent.LinkedBlockingQueue<String>()
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        server.createContext("/live") { call ->
            val from = call.requestURI.query.substringAfter("startMs=").toLong()
            call.responseHeaders.add("Nitrate-Subtitles", "live")
            call.sendResponseHeaders(200, 0)
            runCatching {
                call.responseBody.write(segment(from, 0x16, pcs(0)) + segment(from, 0x80, ByteArray(0)))
                call.responseBody.flush()
                asked += call.requestURI.query
                // The film goes on: the answer stays open until the player leaves.
                while (true) { Thread.sleep(200); call.responseBody.write(segment(0, 0xFF, ByteArray(0))); call.responseBody.flush() }
            }
        }
        server.start()
        try {
            var position = 600_000L
            val player = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(androidx.media3.common.Player::class.java)) { _, method, _ ->
                if (method.name == "getCurrentPosition") position else null
            } as androidx.media3.common.Player
            val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
            val view = PictureSubtitleView(activity)
            activity.setContentView(view)
            val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            main.idleFor(java.time.Duration.ofMillis(100))
            view.player = player
            val base = "http://127.0.0.1:${server.address.port}"
            view.setTrack(PictureTrack("a", "$base/whole", emptyMap(), liveUrl = "$base/live"))
            assertEquals("startMs=600000", asked.poll(10, java.util.concurrent.TimeUnit.SECONDS))
            // Playing on asks for nothing new.
            repeat(30) { position += 33; main.idleFor(java.time.Duration.ofMillis(33)) }
            assertTrue(asked.isEmpty())
            position = 1_800_000
            repeat(30) { main.idleFor(java.time.Duration.ofMillis(33)) }
            assertEquals("startMs=1800000", asked.poll(10, java.util.concurrent.TimeUnit.SECONDS))
            view.setTrack(null)
        } finally {
            server.stop(0)
        }
    }
}
