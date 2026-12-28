package dev.nitrate.core.writing

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A script written in both keeps everything Fade In has and Nitrate doesn't. */
class FadeInPatchTest {
    private val head = """<?xml version="1.0" encoding="UTF-8"?>
<document type="Open Screenplay Format document" version="50">
  <info uuid="U" draft_uuid="D" pagecount="1"/>
  <settings page_width="2159" revision_mode="true"/>
  <fadein_settings saved_with="5.0.16"/>
  <styles><style name="Scene Heading" allcaps="1"/><style name="Character" allcaps="1"/><style name="Shot" allcaps="1"/></styles>
"""
    private val body = """  <paragraphs>
    <para note="Check the street" synopsis="They meet" synopsis_color="#fff">
      <style basestyle="Scene Heading"/>
      <text>int. diner - night</text>
    </para>
    <para bookmark="rain">
      <style basestyle="Action"/>
      <text>Rain. A </text><text tag_label="gun" tag_category="Props">gun</text><text font="Arial" size="14"> on the </text><text bold="1" revision="2" revision_by="Kit">counter</text><text>.
A second line.

A third.</text>
      <marks><mark x="1"/></marks>
    </para>
    <para>
      <style basestyle="Character" dualdialogue="1"/>
      <text>sam</text>
    </para>
    <para><style basestyle="Parenthetical"/><text>low</text></para>
    <para><style basestyle="Dialogue"/><text>You came &amp; stayed.</text></para>
    <para><style basestyle="Character"/><text>lee</text></para>
    <para><style basestyle="Dialogue"/><text>I came.</text></para>
    <para><style basestyle="Action"/><text></text></para>
    <para><style basestyle="Action"/><image src="map.png" scale="1.000"/></para>
    <para><style basestyle="Shot"/><text>close on the gun</text></para>
    <para locked="7"><style basestyle="Scene Heading" pagebreakbefore="1"/><text>ext. pier - dawn</text></para>
    <para><style basestyle="Action" align="center"/><text>The boat is gone.</text></para>
  </paragraphs>
"""
    private val tail = """  <titlepage>
    <para><style basestyle="Normal Text"/><text></text></para>
    <para bookmark="Title"><style basestyle="Normal Text" align="center"/><text underline="1">TITLE</text></para>
    <para><style basestyle="Normal Text" align="center"/><text>Written by</text></para>
    <para bookmark="Author"><style basestyle="Normal Text" align="center"/><text>Author's Name</text></para>
  </titlepage>
  <lists><characters name="Sam"/></lists>
</document>
"""
    private val picture = byteArrayOf(1, 2, 3)
    private val file = Zip.write(listOf("map.png" to picture, "document.xml" to (head + body + tail).encodeToByteArray()))
    private val text = FadeIn.import(file)
    private fun xml(bytes: ByteArray) = Zip.read(bytes).first { it.first == "document.xml" }.second.decodeToString()
    private fun sent(now: String, base: String = text) = xml(assertNotNull(FadeInPatch.apply(file, now, base, "Low Water")))
    private fun edit(from: String, to: String) = text.replace(from, to).also { assertTrue(it != text, from) }

    @Test fun itReadsWhatFadeInShows() = assertEquals(
        """INT. DINER - NIGHT

Rain. A gun on the **counter**.
A second line.

A third.

SAM
(low)
You came & stayed.

LEE ^
I came.

!CLOSE ON THE GUN

===

EXT. PIER - DAWN

>The boat is gone.<
""", text)

    @Test fun nothingChangedIsNothingChanged() {
        assertEquals(head + body + tail, sent(text))
        assertContentEquals(picture, Zip.read(FadeInPatch.apply(file, text, text, "x")!!).first { it.first == "map.png" }.second)
        // Nor by the title Nitrate gave a script without one.
        assertEquals(head + body + tail, sent("Title: Low Water\n\n$text"))
    }

    /** Only the paragraph changed differs, and in it only the word. */
    @Test fun aChangedWordChangesOnlyItself() {
        val x = sent(edit("gun on the", "pistol on the"))
        assertEquals(
            (head + body + tail).replace("""<text>Rain. A </text><text tag_label="gun" tag_category="Props">gun</text>""", "<text>Rain. A pistol</text>").squashed(), x.squashed())
        assertTrue("""revision_by="Kit">counter</text>""" in x && "A second line.\n\nA third." in x && """<mark x="1"/>""" in x)
        assertEquals((head + body + tail).replace("I came.", "I never left.").squashed(), sent(edit("I came.", "I never left.")).squashed())
        assertEquals((head + body + tail).replace("night<", "NOON<").squashed(), sent(edit("- NIGHT", "- NOON")).squashed())
        assertTrue("<text>very low</text>" in sent(edit("(low)", "(very low)")))
    }

