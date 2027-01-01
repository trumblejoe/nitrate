package dev.raven.core.playback

import dev.raven.core.words.listed
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.model.MediaStream
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind

/** The effective, post-override view of one capability. Shared by the profile and the settings UI. */
data class EffectiveCapability(val id: String, val claimed: Boolean, val allowed: Boolean)

/**
 * What this device may direct play: what it reports ([DeviceCapabilities]) with the user's
 * choices (Automatic, This device, Server converts) and limits ([PlaybackSettings]) applied. Every platform's
 * server profile is built from these rules.
 */
object CapabilityRules {

    fun videoCodecs(caps: DeviceCapabilities, settings: PlaybackSettings) =
        DeviceCapabilities.VIDEO_CODECS.keys.map { EffectiveCapability(it, it in caps.video, settings.allows(it, it in caps.video)) }

    fun audioCodecs(caps: DeviceCapabilities, settings: PlaybackSettings) =
        DeviceCapabilities.AUDIO_CODECS.keys.map {
            val claimed = caps.audio[it]?.supported == true
            EffectiveCapability(it, claimed, settings.allows(it, claimed))
        }

    fun hdrFormats(caps: DeviceCapabilities, settings: PlaybackSettings) =
        DeviceCapabilities.HDR_FORMATS.map {
            EffectiveCapability(PlaybackSettings.hdrId(it), it in caps.hdr, settings.allows(PlaybackSettings.hdrId(it), it in caps.hdr))
        }

    /**
     * Jellyfin video range types that can be shown without tone mapping. Dolby Vision and HDR10+
     * files with an HDR10/HLG base layer play as that base layer when the enhanced format is off.
     * Dual-layer Dolby Vision (profile 7, from UHD Blu-ray: "DOVIWithEL") plays as its HDR10 base
     * layer too, or as Dolby Vision where [profile7] allows.
     */
    fun allowedRangeTypes(caps: DeviceCapabilities, settings: PlaybackSettings): List<String> {
        val allowed = hdrFormats(caps, settings).filter { it.allowed }.map { it.id.removePrefix("range:") }.toSet()
        return buildList {
            addAll(SDR_RANGES)
            if ("HDR10" in allowed) addAll(listOf("HDR10", "DOVIWithHDR10", "HDR10Plus", "DOVIWithHDR10Plus", "DOVIWithEL", "DOVIWithELHDR10Plus"))
            if (profile7(caps, settings) != Profile7Playback.BASE_LAYER) addAll(listOf("DOVIWithEL", "DOVIWithELHDR10Plus"))
            if ("HDR10Plus" in allowed) add("HDR10Plus")
            if ("HLG" in allowed) addAll(listOf("HLG", "DOVIWithHLG"))
            if ("DOVI" in allowed) addAll(listOf("DOVI", "DOVIWithHDR10", "DOVIWithHLG", "DOVIWithHDR10Plus"))
            // A screen without HDR whose decoder turns HDR into SDR here: no tone-mapping on the server.
            addAll(ToneMapping.ranges(caps, settings))
        }.distinct()
    }

    /** Whether Dolby Vision is shown here as Dolby Vision: reported by the display, or chosen in Formats. */
    fun dolbyVisionAllowed(caps: DeviceCapabilities, settings: PlaybackSettings): Boolean =
        hdrFormats(caps, settings).any { it.id == PlaybackSettings.hdrId("DOVI") && it.allowed }

    /**
     * Whether a Dolby Vision file with a picture of its own underneath (HDR10, HLG or SDR) plays as
     * that picture: Dolby Vision is off in Formats, or (Media3, whatever Formats says) the display
     * doesn't report it. Dolby Vision alone ("DOVI", profile 5) has nothing underneath.
     */
    fun playsBaseLayer(rangeType: String?, caps: DeviceCapabilities, settings: PlaybackSettings): Boolean =
        rangeType?.startsWith("DOVIWith") == true &&
            (!dolbyVisionAllowed(caps, settings) || (caps.engine == PlayerEngine.MEDIA3 && "DOVI" !in caps.hdr))

