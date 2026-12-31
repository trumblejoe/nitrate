package dev.raven.tv

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.test.core.app.ApplicationProvider
import dev.raven.android.playback.NightModeAudioProcessor
import dev.raven.android.playback.ProcessingSink
import dev.raven.android.playback.UpmixAudioProcessor
import dev.raven.core.playback.SpeakerLayout
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Raven's sound processing reaches every decoded sound: Media3's own sink skips the processors it's
 * given for float sound, which once left FLAC in stereo and the Sound choices without effect.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ProcessingSinkTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun config(encoding: Int, channels: Int = 2) = AudioSink.AudioSinkConfig.Builder(
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(encoding).setChannelCount(channels).setSampleRate(48_000).build(),
    ).build()

    private fun sound(encoding: Int, frames: Int = 480, channels: Int = 2): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * channels * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) repeat(channels) {
            val v = sin(i / 8.0).toFloat() * 0.05f
            when (encoding) {
                C.ENCODING_PCM_FLOAT -> b.putFloat(v)
                C.ENCODING_PCM_24BIT -> { val n = (v * 8_388_607).toInt(); b.put(n.toByte()); b.put((n shr 8).toByte()); b.put((n shr 16).toByte()) }
                else -> b.putShort((v * 32767).toInt().toShort())
            }
        }
        b.flip()
        return b
    }

    // ---- With Media3's own sink ----

    /** What Media3 opened the output with, playing [encoding] stereo through [processors]. */
    private fun opened(encoding: Int, processors: List<AudioProcessor>, speed: Float = 1f): Pair<AudioSink, AudioSink.AudioTrackConfig> {
        val sink = ProcessingSink.create(context, processors, floatOutput = true, trackPlaybackParams = false)
        var track: AudioSink.AudioTrackConfig? = null
        sink.setListener(object : AudioSink.Listener {
            override fun onPositionDiscontinuity() {}
            override fun onUnderrun(bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {}
            override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) {}
            override fun onAudioTrackInitialized(audioTrackConfig: AudioSink.AudioTrackConfig) { track = audioTrackConfig }
        })
        if (speed != 1f) sink.setPlaybackParameters(PlaybackParameters(speed))
        sink.configure(config(encoding))
        sink.handleBuffer(sound(encoding), 0L, 1)
        return sink to track!!
    }

    @Test
    fun stereoComesOutAsFiveOneWhateverItsResolution() {
        for ((given, sent) in listOf(
            C.ENCODING_PCM_16BIT to C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT to C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT to C.ENCODING_PCM_FLOAT,
        )) {
            val (_, track) = opened(given, listOf(UpmixAudioProcessor { SpeakerLayout.FIVE_ONE }, NightModeAudioProcessor()))
            assertEquals("channels of encoding $given", 6, Integer.bitCount(track.channelConfig))
            assertEquals("resolution of encoding $given", sent, track.encoding)
        }
    }

    @Test
    fun aSpeedHoldsOnFullResolutionSound() {
        val (sink, track) = opened(C.ENCODING_PCM_FLOAT, listOf(NightModeAudioProcessor()), speed = 1.5f)
        assertEquals(C.ENCODING_PCM_16BIT, track.encoding)
        assertEquals(1.5f, sink.playbackParameters.speed, 0f)
    }

    // ---- With a sink that keeps what it's given ----

    private class Received {
        val configured = mutableListOf<Format>()
        val sound = mutableListOf<Pair<Long, ByteArray>>()
        val offered = mutableListOf<ByteBuffer>()
        val speeds = mutableListOf<Float>()
        var refuse = 0
    }

    private fun over(r: Received, vararg processors: AudioProcessor) = ProcessingSink(
        Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, args ->
            when (m.name) {
                "configure" -> { r.configured += (args[0] as AudioSink.AudioSinkConfig).format; null }
                "setPlaybackParameters" -> { r.speeds += (args[0] as PlaybackParameters).speed; null }
                "getPlaybackParameters" -> PlaybackParameters.DEFAULT
                "handleBuffer" -> {
                    val b = args[0] as ByteBuffer
                    r.offered += b
                    if (r.refuse > 0) { r.refuse--; false } else {
                        r.sound += (args[1] as Long) to ByteArray(b.remaining()).also(b::get)
                        true
                    }
                }
                else -> if (m.returnType == java.lang.Boolean.TYPE) false else null
            }
        } as AudioSink,
        processors.toList(),
    )

    @Test
    fun everySoundChoiceChangesFullResolutionSound() {
        fun heard(set: NightModeAudioProcessor.() -> Unit): ByteArray {
            val r = Received()
            val s = over(r, NightModeAudioProcessor().apply(set))
            s.configure(config(C.ENCODING_PCM_FLOAT))
            // Long enough for Fuller dialogue to have learned the voices' level.
            repeat(100) { i -> assertTrue(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT, 4_800), i * 100_000L, 1)) }
            return r.sound.last().second
        }
        val normal = heard {}
        val given = sound(C.ENCODING_PCM_FLOAT, 4_800).let { b -> ByteArray(b.remaining()).also(b::get) }
        assertTrue("Normal leaves the sound alone", normal.contentEquals(given))
        assertNotEquals("Night", normal.toList(), heard { enabled = true }.toList())
        assertNotEquals("Clearer dialogue", normal.toList(), heard { dialogueBoost = true }.toList())
        assertNotEquals("Fuller dialogue", normal.toList(), heard { fullerDialogue = true }.toList())
    }

    @Test
    fun soundTheOutputCantTakeYetIsOfferedAgainAsTheSameBuffer() {
        val r = Received().apply { refuse = 1 }
        val s = over(r, UpmixAudioProcessor { SpeakerLayout.FIVE_ONE })
        s.configure(config(C.ENCODING_PCM_FLOAT))
        val input = sound(C.ENCODING_PCM_FLOAT)
        assertFalse(s.handleBuffer(input, 7L, 1))
        assertTrue(s.hasPendingData())
        assertTrue(s.handleBuffer(input, 7L, 1))
        assertSame(r.offered[0], r.offered[1])
        assertEquals(7L, r.sound.single().first)
        assertEquals(480 * 6 * 4, r.sound.single().second.size)
    }

    @Test
    fun aSeekDropsWhatWasWaiting() {
        val r = Received().apply { refuse = 1 }
        val s = over(r, UpmixAudioProcessor { SpeakerLayout.FIVE_ONE })
        s.configure(config(C.ENCODING_PCM_FLOAT))
        assertFalse(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT), 7L, 1))
        s.flush()
        assertTrue(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT), 9_000_000L, 1))
        assertEquals(listOf(9_000_000L), r.sound.map { it.first })
    }

    @Test
    fun aSpeedChosenWhilePlayingGoesOnAsSixteenBitAndBack() {
        val r = Received()
        val s = over(r, NightModeAudioProcessor())
        s.configure(config(C.ENCODING_PCM_FLOAT))
        assertTrue(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT), 0L, 1))
        s.setPlaybackParameters(PlaybackParameters(1.5f))
        assertEquals(1.5f, s.playbackParameters.speed, 0f)
        assertTrue(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT), 10_000L, 1))
        s.setPlaybackParameters(PlaybackParameters.DEFAULT)
        assertTrue(s.handleBuffer(sound(C.ENCODING_PCM_FLOAT), 20_000L, 1))
        assertEquals(listOf(C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT), r.configured.map { it.pcmEncoding })
        assertEquals(listOf(1.5f, 1f), r.speeds)
    }

    @Test
    fun soundSentUntouchedIsLeftAlone() {
        val r = Received()
        val s = over(r, UpmixAudioProcessor { SpeakerLayout.FIVE_ONE })
        val ac3 = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setChannelCount(2).setSampleRate(48_000).build()
        s.configure(AudioSink.AudioSinkConfig.Builder(ac3).build())
        val packet = ByteBuffer.allocateDirect(64)
        assertTrue(s.handleBuffer(packet, 3L, 1))
        assertEquals(ac3, r.configured.single())
        assertSame(packet, r.offered.single())
    }
}
