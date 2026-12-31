package dev.raven.android.playback

import androidx.media3.common.C
import androidx.media3.common.StreamKey
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import dev.raven.core.playback.SkipLanding

/**
 * [source], resumed from the last full frame before the place asked for. A decoder can only begin at
 * a full frame, and films often have one only every ten seconds: starting between two, the player
 * decodes everything from the one before without showing it, which on a slow TV box takes seconds.
 * Starting on it shows a picture at once, a few seconds (at most [MOST_BACK_US]) earlier. Only the
 * start: seeking afterwards is exact, but for the Skip button, which lands on a full frame near where
 * it's asked to go ([LANDING], core [SkipLanding]); and [skips] is told what each skip has to load and decode.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class FullFrameStart(
    source: MediaSource,
    /** Resumed where it was left; false: starts exactly where asked. */
    resuming: Boolean,
    private val skips: Skips,
    private val onEarlier: (fromMs: Long, askedMs: Long) -> Unit,
) : WrappingMediaSource(source) {
    private var started = !resuming

    /** Told on the player's own thread, often: both must be quick. */
    interface Skips {
        /** The Skip button asked for [askedMs], between the full frames at [beforeMs] and [afterMs] (null: none known), and goes to [landsMs]: [began] follows. */
        fun landed(askedMs: Long, beforeMs: Long?, afterMs: Long?, landsMs: Long)

        /** Moves to [toMs]; the file is entered at the full frame at [frameMs], null when that isn't known. */
        fun began(toMs: Long, frameMs: Long?)

        /** What's loaded reaches past the place moved to; said once for each. */
        fun loadedToPlace()
    }

    override fun onChildSourceInfoRefreshed(newTimeline: Timeline) = refreshSourceInfo(newTimeline)

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        Period(mediaSource.createPeriod(id, allocator, startPositionUs))

    override fun releasePeriod(mediaPeriod: MediaPeriod) = mediaSource.releasePeriod((mediaPeriod as Period).inner)

    /** Every call handed on (Kotlin's `by` would leave out the interface's own default ones), but for where the first tracks start. */
    private inner class Period(val inner: MediaPeriod) : MediaPeriod, MediaPeriod.Callback {
        private var callback: MediaPeriod.Callback? = null
        private var skippedToUs = C.TIME_UNSET

        override fun selectTracks(
            selections: Array<ExoTrackSelection?>, mayRetainStreamFlags: BooleanArray, streams: Array<SampleStream?>, streamResetFlags: BooleanArray, positionUs: Long,
        ): Long {
            var from = positionUs
            if (!started && selections.any { it != null }) {
                started = true
                val frame = inner.getAdjustedSeekPositionUs(positionUs, SeekParameters.PREVIOUS_SYNC)
                // 0 is also what a file that can't be sought in answers: left as asked.
                if (frame in 1 until positionUs && positionUs - frame <= MOST_BACK_US) {
                    from = frame
                    onEarlier(frame / 1000, positionUs / 1000)
                }
            }
            return inner.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, from)
        }

        override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) { this.callback = callback; inner.prepare(this, positionUs) }
        override fun onPrepared(mediaPeriod: MediaPeriod) { callback?.onPrepared(this) }
        override fun onContinueLoadingRequested(source: MediaPeriod) { callback?.onContinueLoadingRequested(this) }
        override fun maybeThrowPrepareError() = inner.maybeThrowPrepareError()
        override fun getTrackGroups(): TrackGroupArray = inner.trackGroups
        override fun getStreamKeys(trackSelections: List<ExoTrackSelection>): List<StreamKey> = inner.getStreamKeys(trackSelections)
        override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) = inner.discardBuffer(positionUs, toKeyframe)
        override fun readDiscontinuity(): Long = inner.readDiscontinuity()
        override fun setUsesStreamPrerollFlags() = inner.setUsesStreamPrerollFlags()
        override fun seekToUs(positionUs: Long): Long {
            val frame = inner.getAdjustedSeekPositionUs(positionUs, SeekParameters.PREVIOUS_SYNC)
            // 0 is also what a file that can't be sought in answers.
            skips.began(positionUs / 1000, (frame / 1000).takeIf { frame in 1..positionUs || positionUs <= MOST_BACK_US })
            skippedToUs = positionUs
            return inner.seekToUs(positionUs)
        }
        override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters): Long {
            if (seekParameters != LANDING) return inner.getAdjustedSeekPositionUs(positionUs, seekParameters)
            // 0 is also what a file that can't be sought in answers, and the place itself what's answered with no full frame on that side.
            val before = inner.getAdjustedSeekPositionUs(positionUs, SeekParameters.PREVIOUS_SYNC).takeIf { it in 1..positionUs }
            val after = inner.getAdjustedSeekPositionUs(positionUs, SeekParameters.NEXT_SYNC).takeIf { it > positionUs }
            val asked = positionUs / 1000
            val lands = SkipLanding.of(asked, before?.let { it / 1000 }, after?.let { it / 1000 })
            // The frame's own time, to the microsecond: a millisecond's rounding would be just before it.
            val to = when {
                before != null && lands == before / 1000 -> before
                after != null && lands == after / 1000 -> after
                else -> positionUs
            }
            skips.landed(asked, before?.let { it / 1000 }, after?.let { it / 1000 }, to / 1000)
            return to
        }
        override fun getBufferedPositionUs(): Long {
            val loaded = inner.bufferedPositionUs
            // Exactly the place itself is also what's answered while nothing has come yet.
            if (skippedToUs != C.TIME_UNSET && (loaded > skippedToUs || loaded == C.TIME_END_OF_SOURCE)) {
                skippedToUs = C.TIME_UNSET
                skips.loadedToPlace()
            }
            return loaded
        }
        override fun getNextLoadPositionUs(): Long = inner.nextLoadPositionUs
        override fun continueLoading(loadingInfo: LoadingInfo): Boolean = inner.continueLoading(loadingInfo)
        override fun isLoading(): Boolean = inner.isLoading
        override fun reevaluateBuffer(positionUs: Long) = inner.reevaluateBuffer(positionUs)
        override fun setEndPositionUs(endPositionUs: Long): Long = inner.setEndPositionUs(endPositionUs)
    }

    companion object {
        /**
         * Set on the player for the Skip button's seek alone, and only with this source playing: any other
         * would take it as Media3 does, whose rule with no full frame within reach isn't the place asked for.
         */
        val LANDING = SeekParameters(SkipLanding.MOST_BACK_MS * 1000, SkipLanding.MOST_ON_MS * 1000)

        /** Full frames further apart than this: the exact place is worth the wait. */
        const val MOST_BACK_US = 12 * C.MICROS_PER_SECOND
    }
}
