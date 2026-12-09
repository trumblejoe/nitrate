package dev.nitrate.core.playback

import dev.nitrate.core.words.joined
/**
 * Codec levels as Jellyfin keeps them (ffprobe's numbers) and as Android's decoders report them
 * (bit flags in `MediaCodecInfo.CodecProfileLevel`), and what a level means for a decoder.
 *
 * A level caps how much picture a decoder takes in at once: size times frame rate, bitrate, and
 * for H.264 how many reference frames fit its picture buffer. Anime encodes are the usual
 * trouble: 1080p H.264 at level 5.1 with 16 reference frames plays on a decoder rated 5.1 and
 * stutters or fails on one rated 4.1, though both say "1080p H.264".
 *
 * Jellyfin's numbers: H.264 ten times the level (51 for 5.1), HEVC thirty times (153 for 5.1,
 * general_level_idc), AV1 the seq_level_idx (13 for 5.1: (major − 2) × 4 + minor).
 */
object CodecLevels {
    /** Codecs whose level is sent to the server and shown. */
    val LEVELLED = setOf("h264", "hevc", "av1")

    /** Android's H.264 level flags, in order: 1, 1b, 1.1 … 6.2. */
    private val AVC = listOf(10, 9, 11, 12, 13, 20, 21, 22, 30, 31, 32, 40, 41, 42, 50, 51, 52, 60, 61, 62)

    /** Android's HEVC level flags come in main/high tier pairs: 1, 2, 2.1, 3, 3.1, 4, 4.1, 5, 5.1, 5.2, 6, 6.1, 6.2. */
    private val HEVC = listOf(30, 60, 63, 90, 93, 120, 123, 150, 153, 156, 180, 183, 186)

    /** Jellyfin's number for an Android level flag ([flag] a single bit); null when unknown. */
    fun fromAndroid(codec: String, flag: Int): Int? {
        if (flag <= 0 || flag and (flag - 1) != 0) return null
        val bit = flag.countTrailingZeroBits()
        return when (codec) {
            "h264" -> AVC.getOrNull(bit)
            "hevc" -> HEVC.getOrNull(bit / 2)
            "av1" -> bit.takeIf { it <= 23 }
            else -> null
        }
    }

    /** The highest of [flags] (Android levels a decoder lists), as Jellyfin numbers them. */
    fun highest(codec: String, flags: Iterable<Int>): Int? = flags.mapNotNull { fromAndroid(codec, it) }.maxOrNull()

    /** A level as people write it: "5.1" (H.264 51, HEVC 153, AV1 13). */
    fun label(codec: String?, level: Int): String = when (codec?.lowercase()) {
        "h264", "avc" -> if (level == 9) "1b" else "${level / 10}.${level % 10}".removeSuffix(".0")
        "hevc", "h265" -> "${level / 30}.${(level % 30) / 3}".removeSuffix(".0")
        "av1" -> "${level / 4 + 2}.${level % 4}".removeSuffix(".0")
        else -> level.toString()
    }

    /**
     * H.264: the most reference frames a decoder of [level] holds at [width]×[height] (its picture
     * buffer, MaxDpbMbs, over the picture's macroblocks), at most 16.
     */
    fun h264MaxRefFrames(level: Int, width: Int, height: Int): Int {
        val dpb = when {
            level <= 10 -> 396
            level <= 12 -> 2_376
            level <= 21 -> 4_752
            level <= 22 -> 8_100
            level <= 30 -> 8_100
            level <= 31 -> 18_000
            level <= 32 -> 20_480
            level <= 41 -> 32_768
            level <= 42 -> 34_816
            level <= 50 -> 110_400
            level <= 52 -> 184_320
            else -> 696_320
        }
        val mbs = ((width + 15) / 16) * ((height + 15) / 16)
        return (dpb / mbs.coerceAtLeast(1)).coerceIn(1, 16)
    }

    /**
     * The level an H.264 file really needs for its reference frames at its size: the lowest whose
     * picture buffer holds them (an encode can be labelled 4.1 and still use 16 at 1080p).
     */
    fun h264LevelForRefs(refFrames: Int, width: Int, height: Int): Int =
        listOf(30, 31, 32, 41, 42, 50, 51, 60).firstOrNull { h264MaxRefFrames(it, width, height) >= refFrames } ?: 62

    /**
     * A file's level and (H.264) reference frames, for debugging: "level 4.1 · 16 ref frames (need
     * 5.1)" when its reference frames need more than its label says; null when it says neither.
     */
    fun describeStream(v: dev.nitrate.core.model.MediaStream, levelWord: Boolean = true): dev.nitrate.core.words.Words? {
        val codec = v.codec?.lowercase()
        val level = v.level?.let { if (levelWord) dev.nitrate.core.words.words("lvl_level", label(codec, it)) else dev.nitrate.core.words.Words.plain(label(codec, it)) }
        val refs = v.refFrames?.takeIf { codec == "h264" || codec == "avc" }?.let { r ->
            val needs = if (v.width != null && v.height != null) h264LevelForRefs(r, v.width, v.height) else null
            needs?.takeIf { n -> v.level == null || n > v.level }?.let { dev.nitrate.core.words.plural("lvl_ref_frames_need", r, r, label("h264", it)) }
                ?: dev.nitrate.core.words.plural("lvl_ref_frames", r, r)
        }
        return listOfNotNull(level, refs).takeIf { it.isNotEmpty() }?.joined()
    }

    /** [describeDecoder] for the screen. */
    fun decoderWords(c: VideoCodecCaps): dev.nitrate.core.words.Words? {
        val parts = listOfNotNull(
            c.maxLevel?.let { dev.nitrate.core.words.words("lvl_level", label(c.codec, it)) },
            c.fps4k?.let { dev.nitrate.core.words.words("lvl_4k_up_to", formatFps(it)) },
            c.fps1080?.let { dev.nitrate.core.words.words("lvl_1080_up_to", formatFps(it)) },
        )
        if (parts.isEmpty()) return null
        val source = c.rateSource?.takeIf { c.fps4k != null || c.fps1080 != null }?.let { if (it == "measured") dev.nitrate.core.words.words("lvl_measured") else dev.nitrate.core.words.words("lvl_declared") }
        return source?.let { dev.nitrate.core.words.words("lvl_with_source", parts.joined(), it) } ?: parts.joined()
    }

    /** A decoder's level and the rates it sustains, for reports (English): "level 5.1 · 4K up to 30 fps · 1080p up to 120 fps (declared)"; null when it says neither. */
    fun describeDecoder(c: VideoCodecCaps): String? {
        val parts = listOfNotNull(
            c.maxLevel?.let { "level ${label(c.codec, it)}" },
            c.fps4k?.let { "4K up to ${formatFps(it)} fps" },
            c.fps1080?.let { "1080p up to ${formatFps(it)} fps" },
        )
        if (parts.isEmpty()) return null
        return parts.joinToString(" · ") + (c.rateSource?.takeIf { c.fps4k != null || c.fps1080 != null }?.let { " ($it)" } ?: "")
    }
}

/** A frame rate as people write it: "24", "23.976", "59.94". */
fun formatFps(fps: Float): String {
    val r = kotlin.math.round(fps * 1000.0) / 1000.0
    return if (r % 1.0 == 0.0) r.toInt().toString() else r.toString().trimEnd('0').trimEnd('.')
}
