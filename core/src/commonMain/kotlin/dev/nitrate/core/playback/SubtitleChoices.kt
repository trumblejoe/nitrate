package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * How styled files (ASS/SSA) are shown, as the one choice Settings → Subtitles offers: the server draws
 * them in when either [StyledSubtitles.EXACT] was chosen or the playback test had their kind burned in.
 */
val PlaybackSettings.styledFiles: StyledSubtitles
    get() = if (SubtitleKind.ASS.id in burnInSubtitles) StyledSubtitles.EXACT else subtitleStyle.styled

/** Styled files shown as [choice]: drawn in by the server on every player with [StyledSubtitles.EXACT], and on none otherwise. */
fun PlaybackSettings.withStyledFiles(choice: StyledSubtitles): PlaybackSettings = copy(
    subtitleStyle = subtitleStyle.copy(styled = choice),
    burnInSubtitles = if (choice == StyledSubtitles.EXACT) burnInSubtitles + SubtitleKind.ASS.id else burnInSubtitles - SubtitleKind.ASS.id,
)

/** One line of the sample subtitles in Settings: its words, colour (ARGB), slant and size beside the others. */
data class SampleLine(val text: Words, val colour: Long, val italic: Boolean = false, val scale: Float = 1f)

/** The sample subtitles in a style: a song [top]most (the smart looks place it there), the rest at the [bottom], in [font] (null: the player's own). */
data class SubtitleSample(val top: SampleLine?, val bottom: List<SampleLine>, val font: SubtitleFont?)

/** What this style does to a few typical lines, as the player draws them ([SmartSubtitles.toAss] for the smart looks). */
fun SubtitleStyle.sample(): SubtitleSample {
    val smart = look == SubtitleLook.SMART || look == SubtitleLook.SMART_MINE
    val spoken = words("subs_sample_line")
    val named = words("subs_sample_named")
    val sound = words("subs_sample_sound")
    if (!smart) return SubtitleSample(null, listOf(SampleLine(sound, textColor), SampleLine(named, textColor)), null)
    return SubtitleSample(
        top = SampleLine(words("subs_sample_song"), if (look == SubtitleLook.SMART_MINE) textColor else ShowLook.PLAIN.accent2, italic = true),
        bottom = listOfNotNull(
            when {
                sounds == SoundDescriptions.SHOW -> SampleLine(sound, textColor)
                sounds == SoundDescriptions.DIM -> SampleLine(sound, 0xFFB8B8B8, italic = true, scale = 0.9f)
                else -> null
            },
            SampleLine(if (speakers == SpeakerNames.HIDE) spoken else named, textColor),
        ),
        font = if (font == SubtitleFont.AUTO) SubtitleFont.SANS else font,
    )
}
