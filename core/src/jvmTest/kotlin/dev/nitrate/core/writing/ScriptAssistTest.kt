package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptAssistTest {
    private val script = """
        INT. DINER - NIGHT

        MAYA
        Coffee?

        SAM
        Please.

        EXT. STREET - DAY

        Rain.
    """.trimIndent()

    private fun complete(text: String) = ScriptAssist.complete(text, text.length)

    @Test
    fun `names already in the script are offered`() {
        val c = complete("$script\n\nM")!!
        assertEquals("MAYA", c.options.first())
        assertEquals("$script\n\nMAYA", c.apply("$script\n\nM", "MAYA").text)
        // Not in the middle of action, and not once it's written out.
        assertNull(complete("$script\nM"))
        assertTrue(complete("$script\n\nMAYA")?.options.orEmpty().none { it == "MAYA" })
    }

    @Test
    fun `the next speaker is the one before the last`() {
        val talk = "INT. A - DAY\n\nMAYA\nOne.\n\nSAM\nTwo.\n\n"
        assertEquals(listOf("MAYA", "SAM"), ScriptAssist.complete(talk, talk.length)!!.options)
    }

    @Test
    fun `scene headings offer places then times`() {
        val place = complete("$script\n\nINT. D")!!
        assertEquals(listOf("DINER - "), place.options)
        val withPlace = place.apply("$script\n\nINT. D", "DINER - ").text
        val time = complete(withPlace + "N")!!
        assertEquals("NIGHT", time.options.first())
        assertTrue(complete("$script\n\nEXT. STREET - ")!!.options.containsAll(listOf("DAY", "NIGHT", "CONTINUOUS")))
        // Prefixes and transitions from a capital letter after a blank line.
        assertTrue(complete("$script\n\nE")!!.options.contains("EXT. "))
        assertTrue(complete("$script\n\nCU")!!.options.contains("CUT TO:"))
        assertEquals(listOf("V.O.)", "O.S.)", "O.C.)", "CONT'D)"), complete("$script\n\nMAYA (")!!.options)
    }

    @Test
    fun `nothing is offered with text after the cursor`() {
        val text = "$script\n\nMA and more"
        assertNull(ScriptAssist.complete(text, text.indexOf("MA") + 2))
    }

    @Test
    fun `Enter leaves the blank lines a screenplay needs`() {
        fun enter(text: String) = ScriptAssist.afterEnter(text, text.length)
        assertEquals(TypedEdit("Rain falls.\n\n", 13), enter("Rain falls."))
        assertEquals(TypedEdit("INT. A - DAY\n\n", 14), enter("INT. A - DAY"))
        assertNull(enter("Rain.\n\nMAYA")) // dialogue goes straight under the name
        assertNull(enter("Rain.\n\nMAYA\n(quietly)"))
        assertEquals(TypedEdit("Rain.\n\nMAYA\nHello.\n\n", 20), enter("Rain.\n\nMAYA\nHello."))
        assertNull(enter("Title: Night Shift"))
        assertNull(enter("Rain.\n\n"))
        // In the middle of the script, the new line gets a blank line after it too.
        val mid = "Rain.\nMore."
        assertEquals(TypedEdit("Rain.\n\n\n\nMore.", 7), ScriptAssist.afterEnter(mid, 5))
        // A heading's scene marker stays on the heading.
        val marked = "INT. A - DAY [[scene:abcd]]\n\nGo."
        val e = ScriptAssist.afterEnter(marked, "INT. A - DAY".length)!!
        assertEquals("INT. A - DAY [[scene:abcd]]\n\n\n\nGo.", e.text)
    }

    @Test
    fun `only Enter alone is changed`() {
        assertEquals(TypedEdit("Rain.\n\n", 7), ScriptAssist.enterTyped("Rain.", 5, false, "Rain.\n", 6))
        assertNull(ScriptAssist.enterTyped("Rain.", 5, false, "Rain.!", 6))
        assertNull(ScriptAssist.enterTyped("Rain.", 5, true, "Rain.\n", 6))
    }

    @Test
    fun `Tab changes what the line is`() {
        val action = "Rain.\n\nmaya"
        val name = ScriptAssist.cycle(action, action.length)!!
        assertEquals("Rain.\n\nMAYA", name.text)
        val heading = ScriptAssist.cycle(name.text, name.caret)!!
        assertEquals("Rain.\n\n.MAYA", heading.text)
        // In a speech, dialogue and parenthetical swap; an empty line gets brackets.
        val speech = "MAYA\nquietly"
        assertEquals("MAYA\n(quietly)", ScriptAssist.cycle(speech, speech.length)!!.text)
        assertEquals(TypedEdit("MAYA\n()", 6), ScriptAssist.cycle("MAYA\n", 5))
        assertNull(ScriptAssist.cycle("Rain.\n\n", 7))
    }

    @Test
    fun `conversions add the blank lines and keep scene markers`() {
        assertEquals(TypedEdit("Rain.\n\nMAYA", 11), ScriptAssist.convert("Rain.\nmaya", 10, Element.CHARACTER))
        assertEquals("Rain.\n\nINT. HOUSE\n\nShe waits.", ScriptAssist.convert("Rain.\nint. house\nShe waits.", 8, Element.SCENE_HEADING).text)
        val marked = "INT. A [[scene:abcd]]\n\nGo."
        assertEquals("INT. A [[scene:abcd]]\n\nGo.", ScriptAssist.convert(marked, 3, Element.SCENE_HEADING).text)
    }
}
