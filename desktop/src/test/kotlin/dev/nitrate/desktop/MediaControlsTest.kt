package dev.nitrate.desktop

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.mobile.ui.DesktopMediaControls
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaControlsTest {
    @Test
    fun `the overlay never shows an episode's name`() {
        val ep = MediaItem("e", "The Twist Revealed", ItemKind.EPISODE, seriesName = "The Night Reel", seasonNumber = 2, indexNumber = 5)
        val shown = DesktopMediaControls.shown(ep, playing = true, canNext = true)
        assertEquals("The Night Reel", shown.title)
        assertEquals("S2:E5", shown.subtitle)
        assertEquals("1999", DesktopMediaControls.shown(MediaItem("m", "Film", ItemKind.MOVIE, productionYear = 1999), playing = false, canNext = false).subtitle)
    }

    @Test
    fun `GUIDs are laid out as Windows reads them`() {
        val g = WindowsMediaControls.guid("99fa3ff4-1742-42a6-902e-087d41f965ec").getByteArray(0, 16)
        assertEquals(listOf(0xf4, 0x3f, 0xfa, 0x99, 0x42, 0x17, 0xa6, 0x42, 0x90, 0x2e, 0x08, 0x7d, 0x41, 0xf9, 0x65, 0xec), g.map { it.toInt() and 0xff })
    }

    @Test
    fun `nothing is set up off Windows`() {
        if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return
        assertNull(WindowsMediaControls.create { null })
    }
}
