package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartSubtitlesTest {
    private val srt = """
        1
        00:00:01,000 --> 00:00:03,000
        Then we leave tonight.

        2
        00:00:04,000 --> 00:00:06,500
        <i>The horses are ready.</i>

        3
        00:00:07,000 --> 00:00:08,000
        [door slams]

        4
        00:00:09,000 --> 00:00:11,000
        {\an8}CLOSED

        5
        00:00:12,000 --> 00:00:15,000
        ♪ Over the hills ♪

        6
        00:00:12,500 --> 00:00:14,000
        JOHN: [sighs] Not this song again.

        7
        00:00:16,000 --> 00:00:17,000
        NORTHERN ROAD

        8
        00:00:18,000 --> 00:00:19,000
        WHAT?!
    """.trimIndent()

    private val foreign = listOf(LineSpan(4_000, 6_500, "foreign"))

    @Test fun linesAreReadWithItalicsAndTopPlacement() {
        val cues = SmartSubtitles.parse(srt)
        assertEquals(8, cues.size)
        assertEquals("<i>The horses are ready.</i>", cues[1].text)
        assertTrue(cues[3].top)
        assertEquals("CLOSED", cues[3].text)
    }

    @Test fun eachLineIsToldByWhatItIs() {
        val kinds = SmartSubtitles.parse(srt).map { SmartSubtitles.kindOf(it, foreign) }
        assertEquals(
            listOf(LineKind.DIALOGUE, LineKind.FOREIGN, LineKind.SOUND, LineKind.SIGN, LineKind.SONG, LineKind.DIALOGUE, LineKind.SIGN, LineKind.DIALOGUE),
            kinds,
        )
    }

    @Test fun theScriptDrawsEachKindItsWay() {
        val show = ShowLook(0xFFE8833AL, 0xFFF5CFA8L, SubtitleFont.PERIOD)
        val ass = SmartSubtitles.toAss(SmartSubtitles.parse(srt), foreign, SubtitleStyle(), SubtitleLook.SMART, show)
        assertTrue("Style: Foreign,EB Garamond," in ass)
        assertTrue(",Foreign,,0,0,0,,{\\i1}The horses are ready.{\\i0}" in ass)
        assertTrue(",Sign,,0,0,0,,CLOSED" in ass)
        // The song meets John's line: it goes to the top.
        assertTrue(",Song,,0,0,0,,{\\an8}♪ Over the hills ♪" in ass)
        // The sound description inside dialogue is dimmed; the line alone uses the Sound style.
        assertTrue("{\\i1\\alpha&H60&}[sighs]{\\r}" in ass)
        assertTrue(",Sound,,0,0,0,,[door slams]" in ass)
        assertTrue("0:00:04.00,0:00:06.50" in ass)
    }

    @Test fun myColoursKeepTheKindsButNotTheShowsLook() {
        val show = ShowLook(0xFFE8833AL, 0xFFF5CFA8L, SubtitleFont.PERIOD)
        val ass = SmartSubtitles.toAss(SmartSubtitles.parse(srt), foreign, SubtitleStyle(), SubtitleLook.SMART_MINE, show)
        assertTrue("Style: Foreign,Noto Sans,58,&H00FFFFFF" in ass)
    }

    @Test fun soundDescriptionsAndSpeakerNamesCanBeHidden() {
        val style = SubtitleStyle(sounds = SoundDescriptions.HIDE, speakers = SpeakerNames.HIDE)
        val ass = SmartSubtitles.toAss(SmartSubtitles.parse(srt), foreign, style, SubtitleLook.SMART, ShowLook.PLAIN)
        assertFalse("door slams" in ass)
        assertFalse("JOHN" in ass)
        assertTrue(",Dialogue,,0,0,0,,Not this song again." in ass)
    }

    @Test fun aShowsLookComesFromItsArtworkAndGenres() {
        val look = ShowLook.of(listOf("Science Fiction", "Action"), 0xFF203040.toInt())
        assertEquals(SubtitleFont.TECHNICAL, look.font)
        // A dark artwork colour is lightened until it reads over a picture.
        val r = ((look.accent shr 16) and 0xFF).toInt(); val g = ((look.accent shr 8) and 0xFF).toInt(); val b = (look.accent and 0xFF).toInt()
        assertTrue(ShowLook.luminance(r, g, b) >= 0.55)
        assertEquals(SubtitleFont.PERIOD, ShowLook.fontFor(listOf("Drama", "Fantasy")))
        assertEquals(SubtitleFont.ROUNDED, ShowLook.fontFor(listOf("Anime")))
    }

    @Test fun coloursAndTimesAreWrittenAsAssExpects() {
        assertEquals("&H00FFFFFF", SmartSubtitles.assColour(0xFFFFFFFFL))
        assertEquals("&H663A83E8", SmartSubtitles.assColour(0x99E8833AL))
        assertEquals("1:02:03.45", SmartSubtitles.assTime(3_723_456))
    }
}

