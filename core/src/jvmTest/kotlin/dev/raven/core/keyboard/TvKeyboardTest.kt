package dev.raven.core.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvKeyboardTest {
    private fun typed(kind: KeyboardKind) = KeyPage.entries.flatMap { p -> Shift.entries.flatMap { s -> TvKeyboard.rows(kind, p, s).flatten() } }
        .filterIsInstance<TvKey.Type>().map { it.text }.toSet()

    @Test fun everyRowFillsTheColumnsAndEveryPageKeepsTheKeysPlaces() {
        for (kind in KeyboardKind.entries) {
            for (page in KeyPage.entries) TvKeyboard.rows(kind, page).forEachIndexed { i, row -> assertEquals(TvKeyboard.COLUMNS, row.map { it.width }.sum(), "$kind $page row $i") }
            assertEquals(1, KeyPage.entries.map { p -> TvKeyboard.rows(kind, p).map { r -> r.map { it.width } } }.toSet().size, "$kind")
        }
        assertEquals(1, listOf(KeyPage.LETTERS, KeyPage.SYMBOLS).map { p -> TvKeyboard.strip(p).map { it.width } }.toSet().size)
    }

    @Test fun startsInTheMiddleOfTheLetters() =
        assertEquals(TvKey.Type("g"), TvKeyboard.rows(KeyboardKind.TEXT, KeyPage.LETTERS)[TvKeyboard.START_ROW][TvKeyboard.START_KEY])

    /** A password may hold any character of a plain keyboard. */
    @Test fun aPasswordCanBeAnything() {
        val keys = typed(KeyboardKind.PASSWORD)
        assertEquals(emptyList(), (33..126).map { it.toChar().toString() }.filter { it !in keys })
        assertTrue(TvKeyboard.rows(KeyboardKind.PASSWORD, KeyPage.LETTERS).flatten().any { it is TvKey.Show })
    }

    @Test fun anAddressHasItsMarksBesideTheLetters() {
        val keys = TvKeyboard.rows(KeyboardKind.ADDRESS, KeyPage.LETTERS).flatten().filterIsInstance<TvKey.Type>().map { it.text }
        assertTrue(keys.containsAll(listOf("http://", "https://", ":", "/", ".", "-", "0", "9")))
    }

    @Test fun everyCapitalIsOneCharacter() = assertTrue(typed(KeyboardKind.TEXT).all { it.length == 1 })

    @Test fun typesAndDeletesAtTheCaret() {
        val t = Typed("Ravn").left().insert("e")
        assertEquals(Typed("Raven", 4), t)
        assertEquals(Typed("Ravn", 3), t.delete())
        assertEquals(Typed("", 0), Typed("").delete().left().right())
        assertEquals(Typed("a"), Typed("a🙂").delete())
        assertEquals(1, Typed("a🙂").left().caret)
    }

    @Test fun followsWhatThePageKept() {
        assertEquals(Typed("abc", 1), Typed("abcd", 1).became("abc"))
        assertEquals(Typed("abc", 3), Typed("abcd").became("abc"))
        assertEquals(Typed("typed elsewhere"), Typed("abc", 1).became("typed elsewhere"))
    }

    @Test fun capitalsByThemselves() {
        assertTrue(Capitals.WORDS.dueAfter("") && Capitals.WORDS.dueAfter("Film ") && !Capitals.WORDS.dueAfter("Fi"))
        assertTrue(Capitals.SENTENCES.dueAfter("Yes. ") && !Capitals.SENTENCES.dueAfter("Yes "))
        assertTrue(!Capitals.NONE.dueAfter(""))
        assertEquals(Shift.OFF, Shift.ONCE.used())
        assertEquals(Shift.LOCKED, Shift.LOCKED.used())
    }
}
