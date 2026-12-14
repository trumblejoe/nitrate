package dev.nitrate.core.playback

import dev.nitrate.core.model.AirDates
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/** Who set a format's choice ([PlaybackSettings.setBy]). Stored by name. */
@Serializable
enum class SetBySource { YOU, PLAYBACK_TEST, TV_CHECK, SOUND_SYNC, FIXER, YOUR_SETUP, OVERVIEW }

/** Who set a format's choice, and when. */
@Serializable
data class SetBy(val by: SetBySource, val atMs: Long)

/**
 * A sound format's choice in Formats: whether it ever goes to the receiver untouched, and which
 * decoder runs when it's decoded here. For formats a receiver can take untouched
 * ([AudioPath.BITSTREAM_CODECS]) all five; for the rest (always decoded here) Automatic, Nitrate's
 * decoder and Server converts. Kept as [PlaybackSettings.decodeHere] (decoded to PCM),
 * [PlaybackSettings.nitrateDecoder] and [Override.NEVER].
 */
enum class AudioChoice(val label: Words) {
    AUTOMATIC(words("ndec_automatic")),
    NITRATE(words("ndec_label")),
    PCM(words("fchoice_pcm")),
    PCM_NITRATE(words("fchoice_pcm_nitrate")),
    SERVER(words("psettings_server_converts")),
}

/**
 * Everything that decides how each format plays here, in one place: the choice ([audioChoice],
 * [NitrateDecoder.label] for pictures), who set it ([stamp], [setByWords]), and what will actually
 * happen ([audioPath]).
 */
object FormatChoices {
    /** A format's own settings: all empty or false is Automatic. */
    private fun stateOf(s: PlaybackSettings, id: String): List<Any?> = listOf(
        s.overrides[id], id in s.nitrateDecoder, id in s.decodeHere, s.codecMaxHeight[id], s.codecMaxLevel[id],
        s.codecMaxRefs[id], id in s.eightBitOnly, id in s.tenBitAllowed, id == "dts" && s.dtsCoreOnly,
    )

    private val AUTOMATIC_STATE = stateOf(PlaybackSettings(), "")

    /** Whether nothing is set for [id]. */
    fun isAutomatic(s: PlaybackSettings, id: String): Boolean = stateOf(s, id) == AUTOMATIC_STATE

    /** Every format with something set. */
    fun changed(s: PlaybackSettings): Set<String> =
        (s.overrides.keys + s.nitrateDecoder + s.decodeHere + s.codecMaxHeight.keys + s.codecMaxLevel.keys + s.codecMaxRefs.keys +
            s.eightBitOnly + s.tenBitAllowed + (if (s.dtsCoreOnly) setOf("dts") else emptySet())).toSet()

    /** [after] with each format whose settings changed from [before] marked as set by [by] at [nowMs] (Automatic again: unmarked). */
    fun stamp(before: PlaybackSettings, after: PlaybackSettings, by: SetBySource, nowMs: Long): PlaybackSettings {
        val ids = changed(before) + changed(after)
        var setBy = after.setBy
        for (id in ids) {
            if (stateOf(before, id) == stateOf(after, id)) continue
            setBy = if (isAutomatic(after, id)) setBy - id else setBy + (id to SetBy(by, nowMs))
        }
        // Marks for formats Automatic again by any route.
        setBy = setBy.filterKeys { !isAutomatic(after, it) }
        return if (setBy == after.setBy) after else after.copy(setBy = setBy)
    }

    /** "Set by the playback test, 14 Dec 2026"; null when Automatic. */
    fun setByWords(s: PlaybackSettings, id: String): Words? {
        if (isAutomatic(s, id)) return null
        val mark = s.setBy[id] ?: return words("fchoice_set_earlier")
        val date = AirDates.full(mark.atMs)
        return when (mark.by) {
            SetBySource.YOU -> words("fchoice_set_by_you", date)
            SetBySource.PLAYBACK_TEST -> words("fchoice_set_by_playback_test", date)
            SetBySource.TV_CHECK -> words("fchoice_set_by_tv_check", date)
            SetBySource.SOUND_SYNC -> words("fchoice_set_by_sound_sync", date)
            SetBySource.FIXER -> words("fchoice_set_by_fixer", date)
            SetBySource.YOUR_SETUP -> words("fchoice_set_by_your_setup", date)
            SetBySource.OVERVIEW -> words("fchoice_set_by_overview", date)
        }
    }

    /** Whether a receiver can take [id] untouched at all (so passing through is a question). */
    fun passable(id: String): Boolean = id in AudioPath.BITSTREAM_CODECS

    fun audioChoice(s: PlaybackSettings, id: String): AudioChoice = when {
        s.overrides[id] == Override.NEVER -> AudioChoice.SERVER
        id in s.decodeHere && id in s.nitrateDecoder -> AudioChoice.PCM_NITRATE
        id in s.decodeHere -> AudioChoice.PCM
        id in s.nitrateDecoder -> AudioChoice.NITRATE
        else -> AudioChoice.AUTOMATIC
    }

    /** The choices [id] offers here, in order: Nitrate's decoder only where it takes [id] and is in this app ([available]). */
    fun audioChoices(id: String, available: Boolean): List<AudioChoice> {
        val nitrate = available && NitrateDecoder.takes(id)
        return AudioChoice.entries.filter { c ->
            when (c) {
                AudioChoice.AUTOMATIC, AudioChoice.SERVER -> true
                AudioChoice.NITRATE -> nitrate
                AudioChoice.PCM -> passable(id)
                AudioChoice.PCM_NITRATE -> passable(id) && nitrate
            }
        }
    }

