package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class ChannelMeterTapTest {
    private var clock = 0L
    private val tap = ChannelMeterTap { clock }

    private fun start(channels: Int = 2, encoding: Int = C.ENCODING_PCM_FLOAT) {
        tap.configure(AudioProcessor.AudioFormat(48_000, channels, encoding))
        tap.flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    /** [ms] of steady sound at [values], one per channel, in 10 ms buffers from [fromMs]. */
    private fun play(fromMs: Long, ms: Long, vararg values: Float) {
        for (at in fromMs until fromMs + ms step 10) {
            val b = ByteBuffer.allocateDirect(480 * values.size * 4).order(ByteOrder.nativeOrder())
            repeat(480) { values.forEach(b::putFloat) }
            b.flip()
            tap.arriving(at * 1000)
            tap.queueInput(b)
            assertEquals(480 * values.size * 4, tap.output.remaining())
        }
    }

    private fun heardAt(ms: Long) = tap.heard(ms * 1000).let { tap.levels() }

    @Test fun eachChannelIsReadAsItIsHeardNotAsItIsProcessed() {
        tap.listening = true
        start()
        play(0, 500, 1f, 0f)
        play(500, 500, 0f, 0.5f)
        val early = heardAt(200)!!
        assertEquals(0.0, early[0].rmsDb, 0.1)
        assertTrue(early[1].peakDb < -100)
        val late = heardAt(800)!!
        assertTrue(late[0].rmsDb < -100)
        assertEquals(-6.0, late[1].rmsDb, 0.1)
        // The first channel's peak is still marked.
        assertEquals(0.0, late[0].peakDb, 0.1)
    }

    @Test fun pausedIsSilent() {
        tap.listening = true
        start()
        play(0, 500, 1f, 1f)
        heardAt(200)
        clock += 1_000
        assertTrue(heardAt(200)!!.all { it.rmsDb < -100 })
    }

    @Test fun nothingWhileNotListeningOrAfterASeek() {
        start()
        play(0, 500, 1f, 1f)
        assertNull(heardAt(200))
        tap.listening = true
        play(500, 500, 1f, 1f)
        assertEquals(2, heardAt(700)!!.size)
        tap.clear()
        assertNull(heardAt(700))
    }

    @Test fun sixteenBitIsHeardTheSame() {
        tap.listening = true
        start(1, C.ENCODING_PCM_16BIT)
        val b = ByteBuffer.allocateDirect(4_800 * 2).order(ByteOrder.nativeOrder())
        repeat(4_800) { b.putShort(16_384) }
        b.flip()
        tap.arriving(0)
        tap.queueInput(b)
        assertEquals(-6.0, heardAt(50)!!.single().rmsDb, 0.1)
    }
}
