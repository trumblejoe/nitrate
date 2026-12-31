package dev.raven.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavedLayoutsTest {
    private val wall = SavedLayout("a", "Wall", PageLooks.defaults(DisplayPrefs(tvArrangement = PageArrangement.STACKED, tvCardSpacing = CardSpacing.ROOMY), PageKeys.HOME))
    private val calm = SavedLayout("b", "calm", PageLooks.defaults(DisplayPrefs(tvArrangement = PageArrangement.STEADY, tvCaptionSize = CaptionSize.MINIMAL), PageKeys.HOME))
    private fun entries(vararg l: SavedLayout) = l.associate { SavedLayouts.entry(it.id) to SavedLayouts.encode(it) }

    @Test fun readsBackByNameAndPassesOverTheRest() {
        assertEquals(listOf(calm, wall), SavedLayouts.read(entries(wall, calm) + ("pages" to "[]") + (SavedLayouts.entry("x") to "not json")))
    }

    @Test fun sharedByEveryProfile() {
        assertEquals("mylayout:a", DisplayProfiles.scoped("tv", SavedLayouts.entry("a")))
    }

    @Test fun twoDevicesSavingAtOnceKeepBoth() {
        assertEquals(entries(wall, calm), DisplayProfiles.merge(emptyMap(), entries(wall), entries(calm)))
    }

    @Test fun aPageTakesItWholeAndShowsItsName() {
        val prefs = PageLooks.applyToPage(DisplayPrefs(), PageKeys.HOME, wall.look)
        assertEquals(wall, SavedLayouts.matching(listOf(calm, wall), PageLooks.resolved(prefs, PageKeys.HOME)))
        assertNull(SavedLayouts.matching(listOf(calm, wall), PageLooks.resolved(prefs, PageKeys.library("films"))), "other pages keep theirs")
        val everywhere = PageLooks.applyEverywhere(DisplayPrefs(), calm.look)
        assertEquals(calm, SavedLayouts.matching(listOf(calm, wall), PageLooks.resolved(everywhere, PageKeys.HOME)))
    }

    @Test fun namesMatchHoweverTheyAreTyped() {
        assertEquals(wall, SavedLayouts.named(listOf(calm, wall), " wall "))
        assertNull(SavedLayouts.named(listOf(calm, wall), "wall", except = "a"))
        assertTrue(SavedLayouts.read(emptyMap()).isEmpty())
    }
}
