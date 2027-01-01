package dev.raven.core.playback

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * The size the server re-encodes a picture at. Jellyfin sizes a conversion by the decoder's limit
 * the device profile states (up to 4K on most TV boxes), not by the screen: a 4K film for a 1080p TV
 * was encoded at 4K, four times the server's work and network for nothing the TV can show. When the
 * server re-encodes the picture anyway, its stream address is asked for the screen's size (or the
 * smaller [ConvertSize] chosen) and a rate to match; a picture played as it is, or only repackaged,
 * is never touched (a size limit there would make the server re-encode it).
 */
object ConversionSize {
    /** Jellyfin's reasons that mean the picture itself is re-encoded (its `TranscodeReasons`). */
    val PICTURE_REASONS = setOf(
        "VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoCodecTagNotSupported",
        "VideoResolutionNotSupported", "VideoBitDepthNotSupported", "VideoRangeTypeNotSupported", "VideoFramerateNotSupported",
        "RefFramesNotSupported", "AnamorphicVideoNotSupported", "InterlacedVideoNotSupported", "VideoRotationNotSupported",
        "VideoBitrateNotSupported", "ContainerBitrateExceedsLimit", "UnknownVideoStreamInfo",
    )

    /**
     * Whether Jellyfin's [transcodeReasons] mean the picture is re-encoded. "DirectPlayError" says only
     * that direct play was turned off (as when Raven asks for just the sound to be converted), so
     * beside another reason it says nothing about the picture.
     */
    fun pictureReason(transcodeReasons: Collection<String>): Boolean =
        transcodeReasons.any { it in PICTURE_REASONS } || transcodeReasons.isNotEmpty() && transcodeReasons.all { it == "DirectPlayError" }

    /**
     * The conversion's stream address [url] when only the sound (or the container) is to change, for a
     * picture whose own rate the server doesn't know: without its VideoBitrate limit. Jellyfin 12.4 never
     * copies a picture of unknown rate while there's a limit, so it was re-encoded to 8-bit SDR for the
     * sound's sake. Unchanged when the picture is [reencoded] anyway, its rate [videoBps] is known, or the
     * whole file's [sourceBps] isn't known to be within [maxBps].
     */
    fun keepPicture(url: String, videoBps: Int?, sourceBps: Int?, maxBps: Int, reencoded: Boolean): String {
        if (reencoded || videoBps != null || sourceBps == null || sourceBps > maxBps) return url
        return url.replace(Regex("&VideoBitrate=[^&]*", RegexOption.IGNORE_CASE), "")
    }

    /**
     * The conversion's stream address [url] with copying the picture ruled out, for a picture in HDR
     * ([videoRange], Jellyfin's `VideoRangeType`) when no HDR is asked for. Jellyfin 12.4 decides to convert
     * Dolby Vision over HDR10 or HLG there, then finds as it streams that it could copy it after all, and
     * lists both: HDR sent as it is, and the conversion, in pieces of different lengths kept under the same
     * names. Unchanged when some HDR is asked for: the server may then copy the picture without its
     * Dolby Vision, which is better than converting it.
     */
    fun neverCopied(url: String, videoRange: String?, reencoded: Boolean): String {
        if (!reencoded || videoRange == null || videoRange in CapabilityRules.SDR_RANGES) return url
        val asked = Regex("[?&][^=&]*-rangetype=([^&]*)", RegexOption.IGNORE_CASE).findAll(url)
            .flatMap { it.groupValues[1].replace("%2C", ",", ignoreCase = true).replace("%7C", ",", ignoreCase = true).split(',', '|') }.toList()
        if (asked.isEmpty() || asked.any { it !in CapabilityRules.SDR_RANGES }) return url
        return withParam(url, "AllowVideoStreamCopy", "false")
    }

    /** Below this the rate isn't lowered further (a 720p picture still needs room). */
    const val MIN_BPS = 4_000_000L

    /** A smaller picture's rate: its share of the pixels, with room for the server's quicker encoders. */
    private const val HEADROOM = 1.5

    /**
     * The box (width, height) a conversion should fit on a [screenWidth]×[screenHeight] screen with
     * [choice]: the screen's own size held landscape, or the chosen height at 16:9 when smaller; no taller
     * than [maxHeight] either (a size chosen in the player).
     */
    fun box(screenWidth: Int, screenHeight: Int, choice: ConvertSize, maxHeight: Int? = null): Pair<Int, Int> {
        val w = max(screenWidth, screenHeight).takeIf { it > 0 } ?: 1920
        val h = min(screenWidth, screenHeight).takeIf { it > 0 } ?: 1080
        val capH = listOfNotNull(choice.height, maxHeight).minOrNull() ?: return w to h
        return min(w, capH * 16 / 9) to min(h, capH)
    }

    /**
     * The conversion's stream address [url] for a [sourceWidth]×[sourceHeight] picture of
     * [sourceBps], fitted into [box]: MaxWidth/MaxHeight no larger than the box (or than the
     * server's own, when smaller) and VideoBitrate scaled to the smaller picture. Unchanged when the
     * picture already fits, its size isn't known, or [reencoded] is false. [keepRate]: the rate goes
     * with the size already.
     */
    fun fit(url: String, sourceWidth: Int?, sourceHeight: Int?, sourceBps: Long?, box: Pair<Int, Int>, reencoded: Boolean, keepRate: Boolean = false): String {
        if (!reencoded || url.contains("static=true", ignoreCase = true)) return url
        val w = sourceWidth?.takeIf { it > 0 } ?: return url
        val h = sourceHeight?.takeIf { it > 0 } ?: return url
        val boxW = min(box.first, param(url, "MaxWidth")?.toIntOrNull() ?: Int.MAX_VALUE)
        val boxH = min(box.second, param(url, "MaxHeight")?.toIntOrNull() ?: Int.MAX_VALUE)
        if (w <= boxW && h <= boxH) return url
        val scale = min(boxW.toDouble() / w, boxH.toDouble() / h)
        var out = withParam(withParam(url, "MaxWidth", boxW.toString()), "MaxHeight", boxH.toString())
        val rate = param(url, "VideoBitrate")?.toLongOrNull() ?: sourceBps
        if (!keepRate && rate != null && rate > 0) {
            val scaled = max((rate * scale * scale * HEADROOM).roundToLong(), MIN_BPS)
            if (scaled < rate) out = withParam(out, "VideoBitrate", scaled.toString())
        }
        return out
    }

    /** Whether the server re-encodes the picture: told to, a picture reason, or subtitles drawn into it. */
    fun reencoded(transcodeReasons: List<String>, forced: Boolean, subtitlesBurnedIn: Boolean): Boolean =
        forced || subtitlesBurnedIn || pictureReason(transcodeReasons)

    private fun param(url: String, name: String): String? =
        Regex("[?&]$name=([^&]*)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)

    private fun withParam(url: String, name: String, value: String): String {
        val re = Regex("([?&])$name=[^&]*", RegexOption.IGNORE_CASE)
        return if (re.containsMatchIn(url)) re.replace(url) { "${it.groupValues[1]}$name=$value" }
        else url + (if ('?' in url) "&" else "?") + "$name=$value"
    }
}
