package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalDraftTest {
    private val fountain = """
        Title: **THE LAST REEL**
        Credit: Written by
        Author: Sam Lee
        Draft date: 21 December 2026

        INT. BOOTH - NIGHT #1#

        Film *rattles* through the gate.

        MAYA (V.O.)
        (quietly)
        It's catching **fire**.

        BRICK
        Screw retirement.

        STEEL ^
        Screw retirement.

        > THE END <

        ===

        CUT TO:

        .FLASHBACK

        ~Lyrics here
    """.trimIndent()

    @Test
    fun `exports Final Draft paragraphs`() {
        val xml = FinalDraft.export(fountain).decodeToString()
        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("""<Paragraph Number="1" Type="Scene Heading"><Text>INT. BOOTH - NIGHT</Text></Paragraph>"""))
        assertTrue(xml.contains("""<Text>Film </Text><Text Style="Italic">rattles</Text><Text> through the gate.</Text>"""))
        assertTrue(xml.contains("""<Paragraph Type="Character"><Text>MAYA (V.O.)</Text></Paragraph>"""))
        assertTrue(xml.contains("""<Paragraph Type="Parenthetical"><Text>(quietly)</Text></Paragraph>"""))
        assertTrue(xml.contains("""<Text Style="Bold">fire</Text>"""))
        assertTrue(xml.contains("<DualDialogue>") && xml.indexOf("BRICK") > xml.indexOf("<DualDialogue>") && xml.indexOf("STEEL") < xml.indexOf("</DualDialogue>"))
        assertTrue(xml.contains("""<Paragraph Alignment="Center" Type="Action"><Text>THE END</Text></Paragraph>"""))
        assertTrue(xml.contains("""<Paragraph StartsNewPage="Yes" Type="Transition"><Text>CUT TO:</Text></Paragraph>"""))
        assertTrue(xml.contains("<TitlePage>") && xml.contains("<Text Style=\"Bold\">THE LAST REEL</Text>"))
        assertTrue(xml.contains("&apos;").not() && xml.contains("It's"))
    }

    @Test
    fun `a round trip keeps the script`() {
        val back = Scripts.importText(FinalDraft.export(fountain))
        val elements = Fountain.classify(back)
        val lines = back.split('\n')
        fun lineOf(e: Element, text: String) = lines.indices.any { elements[it] == e && lines[it].contains(text) }
        assertTrue(back, lineOf(Element.TITLE_PAGE, "Title: **THE LAST REEL**"))
        assertTrue(back, lineOf(Element.TITLE_PAGE, "Author: Sam Lee"))
        assertTrue(back, lineOf(Element.SCENE_HEADING, "INT. BOOTH - NIGHT #1#"))
        assertTrue(back, lineOf(Element.ACTION, "Film *rattles* through the gate."))
        assertTrue(back, lineOf(Element.CHARACTER, "MAYA (V.O.)"))
        assertTrue(back, lineOf(Element.PARENTHETICAL, "(quietly)"))
        assertTrue(back, lineOf(Element.DIALOGUE, "It's catching **fire**."))
        assertTrue(back, lineOf(Element.CHARACTER, "STEEL ^"))
        assertTrue(back, lineOf(Element.CENTERED, "THE END"))
        assertTrue(back, lineOf(Element.PAGE_BREAK, "==="))
        assertTrue(back, lineOf(Element.TRANSITION, "CUT TO:"))
        assertTrue(back, lineOf(Element.SCENE_HEADING, ".FLASHBACK"))
        assertTrue(back, lineOf(Element.LYRIC, "~Lyrics here"))
    }

    @Test
    fun `reads a file from Final Draft`() {
        val fdx = """
            <?xml version="1.0" encoding="UTF-8" standalone="no" ?>
            <FinalDraft DocumentType="Script" Template="No" Version="5">
              <Content>
                <Paragraph Type="Scene Heading"><SceneProperties Length="1"/><Text>INT. OFFICE - DAY</Text></Paragraph>
                <Paragraph Type="Action"><Text>A PHONE rings. </Text><Text Style="Bold+Underline">Loud.</Text></Paragraph>
                <Paragraph Type="Character"><Text>Jo</Text></Paragraph>
                <Paragraph Type="Dialogue"><Text>Hello &amp; goodbye.</Text></Paragraph>
                <Paragraph Type="Shot"><Text>CLOSE ON THE PHONE</Text></Paragraph>
                <Paragraph Type="Transition"><Text>SMASH CUT TO:</Text></Paragraph>
              </Content>
              <TitlePage><Content>
                <Paragraph Alignment="Center" Type="Action"><Text></Text></Paragraph>
                <Paragraph Alignment="Center" Type="Action"><Text>Ringing</Text></Paragraph>
                <Paragraph Alignment="Center" Type="Action"><Text>Written by</Text></Paragraph>
                <Paragraph Alignment="Center" Type="Action"><Text>Ana Ruiz</Text></Paragraph>
                <Paragraph Alignment="Left" Type="Action"><Text>ana@example.com</Text></Paragraph>
              </Content></TitlePage>
            </FinalDraft>
        """.trimIndent()
        val text = Scripts.importText(fdx.encodeToByteArray())
        assertEquals(
            """
            Title: Ringing
            Credit: Written by
            Author: Ana Ruiz
            Contact: ana@example.com

            INT. OFFICE - DAY

            A PHONE rings. **_Loud._**

            @Jo
            Hello & goodbye.

            !CLOSE ON THE PHONE

            SMASH CUT TO:
            """.trimIndent() + "\n",
            text,
        )
    }

    @Test
    fun `a revision marks its changed lines with Final Draft's revision set`() {
        val fountain = "INT. ROOM - DAY\n\nShe sits.\n\nMAYA\nHello there.\n\nHe stands."
        val xml = FinalDraft.export(fountain, ScreenplayPdf.Revision("Pink Revision", setOf(5), 0xF2A7C3)).decodeToString()
        assertTrue(xml.contains("<Revision Color=\"#F2F2A7A7C3C3\" FullRevision=\"FALSE\" ID=\"1\" Mark=\"*\" Name=\"Pink Revision\""))
        assertTrue(xml.contains("<Paragraph Type=\"Dialogue\"><Text RevisionID=\"1\">Hello there.</Text>"))
        assertTrue(xml.contains("<Paragraph Type=\"Action\"><Text>She sits.</Text>"))
        assertFalse(FinalDraft.export(fountain).decodeToString().contains("RevisionID"))
    }

    @Test
    fun `notes inside a line are left out`() {
        val xml = FinalDraft.export("He waits [[how long?]] here.\n\nBOB\n[[softer]]\nHello.\n").decodeToString()
        assertTrue(xml.contains("<Text>He waits here.</Text>"))
        assertTrue(!xml.contains("softer") && xml.contains("<Text>Hello.</Text>"))
    }
}
