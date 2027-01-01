package dev.raven.core.playback

import dev.raven.core.words.english
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FormatHistoryTest {
    private val hdr = mapOf("range:HDR10" to Override.ALWAYS, "range:DOVI" to Override.ALWAYS)
    private val at = 1_798_588_800_000L // 2026-12-30 00:00:00 UTC

    @Test fun `a choice set and then back to Automatic leaves both lines, with what did it`() = runBlocking {
        val vc1 = PlaybackSettings(overrides = mapOf("vc1" to Override.NEVER))
        val set = vc1.copy(overrides = vc1.overrides + hdr)
        val one = FormatHistory.add(emptyList(), vc1, set, FormatChanger.YOU, at)
        val two = FormatHistory.add(one, set, set.copy(overrides = set.overrides - "range:HDR10"), FormatChanger.TV_CHECK, at + 60_000)
        val lines = FormatHistory.lines(two, SettingsDamage(at + 30_000, fromCopy = true), offsetMs = -5 * 3_600_000L)
        assertEquals(
            listOf(
                "2026-12-29 19:00:00  range:HDR10: Automatic -> ALWAYS (changed in settings)",
                "2026-12-29 19:00:00  range:DOVI: Automatic -> ALWAYS (changed in settings)",
                "2026-12-29 19:00:30  The settings file was damaged: Raven put back the copy kept beside it",
                "2026-12-29 19:01:00  range:HDR10: ALWAYS -> Automatic (a button in the TV and receiver check)",
            ),
            lines,
        )
        val text = PlaybackReport("Raven", "dev", "now", caps(), vc1, formatHistory = lines).render { it.english() }
        assertTrue("== Changes to format choices ==\n${lines.first()}" in text, text)
    }

    @Test fun `something else changing adds nothing, and only the latest are kept`() {
        val s = PlaybackSettings(overrides = hdr)
        val kept = FormatHistory.add(emptyList(), PlaybackSettings(), s, FormatChanger.YOU, at)
        assertSame(kept, FormatHistory.add(kept, s, s.copy(audioDelayMs = 40), FormatChanger.YOU, at))
        var h = kept
        repeat(FormatHistory.MAX) { n -> h = FormatHistory.add(h, s, s.copy(overrides = hdr - "range:DOVI"), FormatChanger.YOU, at + n) }
        assertEquals(FormatHistory.MAX, h.size)
        assertEquals(at + FormatHistory.MAX - 1, h.last().atMs)
    }
}
