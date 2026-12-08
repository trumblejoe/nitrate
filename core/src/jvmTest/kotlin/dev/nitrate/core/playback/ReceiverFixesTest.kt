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
    fun modelsChosenOrTyped() {
        assertEquals("AVRS540BT", ReceiverModels.key(" avr-s540bt "))
        val brands = listOf(ModelBrand("Sony", listOf("STR-DH590")), ModelBrand("Denon", listOf("AVR-S540BT", "AVR-X3800H"), matches = true))
        // The brand the HDMI name names first; a search by letters and digits only.
        assertEquals("AVR-S540BT", ReceiverModels.choices(brands, "").first().model)
        assertEquals(listOf("AVR-S540BT"), ReceiverModels.choices(brands, "s540").map { it.model })
        assertEquals(listOf("STR-DH590"), ReceiverModels.choices(brands, "sony").map { it.model })
        assertTrue(ReceiverModels.listed(ReceiverModels.choices(brands, "avr s540bt"), "avr s540bt"))
        // Kept per output, tidied; blank removes it.
        val s = ReceiverModels.withModel(PlaybackSettings(), "HDMI:DENON-AVR", "  AVR   S540BT ")
        assertEquals(mapOf("HDMI:DENON-AVR" to "AVR S540BT"), s.receiverModels)
        assertTrue(ReceiverModels.withModel(s, "HDMI:DENON-AVR", " ").receiverModels.isEmpty())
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
