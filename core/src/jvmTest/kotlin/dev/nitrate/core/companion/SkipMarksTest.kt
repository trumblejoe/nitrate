package dev.nitrate.core.companion

import dev.nitrate.core.words.english
import dev.nitrate.core.jellyfin.JellyfinJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkipMarksTest {
    @Test fun theCompanionsAnswerIsRead() {
        // The Companion answers in the server's own JSON (PascalCase).
        val json = """
            {"Id":"0f5b3a0e-1c1d-4a5e-9a1b-2b3c4d5e6f70","Name":"Frontier Park","Year":2016,"Show":true,"Checking":false,"Off":false,
             "Seasons":[{"Number":1,"Name":"Season 1","Intros":{"Found":1,"None":1,"NotYet":0,"Missing":0,"Unreadable":0,"Rejected":0,"Alone":0,"Short":0},"Recaps":0,
               "Credits":{"Found":0,"NotYet":2},
               "Episodes":[{"Id":"e1","Season":1,"Number":2,"Name":"Chestnut","RuntimeMs":3600000,
                 "Intro":{"State":"none","StartMs":null,"EndMs":null,"Why":{"Code":"skip_no_shared_audio","English":"no sound shared","Args":["10"]}},"Recap":{"State":"none"},
                 "Credits":{"State":"notYet","Why":{"Code":"skip_waiting_credits","English":"waiting","Args":[]}},"Scenes":[{"CreditsStartMs":3500000,"SceneStartMs":3535000,"AfterCredits":false,"Spoken":true},{"CreditsStartMs":3560000,"SceneStartMs":3590000,"AfterCredits":true,"Spoken":false}],"Held":[{"Kind":"Intro","StartMs":612000,"EndMs":722000}],"Path":"/tv/F/x.mkv"}]}],
             "Film":null}
        """.trimIndent()
        val d = JellyfinJson.decodeFromString<SkipDetail>(json)
        val e = d.seasons.single().episodes.single()
        assertEquals("S1 E2 · Chestnut", SkipMarks.label(e).english())
        assertEquals("None", e.intro!!.words.english())
        assertEquals("no audio long enough for an intro (up to 2.5 min) shared with the neighbouring episodes in the first 10 min", e.intro!!.reason!!.english())
        assertEquals("Intro 10:12–12:02", e.held.single().words.english())
        assertEquals("1 of 2 · 1 none", d.seasons.single().intros.summary().english())
        assertEquals(listOf("Scene during the credits at 58:55 · spoken", "Scene after the credits at 59:50"), e.scenes.map { it.words.english() })
        assertNull(d.film)
    }

    @Test fun countsLeaveOutWhatCouldNeverHaveOne() {
        val c = SkipCounts(found = 41, none = 6, notYet = 3, missing = 1, short = 2, alone = 1)
        assertEquals(51, c.possible)
        assertEquals("41 of 51 · 6 none · 3 not read yet · Warning: 1 not on disk · 1 alone in a season", c.summary().english())
        assertEquals("✓ ", SkipMark(SkipMark.FOUND, 1_000, 61_000).mark)
        assertEquals("0:01–1:01", SkipMark(SkipMark.FOUND, 1_000, 61_000).words.english())
        assertEquals("⚠ ", SkipMark(SkipMark.MISSING).mark)
    }
}
