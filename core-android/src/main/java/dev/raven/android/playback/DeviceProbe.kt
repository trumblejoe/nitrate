package dev.raven.android.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import dev.raven.core.playback.AudioCodecCaps
import dev.raven.core.playback.CodecLevels
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.VideoCodecCaps

/** Reads what this Android device *claims* it can play: decoders, display HDR, HDMI passthrough. */
object DeviceProbe {
    /** The system build ("Android 14 · PS7633"): changes with every system update, which can bring other decoders. */
    fun systemBuild(): String = "Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.DISPLAY}"

    /** Whether the named decoder handles Dolby Vision (as opposed to plain HEVC fallback). */
    fun isDolbyVisionDecoder(name: String?): Boolean = name != null &&
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { info ->
            info.name == name && info.supportedTypes.any { it.equals(DeviceCapabilities.DOLBY_VISION_MIME, true) }
        }

    /** Media3 encodings for bitstreaming a codec over HDMI. */
    private val PASSTHROUGH = mapOf(
        "ac3" to C.ENCODING_AC3,
        "eac3" to C.ENCODING_E_AC3,
        "truehd" to C.ENCODING_DOLBY_TRUEHD,
        "dts" to C.ENCODING_DTS,
    )

    private val DV_PROFILE_NUMBERS = mapOf(
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtr to 4,
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheStn to 5,
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDth to 6,
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb to 7,
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt to 8,
        MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvavSe to 9,
    )

    private val TEN_BIT_PROFILES = mapOf(
        // High 10 is rare in hardware, but some boxes have it.
        "video/avc" to setOf(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10),
        "video/hevc" to setOf(
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus,
        ),
        "video/x-vnd.on2.vp9" to setOf(
            MediaCodecInfo.CodecProfileLevel.VP9Profile2,
            MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR,
        ),
        "video/av01" to setOf(
            MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10,
            MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10,
        ),
    )

    /**
     * Profiles in Jellyfin's names (lower case) and the decoder profile that takes each, for the
     * ones a TV's decoder may lack. HEVC Range Extensions (4:2:2/4:4:4) have no Android profile
     * constant, so no decoder can claim them: always missing.
     */
    private val CHECKED_PROFILES: Map<String, Map<String, Int?>> = mapOf(
        "video/avc" to mapOf(
            "high 4:2:2" to MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422,
            "high 4:2:2 intra" to MediaCodecInfo.CodecProfileLevel.AVCProfileHigh422,
            "high 4:4:4 predictive" to MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444,
            "high 4:4:4 intra" to MediaCodecInfo.CodecProfileLevel.AVCProfileHigh444,
        ),
        "video/hevc" to mapOf("rext" to null, "scc" to null),
    )

    /** How the FFmpeg audio decoder shows up in capabilities and Playback settings. */
    const val SOFTWARE_AUDIO_DECODER = "FFmpeg (software)"