class FansubReadabilityTest {
    private fun script(size: Int, outline: Int, colour: String) = """
        [Script Info]
        PlayResX: 1920
        PlayResY: 1080

        [V4+ Styles]
        Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
        Style: Default,Arial,$size,$colour,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,$outline,0,2,20,20,40,1
        Style: Sign,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,8,20,20,40,1

        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
        Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,Stay close and follow my lead.
        Dialogue: 0,0:00:04.00,0:00:06.00,Default,,0,0,0,,Understood.
        Dialogue: 0,0:00:05.00,0:00:09.00,Sign,,0,0,0,,{\pos(960,200)}Public Safety Bureau
    """.trimIndent()

    @Test fun aWellMadeFansubIsKept() {
        val good = script(64, 3, "&H00FFFFFF")
        assertEquals(emptySet(), FansubReadability.problems(good))
        assertEquals(good, FansubReadability.forLook(good, SubtitleLook.SMART, SubtitleStyle()))
    }

    @Test fun smallTextWithoutAnEdgeIsRestyledDialogueOnly() {
        val old = script(30, 0, "&H0040B0C9")
        assertEquals(setOf(FansubReadability.Problem.SMALL, FansubReadability.Problem.NO_EDGE), FansubReadability.problems(old))
        val fixed = FansubReadability.forLook(old, SubtitleLook.SMART, SubtitleStyle())
        assertTrue("Style: Default,Arial,58,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,3,0,2,20,20,40,1" in fixed)
        // The sign's style and line are as the file has them.
        assertTrue("Style: Sign,Arial,48,&H00FFFFFF" in fixed)
        assertTrue("{\\pos(960,200)}Public Safety Bureau" in fixed)
    }

    @Test fun myColoursAlwaysRestyleTheDialogue() {
        val good = script(64, 3, "&H00FFFFFF")
        val mine = FansubReadability.forLook(good, SubtitleLook.SMART_MINE, SubtitleStyle(textColor = 0xFFFFE680))
        assertTrue("Style: Default,Noto Sans,58,&H0080E6FF" in mine)
    }
}

class SmartPiecesTest {
    @Test fun aLineIsSplitForPlayersThatDrawTheirOwn() {
        val cue = SmartCue(0, 1000, "JOHN: [sighs] <i>Not this</i> song again.")
        val pieces = SmartSubtitles.pieces(cue, LineKind.DIALOGUE, SubtitleStyle())
        assertEquals(listOf(
            SmartSubtitles.Piece("JOHN: ", false, false),
            SmartSubtitles.Piece("[sighs]", true, true),
            SmartSubtitles.Piece(" ", false, false),
            SmartSubtitles.Piece("Not this", true, false),
            SmartSubtitles.Piece(" song again.", false, false),
        ), pieces)
        val hidden = SmartSubtitles.pieces(cue, LineKind.DIALOGUE, SubtitleStyle(sounds = SoundDescriptions.HIDE, speakers = SpeakerNames.HIDE))
        assertEquals("Not this song again.", hidden.joinToString("") { it.text })
        assertTrue(SmartSubtitles.pieces(SmartCue(0, 1, "[door slams]"), LineKind.SOUND, SubtitleStyle(sounds = SoundDescriptions.HIDE)).isEmpty())
    }
}