    /** [s] with [id] set to [choice]; "This device" (an old choice for sound) is let go of. */
    fun withAudio(s: PlaybackSettings, id: String, choice: AudioChoice): PlaybackSettings {
        val pcm = choice == AudioChoice.PCM || choice == AudioChoice.PCM_NITRATE
        val nitrate = choice == AudioChoice.NITRATE || choice == AudioChoice.PCM_NITRATE
        return s.copy(
            overrides = if (choice == AudioChoice.SERVER) s.overrides + (id to Override.NEVER) else s.overrides - id,
            nitrateDecoder = if (nitrate) s.nitrateDecoder + id else s.nitrateDecoder - id,
            decodeHere = if (pcm) s.decodeHere + id else s.decodeHere - id,
        )
    }

    /** The next sound choice for [id], as Formats steps through them. */
    fun nextAudio(s: PlaybackSettings, id: String, available: Boolean): PlaybackSettings {
        val all = audioChoices(id, available)
        val now = all.indexOf(audioChoice(s, id))
        return withAudio(s, id, all[(now + 1) % all.size])
    }

    /** How many channels this device's own decoder gave for [id]'s 5.1 in the playback test, when fewer than 5.1. */
    fun deviceFoldsTo(s: PlaybackSettings, id: String): Int? {
        val clip = PlaybackTest.CLIPS.firstOrNull { it.decodedHere && it.codec == id } ?: return null
        return s.deviceCheck?.clips?.get(clip.key)?.channels?.takeIf { it in 1 until PlaybackTest.SURROUND_CHANNELS }
    }

    /** Who decodes [id] here: Nitrate's decoder (chosen, or the device has none), else this device's. */
    private fun decoder(caps: DeviceCapabilities, s: PlaybackSettings, id: String): Words {
        val nitrate = id in s.nitrateDecoder || caps.audio[id]?.decoder == null
        if (nitrate) return words("fchoice_by_nitrate")
        return deviceFoldsTo(s, id)?.let { words("fchoice_by_device_folds", it) } ?: words("fchoice_by_device")
    }

    /**
     * What will happen to sound format [id] here, in a sentence: on Normal and with a Sound choice
     * (Clearer dialogue, Fuller dialogue, Night), when they differ.
     */
    fun audioPath(caps: DeviceCapabilities, s: PlaybackSettings, id: String): Words {
        if (s.overrides[id] == Override.NEVER) return words("fchoice_path_server")
        val a = caps.audio[id]
        val canDecode = a?.decoder != null || id in caps.nitrateDecodes
        val untouched = passable(id) && a?.passthrough == true && id !in s.decodeHere
        val decoded = if (canDecode) decoder(caps, s, id) else null
        return when {
            untouched && decoded != null -> words("fchoice_path_two", words("fchoice_untouched"), decoded)
            untouched -> words("fchoice_path_untouched_only")
            decoded != null -> words("fchoice_path_always", decoded)
            else -> words("fchoice_path_server")
        }
    }

    /** The counts across the formats shown, for the summary over Formats. */
    data class Summary(val passedThrough: List<String>, val nitrate: List<String>, val server: List<String>, val changed: Int, val byChecks: Int)

    fun summary(caps: DeviceCapabilities, s: PlaybackSettings, audio: List<String>, all: List<String>): Summary {
        val server = all.filter { s.overrides[it] == Override.NEVER }
        val passed = audio.filter { passable(it) && caps.audio[it]?.passthrough == true && it !in s.decodeHere && it !in server }
        val nitrate = all.filter { it !in server && (it in s.nitrateDecoder || (it in audio && caps.audio[it]?.decoder == null && it in caps.nitrateDecodes)) }
        val changed = all.filter { !isAutomatic(s, it) }
        return Summary(passed, nitrate, server, changed.size, changed.count { s.setBy[it]?.by?.let { b -> b != SetBySource.YOU } == true })
    }

    /** The summary in words: what goes where, and how many are changed. */
    fun summaryWords(sum: Summary): Words {
        fun names(ids: List<String>) = if (ids.isEmpty()) words("fchoice_none") else dev.nitrate.core.words.listed(ids.map { codecLabel(it) })
        return words(
            "fchoice_summary", names(sum.passedThrough), names(sum.nitrate), names(sum.server),
            if (sum.changed == 0) words("fchoice_none_changed") else dev.nitrate.core.words.plural("fchoice_changed", sum.changed, sum.changed, sum.byChecks),
        )
    }

    /** [s] with every format in [ids] back to Automatic. */
    fun allAutomatic(s: PlaybackSettings, ids: Collection<String>): PlaybackSettings = s.copy(
        overrides = s.overrides - ids.toSet(), nitrateDecoder = s.nitrateDecoder - ids.toSet(), decodeHere = s.decodeHere - ids.toSet(),
        codecMaxHeight = s.codecMaxHeight - ids.toSet(), codecMaxLevel = s.codecMaxLevel - ids.toSet(), codecMaxRefs = s.codecMaxRefs - ids.toSet(),
        eightBitOnly = s.eightBitOnly - ids.toSet(), tenBitAllowed = s.tenBitAllowed - ids.toSet(),
        dtsCoreOnly = if ("dts" in ids) false else s.dtsCoreOnly, setBy = s.setBy - ids.toSet(),
    )
}
