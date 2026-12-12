package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/** Human names for capability ids (codecs and "range:<format>"). */
fun capabilityLabel(id: String): String = when (id) {
    "h264" -> "H.264 (AVC)"
    "hevc" -> "HEVC (H.265)"
    "av1" -> "AV1"
    "vp9" -> "VP9"
    "vp8" -> "VP8"
    "mpeg2video" -> "MPEG-2"
    "mpeg4" -> "MPEG-4 Part 2"
    "vc1" -> "VC-1"
    "aac" -> "AAC"
    "mp3" -> "MP3"
    "mp2" -> "MP2"
    "ac3" -> "Dolby Digital (AC-3)"
    "eac3" -> "Dolby Digital Plus (E-AC-3)"
    "truehd" -> "Dolby TrueHD"
    "dts" -> "DTS"
    "opus" -> "Opus"
    "vorbis" -> "Vorbis"
    "flac" -> "FLAC"
    "alac" -> "ALAC"
    "range:HDR10" -> "HDR10"
    "range:HDR10Plus" -> "HDR10+"
    "range:HLG" -> "HLG"
    "range:DOVI" -> "Dolby Vision"
    ToneMapping.ID -> "HDR to SDR"
    CapabilityRules.H264_422 -> "H.264 4:2:2 and 4:4:4"
    else -> id
}

fun formatBitrate(bps: Int): Words = when {
    bps == PlaybackSettings.AUTO_BITRATE -> words("bitrate_auto")
    bps >= PlaybackSettings.NO_LIMIT -> words("bitrate_no_limit")
    bps < 1_000_000 -> words("bitrate_kbps", bps / 1000)
    else -> words("bitrate_mbps", mbpsNumber(bps))
}

/** A rate in Mbps as a number to show: "2.5" below 10 Mbps where it isn't whole, else "12". */
fun mbpsNumber(bps: Int): String =
    if (bps % 1_000_000 != 0 && bps < 10_000_000) "${(bps / 100_000) / 10.0}" else "${bps / 1_000_000}"

/** A codec's everyday name ("HEVC", "Dolby Digital Plus"), for sentences. */
fun codecLabel(codec: String?): String = when (codec?.lowercase()) {
    null -> "Unknown"
    "hevc", "h265" -> "HEVC"
    "h264", "avc" -> "H.264"
    "av1" -> "AV1"
    "vp9" -> "VP9"
    "vp8" -> "VP8"
    "mpeg2video" -> "MPEG-2"
    "mpeg4" -> "MPEG-4"
    "vc1" -> "VC-1"
    "aac" -> "AAC"
    "mp3" -> "MP3"
    "mp2" -> "MP2"
    "ac3" -> "Dolby Digital"
    "eac3" -> "Dolby Digital Plus"
    "truehd" -> "Dolby TrueHD"
    "dts" -> "DTS"
    "flac" -> "FLAC"
    "opus" -> "Opus"
    "vorbis" -> "Vorbis"
    "alac" -> "ALAC"
    else -> if (codec.startsWith("pcm")) "PCM" else codec.uppercase()
}
