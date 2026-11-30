package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiverFixesTest {
    @Test
    fun othersChoicesOfferedOnlyWhereThisDeviceDiffers() {
        val others = listOf(SoundChoices(listOf("dts")), SoundChoices(listOf("dts", "truehd")), SoundChoices(dtsCoreOnly = true))
        val offers = ReceiverFixes.offers(PlaybackSettings(decodeHere = setOf("truehd")), "DENON-AVR ", others)
        assertEquals(listOf("2 other devices on DENON-AVR decode DTS here", "Another device on DENON-AVR sends DTS-HD as its DTS core"), offers.map { it.headline })
        val taken = ReceiverFixes.take(PlaybackSettings(), offers.first())
        assertEquals(DtsOutput.DECODE, taken.dtsOutput)
        assertTrue(ReceiverFixes.offers(taken, "DENON-AVR", others).none { it.decode == "dts" || it.decode == null })
    }

    @Test
    fun noReceiverNameNoOffers() {
        assertTrue(ReceiverFixes.offers(PlaybackSettings(), " ", listOf(SoundChoices(listOf("dts")))).isEmpty())
    }
}