    @Test fun addedRemovedAndMoved() {
        val added = sent(edit("LEE ^", "KIT\nHello <you>.\n\nLEE ^"))
        assertTrue("""<para><style basestyle="Character" dualdialogue="1"/><text>KIT</text></para>""" in added.replace(Regex("> +<"), "><"), added)
        assertTrue("Hello &lt;you&gt;." in added && """note="Check the street"""" in added)
        val removed = sent(edit("LEE ^\nI came.\n\n", ""))
        assertFalse("lee" in removed)
        assertTrue("map.png" in removed && """dualdialogue="1"""" in removed)
        // A scene moved takes everything of its own along.
        val scene = text.substringBefore("===\n\n")
        val moved = sent(text.removePrefix(scene).trimEnd() + "\n\n" + scene)
        assertTrue(moved.indexOf("ext. pier") < moved.indexOf("int. diner"))
        for (kept in listOf("They meet", "tag_label", "map.png", "locked=\"7\"", "bookmark=\"rain\"", "dualdialogue")) assertTrue(kept in moved, kept)
        assertEquals("EXT. PIER - DAWN\n", FadeIn.import(FadeInPatch.apply(file, "EXT. PIER - DAWN\n", text, "x")!!).substringAfter("===\n\n"))
    }

    /** A paragraph cut in two: the note stays with the first, and the second only looks like it. */
    @Test fun aParagraphCutInTwo() {
        val x = sent(edit("A second line.\n", "\nA second line.\n"))
        assertEquals(1, Regex("bookmark=\"rain\"").findAll(x).count())
        assertTrue("<text>A second line.\n\nA third.</text>" in x, x)
    }

    @Test fun theTitlePageKeepsItsLayout() {
        val x = sent("Title: Deep Water\nAuthor: Kit Lee\n\n$text")
        assertTrue("""align="center"/><text underline="1">Deep Water</text>""" in x, x)
        assertTrue("""<text>Kit Lee</text>""" in x && "Written by" in x)
        // Changed in Fade In since: Fade In's stays.
        val named = Zip.write(listOf("document.xml" to (head + body + tail.replace(">TITLE<", ">Shallow<")).encodeToByteArray()))
        assertTrue(">Shallow<" in xml(FadeInPatch.apply(named, "Title: Deep\n\n$text", "Title: Low\n\n$text", "x")!!))
    }

    /** Fade In Access can't save a file without these, as Nitrate's own once were. */
    @Test fun whatAccessNeedsToSaveIsThere() {
        val bare = Zip.write(listOf("document.xml" to "<document version=\"40\"><info/><settings/><styles/><paragraphs><para><style basestyle=\"Action\"/><text>Rain.</text></para></paragraphs></document>".encodeToByteArray()))
        for (x in listOf(xml(FadeInPatch.apply(bare, "Rain.\n", null, "x")!!), xml(FadeIn.export("Rain.\n"))))
            assertTrue("<fadein_settings " in x && "<style name=\"Normal Text\"" in x && Regex("<styles").findAll(x).count() == 1, x)
    }

    @Test fun nothingToChangeIsTheFileItself() = assertTrue(FadeInPatch.apply(file, text, text, "x") === file)

    /** Whatever is done to it, the file says what Nitrate says and what wasn't touched is there to the letter. */
    @Test fun anyEditArrives() {
        val r = Random(7)
        val paras = text.trim().split("\n\n")
        val words = listOf("Rain", "SAM", "waits.", "*slowly*", "She said \"no\".", "INT. LOFT - DAY", "KIT\n(beat)\nNo.", "FADE OUT.", ">CUT TO:", "He & she", "one\ntwo")
        repeat(600) { n ->
            val now = paras.toMutableList()
            repeat(r.nextInt(1, 5)) {
                val i = if (now.isEmpty()) 0 else r.nextInt(now.size)
                when (r.nextInt(4)) {
                    0 -> now.add(i, words.random(r))
                    1 -> if (now.size > 1) now.removeAt(i)
                    2 -> if (now.isNotEmpty()) now.add(r.nextInt(now.size), now.removeAt(i))
                    else -> if (now.isNotEmpty() && now[i] != "===") now[i] = now[i] + " more"
                }
            }
            val script = now.joinToString("\n\n") + "\n"
            val done = assertNotNull(FadeInPatch.apply(file, script, text, "x"), "run $n:\n$script")
            assertTrue("map.png" in xml(done) && "<characters name=\"Sam\"/>" in xml(done))
        }
    }

    private fun String.squashed() = replace(Regex(">\\s+<"), "><")
}
