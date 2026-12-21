package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TableReadTest {
    private val script = """
Title: Test

INT. KITCHEN - DAY #4#

Maya *stirs* the pot. [[a note]]
Steam rises.

MAYA (V.O.)
It's late.
(beat)
Too late.

BEN ^
Never.

CUT TO:

/* cut */

EXT. GARDEN - NIGHT [[scene:abcd1234]]

@McCLANE
Hi.
""".trimStart()

    @Test
    fun `reads headings, action and speeches with one speaker each`() {
        val lines = TableRead.lines(script)
        assertEquals(
            listOf(
                null to "Interior. KITCHEN. DAY",
                null to "Maya stirs the pot. Steam rises.",
                "MAYA" to "It's late. Too late.",
                "BEN" to "Never.",
                null to "CUT TO:",
                null to "Exterior. GARDEN. NIGHT",
                "MCCLANE" to "Hi.",
            ),
            lines.map { it.speaker to it.spoken },
        )
        assertEquals(script.indexOf("MAYA (V.O.)") + "MAYA (V.O.)\n".length, lines[2].start)
        assertEquals(listOf("BEN", "MAYA", "MCCLANE"), TableRead.cast(lines))
    }

    @Test
    fun `parentheticals can be read by the narrator`() {
        val lines = TableRead.lines(script, parentheticals = true)
        assertEquals(listOf("It's late.", "beat", "Too late."), lines.subList(2, 5).map { it.spoken })
        assertNull(lines[3].speaker)
    }

    @Test
    fun `the line at an offset and voices for the cast`() {
        val lines = TableRead.lines(script)
        assertEquals(3, TableRead.lineAt(lines, script.indexOf("Never")))
        assertEquals(mapOf("MAYA" to "b", "BEN" to "x", "MCCLANE" to "b"), TableRead.assignVoices(listOf("MAYA", "BEN", "MCCLANE"), listOf("a", "b"), mapOf("BEN" to "x")))
    }

    @Test
    fun `reading presence round-trips`() {
        val p = ReadingPresence(follow = "u1", parts = listOf("MAYA"), done = 3)
        assertEquals(p, ReadingPresence.decode(p.encode()))
        assertNull(ReadingPresence.decode("not json"))
    }
}
