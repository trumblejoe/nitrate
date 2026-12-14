package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
enum class ClipKind { VIDEO, AUDIO, SUBTITLE }

/** A bundled test clip (see tools/generate-test-clips.sh). */
data class TestClip(
    val asset: String,
    val label: String,
    val kind: ClipKind,
    /** Jellyfin codec name. */
    val codec: String,
    val height: Int = 0,
    val tenBit: Boolean = false,
    /** HDR format as a Jellyfin range name (HDR10, HLG, DOVI), or null for SDR. */
    val hdr: String? = null,
    /** Dolby Vision profile for DOVI clips (5, 7 or 8). */
    val dolbyVisionProfile: Int? = null,
    /** Profile 7: the way it's played in this run (as Dolby Vision 7, converted to 8.1, or its HDR10 base layer), as real files are. */
    val profile7: Profile7Playback? = null,
    /** Profile 7: which kind the clip is. */
    val layers: DolbyVisionLayers? = null,
    /** Served by the Companion (its test clip id) rather than bundled: too big to ship in the app. */
    val fromServer: String? = null,
    /** A stretch of a file in the user's own library (its item id): the hardest of its format ([PlaybackTest.librarySample]). */
    val fromLibrary: String? = null,
    /** Where the stretch starts, for [fromLibrary]. */
    val startMs: Long = 0,
    /** Its level as Jellyfin numbers it ([CodecLevels]), when that's what it tests. */
    val level: Int? = null,
    /** Its frame rate. */
    val fps: Int = 24,
    /** The profile it tests, in Jellyfin's name ("high 4:2:2"), when that's what it tests. */
    val profile: String? = null,
    /** Sound: its channels, for a walk whose placement is checked ([ChannelPlacement]); 0: not a walk. */
    val channels: Int = 0,
    /** Subtitles: the kind whose track is chosen in the subtitle clip ([SubtitleCheck]). */
    val subtitle: SubtitleKind? = null,
    /** Its name on screen when [label] (the format's technical name) isn't enough: a file of the user's own, a profile 7 way. */
    val title: Words? = null,
    /** [title] within a sentence ("your hardest HEVC file"). */
    val inSentence: Words? = null,
    /**
     * Surround decoded on this device rather than passed through, as a Sound choice (Clearer
     * dialogue, Fuller dialogue, Night) or Decode here has it: how many channels the device's
     * decoder gives when asked for them all ([DecoderChannels]), and as a walk ([channels]) whether
     * each is in its own place; one that folds 5.1 down or misplaces a speaker is offered Nitrate's
     * decoder for the format.
     */
    val decodedHere: Boolean = false,
) {
    /** Its name on screen. */
    val shown: Words get() = title ?: Words.plain(label)

    /** Its name within a sentence. */
    val lower: Words get() = inSentence ?: shown

    val uri get() = "asset:///testclips/$asset"

    /**
     * What its result is kept under: the file, for profile 7 with the way it was played, for the
     * subtitle clip with the kind; a library file by what it samples ("library:hevc:dv7").
     */
    val key: String get() = if (fromLibrary != null) asset else asset + (profile7?.let { "#${it.name}" } ?: "") + (subtitle?.let { "#${it.id}" } ?: "") + (if (decodedHere) "#decoded" else "")

    /** Whether the device's reported capabilities say this clip should play. */
    fun claimed(caps: DeviceCapabilities): Boolean = when (kind) {
        // Every Android player takes these: whether they're drawn is what the test finds out.
        ClipKind.SUBTITLE -> true
        ClipKind.AUDIO -> if (decodedHere) caps.audio[codec]?.decoder != null || codec in caps.nitrateDecodes else caps.audio[codec]?.supported == true
        ClipKind.VIDEO -> if (profile7 != null) {
            val v = caps.video[codec]
            val decodes = v != null && v.maxHeight >= height && (!tenBit || v.tenBit)
            decodes && when (profile7) {
                Profile7Playback.DOLBY_VISION -> 7 in caps.dolbyVisionProfiles
                Profile7Playback.AS_PROFILE_8 -> 8 in caps.dolbyVisionProfiles && caps.dolbyVisionConverter
                Profile7Playback.BASE_LAYER -> "HDR10" in caps.hdr
            }
        } else {
            val v = caps.video[codec]
            val dv = dolbyVisionProfile == null || dolbyVisionProfile in caps.dolbyVisionProfiles
            // The decoder's rating, where it gives one: level, and frame rate at this size.
            val levelOk = level == null || v?.maxLevel == null || v.maxLevel >= level
            val rate = if (height > 1080) v?.fps4k else v?.fps1080
            val fpsOk = rate == null || rate >= fps
            // A profile the device's decoders lack plays only where Nitrate's decoder takes it.
            val profileOk = profile == null || v == null || profile !in v.missingProfiles || v.softwareProfiles
            v != null && v.maxHeight >= height && (!tenBit || v.tenBit) && (hdr == null || hdr in caps.hdr) && dv && levelOk && fpsOk && profileOk
        }
    }
}

