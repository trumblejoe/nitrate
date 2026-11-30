package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * The audio sink's choices, shared by real playback and the sound timing check so both send sound
 * the same way: encoded formats [decode] says to decode here are reported unsupported for
 * passthrough (the player then decodes them), and with [coreOnly] DTS-HD MA and DTS:X go out as
 * plain DTS, which Media3 sends as the stream's core (its own fallback when a device has no DTS-HD
 * passthrough).
 */
@OptIn(UnstableApi::class)
internal open class ChoosingAudioSink(
    sink: AudioSink,
    private val decode: (Format) -> Boolean,
    private val coreOnly: () -> Boolean,
) : ForwardingAudioSink(sink) {
    override fun getFormatSupport(format: Format): Int {
        if (decode(format)) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return super.getFormatSupport(NightModeDecoding.coreOnly(format, coreOnly()))
    }

    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val core = NightModeDecoding.coreOnly(config.format, coreOnly())
        if (core === config.format) return super.configure(config)
        val b = AudioSink.AudioSinkConfig.Builder(core)
            .setPreferredBufferSizeOverride(config.preferredBufferSizeOverride)
            .setOutputChannelMapping(config.outputChannelMapping)
            .setTimeline(config.timeline)
        config.mediaPeriodId?.let { b.setMediaPeriodId(it) }
        super.configure(b.build())
    }
}
