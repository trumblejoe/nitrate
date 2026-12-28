package dev.nitrate.core.writing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemotePointerTest {
    @Test fun movesAndStopsAtTheEdgeWithTheRestToScroll() {
        assertEquals(RemotePointer.Moved(60f, 50f, 0f, 0f), RemotePointer.move(50f, 50f, 10f, 0f, 100f, 100f))
        assertEquals(RemotePointer.Moved(50f, 99f, 0f, 11f), RemotePointer.move(50f, 90f, 0f, 20f, 100f, 100f))
        assertEquals(RemotePointer.Moved(0f, 50f, -5f, 0f), RemotePointer.move(5f, 50f, -10f, 0f, 100f, 100f))
    }

    @Test fun fasterWhileHeld() {
        assertTrue(RemotePointer.speed(0) < RemotePointer.speed(600))
        assertEquals(RemotePointer.speed(1_200), RemotePointer.speed(9_000))
    }

    @Test fun aRemoteThatSaysItIsAKeyboardIsFoundOutByItsOkButton() {
        val d = RemoteOrKeyboard()
        assertTrue(d.isKeyboard(1, saysKeyboard = true, okButton = false, letter = false))
        assertFalse(d.isKeyboard(1, saysKeyboard = true, okButton = true, letter = false))
        assertFalse(d.isKeyboard(1, saysKeyboard = true, okButton = false, letter = false))
        assertTrue(d.isKeyboard(2, saysKeyboard = false, okButton = false, letter = true))
        assertTrue(d.isKeyboard(2, saysKeyboard = false, okButton = false, letter = false))
        assertFalse(d.isKeyboard(3, saysKeyboard = false, okButton = false, letter = false))
    }
}