/**
 * The hardest file to decode of one format in the user's library (the Companion's format index):
 * the most pixels a second, then the highest bit rate. Its name is never shown (an episode's would
 * be a spoiler); it's told by its numbers.
 */
data class HeaviestFile(
    val codec: String,
    val itemId: String,
    val width: Int,
    val height: Int,
    val frameRate: Double? = null,
    val bitRate: Int? = null,
    val bitDepth: Int? = null,
    val interlaced: Boolean = false,
    val runTimeMs: Long = 0,
    /** How many files of the format the library holds. */
    val files: Int = 1,
) {
    /** "1080p, 24 Mbps, 23.976 fps". */
    val describe: String get() = listOfNotNull(
        "${height}${if (interlaced) "i" else "p"}",
        bitDepth?.takeIf { it > 8 }?.let { "$it-bit" },
        bitRate?.let { "${(it + 500_000) / 1_000_000} Mbps" },
        frameRate?.let { f -> "${(kotlin.math.round(f * 1000) / 1000).toString().removeSuffix(".0")} fps" },
    ).joinToString(", ")
}

@kotlinx.serialization.Serializable
enum class Outcome(val label: Words, /** The same within a sentence ("plays as HDR10"). */ val lower: Words) {
    PASSED(words("outcome_passed"), words("outcome_passed_lower")),

    /** Dolby Vision Profile 8.1 that played as its HDR10 base layer, without Dolby Vision. */
    FALLBACK(words("outcome_fallback"), words("outcome_fallback_lower")),

    /** Decoded, but dropped so many frames it isn't watchable. */
    SLOW(words("outcome_slow"), words("outcome_slow_lower")),
    FAILED(words("outcome_failed"), words("outcome_failed_lower")),
}

data class ClipResult(
    val clip: TestClip,
    val outcome: Outcome,
    val decoder: String?,
    val detail: Words,
    val framesRendered: Int = 0,
    val framesDropped: Int = 0,
    /** HDR on a screen without it: whether the decoder turned it into SDR when asked ([ToneMapping]); null when not asked. */
    val toneMapped: Boolean? = null,
    /** Sound: the channels the decoder gave; null when not known. */
    val channels: Int? = null,
    /** A 5.1 walk: whether each speaker came out of its own channel ([ChannelPlacement]); null: not checked. */
    val placement: Placement? = null,
    /** Subtitles: what drew them. */
    val drawer: SubtitleDrawer? = null,
    /** Your own profile 7 file: how it was played. */
    val profile7: Profile7Playback? = null,
) {
    val ok get() = outcome == Outcome.PASSED
    val softwareDecoder get() = decoder?.let { it.startsWith("c2.android.") || it.startsWith("OMX.google.") || it.startsWith("nitrate.ffmpeg.") || it.startsWith(DeviceCapabilities.SOFTWARE_VIDEO_DECODER) } == true
}

/** One proposed settings change, explained in plain words. */
data class Suggestion(val description: Words, val apply: (PlaybackSettings) -> PlaybackSettings)