    /**
     * How dual-layer Dolby Vision (profile 7) plays here: as itself where a decoder takes profile 7,
     * else rewritten as profile 8.1 where a decoder takes profile 8 (and the setting allows), else
     * its HDR10 base layer. Dolby Vision must be allowed for either of the first two.
     */
    fun profile7(caps: DeviceCapabilities, settings: PlaybackSettings, layers: DolbyVisionLayers? = null): Profile7Playback =
        profile7Choice(caps, settings, layers).way

    /** [profile7] with why, when the playback test changed it. */
    fun profile7Choice(caps: DeviceCapabilities, settings: PlaybackSettings, layers: DolbyVisionLayers? = null): Profile7Choice {
        val dolbyVision = dolbyVisionAllowed(caps, settings)
        val canConvert = dolbyVision && 8 in caps.dolbyVisionProfiles && caps.dolbyVisionConverter && settings.convertProfile7
        val way = when {
            dolbyVision && 7 in caps.dolbyVisionProfiles -> Profile7Playback.DOLBY_VISION
            canConvert -> Profile7Playback.AS_PROFILE_8
            else -> Profile7Playback.BASE_LAYER
        }
        // What the playback test found on this device decides, not a setting (Profile7Choice).
        return Profile7Choice.of(way, settings.deviceCheck, layers, canConvert)
    }

    /**
     * The format choice for H.264's 4:2:2 and 4:4:4 profiles (from cameras and editors, some anime
     * releases) where the device's decoders lack them and Raven's software decoder takes them
     * instead: Automatic leaves them to that decoder (to 1080p), Server converts has the server send
     * them as ordinary H.264, for boxes too slow to decode them in software. The stored id: never rename.
     */
    const val H264_422 = "h264-422"

    /** The [H264_422] choice, where it applies here (the device lacks those profiles and Raven's decoder takes them); null elsewhere. */
    fun h264Profiles(caps: DeviceCapabilities, settings: PlaybackSettings): EffectiveCapability? =
        caps.video["h264"]?.takeIf { it.softwareProfiles && it.missingProfiles.isNotEmpty() }
            ?.let { EffectiveCapability(H264_422, claimed = true, allowed = settings.overrides[H264_422] != Override.NEVER) }

    /** The tallest video a software-only decoder is trusted with. */
    const val SOFTWARE_MAX_HEIGHT = 1080

    /** Size and bit-depth limit for direct playing one video codec. */
    data class VideoLimit(
        val codec: String,
        val maxWidth: Int,
        val maxHeight: Int,
        val tenBit: Boolean,
        /** 10-bit only up to this height (a software decoder takes it, the hardware doesn't). */
        val tenBitMaxHeight: Int? = null,
        /** Decoded in software, which doesn't deinterlace: interlaced video is left to the server. */
        val progressiveOnly: Boolean = false,
        /** Profiles (Jellyfin's names) the device's decoders don't take: see [softwareProfiles]. */
        val missingProfiles: Set<String> = emptySet(),
        /** Those profiles go to Raven's software decoder (to 1080p, progressive) rather than the server. */
        val softwareProfiles: Boolean = false,
        /** The decoder's highest level ([CodecLevels]), sent as the most the server may send as it is; null: none. */
        val maxLevel: Int? = null,
        /** The frame rate the decoder sustains above 1080p, and at 1080p and below; null: no limit sent. */
        val fps4k: Float? = null,
        val fps1080: Float? = null,
        /** H.264: the most reference frames its level holds at 1080p and at 720p; null: no limit sent. */
        val refs1080: Int? = null,
        val refs720: Int? = null,
        /** Level and reference-frame limits only above this height: below it Raven's software decoder takes what the device's can't. */
        val limitsAbove: Int = 0,
        /** The user's own level limit (the fixer's "Always convert above level …"), at every size. */
        val userLevel: Int? = null,
        /** The user's own reference-frame limit (the fixer's "Always convert with more than … reference frames"), at every size. */
        val userRefs: Int? = null,
        /**
         * Conversions into this codec are asked for 8-bit: the hardware decodes only 8-bit (10-bit is
         * software only), or the user sends the codec to Raven's decoder, where 8-bit is lighter.
         */
        val convertEightBit: Boolean = false,
        /** Only Raven's decoder takes this codec here (none of the device's own, or it's set to Raven's). */
        val ravenOnly: Boolean = false,
    ) {
        /** Whether [v] would go to Raven's decoder, which hands on 8-bit SDR and doesn't tone-map: its HDR is left to the server. */
        fun ravenDecodes(v: MediaStream): Boolean = ravenOnly ||
            tenBitMaxHeight != null && (v.bitDepth ?: 8) > 8 ||
            softwareProfiles && v.profile?.lowercase() in missingProfiles ||
            limitsAbove > 0 && maxLevel != null && (v.level ?: 0) > maxLevel && (v.height ?: 0) in 1..limitsAbove
    }

