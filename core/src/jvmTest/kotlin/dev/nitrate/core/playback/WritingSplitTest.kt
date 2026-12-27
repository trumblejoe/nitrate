package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WritingSplitTest {
    @Test
    fun fixedChoicesAreKept() {
        assertTrue(WritingSplit.SIDE_BY_SIDE.sideBySide(400f, 800f, 16f / 9f))
        assertFalse(WritingSplit.STACKED.sideBySide(1280f, 800f, 16f / 9f))
    }

    @Test
    fun uprightPhoneStacks() {
        assertFalse(WritingSplit.AUTO.sideBySide(400f, 860f, 16f / 9f))
        assertFalse(WritingSplit.AUTO.sideBySide(400f, 860f, 4f / 3f))
    }

    @Test
    fun wideScreenPutsWideFilmsOnTopAndSquareOnesBeside() {
        // A landscape tablet: a 2.39:1 film keeps more picture across the top,
        // a 4:3 show more beside the pane.
        assertFalse(WritingSplit.AUTO.sideBySide(1280f, 800f, 2.39f))
        assertTrue(WritingSplit.AUTO.sideBySide(1280f, 800f, 4f / 3f))
    }

    @Test
    fun landscapePhoneGoesSideBySide() {
        assertTrue(WritingSplit.AUTO.sideBySide(860f, 400f, 16f / 9f))
    }

    @Test
    fun `the small picture is a column's when wide and a strip's when upright, never most of the screen`() {
        for ((w, h) in listOf(1280f to 800f, 891f to 411f, 1920f to 1080f, 700f to 500f)) SmallPicture.of(w, h).let {
            assertTrue(it.beside)
            assertTrue(it.width <= w * 0.36f, "$w: ${it.width}")
        }
        for ((w, h) in listOf(411f to 891f, 800f to 1280f, 360f to 300f)) SmallPicture.of(w, h).let {
            assertFalse(it.beside)
            assertTrue(it.width < w / 2)
        }
    }
}
