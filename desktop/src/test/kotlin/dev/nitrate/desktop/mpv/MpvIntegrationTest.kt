package dev.nitrate.desktop.mpv

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.ui.MpvConfig
import dev.nitrate.mobile.ui.MpvMedia
import dev.nitrate.mobile.ui.VideoOutput
import kotlinx.coroutines.cancel
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The real libmpv through JNA, when this machine has one (a developer's Linux or macOS with mpv
 * installed, or NITRATE_MPV_DIR pointing at the Windows build) and ffmpeg to make a clip; skipped
 * otherwise, as on CI. Plays a few seconds of colour bars with the software picture and checks a
 * frame arrives, that it pauses and seeks.
 */
@OptIn(ExperimentalTestApi::class)
class MpvIntegrationTest {
    @Test
    fun `libmpv plays a clip into Nitrate's picture`() {
        val lib = LibMpvLoader.load()
        assumeTrue("no libmpv here", lib is LibMpvLoader.Result.Loaded)
        val clip = File(kotlin.io.path.createTempDirectory("nitrate-mpv").toFile(), "bars.mkv")
        val made = runCatching {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "smptebars=size=640x360:rate=25", "-f", "lavfi", "-i", "sine=frequency=440",
                "-t", "6", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", clip.path).inheritIO().start().waitFor() == 0
        }.getOrDefault(false)
        assumeTrue("no ffmpeg to make a clip", made && clip.exists())

        val api = JnaMpvApi.create(lib as LibMpvLoader.Result.Loaded)!!
        // No audio device on a build machine: mpv's null output.
        api.setOption("ao", "null")
        val player = LibMpvPlayer(api, MpvConfig(VideoOutput.SOFTWARE, hardwareDecoding = false, spdif = "", volume = 100, userAgent = "Nitrate/test"), windowId = { 0 })
        try {
            runDesktopComposeUiTest(320, 180) {
                setContent { player.Video(Modifier.size(320.dp, 180.dp)) }
                player.load(MpvMedia(clip.absolutePath, emptyMap(), startSeconds = 1.0, audioId = null, subtitleId = 0))
                waitUntil(timeoutMillis = 15_000) { player.state.value.loaded && player.state.value.durationSeconds > 5 }
                waitUntil(timeoutMillis = 15_000) { player.state.value.positionSeconds > 1.2 }
                waitUntil(timeoutMillis = 15_000) { player.framesDrawn > 0 }
                // A frame of the bars: something bright in the picture.
                waitUntil(timeoutMillis = 15_000) {
                    val img = onRoot().captureToImage().toAwtImage()
                    (0 until img.width step 8).any { x -> (img.getRGB(x, img.height / 3) and 0xffffff).let { (it shr 16 and 0xff) + (it shr 8 and 0xff) + (it and 0xff) } > 300 }
                }
                javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(File("build/outputs/desktop").apply { mkdirs() }, "desktop-mpv-frame.png"))
                player.pause()
                waitUntil(timeoutMillis = 5_000) { player.state.value.paused }
                player.seek(4.0)
                waitUntil(timeoutMillis = 5_000) { player.state.value.positionSeconds in 3.5..4.5 }
                assertTrue(player.describe().any { it.first.key == "mpvinfo_video_decoder" })
            }
        } finally {
            player.release()
        }
    }

    /** The real sound path: a 5.1 clip whose channels each have their own level, measured by mpv's own filter, then closed mid-measure. */
    @Test
    fun `libmpv measures each channel of a real clip, and closes while it does`() {
        val lib = LibMpvLoader.load()
        assumeTrue("no libmpv here", lib is LibMpvLoader.Result.Loaded)
        val clip = File(kotlin.io.path.createTempDirectory("nitrate-meters").toFile(), "six.mkv")
        val made = runCatching {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "aevalsrc='0.5*sin(2764*t)|0.25*sin(2764*t)|0.1*sin(2764*t)|0|0.05*sin(2764*t)|0.05*sin(2764*t)':c=5.1:s=48000", "-t", "20", "-c:a", "flac", clip.path)
                .inheritIO().start().waitFor() == 0
        }.getOrDefault(false)
        assumeTrue("no ffmpeg to make a clip", made && clip.exists())
        repeat(3) {
            val api = JnaMpvApi.create(lib as LibMpvLoader.Result.Loaded)!!
            api.setOption("ao", "null")
            val player = LibMpvPlayer(api, MpvConfig(VideoOutput.SOFTWARE, hardwareDecoding = false, spdif = "", volume = 100, userAgent = "Nitrate/test"), windowId = { 0 })
            val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
            val meter = dev.nitrate.mobile.ui.DesktopChannelMeter(player, scope)
            player.load(MpvMedia(clip.absolutePath, emptyMap(), startSeconds = 0.0, audioId = null, subtitleId = 0))
            meter.listening = true
            val end = System.currentTimeMillis() + 15_000
            while ((meter.levels()?.firstOrNull()?.rmsDb ?: -120.0) < -20 && System.currentTimeMillis() < end) Thread.sleep(20)
            val levels = meter.levels()!!
            // A sine's RMS is 3 dB under its peak.
            listOf(-9.0, -15.0, -23.0, -120.0, -29.0, -29.0).forEachIndexed { c, db -> assertTrue(kotlin.math.abs(levels[c].rmsDb - db) < 1, "channel $c: ${levels[c]}") }
            assertTrue(kotlin.math.abs(levels[0].peakDb + 6) < 1, "${levels[0]}")
            assertTrue(dev.nitrate.core.playback.ChannelMeters.name(3, levels.size, meter.layout.value) == dev.nitrate.core.playback.Speaker.LFE.label, meter.layout.value)
            // Closed under the reader: never asked anything once it's gone.
            player.release()
            Thread.sleep(100)
            scope.cancel()
        }
    }
}