object PlaybackTest {
    val CLIPS = listOf(
        TestClip("h264_1080p.mp4", "H.264 1080p", ClipKind.VIDEO, "h264", 1080),
        TestClip("h264_1080p_10bit.mp4", "H.264 1080p 10-bit", ClipKind.VIDEO, "h264", 1080, tenBit = true),
        // As many anime encodes are: level 5.1 with 16 reference frames at 1080p.
        TestClip("h264_1080p_l51_16ref.mp4", "H.264 1080p level 5.1, 16 ref frames", ClipKind.VIDEO, "h264", 1080, level = 51),
        TestClip("h264_2160p.mp4", "H.264 4K", ClipKind.VIDEO, "h264", 2160),
        TestClip("hevc_1080p.mp4", "HEVC 1080p", ClipKind.VIDEO, "hevc", 1080),
        TestClip("hevc_1080p_hlg.mp4", "HEVC 1080p HLG", ClipKind.VIDEO, "hevc", 1080, tenBit = true, hdr = "HLG"),
        TestClip("hevc_2160p_10bit.mp4", "HEVC 4K 10-bit", ClipKind.VIDEO, "hevc", 2160, tenBit = true),
        TestClip("hevc_2160p60.mp4", "HEVC 4K 60 fps", ClipKind.VIDEO, "hevc", 2160, level = 153, fps = 60),
        TestClip("hevc_2160p_hdr10.mp4", "HEVC 4K HDR10", ClipKind.VIDEO, "hevc", 2160, tenBit = true, hdr = "HDR10"),
        TestClip("av1_2160p_hdr10.mp4", "AV1 4K HDR10", ClipKind.VIDEO, "av1", 2160, tenBit = true, hdr = "HDR10"),
        TestClip("vp9_2160p_hdr10.webm", "VP9 4K HDR10", ClipKind.VIDEO, "vp9", 2160, tenBit = true, hdr = "HDR10"),
        TestClip("dv_p81_2160p.mp4", "Dolby Vision 8.1 4K", ClipKind.VIDEO, "hevc", 2160, tenBit = true, hdr = "DOVI", dolbyVisionProfile = 8),
        TestClip("dv_p5_2160p.mp4", "Dolby Vision 5 4K", ClipKind.VIDEO, "hevc", 2160, tenBit = true, hdr = "DOVI", dolbyVisionProfile = 5),
        TestClip("vp9_1080p.webm", "VP9 1080p", ClipKind.VIDEO, "vp9", 1080),
        TestClip("vp9_2160p_10bit.webm", "VP9 4K 10-bit", ClipKind.VIDEO, "vp9", 2160, tenBit = true),
        TestClip("av1_1080p.mp4", "AV1 1080p", ClipKind.VIDEO, "av1", 1080),
        TestClip("av1_2160p_10bit.mp4", "AV1 4K 10-bit", ClipKind.VIDEO, "av1", 2160, tenBit = true),
        TestClip("mpeg2_1080p.ts", "MPEG-2 1080p", ClipKind.VIDEO, "mpeg2video", 1080),
        TestClip("mpeg4_1080p.mp4", "MPEG-4 Part 2 1080p", ClipKind.VIDEO, "mpeg4", 1080),
        TestClip("h264_1080p_422.mp4", "H.264 1080p 4:2:2", ClipKind.VIDEO, "h264", 1080, profile = "high 4:2:2"),
        TestClip("aac_stereo.m4a", "AAC stereo", ClipKind.AUDIO, "aac"),
        TestClip("aac_51.m4a", "AAC 5.1", ClipKind.AUDIO, "aac", channels = 6),
        TestClip("mp3_stereo.mp3", "MP3 stereo", ClipKind.AUDIO, "mp3"),
        TestClip("ac3_51.mka", "Dolby Digital 5.1", ClipKind.AUDIO, "ac3"),
        TestClip("eac3_51.mka", "Dolby Digital Plus 5.1", ClipKind.AUDIO, "eac3"),
        TestClip("dts_51.mka", "DTS 5.1", ClipKind.AUDIO, "dts"),
        TestClip("truehd_51.mka", "Dolby TrueHD 5.1", ClipKind.AUDIO, "truehd"),
        // The same formats decoded here, as a Sound choice has them, as 5.1 walks: does the device's
        // decoder keep every channel, each in its own place?
        decodedHere("dts_51_walk.mka", "DTS 5.1", "dts"),
        decodedHere("ac3_51_walk.mka", "Dolby Digital 5.1", "ac3"),
        decodedHere("eac3_51_walk.mka", "Dolby Digital Plus 5.1", "eac3"),
        decodedHere("truehd_51_walk.mka", "Dolby TrueHD 5.1", "truehd"),
        TestClip("opus_stereo.webm", "Opus stereo", ClipKind.AUDIO, "opus"),
        // Decoded by Nitrate's FFmpeg on Android (MultichannelOpusRenderer): some devices put the centre in the front left.
        TestClip("opus_51.mka", "Opus 5.1", ClipKind.AUDIO, "opus", channels = 6),
        TestClip("vorbis_stereo.ogg", "Vorbis stereo", ClipKind.AUDIO, "vorbis"),
        TestClip("flac_stereo.flac", "FLAC stereo", ClipKind.AUDIO, "flac"),
        TestClip("alac_stereo.m4a", "ALAC stereo", ClipKind.AUDIO, "alac"),
        TestClip("mp2_stereo.mka", "MP2 stereo", ClipKind.AUDIO, "mp2"),
    ) + SubtitleKind.entries.map { kind ->
        TestClip(SUBTITLE_CLIP, "${kind.label} subtitles", ClipKind.SUBTITLE, kind.formats.first(), subtitle = kind)
    }

