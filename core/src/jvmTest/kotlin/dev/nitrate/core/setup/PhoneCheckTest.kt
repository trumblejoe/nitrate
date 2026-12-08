package dev.nitrate.core.setup

import dev.nitrate.core.words.english
import dev.nitrate.core.words.english
import dev.nitrate.core.words.Words
import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.DeviceCheck
import dev.nitrate.core.playback.MeasuredSync
import dev.nitrate.core.playback.OutputKind
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.SeenClip
import dev.nitrate.core.playback.SoundOutput
import dev.nitrate.core.remote.RemotePrompt
import dev.nitrate.core.remote.RemoteSync
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Check with your phone: what the Checkup offers a phone, the sitting's words, and the TV's question to the phones. */
class PhoneCheckTest {
    private val denon = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
    private val cadence = CheckClip("look_cadence", "Film motion · 23.976", "Look", "cadence", "For the phone")
    private val clips = listOf(
        CheckClip("hdr10", "HDR10", "Picture", "HDR10", "HDR badge"),
        CheckClip("dts", "DTS", "Sound", "dts", "DTS on the receiver"),
        cadence,
    )
    private val timed = mapOf(AvSync.deviceKey(denon.key, tunneled = false) to MeasuredSync(Words.plain("Denon"), mapOf("ac3" to 40), atMs = 100))

    private fun seen(vararg ids: String) = ids.associateWith { SeenClip(Answer.YES, it, it, 10) }
    private fun facts(s: PlaybackSettings, clips: List<CheckClip>? = this.clips) =
        CheckupFacts(tv = true, settings = s, model = "Box", output = denon, clips = clips, timeable = emptyList(), companion = clips?.isNotEmpty() == true)
    private fun plan(s: PlaybackSettings, clips: List<CheckClip>? = this.clips) = facts(s, clips).let { PhoneCheck.plan(Checkup.items(it), it) }

    @Test fun `nothing run yet, the phone runs both parts, all of the TV check`() {
        assertEquals(PhoneCheckPlan(tvCheck = true, onlyNew = false, audioSync = true), plan(PlaybackSettings()))
    }

