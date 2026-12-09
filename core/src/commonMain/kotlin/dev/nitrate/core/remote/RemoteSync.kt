package dev.nitrate.core.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The phone's audio sync check ([dev.nitrate.core.playback.AvSync]) talking to a Nitrate TV of the
 * same user, through Jellyfin messages between their sessions (one header, never shown as a
 * message): the phone asks the TV to [Kind.PLAY] a sync clip; the TV says it's [Kind.PLAYING]
 * (and how its sound goes out) and when it [Kind.ENDED]; the phone sends what it measured to
 * [Kind.SAVE], and the TV says it [Kind.SAVED] it.
 *
 * The same messages let the phone watch the TV & receiver check ([dev.nitrate.core.playback.PhoneWatch]):
 * the phone says it's [Kind.WATCH]ing (and again every [dev.nitrate.core.playback.PhoneWatch.REPEAT_MS]);
 * the TV runs the check, telling it to [Kind.LOOK] at each clip it can answer; the phone sends what it
 * [Kind.SEEN] (never the pictures or sound); either says [Kind.UNWATCH] when done or leaving.
 */
@Serializable
data class RemoteSync(
    val kind: Kind,
    /** This check's id, so answers from an earlier one are ignored. */
    val run: String,
    val clipId: String? = null,
    /** PLAY: the clip's frame rate, for the TV to switch to as it does for a film. */
    val fps: Float? = null,
    /** PLAYING: how the sound goes out ([dev.nitrate.core.playback.AvSync.outputLabel] keys). */
    val output: String? = null,
    /** PLAYING: the display's rate ([dev.nitrate.core.playback.AvSync.rateKey]). */
    val rate: String? = null,
    /** PLAYING, SAVE: the sound output measured ([dev.nitrate.core.playback.AvSync.deviceKey]) and in words. */
    val device: String? = null,
    val deviceLabel: dev.nitrate.core.words.Words? = null,
    /** PLAYING: the HDR kinds the screen takes ("hdr10", "hlg", "dovi", "hdr10plus"); null: not said. HDR clips it can't show aren't timed. */
    val screenHdr: List<String>? = null,
    /** PLAYING: ways out this TV sends untouched that no clip can time ([dev.nitrate.core.playback.AvSync.UNTIMED]). */
    val untimed: List<String> = emptyList(),
    /** SAVE: corrections by way out, and by picture (rate, range), ms. */
    val delays: Map<String, Int> = emptyMap(),
    val pictures: Map<String, Int> = emptyMap(),
    /**
     * PLAY a library title's sound instead of a clip (the check's library steps,
     * [dev.nitrate.core.playback.AvSync.isLibrary]): sound only, from [startMs] for [durationMs].
     * PLAYING and ENDED answer with it in place of [clipId].
     */
    val itemId: String? = null,
    val startMs: Long? = null,
    val durationMs: Long? = null,
    /** SAVE: codecs to decode on the TV from now on (ways out the phone heard nothing, or noise, from). */
    val decode: List<String> = emptyList(),
    /** The sender's device id (so the answer finds its way back). */
    val deviceId: String? = null,
    /** ENDED: why it stopped early, if it did. */
    val error: String? = null,
    /** SAVE: which phone measured ([dev.nitrate.core.playback.MeterCalibration]: "ios:iPhone15,2", "android:Google Pixel 8"). */
    val meter: String? = null,
    /** SAVE: the phone already took its own calibration off [delays]. */
    val corrected: Boolean = false,
    /** SAVED: this phone's offset against an Android phone's timing on the same setup, ms, for it to keep. */
    val calibration: Int? = null,
    /** LOOK: what the phone measures for the clip ([clipId], [durationMs] from now). */
    val watch: dev.nitrate.core.playback.WatchKind? = null,
    /** LOOK: the clip's title and format (for the phone's words, [checkClip]). */
    val clipTitle: String? = null,
    /** LOOK: the clip's title as the screen shows it. */
    val clipWords: dev.nitrate.core.words.Words? = null,
    val format: String? = null,
    /** SEEN: what the phone measured, a [dev.nitrate.core.playback.PhoneSeen] as JSON ([phoneSeen]). */
    val seen: String? = null,
    /** WATCH: only the clips not answered yet on the TV ("New ones only"); nothing new ends the watching at once. */
    val onlyNew: Boolean = false,
) {
    /**
     * PLAY, SAVE, STOP: the phone's audio sync check asking the TV. PLAYING, ENDED, SAVED: the TV's answers.
     * WATCH (phone → TV, [deviceId], [deviceLabel] the phone's name, [onlyNew]; repeated while watching): watch the
     * TV & receiver check. LOOK (TV → phone): a clip starts, [watch] what to measure. SEEN (phone → TV):
     * what it measured, [seen]. UNWATCH (either way; [error] why, if not simply done): watching ends.
     */
    @Serializable
    enum class Kind { PLAY, PLAYING, ENDED, SAVE, SAVED, STOP, WATCH, LOOK, SEEN, UNWATCH }

    /** SEEN: what the phone measured, or null when it's missing or unreadable. */
    val phoneSeen: dev.nitrate.core.playback.PhoneSeen? get() = seen?.let(dev.nitrate.core.playback.PhoneSeen::decode)

    /** LOOK: the clip to look at, as a check clip (for [dev.nitrate.core.playback.PhoneWatch.answer] and [dev.nitrate.core.playback.PhoneWatch.say] on the phone). */
    fun checkClip(): dev.nitrate.core.playback.CheckClip? {
        val id = clipId ?: return null
        val w = watch ?: return null
        return dev.nitrate.core.playback.CheckClip(id, clipTitle ?: id, if (w == dev.nitrate.core.playback.WatchKind.SOUND) "Sound" else "Look", format.orEmpty(), "", titleWords = clipWords ?: dev.nitrate.core.words.Words.plain(clipTitle ?: id))
    }

    companion object {
        const val HEADER = "Nitrate.Sync"
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(s: RemoteSync) = json.encodeToString(serializer(), s)
        fun decode(text: String): RemoteSync? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()

        /**
         * Which end a message is for: the TV (true: the phone asking or telling it), the phone (false:
         * the TV's answers), or either (null: UNWATCH, sent both ways).
         */
        fun forTv(kind: Kind): Boolean? = when (kind) {
            Kind.PLAY, Kind.SAVE, Kind.STOP, Kind.WATCH, Kind.SEEN -> true
            Kind.PLAYING, Kind.ENDED, Kind.SAVED, Kind.LOOK -> false
            Kind.UNWATCH -> null
        }

        /** TV → phone: look at [clip] while it plays, for [durationMs]. */
        fun look(run: String, clip: dev.nitrate.core.playback.CheckClip, watch: dev.nitrate.core.playback.WatchKind, durationMs: Long) =
            RemoteSync(Kind.LOOK, run, clipId = clip.id, durationMs = durationMs, watch = watch, clipTitle = clip.title, clipWords = clip.titleWords, format = clip.format)

        /** Phone → TV: what it saw of a clip. */
        fun seen(run: String, seen: dev.nitrate.core.playback.PhoneSeen) =
            RemoteSync(Kind.SEEN, run, clipId = seen.clipId, seen = dev.nitrate.core.playback.PhoneSeen.encode(seen))
    }
}
