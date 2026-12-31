package dev.raven.core.settings

import dev.raven.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsSearchTest {
    private fun find(query: String, tv: Boolean, admin: Boolean = false) = SettingsSearch.find(query, tv, admin) { it.english() }

    @Test fun `names come first`() {
        assertEquals("Subtitle size", find("subtitle size", tv = true).first().title.english())
        assertEquals("Audio sync", find("audio sync", tv = false).first().title.english())
    }

    @Test fun `other words find it too`() {
        assertTrue(find("night mode", tv = true).any { it.place == SettingsPlace.SOUND })
        assertTrue(find("christmas", tv = true).any { it.place == SettingsPlace.DISPLAY_EFFECTS })
        assertTrue(find("atmos", tv = true).any { it.title.english() == "Lossless and object audio" })
        assertTrue(find("pip", tv = false).any { it.title.english() == "Picture-in-picture" })
    }

    @Test fun `only what this app has`() {
        assertTrue(find("refresh rate", tv = false).none { it.on == SettingsOn.TV })
        assertTrue(find("new episodes", tv = true).isEmpty())
        assertTrue(find("library health", tv = true).isEmpty())
        assertEquals("Library health", find("library health", tv = true, admin = true).first().title.english())
        // One page for both phone checks, found by its name and by the two old pages' names.
        assertEquals("Check with your phone", find("phone watches", tv = false).first().title.english())
        assertEquals("Check with your phone", find("audio sync check", tv = false).first().title.english())
        assertTrue(find("judder camera", tv = false).any { it.place == SettingsPlace.PHONE_CHECK })
        assertTrue(find("check with your phone", tv = true).isEmpty())
        assertTrue(find("phone watches", tv = true).isEmpty())
    }

    @Test fun `both lead to Customize, each to the pages it has`() {
        fun place(query: String, tv: Boolean) = find(query, tv).first().place
        assertEquals(SettingsPlace.CUSTOMIZE_INFORMATION_FINE, place("critic", tv = true))
        assertEquals(SettingsPlace.CUSTOMIZE_INFORMATION_FINE, place("critic", tv = false))
        assertEquals(SettingsPlace.CUSTOMIZE_TITLES, place("details pages", tv = true))
        assertEquals(SettingsPlace.CUSTOMIZE_TITLES, place("details pages", tv = false))
        assertEquals(SettingsPlace.CUSTOMIZE_LAYOUT_FINE, place("clock", tv = true))
        assertEquals(SettingsPlace.CUSTOMIZE_COLORS, place("true black", tv = true))
        assertEquals(SettingsPlace.CUSTOMIZE_COLORS, place("colors", tv = true))
        assertTrue(find("theme", tv = true).any { it.place == SettingsPlace.CUSTOMIZE_COLORS })
        assertEquals(SettingsPlace.CUSTOMIZE_COLORS, place("accent", tv = false))
        assertEquals(SettingsPlace.CUSTOMIZE_COLORS, place("true black", tv = false))
        assertEquals(SettingsPlace.CUSTOMIZE_ATMOSPHERE, place("atmosphere", tv = false))
        // One place each app can open: the phone has no layout parts.
        val phone = SettingsSearch.entries.filter { it.on != SettingsOn.TV }.map { it.place }.filter { it.name.startsWith("CUSTOMIZE") }.toSet()
        assertEquals(setOf(SettingsPlace.CUSTOMIZE, SettingsPlace.CUSTOMIZE_GUIDE, SettingsPlace.CUSTOMIZE_STYLE, SettingsPlace.CUSTOMIZE_COLORS, SettingsPlace.CUSTOMIZE_ROWS_FINE, SettingsPlace.CUSTOMIZE_INFORMATION_FINE, SettingsPlace.CUSTOMIZE_ATMOSPHERE, SettingsPlace.CUSTOMIZE_TITLES, SettingsPlace.CUSTOMIZE_TITLES_PARTS), phone)
    }

    @Test fun `every word typed must match`() {
        assertTrue(find("subtitle banana", tv = true).isEmpty())
        assertTrue(find("   ", tv = true).isEmpty())
    }
}
