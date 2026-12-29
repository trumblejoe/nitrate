package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.StreamKind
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

    private fun choose(source: MediaSource, facts: TrackFacts?, original: String?, choice: LanguageChoice? = null, languages: AccountLanguages = english) =
        TrackChooser.choose(TrackInputs(source, choice, facts, original, languages = languages))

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

    @Test fun `the person's pick wins, then trusted tags, then the server's audio`() {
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
        // No tags at all: the server's audio, and no subtitles (Jellyfin's Default mode goes by tags too).
        val untagged = MediaSource("s", "mkv", null, listOf(audio(1, "eng"), audio(2, "fre"), sub(3, "eng"), sub(4, "fre")), defaultAudioIndex = 2, defaultSubtitleIndex = 4, defaultsKnown = true)
        val byServer = choose(untagged, facts, null)
        assertEquals(2 to -1, byServer.audioIndex to byServer.subtitleIndex)
        assertEquals(TrackStep.SERVER, byServer.audioStep)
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

    @Test fun `a forced track of one or two lines isn't empty and is shown`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "eng", default = true), sub(3, "eng"), sub(4, "eng", forced = true)))
        fun facts(lines: Int) = TrackFacts("e", runtime, listOf(fullFacts(3), SubtitleFacts(4, lines, spokenMs = lines * 2000L, spread = if (lines > 0) 0.1f else 0f)))
        for (lines in 1..2) {
            assertEquals(SubtitleContent.FOREIGN_LINES, TrackKinds.subtitles(source, facts(lines), "en")[4]!!.kind)
            for (mode in listOf(SubtitleMode.DEFAULT, SubtitleMode.SMART, SubtitleMode.ONLY_FORCED)) {
                assertEquals(4, choose(source, facts(lines), "en", languages = english.copy(subtitleMode = mode)).subtitleIndex, "$lines lines, $mode")
            }
        }
        // With no lines at all it is empty, whatever its tag says.
        assertEquals(SubtitleContent.EMPTY, TrackKinds.subtitles(source, facts(0), "en")[4]!!.kind)
        assertEquals(-1, choose(source, facts(0), "en").subtitleIndex)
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
        assertEquals(2 to 3, pick(a, WayOfWatching.DUB))
        assertEquals(1 to 4, pick(b, WayOfWatching.DUB))
        assertEquals(TrackStep.WAY, choose(b.first, b.second, b.third, way(WayOfWatching.DUB)).subtitleStep)
    }

    @Test fun `a dub whose only short-named track holds every line shows none`() {
        // The only "Signs" track holds every line: it counts as no signs track.
        val (source, facts, original) = anime(
            listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", "Signs", forced = true)), listOf(fullFacts(3)),
        )
        val d = choose(source.copy(defaultSubtitleIndex = -1, defaultsKnown = true), facts, original, way(WayOfWatching.DUB))
        assertEquals(2, d.audioIndex)
        assertEquals(-1, d.subtitleIndex)
        // A picked "signs" track from an earlier episode isn't used when this one's "signs" holds every line.
        val picked = way(WayOfWatching.DUB).copy(subtitleLanguage = "eng", subtitleForced = true, subtitleTitle = "Signs")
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

    // ---- Changing tracks, labels and the log ----

    @Test fun `picks in the player say the way, or keep it when they don't`() {
        val jpn = audio(1, "jpn")
        val eng = audio(2, "eng")
        fun known(kind: SubtitleContent) = KnownSubtitle(sub(3, "eng"), kind, true)
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES, WayOfWatching.fromPicks(jpn, known(SubtitleContent.FULL), "ja"))
        assertEquals(WayOfWatching.DUB, WayOfWatching.fromPicks(eng, known(SubtitleContent.SIGNS), "ja"))
        assertEquals(WayOfWatching.DUB, WayOfWatching.fromPicks(eng, null, "ja"))
        assertEquals(WayOfWatching.ORIGINAL_ONLY, WayOfWatching.fromPicks(jpn, null, "ja"))
        // A dub with full subtitles doesn't say: the way stays.
        assertNull(WayOfWatching.fromPicks(eng, known(SubtitleContent.FULL), "ja"))
        val before = way(WayOfWatching.ORIGINAL_SUBTITLES)
        assertEquals(WayOfWatching.ORIGINAL_SUBTITLES, TrackMemory.withWay(before, null, "ja").way)
        assertEquals(WayOfWatching.DUB, TrackMemory.withWay(before, WayOfWatching.DUB, "ja").way)
    }

    @Test fun `the log says which step chose each track`() {
        val (source, facts, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full")), listOf(signsFacts(3), fullFacts(4)))
        val d = choose(source, facts, original, way(WayOfWatching.DUB))
        val line = d.describe(source, TrackKinds.subtitles(source, facts, original))
        assertTrue("by the way of watching chosen for this show" in line, line)
        assertTrue("SIGNS, read from its contents" in line, line)
        assertTrue("way of watching: DUB" in line, line)
    }

    @Test fun `the dub shows any short track in its language, signs or foreign lines alike, unless subtitles were turned off`() {
        // "English (forced)" isn't tagged forced, and its contents can't say signs from foreign lines.
        val (source, facts, original) = anime(listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", forced = true), sub(4, "eng", "English (forced)")), listOf(fullFacts(3), signsFacts(4)))
        val d = choose(source, facts, original, way(WayOfWatching.DUB))
        assertEquals(2 to 4, d.audioIndex to d.subtitleIndex)
        // A dub with signs and songs chosen before the two dubbed ways became one is the dub.
        assertEquals(4, choose(source, facts, original, way(WayOfWatching.DUB_SIGNS)).subtitleIndex)
        assertEquals(listOf(WayOfWatching.ORIGINAL_SUBTITLES, WayOfWatching.DUB), WayOfWatching.offered(source, original, english))
        // The short track itself turned off in the player: off from then on.
        assertEquals(-1, choose(source, facts, original, way(WayOfWatching.DUB).copy(subtitlesOff = true, forcedOff = true)).subtitleIndex)
        // Full subtitles turned off: the short track still shows.
        assertEquals(4, choose(source, facts, original, way(WayOfWatching.DUB).copy(subtitlesOff = true)).subtitleIndex)
        // With no choice made, English audio from the settings: the Default mode shows it too (short, in the audio's language).
        val settings = choose(source, facts, original, languages = english.copy(playDefaultAudio = false))
        assertEquals(2 to 4, settings.audioIndex to settings.subtitleIndex)
    }

    @Test fun `subtitles turned off for a show still show a later episode's forced track, unless a forced one was turned off`() {
        val before = listOf(audio(1, "eng", default = true), sub(3, "eng", "Full"))
        val off = TrackMemory.remember(StreamKind.SUBTITLE, before, -1, null)
        val next = MediaSource("s2", "mkv", null, listOf(audio(1, "eng", default = true), sub(3, "eng", "Full", default = true), sub(4, "eng", forced = true), sub(5, "spa", forced = true)))
        val facts = TrackFacts("e2", runtime, listOf(fullFacts(3), signsFacts(4), signsFacts(5)))
        // Read by the Companion or known only by its tag, in every mode but None.
        for (read in listOf(facts, null)) for (mode in SubtitleMode.entries) {
            val d = choose(next, read, "en", off, english.copy(subtitleMode = mode))
            assertEquals(if (mode == SubtitleMode.NONE) -1 else 4, d.subtitleIndex, "$mode, read: ${read != null}")
            assertEquals(TrackStep.PICKED, d.subtitleStep)
        }
        // No forced track in the audio's language, or one that holds every line: off, never the full track.
        assertEquals(-1, choose(next.copy(streams = next.streams.filterNot { it.index == 4 }), facts, "en", off).subtitleIndex)
        assertEquals(-1, choose(next, facts.copy(subtitles = listOf(fullFacts(3), fullFacts(4))), "en", off).subtitleIndex)
        // The original in a language with only full subtitles in theirs: turned off stays off.
        val foreign = MediaSource("s3", "mkv", null, listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", forced = true)))
        assertEquals(-1, choose(foreign, TrackFacts("e3", runtime, listOf(fullFacts(3))), "ja", off, english.copy(subtitleMode = SubtitleMode.SMART)).subtitleIndex)
        // The forced track itself turned off: none from then on, full subtitles on and off again included, until one is picked.
        val none = TrackMemory.remember(StreamKind.SUBTITLE, next.streams, -1, off, shortBefore = true)
        assertEquals(-1, choose(next, facts, "en", none).subtitleIndex)
        val again = TrackMemory.remember(StreamKind.SUBTITLE, next.streams, -1, TrackMemory.remember(StreamKind.SUBTITLE, next.streams, 3, none))
        assertEquals(-1, choose(next, facts, "en", again).subtitleIndex)
        val wanted = TrackMemory.remember(StreamKind.SUBTITLE, next.streams, 4, none, shortNow = true)
        val fullThenOff = TrackMemory.remember(StreamKind.SUBTITLE, next.streams, -1, TrackMemory.remember(StreamKind.SUBTITLE, next.streams, 3, wanted))
        assertEquals(4, choose(next, facts, "en", fullThenOff).subtitleIndex)
    }

    // ---- This person's Jellyfin playback settings ----

    @Test fun `the preferred audio language comes before the file's default unless Jellyfin plays the default regardless`() {
        // Japanese marked default by the encoder, English preferred.
        val (source, facts, original) = anime(listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", "Signs"), sub(4, "eng", "Full")), listOf(signsFacts(3), fullFacts(4)))
        val preferEnglish = english.copy(playDefaultAudio = false)
        val d = choose(source, facts, original, languages = preferEnglish)
        assertEquals(2, d.audioIndex)
        assertEquals(TrackStep.SETTINGS, d.audioStep)
        // Jellyfin's default: the file's default audio whatever its language.
        assertEquals(1, choose(source, facts, original).audioIndex)
        // The person's own choice for the show wins over both.
        assertEquals(1, choose(source, facts, original, way(WayOfWatching.ORIGINAL_SUBTITLES), preferEnglish).audioIndex)
    }

    @Test fun `subtitle modes go by what each track holds`() {
        // An untitled English track tagged forced that holds every line, a real signs track, and full subtitles.
        val (source, facts, original) = anime(listOf(audio(1, "jpn", default = true), audio(2, "eng"), sub(3, "eng", forced = true), sub(4, "eng", "Signs"), sub(5, "eng", "Full")), listOf(fullFacts(3), signsFacts(4), fullFacts(5)))
        fun mode(m: SubtitleMode, audioDefault: Boolean = true) = choose(source, facts, original, languages = english.copy(subtitleMode = m, playDefaultAudio = audioDefault))
        // Smart, with Japanese audio: full English subtitles; with English audio: only the signs.
        assertTrue(mode(SubtitleMode.SMART).subtitleIndex in setOf(3, 5))
        assertEquals(4, mode(SubtitleMode.SMART, audioDefault = false).subtitleIndex)
        assertEquals(TrackStep.SETTINGS, mode(SubtitleMode.SMART, audioDefault = false).subtitleStep)
        // Only forced, with English audio: the signs, never the forced-tagged full track.
        assertEquals(4, mode(SubtitleMode.ONLY_FORCED, audioDefault = false).subtitleIndex)
        assertEquals(-1, mode(SubtitleMode.NONE).subtitleIndex)
        assertTrue(mode(SubtitleMode.ALWAYS, audioDefault = false).subtitleIndex in setOf(3, 5))
    }

    @Test fun `the original language is taken from the default audio when Jellyfin doesn't know it`() {
        val source = MediaSource("s", "mkv", null, listOf(audio(1, "jpn", default = true), audio(2, "eng"), audio(3, "eng", "Director's Commentary")))
        assertEquals("jpn", TrackKinds.originalFromDefault(source))
        // One language only, or no single default: unknown.
        assertNull(TrackKinds.originalFromDefault(MediaSource("s", "mkv", null, listOf(audio(1, "eng", default = true)))))
        assertNull(TrackKinds.originalFromDefault(MediaSource("s", "mkv", null, listOf(audio(1, "jpn"), audio(2, "eng")))))
    }

    // ---- Labels ----

    private fun pills(c: TrackChoice) = c.pills

    @Test fun `subtitle labels are pills - language, kind, forced, Raven, external, format - the track's own title underneath`() {
        val made = MediaStream(8, StreamKind.SUBTITLE, language = "eng", title = "Raven foreign lines - English - Forced - SUBRIP - External", fileTitle = "Raven foreign lines", isForced = true, isExternal = true, codec = "subrip")
        val streams = listOf(
            audio(1, "jpn"), audio(2, "eng"),
            sub(3, "eng", "English [Forced]", forced = true), sub(4, "spa", "Latin America"), sub(5, "spa", "Spanish"), sub(6, "eng", "English (forced)"), made,
        ).map { if (it.kind == StreamKind.SUBTITLE && it.codec == null) it.copy(codec = "subrip") else it }
        val (source, read, original) = anime(streams, listOf(fullFacts(3), fullFacts(4), fullFacts(5), signsFacts(6)))
        val facts = read.copy(made = listOf(MadeTrack(8, "foreign", "fx8")))
        val subs = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original, markUnread = true))
        fun of(i: Int) = subs.single { it.index == i }
        // A full track tagged forced: Full and Forced, its own title underneath.
        assertEquals(listOf(TrackPill.Language("eng"), TrackPill.Kind(SubtitleContent.FULL), TrackPill.Mark(TrackMark.FORCED), TrackPill.Format(Words.plain("SRT"))), pills(of(3)))
        assertEquals("English [Forced]", of(3).name)
        // Every title is shown as it is, the language-only one too.
        assertEquals("Latin America", of(4).name)
        assertEquals("Spanish", of(5).name)
        // A short track whose kind isn't known says Forced, once, and not "signs" or "foreign lines".
        assertEquals(listOf(TrackPill.Language("eng"), TrackPill.Mark(TrackMark.FORCED), TrackPill.Format(Words.plain("SRT"))), pills(of(6)))
        // A track Raven made as foreign lines, not read yet: its kind is known.
        assertEquals(
            listOf(TrackPill.Language("eng"), TrackPill.Kind(SubtitleContent.FOREIGN_LINES), TrackPill.Mark(TrackMark.FORCED), TrackPill.Mark(TrackMark.RAVEN), TrackPill.Mark(TrackMark.EXTERNAL), TrackPill.Format(Words.plain("SRT"))),
            pills(of(8)),
        )
        assertEquals("fx8", of(8).madeFix)
        // Once read, what a made track holds wins: a copy of the full track shows as Full.
        val copy = facts.copy(subtitles = facts.subtitles + fullFacts(8))
        val read8 = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, copy, original), original)).single { it.index == 8 }
        assertEquals(TrackPill.Kind(SubtitleContent.FULL), read8.pills[1])
        // The server's own name for a track with no title of its own is never shown as one.
        val untitled = source.copy(streams = source.streams + MediaStream(10, StreamKind.SUBTITLE, language = "eng", title = "English - Default - Forced - SUBRIP", isForced = true, codec = "subrip"))
        assertNull(untitled.subtitleChoices(TrackLabels(TrackKinds.subtitles(untitled, facts, original), original)).single { it.index == 10 }.name)
    }

    @Test fun `a kind guessed from a track's name says it hasn't been scanned`() {
        val (source, _, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), sub(3, "eng", forced = true), sub(4, "eng", "English (dub)")), emptyList())
        val unread = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, null, original), original, markUnread = true))
        assertTrue(TrackPill.Mark(TrackMark.NOT_SCANNED) in unread.single { it.index == 3 }.pills)
        val facts = TrackFacts("e", runtime, listOf(fullFacts(3), fullFacts(4)))
        val read = source.subtitleChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original, markUnread = true)).single { it.index == 3 }
        assertEquals(listOf(TrackPill.Language("eng"), TrackPill.Kind(SubtitleContent.FULL), TrackPill.Mark(TrackMark.FORCED)), read.pills)
    }

    @Test fun `audio labels say original or dub, commentary, description, the file's tags and the format`() {
        val streams = listOf(
            MediaStream(1, StreamKind.AUDIO, language = "jpn", isDefault = true, codec = "eac3", channelLayout = "5.1", fileTitle = "Japanese - Dolby Digital Plus + Dolby Atmos"),
            MediaStream(2, StreamKind.AUDIO, language = "eng", codec = "eac3", channelLayout = "5.1"),
            audio(3, "eng", "Director's Commentary"), audio(4, "eng", "Audio Description"),
        )
        val (source, facts, original) = anime(streams, emptyList())
        val audio = source.audioChoices(TrackLabels(TrackKinds.subtitles(source, facts, original), original))
        fun of(i: Int) = audio.single { it.index == i }
        assertEquals(listOf(TrackPill.Language("jpn"), TrackPill.Mark(TrackMark.ORIGINAL), TrackPill.Mark(TrackMark.DEFAULT), TrackPill.Format(Words.plain("EAC3")), TrackPill.Format(Words.plain("5.1"))), pills(of(1)))
        assertEquals("Japanese - Dolby Digital Plus + Dolby Atmos", of(1).name)
        assertEquals(TrackPill.Mark(TrackMark.DUB), pills(of(2))[1])
        assertTrue(TrackPill.Mark(TrackMark.COMMENTARY) in pills(of(3)))
        assertTrue(TrackPill.Mark(TrackMark.AUDIO_DESCRIPTION) in pills(of(4)))
        // Without an original language, neither Original nor Dub.
        val unknown = source.audioChoices(TrackLabels(originalLanguage = null))
        assertTrue(unknown.none { c -> TrackPill.Mark(TrackMark.ORIGINAL) in c.pills || TrackPill.Mark(TrackMark.DUB) in c.pills })
    }

    @Test fun `forced subtitles taken from a picture track are named by their language until read`() {
        // An English forced track beside a Japanese show translates its signs.
        val made = MediaStream(9, StreamKind.SUBTITLE, language = "eng", title = "Raven forced subtitles", isForced = true, isExternal = true, codec = "PGSSUB")
        val (source, read, original) = anime(listOf(audio(1, "jpn"), audio(2, "eng"), made), emptyList())
        val kinds = TrackKinds.subtitles(source, read.copy(made = listOf(MadeTrack(9, "forced", "fx9"))), original)
        assertEquals(SubtitleContent.SIGNS, kinds.getValue(9).kind)
        assertEquals("fx9", kinds.getValue(9).madeFix)
    }

    @Test fun aTracksNameIsShownOnlyWhenItAddsSomething() {
        assertEquals(false, saysMore("Forced", "ita", "subrip", forced = true, sdh = false))
        assertEquals(false, saysMore("English (SDH)", "eng", "subrip", forced = false, sdh = true))
        assertEquals(false, saysMore("Czech", "ces", "subrip", forced = false, sdh = false))
        // Not marked so, or something of its own: kept.
        assertEquals(true, saysMore("Forced", "ita", "subrip", forced = false, sdh = false))
        assertEquals(true, saysMore("English (UK)", "eng", "subrip", forced = false, sdh = false))
        assertEquals("lang_czech", (languageName("cze") as? dev.raven.core.words.Words)?.key)
    }
}