    /** The channels a [TestClip.decodedHere] clip has (5.1). */
    const val SURROUND_CHANNELS = 6

    private fun decodedHere(asset: String, label: String, codec: String) = TestClip(
        asset, label, ClipKind.AUDIO, codec, channels = SURROUND_CHANNELS, decodedHere = true,
        title = words("ptest_clip_decoded_here", label), inSentence = words("ptest_clip_decoded_here_lower", label),
    )

    /** The subtitle clip: a track of each [SubtitleKind] over a grey picture. */
    const val SUBTITLE_CLIP = "subtitles.mkv"

    /** What the library's HE-AAC file and profile 7 file are asked for and kept under (the Companion's format index). */
    const val HE_AAC = "aac:he-aac"
    const val PROFILE_7 = "hevc:dv7"

    /** The rest of what's tried on the library's own files when it has some: no free encoder makes them. */
    val LIBRARY_ONLY = listOf(HE_AAC, PROFILE_7)

    /** How long a library sound file plays. */
    const val LIBRARY_SOUND_MS = 15_000L

    /**
     * A stretch of the library's own HE-AAC [file] (FFmpeg's free AAC encoder makes only AAC-LC, and
     * libfdk_aac is non-free, so there's no clip): from a third of the way in, for [LIBRARY_SOUND_MS].
     */
    fun heAacSample(file: SoundFile): TestClip = TestClip(
        asset = libraryKey(HE_AAC),
        label = "HE-AAC (${file.describe})",
        title = words("ptest_clip_he_aac", file.describe),
        inSentence = words("ptest_clip_he_aac_lower", file.describe),
        kind = ClipKind.AUDIO,
        codec = "aac",
        profile = "HE-AAC",
        fromLibrary = file.itemId,
        startMs = if (file.runTimeMs > 3 * LIBRARY_SOUND_MS) (file.runTimeMs / 3 / 1000) * 1000 else 0,
    )

    /**
     * A stretch of the library's own Dolby Vision profile 7 [file] (dual layer, from UHD Blu-ray: no
     * free encoder makes one with real disc metadata), played [way] as real playback would play it
     * here ([CapabilityRules.profile7]); the result records how it really went
     * ([ClipResult.profile7]: converted to 8.1, its base layer, or failed). Never claimed without a file.
     */
    fun profile7Sample(file: HeaviestFile, way: Profile7Playback): TestClip = librarySample(file).copy(
        asset = libraryKey(PROFILE_7),
        label = "Dolby Vision 7 (${file.describe})",
        title = words("ptest_clip_profile7", file.describe),
        inSentence = words("ptest_clip_profile7_lower", file.describe),
        codec = "hevc",
        hdr = "DOVI",
        tenBit = true,
        dolbyVisionProfile = 7,
        profile7 = way,
    )

    /** What the library's own HE-AAC or profile 7 file did here, in words; null if not tried. */
    fun libraryOnly(check: DeviceCheck?, what: String): Words? {
        val r = check?.clips?.get(libraryKey(what)) ?: return null
        val played = r.outcome == Outcome.PASSED || r.outcome == Outcome.FALLBACK
        return when (what) {
            PROFILE_7 -> when {
                !played -> r.profile7?.let { words("ptest_profile7_did_not_play_way", it.label) } ?: words("ptest_your_profile_file_did")
                r.profile7 == Profile7Playback.AS_PROFILE_8 -> words("ptest_your_profile_file_played")
                r.profile7 == Profile7Playback.DOLBY_VISION -> words("ptest_your_profile_file_played_2")
                else -> words("ptest_your_profile_file_played_3")
            }
            else -> if (played) r.decoder?.let { words("ptest_he_aac_played_by", Decoders.describe(it)) } ?: words("ptest_your_he_aac_file") else words("ptest_your_he_aac_file_2")
        }
    }

