package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Story
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FindReplaceTest {
    @Test
    fun `finds with and without case and whole words`() {
        val text = "Cat cat concat CAT."
        assertEquals(4, FindReplace.find(text, FindReplace.Query("cat")).size)
        assertEquals(listOf(4..6, 11..13), FindReplace.find(text, FindReplace.Query("cat", matchCase = true)))
        assertEquals(3, FindReplace.find(text, FindReplace.Query("cat", wholeWord = true)).size)
        assertEquals(emptyList<IntRange>(), FindReplace.find(text, FindReplace.Query("")))
    }

    @Test
    fun `scene markers are never found or replaced`() {
        val text = "INT. SCENE - DAY [[scene:abcd1234]]\n\nscene one."
        assertEquals(2, FindReplace.find(text, FindReplace.Query("scene")).size)
        val (out, n) = FindReplace.replaceAll(text, FindReplace.Query("scene"), "place")
        assertEquals(2, n)
        assertEquals("INT. place - DAY [[scene:abcd1234]]\n\nplace one.", out)
    }

    @Test
    fun `next and previous wrap around`() {
        val text = "a b a b a"
        val q = FindReplace.Query("a")
        assertEquals(4..4, FindReplace.next(text, q, 1))
        assertEquals(0..0, FindReplace.next(text, q, 9))
        assertEquals(4..4, FindReplace.previous(text, q, 8))
        assertEquals(8..8, FindReplace.previous(text, q, 0))
        assertNull(FindReplace.next(text, FindReplace.Query("z"), 0))
    }

    @Test
    fun `renaming a character changes cues, mentions and their list entry`() {
        val text = "Title: Maya's Story\n\nINT. MAYA'S ROOM - DAY [[scene:abcd1234]]\n\nMaya sits. MAYA stands. Mayan art.\n\nMAYA (V.O.)\nI'm Maya.\n\nBEN\nHi.\n\n@Maya ^\nBye.\n\nMAYAN\nNo."
        val story = Story().apply(Story.setEntry("e1", Story.CHARACTERS, "Maya", "The lead."), "u", "U", 1)
            .apply(Story.setEntry("e2", Story.CHARACTERS, "Ben", ""), "u", "U", 1)
        val r = FindReplace.renameCharacter(text, "Maya", "Jordan", story)
        assertEquals(
            "Title: Maya's Story\n\nINT. JORDAN'S ROOM - DAY [[scene:abcd1234]]\n\nJordan sits. JORDAN stands. Mayan art.\n\nJORDAN (V.O.)\nI'm Jordan.\n\nBEN\nHi.\n\n@JORDAN ^\nBye.\n\nMAYAN\nNo.",
            r.text,
        )
        assertEquals(2, r.cues)
        assertEquals(4, r.mentions)
        assertEquals(listOf(Story.setEntry("e1", Story.CHARACTERS, "Jordan", "The lead.")), r.story)
    }
}