    @OptIn(UnstableApi::class)
    private fun ffmpegDecodes(mime: String): Boolean =
        runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() && androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)

    @OptIn(UnstableApi::class)
    private fun softwareVideo(mime: String): Boolean = runCatching { dev.raven.ffmpeg.FfmpegVideoDecoder.supports(mime) }.getOrDefault(false)

    /** What was probed, with the reading of the display and sound output it goes by. */
    @Volatile private var probed: Pair<DeviceCapabilities, OutputReading>? = null

    /**
     * [probe], with the decoders read once per app run (they don't change, and take long to list) and
     * the display and sound output as they are now: asked each time, which is cheap.
     */
    fun current(context: Context): DeviceCapabilities {
        val app = context.applicationContext
        val (caps, last) = probed ?: synchronized(this) { probed ?: (probe(app) to readOutput(app)).also { probed = it } }
        val now = readOutput(app).after(last, box = app.packageName.contains(".tv"))
        if (now == last) return caps
        return synchronized(this) {
            // Another thread may have brought it up to date meanwhile.
            val (latest, at) = probed ?: (caps to last)
            now.applyTo(latest, at) { withSound(it, app) }.also { probed = it to now }
        }
    }

    private fun readOutput(context: Context): OutputReading {
        val display = display(context)
        val mode = display?.mode
        return OutputReading(
            hdr = hdrOf(display),
            modes = display?.supportedModes?.map { "${it.physicalWidth}x${it.physicalHeight}@${it.refreshRate}" }.orEmpty().toSet(),
            width = mode?.physicalWidth ?: 1920,
            height = mode?.physicalHeight ?: 1080,
            sound = SoundOutputs.current(context).value,
        )
    }

    private fun display(context: Context): Display? = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)

    private fun hdrOf(display: Display?): Set<String> {
        // Android 14 moved HDR types onto the display mode; older ones only have the capabilities.
        @Suppress("DEPRECATION")
        val types = display?.hdrCapabilities?.supportedHdrTypes?.toList().orEmpty() +
            (if (Build.VERSION.SDK_INT >= 34) display?.mode?.supportedHdrTypes?.toList().orEmpty() else emptyList())
        return types.mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "DOVI"
                4 /* HDR_TYPE_HDR10_PLUS, API 29 */ -> "HDR10Plus"
                else -> null
            }
        }.toSet()
    }

    @OptIn(UnstableApi::class)
    private fun passthrough(context: Context): AudioCapabilities? =
        runCatching { AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null) }.getOrNull()

    @OptIn(UnstableApi::class)
    private fun takes(passthrough: AudioCapabilities?, codec: String): Boolean =
        PASSTHROUGH[codec]?.let { passthrough?.supportsEncoding(it) } == true

    @OptIn(UnstableApi::class)
    private fun extras(passthrough: AudioCapabilities?): Set<String> = buildSet {
        if (passthrough?.supportsEncoding(C.ENCODING_DTS_HD) == true) add(DeviceCapabilities.DTS_HD)
        if (passthrough?.supportsEncoding(C.ENCODING_DTS_UHD_P2) == true) add(DeviceCapabilities.DTS_X_P2)
        if (passthrough?.supportsEncoding(C.ENCODING_E_AC3_JOC) == true) add(DeviceCapabilities.ATMOS_EAC3)
    }

    /** [caps] with what the sound output takes untouched read again. */
    private fun withSound(caps: DeviceCapabilities, context: Context): DeviceCapabilities {
        val passthrough = passthrough(context) ?: return caps
        return caps.copy(
            audio = caps.audio.mapValues { (codec, c) -> c.copy(passthrough = takes(passthrough, codec)) },
            passthroughExtras = extras(passthrough),
        )
    }

    private val RATES = listOf(120, 60, 50, 30, 25, 24)

    /**
     * The frame rate a decoder sustains at [w]×[h], and where that comes from: the maker's declared
     * performance points (Android 10+), else the codec's own size-and-rate limit, else the vendor's
     * measured rate (shown, not sent: those run low). Null when the size isn't supported or none says.
     */
    private fun sustainedRate(v: MediaCodecInfo.VideoCapabilities, w: Int, h: Int): Pair<Float, String>? {
        if (!runCatching { v.isSizeSupported(w, h) }.getOrDefault(false)) return null
        if (Build.VERSION.SDK_INT >= 29) {
            val points = runCatching { v.supportedPerformancePoints }.getOrNull()
            if (!points.isNullOrEmpty()) {
                RATES.firstOrNull { fps -> points.any { it.covers(MediaCodecInfo.VideoCapabilities.PerformancePoint(w, h, fps)) } }
                    ?.let { return it.toFloat() to "declared" }
            }
        }
        RATES.firstOrNull { fps -> runCatching { v.areSizeAndRateSupported(w, h, fps.toDouble()) }.getOrDefault(false) }
            ?.let { return it.toFloat() to "allowed" }
        return runCatching { v.getAchievableFrameRatesFor(w, h)?.upper?.toFloat() }.getOrNull()?.let { it to "measured" }
    }

    @OptIn(UnstableApi::class)
    fun probe(context: Context): DeviceCapabilities {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filterNot { it.isEncoder }

        val video = DeviceCapabilities.VIDEO_CODECS.mapNotNull { (codec, mime) ->
            val software = softwareVideo(mime)
            decoders.mapNotNull { info ->
                val type = info.supportedTypes.firstOrNull { it.equals(mime, true) } ?: return@mapNotNull null
                val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull() ?: return@mapNotNull null
                // Secure-only decoders play DRM streams, never an ordinary file.
                if (info.name.endsWith(".secure", ignoreCase = true) ||
                    caps.isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback)
                ) return@mapNotNull null
                val v = caps.videoCapabilities ?: return@mapNotNull null
                val r4k = sustainedRate(v, 3840, 2160)
                val r1080 = sustainedRate(v, 1920, 1080)
                VideoCodecCaps(
                    codec = codec,
                    mime = mime,
                    decoderName = info.name,
                    hardware = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else !info.name.startsWith("OMX.google") && !info.name.startsWith("c2.android"),
                    maxWidth = v.supportedWidths.upper,
                    maxHeight = v.supportedHeights.upper,
                    tenBit = caps.profileLevels.any { it.profile in TEN_BIT_PROFILES[mime].orEmpty() },
                    missingProfiles = CHECKED_PROFILES[mime].orEmpty().filter { (_, profile) -> profile == null || caps.profileLevels.none { it.profile == profile } }.keys,
                    maxLevel = CodecLevels.highest(codec, caps.profileLevels.map { it.level }),
                    fps4k = r4k?.first,
                    fps1080 = r1080?.first,
                    rateSource = (r4k ?: r1080)?.second,
                    softwareFallback = software,
                )
            }.let(VideoCodecCaps::combine)
                // Profiles the device lacks that Raven's software decoder takes (H.264's 4:2:2 and 4:4:4).
                ?.let { if (software && codec == "h264" && it.missingProfiles.isNotEmpty()) it.copy(softwareProfiles = true) else it }
                // The device's own decoders, with 10-bit from Raven's when they're 8-bit only (Hi10P H.264).
                ?.let { if (software && !it.tenBit && codec == "h264") it.copy(softwareTenBit = true) else it }
                // None of its own: Raven's software decoder, up to 1080p (10-bit for H.264; 8-bit for
                // the rest, AV1 and VP9 included: its pictures go out 8-bit, so 10-bit HDR would be
                // shown flat; the server converts those).
                ?: if (software) VideoCodecCaps(codec, mime, DeviceCapabilities.SOFTWARE_VIDEO_DECODER, hardware = false,
                    maxWidth = 1920, maxHeight = 1080, tenBit = codec == "h264") else null
        }.associateBy { it.codec }

        val passthrough = passthrough(context)
        val audio = DeviceCapabilities.AUDIO_CODECS.map { (codec, mime) ->
            // The device's own decoder, else Raven's FFmpeg one (DTS, TrueHD, Dolby, ALAC) when built in;
            // Opus with more than two channels goes to FFmpeg first when it has Opus (MultichannelOpusRenderer).
            val own = decoders.firstOrNull { info -> info.supportedTypes.any { it.equals(mime, true) } }?.name
            val decoder = if (codec == "opus" && own != null && ffmpegDecodes(mime)) "$own for stereo; $SOFTWARE_AUDIO_DECODER for 5.1 and 7.1"
                else own ?: SOFTWARE_AUDIO_DECODER.takeIf { ffmpegDecodes(mime) }
            codec to AudioCodecCaps(codec, decoder, takes(passthrough, codec))
        }.toMap()

        val display = display(context)
        val dolbyVision = decoders.flatMap { info ->
            info.supportedTypes.filter { it.equals(DeviceCapabilities.DOLBY_VISION_MIME, true) }.flatMap { type ->
                runCatching { info.getCapabilitiesForType(type).profileLevels.mapNotNull { DV_PROFILE_NUMBERS[it.profile] } }.getOrDefault(emptyList())
            }
        }.toSet()

        // Physical panel size, not the (often 1080p) UI size.
        val mode = display?.mode
        return DeviceCapabilities(
            ravenDecodes = DeviceCapabilities.VIDEO_CODECS.filter { (id, mime) -> id in dev.raven.core.playback.RavenDecoder.VIDEO && softwareVideo(mime) }.keys +
                DeviceCapabilities.AUDIO_CODECS.filter { (id, mime) -> id in dev.raven.core.playback.RavenDecoder.AUDIO && ffmpegDecodes(mime) }.keys,
            video = video,
            audio = audio,
            hdr = hdrOf(display),
            displayWidth = mode?.physicalWidth ?: 1920,
            displayHeight = mode?.physicalHeight ?: 1080,
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            dolbyVisionProfiles = dolbyVision,
            dolbyVisionConverter = dev.raven.dovi.RpuConverter.isAvailable,
            passthroughExtras = extras(passthrough),
            sdrRequest = Build.VERSION.SDK_INT >= 31,
        )
    }
}