    /** How long a stretch of a library file plays ([librarySample]). */
    const val LIBRARY_SAMPLE_MS = 20_000L

    /**
     * More than this share of frames dropped and a library sample is too slow: a film should play
     * without visible stutter, so this is far stricter than the bundled clips' "it decodes at all".
     */
    const val LIBRARY_MAX_DROPPED_SHARE = 0.02

    /** What a library sample's result is kept under in [DeviceCheck.clips]. */
    fun libraryKey(codec: String) = "library:$codec"

    /** What the device check measured for [codec] on the library's hardest file, in words; null if it wasn't. */
    fun measured(check: DeviceCheck?, codec: String): Words? {
        val r = check?.clips?.get(libraryKey(codec)) ?: return null
        val total = (r.shown + r.dropped).takeIf { it > 0 }
        return when (r.outcome) {
            Outcome.PASSED, Outcome.FALLBACK -> total?.let { words("ptest_hardest_smooth_frames", DecodeGroups.label(codec), r.dropped, it) } ?: words("ptest_hardest_smooth", DecodeGroups.label(codec))
            Outcome.SLOW -> total?.let { words("ptest_hardest_demanding_frames", DecodeGroups.label(codec), r.dropped, it) } ?: words("ptest_hardest_demanding", DecodeGroups.label(codec))
            Outcome.FAILED -> words("ptest_hardest_failed", DecodeGroups.label(codec))
        }
    }

    /** Video formats this device decodes only in software (no hardware decoder of its own). */
    fun softwareOnly(caps: DeviceCapabilities): List<String> = caps.video.values.filter { !it.hardware }.map { it.codec }.distinct().sorted()

    /**
     * Formats whose hardest library file is worth asking for: the software-only ones, every hardware
     * one (kept only when near its limits, [worthSampling]), and the kinds of a hardware codec that
     * Nitrate's software decoder takes here ([DecodeGroups]).
     */
    fun sampleCodecs(caps: DeviceCapabilities, settings: PlaybackSettings = PlaybackSettings()): List<String> =
        caps.video.keys.sorted() + DecodeGroups.here(caps, settings)

    /** What the library holds worth timing here, by key, with how many files of each ([PlaybackSettings.libraryFormats]). */
    fun libraryFormats(caps: DeviceCapabilities, files: List<HeaviestFile>): Map<String, Int> =
        files.filter { worthSampling(caps, it) }.associate { it.codec to it.files }

    /**
     * Whether the library's hardest [file] of its format is worth a 20-second play here: always for
     * a format decoded only in software; for a hardware one, only when the file comes near what the
     * decoder is rated for (90 % of the frame rate it sustains at that size, or above 1080p at
     * 60 Mbps and more), so a test isn't spent on files it plays with room to spare.
     */
    fun worthSampling(caps: DeviceCapabilities, file: HeaviestFile): Boolean {
        // Decoded in software here, like a software-only codec (asked for only where that's so).
        if (DecodeGroups.isGroup(file.codec)) return file.height <= CapabilityRules.SOFTWARE_MAX_HEIGHT && !file.interlaced
        val c = caps.video[file.codec] ?: return false
        if (!c.hardware) return true
        if (file.height > c.maxHeight) return false
        val rated = if (file.height > 1080) c.fps4k else c.fps1080
        val fps = file.frameRate ?: return false
        return (rated != null && fps >= rated * 0.9) || (file.height > 1080 && (file.bitRate ?: 0) >= 60_000_000)
    }

