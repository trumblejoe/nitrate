package dev.nitrate.core.writing

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScriptPageTest {
    private fun page(text: String, columns: Int) = ScriptPage(text, Fountain.classify(text), columns)

    private val script = "INT. LOFT - NIGHT\n\nRain on the roof.\n\nMARA\n(not looking up)\nI said I was done with yours, and I meant every word of it.\n\nCUT TO:\n\nEXT. PIER - DAWN\n"

    @Test fun `names, parentheticals and dialogue are indented and dialogue wraps to its column`() {
        val lines = page(script, 60).shown.lines()
        assertTrue(" ".repeat(20) + "MARA" in lines)
        assertTrue(" ".repeat(15) + "(not looking up)" in lines)
        assertTrue(" ".repeat(10) + "I said I was done with yours, and I " in lines)
        assertTrue(" ".repeat(10) + "meant every word of it." in lines)
        assertTrue(" ".repeat(53) + "CUT TO:" in lines)
        assertTrue("Rain on the roof." in lines)
    }


    @Test fun `a phone gets the same page in proportion, and an unmeasured one no indents`() {
        val lines = page(script, 36).shown.lines()
        assertTrue(" ".repeat(12) + "MARA" in lines)
        assertTrue(lines.all { it.trimEnd().length <= 36 })
        assertEquals(script, page(script, 0).shown)
    }

    @Test fun `every place maps there and back, whatever is typed`() {
        val r = Random(7)
        val bits = listOf("MARA", "\n", "\n\n", " ", "  ", "a", "I said I was done with yours", "(quietly)", "INT. LOFT", "CUT TO:", "> END <", "supercalifragilisticexpialidocious")
        repeat(400) {
            val text = (0..r.nextInt(14)).joinToString("") { bits[r.nextInt(bits.size)] }
            val p = page(text, listOf(0, 24, 36, 60, 90)[r.nextInt(5)])
            var before = -1
            for (i in 0..text.length) {
                val s = p.toShown(i)
                assertTrue(s > before)
                before = s
                assertEquals(i, p.toScript(s))
                if (i < text.length) assertEquals(text[i], p.shown[s])
            }
            assertEquals(p.shown.length, p.toShown(text.length))
            for (s in 0..p.shown.length) assertTrue(p.toScript(s) in 0..text.length)
            // Nothing but spaces and line breaks is added.
            assertEquals(text.filterNot { it.isWhitespace() }, p.shown.filterNot { it.isWhitespace() })
        }
    }
}
