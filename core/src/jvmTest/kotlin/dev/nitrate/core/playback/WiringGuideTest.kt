package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WiringGuideTest {
    @Test fun makersFromWhatsKnown() {
        assertEquals(WiringGuide.ReceiverMaker.DENON, WiringGuide.receiverMaker("AVR-S540BT"))
        assertEquals(WiringGuide.ReceiverMaker.DENON, WiringGuide.receiverMaker(null, "DENON-AVR"))
        assertEquals(WiringGuide.ReceiverMaker.YAMAHA, WiringGuide.receiverMaker("RX-V6A"))
        assertNull(WiringGuide.receiverMaker("Living room soundbar"))
        assertEquals(WiringGuide.TvMaker.LG, WiringGuide.tvMaker("OLED C3"))
        assertEquals(WiringGuide.TvMaker.LG, WiringGuide.tvMaker("LG TV SSCR2"))
        assertEquals(WiringGuide.TvMaker.HISENSE, WiringGuide.tvMaker("TOSHIBA-TV"))
        assertNull(WiringGuide.tvMaker(""))
    }

    @Test fun throughTheReceiverNamesTheReceiversSetting() {
        val steps = WiringGuide.steps(Wiring.RECEIVER_THEN_TV, WiringGuide.ReceiverMaker.DENON, null)
        assertEquals("The receiver passes 4K HDR", steps.first().title)
        assertTrue("Setup → Video → 4K Signal Format → Enhanced" in steps.first().detail, steps.first().detail)
        assertTrue("AVR-S540BT" in steps.first().detail, "entry models have no such setting")
        assertTrue(steps.any { it.title == "A cable for 4K HDR" })
        assertTrue(steps.last().detail.startsWith("What the TV tells the box: Keep this reading"))
    }

    @Test fun soundBackOverTheTvSaysWhatArcCarries() {
        val arc = WiringGuide.steps(Wiring.TV_THEN_RECEIVER, earc = false)
        assertTrue(arc.any { it.title == "Plain ARC" && "Dolby Digital or DTS" in it.detail })
        val earc = WiringGuide.steps(Wiring.TV_THEN_RECEIVER, earc = true)
        assertTrue(earc.any { it.title == "eARC at both ends" })
        assertTrue(earc.none { it.title == "Plain ARC" })
    }

    @Test fun saysLiveWhatReachesTheTv() {
        assertEquals(false, WiringGuide.now(emptySet()).first)
        assertEquals(true to "Right now: the TV takes HDR10, HLG · HDR reaches it", WiringGuide.now(setOf("HLG", "HDR10")))
        assertNull(WiringGuide.now(null).first)
    }
}
