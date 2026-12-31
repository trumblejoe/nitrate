package dev.raven.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ChannelMappingAudioProcessor
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.audio.ToFloatPcmAudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer

/**
 * Runs Raven's own sound processing ([processors]: upmix, dialogue and night mode, the channel
 * meters) on decoded sound before Media3's [sink], whatever its resolution. Media3's sink skips the
 * processors it's given for sound above 16-bit when it sends it out as float, so they are never
 * given to it: stereo stayed stereo and the Sound choices did nothing on FLAC and the like.
 *
 * 16-bit sound stays 16-bit; anything finer is processed and sent on as float. Media3 also changes
 * the speed of 16-bit sound only, so at any speed but 1x the processed sound goes on as 16-bit.
 *
 * The processors must give one frame out for each frame in and hold none back (Raven's all do), so
 * each buffer's sound keeps that buffer's time.
 */
@OptIn(UnstableApi::class)
class ProcessingSink(private val sink: AudioSink, private val processors: List<AudioProcessor>) : ForwardingAudioSink(sink) {
    /** What's playing, as the player gave it; null for sound sent untouched. */
    private var config: AudioSink.AudioSinkConfig? = null
    private var pipeline: AudioProcessingPipeline? = null
    /** Processed sound [sink] hasn't taken yet (the same buffer until it has, as AudioSink asks). */
    private var pending: ByteBuffer? = null
    private var speed: PlaybackParameters = PlaybackParameters.DEFAULT
    /** Whether the sound goes on as 16-bit for its speed. */
    private var forSpeed = false
    /** A speed that needs the other resolution, waiting for [pending] to be taken. */
    private var speedWaits = false

    override fun configure(config: AudioSink.AudioSinkConfig) {
        pending = null
        if (config.format.sampleMimeType != MimeTypes.AUDIO_RAW) {
            this.config = null
            pipeline = null
            speedWaits = false
            super.configure(config)
            return
        }
        this.config = config
        setUp(config)
    }

    private fun setUp(config: AudioSink.AudioSinkConfig) {
        val format = config.format
        forSpeed = speed != PlaybackParameters.DEFAULT
        val chain = AudioProcessingPipeline(ImmutableList.builder<AudioProcessor>().apply {
            // The decoder's channels in Android's order first: the processing goes by it.
            config.outputChannelMapping?.let { map -> add(ChannelMappingAudioProcessor().apply { setChannelMap(map) }) }
            if (Util.isEncodingHighResolutionPcm(format.pcmEncoding)) add(ToFloatPcmAudioProcessor()) else add(ToInt16PcmAudioProcessor())
            addAll(processors)
            if (forSpeed) add(ToInt16PcmAudioProcessor())
        }.build())
        val out = try {
            chain.configure(AudioProcessor.AudioFormat(format))
        } catch (e: AudioProcessor.UnhandledAudioFormatException) {
            throw AudioSink.ConfigurationException(e, format)
        }
        chain.flush()
        pipeline = chain
        val processed = format.buildUpon().setPcmEncoding(out.encoding).setChannelCount(out.channelCount).setSampleRate(out.sampleRate)
            .apply { if (out.channelCount != format.channelCount) setChannelMask(Format.NO_VALUE) }.build()
        val b = AudioSink.AudioSinkConfig.Builder(processed).setTimeline(config.timeline)
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
        config.mediaPeriodId?.let { b.setMediaPeriodId(it) }
        super.configure(b.build())
        // After the new format: Media3 forgets a speed it couldn't apply to the last one.
        if (forSpeed || speedWaits) super.setPlaybackParameters(speed)
        speedWaits = false
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val now = config ?: return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (pending == null) {
            if (speedWaits) try {
                setUp(now)
            } catch (e: AudioSink.ConfigurationException) {
                // The player handles a failed write; a failed setup here would stop it dead.
                throw AudioSink.WriteException(androidx.media3.common.PlaybackException.ERROR_CODE_UNSPECIFIED, now.format, false).apply { initCause(e) }
            }
            val chain = pipeline
            if (chain == null || !chain.isOperational) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        }
        val chain = pipeline ?: return true
        while (true) {
            val out = pending ?: chain.output.takeIf { it.hasRemaining() }
            if (out != null) {
                pending = out
                if (!super.handleBuffer(out, presentationTimeUs, encodedAccessUnitCount)) return false
                pending = null
                continue
            }
            if (!buffer.hasRemaining()) return true
            val before = buffer.remaining()
            chain.queueInput(buffer)
            // Less than a whole sample left over: it can't be used, so it's skipped.
            if (buffer.remaining() == before && !chain.output.hasRemaining()) buffer.position(buffer.limit())
        }
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        speed = playbackParameters
        val now = config
        val float = now != null && Util.isEncodingHighResolutionPcm(now.format.pcmEncoding)
        if (now == null || !float || forSpeed == (playbackParameters != PlaybackParameters.DEFAULT)) {
            speedWaits = false
            super.setPlaybackParameters(playbackParameters)
            return
        }
        // Set up for it with the next buffer, once [pending] is taken.
        speedWaits = true
    }

    override fun getPlaybackParameters(): PlaybackParameters = if (speedWaits) speed else super.getPlaybackParameters()

    override fun hasPendingData(): Boolean = pending != null || super.hasPendingData()

    override fun isEnded(): Boolean = pending == null && super.isEnded()

    override fun flush() {
        pending = null
        super.flush()
        pipeline?.flush()
    }

    override fun reset() {
        super.reset()
        forget()
    }

    override fun release() {
        super.release()
        forget()
    }

    private fun forget() {
        pending = null
        config = null
        pipeline = null
        speedWaits = false
        processors.forEach { it.reset() }
    }

    companion object {
        /** Media3's own sink with [processors] run ahead of it: the way to build a sink that processes sound. */
        fun create(context: Context, processors: List<AudioProcessor>, floatOutput: Boolean, trackPlaybackParams: Boolean): AudioSink = ProcessingSink(
            DefaultAudioSink.Builder(context).setEnableFloatOutput(floatOutput).setEnableAudioTrackPlaybackParams(trackPlaybackParams).build(),
            processors,
        )
    }
}
