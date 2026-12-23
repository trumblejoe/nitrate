package dev.nitrate.core.setup

import dev.nitrate.core.look.AppTheme
import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.Styles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupLookTest {
    @Test fun `someone new is asked, with today's look marked`() {
        listOf(true, false).forEach { tv ->
            assertEquals(AppStyle.GLASS, SetupLook.current(DisplayPrefs(), tv))
            assertTrue(SetupLook.shouldAsk(DisplayPrefs(), tv))
            assertEquals(SetupLook.RECOMMENDED, SetupLook.styles(DisplayPrefs(), tv))
        }
    }

    @Test fun `a look chosen on another device isn't asked about again`() {
        val picked = Styles.pick(DisplayPrefs(), AppStyle.VELVET)
        assertFalse(SetupLook.shouldAsk(picked, tv = true))
        assertFalse(SetupLook.shouldAsk(DisplayPrefs().withEasyMode(true), tv = true))
        val own = DisplayPrefs(appTheme = AppTheme.PAPER)
        assertNull(SetupLook.current(own, tv = true))
        assertFalse(SetupLook.shouldAsk(own, tv = true))
        // Setting the device up again asks, with the one in use among those shown.
        assertTrue(SetupLook.shouldAsk(own, tv = true, again = true))
        assertTrue(SetupLook.shouldAsk(picked, tv = true, again = true))
        assertEquals(SetupLook.RECOMMENDED + AppStyle.VELVET, SetupLook.styles(picked, tv = true))
    }

    @Test fun `subtitles are asked once a device, spoilers once a user`() {
        val style = dev.nitrate.core.playback.SubtitleStyle()
        assertTrue(SetupQuestions.subtitles(style))
        assertFalse(SetupQuestions.subtitles(style.copy(scale = 1.5f)))
        assertTrue(SetupQuestions.subtitles(style.copy(scale = 1.5f), again = true))
        assertTrue(SetupQuestions.spoilers(DisplayPrefs()))
        // "Show everything" is an answer too; one turned on in Settings needs no question.
        assertFalse(SetupQuestions.spoilers(DisplayPrefs(spoilersAsked = true)))
        assertFalse(SetupQuestions.spoilers(DisplayPrefs(hideSpoilers = true)))
        assertTrue(SetupQuestions.spoilers(DisplayPrefs(spoilersAsked = true), again = true))
        assertEquals(
            listOf(SetupStep.LOOK, SetupStep.SUBTITLES, SetupStep.SPOILERS, SetupStep.WIRING, SetupStep.DONE),
            FirstRunSetup.steps(SetupFacts(tv = true, profilesToAsk = false, backupsOffered = false, askSound = false, menuSuggestions = false, wiring = true, askLook = true, askSubtitles = true, askSpoilers = true)),
        )
    }

    @Test fun `asked after copying settings, before what's connected, on every device`() {
        val facts = SetupFacts(tv = true, profilesToAsk = true, backupsOffered = true, askSound = true, menuSuggestions = true, wiring = true, askLook = true)
        assertEquals(
            listOf(SetupStep.PROFILE, SetupStep.COPY_SETTINGS, SetupStep.LOOK, SetupStep.WIRING, SetupStep.SOUND, SetupStep.MENU, SetupStep.DONE),
            FirstRunSetup.steps(facts),
        )
        assertTrue(SetupStep.LOOK in FirstRunSetup.steps(facts.copy(tv = false)))
        assertFalse(SetupStep.LOOK in FirstRunSetup.steps(facts.copy(askLook = false)))
    }
}
