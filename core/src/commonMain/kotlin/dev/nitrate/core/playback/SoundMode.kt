package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * The one "Sound" choice over [PlaybackSettings.nightMode], [PlaybackSettings.dialogueBoost] and
 * [PlaybackSettings.fullerDialogue]: Normal, voices lifted over the rest (Clearer dialogue), quiet
 * and thin conversations given their level and body back with the rest untouched (Fuller dialogue,
 * [FullerDialogue]), or Night (loud parts evened out and voices lifted).
 */
enum class SoundMode(val label: Words, val detail: Words) {
    NORMAL(words("smode_normal"), words("smode_sound_file_has")),
    CLEARER_DIALOGUE(words("smode_clearer_dialogue"), words("smode_voices_lifted_over_music")),
    FULLER_DIALOGUE(words("smode_fuller_dialogue"), words("smode_quiet_conversations_fuller")),
    NIGHT(words("smode_night"), words("smode_quieter_explosions_louder_voices")),
    ;

    companion object {
        /** Anything but Normal decodes sound that would otherwise go to a receiver untouched. */
        val RECEIVER_NOTE = words("smode_clearer_dialogue_night_decode")

        fun of(settings: PlaybackSettings): SoundMode = when {
            settings.nightMode -> NIGHT
            settings.fullerDialogue -> FULLER_DIALOGUE
            settings.dialogueBoost -> CLEARER_DIALOGUE
            else -> NORMAL
        }
    }
}

val PlaybackSettings.soundMode: SoundMode get() = SoundMode.of(this)

fun PlaybackSettings.withSoundMode(mode: SoundMode): PlaybackSettings =
    copy(
        nightMode = mode == SoundMode.NIGHT,
        dialogueBoost = mode == SoundMode.CLEARER_DIALOGUE || mode == SoundMode.NIGHT,
        fullerDialogue = mode == SoundMode.FULLER_DIALOGUE,
    )

/** Any choice but Normal: the sound is decoded here, so it can be changed. */
val PlaybackSettings.soundDecodedHere: Boolean get() = nightMode || dialogueBoost || fullerDialogue
