package dev.nitrate.core.playback

import kotlin.test.Test
import dev.nitrate.core.words.english
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FormatChoicesTest {
    private val fireTv = caps(audio = mapOf("eac3" to true, "aac" to true)).let { c ->
        c.copy(
            audio = c.audio + ("eac3" to c.audio.getValue("eac3").copy(passthrough = true)) + ("dts" to AudioCodecCaps("dts", null, passthrough = true)),
            nitrateDecodes = setOf("dts", "eac3"),
        )
    }

    @Test fun `a format a receiver takes steps through all five choices`() {
        var s = PlaybackSettings()
        val seen = (1..5).map { s = FormatChoices.nextAudio(s, "eac3", available = true); FormatChoices.audioChoice(s, "eac3") }
        assertEquals(listOf(AudioChoice.NITRATE, AudioChoice.PCM, AudioChoice.PCM_NITRATE, AudioChoice.SERVER, AudioChoice.AUTOMATIC), seen)
        assertTrue(FormatChoices.isAutomatic(s, "eac3"))
    }

    @Test fun `a format always decoded here has no PCM choices, and no Nitrate's decoder where it isn't built in`() {
        assertEquals(listOf(AudioChoice.AUTOMATIC, AudioChoice.NITRATE, AudioChoice.SERVER), FormatChoices.audioChoices("opus", available = true))
        assertEquals(listOf(AudioChoice.AUTOMATIC, AudioChoice.PCM, AudioChoice.SERVER), FormatChoices.audioChoices("eac3", available = false))
    }

    @Test fun `the choices are kept where playback reads them`() {
        val s = FormatChoices.withAudio(PlaybackSettings(), "dts", AudioChoice.PCM_NITRATE)
        assertTrue("dts" in s.decodeHere && "dts" in s.nitrateDecoder)
        val server = FormatChoices.withAudio(s, "dts", AudioChoice.SERVER)
        assertEquals(Override.NEVER, server.overrides["dts"])
        assertTrue("dts" !in server.decodeHere && "dts" !in server.nitrateDecoder)
    }

    @Test fun `who set a choice is kept, and let go of once it's Automatic again`() {
        val before = PlaybackSettings()
        val after = FormatChoices.stamp(before, before.copy(nitrateDecoder = setOf("eac3")), SetBySource.PLAYBACK_TEST, 1_000L)
        assertEquals(SetBy(SetBySource.PLAYBACK_TEST, 1_000L), after.setBy["eac3"])
        // Something else changing leaves the mark alone.
        assertEquals(after.setBy, FormatChoices.stamp(after, after.copy(tunneling = true), SetBySource.YOU, 2_000L).setBy)
        assertTrue(FormatChoices.stamp(after, after.copy(nitrateDecoder = emptySet()), SetBySource.YOU, 3_000L).setBy.isEmpty())
        assertNull(FormatChoices.setByWords(before, "eac3"))
    }

    @Test fun `what happens says Normal and a Sound choice apart`() {
        val nitrate = PlaybackSettings(nitrateDecoder = setOf("eac3"))
        assertEquals(
            "On Normal: sent untouched to the TV or receiver. With a Sound choice: decoded by Nitrate's decoder.",
            FormatChoices.audioPath(fireTv, nitrate, "eac3").english(),
        )
        assertEquals("Always decoded by Nitrate's decoder.", FormatChoices.audioPath(fireTv, PlaybackSettings(decodeHere = setOf("dts")), "dts").english())
        assertEquals("The server converts it.", FormatChoices.audioPath(fireTv, PlaybackSettings(overrides = mapOf("eac3" to Override.NEVER)), "eac3").english())
    }

    @Test fun `a device decoder the playback test found folding 5_1 says so`() {
        val key = PlaybackTest.CLIPS.first { it.decodedHere && it.codec == "eac3" }.key
        val s = PlaybackSettings(deviceCheck = DeviceCheck(1, "Box", clips = mapOf(key to CheckedClip(Outcome.PASSED, channels = 2))))
        assertEquals(
            "On Normal: sent untouched to the TV or receiver. With a Sound choice: decoded by this device's decoder, which gives only 2 channels.",
            FormatChoices.audioPath(fireTv, s, "eac3").english(),
        )
    }

    @Test fun `every format back to Automatic`() {
        val s = PlaybackSettings(nitrateDecoder = setOf("eac3"), decodeHere = setOf("dts"), eightBitOnly = setOf("hevc"), setBy = mapOf("eac3" to SetBy(SetBySource.YOU, 1)))
        val back = FormatChoices.allAutomatic(s, FormatChoices.changed(s))
        assertTrue(FormatChoices.changed(back).isEmpty() && back.setBy.isEmpty())
    }
}
