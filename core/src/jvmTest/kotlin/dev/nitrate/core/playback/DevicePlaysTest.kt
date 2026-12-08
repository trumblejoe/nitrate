package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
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
        // Groups in order: picture, HDR, sound (subtitles only once the playback test has drawn them).
        assertEquals(listOf(DevicePlays.Group.PICTURE, DevicePlays.Group.HDR, DevicePlays.Group.SOUND), rows.map { it.group }.distinct())
    }

    @Test fun theTvShowingHdrAndroidDoesntReportOffersThisDevice() {
        val s = PlaybackSettings(deviceCheck = seen("HDR10" to Answer.YES))
        val r = row(DevicePlays.rows(caps(hdr = emptySet()), s), PlaybackSettings.hdrId("HDR10"))
        assertEquals("Your TV showed it, though Android does not report it", r.disagreement)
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
        assertEquals("The HDMI report lists it, though Android does not", hdr10.disagreement)
        // Sound: listed but not passed through here is a setting on the device, not in Nitrate.
        val truehd = row(rows, "truehd")
        assertEquals("listed", truehd.hdmi)
        assertTrue(truehd.disagreement!!.startsWith("The HDMI report lists it, but Android does not pass it through"))
        assertNull(truehd.fix)
    }

    @Test fun theTvCheckWinsOverTheHdmiReport() {
        val s = PlaybackSettings(hdmi = HdmiStamp("edid|x", "LG", hdr = setOf("HDR10")), deviceCheck = seen("HDR10" to Answer.NO))
        assertNull(row(DevicePlays.rows(caps(hdr = emptySet()), s), PlaybackSettings.hdrId("HDR10")).disagreement)
        // Android reports HDR10 but the TV did not show it: Server converts offered.
        val r = row(DevicePlays.rows(caps(), s), PlaybackSettings.hdrId("HDR10"))
        assertEquals("Android reports it, but your TV did not show it", r.disagreement)
        assertEquals(SettingsChange.ConvertHere(PlaybackSettings.hdrId("HDR10")), r.fix)
    }

    @Test fun thePlaybackTestAgainstWhatsReported() {
        val failed = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 1080p").key to CheckedClip(Outcome.FAILED))))
        val hevc = row(DevicePlays.rows(caps(), failed), "hevc")
        assertEquals("This device reports it, but it did not play well in the checks", hevc.disagreement)
        assertEquals("Server converts HEVC (H.265)", hevc.fixLabel)
        val played = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 1080p").key to CheckedClip(Outcome.PASSED))))
        val unreported = row(DevicePlays.rows(caps(video = listOf(video("h264"))), played), "hevc")
        assertEquals("no", unreported.android)
        assertEquals(SettingsChange.ForceAllow("hevc"), unreported.fix)
    }

    @Test fun disagreementsGoToTheAdmin() {
        val s = PlaybackSettings(deviceCheck = seen("HDR10" to Answer.YES))
        val summary = DeviceSummary.build("TV", "Test TV", "Nitrate", 1, caps(hdr = emptySet()), s, null, emptyList())
        kotlin.test.assertEquals(listOf("HDR10" to "Your TV showed it, though Android does not report it"), summary.formats.map { it.label.english() to it.value.english() })
        val device = HouseholdDevice("u", "U", "d", "TV", 1, summary)
        assertTrue("Formats · HDR10: Your TV showed it, though Android does not report it" in device.problems)
    }
}

class DevicePlaysCheckupTest {
    @Test fun disagreementsMarkSettingsUntilSeen() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", seen = mapOf("hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1))))
        val keys = dev.nitrate.core.setup.Checkup.formatKeys(caps(hdr = emptySet()), s)
        assertEquals(setOf("formats:range:HDR10:devplays_tv_showed_unreported"), keys)
        assertTrue(dev.nitrate.core.setup.Checkup.formatKeys(caps(), PlaybackSettings()).isEmpty())
    }
}

class DevicePlaysDoctorTest {
    @Test fun aConversionCausedByADisagreeingFormatLeadsWithItsFix() {
        val source = dev.nitrate.core.model.MediaSource("s", "mkv", 40_000_000, listOf(
            dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10"),
            dev.nitrate.core.model.MediaStream(1, dev.nitrate.core.model.StreamKind.AUDIO, codec = "eac3", channels = 6),
        ))
        val plan = dev.nitrate.core.model.PlaybackPlan("a", "/Videos/a/main.m3u8", dev.nitrate.core.model.PlayMethod.TRANSCODE, "p", source,
            isHls = true, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = listOf("VideoRangeTypeNotSupported"))
        val s = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", seen = mapOf("hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1))))
        val d = PlaybackDoctor.diagnose(plan, caps(hdr = emptySet()), s)
        val first = d.findings.first()
        assertEquals("HDR10: the checks disagree", first.title)
        assertEquals(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")), (first.fixes.single() as PlaybackFix.Change).change)
    }
}
