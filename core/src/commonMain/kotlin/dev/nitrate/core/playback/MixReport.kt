package dev.nitrate.core.playback

/**
 * How a title's dialogue sits in its mix, as the Companion measured it overnight (feature `mix`,
 * `GET /Nitrate/Mix/{itemId}`): the whole of its first audio track decoded, every 100 ms the voice
 * (the centre channel of surround, the part both sides share in stereo) and everything else,
 * loudness per ITU-R BS.1770 with its gating. Speech is wherever the title's subtitle lines are on
 * screen and the voice sounds like speech ([speechFromSubtitles]), else wherever it sounds like speech.
 *
 * Read by the details page's Mix panel (film-wide figures and an unmarked chart: nothing here names
 * a scene, so it spoils nothing) and by Fuller dialogue ([norms], [FullerDialogue]).
 */
data class MixReport(
    /** The whole title, integrated (LUFS). */
    val titleLufs: Double,
    /** The voice while someone speaks, integrated (LUFS). */
    val dialogueLufs: Double,
    /** Between the quietest and loudest tenth of the conversations (dB). */
    val spreadDb: Double,
    /** Of the time someone speaks, the share when everything else together is louder than the voice (0..1). */
    val othersLouder: Double,
    /** The voice's usual level while speaking, dB full scale (RMS), as [FullerDialogue] measures it. */
    val voiceDb: Double,
    /** The voice's usual body: its 100–250 Hz against its 500 Hz–2 kHz (dB), as [FullerDialogue] measures it. */
    val bodyDb: Double,
    /** Of conversations, the share whose body is more than [THIN_DB] under the title's usual (0..1). */
    val thinShare: Double,
    /** Speech was found from the subtitle lines (else from the sound alone). */
    val speechFromSubtitles: Boolean,
    /** The track's channels (6 for 5.1). */
    val channels: Int,
    /** Every 30 seconds, the 90 seconds around it. */
    val points: List<MixPoint>,
) {
    /** How far the dialogue sits under the title as a whole (dB). */
    val dialogueUnderDb: Double get() = titleLufs - dialogueLufs

    /** What Fuller dialogue aims for in this title. */
    val norms: MixNorms get() = MixNorms(voiceDb, bodyDb)

    companion object {
        /** A conversation this much under the title's usual body counts as thin. */
        const val THIN_DB = 3.0
    }
}

/** One stretch of a [MixReport]: null where too little was spoken to say. */
data class MixPoint(
    val atMs: Long,
    /** The voice while speaking (LUFS). */
    val dialogueLufs: Double?,
    /** Everything else while speaking (LUFS). */
    val othersLufs: Double?,
    /** The voice's body (dB, as [MixReport.bodyDb]). */
    val bodyDb: Double?,
)