    /** The range types with nothing HDR to lose, all that Raven's decoder is given. */
    val SDR_RANGES = listOf("SDR", "DOVIWithSDR")

    /** Limits for every allowed video codec, after per-codec and global caps. */
    fun videoLimits(caps: DeviceCapabilities, settings: PlaybackSettings): List<VideoLimit> {
        val userWidth = settings.maxResolution.width ?: Int.MAX_VALUE
        val userHeight = settings.maxResolution.height ?: Int.MAX_VALUE
        return videoCodecs(caps, settings).filter { it.allowed }.map { cap ->
            // A codec forced on that the device doesn't report gets 4K (or the panel size) and 10-bit.
            // Set to Raven's decoder: played as its software decoder plays (1080p, progressive, no hardware limits).
            val raven = cap.id in settings.ravenDecoder && cap.id in RavenDecoder.VIDEO
            val c = caps.video[cap.id]?.let { if (raven) it.copy(hardware = false, tenBit = cap.id == "h264", missingProfiles = emptySet()) else it }
            // Software decoding keeps up to 1080p; above that it stutters on TV boxes and phones.
            // "Always" for the codec lifts it (the user, or the playback test, knows better).
            val softCap = if (c != null && !c.hardware && settings.overrides[cap.id] != Override.ALWAYS) SOFTWARE_MAX_HEIGHT else Int.MAX_VALUE
            val maxHeight = minOf(c?.maxHeight ?: maxOf(caps.displayHeight, 2160), userHeight, settings.codecMaxHeight[cap.id] ?: Int.MAX_VALUE, softCap)
            // "10-bit allowed by test" lifts an 8-bit-only hardware report, unless Raven's own software
            // decoder is what played the 10-bit clip: then 10-bit stays at its 1080p limit (below).
            val byTest = cap.id in settings.tenBitAllowed && c?.softwareTenBit != true
            val tenBit = (c?.tenBit ?: true || byTest) && cap.id !in settings.eightBitOnly
            // The hardware is 8-bit only but Raven's software decoder takes 10-bit up to 1080p.
            val softTenBit = !tenBit && c?.softwareTenBit == true && cap.id !in settings.eightBitOnly && maxHeight > 0
            VideoLimit(
                codec = cap.id,
                maxWidth = minOf(c?.maxWidth ?: maxOf(caps.displayWidth, 3840), userWidth, if (softCap < Int.MAX_VALUE) softCap * 16 / 9 else Int.MAX_VALUE),
                maxHeight = maxHeight,
                tenBit = tenBit || softTenBit,
                tenBitMaxHeight = if (softTenBit) minOf(SOFTWARE_MAX_HEIGHT, maxHeight) else null,
                // Software decoding keeps to progressive; "Server deinterlaces" for every codec.
                progressiveOnly = settings.deinterlaceOnServer || (c != null && !c.hardware && settings.overrides[cap.id] != Override.ALWAYS),
                // "Always" for the codec: the user says it plays everything.
                missingProfiles = if (settings.overrides[cap.id] == Override.ALWAYS) emptySet() else c?.missingProfiles.orEmpty(),
                // Server converts for H.264 4:2:2/4:4:4: those profiles go to the server, not Raven's decoder.
                softwareProfiles = c?.softwareProfiles == true && !(cap.id == "h264" && settings.overrides[H264_422] == Override.NEVER),
                userLevel = settings.codecMaxLevel[cap.id],
                userRefs = settings.codecMaxRefs[cap.id],
                convertEightBit = softTenBit || raven,
                ravenOnly = raven || c?.decoderName == DeviceCapabilities.SOFTWARE_VIDEO_DECODER,
            ).let { limit -> speedLimits(limit, c, settings.overrides[cap.id] == Override.ALWAYS) }
        }
    }

