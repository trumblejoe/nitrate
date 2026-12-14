package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DecoderChannelsTest {
    @Test
    fun surroundFoldedToStereoForAReceiverIsCaught() {
        assertTrue(DecoderChannels.foldedDown(file = 6, decoded = 2, outputTakes = 8))
        assertTrue(DecoderChannels.foldedDown(file = 8, decoded = 6, outputTakes = 8))
    }

    @Test
    fun everyChannelKeptIsFine() {
        assertFalse(DecoderChannels.foldedDown(file = 6, decoded = 6, outputTakes = 8))
        assertFalse(DecoderChannels.foldedDown(file = 2, decoded = 2, outputTakes = 8))
    }

    @Test
    fun stereoSpeakersWantItFolded() {
        assertFalse(DecoderChannels.foldedDown(file = 6, decoded = 2, outputTakes = 2))
        // 7.1 to a 5.1 receiver, given as 5.1: what it takes.
        assertFalse(DecoderChannels.foldedDown(file = 8, decoded = 6, outputTakes = 6))
    }

    @Test
    fun nothingKnownIsNotAFoldDown() {
        assertFalse(DecoderChannels.foldedDown(file = null, decoded = 2, outputTakes = 8))
        assertFalse(DecoderChannels.foldedDown(file = 6, decoded = null, outputTakes = 8))
        // Nowhere known for more channels to go: left as the decoder gave it.
        assertFalse(DecoderChannels.foldedDown(file = 6, decoded = 2, outputTakes = null))
    }
}
