package dev.nitrate.core.playback

/**
 * Whether a device's sound decoder gave back fewer channels than it should have: some decoders
 * (Fire OS's on Android 11, for one) fold surround down to stereo unless asked for more, and before
 * Android 12 Media3 doesn't ask. Then the receiver never gets the LFE or the separate channels, and
 * the upmixer spreads the stereo back out, so the play is switched to Nitrate's decoder, which keeps
 * them all. Decided on each play from what the decoder reports as it starts; nothing is kept.
 */
object DecoderChannels {
    /**
     * True when [decoded] channels came out of a file with [file] channels while the way out takes
     * more ([outputTakes]: the most Android says it takes, else the speakers the user set for it;
     * null when neither is known, and then nothing is counted, as there's nowhere known for more
     * channels to go). Surround going to stereo speakers is folded down where it should be.
     */
    fun foldedDown(file: Int?, decoded: Int?, outputTakes: Int?): Boolean {
        if (file == null || decoded == null || outputTakes == null || file <= 2 || decoded <= 0) return false
        return decoded < minOf(file, outputTakes)
    }
}
