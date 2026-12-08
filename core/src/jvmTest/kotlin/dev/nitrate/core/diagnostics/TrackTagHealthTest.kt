package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.contains
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.words.english
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words
import dev.nitrate.core.words.Words
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.playback.AccountLanguages
import dev.nitrate.core.playback.SubtitleFacts
import dev.nitrate.core.playback.TrackFacts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackTagHealthTest {
    private val runtime = 24 * 60_000L
    private fun audio(i: Int, lang: String, default: Boolean = false) = MediaStream(i, StreamKind.AUDIO, language = lang, isDefault = default)
    private fun sub(i: Int, lang: String, title: String? = null, default: Boolean = false, forced: Boolean = false) =
        MediaStream(i, StreamKind.SUBTITLE, language = lang, title = title, isDefault = default, isForced = forced)
    private fun full(i: Int) = SubtitleFacts(i, 320, 9 * 60_000L, 1f)
    private fun signs(i: Int) = SubtitleFacts(i, 40, 90_000L, 0.3f)
    private fun episode(n: Int, season: Int = 2) = MediaItem("e$season-$n", "The Secret Revealed $n", ItemKind.EPISODE, seriesId = "show", seriesName = "Harbour Lights", seasonNumber = season, indexNumber = n)
    private val show = MediaItem("show", "Harbour Lights", ItemKind.SERIES, originalLanguage = "ja")
    private val english = AccountLanguages("eng", "eng")

    private fun check(title: HealthTitle, facts: Map<String, TrackFacts>) = TrackTagHealth.findings(HealthScan(listOf(title), emptyList()), facts, english)

    @Test fun `tags that contradict contents are listed with what Nitrate does instead, never by episode name`() {
        val tracks = (5..7).map { n -> episode(n) to listOf(audio(1, "jpn", true), audio(2, "eng"), sub(3, "eng", "English", forced = true), sub(4, "eng", "Signs")) }
        val facts = (5..7).associate { n -> "e2-$n" to TrackFacts("e2-$n", runtime, listOf(full(3), signs(4))) }
        val found = check(HealthTitle(show, true, true, emptyList(), tracks), facts)
        val forced = found.single { it.check == HealthCheck.TRACK_TAGS }
        assertEquals("Full English subtitles tagged as forced", forced.detail)
        assertEquals("Nitrate treats the track as full subtitles", forced.instead)
        // Three episodes with the same problem read as one run, by number, not their names.
        assertEquals("Harbour Lights · S2 E5–E7", forced.label)
        assertTrue(found.none { "Secret" in it.label })
        // Fix tags sets each episode's full track to not forced; the run of episodes is fixed together.
        assertEquals(setOf("e2-5", "e2-6", "e2-7"), forced.tagFixes.keys)
        assertEquals(TagChange(3, forced = false, label = listOf(Words.plain("English"), words("subcontent_full")).joined()), forced.tagFixes.getValue("e2-6").single())
        assertEquals("Forced → not forced", forced.tagFixes.getValue("e2-6").single().describe.english())
        assertTrue(HealthFix.FIX_TAGS in forced.fixes)
    }

    @Test fun `full subtitles tagged forced are right when no audio is in their language`() {
        // Japanese audio only: every line needs translating, so the forced English track is shown with subtitles off.
        val tracks = listOf(episode(5) to listOf(audio(1, "jpn", true), sub(3, "eng", "English", forced = true)))
        val facts = mapOf("e2-5" to TrackFacts("e2-5", runtime, listOf(full(3))))
        assertTrue(check(HealthTitle(show, true, true, emptyList(), tracks), facts).none { it.check == HealthCheck.TRACK_TAGS })
        // With audio of unknown language, it may be English audio, so the tag is still questioned.
        val unknown = listOf(episode(5) to listOf(audio(1, "und", true), sub(3, "eng", "English", forced = true)))
        assertTrue(check(HealthTitle(show, true, true, emptyList(), unknown), facts).any { it.check == HealthCheck.TRACK_TAGS })
    }

    @Test fun `a signs track that holds every line in a dubbed release says a signs track would help`() {
        val tracks = listOf(episode(1) to listOf(audio(1, "jpn", true), audio(2, "eng"), sub(3, "eng", "Signs")))
        val found = check(HealthTitle(show, true, true, emptyList(), tracks), mapOf("e2-1" to TrackFacts("e2-1", runtime, listOf(full(3)))))
        val posing = found.single { it.check == HealthCheck.SIGNS_TRACK }
        assertEquals("The only English signs track contains the full dialogue", posing.detail)
        // A signs and songs track can be made from it.
        assertEquals(mapOf("e2-1" to 3), posing.signsFrom)
        assertTrue(HealthFix.MAKE_SIGNS in posing.fixes)
        // Japanese sound tagged default with no subtitles to show is listed too.
        assertTrue(found.any { it.detail.english() == "Japanese audio set as default with no subtitles enabled" })
    }

    @Test fun `episodes lacking the signs track others have are listed`() {
        val withSigns = episode(1) to listOf(audio(1, "jpn", true), audio(2, "eng"), sub(3, "eng", "Full"), sub(4, "eng", "Signs"))
        val without = episode(2) to listOf(audio(1, "jpn", true), audio(2, "eng"), sub(3, "eng", "Full"))
        val facts = mapOf("e2-1" to TrackFacts("e2-1", runtime, listOf(full(3), signs(4))), "e2-2" to TrackFacts("e2-2", runtime, listOf(full(3))))
        val found = check(HealthTitle(show, true, true, emptyList(), listOf(withSigns, without)), facts)
        val f = found.single { it.check == HealthCheck.SIGNS_TRACK }
        assertEquals("e2-2", f.item.id)
    }

    @Test fun `an English film's untagged foreign lines, foreign default sound, and unknown originals`() {
        val film = MediaItem("m", "The Long Road", ItemKind.MOVIE, productionYear = 2004, originalLanguage = "en")
        val filmTracks = listOf(film to listOf(audio(1, "eng", true), sub(3, "eng"), sub(4, "eng")))
        val filmFacts = mapOf("m" to TrackFacts("m", 120 * 60_000L, listOf(SubtitleFacts(3, 1400, 50 * 60_000L, 1f), SubtitleFacts(4, 14, 40_000, 0.2f))))
        val lines = check(HealthTitle(film, true, true, emptyList(), filmTracks), filmFacts).single()
        assertEquals("English foreign-language subtitles not tagged as forced", lines.detail)
        assertEquals("The Long Road (2004)", lines.label)

        val korean = MediaItem("k", "Night Market", ItemKind.MOVIE, originalLanguage = "ko")
        val kFacts = mapOf("k" to TrackFacts("k", 100 * 60_000L, listOf(SubtitleFacts(3, 1200, 40 * 60_000L, 1f))))
        val noSubs = check(HealthTitle(korean, true, true, emptyList(), listOf(korean to listOf(audio(1, "kor", true), audio(2, "eng"), sub(3, "eng")))), kFacts).single()
        assertEquals("Korean audio set as default with no subtitles enabled", noSubs.detail)

        val unknown = korean.copy(originalLanguage = null)
        val found = check(HealthTitle(unknown, true, true, emptyList(), listOf(unknown to listOf(audio(1, "kor", true), audio(2, "eng"), sub(3, "eng", default = true)))), emptyMap())
        assertEquals(HealthCheck.ORIGINAL_UNKNOWN, found.single().check)
    }
}
