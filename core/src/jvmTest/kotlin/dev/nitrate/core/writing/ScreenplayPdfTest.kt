package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenplayPdfTest {
    private val inch = 72.0

    private fun body(text: String) = ScreenplayPdf.layout(text).pages

    private fun rowsOf(text: String) = body(text).flatten()

    @Test
    fun `elements sit at the standard positions`() {
        val rows = rowsOf(
            """
            INT. BOOTH - NIGHT

            Film rattles.

            MAYA
            (quietly)
            It's catching fire.

            CUT TO:
            """.trimIndent(),
        )
        fun x(text: String) = rows.flatMap { it.pieces }.first { it.text == text }.x
        assertEquals(1.5 * inch, x("INT. BOOTH - NIGHT"), 0.01)
        assertEquals(1.5 * inch, x("Film rattles."), 0.01)
        assertEquals(3.7 * inch, x("MAYA"), 0.01)
        assertEquals(3.1 * inch, x("(quietly)"), 0.01)
        assertEquals(2.5 * inch, x("It's catching fire."), 0.01)
        // Transitions end at the right margin.
        assertEquals(7.5 * inch - 7 * 7.2, x("CUT TO:"), 0.01)
    }

    @Test
    fun `dialogue wraps at 35 characters and action at 60`() {
        val speech = "word ".repeat(20).trim()
        val rows = rowsOf("MAYA\n$speech\n\n${"action ".repeat(20).trim()}")
        val speechRows = rows.filter { r -> r.pieces.any { it.x == 2.5 * inch } }
        assertTrue(speechRows.all { it.text.length <= 35 })
        assertEquals(3, speechRows.size)
        val actionRows = rows.filter { r -> r.pieces.any { it.x == 1.5 * inch } }
        assertTrue(actionRows.all { it.text.length <= 60 })
        assertEquals(3, actionRows.size)
    }

    @Test
    fun `notes, sections, synopses, boneyard and scene ids are left out`() {
        val text = "# Act one\n\n= The fire starts\n\n[[fix this]]\n\nINT. A [[scene:abc]]\n\nShe runs. [[faster?]]\n\n/* cut\nthis */\n\nThe end."
        val printed = rowsOf(text).map { it.text }
        assertEquals(listOf("INT. A", "", "She runs.", "", "The end."), printed)
    }

    @Test
    fun `emphasis becomes bold, italic and underlined runs`() {
        val chars = ScreenplayPdf.emphasis("a *i* **b** ***bi*** _u_ \\*star\\* 5 * 3 * 2")
        fun styleOf(c: Char) = chars.first { it.c == c }
        assertEquals("a i b bi u *star* 5 * 3 * 2", chars.joinToString("") { it.c.toString() })
        assertTrue(styleOf('i').italic && !styleOf('i').bold)
        assertTrue(styleOf('b').bold && !styleOf('b').italic)
        assertTrue(chars.filter { it.c == 'u' }.all { it.underline })
        val bi = chars.subList(6, 8)
        assertTrue(bi.all { it.bold && it.italic })
        assertTrue(chars.filter { it.c == '5' || it.c == '3' }.none { it.bold || it.italic })
    }

    @Test
    fun `nested emphasis`() {
        val chars = ScreenplayPdf.emphasis("*it **both** it*")
        assertEquals("it both it", chars.joinToString("") { it.c.toString() })
        assertTrue(chars.all { it.italic })
        assertTrue(chars.filter { it.c == 'b' || it.c == 'h' }.all { it.bold })
        assertFalse(chars.first().bold)
    }

    @Test
    fun `dual dialogue prints side by side`() {
        val rows = rowsOf("BRICK\nScrew retirement.\n\nSTEEL ^\nScrew retirement.")
        val names = rows.first { r -> r.pieces.any { it.text == "BRICK" } }
        assertEquals(listOf("BRICK", "STEEL"), names.pieces.map { it.text })
        assertTrue(names.pieces[1].x > 4 * inch)
        assertEquals(2, rows.count { it.pieces.isNotEmpty() })
    }

    @Test
    fun `scene numbers print in both margins`() {
        val row = rowsOf("INT. HOUSE - DAY #12A#\n\nQuiet.").first()
        assertEquals(listOf("12A", "INT. HOUSE - DAY", "12A"), row.pieces.map { it.text })
        assertTrue(row.pieces.first().x < 1.5 * inch && row.pieces.last().x > 7.5 * inch)
    }

    @Test
    fun `a scene heading never ends a page`() {
        val filler = (1..26).joinToString("\n\n") { "Line $it." } // 51 rows
        val pages = body("$filler\n\nINT. LATE - NIGHT\n\nShe waits.\nAnd waits.")
        assertTrue(pages[0].last().text.startsWith("Line"))
        assertEquals("INT. LATE - NIGHT", pages[1].first().text)
    }

    @Test
    fun `a split speech says MORE and CONT'D`() {
        val filler = (1..24).joinToString("\n\n") { "Line $it." } // 47 rows
        val speech = (1..12).joinToString(" ") { "Sentence number $it." }
        val pages = body("$filler\n\nMAYA\n$speech")
        assertEquals("(MORE)", pages[0].last().text)
        assertEquals("MAYA (CONT'D)", pages[1].first().text)
        assertEquals(2.5 * inch, pages[1][1].pieces.first().x, 0.01)
    }

    @Test
    fun `forced page breaks start a new page`() {
        val pages = body("One.\n\n===\n\nTwo.")
        assertEquals(listOf("One."), pages[0].map { it.text })
        assertEquals(listOf("Two."), pages[1].map { it.text })
    }

    @Test
    fun `title page lays out the Fountain title fields`() {
        val layout = ScreenplayPdf.layout(
            "Title: **NITRATE**\nCredit: Written by\nAuthor: Sam Lee\nDraft date: 1 May 2026\nContact:\n    Sam Lee\n    sam@example.com\n\nINT. A\n\nGo.",
        )
        val title = layout.titlePage!!.map { it.text }
        assertTrue(title.indexOf("NITRATE") in 15..25)
        assertTrue(title.indexOf("Written by") > title.indexOf("NITRATE"))
        assertTrue(title.indexOf("Sam Lee") > title.indexOf("Written by"))
        assertEquals("sam@example.com    1 May 2026", title.last())
        assertEquals("INT. A", layout.pages[0].first().text)
        assertNull(ScreenplayPdf.layout("INT. A").titlePage)
    }

    @Test
    fun `the file is a well-formed PDF with page numbers from page 2`() {
        val script = "Title: Test\n\n" + (1..80).joinToString("\n\n") { "Line $it." }
        val bytes = ScreenplayPdf.export(script)
        val pdf = bytes.decodeToString()
        assertTrue(pdf.startsWith("%PDF-1.4"))
        assertTrue(pdf.trimEnd().endsWith("%%EOF"))
        assertTrue(bytes.all { it >= 0 }) // ASCII only
        // Every cross-reference entry points at its object.
        val xrefAt = pdf.substringAfterLast("startxref\n").trim().substringBefore('\n').toInt()
        val entries = pdf.substring(xrefAt).lines().drop(3).takeWhile { it.endsWith(" n ") }
        entries.forEachIndexed { i, e -> assertTrue(pdf.startsWith("${i + 1} 0 obj", e.substring(0, 10).toInt())) }
        assertEquals(1 + 3, Regex("/Type /Page /Parent").findAll(pdf).count()) // title page and three pages
        assertTrue(pdf.contains("(2.) Tj") && pdf.contains("(3.) Tj"))
        assertFalse(pdf.contains("(1.) Tj"))
    }

    @Test
    fun `typographic punctuation is written in WinAnsi`() {
        assertEquals(0x93, ScreenplayPdf.winAnsi('\u201C'))
        assertEquals(0x97, ScreenplayPdf.winAnsi('\u2014'))
        assertEquals(0xE9, ScreenplayPdf.winAnsi('é'))
        assertEquals('?'.code, ScreenplayPdf.winAnsi('日'))
        assertTrue(ExportFormat.PDF.bytes("It\u2019s \u201Cfine\u201D.").decodeToString().contains("(It\\222s \\223fine\\224.) Tj"))
    }

    private val font by lazy { java.io.File("../app-core/src/commonMain/composeResources/files/fonts/NotoSansMono-Regular.ttf").readBytes() }

    @Test
    fun `A4 pages hold 57 lines and are A4 sized`() {
        val script = (1..140).joinToString("\n\n") { "Line $it." }
        val a4 = ScreenplayPdf.layout(script, ScreenplayPdf.Options(paper = ScreenplayPdf.Paper.A4)).pages
        val letter = body(script)
        assertTrue(a4.map { it.size }.toString(), a4.all { it.size <= 57 } && a4.first().size > 54)
        assertTrue("${a4.size} ${letter.size}", a4.size < letter.size)
        assertTrue(ScreenplayPdf.export(script, ScreenplayPdf.Options(paper = ScreenplayPdf.Paper.A4)).decodeToString().contains("/MediaBox [0 0 595.28 841.89]"))
    }

    @Test
    fun `automatic scene numbers keep a heading's own number`() {
        val text = "INT. ONE - DAY\n\nA.\n\nINT. TWO - DAY #7A#\n\nB.\n\nINT. THREE - DAY\n\nC."
        val headings = rowsOf(text).size
        check(headings > 0)
        val numbered = ScreenplayPdf.layout(text, ScreenplayPdf.Options(sceneNumbers = true)).pages.flatten().filter { it.pieces.size == 3 }
        assertEquals(listOf("1", "7A", "3"), numbered.map { it.pieces.first().text })
        assertEquals(1, rowsOf(text).count { it.pieces.size == 3 })
    }

    @Test
    fun `a character speaking again after action is continued`() {
        val text = "INT. ROOM - DAY\n\nMAYA\nHello.\n\nShe sits.\n\nMAYA (V.O.)\nStill here.\n\nBEN\nHi.\n\nMAYA\nBye.\n\nINT. HALL - DAY\n\nMaya walks.\n\nMAYA\nNew scene."
        val names = ScreenplayPdf.layout(text, ScreenplayPdf.Options(continueds = true)).pages.flatten().filter { it.role == ScreenplayPdf.Role.NAME }.map { it.text.trim() }
        assertEquals(listOf("MAYA", "MAYA (V.O.) (CONT'D)", "BEN", "MAYA", "MAYA"), names)
        assertEquals(listOf("MAYA", "MAYA (V.O.)", "BEN", "MAYA", "MAYA"), rowsOf(text).filter { it.role == ScreenplayPdf.Role.NAME }.map { it.text.trim() })
    }

    @Test
    fun `a continued name split across pages isn't continued twice`() {
        val speech = (1..60).joinToString(" ") { "word$it" }.repeat(4)
        val text = "INT. ROOM - DAY\n\nMAYA\nHi.\n\nShe waits.\n\nMAYA\n$speech"
        val names = ScreenplayPdf.layout(text, ScreenplayPdf.Options(continueds = true)).pages.flatten().filter { it.role == ScreenplayPdf.Role.NAME }.map { it.text.trim() }
        assertTrue(names.drop(1).all { it == "MAYA (CONT'D)" })
    }

    @Test
    fun `revised pages only keeps the pages with changes and their numbers`() {
        val lines = (1..200).map { "Line $it." }
        val text = "Title: T\n\n" + lines.joinToString("\n\n")
        val changed = text.split('\n').indexOf("Line 150.")
        val pdf = ScreenplayPdf.export(text, ScreenplayPdf.Options(revision = ScreenplayPdf.Revision("Blue Revision", setOf(changed)), revisedPagesOnly = true)).decodeToString()
        assertEquals(1, Regex("/Type /Page /Parent").findAll(pdf).count())
        val page = ScreenplayPdf.pagesOf(text)[changed]
        assertTrue(pdf.contains("($page.) Tj"))
        assertTrue(pdf.contains("(Blue Revision) Tj"))
    }

    @Test
    fun `other alphabets embed the font, subset, with a map back to Unicode`() {
        val text = "INT. КВАРТИРА - ДЕНЬ\n\nΑλέξης enters. Łukasz waves.\n\n日本"
        assertTrue(ScreenplayPdf.needsFont(text))
        assertFalse(ScreenplayPdf.needsFont("Caf\u00e9 \u201Cfine\u201D \u2014 ok"))
        val bytes = ScreenplayPdf.export(text, ScreenplayPdf.Options(font = font))
        val pdf = bytes.decodeToString()
        assertTrue(bytes.all { it >= 0 })
        assertTrue(pdf.contains("/Subtype /Type0") && pdf.contains("/CIDFontType2") && pdf.contains("/FontFile2") && pdf.contains("/ToUnicode"))
        assertTrue(bytes.size < font.size) // only the glyphs used
        // Cyrillic К (U+041A) maps back from its glyph.
        val tt = TrueType(font)
        val k = tt.glyph(0x041A)
        assertTrue(k != 0)
        assertTrue(pdf.contains("<${k.toString(16).uppercase().padStart(4, '0')}> <041A>"))
        // Without a font (or with text Courier can print) nothing is embedded.
        assertFalse(ScreenplayPdf.export(text).decodeToString().contains("/Type0"))
        assertFalse(ScreenplayPdf.export("Plain.", ScreenplayPdf.Options(font = font)).decodeToString().contains("/Type0"))
    }

    @Test
    fun `the subset font is a readable TrueType file`() {
        val tt = TrueType(font)
        val glyphs = "Αλέξης".map { tt.glyph(it.code) }.toSet()
        val subset = TrueType(tt.subset(glyphs))
        assertEquals(tt.glyphCount, subset.glyphCount)
        assertEquals(1000, subset.unitsPerEm)
    }
}