    /** Frame rates below this are sent as a limit; at or above it the decoder takes anything films use. */
    const val FULL_RATE = 59.0f

    /**
     * The decoder's level, the frame rates it sustains and (H.264) the reference frames its level
     * holds, as limits for the server, unless the codec is set to This device. Only a hardware
     * decoder's: Raven's software decoder is limited by size and progressive pictures already.
     */
    private fun speedLimits(limit: VideoLimit, c: VideoCodecCaps?, always: Boolean): VideoLimit {
        if (always || c == null || !c.hardware) return limit
        val level = c.maxLevel?.takeIf { limit.codec in CodecLevels.LEVELLED }
        val h264 = limit.codec == "h264" && level != null
        return limit.copy(
            maxLevel = level,
            // Vendors' measured rates run low (a 4K decoder "measured" at 24.1): shown, never sent.
            fps4k = c.fps4k?.takeIf { it < FULL_RATE && limit.maxHeight > 1080 && c.rateSource != "measured" },
            fps1080 = c.fps1080?.takeIf { it < FULL_RATE && c.rateSource != "measured" },
            refs1080 = if (h264) CodecLevels.h264MaxRefFrames(level!!, 1920, 1080).takeIf { it < 16 } else null,
            refs720 = if (h264) CodecLevels.h264MaxRefFrames(level!!, 1280, 720).takeIf { it < 16 } else null,
            limitsAbove = if (c.softwareFallback) SOFTWARE_MAX_HEIGHT else 0,
        )
    }

    /**
     * Which capability to blame when direct play fails: the HDR format for HDR video (the codec
     * usually works in SDR), else the video or audio codec. Null when the plan doesn't say.
     */
    fun failureCapabilityId(plan: PlaybackPlan, videoFailed: Boolean): String? {
        val streams = plan.source.streams
        return if (videoFailed) {
            val video = streams.firstOrNull { it.kind == StreamKind.VIDEO } ?: return null
            val range = video.rangeType
            when {
                range == null || range == "SDR" || range == "Unknown" -> video.codec?.lowercase()
                range.startsWith("DOVI") -> PlaybackSettings.hdrId("DOVI")
                range.startsWith("HDR10Plus") -> PlaybackSettings.hdrId("HDR10Plus")
                else -> PlaybackSettings.hdrId(range)
            }
        } else {
            streams.firstOrNull { it.index == plan.audioIndex }?.codec?.lowercase()
        }
    }
}

/**
 * Which kind of dual-layer Dolby Vision (profile 7) a file is, by how much its enhancement layer
 * carries: MEL (minimal: next to nothing, as most streaming-style encodes) or FEL (full: a second
 * picture layer, as many disc copies). Found while playing (its size per frame), then remembered
 * for the file on this device.
 */
enum class DolbyVisionLayers(val short: String, val label: String) {
    MEL("MEL", "MEL (a minimal enhancement layer)"),
    FEL("FEL", "FEL (a full enhancement layer)");

    companion object {
        /** Above this many enhancement-layer bytes a frame on average, it's a full layer. */
        const val FEL_BYTES_PER_FRAME = 3_000

        /** Frames looked at before saying. */
        const val FRAMES = 48

        fun of(averageBytesPerFrame: Long): DolbyVisionLayers = if (averageBytesPerFrame > FEL_BYTES_PER_FRAME) FEL else MEL

        fun parse(name: String?): DolbyVisionLayers? = entries.firstOrNull { it.name == name }
    }
}

