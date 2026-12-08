package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.assertFalse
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
        assertTrue(",Foreign,,0,0,0,,{\\blur0.6}{\\i1}The horses are ready.{\\i0}" in ass)
        assertTrue(",Sign,,0,0,0,,CLOSED" in ass)
        // The song meets John's line: it goes to the top.
        assertTrue(",Song,,0,0,0,,{\\blur0.6\\an8}♪ Over the hills ♪" in ass)
        // The sound description inside dialogue is dimmed; the line alone uses the Sound style.
        assertTrue("{\\i1\\alpha&H60&}[sighs]{\\r}" in ass)
        assertTrue(",Sound,,0,0,0,,{\\blur0.6}[door slams]" in ass)
        assertTrue("0:00:04.00,0:00:06.50" in ass)
    }

    @Test fun myColoursKeepTheKindsButNotTheShowsLook() {
        val show = ShowLook(0xFFE8833AL, 0xFFF5CFA8L, SubtitleFont.PERIOD)
        val ass = SmartSubtitles.toAss(SmartSubtitles.parse(srt), foreign, SubtitleStyle(), SubtitleLook.SMART_MINE, show)
        assertTrue("Style: Foreign,Noto Sans,67,&H00FFFFFF" in ass)
    }

    @Test fun soundDescriptionsAndSpeakerNamesCanBeHidden() {
        val style = SubtitleStyle(sounds = SoundDescriptions.HIDE, speakers = SpeakerNames.HIDE)
        val ass = SmartSubtitles.toAss(SmartSubtitles.parse(srt), foreign, style, SubtitleLook.SMART, ShowLook.PLAIN)
        assertFalse("door slams" in ass)
        assertFalse("JOHN" in ass)
        assertTrue(",Dialogue,,0,0,0,,{\\blur0.6}Not this song again." in ass)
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
        assertTrue("Style: Default,Arial,67,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,3.5,1.5,2,20,20,40,1" in fixed)
        // The sign's style and line are as the file has them.
        assertTrue("Style: Sign,Arial,48,&H00FFFFFF" in fixed)
        assertTrue("{\\pos(960,200)}Public Safety Bureau" in fixed)
    }

    @Test fun myColoursAlwaysRestyleTheDialogue() {
        val good = script(64, 3, "&H00FFFFFF")
        val mine = FansubReadability.forLook(good, SubtitleLook.SMART_MINE, SubtitleStyle(textColor = 0xFFFFE680))
        assertTrue("Style: Default,Noto Sans,67,&H0080E6FF" in mine)
    }
}

