package dev.nitrate.core.playback

import dev.nitrate.core.words.assertEquals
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
    fun pictureFactsForTheSummary() {
        assertEquals("23.976", PictureFacts.rateLabel(23.976f))
        assertEquals("24", PictureFacts.rateLabel(24f))
        assertEquals("59.94", PictureFacts.rateLabel(59.94f))
        val choices = PictureChoices.of(PlaybackSettings(overrides = mapOf("vc1" to Override.NEVER, "range:DOVI" to Override.NEVER, "dts" to Override.NEVER), eightBitOnly = setOf("hevc"), codecMaxHeight = mapOf("av1" to 1080)))
        // Sound formats aren't picture choices.
        assertEquals(listOf("range:DOVI", "vc1"), choices.serverConverts)
        assertEquals(mapOf("av1" to 1080), choices.heightLimits)
    }

    @Test
    fun noReceiverNameNoOffers() {
        assertTrue(ReceiverFixes.offers(PlaybackSettings(), " ", listOf(SoundChoices(listOf("dts")))).isEmpty())
    }
}
