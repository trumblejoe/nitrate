package dev.nitrate.core.playback

import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.words.listed
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.model.formatOneDecimal

/** How the sound leaves the device: as plain decoded PCM, or untouched for a receiver to decode. */
enum class AudioDelivery { DECODED, BITSTREAM }

/**
 * The sound's path while playing, for the player's Info panel: what the file has, how this device
 * handles it, and what it sends to the TV or receiver. Each part is null until the player knows it.
 */
data class AudioPath(
    /** The file's audio (from the player, else the server's stream info). */
    val inCodec: String? = null,
    val inChannels: Int? = null,
    val inRateHz: Int? = null,
    val inBits: Int? = null,
    /** What goes to Android's audio output. */
    val delivery: AudioDelivery? = null,
    /** "PCM 16-bit", "PCM float", "Dolby Digital Plus"... */
    val outFormat: String? = null,
    val outChannels: Int? = null,
    val outRateHz: Int? = null,
    /** Android's own mixer rate: decoded sound is usually converted to this before it leaves. */
    val mixerRateHz: Int? = null,
    /** Where it goes ("DENON-AVR (HDMI) · speakers 5.1"). */
    val output: Words? = null,
    /** Stereo spread over the speakers here ("5.1"), or null. */
    val upmixedTo: Words? = null,
    /** Nitrate's sound processing switched on (night mode, dialogue boost). */
    val processing: List<Words> = emptyList(),
    /** For surround formats a receiver could take untouched but that were decoded here: why. */
    val decodedWhy: Words? = null,
    /**
     * This device's decoder gave only this many of the file's channels ([DecoderChannels]): the
     * sound went to Nitrate's decoder instead ([nitrateTookOver]), or stayed folded down where
     * Nitrate's decoder isn't in this app or doesn't take the format.
     */
    val deviceFoldedTo: Int? = null,
    val nitrateTookOver: Boolean = false,
) {
    /** Rows for the Info panel, after the general ones. */
    fun rows(): List<Pair<Words, Words>> = buildList {
        val file = listOfNotNull(inCodec?.uppercase(), channels(inChannels), rate(inRateHz), inBits?.let { words("audiopath_bits", it) })
        if (file.isNotEmpty()) add(words("audiopath_audio_file") to file.joinedAll())
        when (delivery) {
            AudioDelivery.BITSTREAM -> add(words("audiopath_handling") to words("audiopath_sent_untouched_tv_receiver"))
            AudioDelivery.DECODED -> add(words("audiopath_handling") to listOfNotNull(decodedBy(), upmixedTo?.let { words("audiopath_upmixed", it) }).plus(processing).joined())
            null -> Unit
        }
        val out = listOfNotNull(outFormat, channels(outChannels), rate(outRateHz))
        if (out.isNotEmpty()) add(words("audiopath_audio_out") to out.joinedAll())
        output?.let { add(words("audiopath_output") to it) }
        decodedWhy?.takeIf { delivery == AudioDelivery.DECODED }?.let { add(words("audiopath_why_decoded") to it) }
        if (delivery == AudioDelivery.DECODED && mixerRateHz != null && outRateHz != null && mixerRateHz != outRateHz) {
            add(words("audiopath_android_mixer") to words("audiopath_converted_unless_device_sends", rate(mixerRateHz)!!))
        }
        hint()?.let { add(words("audiopath_note") to it) }
    }

    /** What a receiver will make of it, when that's worth saying. */
    fun hint(): Words? {
        val sent = if (delivery == AudioDelivery.DECODED) (mixerRateHz?.takeIf { outRateHz == null } ?: outRateHz) else null
        return when {
            delivery == AudioDelivery.DECODED && outChannels == 2 && (sent ?: 0) > 48_000 ->
                words("audiopath_stereo_above_khz_many")
            delivery == AudioDelivery.DECODED && outChannels == 2 ->
                words("audiopath_stereo_pcm_receiver_can")
            else -> null
        }
    }

    /** Who decoded it, and when this device's own decoder folded it down, what it gave. */
    private fun decodedBy(): Words {
        val folded = deviceFoldedTo?.let { channels(it) } ?: return words("audiopath_decoded_device")
        val file = channels(inChannels) ?: return words("audiopath_decoded_device")
        return if (nitrateTookOver) words("audiopath_nitrate_decoder_device_folded", folded, file)
        else words("audiopath_decoded_device_folded", folded, file)
    }

    private fun channels(n: Int?) = when (n) {
        null, 0 -> null
        1 -> words("audiopath_mono")
        2 -> words("audiopath_stereo")
        6 -> Words.plain("5.1")
        8 -> Words.plain("7.1")
        else -> words("audiopath_channels", n)
    }

    private fun rate(hz: Int?) = hz?.takeIf { it > 0 }?.let { words("audiopath_khz", if (it % 1000 == 0) "${it / 1000}" else formatOneDecimal(it / 1000.0)) }

    companion object {
        /** Where the audio goes in words: the output's [name], and its [speakers] where they're set. */
        fun outputWords(name: Words, speakers: SpeakerLayout?): Words =
            speakers?.let { words("audiopath_output_speakers", name, it.label) } ?: name

        /** Formats a TV or receiver can take untouched (bitstream), by the server's codec names. */
        val BITSTREAM_CODECS = setOf("ac3", "eac3", "dts", "truehd", "mlp")

        /**
         * Why [codec] sound was decoded here instead of sent untouched: Nitrate's own processing (which
         * needs decoded sound), a playback speed other than 1×, or Android saying the output doesn't
         * take it ([outputAccepts]; null when unknown). Null for formats that are always decoded.
         */
        fun decodeReason(codec: String?, processing: List<Words>, speed: Float, outputAccepts: Boolean?, chosen: Boolean = false): Words? {
            val c = codec?.lowercase() ?: return null
            if (c !in BITSTREAM_CODECS) return null
            val name = when (c) { "ac3" -> "Dolby Digital"; "eac3" -> "Dolby Digital Plus"; "truehd", "mlp" -> "Dolby TrueHD"; else -> "DTS" }
            return when {
                // The user's own choice (Picture & Sound → Sync, or the drift fix): no trouble to explain.
                chosen -> words("audiopath_decoded_here_chosen_picture", name)
                processing.isNotEmpty() -> words("audiopath_processing_on", listed(processing), name)
                speed != 1f -> words("audiopath_playing_audio_another_speed", formatOneDecimal(speed.toDouble()))
                outputAccepts == false -> words("audiopath_android_reports_output_will", name)
                outputAccepts == true -> words("audiopath_output_accepts_untouched_but", name)
                else -> null
            }
        }
    }
}
