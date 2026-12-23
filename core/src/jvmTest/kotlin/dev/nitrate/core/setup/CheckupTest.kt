package dev.nitrate.core.setup

import dev.nitrate.core.words.Words

import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.CheckedClip
import dev.nitrate.core.playback.DeviceCheck
import dev.nitrate.core.playback.EdidFacts
import dev.nitrate.core.playback.MeasuredSync
import dev.nitrate.core.playback.OutputKind
import dev.nitrate.core.playback.Outcome
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackTest
import dev.nitrate.core.playback.SeenClip
import dev.nitrate.core.playback.SoundOutput
import dev.nitrate.core.playback.SoundTimingResult
import dev.nitrate.core.playback.SpeakerLayout
import dev.nitrate.core.playback.TimingVerdict
import dev.nitrate.core.words.english
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CheckupTest {
    private val denon = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
    private val clips = listOf(
        CheckClip("hdr10", "HDR10", "Picture", "HDR10", "HDR badge"),
        CheckClip("dts", "DTS", "Sound", "dts", "DTS on the receiver"),
    )
    private val allPlayed = PlaybackTest.CLIPS.associate { it.key to CheckedClip(Outcome.PASSED) }

    private fun facts(s: PlaybackSettings, output: SoundOutput? = denon, report: EdidFacts? = null) = CheckupFacts(
        tv = true, settings = s, model = "Box", output = output, report = report, clips = clips, timeable = listOf("dts"), companion = true,
    )

    private fun item(s: PlaybackSettings, part: CheckupPart, output: SoundOutput? = denon, report: EdidFacts? = null) =
        Checkup.items(facts(s, output, report)).first { it.part == part }

    private fun seen(at: Long) = SeenClip(Answer.YES, "HDR10", "HDR10", at)

    @Test fun `nothing run yet, every check is to do, the due ones first`() {
        val items = Checkup.items(facts(PlaybackSettings()))
        assertEquals(CheckupPart.entries.toSet(), items.map { it.part }.toSet())
        assertTrue(items.all { it.state == CheckupState.TO_DO })
        assertEquals(listOf("New audio output: DENON-AVR (HDMI)"), items.first { it.part == CheckupPart.SPEAKERS }.reasons)
    }

    @Test fun `a phone or computer has only its speakers, and none for a stereo output`() {
        val phone = facts(PlaybackSettings()).copy(tv = false)
        assertEquals(listOf(CheckupPart.SPEAKERS), Checkup.items(phone).map { it.part })
        assertTrue(Checkup.items(phone.copy(output = SoundOutput(OutputKind.entries.first { it.stereoOnly }, "", 2))).isEmpty())
    }

    @Test fun `clips an update added are new parts, run on their own`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", clips = allPlayed - PlaybackTest.CLIPS.last().key, seen = mapOf("hdr10" to seen(10))))
        val test = item(s, CheckupPart.PLAYBACK_TEST)
        assertEquals(CheckupState.NEW_PARTS, test.state)
        assertEquals(listOf(PlaybackTest.CLIPS.last().key), test.newParts)
        val tv = item(s, CheckupPart.TV_CHECK)
        assertEquals(CheckupState.NEW_PARTS, tv.state)
        assertEquals(listOf("dts"), tv.newParts)
        assertEquals(listOf("1 new clip"), tv.reasons)
    }

    @Test fun `a check run on another model is run again`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Other box", clips = allPlayed))
        assertEquals(CheckupState.RUN_AGAIN, item(s, CheckupPart.PLAYBACK_TEST).state)
    }

    @Test fun `a system update after the playback test asks for it again`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", clips = allPlayed, system = "Android 11 · PS7614"))
        val same = Checkup.items(facts(s).copy(system = "Android 11 · PS7614")).first { it.part == CheckupPart.PLAYBACK_TEST }
        assertEquals(CheckupState.UP_TO_DATE, same.state)
        val updated = Checkup.items(facts(s).copy(system = "Android 11 · PS7633")).first { it.part == CheckupPart.PLAYBACK_TEST }
        assertEquals(listOf("This device's software was updated"), updated.reasons)
        // Not known here (or not kept with an older test): nothing to say.
        assertEquals(CheckupState.UP_TO_DATE, item(s.copy(deviceCheck = s.deviceCheck!!.copy(system = "")), CheckupPart.PLAYBACK_TEST).state)
    }

    @Test fun `a new TV or receiver after a check asks for it again`() {
        val check = DeviceCheck(10, "Box", clips = allPlayed, seen = clips.associate { it.id to seen(100) },
            sound = mapOf("dts" to SoundTimingResult("dts", TimingVerdict.STEADY, atMs = 100)))
        val before = PlaybackSettings(deviceCheck = check, hdmi = HdmiStamp("a", "DON DENON-AVR", sinceMs = 50))
        assertEquals(CheckupState.UP_TO_DATE, item(before, CheckupPart.TV_CHECK).state)
        assertEquals(CheckupState.UP_TO_DATE, item(before, CheckupPart.SOUND_TIMING).state)
        val after = before.copy(hdmi = HdmiStamp("b", "SNY Bravia", sinceMs = 500))
        assertEquals(CheckupState.RUN_AGAIN, item(after, CheckupPart.TV_CHECK).state)
        assertEquals(listOf("TV or receiver changed: SNY Bravia"), item(after, CheckupPart.SOUND_TIMING).reasons)
    }

    @Test fun `audio sync measured here is up to date, a starting point asks to be timed`() {
        val key = AvSync.deviceKey(denon.key, tunneled = false)
        val measured = PlaybackSettings(measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 100)))
        assertEquals(CheckupState.UP_TO_DATE, item(measured, CheckupPart.AUDIO_SYNC).state)
        val reported = PlaybackSettings(measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), base = 30, atMs = 100)))
        assertEquals(CheckupState.RUN_AGAIN, item(reported, CheckupPart.AUDIO_SYNC).state)
        val elsewhere = PlaybackSettings(measuredSync = mapOf("HDMI:Other" to MeasuredSync(Words.plain("Other"), mapOf("ac3" to 40), atMs = 100)))
        assertEquals(listOf("Not timed for DENON-AVR (HDMI)"), item(elsewhere, CheckupPart.AUDIO_SYNC).reasons)
    }

    @Test fun `speakers chosen against what the receiver reports`() {
        val s = PlaybackSettings(speakerLayouts = mapOf(denon.key to SpeakerLayout.STEREO))
        val report = EdidFacts(name = "DENON-AVR", speakers = listOf("FL/FR", "LFE1", "FC", "RLC/RRC", "BL/BR"))
        assertEquals(CheckupState.RUN_AGAIN, item(s, CheckupPart.SPEAKERS, report = report).state)
        assertEquals(CheckupState.UP_TO_DATE, item(s, CheckupPart.SPEAKERS).state)
    }

    @Test fun `without the Companion its checks say so and aren't due`() {
        val f = facts(PlaybackSettings()).copy(clips = emptyList(), companion = false)
        val items = Checkup.items(f)
        assertEquals(CheckupState.NOT_HERE, items.first { it.part == CheckupPart.TV_CHECK }.state)
        assertEquals(CheckupState.NOT_HERE, items.first { it.part == CheckupPart.SOUND_TIMING }.state)
        assertEquals(3, Checkup.dueCount(items))
    }

    @Test fun `the HDMI device is noted, the first reading counting as no change`() {
        val r = EdidFacts(name = "DENON-AVR", maker = "DON", audioLatencyMs = 40)
        val first = Checkup.noteHdmi(PlaybackSettings(), r, 1000)
        assertEquals(0, first.hdmi?.sinceMs)
        assertEquals(first, Checkup.noteHdmi(first, r, 2000))
        assertEquals(first, Checkup.noteHdmi(first, null as EdidFacts?, 2000))
        assertEquals(3000, Checkup.noteHdmi(first, r.copy(audioLatencyMs = 60), 3000).hdmi?.sinceMs)
    }

    @Test fun `undo puts settings back and keeps what the checks found`() {
        val before = PlaybackSettings(audioDelayMs = 0, decodeHere = emptySet())
        val found = DeviceCheck(10, "Box", clips = allPlayed)
        val now = before.copy(audioDelayMs = 80, decodeHere = setOf("dts"), deviceCheck = found, hdmi = HdmiStamp("a", "x"))
        val snap = SettingsSnapshot("tvcheck", 5, before)
        val back = SettingsUndo.restore(now, snap)
        assertEquals(0, back.audioDelayMs)
        assertEquals(emptySet(), back.decodeHere)
        assertEquals(found, back.deviceCheck)
        assertEquals(now.hdmi, back.hdmi)
        val lines = SettingsUndo.changes(now, snap).map { it.setting.english() }
        assertTrue("Audio sync" in lines && "Decoded here" in lines, lines.toString())
        assertTrue(SettingsUndo.changes(back, snap).isEmpty())
    }

    @Test fun `undo keeps the user's own changes made during the sitting`() {
        val o = dev.nitrate.core.playback.Override.NEVER
        val before = PlaybackSettings(audioDelayMs = 0, eightBitOnly = setOf("hevc"))
        val snap = SettingsSnapshot("tvcheck", 5, before)
        // A check: DTS converted, H.264 10-bit allowed, the audio delay set.
        val checked = before.copy(audioDelayMs = 80, overrides = mapOf("dts" to o), tenBitAllowed = setOf("h264"))
        // The user, after: H.264 4:2:2 converted, HEVC 8-bit only taken off, frame rate matched.
        val mine = checked.copy(overrides = checked.overrides + ("h264-422" to o), eightBitOnly = emptySet(), frameRateMatch = dev.nitrate.core.playback.FrameRateMatch.ALWAYS)
        val carried = snap.copy(settings = SettingsUndo.carry(checked, mine, snap.settings))
        val back = SettingsUndo.restore(mine, carried)
        // The checks' changes undone...
        assertEquals(0, back.audioDelayMs)
        assertEquals(emptySet(), back.tenBitAllowed)
        assertEquals(null, back.overrides["dts"])
        // ...the user's kept.
        assertEquals(o, back.overrides["h264-422"])
        assertEquals(emptySet(), back.eightBitOnly)
        assertEquals(dev.nitrate.core.playback.FrameRateMatch.ALWAYS, back.frameRateMatch)
        // Nothing the user did: the snapshot as it was.
        assertEquals(before, SettingsUndo.carry(mine, mine, before))
    }

    @Test fun `one snapshot per sitting`() {
        val s = PlaybackSettings()
        assertTrue(SettingsUndo.shouldTake(null, s, 0))
        val snap = SettingsSnapshot("playback", 1000, s)
        // Nothing changed since: a fresh one is as good.
        assertTrue(SettingsUndo.shouldTake(snap, s, 2000))
        val changed = s.copy(audioDelayMs = 40)
        assertFalse(SettingsUndo.shouldTake(snap, changed, 2000))
        assertTrue(SettingsUndo.shouldTake(snap, changed, 1000 + SettingsUndo.SITTING_MS + 1))
    }

    @Test fun `setup steps an update added are offered alone`() {
        val seen = setOf("PROFILE", "COPY_SETTINGS", "SOUND", "DONE")
        assertEquals(listOf(SetupStep.LOOK, SetupStep.SUBTITLES, SetupStep.SPOILERS, SetupStep.WIRING, SetupStep.MENU), Checkup.newSetupSteps(seen, SetupStep.entries))
        assertEquals(emptyList(), Checkup.newSetupSteps(SetupStep.entries.map { it.name }.toSet(), SetupStep.entries))
        // No setup finished here: nothing is new since one.
        assertEquals(emptyList(), Checkup.newSetupSteps(null, SetupStep.entries))
        val facts = SetupFacts(tv = true, profilesToAsk = true, backupsOffered = true, askSound = true, menuSuggestions = true)
        assertEquals(listOf(SetupStep.MENU, SetupStep.DONE), FirstRunSetup.steps(facts, only = setOf(SetupStep.MENU)))
        // How it's wired: asked on a TV playing over HDMI, after the backup offer and before the speakers.
        assertEquals(
            listOf(SetupStep.PROFILE, SetupStep.COPY_SETTINGS, SetupStep.WIRING, SetupStep.SOUND, SetupStep.MENU, SetupStep.DONE),
            FirstRunSetup.steps(facts.copy(wiring = true)),
        )
        assertTrue(SetupStep.WIRING !in FirstRunSetup.steps(facts.copy(tv = false, wiring = true)))
    }

    @Test fun `without the HDMI report a different TV counts only when seen again a minute later`() {
        val tv = Checkup.standIn(listOf("3840x2160@60.0", "1920x1080@60.0"), listOf("HDR10"), null)!!
        val other = Checkup.standIn(listOf("1920x1080@60.0"), emptyList(), null)!!
        val first = Checkup.noteHdmi(PlaybackSettings(), tv, 1_000)
        assertEquals(0, first.hdmi?.sinceMs)
        assertEquals("a TV · 4K · HDR10", first.hdmi?.label)
        // A TV off for a moment: noted as pending, then gone again when the TV is back.
        val blip = Checkup.noteHdmi(first, other, 2_000)
        assertEquals(tv.signature, blip.hdmi?.signature)
        assertEquals(other.signature, blip.hdmi?.pending)
        val back = Checkup.noteHdmi(blip, tv, 3_000)
        assertEquals(null, back.hdmi?.pending)
        assertEquals(0, back.hdmi?.sinceMs)
        // Seen again too soon: still waiting; a minute on: a new TV.
        val soon = Checkup.noteHdmi(blip, other, 2_000 + Checkup.CONFIRM_MS - 1)
        assertEquals(tv.signature, soon.hdmi?.signature)
        val confirmed = Checkup.noteHdmi(blip, other, 2_000 + Checkup.CONFIRM_MS)
        assertEquals(other.signature, confirmed.hdmi?.signature)
        assertEquals(2_000 + Checkup.CONFIRM_MS, confirmed.hdmi?.sinceMs)
    }

    @Test fun `the HDMI report counts at once, and switching between report and stand-in is no change`() {
        val r = EdidFacts(name = "DENON-AVR", maker = "DON")
        val reported = Checkup.noteHdmi(PlaybackSettings(hdmi = HdmiStamp("x", "x", sinceMs = 7)), r, 100)
        assertEquals(100, reported.hdmi?.sinceMs)
        val standIn = Checkup.noteHdmi(reported, Checkup.standIn(listOf("1920x1080@60.0"), emptyList(), denon), 200)
        assertEquals(100, standIn.hdmi?.sinceMs)
        assertEquals("DENON-AVR", standIn.hdmi?.label)
    }

    @Test fun `every sound output known, the one in use first`() {
        val headphones = SoundOutput(OutputKind.BLUETOOTH, "Buds", 2)
        val key = AvSync.deviceKey(denon.key, tunneled = false)
        val s = PlaybackSettings(
            speakerLayouts = mapOf(denon.key to SpeakerLayout.FIVE_ONE),
            measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 100)),
            receiverModels = mapOf("HDMI:SONOS" to "Beam"),
        )
        val outputs = Checkup.outputs(s, headphones)
        assertEquals(listOf("BLUETOOTH:Buds", denon.key, "HDMI:SONOS"), outputs.map { it.key })
        assertTrue(outputs.first().inUse && outputs.first().stereoOnly)
        assertEquals("Speakers 5.1 · Audio sync timed 100 · Not connected", Checkup.outputDetail(outputs[1]) { it.toString() })
        assertEquals("Speakers not set · Audio sync not timed · Beam · Not connected", Checkup.outputDetail(outputs[2]) { it.toString() })
        assertEquals("SONOS (HDMI)", outputs[2].label)
    }

    @Test fun `run what's due goes in the Checkup's order, and new reasons mark Settings again`() {
        val items = Checkup.items(facts(PlaybackSettings()))
        assertEquals(CheckupPart.entries.toList(), Checkup.runOrder(items).map { it.part })
        val keys = Checkup.reasonKeys(items)
        // A new sound output is a new reason.
        val later = Checkup.items(facts(PlaybackSettings(), output = SoundOutput(OutputKind.HDMI, "SONOS", 6)))
        assertTrue((Checkup.reasonKeys(later) - keys).isNotEmpty())
        assertEquals(items.count { it.due }, Checkup.summaryLines(items).size)
        assertEquals("Run what's due", Checkup.partTitle("run"))
    }

    @Test fun `a software update after a timing check brings it round again`() {
        val key = AvSync.deviceKey(denon.key, tunneled = false)
        val timed = PlaybackSettings(measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 100)))
        // The first reading is no change.
        val first = Checkup.noteVersion(timed, Checkup.VERSION_RECEIVER, "1.20", "Denon AVR-X3800H", 50)
        assertEquals(0, first.versions[Checkup.VERSION_RECEIVER]?.sinceMs)
        assertEquals(CheckupState.UP_TO_DATE, item(first, CheckupPart.AUDIO_SYNC).state)
        // Nothing read says nothing.
        assertEquals(first, Checkup.noteVersion(first, Checkup.VERSION_RECEIVER, null, "Denon AVR-X3800H", 200))
        val updated = Checkup.noteVersion(first, Checkup.VERSION_RECEIVER, "1.31", "Denon AVR-X3800H", 200)
        assertEquals(listOf("Receiver software was updated: Denon AVR-X3800H 1.31"), item(updated, CheckupPart.AUDIO_SYNC).reasons)
        // This device's own update, and one the user says happened.
        val system = Checkup.noteVersion(Checkup.noteVersion(timed, Checkup.VERSION_SYSTEM, "Android 11 · A", "This device", 50), Checkup.VERSION_SYSTEM, "Android 11 · B", "This device", 300)
        assertEquals(listOf("This device's software was updated"), item(system, CheckupPart.AUDIO_SYNC).reasons)
        assertEquals(listOf("TV or receiver was updated"), item(Checkup.saidUpdated(timed, 400), CheckupPart.AUDIO_SYNC).reasons)
        // Timed again afterwards: up to date.
        val again = Checkup.saidUpdated(timed, 400).let { it.copy(measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 500))) }
        assertEquals(CheckupState.UP_TO_DATE, item(again, CheckupPart.AUDIO_SYNC).state)
        // Undo keeps what was noted.
        assertEquals(updated.versions, SettingsUndo.restore(updated, SettingsSnapshot("run", 0, timed)).versions)
    }

    @Test fun `an admin's ask brings every check round once`() {
        val key = AvSync.deviceKey(denon.key, tunneled = false)
        val done = PlaybackSettings(
            deviceCheck = DeviceCheck(100, "Box", clips = allPlayed),
            measuredSync = mapOf(key to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 100)),
        )
        assertEquals(CheckupState.UP_TO_DATE, item(done, CheckupPart.PLAYBACK_TEST).state)
        val asked = Checkup.noteAsked(done, 500)
        assertEquals(listOf("Your server's admin asked for a checkup"), item(asked, CheckupPart.PLAYBACK_TEST).reasons)
        assertEquals(listOf("Your server's admin asked for a checkup"), item(asked, CheckupPart.AUDIO_SYNC).reasons)
        // The same ask again changes nothing; none, nothing.
        assertEquals(asked, Checkup.noteAsked(asked, 500))
        assertEquals(done, Checkup.noteAsked(done, null))
        // Run afterwards: up to date.
        val rerun = asked.copy(deviceCheck = DeviceCheck(600, "Box", clips = allPlayed))
        assertEquals(CheckupState.UP_TO_DATE, item(rerun, CheckupPart.PLAYBACK_TEST).state)
    }
}
