package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaysOfWatchingTest {
    private val runtime = 24 * 60_000L

    private fun audio(i: Int, lang: String, title: String? = null, default: Boolean = false, channels: Int = 2) =
        MediaStream(i, StreamKind.AUDIO, language = lang, title = title, isDefault = default, channels = channels)

    private fun sub(i: Int, lang: String, title: String? = null, default: Boolean = false, forced: Boolean = false) =
        MediaStream(i, StreamKind.SUBTITLE, language = lang, title = title, fileTitle = title, isDefault = default, isForced = forced)

    private val fullFacts = { i: Int -> SubtitleFacts(i, lines = 320, spokenMs = 9 * 60_000L, spread = 1f, sounds = 0.01f) }
    private val signsFacts = { i: Int -> SubtitleFacts(i, lines = 40, spokenMs = 90_000L, spread = 0.3f) }
    private val hiFacts = { i: Int -> SubtitleFacts(i, lines = 380, spokenMs = 10 * 60_000L, spread = 1f, sounds = 0.2f) }

    /** An anime episode: Japanese original, English dub, English full and signs subtitles. */
    private fun anime(order: List<MediaStream>, facts: List<SubtitleFacts>) = Triple(
        MediaSource("s", "mkv", null, order),
        TrackFacts("e", runtime, facts),
        "ja",
    )

    private val english = AccountLanguages(audio = "eng", subtitle = "eng")

    private fun choose(source: MediaSource, facts: TrackFacts?, original: String?, choice: LanguageChoice? = null, starting: Pair<WayOfWatching, TrackStep>? = null, languages: AccountLanguages = english) =
        TrackChooser.choose(TrackInputs(source, choice, facts, original, starting, languages = languages))

    private fun way(w: WayOfWatching) = LanguageChoice(way = w, originalLanguage = "jpn", version = TrackMemory.VERSION)

    // ---- Track kinds from contents ----

    @Test fun `kinds come from what a track holds, its name only a second clue`() {
        val source = MediaSource("s", "mkv", null, listOf(
            sub(3, "eng", "Signs"), sub(4, "eng", "Dialogue"), sub(5, "eng", "English"), sub(6, "eng"), sub(7, "eng", "SDH"),
        ))
        val facts = TrackFacts("e", runtime, listOf(
            fullFacts(3), signsFacts(4), SubtitleFacts(5, lines = 1, spokenMs = 2000, spread = 0.1f), hiFacts(6), fullFacts(7),
        ))
        val kinds = TrackKinds.subtitles(source, facts, "ja")
        // A track named "Signs" that holds every line is full subtitles.
        assertEquals(SubtitleContent.FULL, kinds[3]!!.kind)
        assertEquals(SubtitleContent.SIGNS, kinds[4]!!.kind)
        assertEquals(SubtitleContent.EMPTY, kinds[5]!!.kind)
        assertEquals(SubtitleContent.HEARING_IMPAIRED, kinds[6]!!.kind)
        // "SDH" in the name doesn't make a track hearing-impaired when its lines say full.
        assertEquals(SubtitleContent.FULL, kinds[7]!!.kind)
        assertTrue(kinds.values.all { it.fromContents })
    }

    @Test fun `a few lines in the film's own language are foreign lines, in another language signs`() {
        val forcedEnglish = sub(3, "eng", "English")
        val few = SubtitleFacts(3, lines = 12, spokenMs = 40_000, spread = 0.2f)
        assertEquals(SubtitleContent.FOREIGN_LINES, TrackKinds.subtitle(forcedEnglish, few, 120 * 60_000L, "en").kind)
        assertEquals(SubtitleContent.SIGNS, TrackKinds.subtitle(forcedEnglish, few, 120 * 60_000L, "ja").kind)
    }

    @Test fun `without the Companion's readings kinds come from names and tags`() {
        val source = MediaSource("s", "mkv", null, listOf(sub(3, "eng", "Signs & Songs"), sub(4, "eng", "Full"), sub(5, "eng", "English SDH"), sub(6, "eng", forced = true)))
        val kinds = TrackKinds.subtitles(source, null, "ja")
        assertEquals(listOf(SubtitleContent.SIGNS, SubtitleContent.FULL, SubtitleContent.HEARING_IMPAIRED, SubtitleContent.SIGNS), listOf(3, 4, 5, 6).map { kinds[it]!!.kind })
        assertTrue(kinds.values.none { it.fromContents })
    }

    @Test fun `language codes match whatever their form`() {
        assertTrue(Languages.same("ja", "jpn"))
        assertTrue(Languages.same("fre", "fr-FR"))
        assertTrue(!Languages.same("und", "und"))
        assertNull(Languages.normal("und"))
    }

    // ---- The order of choice ----

    @Test fun `the person's pick wins, then trusted tags, then the server`() {
        val streams = listOf(audio(1, "eng", default = true), audio(2, "fre"), sub(3, "eng", default = true), sub(4, "fre"))
        val source = MediaSource("s", "mkv", null, streams, defaultAudioIndex = 2, defaultSubtitleIndex = 4, defaultsKnown = true)
        val facts = TrackFacts("m", runtime, listOf(fullFacts(3), fullFacts(4)))
        // No pick: the file's tags (they agree with the contents) before the server.
        val byTags = choose(source, facts, null)
        assertEquals(1 to 3, byTags.audioIndex to byTags.subtitleIndex)
        assertEquals(TrackStep.FLAGS, byTags.audioStep)
        // A pick for the title wins.
        val picked = choose(source, facts, null, LanguageChoice(audioLanguage = "fre", subtitlesOff = true, version = TrackMemory.VERSION))
        assertEquals(2 to -1, picked.audioIndex to picked.subtitleIndex)
        assertEquals(TrackStep.PICKED, picked.audioStep)
        // No tags at all: the server's choice.
        val untagged = MediaSource("s", "mkv", null, listOf(audio(1, "eng"), audio(2, "fre"), sub(3, "eng"), sub(4, "fre")), defaultAudioIndex = 2, defaultSubtitleIndex = 4, defaultsKnown = true)
        val byServer = choose(untagged, facts, null)
        assertEquals(2 to 4, byServer.audioIndex to byServer.subtitleIndex)
        assertEquals(TrackStep.SERVER, byServer.subtitleStep)
    }

    @Test fun `a forced tag on a full track and a default tag on an empty one are ignored`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "eng", default = true), sub(3, "eng", forced = true), sub(4, "eng", default = true)), defaultAudioIndex = 1, defaultSubtitleIndex = 3, defaultsKnown = true)
        val facts = TrackFacts("m", runtime, listOf(fullFacts(3), SubtitleFacts(4, lines = 0, spokenMs = 0, spread = 0f)))
        val d = choose(source, facts, "en")
        // Neither tag is trusted, and the server's pick (the "forced" full track) isn't shown either.
        assertEquals(-1, d.subtitleIndex)
        assertTrue(d.notes.any { "forced tag on #3 ignored" in it }, d.notes.toString())
        assertTrue(d.notes.any { "default tag on #4 ignored" in it }, d.notes.toString())
    }

    @Test fun `a forced full track is shown when no audio is in its language`() {
        // Japanese audio only: every line needs translating, so the forced English track starts on.
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "jpn", default = true), sub(3, "eng", forced = true)), defaultAudioIndex = 1, defaultSubtitleIndex = 3, defaultsKnown = true)
        val facts = TrackFacts("m", runtime, listOf(fullFacts(3)))
        val d = choose(source, facts, "ja")
        assertEquals(3, d.subtitleIndex)
        assertTrue(d.notes.any { "forced tag on #3 kept" in it }, d.notes.toString())
        // With English audio beside it, the tag goes back to being ignored.
        val dual = source.copy(streams = listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", forced = true)))
        assertTrue(choose(dual, facts, "ja").notes.any { "forced tag on #3 ignored" in it })
    }

    @Test fun `an English film's untagged foreign-lines track is shown with English sound`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "eng", default = true), sub(3, "eng"), sub(4, "eng")))
        val facts = TrackFacts("m", 120 * 60_000L, listOf(SubtitleFacts(3, 1400, 50 * 60_000L, 1f), SubtitleFacts(4, 14, 40_000, 0.2f)))
        val d = choose(source, facts, "en")
        assertEquals(4, d.subtitleIndex)
        assertEquals(TrackStep.FLAGS, d.subtitleStep)
    }

    // ---- Ways of watching, by kind, whatever the track order ----

    @Test fun `each way picks the same kinds in releases with different track orders`() {
        val a = anime(listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full")), listOf(signsFacts(3), fullFacts(4)))
        // Another release: dub first and tagged default, tracks named badly, the full track tagged forced.
        val b = anime(listOf(audio(1, "eng", default = true), audio(2, "jpn"), sub(3, "eng", "English", forced = true), sub(4, "eng", "Signs", default = true)), listOf(fullFacts(3), signsFacts(4)))
        fun pick(src: Triple<MediaSource, TrackFacts, String>, w: WayOfWatching) = choose(src.first, src.second, src.third, way(w)).let { it.audioIndex to it.subtitleIndex }
        assertEquals(1 to 4, pick(a, WayOfWatching.ORIGINAL_SUBTITLES))
        assertEquals(2 to 3, pick(b, WayOfWatching.ORIGINAL_SUBTITLES))
        assertEquals(2 to 3, pick(a, WayOfWatching.DUB_SIGNS))
        assertEquals(1 to 4, pick(b, WayOfWatching.DUB_SIGNS))
        assertEquals(2 to -1, pick(a, WayOfWatching.DUB))
        assertEquals(1 to -1, pick(b, WayOfWatching.DUB))
        assertEquals(TrackStep.WAY, choose(b.first, b.second, b.third, way(WayOfWatching.DUB_SIGNS)).subtitleStep)
    }

    @Test fun `a dub with no real signs track falls back to trusted tags, then the server`() {
        // The only "Signs" track holds every line: it counts as no signs track.
        val (source, facts, original) = anime(
            listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", "Signs", forced = true)), listOf(fullFacts(3)),
        )
        val d = choose(source.copy(defaultSubtitleIndex = -1, defaultsKnown = true), facts, original, way(WayOfWatching.DUB_SIGNS))
        assertEquals(2, d.audioIndex)
        assertEquals(-1, d.subtitleIndex)
        assertEquals(TrackStep.SERVER, d.subtitleStep)
        // A picked "signs" track from an earlier episode isn't used when this one's "signs" holds every line.
        val picked = way(WayOfWatching.DUB_SIGNS).copy(subtitleLanguage = "eng", subtitleForced = true, subtitleTitle = "Signs")
        assertEquals(-1, choose(source, facts, original, picked).subtitleIndex)
    }

    @Test fun `a show with one audio track offers no ways and keeps the picks by language`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "jpn", default = true), sub(3, "eng", default = true), sub(4, "spa")))
        assertEquals(emptyList(), WayOfWatching.offered(source, "ja", english))
        val d = choose(source, null, "ja", LanguageChoice(subtitleLanguage = "spa", way = WayOfWatching.DUB, version = TrackMemory.VERSION))
        assertEquals(4, d.subtitleIndex)
        assertEquals(TrackStep.PICKED, d.subtitleStep)
    }

    @Test fun `the original with no subtitles is offered only to those who speak it`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "kor"), audio(2, "eng")))
        assertTrue(WayOfWatching.ORIGINAL_ONLY !in WayOfWatching.offered(source, "ko", english))
        assertTrue(WayOfWatching.ORIGINAL_ONLY in WayOfWatching.offered(source, "ko", AccountLanguages(audio = "kor")))
    }

    @Test fun `hearing-impaired subtitles only when picked before`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", "SDH"), sub(4, "eng", "Full")), listOf(hiFacts(3), fullFacts(4)))
        assertEquals(4, choose(source, facts, original, way(WayOfWatching.ORIGINAL_SUBTITLES)).subtitleIndex)
        assertEquals(3, choose(source, facts, original, way(WayOfWatching.ORIGINAL_SUBTITLES).copy(subtitleTitle = "SDH")).subtitleIndex)
    }

    // ---- Starting points ----

    @Test fun `own history counts only from five shows watched the same way`() {
        fun shows(n: Int, w: WayOfWatching) = List(n) { LanguageChoice(way = w, originalLanguage = "jpn", version = TrackMemory.VERSION) }
        assertNull(StartingWays.own(shows(4, WayOfWatching.DUB), "ja"))
        assertEquals(WayOfWatching.DUB, StartingWays.own(shows(5, WayOfWatching.DUB), "ja"))
        assertNull(StartingWays.own(shows(5, WayOfWatching.DUB) + shows(5, WayOfWatching.ORIGINAL_SUBTITLES), "ja"))
        assertNull(StartingWays.own(shows(5, WayOfWatching.DUB), "ko"))
        // Below five: the household's starting point.
        val household = HouseholdWays(listOf(HouseholdWay("jpn", WayOfWatching.ORIGINAL_SUBTITLES)))
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES to TrackStep.HOUSEHOLD, StartingWays.starting(shows(4, WayOfWatching.DUB), household, "ja"))
        assertEquals(WayOfWatching.DUB to TrackStep.OWN_HISTORY, StartingWays.starting(shows(5, WayOfWatching.DUB), household, "ja"))
        assertNull(StartingWays.starting(emptyList(), null, "ja"))
    }

    @Test fun `the household starting point follows what people here choose`() {
        val set = HouseholdWay("jpn", WayOfWatching.ORIGINAL_SUBTITLES, mapOf(WayOfWatching.DUB to 2))
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES, set.starting)
        assertEquals(WayOfWatching.DUB, set.copy(people = mapOf(WayOfWatching.DUB to 3, WayOfWatching.ORIGINAL_SUBTITLES to 1)).starting)
        assertEquals(WayOfWatching.DUB_SIGNS, HouseholdWay("kor", people = mapOf(WayOfWatching.DUB_SIGNS to 1)).starting)
        assertNull(HouseholdWay("kor").starting)
        val ways = HouseholdWays(listOf(HouseholdWay("jpn"), HouseholdWay(HouseholdWays.OTHER, WayOfWatching.DUB)))
        assertEquals("jpn", ways.forLanguage("ja")!!.language)
        assertEquals(HouseholdWays.OTHER, ways.forLanguage("fr")!!.language)
    }

    @Test fun `a starting way applies before the file's tags, and a show's own way before it`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full", default = true)), listOf(signsFacts(3), fullFacts(4)))
        val start = WayOfWatching.DUB_SIGNS to TrackStep.HOUSEHOLD
        val d = choose(source, facts, original, starting = start)
        assertEquals(2 to 3, d.audioIndex to d.subtitleIndex)
        assertEquals(TrackStep.HOUSEHOLD, d.audioStep)
        val own = choose(source, facts, original, way(WayOfWatching.ORIGINAL_SUBTITLES), starting = start)
        assertEquals(1 to 4, own.audioIndex to own.subtitleIndex)
    }

    // ---- Changing tracks, labels and the log ----

    @Test fun `picks in the player say the way, or keep it when they don't`() {
        val jpn = audio(1, "jpn")
        val eng = audio(2, "eng")
        fun known(kind: SubtitleContent) = KnownSubtitle(sub(3, "eng"), kind, true)
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES, WayOfWatching.fromPicks(jpn, known(SubtitleContent.FULL), "ja"))
        assertEquals(WayOfWatching.DUB_SIGNS, WayOfWatching.fromPicks(eng, known(SubtitleContent.SIGNS), "ja"))
        assertEquals(WayOfWatching.DUB, WayOfWatching.fromPicks(eng, null, "ja"))
        assertEquals(WayOfWatching.ORIGINAL_ONLY, WayOfWatching.fromPicks(jpn, null, "ja"))
        // A dub with full subtitles doesn't say: the way stays.
        assertNull(WayOfWatching.fromPicks(eng, known(SubtitleContent.FULL), "ja"))
        val before = way(WayOfWatching.ORIGINAL_SUBTITLES)
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES, TrackMemory.withWay(before, null, "ja").way)
        assertEquals(WayOfWatching.DUB, TrackMemory.withWay(before, WayOfWatching.DUB, "ja").way)
    }

    @Test fun `the household's recommended way marks its tracks for everyone`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full")), listOf(signsFacts(3), fullFacts(4)))
        val household = HouseholdWays(listOf(HouseholdWay("jpn", WayOfWatching.ORIGINAL_SUBTITLES)))
        val inputs = TrackInputs(source, way(WayOfWatching.DUB), facts, original, languages = english)
        assertEquals(Recommended(WayOfWatching.ORIGINAL_SUBTITLES, 1, 4), TrackChooser.recommended(inputs, household))
        // Following the household (no admin choice) adds no label.
        assertEquals(Recommended(), TrackChooser.recommended(inputs, HouseholdWays(listOf(HouseholdWay("jpn")))))
    }

    @Test fun `the log says which step chose each track`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full")), listOf(signsFacts(3), fullFacts(4)))
        val d = choose(source, facts, original, way(WayOfWatching.DUB_SIGNS))
        val line = d.describe(source, TrackKinds.subtitles(source, facts, original))
        assertTrue("by the way of watching chosen for this show" in line, line)
        assertTrue("Signs and songs, read from its contents" in line, line)
        assertTrue("way of watching: Dubbed, with signs and songs" in line, line)
    }

    @Test fun `track lists name subtitles by kind and mark the recommended choice for screen readers too`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "English")), listOf(fullFacts(3), signsFacts(4)))
        val labels = TrackLabels(TrackKinds.subtitles(source, facts, original), original, recommendedAudio = 1, recommendedSubtitle = 3)
        val subs = source.subtitleChoices(labels)
        assertEquals(listOf("Off", "English · Full", "English · Signs and songs"), subs.map { it.title })
        assertTrue(subs.single { it.index == 3 }.recommended)
        val audio = source.audioChoices(labels)
        assertEquals(listOf(TrackMark.ORIGINAL), audio.single { it.index == 1 }.marks)
        assertTrue(audio.single { it.index == 1 }.recommended)
    }

    @Test fun `subtitles say what tells them apart - made by Nitrate, the file's own name, forced, external`() {
        val made = MediaStream(8, StreamKind.SUBTITLE, language = "eng", title = "Nitrate foreign lines", isForced = true, isExternal = true, codec = "srt")
        val streams = listOf(
            audio(1, "jpn"), audio(2, "eng"),
            sub(3, "eng", "English [Forced]", forced = true), sub(4, "spa", "Latin America"), sub(5, "spa", "Spanish"), sub(6, "eng", "English"), made,
        )
        val (source, read, original) = anime(streams, listOf(fullFacts(3), fullFacts(4), fullFacts(5), fullFacts(6)))
        // Nitrate's track is named before the Companion reads it (made today, read tonight).
        val facts = read.copy(made = listOf(MadeTrack(8, "foreign")))
        val subs = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original))
        fun of(i: Int) = subs.single { it.index == i }
        // A full track tagged forced is full, marked Forced as Jellyfin says, with the file's own name.
        assertEquals("English · Full", of(3).title)
        assertEquals(listOf(TrackMark.FORCED), of(3).marks)
        assertEquals("English [Forced]", of(3).name)
        // Two Spanish tracks are told apart by the file's names; a name that is only the language adds nothing.
        assertEquals("Latin America", of(4).name)
        assertNull(of(5).name)
        // The server's own name for a track with no title of its own ("English - Default - Forced - SUBRIP") is never shown as one.
        val untitled = source.copy(streams = source.streams + MediaStream(10, StreamKind.SUBTITLE, language = "eng", title = "English - Default - Forced - SUBRIP", isForced = true, codec = "subrip"))
        assertNull(untitled.subtitleChoices(TrackLabels(TrackKinds.subtitles(untitled, facts.copy(subtitles = facts.subtitles + fullFacts(10)), original), original)).single { it.index == 10 }.name)
        assertEquals(emptyList(), of(5).marks)
        assertEquals("English · Foreign lines only", of(8).title)
        assertEquals(listOf(TrackMark.MADE_BY_NITRATE, TrackMark.FORCED, TrackMark.EXTERNAL), of(8).marks)
        assertNull(of(8).name)
        assertEquals("SRT", of(8).format)
        // Once read, what a made track holds wins: a copy of the full track shows as one.
        val copy = facts.copy(subtitles = facts.subtitles + fullFacts(8))
        val read8 = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, copy, original), original)).single { it.index == 8 }
        assertEquals("English · Full", read8.title)
        assertEquals(listOf(TrackMark.MADE_BY_NITRATE, TrackMark.FORCED, TrackMark.EXTERNAL), read8.marks)
    }

    @Test fun `a kind guessed from a track's name says it hasn't been read`() {
        // Untitled, tagged forced, not read yet: a guess (it may hold every line), marked as one.
        val (source, _, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", forced = true), sub(4, "eng", "English (dub)")), emptyList())
        val unread = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, null, original), original, markUnread = true))
        assertEquals(listOf(TrackMark.NOT_READ, TrackMark.FORCED), unread.single { it.index == 3 }.marks)
        // Once read, what it holds decides, and the mark goes.
        val facts = TrackFacts("e", runtime, listOf(fullFacts(3), fullFacts(4)))
        val read = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original, markUnread = true)).single { it.index == 3 }
        assertEquals("English · Full", read.title)
        assertEquals(listOf(TrackMark.FORCED), read.marks)
    }

    @Test fun `audio lists mark commentary and audio description`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), audio(3, "eng", "Director's Commentary"), audio(4, "eng", "Audio Description")), emptyList())
        val audio = source.audioChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original))
        assertEquals(listOf(TrackMark.ORIGINAL), audio.single { it.index == 1 }.marks)
        assertEquals(listOf(TrackMark.COMMENTARY), audio.single { it.index == 3 }.marks)
        assertEquals(listOf(TrackMark.AUDIO_DESCRIPTION), audio.single { it.index == 4 }.marks)
    }

    @Test fun `forced subtitles taken from a picture track are named by their language until read`() {
        // An English forced track beside a Japanese show translates its signs.
        val made = MediaStream(9, StreamKind.SUBTITLE, language = "eng", title = "Nitrate forced subtitles", isForced = true, isExternal = true, codec = "PGSSUB")
        val (source, read, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), made), emptyList())
        val kinds = TrackKinds.subtitles(source, read.copy(made = listOf(MadeTrack(9, "forced", "fx9"))), original)
        assertEquals(SubtitleContent.SIGNS, kinds.getValue(9).kind)
        assertEquals("fx9", kinds.getValue(9).madeFix)
    }

    @Test fun `the admin page lists each language with counts of people, never names`() {
        val lines = HouseholdLines.lines(HouseholdWays(listOf(
            HouseholdWay("jpn", WayOfWatching.ORIGINAL_SUBTITLES, mapOf(WayOfWatching.ORIGINAL_SUBTITLES to 4, WayOfWatching.DUB to 1)),
            HouseholdWay("fra", people = mapOf(WayOfWatching.DUB to 1)),
        )))
        assertEquals(listOf("Japanese", "Korean", "French", "Other languages"), lines.map { it.name })
        assertEquals("Original with subtitles · chosen by 4 of 5 people in the household", lines[0].summary)
        assertEquals("Follows the household", lines[1].summary)
        assertEquals("Follows the household (currently Dubbed) · 1 person", lines[2].summary)
    }
}
