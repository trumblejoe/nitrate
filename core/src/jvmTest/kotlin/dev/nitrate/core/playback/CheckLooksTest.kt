package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The TV check's newer clips: AV1 film grain (a look) and HDR10+ (a picture). */
class CheckLooksTest {
    private fun seen(format: String, answer: Answer, title: String, decoder: String? = null) =
        format to SeenClip(answer, format, title, 1, decoder = decoder)

    @Test fun grainLeftOutOffersTheServer() {
        val advice = TvCheck.advice(mapOf(seen(TvCheck.FILM_GRAIN, Answer.NO, "AV1 film grain", "c2.mtk.av1.decoder")), caps(), PlaybackSettings()).single()
        assertTrue(advice.text.startsWith("AV1's film grain is not drawn here (hardware decoder)"), advice.text)
        assertEquals(SettingsChange.ConvertHere(TvCheck.AV1), advice.change)
        assertEquals("Server converts AV1", advice.changeLabel)
    }

    @Test fun grainDrawnOrAv1ConvertedSaysNothing() {
        assertTrue(TvCheck.advice(mapOf(seen(TvCheck.FILM_GRAIN, Answer.YES, "AV1 film grain")), caps(), PlaybackSettings()).isEmpty())
        val converted = PlaybackSettings(overrides = mapOf(TvCheck.AV1 to Override.NEVER))
        assertTrue(TvCheck.advice(mapOf(seen(TvCheck.FILM_GRAIN, Answer.NO, "AV1 film grain")), caps(), converted).isEmpty())
    }

    @Test fun hdr10WithoutHdr10PlusSaysWhereToLook() {
        val advice = TvCheck.advice(mapOf(seen("HDR10", Answer.YES, "HDR10 · 4K"), seen("HDR10Plus", Answer.NO, "HDR10+ · 4K")), caps(), PlaybackSettings())
        assertEquals("The TV showed HDR10 but not HDR10+: HDR10+ films play as HDR10 here. If the TV has HDR10+, check that its HDR10+ (or dynamic tone mapping) setting is on for this input.", advice.single().text)
    }

    @Test fun hdr10PlusShownThoughAndroidDoesntSaySo() {
        val advice = TvCheck.advice(mapOf(seen("HDR10Plus", Answer.YES, "HDR10+ · 4K")), caps(), PlaybackSettings()).single()
        assertEquals(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10Plus")), advice.change)
        assertTrue(advice.text.contains("HDR10+"), advice.text)
        assertTrue(TvCheck.showedHdr(mapOf(seen("HDR10Plus", Answer.YES, "HDR10+ · 4K"))))
    }
}
