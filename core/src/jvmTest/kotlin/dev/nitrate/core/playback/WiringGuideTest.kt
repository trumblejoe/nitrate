package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WiringGuideTest {
    @Test fun brandsNameTheirMenus() {
        assertEquals(WiringGuide.ReceiverMaker.DENON, WiringGuide.receiverMaker("Marantz"))
        assertEquals(WiringGuide.ReceiverMaker.ONKYO, WiringGuide.receiverMaker("Pioneer"))
        assertNull(WiringGuide.receiverMaker(Equipment.OTHER))
        assertEquals(WiringGuide.TvMaker.FIRE_TV_EDITION, WiringGuide.tvMaker("Toshiba"))
        assertNull(WiringGuide.tvMaker("Philips"))
        assertNull(WiringGuide.tvMaker(null))
        assertTrue("HDMI Input Mode → Mode 2 (2.0)" in WiringGuide.steps(Wiring.RECEIVER_THEN_TV, tv = WiringGuide.TvMaker.FIRE_TV_EDITION)[1].detail.english())
        // Every brand the guide has menus for can be chosen.
        assertEquals(WiringGuide.ReceiverMaker.entries.toSet(), Equipment.RECEIVERS.mapNotNull(WiringGuide::receiverMaker).toSet())
        assertEquals(WiringGuide.TvMaker.entries.toSet(), Equipment.TVS.mapNotNull(WiringGuide::tvMaker).toSet())
    }

    @Test fun asksAboutHdrThatMayBeSwitchedOff() {
        assertNull(WiringGuide.missing(null), "a box that can't tell asks nothing")
        assertNull(WiringGuide.missing(setOf("HDR10", "DOVI")))
        assertEquals(WiringGuide.Missing.HDR, WiringGuide.missing(emptySet()))
        assertEquals(WiringGuide.Missing.DOLBY_VISION, WiringGuide.missing(setOf("HDR10", "HLG")))
        Wiring.entries.forEach { w ->
            assertTrue(WiringGuide.steps(w).none { "support" in it.title.english() })
            val asked = WiringGuide.steps(w, missing = WiringGuide.Missing.DOLBY_VISION).single { it.title.english() == "Does your TV support Dolby Vision?" }
            assertEquals(w == Wiring.RECEIVER_THEN_TV, "the receiver supports it too" in asked.detail.english())
        }
    }

    @Test fun throughTheReceiverNamesTheReceiversSetting() {
        val steps = WiringGuide.steps(Wiring.RECEIVER_THEN_TV, WiringGuide.ReceiverMaker.DENON, null)
        assertEquals("The receiver passes 4K HDR", steps.first().title.english())
        assertTrue("Setup → Video → 4K Signal Format → Enhanced" in steps.first().detail.english(), steps.first().detail.english())
        assertTrue("AVR-S540BT" in steps.first().detail.english(), "entry models have no such setting")
        assertTrue(steps.any { it.title.english() == "A cable for 4K HDR" })
        assertTrue(steps.last().detail.english().startsWith("What the TV tells the box: Keep this reading"))
    }

    @Test fun soundBackOverTheTvSaysWhatArcCarries() {
        val arc = WiringGuide.steps(Wiring.TV_THEN_RECEIVER, earc = false)
        assertTrue(arc.any { it.title.english() == "Plain ARC" && "Dolby Digital or DTS" in it.detail.english() })
        val earc = WiringGuide.steps(Wiring.TV_THEN_RECEIVER, earc = true)
        assertTrue(earc.any { it.title.english() == "eARC at both ends" })
        assertTrue(earc.none { it.title.english() == "Plain ARC" })
    }

    @Test fun saysLiveWhatReachesTheTv() {
        assertEquals(false, WiringGuide.now(emptySet()).first)
        assertEquals(true to "Right now: the TV takes HDR10, HLG · HDR reaches it", WiringGuide.now(setOf("HLG", "HDR10")).let { it.first to it.second.english() })
        assertNull(WiringGuide.now(null).first)
    }
}