    /**
     * A stretch of [file], the hardest of its format in the library: [LIBRARY_SAMPLE_MS] from a third
     * of the way in (past any quiet opening), timed by dropped frames like a real watch.
     */
    fun librarySample(file: HeaviestFile): TestClip = TestClip(
        asset = libraryKey(file.codec),
        label = "${DecodeGroups.label(file.codec)} (${file.describe})",
        title = words("ptest_clip_hardest", DecodeGroups.label(file.codec), file.describe),
        inSentence = words("ptest_clip_hardest_lower", DecodeGroups.label(file.codec), file.describe),
        kind = ClipKind.VIDEO,
        // A group's files are their codec's ("h264:422" plays as H.264), its profile said for whether it's claimed.
        codec = DecodeGroups.codecOf(file.codec),
        profile = "high 4:2:2".takeIf { file.codec == DecodeGroups.H264_422 },
        height = file.height,
        tenBit = (file.bitDepth ?: 8) > 8,
        fromLibrary = file.itemId,
        startMs = if (file.runTimeMs > 3 * LIBRARY_SAMPLE_MS) (file.runTimeMs / 3 / 1000) * 1000 else 0,
    )

    /** The heavy FEL clip's id on the Companion (disc-like bitrate and frame sizes, too big for the app). */
    const val HEAVY_FEL_CLIP = "dolby_vision_7_fel_heavy"

    /**
     * Dual-layer Dolby Vision (profile 7), each kind played the ways real files can be: converted to
     * 8.1 and as its HDR10 base layer, and as Dolby Vision 7 itself on a device that reports a
     * profile 7 decoder ([native]). Their results decide how profile 7 plays here
     * ([Profile7Choice]). [heavy]: with the Companion's disc-like FEL clip too.
     */
    fun profile7Clips(heavy: Boolean, native: Boolean = false): List<TestClip> = buildList {
        val ways = listOfNotNull(
            (Profile7Playback.DOLBY_VISION to words("ptest_p7_way_native")).takeIf { native },
            Profile7Playback.AS_PROFILE_8 to words("ptest_p7_way_converted"),
            Profile7Playback.BASE_LAYER to words("ptest_p7_way_base"),
        )
        fun both(asset: String, name: String, layers: DolbyVisionLayers, server: String? = null, shown: Words = Words.plain(name)) = ways.forEach { (way, word) ->
            add(TestClip(asset, "$name (${way.name})", ClipKind.VIDEO, "hevc", 2160, tenBit = true, hdr = "DOVI", dolbyVisionProfile = 7, profile7 = way, layers = layers, fromServer = server, title = words("ptest_clip_p7_way", shown, word)))
        }
        both("dv_p7_mel_2160p.mkv", "Dolby Vision 7 MEL 4K", DolbyVisionLayers.MEL)
        both("dv_p7_fel_2160p.mkv", "Dolby Vision 7 FEL 4K", DolbyVisionLayers.FEL)
        if (heavy) both("$HEAVY_FEL_CLIP.mkv", "Dolby Vision 7 FEL 4K heavy", DolbyVisionLayers.FEL, HEAVY_FEL_CLIP, words("ptest_clip_disc_like", "Dolby Vision 7 FEL 4K"))
    }

