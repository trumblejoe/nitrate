package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.DeviceSummary
import dev.nitrate.core.playback.OutputFacts
import dev.nitrate.core.playback.SoundChoices
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Companion reads the summary's "Output"."Name" and "Sound" (DeviceHub.SameReceiver): keep the names in step. */
class DeviceSummaryJsonTest {
    @Test
    fun receiverPartsAsTheCompanionReadsThem() {
        val summary = DeviceSummary("TV", "AFTKRT", "Nitrate 1", 0, output = OutputFacts("DENON-AVR", "HDMI", 8, listOf("dts")), sound = SoundChoices(listOf("dts")))
        val json = JellyfinJson.encodeToJsonElement(DeviceSummary.serializer(), summary).jsonObject
        assertEquals("\"DENON-AVR\"", json["Output"]!!.jsonObject["Name"].toString())
        assertEquals("[\"dts\"]", json["Sound"]!!.jsonObject["DecodeHere"].toString())
        assertEquals("false", json["Sound"]!!.jsonObject["DtsCoreOnly"].toString())
    }

    /** The Companion answers the shared database's summary for one receiver in its own (PascalCase) names. */
    @Test
    fun communityAnswerAsTheCompanionSendsIt() {
        val c = JellyfinJson.decodeFromString(
            dev.nitrate.core.playback.CommunityReceiver.serializer(),
            """{"Receiver":"DENON-AVR","Records":5,"Claims":{"dts":5},"DecodedHere":{"dts":3},"DtsCoreOnly":1}""",
        )
        assertEquals(3, c.decodedHere["dts"])
        assertEquals(5, c.records)
    }
}