class SmartPiecesTest {
    @Test fun aLineIsSplitForPlayersThatDrawTheirOwn() {
        val cue = SmartCue(0, 1000, "JOHN: [sighs] <i>Not this</i> song again.")
        val pieces = SmartSubtitles.pieces(cue, LineKind.DIALOGUE, SubtitleStyle(sounds = SoundDescriptions.DIM))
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

class PictureLinesTest {
    private val cues = listOf(
        SmartCue(1_000, 3_000, "Where is everyone?"),
        SmartCue(4_000, 7_000, "Closed today"),
        SmartCue(8_000, 10_000, "Stay close and follow my lead."),
    )

    @Test fun aSignFoundInThePictureIsTypesetOnIt() {
        val sign = SignPlace(4_000, 7_000, x = 0.4, y = 0.3, length = 0.2, thick = 0.08, angle = -8.0, ink = "#FFFFFF", back = "#C4163F")
        val lines = SmartLines(signs = listOf(sign))
        // Not capitals and not at the top: it's a sign because the Companion found it on one.
        assertEquals(LineKind.SIGN, SmartSubtitles.kindOf(cues[1], lines))
        val ass = SmartSubtitles.toAss(cues, lines, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        val line = ass.lines().first { "Closed today" in it }
        assertTrue(line.startsWith("Dialogue: 1,0:00:04.00,0:00:07.00,Typeset,"), line)
        // Below the writing, turned with it, in the writing's white edged with the sign's red.
        assertTrue("\\an5\\pos(" in line && "\\frz8" in line, line)
        assertTrue("\\c&H00FFFFFF\\3c&H003F16C4" in line, line)
        val (x, y) = Regex("""\\pos\((\d+),(\d+)\)""").find(line)!!.destructured
        assertTrue(y.toInt() > 0.3 * 1080 && x.toInt() > 768, line)
    }

    @Test fun aPanningSignMovesWithThePicture() {
        val sign = SignPlace(4_000, 7_000, x = 0.3, y = 0.3, length = 0.2, thick = 0.08, x2 = 0.5, y2 = 0.3)
        val ass = SmartSubtitles.toAss(cues, SmartLines(signs = listOf(sign)), SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        assertTrue(Regex("""\\move\(576,\d+,960,\d+\)""").containsMatchIn(ass), ass)
    }

    @Test fun mySmartColoursKeepThePlaceButNotTheSignsColours() {
        val sign = SignPlace(4_000, 7_000, x = 0.4, y = 0.3, length = 0.2, thick = 0.08, ink = "#FFD24A", back = "#1D2A2E")
        val ass = SmartSubtitles.toAss(cues, SmartLines(signs = listOf(sign)), SubtitleStyle(), SubtitleLook.SMART_MINE, ShowLook.PLAIN)
        assertTrue("\\c&H00FFFFFF\\3c&H00000000" in ass, ass)
    }

    @Test fun aSignLowInThePictureGoesAbove() {
        val sign = SignPlace(4_000, 7_000, x = 0.5, y = 0.88, length = 0.2, thick = 0.06)
        val line = SmartSubtitles.toAss(cues, SmartLines(signs = listOf(sign)), SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN).lines().first { "Closed" in it }
        val y = Regex("""\\pos\(\d+,(\d+)\)""").find(line)!!.groupValues[1].toInt()
        assertTrue(y < 0.88 * 1080, line)
    }

    @Test fun linesGoToTheTopWhileWritingSitsLowInThePicture() {
        val lines = SmartLines(spans = listOf(LineSpan(7_500, 9_500, LineSpan.LOW_TEXT), LineSpan(1_000, 1_200, LineSpan.LOW_TEXT)))
        val ass = SmartSubtitles.toAss(cues, lines, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        assertTrue(",Dialogue,,0,0,0,,{\\blur0.6\\an8}Stay close and follow my lead." in ass, ass)
        // A brief moment of writing under a long line leaves it where it is.
        assertTrue(",Dialogue,,0,0,0,,{\\blur0.6}Where is everyone?" in ass, ass)
        // Low writing isn't another language.
        assertEquals(LineKind.DIALOGUE, SmartSubtitles.kindOf(cues[2], lines))
    }

    @Test fun theCompanionsAnswerIsRead() {
        // As the live Companion answered for a test video: a slanted white-on-red sign, a caption low in the picture.
        val lines = dev.nitrate.core.jellyfin.JellyfinJson.decodeFromString<SmartLines>(
            """{"Spans":[{"StartMs":7000,"EndMs":14000,"Kind":"lowtext"}],"Signs":[{"StartMs":2300,"EndMs":5700,"X":0.5209,"Y":0.4466,"Length":0.3726,"Thick":0.0673,"Angle":8,"Ink":"#F9E1EA","Back":"#B7193F"}],"PictureRead":true}""",
        )
        assertEquals(1, lines.lowText.size)
        assertEquals(8.0, lines.signs.single().angle)
        assertEquals(null, lines.signs.single().x2)
        assertTrue(lines.pictureRead)
        val household = dev.nitrate.core.jellyfin.JellyfinJson.decodeFromString<HouseholdLook>("""{"Look":"SMART","Accent":"#FFC94A","People":1}""")
        assertEquals(SubtitleLook.SMART, household.look)
        assertEquals(0xFFFFC94AL, SmartSubtitles.hexColour(household.accent!!, 0L))
    }
}


class FansubPracticeTest {
    private fun dialogue(n: Int) = List(n) { LineKind.DIALOGUE }

    @Test fun tinyGapsAreClosedSoTheTextDoesNotBlink() {
        val cues = listOf(SmartCue(1_000, 3_000, "One."), SmartCue(3_200, 5_000, "Two."), SmartCue(6_000, 8_000, "Three."))
        val out = FansubPractice.retime(cues, dialogue(3))
        assertEquals(3_200, out[0].endMs)
        // A full second apart: a real pause, kept.
        assertEquals(5_000, out[1].endMs)
    }

    @Test fun briefLinesAreHeldButGiveWayToTheNext() {
        val cues = listOf(SmartCue(1_000, 1_300, "Hey!"), SmartCue(1_600, 3_000, "What?"), SmartCue(9_000, 9_200, "No."))
        val out = FansubPractice.retime(cues, dialogue(3))
        assertEquals(1_600, out[0].endMs)
        assertEquals(9_800, out[2].endMs)
    }

    @Test fun signsKeepTheirOwnTiming() {
        val cues = listOf(SmartCue(1_000, 1_200, "EXIT"), SmartCue(1_400, 3_000, "Go."))
        val out = FansubPractice.retime(cues, listOf(LineKind.SIGN, LineKind.DIALOGUE))
        assertEquals(1_200, out[0].endMs)
    }

    @Test fun theSecondOfTwoPeopleTalkingAtOnceGoesToTheTop() {
        val cues = listOf(
            SmartCue(1_000, 4_000, "I told you already."),
            SmartCue(2_000, 5_000, "You never listen!"),
            SmartCue(3_900, 6_000, "Fine."),
        )
        assertEquals(setOf(1), FansubPractice.overlapping(cues) { true })
        val ass = SmartSubtitles.toAss(cues, SmartLines.NONE, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        assertTrue("{\\blur0.6\\an8}You never listen!" in ass, ass)
        assertTrue(",Dialogue,,0,0,0,,{\\blur0.6}I told you already." in ass, ass)
        // A line that only touches the end of another (100 ms) isn't someone talking over it.
        assertTrue(",Dialogue,,0,0,0,,{\\blur0.6}Fine." in ass, ass)
    }

    @Test fun dialogueIsDrawnAsFansubsDrawIt() {
        val ass = SmartSubtitles.toAss(listOf(SmartCue(0, 1_000, "Hi.")), SmartLines.NONE, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        // Larger than the plain default, an outline with a slight shadow, side margins.
        assertTrue("Style: Dialogue,Noto Sans,67,&H00FFFFFF,&H000000FF,&H00000000,&H7F000000,0,0,0,0,100,100,0,0,1,3.5,1.5,2,160,160," in ass, ass)
    }
}

class FansubFinishTest {
    private fun dialogue(n: Int) = List(n) { LineKind.DIALOGUE }

    @Test fun linesStartAndEndOnNearbyCuts() {
        val cues = listOf(SmartCue(1_150, 3_300, "One."), SmartCue(5_000, 6_000, "Two."), SmartCue(8_000, 9_000, "Three."))
        val out = FansubPractice.retime(cues, dialogue(3), cuts = listOf(1_000, 3_000, 6_400, 7_800))
        // Started on the cut just before it; ended on the cut it ran 300 ms past.
        assertEquals(1_000, out[0].startMs)
        assertEquals(3_000, out[0].endMs)
        // Held to the cut 400 ms after it rather than blinking off just before the shot changes.
        assertEquals(6_400, out[1].endMs)
        // Started on the cut 200 ms before it.
        assertEquals(7_800, out[2].startMs)
    }

    @Test fun nothingIsJoinedOrHeldAcrossACut() {
        val cues = listOf(SmartCue(1_000, 2_000, "One."), SmartCue(2_300, 2_500, "Two."), SmartCue(4_000, 5_000, "Three."))
        val out = FansubPractice.retime(cues, dialogue(3), cuts = listOf(2_150, 2_700))
        // The gap holds a cut: not joined (the end may move onto the cut instead).
        assertTrue(out[0].endMs <= 2_150, out.toString())
        // A brief line held only until the shot changes.
        assertEquals(2_700, out[1].endMs)
    }

    @Test fun aLineIsNeverHeldIntoTheNext() {
        val cues = listOf(SmartCue(1_000, 3_000, "One."), SmartCue(3_100, 5_000, "Two."))
        val out = FansubPractice.retime(cues, dialogue(2), cuts = listOf(3_400))
        assertEquals(3_100, out[0].endMs)
    }

    private val sign = SmartCue(4_000, 7_000, "Docking bay three")

    @Test fun aTypesetSignFadesUnlessItComesWithACut() {
        val place = SignPlace(4_000, 7_000, x = 0.4, y = 0.3, length = 0.2, thick = 0.08)
        val faded = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false).single()
        assertTrue("\\fad(150,150)" in faded, faded)
        val onCut = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false, cuts = listOf(4_000)).single()
        assertTrue("\\fad(0,150)" in onCut, onCut)
        val bothCuts = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false, cuts = listOf(3_950, 7_050)).single()
        assertTrue("\\fad" !in bothCuts, bothCuts)
    }

    @Test fun theTranslationTakesTheWritingsSoftnessWeightAndTurn() {
        val place = SignPlace(4_000, 7_000, x = 0.4, y = 0.3, length = 0.2, thick = 0.08, blur = 2.4, bold = true, yaw = 20.0)
        val line = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false).single()
        assertTrue("\\fry20" in line && "\\blur2.4" in line && "\\b1" in line, line)
    }

    @Test fun aFollowedSignMovesStretchByStretch() {
        val path = listOf(listOf(0.0, 0.3, 0.4), listOf(1_000.0, 0.4, 0.3), listOf(2_000.0, 0.5, 0.35), listOf(3_000.0, 0.5, 0.35))
        val place = SignPlace(4_000, 7_000, x = 0.3, y = 0.4, length = 0.2, thick = 0.08, path = path)
        val events = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false)
        assertEquals(3, events.size)
        assertTrue(events[0].startsWith("Dialogue: 1,0:00:04.00,0:00:05.00,Typeset,") && "\\move(" in events[0] && "\\fad(150,0)" in events[0], events[0])
        assertTrue("\\fad" !in events[1], events[1])
        // Standing still at the end: placed, not moved; fading out with the line.
        assertTrue(events[2].startsWith("Dialogue: 1,0:00:06.00,0:00:07.00,") && "\\pos(" in events[2] && "\\fad(0,150)" in events[2], events[2])
    }

    @Test fun theCutsComeWithTheCompanionsAnswer() {
        val lines = dev.nitrate.core.jellyfin.JellyfinJson.decodeFromString<SmartLines>(
            """{"Spans":[],"Signs":[{"StartMs":2300,"EndMs":5700,"X":0.5,"Y":0.4,"Length":0.3,"Thick":0.07,"Angle":8,"Ink":"#FFFFFF","Back":"#B7193F","Blur":1.2,"Bold":true,"Yaw":-12,"Path":[[0,0.5,0.4],[3400,0.6,0.4]]}],"PictureRead":true,"Cuts":[4000,8000],"CutsRead":false}""",
        )
        assertEquals(listOf(4_000L, 8_000L), lines.cuts)
        assertFalse(lines.complete)
        assertEquals(2, lines.signs.single().path!!.size)
        assertTrue(lines.signs.single().bold)
    }
}

class TypesetMatchTest {
    private val sign = SmartCue(4_000, 7_000, "Docking bay three")

    @Test fun theTranslationTakesTheSignsTypefaceStyle() {
        val serif = SignPlace(4_000, 7_000, x = 0.4, y = 0.3, length = 0.2, thick = 0.08, face = "serif")
        assertTrue("\\fnNoto Serif" in SmartSubtitles.typesetEvents(serif, sign, sign.text, mine = false).single())
        val mono = serif.copy(face = "mono")
        assertTrue("\\fnCourier Prime" in SmartSubtitles.typesetEvents(mono, sign, sign.text, mine = false).single())
        // Not told: the show's typeface (the style's).
        assertTrue("\\fn" !in SmartSubtitles.typesetEvents(serif.copy(face = null), sign, sign.text, mine = false).single())
    }

    @Test fun whileTheSignIsPartlyHiddenTheTranslationIsCut() {
        // A still sign 0.3 long at x 0.5; from 1 s to 2 s only its left half is seen.
        val path = listOf(listOf(0.0, 0.5, 0.4), listOf(1_000.0, 0.5, 0.4, 0.0, 0.5), listOf(2_000.0, 0.5, 0.4), listOf(3_000.0, 0.5, 0.4))
        val place = SignPlace(4_000, 7_000, x = 0.5, y = 0.4, length = 0.3, thick = 0.06, path = path)
        val events = SmartSubtitles.typesetEvents(place, sign, sign.text, mine = false)
        assertEquals(3, events.size)
        assertTrue("\\clip" !in events[0], events[0])
        // Cut at the sign's middle (0.5 of the frame's width): everything left of it shows.
        assertTrue("\\clip(0,0,960,1080)" in events[1], events[1])
        assertTrue("\\clip" !in events[2], events[2])
    }

    @Test fun onACurvedSignTheTranslationFollowsTheCurve() {
        val place = SignPlace(4_000, 7_000, x = 0.5, y = 0.3, length = 0.5, thick = 0.05, sag = 0.07)
        val events = SmartSubtitles.typesetEvents(place, SmartCue(4_000, 7_000, "MARKET ROAD"), "MARKET ROAD", mine = false)
        // One event a letter (the space left out).
        assertEquals(10, events.size)
        val ys = events.map { Regex("""\\pos\(\d+,(\d+)\)""").find(it)!!.groupValues[1].toInt() }
        // A smile: the middle letters lower than the ends.
        assertTrue(ys[4] > ys[0] && ys[5] > ys[9], ys.toString())
        // Turned with the curve: the first letter rising to the left (a negative turn in ASS), the last rising to the right.
        assertTrue("\\frz-" in events.first() && "\\frz-" !in events.last(), events.first() + "\n" + events.last())
    }

    @Test fun theCompanionsFinishIsRead() {
        val lines = dev.nitrate.core.jellyfin.JellyfinJson.decodeFromString<SmartLines>(
            """{"Signs":[{"StartMs":1,"EndMs":2,"X":0.5,"Y":0.4,"Length":0.3,"Thick":0.07,"Face":"condensed","Sag":-0.03,"Path":[[0,0.5,0.4,0.2,1]]}]}""",
        )
        val place = lines.signs.single()
        assertEquals(SubtitleFont.CONDENSED, place.font)
        assertEquals(-0.03, place.sag)
        assertEquals(5, place.path!!.single().size)
    }
}


class LineBreaksAndSoundsTest {
    private val capacity = FansubPractice.capacity(1f)

    @Test fun goodBreaksAreKept() {
        assertEquals(47, capacity)
        assertEquals("Then we leave tonight.", FansubPractice.rebreak("Then we leave tonight.", capacity))
        assertEquals("I told you already,\nwe ride at first light.", FansubPractice.rebreak("I told you already,\nwe ride at first light.", capacity))
        // Two speakers keep their lines.
        assertEquals("- Ready?\n- Not yet, give me a moment longer to finish this.", FansubPractice.rebreak("- Ready?\n- Not yet, give me a moment longer to finish this.", capacity))
    }

    @Test fun badBreaksAreMadeAgainAsFansubsMakeThem() {
        // Three lines become one when it fits.
        assertEquals("Where are you going? Wait for me.", FansubPractice.rebreak("Where are\nyou going?\nWait for me.", capacity))
        // A line too long to fit is split evenly, before a joining word.
        val long = "If we leave now, we can reach the northern road before the snow closes the pass behind us."
        val broken = FansubPractice.rebreak(long, capacity).split('\n')
        assertEquals(listOf("If we leave now, we can reach the northern road", "before the snow closes the pass behind us."), broken)
        // Otherwise the lower line the longer (a pyramid).
        val pyramid = FansubPractice.rebreak("The horses are ready and the men are waiting at the gate for us now.", 40).split('\n')
        assertTrue(pyramid.size == 2 && pyramid[1].length >= pyramid[0].length - 6, pyramid.toString())
        // Very unequal lines are evened out, before a joining word.
        val uneven = FansubPractice.rebreak("We have to find the others before the guards\nnotice.", capacity).split('\n')
        assertTrue(uneven.size == 1 || uneven[0].length * 2 > uneven[1].length, uneven.toString())
        // Italics are kept around the words.
        assertTrue("<i>" in FansubPractice.rebreak("<i>Where are\nyou going?\nWait for me.</i>", capacity))
    }

    @Test fun soundDescriptionsAreLeftOutUnlessTheTrackIsForThem() {
        val plain = listOf(SmartCue(0, 1_000, "Then we leave tonight."), SmartCue(2_000, 3_000, "[door slams]")) + List(30) { SmartCue(4_000L + it * 2_000, 5_000L + it * 2_000, "Line $it.") }
        val hearingImpaired = plain + List(5) { SmartCue(70_000L + it * 2_000, 71_000L + it * 2_000, "[thunder rumbles]") }
        assertEquals(SoundDescriptions.HIDE, SoundDescriptions.AUTO.forTrack(plain))
        assertEquals(SoundDescriptions.DIM, SoundDescriptions.AUTO.forTrack(hearingImpaired))
        // A choice made in Settings stands.
        assertEquals(SoundDescriptions.SHOW, SoundDescriptions.SHOW.forTrack(plain))
        assertFalse("door slams" in SmartSubtitles.toAss(plain, SmartLines.NONE, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN))
        assertTrue(",Sound,,0,0,0,,{\\blur0.6}[door slams]" in SmartSubtitles.toAss(hearingImpaired, SmartLines.NONE, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN))
    }

    @Test fun `the second subtitles are drawn in the same script, at the top on the main lines' layer`() {
        val main = SmartSubtitles.toAss(listOf(SmartCue(0, 2_000, "{\\an8}PERMANENT RESIDENCE")), SmartLines.NONE, SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        val merged = SmartSubtitles.withSecond(main, listOf(Cue(0, 2_000, "STAATSBÜRGERSCHAFT\nANNEHMEN {x}")), 1f)!!
        val lines = merged.lines()
        // Its own style, top centred (alignment 8) in a box (border style 3), among the styles.
        val style = lines.single { it.startsWith("Style: NitrateSecond,") }
        assertTrue(lines.indexOf(style) < lines.indexOfFirst { it.trim() == "[Events]" })
        assertTrue(",3," in style && style.split(",")[18] == "8")
        // Layer 0, like the main lines (libass keeps lines on one layer apart), line breaks as \N, braces made harmless.
        assertTrue("Dialogue: 0,0:00:00.00,0:00:02.00,NitrateSecond,,0,0,0,,STAATSBÜRGERSCHAFT\\NANNEHMEN (x)" in lines)
        assertTrue(lines.any { "PERMANENT RESIDENCE" in it && it.startsWith("Dialogue: 0,") })
        // A script with no ASS styles to add to: the app draws the second line itself.
        assertEquals(null, SmartSubtitles.withSecond("[Script Info]\n[Events]\nFormat: Layer, Start\n", emptyList(), 1f))
    }

    @Test fun `the second subtitles are sized to a file's own script resolution`() {
        val file = "[Script Info]\nPlayResX: 640\nPlayResY: 360\n\n[V4+ Styles]\nFormat: Name, Fontname, Fontsize\nStyle: Default,Arial,20\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
        val style = SmartSubtitles.withSecond(file, listOf(Cue(0, 1_000, "Hallo")), 1f)!!.lines().single { it.startsWith("Style: NitrateSecond,") }.split(",")
        assertEquals("18", style[2])
        assertEquals("53", style[19])
    }
}

class SignFallbackAndBubblesTest {
    private val sign = SmartCue(10_000, 13_000, "KARUBE:\nYOU SHOULD WORK, CHOTA. YOU ARE POOR")

    @Test fun `a speaker's name is set smaller above the words`() {
        assertEquals("{\\fs35}KARUBE:{\\fs50}\\NYOU SHOULD WORK", SmartSubtitles.smallLabel("KARUBE:\\NYOU SHOULD WORK", 50))
        // No name on its own line: unchanged.
        assertEquals("CLOSED", SmartSubtitles.smallLabel("CLOSED", 50))
    }

    @Test fun `a sign not placed for sure takes the side its writing was on`() {
        assertEquals("\\an9", SmartSubtitles.nearPlace(SignPlace(0, 1, x = 0.8, y = 0.7, length = 0.2, thick = 0.05, near = true)))
        assertEquals("\\an7", SmartSubtitles.nearPlace(SignPlace(0, 1, x = 0.2, y = 0.5, length = 0.2, thick = 0.05, near = true)))
        // Writing near the top: just under it.
        assertTrue(SmartSubtitles.nearPlace(SignPlace(0, 1, x = 0.5, y = 0.1, length = 0.2, thick = 0.05, near = true)).startsWith("\\an8\\pos(960,"))
    }

    @Test fun `the fallback is caption lettering, not a plain box, and a near sign isn't typeset`() {
        val near = SignPlace(10_000, 13_000, x = 0.8, y = 0.75, length = 0.2, thick = 0.05, near = true)
        val ass = SmartSubtitles.toAss(listOf(sign), SmartLines(signs = listOf(near)), SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN)
        val style = ass.lines().single { it.startsWith("Style: Sign,") }.split(",")
        assertEquals("1", style[15])
        val line = ass.lines().single { "YOU SHOULD WORK" in it }
        assertTrue(",Sign,," in line && "{\\an9}" in line && "{\\fs" in line, line)
    }

    @Test fun `writing in a bubble gets its translation beside it, in a box of its colours`() {
        val bubble = SignPlace(10_000, 13_000, x = 0.75, y = 0.72, length = 0.2, thick = 0.05, ink = "#FFFFFF", back = "#202020", bubbleTop = 0.68, bubbleBottom = 0.76)
        val line = SmartSubtitles.toAss(listOf(sign), SmartLines(signs = listOf(bubble)), SubtitleStyle(), SubtitleLook.SMART, ShowLook.PLAIN).lines().single { "YOU SHOULD WORK" in it }
        assertTrue(",Bubble,," in line, line)
        // Under the bubble (0.76 of 1080 is 821, plus the gap), centred on the writing.
        assertTrue("\\an8\\pos(1440,839)" in line, line)
        assertTrue("\\3c&H00202020" in line || "\\3c&H202020" in line, line)
    }
}

