package dev.raven.mobile.ui

import androidx.compose.runtime.Composable
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.desktop_crashed
import dev.raven.mobile.ui.res.desktop_mpv_not_found
import dev.raven.mobile.ui.res.desktop_mpv_not_in_build
import dev.raven.mobile.ui.res.desktop_mpv_wrong_version
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

/** What to open in mpv: the address, its headers, where to start and which tracks (mpv's ids). */
data class MpvMedia(
    val url: String,
    /** HTTP headers for the stream and the subtitle files (the account's Authorization; none for a download). */
    val headers: Map<String, String>,
    val startSeconds: Double,
    /** mpv's aid; null lets mpv choose (a stream the server repackaged has one audio track). */
    val audioId: Int?,
    /** mpv's sid; 0 is off. Subtitle files in [subtitleUrls] come after the file's own, in order. */
    val subtitleId: Int,
    val subtitleUrls: List<String> = emptyList(),
    /** A download's fonts for its styled subtitles (folder of font files), or null. */
    val fontsDir: String? = null,
    /** A theme video behind a page: no audio track, looping, cropped to fill (mpv's panscan) rather than letterboxed. */
    val backdrop: Boolean = false,
    /** Picking up where it was left: starts on the full frame before, rather than decoding up to the exact place first. */
    val resuming: Boolean = false,
)

/** Where mpv is, as it last said (observed properties and events). Times are seconds. */
data class MpvState(
    val positionSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val paused: Boolean = false,
    /** At the end (keep-open holds the last frame). */
    val ended: Boolean = false,
    /** Waiting for the network. */
    val buffering: Boolean = false,
    /** Why the file couldn't play (end-file with an error), or null. */
    val error: String? = null,
    val loaded: Boolean = false,
    /** mpv can seek in it (false: a file without an index it can find, as some MKVs). */
    val seekable: Boolean = true,
)

/**
 * One libmpv player (the LGPL build), implemented by :desktop over JNA ([DesktopMpv.factory]); a
 * fake in tests. Calls may come from the UI thread; the player does its work off it.
 */
interface MpvPlayer {
    val state: StateFlow<MpvState>

    /** The picture: mpv's own native window inside Raven's, or frames Raven draws ([VideoOutput]). */
    @Composable
    fun Video(modifier: Modifier)

    /** Whether the picture is a native window (the controls then go in a window of their own above it). */
    val nativeWindow: Boolean

    fun load(media: MpvMedia)
    fun setAudio(id: Int)
    fun setSubtitle(id: Int)
    fun play()
    fun pause()
    fun seek(seconds: Double)
    fun setSpeed(speed: Double)
    /** 0–130 (100 = as the file is). */
    fun setVolume(volume: Int)
    fun setMuted(muted: Boolean)
    /** Sound later (positive) or earlier, in ms (mpv's audio-delay). */
    fun setAudioDelay(ms: Int)
    /** Subtitles later (positive) or earlier, in ms (mpv's sub-delay). */
    fun setSubtitleDelay(ms: Int)

    /**
     * The sound's processing (mpv's `af`, core `DesktopPlayback.audioFilter`; "" for none) and how
     * many channels may go out ([channels] null: as the output takes them, mpv's auto-safe).
     */
    fun setAudioFilter(filter: String, channels: Int?) {}

    /** The subtitle look as mpv's options ([dev.raven.core.playback.MpvSubtitleOptions]), set as they come. */
    fun setSubtitleStyle(options: List<Pair<String, String>>) {}

    /**
     * Shows the subtitle script at [path] (made on this device: smart styling) in place of the track's
     * own; null takes it away and shows the track's own again ([trackId], mpv's sid).
     */
    fun setStyledSubtitle(path: String?, trackId: Int) {}

    /** What mpv says about the playback for the Info panel: label to value (mpv's own words; hardware decoding "no" when off), in order. */
    fun describe(): List<Pair<dev.raven.core.words.Words, String>>

    /** Who decodes, from mpv's own properties (for Info's plain "Picture decoder"/"Sound decoder"). */
    fun decoding(): dev.raven.core.playback.MpvDecoding = dev.raven.core.playback.MpvDecoding()

    /** Measures each channel's level (the player's Info), without changing the sound; off, nothing is measured. */
    fun measureSound(on: Boolean) {}

    /** What [measureSound] measured last; null while there's nothing (sound sent untouched, or not measuring). May wait for mpv: not on the UI thread. */
    fun soundLevels(): SoundLevels? = null

    fun release()
}

/** Each channel's level in the sound's last block, and how the channels are laid out as mpv names it ("5.1", "3.1"). */
data class SoundLevels(val levels: List<dev.raven.core.playback.ChannelLevel>, val layout: String?)

/** How a player is set up (from [DesktopPlayerSettings] when it's made). */
data class MpvConfig(
    val output: VideoOutput,
    val hardwareDecoding: Boolean,
    /** mpv's audio-spdif ("" decodes everything). */
    val spdif: String,
    val volume: Int,
    val userAgent: String,
)

/** :desktop registers mpv here when libmpv loads; without it the player says what's missing. */
object DesktopMpv {
    @Volatile var factory: ((MpvConfig) -> MpvPlayer)? = null

    /** Why mpv isn't there (the player puts it into words, [mpvMissingText]), when [factory] is null. */
    @Volatile var missing: MpvMissing = MpvMissing.NotInBuild

    val available: Boolean get() = factory != null
}

/** Why there's no mpv to play with. */
sealed interface MpvMissing {
    /** This build carries no libmpv. */
    data object NotInBuild : MpvMissing
    /** A libmpv was found with client API [found]; Raven needs [needed]. */
    data class WrongVersion(val found: String, val needed: String) : MpvMissing
    /** No libmpv loaded beside the app; [detail] is the system's own reason. */
    data class NotFound(val detail: String) : MpvMissing
}

/** [m] in words, from the strings file. */
suspend fun mpvMissingText(m: MpvMissing): String = when (m) {
    MpvMissing.NotInBuild -> org.jetbrains.compose.resources.getString(Res.string.desktop_mpv_not_in_build)
    is MpvMissing.WrongVersion -> org.jetbrains.compose.resources.getString(Res.string.desktop_mpv_wrong_version, m.found, m.needed)
    is MpvMissing.NotFound -> org.jetbrains.compose.resources.getString(Res.string.desktop_mpv_not_found, m.detail.ifBlank { "libmpv-2.dll" })
}

/** The app's own words where no screen is drawn (the crash message box). */
object DesktopWords {
    /** The message after a crash, naming where the details are saved; the bare folder if the strings can't be read. */
    fun crashed(logs: String): String = runCatching {
        kotlinx.coroutines.runBlocking { org.jetbrains.compose.resources.getString(Res.string.desktop_crashed, logs) }
    }.getOrDefault(logs)
}
