package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words

/**
 * What the desktop app's player (libmpv, LGPL build: FFmpeg's decoders, D3D11/DXVA2 or NVDEC
 * hardware decoding where the PC has it, libplacebo for HDR and Dolby Vision, libass for styled
 * subtitles) plays, so the server sends files as they are and converts nothing a PC can show.
 *
 * Every codec counts as "hardware": a PC either decodes it on the GPU or has the CPU to decode it
 * in software at full size (and mpv deinterlaces), so none is held to the phones' 1080p
 * progressive software limit. Every HDR kind is allowed whatever the screen: mpv shows HDR on an
 * HDR display and tone-maps it itself on an SDR one, better than converting on the server.
 * Dolby Vision profiles 5 and 8 are reshaped by libplacebo; profile 7 plays its HDR10 base layer.
 */
object DesktopPlayback {
    /** Codecs a receiver can take untouched over S/PDIF or HDMI when bitstreaming is on (mpv's `audio-spdif`). */
    val BITSTREAM_CODECS = listOf("ac3", "eac3", "dts", "truehd")

    /** The biggest picture trusted to mpv (8K; the GPU or CPU decides the rest). */
    const val MAX_WIDTH = 7680
    const val MAX_HEIGHT = 4320

    /**
     * The desktop's capabilities. [bitstream] holds the codecs passed through to a receiver
     * (subset of [BITSTREAM_CODECS]); empty decodes everything on the PC (the default).
     */
    fun capabilities(model: String, displayWidth: Int, displayHeight: Int, bitstream: Set<String> = emptySet()): DeviceCapabilities {
        val video = DeviceCapabilities.VIDEO_CODECS.mapValues { (codec, mime) ->
            VideoCodecCaps(
                codec = codec,
                mime = mime,
                decoderName = "mpv",
                hardware = true,
                maxWidth = MAX_WIDTH,
                maxHeight = MAX_HEIGHT,
                // MPEG-2, MPEG-4 Part 2 and VC-1 have no 10-bit; everything else does (Hi10P H.264 too).
                tenBit = codec !in EIGHT_BIT_ONLY,
            )
        }
        val audio = DeviceCapabilities.AUDIO_CODECS.keys.associateWith { codec ->
            AudioCodecCaps(codec, decoder = "mpv", passthrough = codec in bitstream && codec in BITSTREAM_CODECS)
        }
        return DeviceCapabilities(
            video = video,
            audio = audio,
            hdr = DeviceCapabilities.HDR_FORMATS.toSet(),
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            model = model,
            dolbyVisionProfiles = setOf(5, 8),
            passthroughExtras = buildSet {
                if ("dts" in bitstream) add(DeviceCapabilities.DTS_HD)
                if ("eac3" in bitstream) add(DeviceCapabilities.ATMOS_EAC3)
            },
            engine = PlayerEngine.MPV,
        )
    }

    /** mpv's `audio-spdif` value for [bitstream] (DTS as "dts-hd", which carries plain DTS too); empty = off. */
    fun spdifOption(bitstream: Set<String>): String = BITSTREAM_CODECS.filter { it in bitstream }
        .joinToString(",") { if (it == "dts") "dts-hd" else it }

