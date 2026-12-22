package dev.nitrate.mobile

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.NoSampleRenderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.core.app.ApplicationProvider
import dev.nitrate.android.playback.DolbyVisionProfile7
import dev.nitrate.core.playback.Profile7Playback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * An MKV's index sits at its end, so the reader jumps there before the first frame. The server not
 * answering that one request in time once broke the play: Media3 tried again from where it had
 * been before the jump, met frames of tracks it hadn't described yet, and the title was converted.
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class IndexRetryTest {
    /** The player wants a renderer; opening the file is all that's tested. */
    private val nothingDrawn = object : NoSampleRenderer() {
        override fun getName() = "None"
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {}
    }

    @Test
    fun `a connection lost on the way to the index is made again there`() {
        val opened = CopyOnWriteArrayList<Long>()
        val source = DataSource.Factory {
            val file = FileDataSource()
            object : DataSource by file {
                override fun open(dataSpec: DataSpec): Long {
                    opened += dataSpec.position
                    if (dataSpec.position > 0 && opened.count { it > 0 } == 1) throw SocketTimeoutException("timeout")
                    return file.open(dataSpec)
                }
            }
        }
        val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext(), RenderersFactory { _, _, _, _, _ -> arrayOf(nothingDrawn) }).build()
        var error: PlaybackException? = null
        var tracks = Tracks.EMPTY
        player.addListener(object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = e }
            override fun onTracksChanged(t: Tracks) { tracks = t }
        })
        val clip = File("../tv/src/main/assets/testclips/dv_p7_mel_2160p.mkv")
        val extractors = DolbyVisionProfile7({ Profile7Playback.BASE_LAYER }, toProfile81 = { it })
        player.setMediaSource(ProgressiveMediaSource.Factory(source, extractors).createMediaSource(MediaItem.fromUri(Uri.fromFile(clip))))
        player.prepare()
        val until = System.nanoTime() + 20_000_000_000
        while (error == null && tracks.isEmpty && System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val seekable = player.isCurrentMediaItemSeekable
        player.release()

        assertNull("$opened ${error?.cause}", error)
        assertTrue("$opened", tracks.containsType(C.TRACK_TYPE_VIDEO))
        assertTrue("$opened", seekable)
        assertEquals("asked for the index again: $opened", 2, opened.count { it == opened[1] })
    }
}