    /**
     * Turns test results into settings changes, attributing each failure to the narrowest cause:
     * a resolution limit, a bit-depth limit, an HDR format, or the codec as a whole. Only proposes
     * changes that differ from [current].
     */
    fun suggestions(all: List<ClipResult>, caps: DeviceCapabilities, current: PlaybackSettings): List<Suggestion> {
        // Profile 7 clips aren't for settings: their results choose how profile 7 plays by themselves (Profile7Choice).
        // Level and frame-rate clips aren't about size or bit depth: What this device plays weighs them against the decoder's rating.
        val results = all.filter { it.clip.profile7 == null && it.clip.fromLibrary == null && it.clip.level == null && it.clip.fps == 24 && it.clip.kind != ClipKind.SUBTITLE }
        val out = mutableListOf<Suggestion>()

        // A subtitle kind that wasn't drawn: the server burns it into the picture here.
        for (r in all.filter { it.clip.kind == ClipKind.SUBTITLE && !it.ok }) {
            val kind = r.clip.subtitle ?: continue
            if (kind.id in current.burnInSubtitles) continue
            out += Suggestion(words("ptest_have_server_burn_subtitles", kind.label)) {
                it.copy(burnInSubtitles = it.burnInSubtitles + kind.id)
            }
        }

        // The library's hardest file of a software-only format, too much for this device: the server converts that format here.
        // (Its HE-AAC and profile 7 files only say what happened: no setting is narrower than the whole format.)
        for (r in all.filter { it.clip.fromLibrary != null && it.clip.asset.removePrefix("library:") !in LIBRARY_ONLY && !it.ok }) {
            // A kind of a codec decoded in software here (10-bit or 4:2:2 H.264): the server converts that kind only.
            val group = r.clip.asset.removePrefix("library:").takeIf(DecodeGroups::isGroup)
            if (group != null) {
                val change = DecodeGroups.convert(group) ?: continue
                if (DecodeGroups.converted(group, current)) continue
                out += Suggestion(words("ptest_have_server_convert_here", DecodeGroups.label(group), r.clip.lower, r.outcome.lower)) { change.apply(it) }
                continue
            }
            val codec = r.clip.codec
            if (current.overrides[codec] == Override.NEVER) continue
            // A hardware format whose hardest file (4K, near the decoder's limits) was too much: only above 1080p, not the whole format.
            val hw = caps.video[codec]?.hardware == true
            if (hw && r.clip.height > 1080) {
                if ((current.codecMaxHeight[codec] ?: Int.MAX_VALUE) <= 1080) continue
                out += Suggestion(words("ptest_have_server_convert_above", codecLabel(codec), r.clip.lower, r.outcome.lower)) {
                    it.copy(codecMaxHeight = it.codecMaxHeight + (codec to 1080))
                }
                continue
            }
            out += Suggestion(words("ptest_have_server_convert_here", codecLabel(codec), r.clip.lower, r.outcome.lower)) {
                it.copy(overrides = it.overrides + (codec to Override.NEVER))
            }
        }

        for ((codec, codecResults) in results.filter { it.clip.kind == ClipKind.VIDEO }.groupBy { it.clip.codec }) {
            val sdr = codecResults.filter { it.clip.hdr == null }
            val base = sdr.minWithOrNull(compareBy({ it.clip.height }, { it.clip.tenBit })) ?: continue
            val name = base.clip.label.substringBefore(' ')

            if (!base.ok) {
                if (current.overrides[codec] != Override.NEVER) {
                    out += Suggestion(words("ptest_have_server_convert_even", name, base.clip.lower, base.outcome.lower)) {
                        it.copy(overrides = it.overrides + (codec to Override.NEVER))
                    }
                }
                continue
            }
            if (codec !in caps.video && current.overrides[codec] != Override.ALWAYS) {
                out += Suggestion(words("ptest_play_device_plays_even", name)) {
                    it.copy(overrides = it.overrides + (codec to Override.ALWAYS))
                }
            }

            // Highest passing height per bit depth tells resolution limits apart from bit-depth ones.
            // A passing HDR clip counts too: it proves the decoder handles that depth and size.
            val passedHeight = { tenBit: Boolean -> codecResults.filter { it.ok && it.clip.tenBit == tenBit }.maxOfOrNull { it.clip.height } }
            for (failed in sdr.filter { !it.ok }) {
                val lowerPass = passedHeight(failed.clip.tenBit)?.takeIf { it < failed.clip.height }
                when {
                    lowerPass != null && (current.codecMaxHeight[codec] ?: Int.MAX_VALUE) > lowerPass ->
                        out += Suggestion(words("ptest_limit_p", name, lowerPass, failed.clip.lower, failed.outcome.lower)) {
                            it.copy(codecMaxHeight = it.codecMaxHeight + (codec to lowerPass))
                        }
                    lowerPass == null && failed.clip.tenBit && passedHeight(false) != null && codec !in current.eightBitOnly ->
                        out += Suggestion(words("ptest_limit_bit", name, failed.clip.lower, failed.outcome.lower)) {
                            it.copy(eightBitOnly = it.eightBitOnly + codec)
                        }
                }
            }

            // The TV says 8-bit only, but a 10-bit clip played: let the server send 10-bit.
            val tenBitPass = sdr.firstOrNull { it.ok && it.clip.tenBit }
            if (tenBitPass != null && caps.video[codec]?.tenBit == false && caps.video[codec]?.softwareTenBit != true && codec !in current.tenBitAllowed && codec !in current.eightBitOnly) {
                out += Suggestion(words("ptest_allow_bit_played_though", name, tenBitPass.clip.lower)) {
                    it.copy(tenBitAllowed = it.tenBitAllowed + codec)
                }
            }

            // Software-only decoders stop at 1080p, unless a bigger clip played smoothly.
            val bigPass = sdr.filter { it.ok && it.clip.height > CapabilityRules.SOFTWARE_MAX_HEIGHT }.maxByOrNull { it.clip.height }
            if (bigPass != null && caps.video[codec]?.hardware == false && current.overrides[codec] == null) {
                out += Suggestion(words("ptest_allow_above_p_played", name, bigPass.clip.lower)) {
                    it.copy(overrides = it.overrides + (codec to Override.ALWAYS))
                }
            }

            // Dolby Vision: the TV claims it, but a clip fails or plays without Dolby Vision.
            val dvId = PlaybackSettings.hdrId("DOVI")
            val dvProblem = codecResults.firstOrNull { it.clip.hdr == "DOVI" && it.clip.claimed(caps) && !it.ok }
            if (dvProblem != null && current.overrides[dvId] != Override.NEVER) {
                out += Suggestion(words("ptest_have_server_convert_dolby", dvProblem.clip.lower, dvProblem.outcome.lower)) {
                    it.copy(overrides = it.overrides + (dvId to Override.NEVER))
                }
            }

            // HDR clips that fail while an SDR clip of the same depth passes point at the HDR format, unless
            // another codec showed that HDR here (AV1 HDR10 failing while HEVC HDR10 plays is about AV1:
            // converting HDR10 for everything would cost the formats that show it; What this device plays says so).
            for (failed in codecResults.filter { it.clip.hdr != null && it.clip.hdr != "DOVI" && !it.ok }) {
                val elsewhere = results.any { it.ok && it.clip.hdr == failed.clip.hdr && it.clip.codec != codec }
                if (elsewhere) continue
                val sdrTwin = sdr.any { it.ok && it.clip.tenBit == failed.clip.tenBit && it.clip.height >= failed.clip.height }
                val id = PlaybackSettings.hdrId(failed.clip.hdr!!)
                if (sdrTwin && current.overrides[id] != Override.NEVER) {
                    out += Suggestion(words("ptest_have_server_convert_server", failed.clip.hdr, failed.clip.lower, failed.outcome.lower)) {
                        it.copy(overrides = it.overrides + (id to Override.NEVER))
                    }
                }
            }
        }

        for (result in results.filter { it.clip.kind == ClipKind.AUDIO }) {
            val codec = result.clip.codec
            val misplaced = result.placement?.takeIf { !it.placed }
            // 5.1 decoded here that the device's decoder folded down or misplaced: Nitrate's decoder keeps every channel in its place.
            if (result.clip.decodedHere) {
                val gave = result.channels
                val offer = result.ok && codec !in current.nitrateDecoder && codec in caps.nitrateDecodes
                val why = when {
                    !offer -> null
                    gave != null && gave < SURROUND_CHANNELS -> words("ptest_nitrate_decoder_all_channels", codecLabel(codec), gave)
                    misplaced != null -> words("ptest_nitrate_decoder_misplaced", codecLabel(codec), ChannelPlacement.words(misplaced, null, inSentence = true))
                    else -> null
                }
                why?.let { out += Suggestion(it) { s -> s.copy(nitrateDecoder = s.nitrateDecoder + codec, overrides = s.overrides - codec) } }
                continue
            }
            val claimed = result.clip.claimed(caps)
            // A 5.1 walk: wrong speakers are the decoder's doing; the server converting the format puts them right.
            if (misplaced != null && current.overrides[codec] != Override.NEVER) {
                out += Suggestion(words("ptest_have_server_convert", codecLabel(codec), result.clip.lower, ChannelPlacement.words(misplaced, null, inSentence = true))) {
                    it.copy(overrides = it.overrides + (codec to Override.NEVER))
                }
                continue
            }
            // 5.1 failing while the format's stereo clip plays isn't the whole format (the player's fixer converts that one file's sound).
            if (result.clip.channels > 2 && results.any { it.ok && it.clip.kind == ClipKind.AUDIO && it.clip.codec == codec && it.clip.channels <= 2 }) continue
            when {
                !result.ok && claimed && current.overrides[codec] != Override.NEVER ->
                    out += Suggestion(words("ptest_have_server_convert_tv", result.clip.lower)) {
                        it.copy(overrides = it.overrides + (codec to Override.NEVER))
                    }
                result.ok && !claimed && current.overrides[codec] != Override.ALWAYS ->
                    out += Suggestion(words("ptest_play_device_plays_even", result.clip.lower)) {
                        it.copy(overrides = it.overrides + (codec to Override.ALWAYS))
                    }
            }
        }
        return out
    }
}
