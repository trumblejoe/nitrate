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
    fun whatMostPeopleWithTheReceiverChose() {
        val c = CommunityReceiver("DENON-AVR", records = 5, decodedHere = mapOf("dts" to 3, "truehd" to 1), dtsCoreOnly = 1)
        val offers = ReceiverFixes.communityOffers(PlaybackSettings(), c)
        // Only what most of at least two chose: DTS decoded by 3 of 5; TrueHD (1) and core only (1) aren't offered.
        assertEquals(listOf("3 of 5 people with DENON-AVR decode DTS here"), offers.map { it.headline })
        assertTrue(ReceiverFixes.communityOffers(PlaybackSettings().withDtsOutput(DtsOutput.DECODE), c).isEmpty())
        // One record says too little.
        assertTrue(ReceiverFixes.communityOffers(PlaybackSettings(), c.copy(records = 1, decodedHere = mapOf("dts" to 1))).isEmpty())
        assertTrue(ReceiverFixes.communityOffers(PlaybackSettings(), null).isEmpty())
    }

    @Test
    fun noReceiverNameNoOffers() {
        assertTrue(ReceiverFixes.offers(PlaybackSettings(), " ", listOf(SoundChoices(listOf("dts")))).isEmpty())
    }
}
