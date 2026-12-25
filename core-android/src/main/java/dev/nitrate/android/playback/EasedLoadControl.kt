package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import dev.nitrate.core.playback.ReadAhead

/**
 * Media3's own loading, with [targetBytes] held ahead at most, except that a title Nitrate's decoder plays
 * is loaded a little at a time as it begins ([ReadAhead.easedMs]): the processor is the decoder's then.
 * [softwareSinceMs]: how long ago such a title began, or -1 when the device decodes the picture itself.
 */
@OptIn(UnstableApi::class)
internal class EasedLoadControl(targetBytes: Int, private val softwareSinceMs: () -> Long) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    // The same for downloaded files as for the server's.
    DEFAULT_MIN_BUFFER_MS, DEFAULT_MIN_BUFFER_MS,
    DEFAULT_MAX_BUFFER_MS, DEFAULT_MAX_BUFFER_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_MS, DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS, DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    targetBytes, false, false, DEFAULT_BACK_BUFFER_DURATION_MS, DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val load = super.shouldContinueLoading(parameters)
        // While it has run dry, the connection needs everything it can get.
        if (!load || parameters.rebuffering || parameters.lastRebufferRealtimeMs != C.TIME_UNSET) return load
        val since = softwareSinceMs()
        return since < 0 || parameters.bufferedDurationUs < ReadAhead.easedMs(since, parameters.playbackSpeed) * 1000
    }
}