/** How dual-layer Dolby Vision (profile 7) is played: see [CapabilityRules.profile7]. */
enum class Profile7Playback(val label: Words) {
    DOLBY_VISION(words("p7way_dolby_vision")),
    AS_PROFILE_8(words("p7way_as_profile_8")),
    BASE_LAYER(words("p7way_base_layer")),
}

/**
 * How profile 7 plays on this device after the playback test (its profile 7 clips, each kind tried
 * as Dolby Vision 7 where a decoder claims it, converted to 8.1, and as its HDR10 base layer):
 * the way stays unless the test showed no picture that way for a kind while a safer way played,
 * and then that kind steps down (Dolby Vision 7 → converted, where the device can convert, → base
 * layer). A file whose kind isn't known yet (not played here) goes the safest way either kind
 * needed. Without a test, or with nothing better to choose, [way] stays. Never a setting.
 */
data class Profile7Choice(val way: Profile7Playback, val because: Words? = null) {
    companion object {
        fun of(way: Profile7Playback, check: DeviceCheck?, layers: DolbyVisionLayers?, canConvert: Boolean = true): Profile7Choice {
            if (check == null || way == Profile7Playback.BASE_LAYER) return Profile7Choice(way)
            val kinds = layers?.let(::listOf) ?: DolbyVisionLayers.entries
            val ways = kinds.map { it to wayFor(it, way, check, canConvert) }
            // Ordinal order is native, converted, base layer: the highest is the safest.
            val chosen = ways.maxOf { it.second }
            if (chosen == way) return Profile7Choice(way)
            val which = listed(ways.filter { it.second == chosen }.map { it.first.short })
            val tried = if (way == Profile7Playback.DOLBY_VISION && chosen == Profile7Playback.BASE_LAYER) words("p7_tried_dv7_or_converted")
                else if (way == Profile7Playback.DOLBY_VISION) words("p7_tried_dv7") else words("p7_tried_converted")
            val now = if (chosen == Profile7Playback.AS_PROFILE_8) words("p7_now_converted") else words("p7_now_base_layer")
            return Profile7Choice(chosen, words("p7_because", which, tried, now))
        }

        /** How [kind] plays starting from [way], stepping down while the test found that way fails and a safer one plays. */
        fun wayFor(kind: DolbyVisionLayers, way: Profile7Playback, check: DeviceCheck, canConvert: Boolean = true): Profile7Playback {
            var w = way
            if (w == Profile7Playback.DOLBY_VISION && fails(kind, w, check)) {
                w = when {
                    canConvert && plays(kind, Profile7Playback.AS_PROFILE_8, check) -> Profile7Playback.AS_PROFILE_8
                    plays(kind, Profile7Playback.BASE_LAYER, check) -> Profile7Playback.BASE_LAYER
                    else -> return way
                }
            }
            if (w == Profile7Playback.AS_PROFILE_8 && needsBaseLayer(kind, check)) w = Profile7Playback.BASE_LAYER
            return w
        }

        /** Whether the test found [kind] fails converted but plays as its base layer (any of its clips). */
        fun needsBaseLayer(kind: DolbyVisionLayers, check: DeviceCheck): Boolean =
            fails(kind, Profile7Playback.AS_PROFILE_8, check) && plays(kind, Profile7Playback.BASE_LAYER, check)

        private fun results(kind: DolbyVisionLayers, way: Profile7Playback, check: DeviceCheck) =
            PlaybackTest.profile7Clips(heavy = true, native = true).filter { it.layers == kind && it.profile7 == way }.mapNotNull { check.clips[it.key] }

        private fun showed(c: CheckedClip) = c.outcome == Outcome.PASSED || c.outcome == Outcome.FALLBACK

        /** Some clip of [kind] played [way] showed no picture. */
        private fun fails(kind: DolbyVisionLayers, way: Profile7Playback, check: DeviceCheck) = results(kind, way, check).any { !showed(it) }

        /** Every clip of [kind] played [way] showed a picture (and there was one). */
        private fun plays(kind: DolbyVisionLayers, way: Profile7Playback, check: DeviceCheck) = results(kind, way, check).let { it.isNotEmpty() && it.all(::showed) }
    }
}
