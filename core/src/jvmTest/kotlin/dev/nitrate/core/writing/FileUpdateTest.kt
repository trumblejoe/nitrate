package dev.nitrate.core.writing

import dev.nitrate.core.writing.FileUpdate.Side
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileUpdateTest {
    private val script = """
        Title: Pier
        Author: Joe

        # Act One

        INT. DINER - NIGHT #1# [[scene:aaaa]]

        Sam waits. [[too slow?]]

        SAM
        (quietly)
        It's *late*.

        JO ^
        I know.

        [[a note of its own]]

        EXT. PIER - DAWN #2# [[scene:bbbb]]

        Gulls. 5 * 3 of them.

        >THE END<
    """.trimIndent() + "\n"

    /** What another app saves after [edit]ing the script it was given. */
    private fun through(format: ExportFormat, text: String = script, edit: (String) -> String = { it }): String {
        return Scripts.importText(format.bytes(edit(Scripts.importText(format.bytes(text)))))
    }

    private val formats = listOf(ExportFormat.FADE_IN, ExportFormat.FINAL_DRAFT, ExportFormat.FOUNTAIN)

    private fun update(ours: String, file: String, base: String? = script, side: (FileUpdate.Change) -> Side = { Side.FILE }): String =
        FileUpdate.compare(ours, file, listOfNotNull(base)).apply(side).apply(ours)

    @Test
    fun `a trip through another app and back changes nothing`() {
        for (f in formats) {
            assertEquals(f.name, emptyList<List<String>>(), FileUpdate.compare(script, through(f), listOf(script)).changes.map { it.ours + "→" + it.theirs })
            assertEquals(script, update(script, through(f), base = null))
        }
    }

    @Test
    fun `changes made in the other app come in and everything of Nitrate's own stays`() {
        for (f in formats) {
            val file = through(f) { it.replace("I know.", "I know. Go home.").replace("Gulls.", "Rain on the boards.\n\nGulls.") }
            val m = FileUpdate.compare(script, file, listOf(script))
            assertTrue(m.baseKnown)
            assertTrue(m.changes.none { it.conflict })
            assertEquals(script.replace("I know.", "I know. Go home.").replace("Gulls.", "Rain on the boards.\n\nGulls."), m.apply { Side.FILE }.apply(script))
        }
    }

    @Test
    fun `what was written in both places since is all kept`() {
        val ours = script.replace("Sam waits.", "Sam waits, coat on.")
        val m = FileUpdate.compare(ours, through(ExportFormat.FADE_IN) { it.replace("I know.", "You're late.") }, listOf(script))
        assertEquals(1, m.changes.size)
        assertEquals("INT. DINER - NIGHT #1#", m.changes[0].scene)
        assertEquals(ours.replace("I know.", "You're late."), m.apply { Side.FILE }.apply(ours))
    }

    @Test
    fun `a passage changed in both is the writer's choice`() {
        val ours = script.replace("I know.", "Obviously.")
        val file = through(ExportFormat.FADE_IN) { it.replace("I know.", "You're late.") }
        val c = FileUpdate.compare(ours, file, listOf(script)).changes.single()
        assertTrue(c.conflict)
        assertEquals(listOf("Obviously."), c.ours)
        assertEquals(listOf("You're late."), c.theirs)
        assertEquals(ours, update(ours, file) { Side.NITRATE })
        assertEquals(script.replace("I know.", "You're late."), update(ours, file) { Side.FILE })
        val both = update(ours, file) { Side.BOTH }
        assertTrue(both.contains("Obviously.") && both.contains("You're late."))
    }

    @Test
    fun `scenes moved or renamed in the other app keep their ids`() {
        val moved = through(ExportFormat.FADE_IN) { t ->
            val at = t.indexOf("INT. DINER")
            val s = t.substring(t.indexOf("EXT. PIER"), t.indexOf(">THE END<"))
            t.substring(0, at) + s + t.substring(at).replace(s, "")
        }
        val after = update(script, moved)
        assertEquals(listOf("bbbb", "aaaa"), Outline.scenes(after).map { it.id })
        assertTrue(after.contains("EXT. PIER - DAWN #2# [[scene:bbbb]]"))
        assertTrue(after.contains("[[too slow?]]") && after.contains("# Act One"))
        val renamed = update(script, through(ExportFormat.FINAL_DRAFT) { it.replace("EXT. PIER - DAWN", "EXT. HARBOUR - DAWN") })
        assertEquals(listOf("aaaa", "bbbb"), Outline.scenes(renamed).map { it.id })
        assertTrue(renamed.contains("EXT. HARBOUR - DAWN #2# [[scene:bbbb]]"))
    }

    @Test
    fun `a cut line goes, and the notes around it stay`() {
        val after = update(script, through(ExportFormat.FADE_IN) { it.replace("SAM\n(quietly)\nIt's *late*.\n\n", "") })
        assertFalse(after.contains("quietly"))
        assertTrue(after.contains("Sam waits. [[too slow?]]\n\nJO ^\nI know.\n\n[[a note of its own]]"))
    }

    @Test
    fun `an older file never takes out what was written after it was made`() {
        val later = script.replace(">THE END<", "INT. BOAT - DAY [[scene:cccc]]\n\nThey sail.\n\n>THE END<")
        val file = through(ExportFormat.FADE_IN) { it.replace("I know.", "You're late.") }
        // Exported twice; the file came from the first.
        val m = FileUpdate.compare(later, file, listOf(later, script))
        assertEquals(1, m.changes.size)
        assertTrue(m.apply { Side.FILE }.apply(later).contains("They sail."))
        // Not knowing what it came from, nothing here is taken out.
        val unknown = FileUpdate.compare(later, file, emptyList())
        assertFalse(unknown.baseKnown)
        assertTrue(unknown.changes.single().conflict)
        assertTrue(unknown.apply { Side.FILE }.apply(later).contains("They sail."))
    }

    @Test
    fun `another script, and another title page, are said`() {
        val other = FileUpdate.compare(script, "INT. SPACE - DAY\n\nStars.\n\nMARA\nHello.\n\nThe ship turns.\n", listOf(script))
        assertTrue(other.unrelated)
        assertFalse(FileUpdate.compare(script, through(ExportFormat.FADE_IN), listOf(script)).unrelated)
        assertFalse(FileUpdate.compare(script, through(ExportFormat.FADE_IN), listOf(script)).titleDiffers)
        assertTrue(FileUpdate.compare(script, through(ExportFormat.FADE_IN).replace("Joe", "Joe and Sam"), listOf(script)).titleDiffers)
    }

    @Test
    fun `random edits on both sides merge without losing or inventing a line`() {
        val random = kotlin.random.Random(7)
        fun para(n: Int) = when (n % 4) { 0 -> "INT. ROOM $n - DAY"; 1 -> "Action number $n happens."; 2 -> "SAM\nLine $n."; else -> "JO\n(beat)\nLine $n." }
        repeat(200) { round ->
            val base = (0 until 24).map { para(it) }
            val oursEdits = (0 until 24).filter { it % 2 == 0 && random.nextInt(4) == 0 }.toSet()
            val theirEdits = (0 until 24).filter { it % 2 == 1 && it + 1 !in oursEdits && it - 1 !in oursEdits && random.nextInt(3) == 0 }.toSet()
            fun text(edits: Set<Int>, who: String) = base.flatMapIndexed { i, p -> if (i in edits) listOf(p, "$who adds $i.") else listOf(p) }.joinToString("\n\n") + "\n"
            val b = text(emptySet(), "")
            val ours = text(oursEdits, "Nitrate")
            val m = FileUpdate.compare(ours, Scripts.importText(formats[round % 3].bytes(text(theirEdits, "The file"))), listOf(b))
            assertTrue(m.changes.none { it.conflict })
            val expected = base.flatMapIndexed { i, p -> if (i in oursEdits) listOf(p, "Nitrate adds $i.") else if (i in theirEdits) listOf(p, "The file adds $i.") else listOf(p) }.joinToString("\n\n") + "\n"
            assertEquals("round $round", expected, m.apply { Side.FILE }.apply(ours))
        }
    }

    @Test
    fun `the last few exchanges are kept`() {
        var story = Story()
        for (n in 1..6) Exchanges.add(story, "Version $n ".repeat(if (n == 1) 9_000 else 1), "x$n").forEach { story = story.apply(it, "u", "Joe", n.toLong()) }
        assertEquals(listOf("Version 6 ", "Version 5 ", "Version 4 ", "Version 3 "), Exchanges.texts(story))
        assertTrue(Exchanges.add(story, "Version 6 ", "y").isEmpty())
    }
}
