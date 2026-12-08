package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.assertFalse
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.setup.CheckupFacts
import dev.nitrate.core.setup.CheckupPart
import dev.nitrate.core.setup.CheckupState
import dev.nitrate.core.setup.Checkup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A phone's answer in the TV check ([SeenClip.phone] set) drives exactly what a person's answer
 * does: the check's advice, What this device plays and its fixes, the fixer, the baseline, HDR to
 * SDR, Your setup, How it plays and the Checkup; the later of two answers counts, and Your setup
 * says which source it was. Nothing here changes a setting by itself: every change is an offer.
 */
class PhoneSourcedAnswersTest {
    private val peaksWords = "One grey measured 3.1 times the other: HDR"
    private val flatWords = "The two greys measured nearly alike: shown without HDR"
    private val silence = "The phone heard nothing"
    private val judderWords = "Pictures held 33 and 50 ms in turn: 3:2 judder"
    private val evenWords = "Each picture held as long as the last: the display matched 23.976"

    /** The HDR10 question as the TV keeps it: under the question's id, the phone's words beside the answer. */
    private fun hdr10(a: Answer, at: Long = 1, phone: String? = if (a == Answer.YES) peaksWords else flatWords, displayHdr: Set<String>? = null) =
        "hdr10" to SeenClip(a, "HDR10", "HDR10 · 4K", at, phone = phone?.let { Words.plain(it) }, displayHdr = displayHdr)

    private fun dts(a: Answer, at: Long = 1, phone: String? = silence, passthrough: Boolean? = true) =
        "dts_51" to SeenClip(a, "dts", "DTS 5.1", at, passthrough = passthrough, phone = phone?.let { Words.plain(it) })

    private fun blackLevel(a: Answer, words: String?, at: Long = 1) = "look_blacklevel" to SeenClip(a, TvCheck.BLACK_LEVEL, "Black level", at, phone = words?.let { Words.plain(it) })

    private fun cadence(a: Answer, at: Long = 1, match: FrameRateMatch? = null) =
        PhoneWatch.CADENCE_CLIP to SeenClip(a, TvCheck.CADENCE, "Film motion · 23.976", at, phone = Words.plain(if (a == Answer.NO) judderWords else evenWords), frameRateMatch = match)

    private fun settings(vararg seen: Pair<String, SeenClip>, base: PlaybackSettings = PlaybackSettings()) =
        base.copy(deviceCheck = DeviceCheck(1, "Test TV", seen = mapOf(*seen)))

    private fun withoutPhone(s: Pair<String, SeenClip>) = s.first to s.second.copy(phone = null)

    /** DTS sent untouched; [decodes]: this device (or Nitrate's decoder) can decode it too. */
    private fun dtsCaps(decodes: Boolean = true, hdr: Set<String> = setOf("HDR10", "HLG")) = DeviceCapabilities(
        video = mapOf("hevc" to video("hevc")),
        audio = mapOf("dts" to AudioCodecCaps("dts", if (decodes) "nitrate.ffmpeg" else null, passthrough = true)),
        hdr = hdr, displayWidth = 3840, displayHeight = 2160, model = "Test TV",
    )

    // ---- Who answered ----

    @Test fun eachAnswerSaysWhoGaveIt() {
        assertEquals(CheckSource.PHONE, hdr10(Answer.YES).second.source)
        assertEquals(CheckSource.YOU, withoutPhone(hdr10(Answer.YES)).second.source)
        assertEquals(CheckSource.RECEIVER, SeenClip(Answer.YES, "dts", "DTS 5.1", 1, receiver = "DTS").source)
        assertEquals("measured by your phone", CheckSource.PHONE.tag)
        // Kept as before: the source is worked out, never stored; film motion's setting is.
        val json = kotlinx.serialization.json.Json { encodeDefaults = false }
        val text = json.encodeToString(SeenClip.serializer(), cadence(Answer.NO, match = FrameRateMatch.SEAMLESS).second)
        assertFalse("source" in text, text)
        assertEquals(FrameRateMatch.SEAMLESS, json.decodeFromString(SeenClip.serializer(), text).frameRateMatch)
    }

    // ---- The later answer counts ----