    /**
     * mpv's `af` for the sound [mode] and an upmix of stereo to [upmixTo] channels (3.1, 5.1 or 7.1,
     * [Speakers.upmixTo]) on a [channels]-channel track, built from FFmpeg's own LGPL filters; ""
     * for none. In order: stereo spread over the speakers (`surround`), voices lifted (stereo:
     * `dialoguenhance` pulls the centre out and it's mixed back in, louder; 3.1, 5.1 and 7.1: the
     * centre raised against the rest; Fuller dialogue: the voice alone given body and quiet speech
     * raised, the rest untouched), then for Night, loud parts held down (`acompressor`) with a
     * limiter. Mono and unusual layouts keep their voices as they are.
     */
    fun audioFilter(mode: SoundMode, channels: Int?, upmixTo: Int?): String {
        val chain = mutableListOf<String>()
        var c = channels ?: 2
        val upmix = upmixTo?.takeIf { c == 2 }?.let(LAYOUTS::get)
        if (upmix != null) {
            chain += "surround=chl_out=$upmix"
            c = upmixTo
        }
        if (mode == SoundMode.FULLER_DIALOGUE) {
            // mpv can't run Nitrate's own Fuller dialogue (core FullerDialogue), so FFmpeg's filters
            // come close on the voice alone: a fixed body lift and dynaudnorm raising quiet speech.
            val voice = "equalizer=f=$BODY_HZ:t=q:w=0.8:g=$BODY_DB:c=FC,dynaudnorm=f=400:g=15:p=0.9:m=$FULLER_MAX_GAIN:t=0.003:h=FC"
            when {
                c == 2 -> {
                    chain += "dialoguenhance=original=1:enhance=1:voice=2"
                    chain += voice
                    chain += "pan=stereo|c0=c0+0.5*c2|c1=c1+0.5*c2"
                }
                LAYOUTS[c] != null -> {
                    chain += voice
                    chain += "alimiter=limit=0.97"
                }
            }
        } else if (mode != SoundMode.NORMAL) {
            val layout = LAYOUTS[c]
            when {
                c == 2 -> {
                    chain += "dialoguenhance=original=1:enhance=1:voice=2"
                    chain += "pan=stereo|c0=c0+0.6*c2|c1=c1+0.6*c2"
                }
                layout != null -> chain += "pan=$layout|" + (0 until c).joinToString("|") { i ->
                    when (i) {
                        CENTRE -> "c$i=1.8*c$i"
                        LFE -> "c$i=c$i"
                        else -> "c$i=0.8*c$i"
                    }
                }
            }
        }
        if (mode == SoundMode.NIGHT) {
            chain += "acompressor=threshold=0.125:ratio=4:attack=20:release=300:makeup=2"
            chain += "alimiter=limit=0.95"
        }
        return if (chain.isEmpty()) "" else "lavfi=[" + chain.joinToString(",") + "]"
    }

    /**
     * mpv's `af` entry that measures each channel without changing the sound, for Info's channel
     * levels: blocks of 50 ms at 48 kHz, each block's level and peak left in the filter's metadata
     * (read as `af-metadata/` and [METERS_LABEL]). Last in the chain, after [audioFilter]'s.
     */
    const val METERS_LABEL = "nitrate-meters"
    const val METERS_FILTER = "@$METERS_LABEL:lavfi=[asetnsamples=n=2400:p=0,astats=metadata=1:reset=1:measure_perchannel=Peak_level+RMS_level:measure_overall=none]"

    /** The whole `af`: the sound's processing [filter] ("" for none), and the meters' after it while they [measure]. */
    fun filterChain(filter: String, measure: Boolean): String = listOf(filter, if (measure) METERS_FILTER else "").filter { it.isNotEmpty() }.joinToString(",")

    /** The levels in what mpv gives for the meters' [metadata] (JSON; digital silence is "-inf"); null while there are none. */
    fun meterLevels(metadata: String?): List<ChannelLevel>? {
        val rms = mutableMapOf<Int, Double>()
        val peak = mutableMapOf<Int, Double>()
        METER_VALUE.findAll(metadata ?: return null).forEach { m ->
            val db = m.groupValues[3].toDoubleOrNull()?.takeIf { it.isFinite() } ?: METER_SILENT_DB
            (if (m.groupValues[2] == "RMS") rms else peak)[m.groupValues[1].toInt()] = db
        }
        if (rms.isEmpty() || rms.keys != peak.keys) return null
        return rms.keys.sorted().map { ChannelLevel(rms.getValue(it), peak.getValue(it)) }
    }

    private val METER_VALUE = Regex("\"lavfi\\.astats\\.(\\d+)\\.(RMS|Peak)_level\"\\s*:\\s*\"([^\"]*)\"")
    private const val METER_SILENT_DB = -120.0

    /** The words for Info's sound processing line, or null when nothing's done to it. */
    fun processingWords(mode: SoundMode, channels: Int?, upmixTo: Int?): Words? = listOfNotNull(
        upmixTo?.takeIf { (channels ?: 2) == 2 }?.let(LAYOUTS::get)?.let { words("desktop_upmixed_to", it) },
        mode.label.takeIf { mode != SoundMode.NORMAL },
    ).takeIf { it.isNotEmpty() }?.joined()

    /** Channel counts FFmpeg names, as decoders order them (FL FR FC LFE, then the rest). */
    private val LAYOUTS = mapOf(4 to "3.1", 6 to "5.1", 8 to "7.1")
    private const val CENTRE = 2
    private const val BODY_HZ = 160
    private const val BODY_DB = 3
    private const val FULLER_MAX_GAIN = 2.5
    private const val LFE = 3

    private val EIGHT_BIT_ONLY = setOf("mpeg2video", "mpeg4", "vc1")
}
