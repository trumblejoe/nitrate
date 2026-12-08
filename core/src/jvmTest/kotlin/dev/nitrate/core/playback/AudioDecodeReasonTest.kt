package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioDecodeReasonTest {
    @Test fun processingComesFirst() {
        val why = AudioPath.decodeReason("eac3", listOf(dev.nitrate.core.words.words("predict_dialogue_boost")), 1f, outputAccepts = true)!!
        assertTrue(why.startsWith("Sound processing is on (dialogue boost)"), why)
        assertTrue("Dolby Digital Plus" in why, why)
    }

    @Test fun speed() = assertTrue(AudioPath.decodeReason("ac3", emptyList(), 1.5f, true)!!.startsWith("Playing at 1.5×"))

    @Test fun outputRefuses() = assertTrue("will not accept Dolby Digital Plus untouched" in AudioPath.decodeReason("eac3", emptyList(), 1f, outputAccepts = false)!!)

    /** Decode here chosen by the user: said plainly, never as a fault. */
    @Test fun chosenByTheUser() = assertTrue(AudioPath.decodeReason("dts", emptyList(), 1f, true, chosen = true)!!.startsWith("DTS decoded here, as chosen"))

    @Test fun outputTakesItButDecoded() = assertTrue("accepts Dolby Digital Plus untouched" in AudioPath.decodeReason("EAC3", emptyList(), 1f, true)!!)

    @Test fun formatsAlwaysDecodedSayNothing() {
        assertNull(AudioPath.decodeReason("aac", emptyList(), 1f, false))
        assertNull(AudioPath.decodeReason(null, emptyList(), 1f, false))
        assertNull(AudioPath.decodeReason("eac3", emptyList(), 1f, null))
    }

    @Test fun rowShowsOnlyWhenDecoded() {
        val path = AudioPath(inCodec = "eac3", delivery = AudioDelivery.DECODED, decodedWhy = Words.plain("because"))
        assertEquals("because", path.rows().english().toMap()["Why decoded"])
        assertNull(path.copy(delivery = AudioDelivery.BITSTREAM).rows().english().toMap()["Why decoded"])
    }
}
