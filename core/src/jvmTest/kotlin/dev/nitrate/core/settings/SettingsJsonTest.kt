package dev.nitrate.core.settings

import dev.nitrate.core.pages.DisplayProfiles
import dev.nitrate.core.playback.PlaybackSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json

class SettingsJsonTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private fun merged(base: String?, mine: String, theirs: String) = SettingsJson.merge(base, mine, theirs)?.let(Json::parseToJsonElement)
    private fun obj(raw: String) = Json.parseToJsonElement(raw)

    @Test fun `a field that can't be read costs only itself`() {
        val read = SettingsJson.decode(json, PlaybackSettings.serializer(), """{"audioDelayMs":40,"upmixStereo":"perhaps","burnInSubtitles":7}""")!!
        assertEquals(PlaybackSettings(audioDelayMs = 40), read)
        assertNull(SettingsJson.decode(json, PlaybackSettings.serializer(), "not json"))
    }

    @Test fun `each side's changes are kept, mine where both changed the same`() {
        assertEquals(obj("""{"a":2,"b":3,"c":9}"""), merged("""{"a":1,"b":1,"c":1}""", """{"a":2,"b":1,"c":9}""", """{"a":1,"b":3,"c":5}"""))
        // Back to its default is a change too (defaults aren't stored).
        assertEquals(obj("""{"b":3}"""), merged("""{"a":1,"b":1}""", """{"b":1}""", """{"a":1,"b":3}"""))
        // Within an object as well: two rows' looks, two fields of one.
        assertEquals(obj("""{"rows":{"x":{"s":1},"y":{"s":2,"t":3}}}"""), merged("""{"rows":{"y":{"s":1}}}""", """{"rows":{"x":{"s":1},"y":{"s":2}}}""", """{"rows":{"y":{"s":1,"t":3}}}"""))
        // A kind of thing is taken whole.
        assertEquals(obj("""{"v":{"type":"A","p":1}}"""), merged("{}", """{"v":{"type":"A","p":1}}""", """{"v":{"type":"B","q":2}}"""))
        assertNull(SettingsJson.merge("{}", "[1]", "{}"))
    }

    @Test fun `profiles merge choice by choice when both devices changed them`() {
        val base = mapOf("p:1:prefs" to """{"year":false}""", "p:1:layout:home" to "[1]")
        val out = DisplayProfiles.merge(base, base + ("p:1:prefs" to """{"year":false,"runtime":false}""") + ("p:1:layout:home" to "[2]"), base + ("p:1:prefs" to """{"appTheme":"PAPER"}""") + ("p:1:layout:home" to "[3]"))
        assertEquals(obj("""{"appTheme":"PAPER","runtime":false}"""), obj(out.getValue("p:1:prefs")))
        assertEquals("[2]", out["p:1:layout:home"])
    }
}