    @Test fun `only new clips due, the phone runs only those`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", seen = seen("hdr10")), measuredSync = timed)
        assertEquals(PhoneCheckPlan(tvCheck = true, onlyNew = true, audioSync = false), plan(s))
    }

    @Test fun `a question only a phone answers, never measured, is new for a phone though the check is up to date`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", seen = seen("hdr10", "dts")), measuredSync = timed)
        val items = Checkup.items(facts(s))
        assertEquals(CheckupState.UP_TO_DATE, items.first { it.part == CheckupPart.TV_CHECK }.state)
        assertEquals(PhoneCheckPlan(tvCheck = true, onlyNew = true, audioSync = false), plan(s))
        // Film motion measured: nothing left for a phone.
        assertNull(plan(s.copy(deviceCheck = DeviceCheck(10, "Box", seen = seen("hdr10", "dts", "look_cadence")))))
        // A phone that couldn't tell (its camera too slow) leaves it Not sure: not offered again and again.
        val unsure = seen("hdr10", "dts") + ("look_cadence" to SeenClip(Answer.UNSURE, "cadence", "Film motion", 10, phone = Words.plain("too slow")))
        assertNull(plan(s.copy(deviceCheck = DeviceCheck(10, "Box", seen = unsure))))
    }

    @Test fun `audio sync alone when the TV check is done`() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", seen = seen("hdr10", "dts", "look_cadence")))
        assertEquals(PhoneCheckPlan(tvCheck = false, onlyNew = false, audioSync = true), plan(s))
    }

    @Test fun `without the Companion there is nothing for a phone`() {
        assertNull(plan(PlaybackSettings(), clips = emptyList()))
    }

    @Test fun `the Checkup says which due parts the phone can do`() {
        val items = Checkup.items(facts(PlaybackSettings()))
        assertEquals("With your phone: fewer questions", PhoneCheck.line(items.first { it.part == CheckupPart.TV_CHECK })?.english())
        assertEquals("With your phone: it times the audio", PhoneCheck.line(items.first { it.part == CheckupPart.AUDIO_SYNC })?.english())
        assertNull(PhoneCheck.line(items.first { it.part == CheckupPart.PLAYBACK_TEST }))
        val done = Checkup.items(facts(PlaybackSettings(deviceCheck = DeviceCheck(10, "Box", seen = seen("hdr10", "dts")))))
        assertNull(PhoneCheck.line(done.first { it.part == CheckupPart.TV_CHECK }))
    }

    @Test fun `where the sitting is, in words`() {
        val both = PhoneCheckPlan()
        assertEquals("1 of 2 · TV & receiver check", PhoneCheck.step(both, PhonePart.TV_CHECK).english())
        assertEquals("2 of 2 · Audio sync", PhoneCheck.step(both, PhonePart.AUDIO_SYNC).english())
        assertEquals("Audio sync", PhoneCheck.step(PhoneCheckPlan(tvCheck = false), PhonePart.AUDIO_SYNC).english())
        assertEquals("TV & receiver check, then audio sync", PhoneCheck.words(both).english())
        assertEquals("TV & receiver check (new ones only)", PhoneCheck.words(PhoneCheckPlan(onlyNew = true, audioSync = false)).english())
        assertTrue(PhoneCheckPlan(tvCheck = false, audioSync = false).isEmpty)
    }

    @Test fun `the sitting goes on to audio sync only when the TV finished its check`() {
        assertTrue(PhoneCheck.goesOn(null))
        assertTrue(PhoneCheck.goesOn(PhoneCheck.NOTHING_NEW))
        assertTrue(PhoneCheck.goesOn(PhoneCheck.NOTHING_HERE))
        assertFalse(PhoneCheck.goesOn("Stopped on the TV"))
        assertFalse(PhoneCheck.goesOn("The TV check closed"))
        assertFalse(PhoneCheck.goesOn("Requires the Nitrate Companion on your server"))
        // The TV forgot a phone it stopped hearing from (and told it so): the check went on without it.
        assertFalse(PhoneCheck.goesOn(dev.nitrate.core.playback.PhoneWatch.WENT_QUIET))
    }

    @Test fun `the TV's question to its phones travels with what to run, and its answer comes back`() {
        val plan = PhoneCheckPlan(tvCheck = true, onlyNew = true, audioSync = true)
        val p = PhoneCheck.prompt("phonecheck-1", "tv-1", "Living room TV", plan)
        assertEquals(RemotePrompt.Kind.CHECK_WITH_PHONE, p.kind)
        assertEquals("Living room TV", p.title)
        assertEquals("TV & receiver check (new ones only), then audio sync", PhoneCheck.words(assertNotNull(p.check)).english())
        val back = assertNotNull(RemotePrompt.decode(RemotePrompt.encode(p)))
        assertEquals(p, back)
        assertEquals(plan, back.check)
        assertEquals(listOf(PhoneCheck.CHOICE_OPEN, PhoneCheck.CHOICE_LATER), back.choices.map { it.id })
        assertEquals("phonecheck-1" to PhoneCheck.CHOICE_OPEN, RemotePrompt.readAnswer(RemotePrompt.answer(p.id, PhoneCheck.CHOICE_OPEN)))
        // A question with no plan (the player's) reads as before.
        assertNull(RemotePrompt.decode(RemotePrompt.encode(RemotePrompt("p", RemotePrompt.Kind.UP_NEXT, "tv-1", "Up next", null, emptyList())))?.check)
    }

    @Test fun `a phone's New ones only reaches the TV with its watching`() {
        val watch = RemoteSync(RemoteSync.Kind.WATCH, "watch-1", deviceLabel = Words.plain("Pixel 8"), onlyNew = true)
        assertEquals(watch, RemoteSync.decode(RemoteSync.encode(watch)))
        assertFalse(RemoteSync.decode(RemoteSync.encode(watch.copy(onlyNew = false)))!!.onlyNew)
    }
}
