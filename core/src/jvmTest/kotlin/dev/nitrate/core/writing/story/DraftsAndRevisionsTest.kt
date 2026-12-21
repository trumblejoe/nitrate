package dev.nitrate.core.writing.story

import dev.nitrate.core.writing.LineDiff
import dev.nitrate.core.writing.ScreenplayPdf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftsAndRevisionsTest {
    private fun Story.with(changes: List<RecordChange>, at: Long = 1) = changes.fold(this) { s, c -> s.apply(c, "u1", "Ann", at) }

    @Test
    fun `changed lines are the new and edited ones, and a cut marks the line after it`() {
        val before = listOf("A", "", "B", "", "C", "", "D")
        assertEquals(setOf<Int>(), LineDiff.changed(before, before))
        // Edited line.
        assertEquals(setOf(2), LineDiff.changed(before, listOf("A", "", "B!", "", "C", "", "D")))
        // Inserted lines.
        assertEquals(setOf(2, 3), LineDiff.changed(before, listOf("A", "", "NEW", "", "B", "", "C", "", "D")))
        // Removed "C": the line after the gap is marked.
        assertEquals(setOf(4), LineDiff.changed(before, listOf("A", "", "B", "", "D")))
        // Removed at the end: the last line is.
        assertEquals(setOf(4), LineDiff.changed(before, listOf("A", "", "B", "", "C")))
        // Moved: only what moved.
        assertEquals(setOf(0, 1), LineDiff.changed(before, listOf("D", "", "A", "", "B", "", "C")).filter { it <= 1 }.toSet())
        // Trailing spaces don't count.
        assertEquals(setOf<Int>(), LineDiff.changed(before, before.map { "$it  " }))
    }

    @Test
    fun `a long draft is kept in pieces and read back whole`() {
        val text = buildString { repeat(12_000) { append("Line $it with some words.\n") } } + "\uD83C\uDFAC end"
        val story = Story().with(listOf(Drafts.save("d1", "First draft", text)))
        val draft = story.drafts().single()
        assertEquals("First draft", draft.name)
        assertEquals(text, draft.text)
        assertTrue((story.records["d1"]!!["parts"]!!.toInt()) > 5)
        assertTrue(story.records["d1"]!!.fields.values.all { it.length <= 40_000 })
        // Deleting takes the text with it.
        val gone = story.with(Drafts.delete(draft))
        assertTrue(gone.drafts().isEmpty())
        assertTrue(gone.records["d1"]!!.fields.keys.none { it.startsWith("t") })
    }

    @Test
    fun `revisions take the next colour and mark only changes since they started`() {
        val v1 = "INT. HOUSE - DAY\n\nAnn sits.\n\nShe waits."
        var story = Story().with(Revisions.start(Story(), v1, "base1", "2026-12-21"))
        assertEquals(0, story.revision()!!.color)
        assertEquals("base1", story.revision()!!.sinceDraftId)
        val v2 = "INT. HOUSE - DAY\n\nAnn stands.\n\nShe waits."
        assertEquals(setOf(2), Revisions.changedLines(story, v2))
        // A scene id added later isn't a change.
        assertEquals(setOf<Int>(), Revisions.changedLines(story, v1.replace("DAY", "DAY [[scene:abcd1234]]")))

        // The next revision (Pink) counts from the script as it was when it started.
        story = story.with(Revisions.start(story, v2, "base2", "2027-01-05"), at = 2)
        assertEquals(1, story.revision()!!.color)
        val v3 = "INT. HOUSE - DAY\n\nAnn stands.\n\nShe leaves."
        assertEquals(setOf(4), Revisions.changedLines(story, v3))
        assertEquals("Pink Revision (1/5/27)", Revisions.forPdf(story, v3)!!.label)
        assertEquals(listOf("base2", "base1"), story.drafts().map { it.id })
        assertEquals(1, story.drafts().first().revisionColor)

        story = story.with(listOf(Revisions.stop()), at = 3)
        assertNull(story.revision())
        assertNull(Revisions.forPdf(story, v3))
        assertEquals(2, story.drafts().size)
    }

    @Test
    fun `colours go round as doubles after Cherry`() {
        assertEquals("revision_color_blue", Revisions.colorName(0).key)
        assertEquals("revision_color_cherry", Revisions.colorName(7).key)
        assertEquals("revision_color_double", Revisions.colorName(8).key)
        assertEquals("12/21/26", Revisions.usDate("2026-12-21"))
    }

    @Test
    fun `the PDF marks changed lines in the margin and the revision on every page`() {
        val text = "INT. HOUSE - DAY\n\nAnn sits.\n\nANN\nHello.\n\nShe waits."
        val pdf = ScreenplayPdf.export(text, ScreenplayPdf.Options(revision = ScreenplayPdf.Revision("Blue Revision (12/21/26)", setOf(5)))).decodeToString()
        assertTrue(pdf.contains("(Blue Revision \\(12/21/26\\))") || pdf.contains("Blue Revision"))
        assertEquals(1, Regex("""576 [0-9.]+ Td \(\*\) Tj""").findAll(pdf).count())
        val plain = ScreenplayPdf.export(text).decodeToString()
        assertTrue(!plain.contains("(*) Tj") && !plain.contains("Revision"))
    }

    @Test
    fun `lines know their page`() {
        val scene = (1..40).joinToString("\n\n") { "Line $it." }
        val text = "Title: X\n\nINT. A - DAY\n\n$scene\n\nINT. B - NIGHT\n\nEnd."
        val pages = ScreenplayPdf.pagesOf(text)
        val lines = text.split('\n')
        assertEquals(0, pages[0])
        assertEquals(1, pages[lines.indexOf("INT. A - DAY")])
        assertTrue(pages[lines.indexOf("End.")] >= 2)
    }

    @Test
    fun `the report counts characters, places, times and acts`() {
        val text = """
            # Act One

            INT. DINER - NIGHT

            MAYA
            Coffee, please.

            SAM
            Same.

            EXT. STREET - DAY

            MAYA
            Look up.

            # Act Two

            INT./EXT. CAR - NIGHT

            SAM (V.O.)
            We left.
        """.trimIndent()
        val r = ScriptReport.of(text)
        assertEquals(3, r.scenes)
        assertEquals(listOf("MAYA", "SAM"), r.characters.map { it.name })
        val maya = r.characters.first()
        assertEquals(2, maya.speeches)
        assertEquals(4, maya.words)
        assertEquals(2, maya.scenes)
        assertEquals(1, maya.firstPage)
        assertEquals(1, r.interior)
        assertEquals(1, r.exterior)
        assertEquals(1, r.both)
        assertEquals(listOf("NIGHT" to 2, "DAY" to 1), r.times)
        assertEquals(listOf("Act One", "Act Two"), r.sections.map { it.title })
        assertTrue(r.sceneLengths.all { it.eighths >= 1 })
        assertEquals(1, r.pages)
        assertEquals("2 5/8", ScriptReport.eighthsText(21))
        assertEquals("3/8", ScriptReport.eighthsText(3))
    }
}
