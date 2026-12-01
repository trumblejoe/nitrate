package dev.nitrate.core.playback

import dev.nitrate.core.setup.HdmiStamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DevicePlaysTest {
    private fun row(rows: List<DevicePlays.Row>, id: String) = rows.first { it.id == id }
    private fun seen(vararg answers: Pair<String, Answer>) = DeviceCheck(1, "Test TV", seen = answers.associate { (f, a) -> f to SeenClip(a, f, f, 1) })

    @Test fun agreeingSourcesHaveNoMarks() {
        val rows = DevicePlays.rows(caps(), PlaybackSettings())
        assertEquals(0, DevicePlays.disagreements(rows))
        val hevc = row(rows, "hevc")
        assertEquals("2160p, 10-bit, hardware", hevc.android)
        assertEquals("Automatic", hevc.choiceLabel)
        assertEquals("direct play", hevc.result)
        assertEquals("shown as HDR10", row(rows, PlaybackSettings.hdrId("HDR10")).result)
        // Groups in order: picture, HDR, sound.
        assertEquals(DevicePlays.Group.entries, rows.map { it.group }.distinct())
    }

    @Test fun theTvShowingHdrAndroidDoesntReportOffersThisDevice() {
        val s = PlaybackSettings(deviceCheck = seen("HDR10" to Answer.YES))
        val r = row(DevicePlays.rows(caps(hdr = emptySet()), s), PlaybackSettings.hdrId("HDR10"))
        assertEquals("Your TV showed it, though Android doesn't report it", r.disagreement)
        assertEquals(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")), r.fix)
        assertEquals("server tone-maps", r.result)
        // Once set, it agrees and is shown as HDR10.
        val fixed = row(DevicePlays.rows(caps(hdr = emptySet()), r.fix!!.apply(s)), r.id)
        assertNull(fixed.disagreement)
        assertEquals("shown as HDR10", fixed.result)
    }

    @Test fun theHdmiReportCountsWhenTheTvCheckHasntRun() {
        val s = PlaybackSettings(hdmi = HdmiStamp("edid|x", "LG", hdr = setOf("HDR10", "HLG"), formats = setOf("ac3", "eac3", "truehd")))
        val rows = DevicePlays.rows(caps(hdr = emptySet()), s)
        val hdr10 = row(rows, PlaybackSettings.hdrId("HDR10"))
        assertEquals("listed", hdr10.hdmi)
        assertEquals("The HDMI report lists it, though Android doesn't", hdr10.disagreement)
        // Sound: listed but not passed through here is a setting on the device, not in Nitrate.
        val truehd = row(rows, "truehd")
        assertEquals("listed", truehd.hdmi)
        assertTrue(truehd.disagreement!!.startsWith("The HDMI report lists it, but Android doesn't pass it through"))
        assertNull(truehd.fix)
    }

    @Test fun theTvCheckWinsOverTheHdmiReport() {
        val s = PlaybackSettings(hdmi = HdmiStamp("edid|x", "LG", hdr = setOf("HDR10")), deviceCheck = seen("HDR10" to Answer.NO))
        assertNull(row(DevicePlays.rows(caps(hdr = emptySet()), s), PlaybackSettings.hdrId("HDR10")).disagreement)
        // Android reports HDR10 but the TV didn't show it: Server converts offered.
        val r = row(DevicePlays.rows(caps(), s), PlaybackSettings.hdrId("HDR10"))
        assertEquals("Android reports it, but your TV didn't show it", r.disagreement)
        assertEquals(SettingsChange.ConvertHere(PlaybackSettings.hdrId("HDR10")), r.fix)
    }

    @Test fun thePlaybackTestAgainstWhatsReported() {
        val failed = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 1080p").key to CheckedClip(Outcome.FAILED))))
        val hevc = row(DevicePlays.rows(caps(), failed), "hevc")
        assertEquals("This device reports it, but it didn't play well in the checks", hevc.disagreement)
        assertEquals("Server converts HEVC (H.265)", hevc.fixLabel)
        val played = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 1080p").key to CheckedClip(Outcome.PASSED))))
        val unreported = row(DevicePlays.rows(caps(video = listOf(video("h264"))), played), "hevc")
        assertEquals("no", unreported.android)
        assertEquals(SettingsChange.ForceAllow("hevc"), unreported.fix)
    }

    @Test fun disagreementsGoToTheAdmin() {
        val s = PlaybackSettings(deviceCheck = seen("HDR10" to Answer.YES))
        val summary = DeviceSummary.build("TV", "Test TV", "Nitrate", 1, caps(hdr = emptySet()), s, null, emptyList())
        assertEquals(listOf(SummaryLine("HDR10", "Your TV showed it, though Android doesn't report it")), summary.formats)
        val device = HouseholdDevice("u", "U", "d", "TV", 1, summary)
        assertTrue("Formats · HDR10: Your TV showed it, though Android doesn't report it" in device.problems)
    }
}