    @Test fun theLaterAnswerCountsWhoeverGaveIt() {
        // The person said HDR10 showed; later the phone's stand-in (kept under its own id) measured it didn't.
        val personThenPhone = mapOf(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1),
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.NO, "peaks:HDR10", "HDR highlights · HDR10", 2, phone = Words.plain(flatWords)),
        )
        val a = TvCheck.answers(personThenPhone)
        assertEquals(setOf("hdr10"), a.keys)
        assertEquals(Answer.NO, a.getValue("hdr10").answer)
        assertEquals("HDR10", a.getValue("hdr10").format)
        assertEquals(CheckSource.PHONE, a.getValue("hdr10").source)
        assertFalse(TvCheck.showedHdr(personThenPhone))
        // The other way round: the person's later answer wins.
        val phoneThenPerson = mapOf(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 3),
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.NO, "peaks:HDR10", "HDR highlights · HDR10", 2, phone = Words.plain(flatWords)),
        )
        assertEquals(CheckSource.YOU, TvCheck.answers(phoneThenPerson).getValue("hdr10").source)
        assertTrue(TvCheck.showedHdr(phoneThenPerson))
        // The black steps answer the black level, as the black level.
        assertEquals(TvCheck.BLACK_LEVEL, TvCheck.answers(mapOf(PhoneWatch.BLACK_STEPS_CLIP to SeenClip(Answer.NO, TvCheck.BLACK_STEPS, "Black steps", 1, phone = Words.plain("x")))).values.single().format)
    }

    @Test fun yourSetupSaysWhichSourceTheLaterAnswerCameFrom() {
        val display = DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10"))
        val phoneLater = YourSetup.hdr(display, Answered.of(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1),
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.NO, "peaks:HDR10", "HDR highlights · HDR10", 2, phone = Words.plain(flatWords)),
        ))
        assertEquals(YourSetup.State.FIX, phoneLater.state)
        assertEquals(CheckSource.PHONE, phoneLater.source)
        assertTrue("HDR10: $flatWords" in phoneLater.evidence, phoneLater.evidence)
        assertTrue(phoneLater.evidenceLine.endsWith(" · measured by your phone"), phoneLater.evidenceLine)
        val personLater = YourSetup.hdr(display, Answered.of(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 3),
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.NO, "peaks:HDR10", "HDR highlights · HDR10", 2, phone = Words.plain(flatWords)),
        ))
        assertEquals(YourSetup.State.GOOD, personLater.state)
        assertEquals(CheckSource.YOU, personLater.source)
        assertEquals("HDR reaches the TV (you answered)", personLater.brief)
    }

    // ---- HDR: the TV check's advice, What this device plays, the fixer ----

    @Test fun hdrMeasuredByThePhoneOffersWhatAPersonsAnswerDoes() {
        val unreported = dtsCaps(hdr = emptySet())
        for (yes in listOf(hdr10(Answer.YES), withoutPhone(hdr10(Answer.YES)))) {
            val advice = TvCheck.advice(mapOf(yes), unreported, PlaybackSettings()).single { it.change != null }
            assertEquals(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")), advice.change)
            assertEquals("Set HDR10 to Always", advice.changeLabel)
        }
        assertTrue(TvCheck.advice(mapOf(hdr10(Answer.YES)), unreported, PlaybackSettings()).first().text.startsWith("Your phone measured HDR10 on the TV"))
        // Not shown though set to Always: back to Automatic, either way.
        val always = PlaybackSettings(overrides = mapOf(PlaybackSettings.hdrId("HDR10") to Override.ALWAYS))
        for (no in listOf(hdr10(Answer.NO), withoutPhone(hdr10(Answer.NO)))) {
            assertEquals(SettingsChange.ClearOverride(PlaybackSettings.hdrId("HDR10")), TvCheck.advice(mapOf(no), dtsCaps(), always).first { it.change != null }.change)
        }
        // What this device plays: the same disagreement and fix, the phone named.
        val row = DevicePlays.rows(unreported, settings(hdr10(Answer.YES))).first { it.id == PlaybackSettings.hdrId("HDR10") }
        assertEquals(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")), row.fix)
        assertEquals("Your phone measured it on the TV, though Android does not report it", row.disagreement)
        assertEquals("TV check: shown (measured by your phone: $peaksWords)", row.checks)
        val notShown = DevicePlays.rows(dtsCaps(), settings(hdr10(Answer.NO))).first { it.id == PlaybackSettings.hdrId("HDR10") }
        assertEquals(SettingsChange.ConvertHere(PlaybackSettings.hdrId("HDR10")), notShown.fix)
        assertEquals("Android reports it, but your phone measured it not shown on the TV", notShown.disagreement)
    }

    @Test fun theFixerLeadsWithThePhonesDisagreementAlike() {
        val source = dev.nitrate.core.model.MediaSource("s", "mkv", 40_000_000, listOf(
            dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10"),
            dev.nitrate.core.model.MediaStream(1, dev.nitrate.core.model.StreamKind.AUDIO, codec = "dts", channels = 6),
        ))
        val plan = dev.nitrate.core.model.PlaybackPlan("a", "/Videos/a/main.m3u8", dev.nitrate.core.model.PlayMethod.TRANSCODE, "p", source,
            isHls = true, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = listOf("VideoRangeTypeNotSupported", "AudioCodecNotSupported"))
        val d = PlaybackDoctor.diagnose(plan, dtsCaps(hdr = emptySet()), settings(hdr10(Answer.YES), dts(Answer.NO)))
        val changes = d.findings.flatMap { it.fixes }.filterIsInstance<PlaybackFix.Change>().map { it.change }
        assertTrue(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")) in changes, changes.toString())
        assertTrue(SettingsChange.DecodeHere("dts") in changes, changes.toString())
    }

    @Test fun hdrToSdrAndTheBaselineTakeThePhonesAnswer() {
        val shown = settings(hdr10(Answer.YES))
        assertEquals(ToneMapping.Evidence.PHONE, ToneMapping.evidence(shown, ToneMapping.Transfer.PQ))
        assertEquals(ToneMapping.Evidence.TV_CHECK, ToneMapping.evidence(settings(withoutPhone(hdr10(Answer.YES))), ToneMapping.Transfer.PQ))
        // The phone's later No outweighs the person's earlier Yes: decoder asked for SDR again.
        val laterNo = Answered.of(
            "hdr10" to SeenClip(Answer.YES, "HDR10", "HDR10 · 4K", 1),
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.NO, "peaks:HDR10", "HDR highlights · HDR10", 2, phone = Words.plain(flatWords)),
        )
        assertNull(ToneMapping.evidence(laterNo, ToneMapping.Transfer.PQ))
        // Shown while Android listed none: Android's HDR list isn't trusted, every picture clip played.
        val baseline = Baseline(emptySet(), null, null)
        val hdrClip = CheckClip("hdr10", "HDR10 · 4K", "Picture", "HDR10", "")
        assertEquals("The screen takes no HDR", baseline.known(hdrClip))
        assertNull(baseline.known(hdrClip, mapOf(hdr10(Answer.YES, displayHdr = emptySet()))))
        assertNull(baseline.known(CheckClip(PhoneWatch.PEAKS_HLG, "HDR highlights · HLG", "Look", "peaks:HLG", ""), mapOf(hdr10(Answer.YES, displayHdr = emptySet()))))
    }

    @Test fun yourSetupWhenTheTvShowsHdrTheBoxDoesntReport() {
        val v = YourSetup.hdr(DisplaySeen(3840, 2160, 60f), settings(hdr10(Answer.YES)))
        assertEquals(YourSetup.State.FIX, v.state)
        assertEquals("Your TV shows HDR10 · the box does not report it", v.headline)
        kotlin.test.assertEquals(listOf(SettingsChange.ForceAllow(PlaybackSettings.hdrId("HDR10")) to "Set HDR10 to Always"), v.offers.map { it.change to it.label.english() })
        assertEquals(CheckSource.PHONE, v.source)
        // Once set, good.
        val set = v.offers.single().change.apply(settings(hdr10(Answer.YES)))
        assertEquals(YourSetup.State.GOOD, YourSetup.hdr(DisplaySeen(3840, 2160, 60f), set).state)
    }

    // ---- Sound: silence is No ----

    @Test fun silenceOnASoundSentUntouchedOffersWhatAPersonsNoDoes() {
        val phone = TvCheck.advice(mapOf(dts(Answer.NO)), dtsCaps(), PlaybackSettings()).single()
        val person = TvCheck.advice(mapOf(withoutPhone(dts(Answer.NO))), dtsCaps(), PlaybackSettings()).single()
        assertEquals(SettingsChange.DecodeHere("dts"), phone.change)
        assertEquals(person.change, phone.change)
        assertEquals("Decode DTS here", phone.changeLabel)
        assertTrue("your phone heard nothing from the receiver" in phone.text, phone.text)
        assertTrue("the receiver did not show it" in person.text, person.text)
        // Nothing decodes it here: the server converts it, offered alike.
        assertEquals(SettingsChange.ConvertHere("dts"), TvCheck.advice(mapOf(dts(Answer.NO)), dtsCaps(decodes = false), PlaybackSettings()).single().change)
        // Chosen already (decoded here, or Server converts in Formats): settled, nothing offered.
        assertTrue(TvCheck.advice(mapOf(dts(Answer.NO)), dtsCaps(), PlaybackSettings(decodeHere = setOf("dts"))).isEmpty())
        assertTrue(TvCheck.advice(mapOf(dts(Answer.NO)), dtsCaps(), PlaybackSettings(overrides = mapOf("dts" to Override.NEVER))).isEmpty())
        // Offered, never made: the settings stay as they were until the change is applied.
        val s = settings(dts(Answer.NO))
        TvCheck.advice(s.deviceCheck!!.seen, dtsCaps(), s)
        assertTrue("dts" !in s.decodeHere)
        assertEquals(setOf("dts"), phone.change!!.apply(s).decodeHere)
    }

    @Test fun silenceInWhatThisDevicePlaysAndYourSetup() {
        val row = DevicePlays.rows(dtsCaps(), settings(dts(Answer.NO))).first { it.id == "dts" }
        assertEquals(SettingsChange.DecodeHere("dts"), row.fix)
        assertEquals("Decode DTS here", row.fixLabel)
        assertTrue(row.disagreement!!.startsWith("Sent untouched, but your phone heard nothing from the receiver"), row.disagreement)
        assertEquals("TV check: your phone heard nothing", row.checks)
        assertEquals(row.fix, DevicePlays.rows(dtsCaps(), settings(withoutPhone(dts(Answer.NO)))).first { it.id == "dts" }.fix)
        // Decoded here by choice: no longer a disagreement.
        assertNull(DevicePlays.rows(dtsCaps(), settings(dts(Answer.NO), base = PlaybackSettings(decodeHere = setOf("dts")))).first { it.id == "dts" }.disagreement)
        // Your setup: the check outranks what the output claims, with the same offer.
        val output = SoundOutput(OutputKind.HDMI, "AVR", 8, claims = listOf("ac3", "eac3", "dts"))
        val v = YourSetup.sound(output, settings(dts(Answer.NO)), dtsCaps())
        assertEquals(YourSetup.State.FIX, v.state)
        assertEquals("No sound from the receiver for DTS in the check", v.headline)
        assertTrue("DTS: $silence" in v.evidence, v.evidence)
        assertEquals(CheckSource.PHONE, v.source)
        kotlin.test.assertEquals(listOf(SettingsChange.DecodeHere("dts") to "Decode DTS here"), v.offers.map { it.change to it.label.english() })
        assertEquals("The receiver did not show DTS in the check", YourSetup.sound(output, settings(withoutPhone(dts(Answer.NO))), dtsCaps()).headline)
        assertEquals(YourSetup.State.GOOD, YourSetup.sound(output, settings(dts(Answer.NO), base = PlaybackSettings(decodeHere = setOf("dts"))), dtsCaps()).state)
        // How it plays quotes the phone.
        assertEquals(listOf("DTS 5.1: your phone heard nothing from the receiver in the check"), TvCheck.quoted(mapOf(dts(Answer.NO)), null, "dts"))
    }

    @Test fun silenceOnSoundDecodedHereSaysCheckTheWayToTheReceiver() {
        val advice = TvCheck.advice(mapOf(dts(Answer.NO, passthrough = false)), dtsCaps(), PlaybackSettings())
        assertTrue(advice.any { "decoded here rather than sent untouched" in it.text })
        assertTrue(advice.any { "your phone heard nothing" in it.text && it.change == null })
    }

    // ---- Black level ----

    @Test fun blackLevelFromThePhone() {
        val crushed = "The darkest step did not show: blacks crushed"
        val advice = TvCheck.advice(mapOf(blackLevel(Answer.NO, crushed)), dtsCaps(), PlaybackSettings()).single()
        assertTrue(advice.text.startsWith("The black level looked wrong. Your phone measured: The darkest step did not show: blacks crushed. The box and the TV disagree about the colour range"), advice.text)
        assertTrue(TvCheck.advice(mapOf(blackLevel(Answer.NO, null)), dtsCaps(), PlaybackSettings()).single().text.startsWith("The black level looked wrong: "))
        val v = YourSetup.blackLevel(settings(blackLevel(Answer.NO, crushed)))!!
        assertEquals(YourSetup.State.FIX, v.state)
        assertTrue(v.evidence.startsWith(crushed), v.evidence)
        assertEquals(CheckSource.PHONE, v.source)
        assertEquals(YourSetup.State.GOOD, YourSetup.blackLevel(settings(blackLevel(Answer.YES, "Every step above black showed, and nothing below it")))!!.state)
        assertEquals(CheckSource.YOU, YourSetup.blackLevel(settings(blackLevel(Answer.YES, null)))!!.source)
        assertNull(YourSetup.blackLevel(PlaybackSettings()))
        // In the page's order, after HDR.
        val areas = YourSetup.verdicts(DisplaySeen(3840, 2160, 60f), null, settings(blackLevel(Answer.NO, crushed))).map { it.area }
        assertEquals(areas.indexOf(YourSetup.Area.HDR) + 1, areas.indexOf(YourSetup.Area.BLACK_LEVEL))
        // The phone's black steps kept under their own id count for the black level too.
        val standIn = settings(PhoneWatch.BLACK_STEPS_CLIP to SeenClip(Answer.NO, TvCheck.BLACK_STEPS, "Black steps", 1, phone = Words.plain(crushed)))
        assertEquals(YourSetup.State.FIX, YourSetup.blackLevel(standIn)!!.state)
        assertTrue(TvCheck.advice(standIn.deviceCheck!!.seen, dtsCaps(), standIn).any { "colour range" in it.text })
    }

    // ---- Film motion ----

    @Test fun measuredJudderOutranksTheScreenAndOffersMatchFrameRate() {
        val takes24 = DisplaySeen(3840, 2160, 60f, filmRate = true)
        val judder = settings(cadence(Answer.NO, match = FrameRateMatch.SEAMLESS), base = PlaybackSettings(frameRateMatch = FrameRateMatch.SEAMLESS))
        // The screen's modes alone would say good; the measurement says it judders.
        assertEquals(YourSetup.State.GOOD, YourSetup.film(takes24, PlaybackSettings(frameRateMatch = FrameRateMatch.SEAMLESS))!!.state)
        val v = YourSetup.film(takes24, judder)!!
        assertEquals(YourSetup.State.FIX, v.state)
        assertEquals("Films judder (measured by your phone)", v.headline)
        kotlin.test.assertEquals(listOf(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS) to "Set Match frame rate to Always"), v.offers.map { it.change to it.label.english() })
        assertTrue(v.evidence.startsWith(judderWords), v.evidence)
        assertEquals(v.evidence, v.evidenceLine, "the headline says it was measured already")
        assertEquals(v.headline, v.brief)
        // The TV check's advice offers the same change.
        assertEquals(SettingsChange.MatchFrameRate(FrameRateMatch.ALWAYS), TvCheck.advice(judder.deviceCheck!!.seen, dtsCaps(), judder).single().change)
        // Even where the box can't tell what the screen takes.
        assertEquals(YourSetup.State.FIX, YourSetup.film(null, judder)!!.state)
    }

    @Test fun measuredEvenMotionIsGood() {
        val even = settings(cadence(Answer.YES, match = FrameRateMatch.ALWAYS), base = PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS))
        val v = YourSetup.film(DisplaySeen(3840, 2160, 60f, filmRate = false), even)!!
        assertEquals(YourSetup.State.GOOD, v.state)
        assertEquals("Films play at their own rate (measured by your phone)", v.headline)
        assertTrue(TvCheck.advice(even.deviceCheck!!.seen, dtsCaps(), even).isEmpty())
    }

    @Test fun judderThoughAlwaysAndAMeasurementUnderAnotherSetting() {
        // Measured with Always: the TV itself, nothing to set.
        val always = PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS)
        val stuck = settings(cadence(Answer.NO, match = FrameRateMatch.ALWAYS), base = always)
        assertTrue(YourSetup.film(null, stuck)!!.offers.isEmpty())
        assertTrue("even with refresh-rate matching Always" in YourSetup.film(null, stuck)!!.evidence)
        assertNull(TvCheck.advice(stuck.deviceCheck!!.seen, dtsCaps(), stuck).single().change)
        // Measured with Off, then the offer taken: not measured since, never "judders though Always".
        val since = settings(cadence(Answer.NO, match = FrameRateMatch.OFF), base = always)
        val v = YourSetup.film(DisplaySeen(3840, 2160, 60f, filmRate = true), since)!!
        assertEquals(YourSetup.State.NOT_SURE, v.state)
        assertEquals("Not measured since refresh-rate matching changed", v.headline)
        assertTrue("check film motion with your phone again" in v.evidence, v.evidence)
        val advice = TvCheck.advice(since.deviceCheck!!.seen, dtsCaps(), since).single()
        assertNull(advice.change)
        assertTrue("check film motion with your phone again" in advice.text)
        // Measured even with Always, then set to Off: the screen's own verdict, with what was measured then.
        val off = settings(cadence(Answer.YES, match = FrameRateMatch.ALWAYS), base = PlaybackSettings(frameRateMatch = FrameRateMatch.OFF))
        val back = YourSetup.film(DisplaySeen(3840, 2160, 60f, filmRate = true), off)!!
        assertEquals(YourSetup.State.FIX, back.state)
        assertTrue("Your phone measured even motion with refresh-rate matching Always; it is Off now" in back.evidence, back.evidence)
    }

    @Test fun howItPlaysQuotesThePhone() {
        val q = TvCheck.quoted(mapOf(hdr10(Answer.YES), cadence(Answer.NO, match = FrameRateMatch.OFF)), "HDR10", null, film = true, frameRateMatch = FrameRateMatch.OFF)
        assertEquals("HDR10: shown, measured by your phone in the TV check ($peaksWords)", q[0])
        assertEquals("Film motion juddered, measured by your phone in the TV check ($judderWords)", q[1])
        // Not a film: nothing about film motion. A person's answer reads as before.
        assertEquals(1, TvCheck.quoted(mapOf(hdr10(Answer.YES), cadence(Answer.NO)), "HDR10", null, film = false, frameRateMatch = FrameRateMatch.OFF).size)
        assertEquals(listOf("You saw the TV show HDR10 in the TV check"), TvCheck.quoted(mapOf(withoutPhone(hdr10(Answer.YES))), "HDR10", null))
        assertTrue(TvCheck.quoted(mapOf(cadence(Answer.NO, match = FrameRateMatch.OFF)), null, null, film = true, frameRateMatch = FrameRateMatch.ALWAYS).single().endsWith("with Match frame rate Off; it is Always now"))
    }

    @Test fun howItPlaysForAFileQuotesThePhonesHdrAndFilmMotion() {
        val source = dev.nitrate.core.model.MediaSource("s", "mkv", 40_000_000, listOf(
            dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10", frameRate = 23.976f),
            dev.nitrate.core.model.MediaStream(1, dev.nitrate.core.model.StreamKind.AUDIO, codec = "aac", channels = 2),
        ))
        val s = settings(hdr10(Answer.YES), cadence(Answer.NO, match = FrameRateMatch.SEAMLESS), base = PlaybackSettings(frameRateMatch = FrameRateMatch.SEAMLESS))
        val p = PlaybackPredictor.predict(source, DeliveryVerdict(PredictedDelivery.DIRECT, emptyList()), caps(), s)
        assertTrue(p.checked.any { it.startsWith("HDR10: shown, measured by your phone") }, p.checked.toString())
        assertTrue(p.checked.any { it.startsWith("Film motion juddered, measured by your phone") }, p.checked.toString())
    }

    // ---- The Checkup ----

    @Test fun aPhonesAnswerCountsAsAnsweredAndPhoneOnlyClipsAreNeverNewWithoutAPhone() {
        val catalog = listOf(
            CheckClip("hdr10", "HDR10 · 4K", "Picture", "HDR10", ""),
            CheckClip("look_blacklevel", "Black level", "Look", TvCheck.BLACK_LEVEL, ""),
            CheckClip("dts_51", "DTS 5.1", "Sound", "dts", ""),
            CheckClip(PhoneWatch.PEAKS_HDR10, "HDR highlights · HDR10", "Look", "peaks:HDR10", ""),
            CheckClip(PhoneWatch.BLACK_STEPS_CLIP, "Black steps", "Look", TvCheck.BLACK_STEPS, ""),
            CheckClip(PhoneWatch.CADENCE_CLIP, "Film motion · 23.976", "Look", TvCheck.CADENCE, ""),
        )
        // The phone answered the HDR10 question through its stand-in (kept under the stand-in's id) and the black level; the person DTS.
        val seen = mapOf(
            PhoneWatch.PEAKS_HDR10 to SeenClip(Answer.YES, "peaks:HDR10", "HDR highlights · HDR10", 1, phone = Words.plain(peaksWords)),
            blackLevel(Answer.YES, "ok"),
            withoutPhone(dts(Answer.YES)),
        )
        assertTrue(Checkup.newTvClips(seen.keys, catalog).isEmpty())
        // With a phone: only its own question not measured yet (film motion), never the stand-ins.
        assertEquals(listOf(PhoneWatch.CADENCE_CLIP), Checkup.newTvClips(seen.keys, catalog, phone = true).map { it.id })
        assertTrue(Checkup.newTvClips(seen.keys + PhoneWatch.CADENCE_CLIP, catalog, phone = true).isEmpty())
        val facts = CheckupFacts(tv = true, settings = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", seen = seen)), model = "Test TV", output = null, clips = catalog, companion = true)
        assertEquals(CheckupState.UP_TO_DATE, Checkup.items(facts).first { it.part == CheckupPart.TV_CHECK }.state)
        // New ones only with the phone watching: film motion just where not measured.
        val questions = catalog.filterNot(PhoneWatch::isPhoneOnly)
        assertEquals(listOf(PhoneWatch.CADENCE_CLIP), PhoneWatch.withPhone(emptyList(), catalog, answered = seen.keys).map { it.id })
        assertTrue(PhoneWatch.withPhone(emptyList(), catalog, answered = seen.keys + PhoneWatch.CADENCE_CLIP).isEmpty())
        assertTrue(PhoneWatch.CADENCE_CLIP in PhoneWatch.withPhone(questions, catalog).map { it.id })
    }

    // ---- Every line says where it came from ----

    @Test fun everyLineSaysWhereItCameFrom() {
        val output = SoundOutput(OutputKind.HDMI, "AVR", 8, claims = listOf("ac3", "eac3"))
        val s = settings(blackLevel(Answer.YES, null), base = PlaybackSettings(
            measuredSync = mapOf(output.key to MeasuredSync(Words.plain("AVR (HDMI)"), atMs = 5)),
            speakerLayouts = mapOf(output.key to SpeakerLayout.FIVE_ONE),
        ))
        val v = YourSetup.verdicts(DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10"), filmRate = true), output, s, EdidFacts(speakers = listOf("FL/FR", "LFE1", "FC", "BL/BR")))
            .associateBy { it.area }
        assertEquals(CheckSource.TV, v.getValue(YourSetup.Area.PICTURE).source)
        assertEquals(CheckSource.TV, v.getValue(YourSetup.Area.HDR).source)
        assertEquals(CheckSource.YOU, v.getValue(YourSetup.Area.BLACK_LEVEL).source)
        assertEquals(CheckSource.TV, v.getValue(YourSetup.Area.SOUND).source)
        assertEquals(CheckSource.TV, v.getValue(YourSetup.Area.SPEAKERS).source)
        assertEquals(CheckSource.PHONE_TIMED, v.getValue(YourSetup.Area.LIP_SYNC).source)
        assertTrue(v.getValue(YourSetup.Area.LIP_SYNC).evidenceLine.endsWith(" · timed by your phone"))
        assertEquals(CheckSource.SETTINGS, YourSetup.film(DisplaySeen(3840, 2160, 60f, filmRate = true), PlaybackSettings(frameRateMatch = FrameRateMatch.OFF))!!.source)
        assertEquals(CheckSource.YOU, YourSetup.hdr(DisplaySeen(3840, 2160, 60f), PlaybackSettings(tvHdr = false)).source)
        // Nothing read: no tag.
        val unknown = YourSetup.hdr(null, PlaybackSettings())
        assertNull(unknown.source)
        assertEquals(unknown.evidence, unknown.evidenceLine)
        assertEquals("4K at 60 Hz (read from the TV)", v.getValue(YourSetup.Area.PICTURE).brief)
    }
}

/** Settings with these TV check answers. */
private object Answered {
    fun of(vararg seen: Pair<String, SeenClip>) = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", seen = mapOf(*seen)))
}
