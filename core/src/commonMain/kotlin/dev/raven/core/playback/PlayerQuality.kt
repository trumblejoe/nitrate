package dev.raven.core.playback

import dev.raven.core.downloads.DownloadQuality
import dev.raven.core.downloads.DownloadSizing
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.StreamKind
import dev.raven.core.model.SubtitleDelivery
import dev.raven.core.words.Words
import dev.raven.core.words.joined
import dev.raven.core.words.words

/**
 * Quality chosen in the player (More): the downloads' own steps ([DownloadQuality]), so a size means the
 * same in both. No choice is Automatic: the settings' limit for where the device is ([TravelQuality]).
 * Kept while the player is open, through the next episodes (`AppContainer.playerQuality`).
 */
object PlayerQuality {
    /**
     * What to offer for a file: Original, then every size that makes it meaningfully smaller, as for a
     * download; [chosen] too when it isn't one (chosen for a bigger file before this one). Empty where
     * there is nothing to choose: music, and what plays from this device.
     */
    fun offered(plan: PlaybackPlan, runtimeMs: Long?, chosen: DownloadQuality?): List<DownloadQuality> {
        if (!plan.url.startsWith("http") || plan.source.streams.none { it.kind == StreamKind.VIDEO }) return emptyList()
        return DownloadSizing.options(plan.source, runtimeMs, hevc = false).filter { it.worthwhile || it.quality == chosen }.map { it.quality }
    }

    /** The limit [quality] puts on the stream, sound included. */
    fun limitBps(quality: DownloadQuality): Int = quality.totalBitrate(hevc = false) ?: PlaybackSettings.NO_LIMIT

    /** "Original", "1080p · 8 Mbps". */
    fun label(quality: DownloadQuality): Words =
        quality.spec(hevc = false)?.let { listOf(quality.label, formatBitrate(it.videoBitrate)).joined() } ?: quality.label

    /** What plays now: "Original" while the picture is the file's own, "8 Mbps", or "Converted" at no lower rate. */
    fun now(plan: PlaybackPlan): Words {
        val burnedIn = plan.source.streams.any { it.kind == StreamKind.SUBTITLE && it.index == plan.subtitleIndex && it.delivery == SubtitleDelivery.ENCODE }
        if (plan.method != PlayMethod.TRANSCODE || !ConversionSize.reencoded(plan.transcodeReasons, forced = plan.transcodeReasons.isEmpty(), subtitlesBurnedIn = burnedIn)) return DownloadQuality.ORIGINAL.label
        val own = plan.source.bitrate
        return TravelQuality.streamBps(plan)?.takeIf { it < (own ?: PlaybackSettings.NO_LIMIT) }?.let(::formatBitrate) ?: words("quality_converted")
    }

}
