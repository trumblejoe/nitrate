package dev.nitrate.core.setup

import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * One calm setup after the first sign-in on a device, in place of separate prompts: each step is
 * skippable, one screen at a time, and only the ones that apply are shown.
 */
enum class SetupStep(val title: Words) {
    /** Who's watching: only with other saved accounts or PINs on this device. */
    PROFILE(words("setup_step_profile")),
    /** Copy another device's settings (the backup offer), or start fresh. */
    COPY_SETTINGS(words("setup_step_copy")),
    /** How Nitrate looks: a style ([SetupLook]) and Easy mode, for someone who hasn't chosen yet. */
    LOOK(words("setup_step_look")),
    /** Subtitles: their look, size and colour beside a sample, on a device where they were never changed. */
    SUBTITLES(words("setup_step_subtitles")),
    /** Whether to hide what gives unwatched titles away. */
    SPOILERS(words("setup_step_spoilers")),
    /** TV: how the box is wired to the TV and receiver ([dev.nitrate.core.playback.Wiring]), found or chosen. */
    WIRING(words("setup_step_wiring")),
    /** The speakers on the sound output in use (not for stereo-only outputs). */
    SOUND(words("setup_step_sound")),
    /** TV: the sound timing check ([dev.nitrate.core.playback.SoundTiming]), now or later. */
    SOUND_TIMING(words("setup_step_sound_timing")),
    /** TV: menu group suggestions and what goes in More. */
    MENU(words("setup_step_menu")),
    /** Where to change all of this later. */
    DONE(words("setup_step_done")),
}

/** What the device and account offer when the setup starts. */
data class SetupFacts(
    val tv: Boolean,
    /** Other accounts saved on this device, or PINs set on any. */
    val profilesToAsk: Boolean,
    /** Other devices' backups to copy from (the backup offer). */
    val backupsOffered: Boolean,
    /** The sound output in use would be asked about its speakers ([dev.nitrate.core.playback.Speakers.shouldAsk]). */
    val askSound: Boolean,
    /** TV: menu groups worth suggesting. */
    val menuSuggestions: Boolean,
    /** TV: surround formats passed through here that the sound timing check can time (needs the Companion). */
    val soundTiming: Boolean = false,
    /** TV: plays over HDMI, so how it's wired matters. */
    val wiring: Boolean = false,
    /** No look chosen yet, or the setup run again ([SetupLook.shouldAsk]). */
    val askLook: Boolean = false,
    /** Subtitles never changed here, or the setup run again ([SetupQuestions.subtitles]). */
    val askSubtitles: Boolean = false,
    /** The spoilers question never answered, or the setup run again ([SetupQuestions.spoilers]). */
    val askSpoilers: Boolean = false,
)

/** When the setup's questions of taste are asked: not yet answered, or the setup run [again] on purpose. */
object SetupQuestions {
    /** Subtitles are each device's own (a TV across the room isn't a phone in the hand). */
    fun subtitles(style: SubtitleStyle, again: Boolean = false): Boolean = again || style == SubtitleStyle()

    /** Spoiler hiding is the user's on every device, so an answer given anywhere counts. */
    fun spoilers(prefs: DisplayPrefs, again: Boolean = false): Boolean = again || !(prefs.hideSpoilers || prefs.spoilersAsked)
}

object FirstRunSetup {
    /**
     * The steps that apply, in order; "All set" always last. [only]: just these (the Checkup's "New
     * since your setup", so what was set before isn't asked again).
     */
    fun steps(facts: SetupFacts, only: Set<SetupStep>? = null): List<SetupStep> = all(facts).filter { only == null || it in only || it == SetupStep.DONE }

    private fun all(facts: SetupFacts): List<SetupStep> = buildList {
        if (facts.profilesToAsk) add(SetupStep.PROFILE)
        if (facts.backupsOffered) add(SetupStep.COPY_SETTINGS)
        if (facts.askLook) add(SetupStep.LOOK)
        if (facts.askSubtitles) add(SetupStep.SUBTITLES)
        if (facts.askSpoilers) add(SetupStep.SPOILERS)
        if (facts.tv && facts.wiring) add(SetupStep.WIRING)
        if (facts.askSound) add(SetupStep.SOUND)
        if (facts.tv && facts.soundTiming) add(SetupStep.SOUND_TIMING)
        if (facts.tv && facts.menuSuggestions) add(SetupStep.MENU)
        add(SetupStep.DONE)
    }

    /** "Step 2 of 3" for [step] among [steps] ("All set" isn't counted); null for "All set". */
    fun progress(steps: List<SetupStep>, step: SetupStep): Words? {
        if (step == SetupStep.DONE) return null
        val counted = steps.filter { it != SetupStep.DONE }
        val at = counted.indexOf(step)
        return if (at < 0) null else words("setup_progress", at + 1, counted.size)
    }

    /**
     * Whether the setup runs on this sign-in: never on a device that finished it, and never on one
     * that was already set up for this account before the setup existed (it answered the backup offer).
     */
    fun shouldRun(done: Boolean, accountSettledBefore: Boolean): Boolean = !done && !accountSettledBefore
}
