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
    fun theMostSpecificSharedRecordsWin() {
        val c = CommunityReceiver(
            "DENON-AVR", records = 10, decodedHere = mapOf("truehd" to 6),
            models = listOf(CommunityGroup("AVR-S540BT", 4, mapOf("dts" to 3), devices = listOf(CommunityGroup("AFTKRT", 2, mapOf("dts" to 2))))),
            devices = listOf(CommunityGroup("SHIELD", 3, mapOf("ac3" to 3))),
        )
        val own = PlaybackSettings()
        // The same model and playing device (typed differently), then the model, then the device, then the name.
        assertEquals(listOf("2 of 2 people with AVR-S540BT and AFTKRT decode DTS here"), ReceiverFixes.communityOffers(own, c, "avr s540bt", "aftkrt").map { it.headline })
        assertEquals(listOf("3 of 4 people with AVR-S540BT decode DTS here"), ReceiverFixes.communityOffers(own, c, "AVR-S540BT", "SHIELD").map { it.headline })
        assertEquals(listOf("3 of 3 people with DENON-AVR and SHIELD decode Dolby Digital here"), ReceiverFixes.communityOffers(own, c, "AVR-X3800H", "SHIELD").map { it.headline })
        assertEquals(listOf("6 of 10 people with DENON-AVR decode Dolby TrueHD here"), ReceiverFixes.communityOffers(own, c).map { it.headline })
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
    fun whatPeopleWithTheSameTvBoxConvert() {
        val box = BoxCommunity("AFTKRT", records = 4, serverConverts = mapOf("vc1" to 1), eightBitOnly = mapOf("hevc" to 3), heightLimited = mapOf("av1" to 2))
        val offers = ReceiverFixes.boxOffers(PlaybackSettings(), box)
        assertEquals(listOf("3 of 4 people with AFTKRT convert 10-bit HEVC", "2 of 4 people with AFTKRT convert AV1 above 1080p"), offers.map { it.headline })
        val taken = ReceiverFixes.take(PlaybackSettings(), offers.first())
        assertEquals(setOf("hevc"), taken.eightBitOnly)
        assertEquals(listOf("2 of 4 people with AFTKRT convert AV1 above 1080p"), ReceiverFixes.boxOffers(taken, box).map { it.headline })
        assertTrue(ReceiverFixes.boxOffers(PlaybackSettings(), box.copy(records = 1)).isEmpty())
        // The same box on the same TV first, when enough people shared it; else the box alone.
        val withTv = box.copy(tvs = listOf(BoxTv("OLED C3", records = 2, serverConverts = mapOf("range:DOVI" to 2))))
        assertEquals(listOf("2 of 2 people with AFTKRT and OLED C3 have the server convert Dolby Vision"), ReceiverFixes.boxOffers(PlaybackSettings(), withTv, "oled c3").map { it.headline })
        assertEquals("3 of 4 people with AFTKRT convert 10-bit HEVC", ReceiverFixes.boxOffers(PlaybackSettings(), withTv, "A80L").first().headline)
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
