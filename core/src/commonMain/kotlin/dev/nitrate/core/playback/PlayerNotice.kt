package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/** What the Android player tells the person for a moment over the picture, in words from the shared strings file. */
object PlayerNotice {
    /** An external subtitle file gone from the server since the last library scan. */
    fun subtitleMissing(): Words = words("notice_subtitle_missing")

    /** The server is still copying picture subtitles out of the file (the first time, it reads the whole file). */
    fun subtitlesOnTheirWay(): Words = words("notice_subtitles_on_their_way")

    fun subtitlesDidNotCome(): Words = words("notice_subtitles_did_not_come")

    /** [device] could not decode a part ([codec], [error]): Nitrate's decoder takes it this time. */
    fun nitrateDecodes(device: String, picture: Boolean, codec: String, error: String): Words =
        if (picture) words("notice_nitrate_decodes_picture", device, codec, error) else words("notice_nitrate_decodes_audio", device, codec, error)

    /** [device] could not decode a part ([codec], [error]): the server converts just that part this time. */
    fun serverConvertsPart(device: String, audio: Boolean, codec: String, error: String): Words =
        if (audio) words("notice_server_converts_audio", device, codec, error) else words("notice_server_converts_picture", device, codec, error)

    /** [device] could not play the file as it is: the server converts it this time. */
    fun serverConvertsFile(device: String, error: String): Words = words("notice_server_converts_file", device, error)

    /** [device] could not decode the server's conversion ([codec], [error]): Nitrate's decoder takes it this time. */
    fun nitrateDecodesConversion(device: String, codec: String, error: String): Words = words("notice_nitrate_decodes_conversion", device, codec, error)

    /** [device] could not decode the server's conversion ([error]): converted again as plain 8-bit H.264 this time. */
    fun simplerConversion(device: String, error: String): Words = words("notice_simpler_conversion", device, error)

    fun secondSubtitleFailed(error: String): Words = words("notice_second_subtitle_failed", error)

    fun loweredQuality(bps: Int): Words = words("notice_lowered_quality", formatBitrate(bps))

    fun speedTogether(): Words = words("notice_speed_together")

    fun subtitleFirst(): Words = words("notice_subtitle_first")

    fun timingFormats(): Words = words("notice_timing_formats")

    fun retimeFailed(error: String): Words = words("notice_retime_failed", error)
}
