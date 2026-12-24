package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BaselineTest {
    private fun clip(kind: String, format: String) = CheckClip("$kind-$format", format, kind, format, "")
    private val throughReceiver = Baseline(hdr = emptySet(), untouched = setOf("ac3", "eac3", "dts", "dtshd", "truehd", "mat"), channels = 8)
    private val straightIn = Baseline(hdr = emptySet(), untouched = setOf("ac3", "eac3"), channels = 8)

    @Test fun hdrTheScreenDoesntTakeIsKnown() {
        assertEquals("The screen takes no HDR", throughReceiver.known(clip("Picture", "HDR10"))?.english())
        assertEquals("The screen does not take Dolby Vision", Baseline(setOf("HDR10", "HLG"), null, null).known(clip("Picture", "DOVI"))?.english())
        assertNull(Baseline(setOf("HDR10"), null, null).known(clip("Picture", "HDR10"))?.english())
        // Not known: every picture clip is played.
        assertNull(Baseline(null, null, null).known(clip("Picture", "HDR10"))?.english())
    }

    /** A TV that showed HDR though Android listed none (Always HDR): Android's list isn't trusted. */
    @Test fun aTvThatShowedHdrAnywayIsAlwaysAsked() {
        val seen = mapOf("x" to SeenClip(Answer.YES, "HDR10", "HDR10", 1, displayHdr = emptySet()))
        assertNull(throughReceiver.known(clip("Picture", "HLG"), seen))
    }

    /** A Fire TV listing no HDR may be sending it (Always HDR): HDR10 is asked about, by eye or by phone, and opens the rest once shown. */
    @Test fun aFireTvListingNoHdrIsStillAskedAboutHdr10() {
        val fireTv = throughReceiver.copy(fireTv = true)
        assertNull(fireTv.known(clip("Picture", "HDR10")))
        assertNull(fireTv.known(clip("Look", "peaks:HDR10")))
        assertEquals("The screen takes no HDR", fireTv.known(clip("Picture", "HLG"))?.english())
        assertEquals("The screen takes no HDR", fireTv.known(clip("Look", "peaks:HLG"))?.english())
        val shown = mapOf("hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10", 1, displayHdr = emptySet()))
        assertNull(fireTv.known(clip("Picture", "HLG"), shown))
        // One that lists some HDR is believed about the rest.
        assertEquals("The screen does not take HDR10", Baseline(setOf("HLG"), null, null, fireTv = true).known(clip("Picture", "HDR10"))?.english())
        val caps = DeviceCapabilities(emptyMap(), emptyMap(), emptySet(), 3840, 2160, "Amazon AFTKRT")
        assertEquals(true, Baseline.of(caps, null).fireTv)
        assertEquals(false, Baseline.of(caps.copy(model = "Google Chromecast"), null).fireTv)
    }

    @Test fun soundTheOutputDoesntTakeIsKnown() {
        assertNull(throughReceiver.known(clip("Sound", "truehd"))?.english())
        assertEquals("Not accepted untouched: decoded here", straightIn.known(clip("Sound", "truehd"))?.english())
        assertEquals("Not accepted untouched: decoded here", straightIn.known(clip("Sound", "dts"))?.english())
        assertNull(straightIn.known(clip("Sound", "eac3")))
        assertEquals("The audio output takes 2 channels", Baseline(null, null, 2).known(clip("Sound", "pcm"))?.english())
        // Decoding and looks are about the box: always played.
        assertNull(throughReceiver.known(clip("Decode", "av1")))
        assertNull(throughReceiver.known(clip("Look", "blacklevel")))
    }
}
