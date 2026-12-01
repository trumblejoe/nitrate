package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedDelaysTest {
    private val output = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
    private val device = AvSync.deviceKey(output.key, tunneled = false)
    private val shared = CommunityDelays("DENON-AVR", "AVR-S540BT", "OLED C3", "AFTKRT", 3, mapOf("pcm2" to -40, "dts" to -100), mapOf("2160" to -30))

    @Test
    fun anOutputNeverTimedGetsTheSharedStart() {
        val offer = ReceiverFixes.delayOffer(PlaybackSettings(), device, output.label, shared)!!
        assertEquals("Use as a start", offer.action)
        assertTrue(offer.headline.startsWith("Audio sync from 3 setups with AVR-S540BT + OLED C3"), offer.headline)
        val taken = ReceiverFixes.take(PlaybackSettings(), offer)
        assertEquals(3, taken.measuredSync.getValue(device).shared)
        // Applied like a measurement: a 4K play on the receiver decoded to stereo.
        assertEquals(-40 - 30, AvSync.delayFor(taken, device, "pcm2", "24", null, "2160"))
        // Once there's anything for this output (taken, or the phone's own), it isn't offered again.
        assertNull(ReceiverFixes.delayOffer(taken, device, output.label, shared))
        // Nothing shared, nothing offered.
        assertNull(ReceiverFixes.delayOffer(PlaybackSettings(), device, output.label, shared.copy(sound = emptyMap(), picture = emptyMap())))
    }

    @Test
    fun onlyThePhonesOwnMeasurementsAreSharedOn() {
        val measured = AvSync.saved(PlaybackSettings(), device, output.label, mapOf("pcm2" to -45), mapOf("2160" to -25))
        val summary = DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), measured, null, emptyList(), output = output)
        assertEquals(MeasuredDelays(mapOf("pcm2" to -45), mapOf("2160" to -25)), summary.delays)
        // A shared starting point never goes back into the database (it would echo itself).
        val started = SettingsChange.UseSharedDelays(device, output.label, shared.sound, shared.picture, 3).apply(PlaybackSettings())
        val again = DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), started, null, emptyList(), output = output)
        assertNull(again.delays)
        assertNotNull(again.measured.singleOrNull { it.label.endsWith("· shared start") })
    }

    @Test
    fun whatSuchSetupsReportOverHdmiWhenNobodyMeasured() {
        val reportedOnly = shared.copy(records = 0, sound = emptyMap(), picture = emptyMap(), reportedRecords = 2, reportedVideoMs = 90, reportedAudioMs = 20)
        // Nothing measured: no measured offer, but the shared report.
        assertNull(ReceiverFixes.delayOffer(PlaybackSettings(), device, output.label, reportedOnly))
        val offer = ReceiverFixes.sharedReportOffer(PlaybackSettings(), device, output.label, reportedOnly)!!
        assertEquals("AVR-S540BT + OLED C3 report picture 90 ms, sound 20 ms (2 setups): audio sync +70 ms", offer.headline)
        assertEquals(70, AvSync.delayFor(ReceiverFixes.take(PlaybackSettings(), offer), device, "pcm2"))
        // Latencies that agree say nothing; without any, nothing either.
        assertNull(ReceiverFixes.sharedReportOffer(PlaybackSettings(), device, output.label, reportedOnly.copy(reportedVideoMs = 25)))
        assertNull(ReceiverFixes.sharedReportOffer(PlaybackSettings(), device, output.label, shared))
    }

    @Test
    fun theHdmiReportGoesIntoTheSummaryWithTheOutput() {
        val report = EdidFacts("DENON-AVR", "DON", 80, 20, listOf("dts"), 8, "2.3.0.0")
        val summary = DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), PlaybackSettings(), null, emptyList(), output = output, reported = report)
        assertEquals(report, summary.output!!.reported)
    }
}
