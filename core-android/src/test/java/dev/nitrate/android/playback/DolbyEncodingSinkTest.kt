package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class DolbyEncodingSinkTest {
    /** What the real sink was given. */
    private class Received {
        var configured: Format? = null
        val packets = mutableListOf<Pair<Long, Int>>()
        val buffers = mutableListOf<ByteBuffer>()
        var refuse = 0
        var takesAc3 = true
    }

    private fun fakeSink(r: Received): AudioSink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, args ->
        when (m.name) {
            "configure" -> { r.configured = (args[0] as AudioSink.AudioSinkConfig).format; null }
            "getFormatSupport" -> if ((args[0] as Format).sampleMimeType == MimeTypes.AUDIO_AC3 && !r.takesAc3) AudioSink.SINK_FORMAT_UNSUPPORTED else AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            "handleBuffer" -> {
                val b = args[0] as ByteBuffer
                r.buffers += b
                if (r.refuse > 0) { r.refuse--; false } else {
                    r.packets += (args[1] as Long) to (args[2] as Int)
                    b.position(b.limit())
                    true
                }
            }
            "isEnded" -> true
            else -> when (m.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
    } as AudioSink

    /** Keeps every frame's samples; each frame comes out as a 4-byte "packet". */
    private class FakeEncoder(override val channels: Int) : DolbyEncodingSink.FrameEncoder {
        override val frameSize = 1536
        val frames = mutableListOf<FloatArray>()
        var released = false
        override fun encode(pcm: ByteBuffer, out: ByteBuffer): Int {
            val f = FloatArray(pcm.remaining() / 4)
            pcm.order(ByteOrder.nativeOrder()).asFloatBuffer().get(f)
            frames += f
            return 4
        }
        override fun release() { released = true }
    }

    private val encoders = mutableListOf<FakeEncoder>()
    private fun sink(r: Received, wanted: Boolean = true, processors: List<AudioProcessor> = emptyList(), log: MutableList<Int?> = mutableListOf()) =
        DolbyEncodingSink(fakeSink(r), processors, { wanted }, { ch, _ -> log += ch }, open = { _, ch, _ -> FakeEncoder(ch).also { encoders += it } })

    private fun pcm(channels: Int, rate: Int = 48_000) = AudioSink.AudioSinkConfig.Builder(
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_FLOAT).setChannelCount(channels).setSampleRate(rate).build(),
    ).build()

    private fun floats(frames: Int, channels: Int, value: (frame: Int, channel: Int) -> Float): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * channels * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) for (c in 0 until channels) b.putFloat(value(i, c))
        b.flip()
        return b
    }

    @Test
    fun stereoGoesOutAsDolbyFramesTimedFromTheFirstBuffer() {
        val r = Received()
        val log = mutableListOf<Int?>()
        val s = sink(r, log = log)
        s.configure(pcm(2))
        assertEquals(MimeTypes.AUDIO_AC3, r.configured?.sampleMimeType)
        assertEquals(2, r.configured?.channelCount)
        assertEquals(listOf<Int?>(2), log)
        // Two and a half frames in three buffers of uneven size.
        val all = 1536 * 5 / 2
        assertTrue(s.handleBuffer(floats(1000, 2) { _, _ -> 0.25f }, 1_000_000L, 0))
        assertTrue(s.handleBuffer(floats(2000, 2) { _, _ -> 0.25f }, 1_020_833L, 0))
        assertTrue(s.handleBuffer(floats(all - 3000, 2) { _, _ -> 0.25f }, 1_062_500L, 0))
        assertEquals(listOf(1_000_000L to 1, 1_032_000L to 1), r.packets)
        // The end: the half frame left is padded with silence and sent.
        s.playToEndOfStream()
        assertEquals(1_064_000L to 1, r.packets.last())
        val tail = encoders.single().frames.last()
        assertEquals(0.25f, tail[0], 0f)
        assertEquals(0f, tail[tail.size - 1], 0f)
        assertTrue(s.isEnded)
    }

    @Test
    fun sevenOneIsFoldedIntoFiveOne() {
        val r = Received()
        val s = sink(r)
        s.configure(pcm(8))
        assertEquals(6, r.configured?.channelCount)
        assertTrue(s.handleBuffer(floats(1536, 8) { _, c -> (c + 1) / 10f }, 0L, 0))
        val f = encoders.single().frames.single()
        assertEquals(1536 * 6, f.size)
        // FL FR FC LFE as they were; surround left = back left + side left, surround right = back right + side right, each -3 dB.
        assertEquals(0.1f, f[0], 1e-6f)
        assertEquals(0.4f, f[3], 1e-6f)
        assertEquals((0.5f + 0.7f) * 0.70710677f, f[4], 1e-6f)
        assertEquals((0.6f + 0.8f) * 0.70710677f, f[5], 1e-6f)
    }

    @Test
    fun aFrameTheOutputCantTakeYetIsOfferedAgainAsTheSameBuffer() {
        val r = Received()
        val s = sink(r)
        s.configure(pcm(2))
        r.refuse = 1
        val input = floats(1536, 2) { _, _ -> 0.5f }
        assertFalse(s.handleBuffer(input, 0L, 0))
        assertTrue(s.handleBuffer(input, 0L, 0))
        assertEquals(listOf(0L to 1), r.packets)
        assertSame(r.buffers[0], r.buffers[1])
        assertEquals(1, encoders.single().frames.size)
    }

    @Test
    fun theProcessorsRunBeforeEncoding() {
        val double = object : BaseAudioProcessor() {
            override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat) = inputAudioFormat
            override fun queueInput(inputBuffer: ByteBuffer) {
                val out = replaceOutputBuffer(inputBuffer.remaining())
                val inF = inputBuffer.order(ByteOrder.nativeOrder())
                while (inF.remaining() >= 4) out.putFloat(inF.float * 2)
                out.flip()
            }
        }
        val r = Received()
        val s = sink(r, processors = listOf(double))
        s.configure(pcm(2))
        assertTrue(s.handleBuffer(floats(1536, 2) { _, _ -> 0.2f }, 0L, 0))
        assertEquals(0.4f, encoders.single().frames.single()[0], 1e-6f)
    }

    @Test
    fun aSeekStartsTheTimingAndTheEncoderAfresh() {
        val r = Received()
        val s = sink(r)
        s.configure(pcm(6))
        assertTrue(s.handleBuffer(floats(1000, 6) { _, _ -> 0.1f }, 5_000_000L, 0))
        s.flush()
        assertTrue(encoders.first().released)
        assertTrue(s.handleBuffer(floats(1536, 6) { _, _ -> 0.1f }, 9_000_000L, 0))
        assertEquals(listOf(9_000_000L to 1), r.packets)
        assertEquals(1, encoders.last().frames.size)
    }

    @Test
    fun soundGoesOnAsPcmWhenNotWantedOrNotPossible() {
        fun asIs(r: Received, s: DolbyEncodingSink, config: AudioSink.AudioSinkConfig) {
            s.configure(config)
            assertEquals(MimeTypes.AUDIO_RAW, r.configured?.sampleMimeType)
            assertTrue(s.handleBuffer(floats(1536, config.format.channelCount) { _, _ -> 0.1f }, 7L, 0))
            assertEquals(7L, r.packets.single().first)
        }
        Received().let { r -> asIs(r, sink(r, wanted = false), pcm(2)) }
        Received().let { r -> asIs(r, sink(r), pcm(2, rate = 96_000)) }
        Received().let { r -> asIs(r, sink(r), pcm(4)) }
        Received().also { it.takesAc3 = false }.let { r -> asIs(r, sink(r), pcm(2)) }
        assertTrue(encoders.isEmpty())
    }
}
