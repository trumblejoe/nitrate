package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenSheetTest {
    private val receiver = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8, claims = listOf("ac3", "eac3", "truehd", "dts", "dtshd"))

    @Test fun throughTheReceiverWithoutHdr() {
        val sheet = ScreenSheet.of(
            "Box → receiver → TV", 1,
            DisplaySeen(3840, 2160, 60f, hdr = emptySet()),
            EdidFacts(name = "DENON-AVR", maker = "DON", address = "1.1.0.0", hdr = emptyList()),
            receiver,
        )
        val by = sheet.lines.associate { it.name.english() to it.value.english() }
        assertEquals("DENON-AVR", by["Device"])
        assertEquals("Denon", by["Maker"])
        assertTrue(by.getValue("Plugged into").startsWith("a device in front of the TV"))
        assertEquals("None: HDR goes out as ordinary picture", by["HDR the box will send"])
        assertEquals("3840×2160 at 60 Hz", by["Now"])
        assertTrue("Dolby TrueHD and Atmos" in by.getValue("Untouched audio it takes"))
    }

    @Test fun comparingTwoReadingsMarksWhatChanged() {
        val through = ScreenSheet.of("Through the receiver", 1, DisplaySeen(3840, 2160, 60f), null, receiver)
        val straight = ScreenSheet.of("Straight into the TV", 2, DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10", "HLG")), null, SoundOutput(OutputKind.HDMI, "TOSHIBA-TV", 2))
        val rows = straight.compare(through)
        val hdr = rows.single { it.name.english() == "HDR the box will send" }
        assertEquals("HDR10, HLG", hdr.now.english())
        assertEquals("None: HDR goes out as ordinary picture", hdr.kept?.english())
        assertTrue(hdr.changed)
        assertTrue(rows.single { it.name.english() == "Now" }.changed.not())
        // Nothing kept: nothing marked.
        assertTrue(straight.compare(null).none { it.changed })
    }

    @Test fun withoutTheHdmiReportSaysSo() {
        val sheet = ScreenSheet.of("Now", 1, DisplaySeen(1920, 1080, 60f), null, null)
        assertTrue(sheet.lines.any { it.name.english() == "HDMI report" && "Android's view only" in it.value.english() })
    }

    @Test fun theLogCarriesBothReadingsAndWhatChanged() {
        val through = ScreenSheet.of("Box → receiver → TV", 1, DisplaySeen(3840, 2160, 60f, modes = listOf("3840×2160 at 60 Hz")), EdidFacts(name = "DENON-AVR", maker = "DON"), receiver)
        val straight = ScreenSheet.of("Box → TV", 2, DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10")), null, null)
        val log = runBlocking { straight.log(through, "0.0.0-dev.130", "AFTKRT") { it.english() } }
        assertTrue("Now: Box → TV" in log && "kept: Box → receiver → TV" in log, log)
        assertTrue("HDR the box will send: HDR10  |  kept: None: HDR goes out as ordinary picture  [CHANGED]" in log, log)
        assertTrue("== Raw kept ==" in log && "Android mode: 3840×2160 at 60 Hz" in log && "HDMI report: EdidFacts(name=DENON-AVR" in log, log)
    }

    @Test fun theBoxsOwnModelIsNotTheOtherEnd() {
        val sheet = ScreenSheet.of("Now", 1, DisplaySeen(3840, 2160, 60f), null, SoundOutput(OutputKind.HDMI, "AFTKRT", 8, claims = listOf("truehd")), boxModel = "AFTKRT")
        val by = sheet.lines.associate { it.name.english() to it.value.english() }
        assertEquals("Not named (this box shows its own model, AFTKRT)", by["Device"])
        assertEquals("HDMI · up to 8 channels", by["Audio goes to"])
    }
}
