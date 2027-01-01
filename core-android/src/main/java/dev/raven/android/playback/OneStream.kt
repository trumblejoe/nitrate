package dev.raven.android.playback

import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter

/**
 * Keeps a conversion to one of the streams its playlist lists, the first this device can play, never
 * switching on the way. Jellyfin lists several for an HDR picture it copies (as it is, then converted to
 * SDR) and keeps all their pieces under the same names, whoever asked first: a copy's are 6 s long, a
 * conversion's 3 s. Switched between them, as Media3 does with the connection's speed, the player took
 * 3 s pieces for 6 s ones: it counted twice what was loaded, stopped asking for more and ran dry, and a
 * skip landed elsewhere in the film. [only] says whether what's being opened is a conversion.
 */
internal class OneStream(private val only: () -> Boolean) : ExoTrackSelection.Factory {
    private val usual = AdaptiveTrackSelection.Factory()

    override fun createTrackSelections(
        definitions: Array<out ExoTrackSelection.Definition?>,
        bandwidthMeter: BandwidthMeter,
        mediaPeriodId: MediaSource.MediaPeriodId,
        timeline: Timeline,
    ): Array<ExoTrackSelection?> {
        val kept = if (!only()) definitions else Array(definitions.size) { i ->
            definitions[i]?.let { d -> if (d.tracks.size > 1) ExoTrackSelection.Definition(d.group, intArrayOf(d.tracks.min()), d.type) else d }
        }
        return usual.createTrackSelections(kept, bandwidthMeter, mediaPeriodId, timeline)
    }
}
