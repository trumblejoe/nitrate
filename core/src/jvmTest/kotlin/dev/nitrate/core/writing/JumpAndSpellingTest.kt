package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Marks
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.bookmarks
import dev.nitrate.core.writing.story.references
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JumpAndSpellingTest {
    private val script = """
        INT. KITCHEN - DAY [[scene:aaaa1111]]

        Maya pours coffee.

        MAYA
        Morning.

        EXT. GARDEN - NIGHT #7A# [[scene:bbbb2222]]

        Ben waits by the gate.

        INT. KITCHEN - LATER [[scene:cccc3333]]

        The cup is empty.
    """.trimIndent()

    @Test
    fun `scenes are found by number, own number and words`() {
        val story = Story()
        val one = JumpTo.find(script, "1", story)
        assertEquals(JumpTo.Kind.SCENE, one.first().kind)
        assertEquals(0, one.first().offset)
        assertEquals(listOf(JumpTo.Kind.SCENE, JumpTo.Kind.PAGE, JumpTo.Kind.LINE), one.map { it.kind })
        val own = JumpTo.find(script, "7a", story).first()
        assertEquals("7A", own.number)
        assertEquals("EXT. GARDEN - NIGHT", own.label)
        // The second scene has its own number, so "2" isn't it (and there's no page 2); the third is "3".
        assertEquals(listOf(JumpTo.Kind.LINE), JumpTo.find(script, "2", story).map { it.kind })
        assertEquals(script.indexOf("INT. KITCHEN - LATER"), JumpTo.find(script, "3", story).first().offset)
        assertEquals(2, JumpTo.find(script, "kitchen", story).size)
        assertEquals(script.indexOf("Maya pours"), JumpTo.find(script, "line 3", story).single().offset)
        assertEquals(0, JumpTo.find(script, "p1", story).single().offset)
        assertTrue(JumpTo.find(script, "page 9", story).isEmpty())
    }

    @Test
    fun `bookmarks stay on their line as the script changes`() {
        val cursor = script.indexOf("Ben waits")
        val (scene, quote) = Marks.lineAt(script, cursor)!!
        assertEquals("bbbb2222", scene.id)
        val story = Story().apply(Marks.bookmark("b1", "The gate", scene.id!!, quote), "u", "U", 1)
        val b = story.bookmarks().single()
        val edited = script.replace("Maya pours coffee.", "Maya pours coffee.\n\nShe yawns.")
        assertEquals(edited.indexOf("Ben waits"), Marks.offsetOf(edited, b))
        // The line rewritten: the scene's start.
        val rewritten = script.replace("Ben waits by the gate.", "Ben leaves.")
        assertEquals(rewritten.indexOf("EXT. GARDEN"), Marks.offsetOf(rewritten, b))
        assertNull(Marks.offsetOf("INT. ELSEWHERE - DAY", b))
        assertEquals("The gate", JumpTo.find(edited, "", story).single().label)
        assertEquals("The gate", JumpTo.find(edited, "gate", story).first().label)
        assertNotNull(Marks.bookmarkAt(script, cursor, story))
        assertNull(Marks.bookmarkAt(script, script.indexOf("The cup"), story))
    }

    @Test
    fun `references keep the moment and the scene`() {
        val story = Story().apply(Marks.reference("r1", "item-1", "Heat", 3_723_000, "Lighting like this", "aaaa1111", "Sam"), "u", "Sam", 5)
        val r = story.references().single()
        assertEquals("item-1", r.itemId)
        assertEquals(3_723_000, r.positionMs)
        assertEquals("aaaa1111", r.sceneId)
        assertEquals("Lighting like this", r.note)
    }

    private val checker by lazy { SpellCheck.of(java.io.File("../app-core/src/commonMain/composeResources/files/spelling/en.txt").readText()) }

    @Test
    fun `spelling skips what a screenplay doesn't want flagged`() {
        val text = """
            Title: The Recieve

            INT. KITCHHEN - DAY [[scene:aaaa1111]]

            Maya's freind pours cofee. A DOORBELL rings. She's well-known, isn’t she? [[note: a mispeling here]]

            ZORBLAX (V.O.)
            Hello, Zorblax is teh name.
        """.trimIndent()
        val scenes = Outline.scenes(text)
        val learned = SpellCheck.learned(Story(), scenes)
        val wrong = checker.misspelled(text, learned).map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("freind", "cofee", "teh"), wrong)
        assertTrue("zorblax" in learned)
        // The writer's own words are known.
        assertEquals(listOf("freind", "teh"), checker.misspelled(text, learned + "cofee").map { text.substring(it.first, it.last + 1) })
    }

    @Test
    fun `suggestions are close and common first, in the word's case`() {
        assertEquals("friend", checker.suggestions("freind").first())
        assertEquals("Coffee", checker.suggestions("Cofee").first())
        assertEquals("the", checker.suggestions("teh").first())
        assertTrue(checker.suggestions("recieve").contains("receive"))
        assertTrue(checker.knows("Maya") || !checker.knows("Mayaa"))
        assertFalse(checker.knows("xqzt"))
        assertTrue(SpellCheck.distanceAtMost2("necesary", "necessary"))
        assertFalse(SpellCheck.distanceAtMost2("cat", "elephant"))
    }
}
