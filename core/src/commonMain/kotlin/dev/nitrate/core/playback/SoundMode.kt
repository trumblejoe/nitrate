package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * The one "Sound" choice over [PlaybackSettings.nightMode] and [PlaybackSettings.dialogueBoost]:
 * Normal, voices lifted, or Night (loud parts evened out and voices lifted). Stored as the two
 * switches so older versions and backups keep reading them.
 */
enum class SoundMode(val label: Words, val detail: Words) {
    NORMAL(words("smode_normal"), words("smode_sound_file_has")),
    CLEARER_DIALOGUE(words("smode_clearer_dialogue"), words("smode_voices_lifted_over_music")),
    NIGHT(words("smode_night"), words("smode_quieter_explosions_louder_voices")),
    ;

    companion object {
        /** Anything but Normal decodes sound that would otherwise go to a receiver untouched. */
        val RECEIVER_NOTE = words("smode_clearer_dialogue_night_decode")

        fun of(settings: PlaybackSettings): SoundMode = when {
            settings.nightMode -> NIGHT
            settings.dialogueBoost -> CLEARER_DIALOGUE
            else -> NORMAL
        }
    }
}

val PlaybackSettings.soundMode: SoundMode get() = SoundMode.of(this)

fun PlaybackSettings.withSoundMode(mode: SoundMode): PlaybackSettings =
    copy(nightMode = mode == SoundMode.NIGHT, dialogueBoost = mode != SoundMode.NORMAL)
