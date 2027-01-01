package dev.raven.android.playback

import dev.raven.core.words.code
import dev.raven.core.words.joined
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.android.words.string
import dev.raven.android.report
import android.content.Context
import android.net.Uri
import java.io.File
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import dev.raven.core.syncplay.SyncPlayController
import dev.raven.core.syncplay.SyncPlayer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import dev.raven.core.model.ExternalSubtitle
import dev.raven.core.playback.SubtitleShift
import dev.raven.core.playback.trackName
import dev.raven.core.playback.TrackMemory
import dev.raven.core.playback.TrackMemoryStore
import kotlinx.coroutines.withContext
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaKind
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.TrickplayInfo
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind
import dev.raven.core.model.SubtitleDelivery
import dev.raven.core.playback.CapabilityRules
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.plugins.PlaybackControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.media3.common.MediaItem as ExoMediaItem

/**
 * One item playing in Media3, shared by the TV and phone apps (each draws its own controls).
 *
 * Negotiates with the server, side-loads external subtitles, maps the server's audio/subtitle
 * streams onto the exo's tracks, reports progress, and when direct play fails with a decoder
 * error, remembers the format and retries as a transcode from the same spot.
 *
 * [loadLocal] plays a downloaded file instead: progress goes to a callback (saved on the device
 * and synced later) rather than to the server.
 */
@OptIn(UnstableApi::class)
class PlaybackSession(
    context: Context,
    private val server: MediaServer,
    private val settings: PlaybackSettingsRepository,
    /** "This TV" or "This device", for the message shown after a decoder failure. */
    private val deviceNoun: String,
    private val onEnded: () -> Unit,
    /** Remembers audio and subtitle languages per show (null: don't). */
    private val trackMemory: TrackMemoryStore? = null,
    /** The user's audio-description preference (DisplayPrefs.describedAudio), read when each title starts. */
    private val describedAudio: suspend () -> Boolean = { false },
    /** Chooses each title's tracks by the order of choice and takes picks (`AppContainer.trackDecider`); null: the older memory above. */
    private val trackDecider: dev.raven.core.playback.TrackDecider? = null,
    /** What this device reports it can play (probed once per app run). */
    private val capabilities: () -> dev.raven.core.playback.DeviceCapabilities = { DeviceProbe.current(context) },
    /** Remembers a profile 7 file's kind (MEL or FEL) once seen, for How it plays (`AppContainer.rememberDvLayers`). */
    private val onDvLayers: (itemId: String, dev.raven.core.playback.DolbyVisionLayers) -> Unit = { _, _ -> },
    /** A file's profile 7 kind as found when it played here before (`AppContainer.dvLayersOf`): with the playback test, it decides how profile 7 plays. */
    private val layersOf: (itemId: String) -> dev.raven.core.playback.DolbyVisionLayers? = { null },
    /** Keeps this playback's log on the device as it plays and when it closes (`AppContainer.keepPlaybackLog`). */
    private val keepLog: (dev.raven.android.PlayerReport) -> Unit = {},
    /** The quality limit for a title starting now (`AppContainer.qualityDecision`: home, away, mobile data); null: the home limit. */
    private val qualityFor: suspend () -> dev.raven.core.playback.QualityDecision? = { null },
    /** What was asked for as Play was pressed (`AppContainer.playAhead`); null: asked for here. */
    private val playAhead: PlayAhead? = null,
) : dev.raven.android.remote.RemotePlayer {
    private val appContext = context.applicationContext

    /** What the player holds ahead (set as it's built, [dev.raven.core.playback.ReadAhead]), for the network check. */
    @Volatile private var readAheadBytes: Long = dev.raven.core.playback.ReadAhead.FLOOR.toLong()

    /** The title whose network check ran ([checkNetwork]): once per title. */
    private var networkChecked: String? = null
    private val nightMode = NightModeAudioProcessor()

    // Upmixing stereo to the speakers of the output in use (films and episodes only).
    @Volatile private var upmixOn = false
    @Volatile private var speakerLayouts: Map<String, dev.raven.core.playback.SpeakerLayout> = emptyMap()
    private val upmix = UpmixAudioProcessor { upmixLayout() }

    /** What each channel carries as it goes out, for Info's channel levels; measures only while it's shown. */
    val channelMeters = ChannelMeterTap()

    /** Where sound goes now (HDMI to a receiver, the TV, headphones...), as outputs come and go. */
    val soundOutput: StateFlow<dev.raven.core.playback.SoundOutput?> = SoundOutputs.current(context)

    private fun upmixLayout(): dev.raven.core.playback.SpeakerLayout? {
        val output = soundOutput.value
        val video = _item.value?.mediaKind != dev.raven.core.model.MediaKind.AUDIO
        return dev.raven.core.playback.Speakers.upmixTo(upmixOn, 2, video, output, speakerLayouts)
            ?.let { dev.raven.core.playback.Speakers.layout(output, speakerLayouts) }
    }

    /** Stereo playing now would be upmixed differently: set the sound up again from here. */
    private fun recheckUpmix(why: String) {
        val format = exo.audioFormat ?: return
        if (format.channelCount != 2 || _plan.value == null) return
        if (upmixLayout() == upmix.active) return
        val layout = upmixLayout()
        logSaid { "Upmix ${layout?.label?.string() ?: "off"} ($why): setting the sound up again" }
        _plan.value?.let { play(it, here(), _item.value?.name.orEmpty(), keepPaused = !exo.playWhenReady) }
    }

    /** Audio sync, read on the playback thread by the audio sink. */
    @Volatile private var audioDelayUs = 0L
    private val _audioDelayMs = MutableStateFlow(0)

    /** How far the sound is moved against the picture (positive: later). */
    val audioDelayMs: StateFlow<Int> = _audioDelayMs

    private val _speed = MutableStateFlow(1f)

    /** Playback speed, 0.5x to 2x. */
    val speed: StateFlow<Float> = _speed
    private val _subtitleOffsetMs = MutableStateFlow(0L)

    /** How far subtitles are moved: positive shows them later. */
    val subtitleOffsetMs: StateFlow<Long> = _subtitleOffsetMs
    private val _nightModeOn = MutableStateFlow(false)
    val nightModeOn: StateFlow<Boolean> = _nightModeOn
    private val _dialogueBoostOn = MutableStateFlow(false)

    /** Voices lifted over music and effects (decoded sound only). */
    val dialogueBoostOn: StateFlow<Boolean> = _dialogueBoostOn
    private val _soundMode = MutableStateFlow(dev.raven.core.playback.SoundMode.NORMAL)

    /** The Sound choice now (Normal, Clearer dialogue, Fuller dialogue, Night). */
    val soundMode: StateFlow<dev.raven.core.playback.SoundMode> = _soundMode

    /** Original text of retimed subtitles, so repeated changes shift from the original. */
    private val subtitleOriginals = mutableMapOf<Int, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _item = MutableStateFlow<MediaItem?>(null)

    /** How the playing title's tracks were chosen: their kinds, the household's recommendation (the player's track lists show them). */
    private val _trackSetup = MutableStateFlow<dev.raven.core.playback.TrackSetup?>(null)
    val trackSetup: StateFlow<dev.raven.core.playback.TrackSetup?> = _trackSetup

    /** What the track lists know beyond the file's labels, for the playing file (null: only its labels). */
    fun trackLabels(plan: PlaybackPlan?): dev.raven.core.playback.TrackLabels? =
        _trackSetup.value?.takeIf { plan != null && it.source.id == plan.source.id }?.labels
    val item: StateFlow<MediaItem?> = _item
    private val _plan = MutableStateFlow<PlaybackPlan?>(null)
    val plan: StateFlow<PlaybackPlan?> = _plan
    private val _error = MutableStateFlow<dev.raven.core.words.Words?>(null)
    val error: StateFlow<dev.raven.core.words.Words?> = _error

    /** [this] as the words to show: its own when it has them, else its message, else [fallback]. */
    private fun Throwable.shown(fallback: dev.raven.core.words.Words) =
        (this as? dev.raven.core.words.WordsException)?.words ?: message?.let { dev.raven.core.words.Words.plain(it) } ?: fallback
    private val _notice = MutableStateFlow<dev.raven.core.words.Words?>(null)

    /** A one-off message, e.g. "switched to transcoding"; cleared after a few seconds. */
    val notice: StateFlow<dev.raven.core.words.Words?> = _notice

    private val _quality = MutableStateFlow<dev.raven.core.playback.QualityDecision?>(null)

    /** The quality limit this title plays with (where the device is, Auto's measurement, lowered), for Info. */
    val quality: StateFlow<dev.raven.core.playback.QualityDecision?> = _quality
    private val _lowerQualityOffer = MutableStateFlow<Int?>(null)

    /**
     * It kept buffering ([dev.raven.core.playback.PauseWatch]) and the quality can go lower: the
     * limit (bps) one press on "Lower the quality" would play at ([lowerQuality]); null otherwise.
     */
    val lowerQualityOffer: StateFlow<Int?> = _lowerQualityOffer
    private val _lowerQualityWhy = MutableStateFlow<dev.raven.core.playback.LowerReason?>(null)

    /**
     * Why "Lower the quality" is offered before any stall: the file outruns this device's network
     * ([checkNetwork]), or the server converts slower than the film plays ([followServerReport]);
     * null: it kept buffering.
     */
    val lowerQualityWhy: StateFlow<dev.raven.core.playback.LowerReason?> = _lowerQualityWhy

    private val _stutterOffer = MutableStateFlow<dev.raven.core.playback.StutterOffer?>(null)

    /**
     * The picture is plainly stuttering now (a quarter of its frames gone over ten seconds of steady
     * play, [dev.raven.core.playback.StutterWatch]) in a picture decoded here: why, "Convert this
     * time" and the narrowest lasting fix, for the player to show ([takeStutterFix],
     * [dismissStutter]). Once per title; never applied by itself.
     */
    val stutterOffer: StateFlow<dev.raven.core.playback.StutterOffer?> = _stutterOffer
    private val stutterWatch = dev.raven.core.playback.StutterWatch()
    @Volatile private var stutterOffered = false

    private val _skipOffer = MutableStateFlow(false)

    /**
     * Someone tried to skip in a file the player can't skip through (an MKV without an index where
     * players look): one press on "Repackage" ([repackageForSkipping]) has the server pass the same
     * picture and sound on in a stream that can be skipped; false otherwise.
     */
    val skipOffer: StateFlow<Boolean> = _skipOffer

    /** This title plays repackaged on the server so it can be skipped through ([repackageForSkipping]). */
    @Volatile private var repackaged = false
    private val pauseWatch = dev.raven.core.playback.PauseWatch()

    /** The item [quality] was decided for: a track change or a fix keeps it (and any lowering); the next title decides afresh. */
    @Volatile private var qualityItem: String? = null
    private val _videoFrameRate = MutableStateFlow<Float?>(null)

    /** The playing video's frames per second, from the file or else the server's stream info. */
    val videoFrameRate: StateFlow<Float?> = _videoFrameRate

    /**
     * How the player itself follows the frame rate: only seamlessly, or not at all (when the app
     * switches the display mode itself, or the user turned it off).
     */
    fun setFrameRateMatch(match: dev.raven.core.playback.FrameRateMatch) {
        frameRateChoice = match
        // Media3's own hint: "Only when seamless", for the device's decoders. Off, it never touches the
        // surface, so the hint Raven sets itself ([applyFrameRateHint]) stays as set.
        exo.videoChangeFrameRateStrategy = if (match == dev.raven.core.playback.FrameRateMatch.SEAMLESS) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
        else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        applyFrameRateHint()
    }

    @Volatile private var systemSwitchHold = false

    /**
     * The system is left to change the TV's rate from the video's frame rate (the device shows apps
     * no mode to ask for): the picture plays on behind the "Matching the TV" screen, so the system
     * sees a surface showing frames, with the sound off, so nothing is heard twice and the sound is
     * set up afresh once the receiver is back. False when not held (a group's play keeps its pace).
     */
    fun holdForSystemSwitch(): Boolean {
        if (inGroup || systemSwitchHold) return false
        systemSwitchHold = true
        log("Refresh rate: playing behind the matching screen, sound off, while the system switches")
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        return true
    }

    /** The hold over: the sound back on, and back to [from] (where the first picture was) so nothing was missed. */
    fun endSystemSwitchHold(from: Long?) {
        if (!systemSwitchHold) return
        systemSwitchHold = false
        // The rebuffer this causes is Raven's own, not the network's: no stall.
        seekedAt = System.currentTimeMillis()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
        if (from != null && exo.isCurrentMediaItemSeekable) exo.seekTo(from)
        stutterWatch.reset()
        log("Refresh rate: playing from ${from ?: here()} ms with sound")
    }

    /** The surface the picture is drawn on (PlayerView's), for [applyFrameRateHint]. */
    @Volatile private var videoHolder: android.view.SurfaceHolder? = null

    /** The hint Raven set on it: the rate and whether any switch; null: none. */
    @Volatile private var hintSet: Pair<Float, Boolean>? = null

    private val holderWatch = object : android.view.SurfaceHolder.Callback {
        override fun surfaceCreated(holder: android.view.SurfaceHolder) { hintSet = null; applyFrameRateHint() }
        override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) { applyFrameRateHint() }
        override fun surfaceDestroyed(holder: android.view.SurfaceHolder) { hintSet = null }
    }

    private fun watchSurface(holder: android.view.SurfaceHolder?) {
        if (holder === videoHolder) return
        videoHolder?.removeCallback(holderWatch)
        videoHolder = holder
        hintSet = null
        holder?.addCallback(holderWatch)
        applyFrameRateHint()
    }

    /**
     * Tells the system the video's frame rate on its surface ([FrameRateHint]), so it can change the
     * TV's rate itself where the device shows apps no mode to ask for (Fire OS 8 with Match Original
     * Frame Rate): with Always, for every decoder; with "Only when seamless", for Raven's software
     * decoder (Media3 covers the device's own). Off: nothing, and Raven's own hint taken back.
     */
    private fun applyFrameRateHint() {
        val surface = videoHolder?.surface?.takeIf { it.isValid } ?: return
        val match = frameRateChoice
        val fps = _videoFrameRate.value ?: _plan.value?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }?.frameRate?.takeIf { it > 0 }
        val software = _videoDecoder.value?.let(dev.raven.core.playback.Decoders::tierOf) == dev.raven.core.playback.DecoderTier.RAVEN_SOFTWARE
        val want = fps?.let { rate ->
            when {
                match == dev.raven.core.playback.FrameRateMatch.ALWAYS -> rate to true
                match == dev.raven.core.playback.FrameRateMatch.SEAMLESS && software -> rate to false
                else -> null
            }
        }
        if (want == hintSet) return
        if (want == null) {
            FrameRateHint.clear(surface)
            hintSet = null
            return
        }
        FrameRateHint.set(surface, want.first, want.second)?.let { log("Refresh rate: told the system the video runs at $it") }
        hintSet = want
    }

    private val _audioPath = MutableStateFlow(dev.raven.core.playback.AudioPath())

    /** The sound's path: the file's audio, how it's handled here, what goes to the TV or receiver. */
    val audioPath: StateFlow<dev.raven.core.playback.AudioPath> = _audioPath

    private fun updateProcessing() {
        _audioPath.value = _audioPath.value.copy(
            processing = listOfNotNull(words("predict_dialogue_boost").takeIf { nightMode.dialogueBoost }, words("predict_fuller_dialogue").takeIf { nightMode.fullerDialogue }, words("predict_night_mode").takeIf { nightMode.enabled }),
        )
    }

    @Volatile private var videoFormat: androidx.media3.common.Format? = null
    @Volatile private var audioInFormat: androidx.media3.common.Format? = null
    @Volatile private var droppedFrames = 0
    /** Raven's decoder's own count, and what it had shown at the last look ([lookAtPace]). */
    private val pictures = dev.raven.ffmpeg.PictureCounts()
    private var shownSeen = 0
    private var lateSeen = 0
    @Volatile private var missedPictures = 0

    /** Dropped before the decoder now playing took over: each counts its own from nothing. */
    private var droppedBefore = 0

    /** Pictures not on screen in time: dropped, or with Raven's decoder also those shown late. */
    private val lostPictures: Int get() = maxOf(droppedFrames, missedPictures)

    /** Whether AAC's decoder was last started with night mode's loudness settings ([RavenAudioRenderer]). */
    @Volatile private var aacNightAsked = false

    /** HDR on a screen without it, this play: true when the decoder turned it into SDR, false when it ignored the request, null when not asked ([ToneMappingVideoRenderer]). */
    @Volatile var toneMappedHere: Boolean? = null
        private set

    /** Watches for sound and picture falling out of step ([dev.raven.core.playback.SyncWatch]); fed on the player's thread. */
    private val syncWatch = dev.raven.core.playback.SyncWatch()
    @Volatile private var autoResync = true

    /** How smoothly the player's screen drew while this played (fed by the app's player on the main thread), for the report. */
    val frames = dev.raven.core.playback.FrameStats()
    @Volatile private var decodeHere: Set<String> = emptySet()
    /** DTS-HD MA and DTS:X sent as their DTS core ([dev.raven.core.playback.PlaybackSettings.dtsCoreOnly]). */
    @Volatile private var dtsCoreOnly = false
    /** Processed sound sent on as Dolby Digital ([dev.raven.core.playback.PlaybackSettings.processedAsDolby], [DolbyEncodingSink]). */
    @Volatile private var processedAsDolby = false
    /** The settings holding the phone's measurements ([dev.raven.core.playback.AvSync]). */
    @Volatile private var measuredIn: dev.raven.core.playback.PlaybackSettings? = null
    /** How the sound goes out now ([ClipPlayers.outputOf]), once the audio track says. */
    @Volatile private var soundOut: String? = null
    /** The audio track is tunneled (the TV's hardware keeps sound and picture together). */
    @Volatile private var soundTunneled = false
    /** This file is dual-layer Dolby Vision (profile 7), as opened ([DolbyVisionProfile7]). */
    @Volatile private var isProfile7 = false
    /** What the picture's decoder was opened as (a MIME type): plain HEVC for a Dolby Vision file means the picture underneath it. */
    @Volatile private var videoCodecMime: String? = null
    private val baseLayer: Boolean
        get() = videoFormat?.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && videoCodecMime.let { it != null && it != MimeTypes.VIDEO_DOLBY_VISION }
    /** The measured audio sync for how the sound goes out and the picture shows now, added to the user's own. */
    @Volatile private var outputDelayUs = 0L

    /**
     * Puts in the audio sync the phone measured for this play: the way the sound goes out, the
     * display's rate and the picture's range ([dev.raven.core.playback.AvSync.delayFor], less the
     * user's own, which [audioDelayUs] holds).
     */
    private fun applyMeasured() {
        val s = measuredIn ?: return
        val out = soundOut ?: return
        val rate = ClipPlayers.displayRate(appContext)
        // What was measured on this sound output (tunneled playback apart): a receiver's
        // corrections never land on Bluetooth headphones.
        val device = dev.raven.core.playback.AvSync.deviceKey(SoundOutputs.current(appContext).value?.key, soundTunneled)
        val m = s.measuredSync[device]
        // Profile 7, HDR10+ and HLG use their own measurements where the phone made them, else what
        // they play as here (Dolby Vision or HDR10).
        val hdr10Plus = _plan.value?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }?.rangeType?.equals("HDR10Plus", ignoreCase = true) == true
        val range = dev.raven.core.playback.AvSync.rangeFor(ClipPlayers.rangeOf(videoFormat, baseLayer), isProfile7, hdr10Plus, m)
        // 4K pictures by their own measurement where the phone made one (TVs process them apart).
        val size = dev.raven.core.playback.AvSync.sizeKey(videoFormat?.height?.takeIf { it > 0 })
        // 1080i played as it is (the server deinterlaces when it converts).
        val plan = _plan.value
        val interlaced = plan?.method == PlayMethod.DIRECT_PLAY && plan.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.isInterlaced == true
        val measured = dev.raven.core.playback.AvSync.delayFor(s.copy(audioDelayMs = 0), device, out, rate, range, size, interlaced)
        if (measured * 1000L != outputDelayUs) {
            outputDelayUs = measured * 1000L
            logSaid {
                "Audio sync measured by the phone on ${m?.label?.string() ?: device} for $out" +
                    listOfNotNull(rate, size, range).joinToString("") { " · $it" } +
                    ": ${dev.raven.core.playback.AvSync.signed(measured)}"
            }
        }
    }
    /** The encoded format going out untouched to a receiver now (server codec name), if any. */
    @Volatile private var passedThrough: String? = null
    private val _syncWarning = MutableStateFlow<dev.raven.core.playback.SyncWarning?>(null)
    /** What knocked sound and picture out of step in this playback, if anything. */
    val syncWarning: StateFlow<dev.raven.core.playback.SyncWarning?> = _syncWarning

    // This play's trouble so far, counted when it closes ([closePlay]).
    @Volatile private var smoothMs = 0L
    private val troublesSeen = java.util.concurrent.ConcurrentHashMap.newKeySet<dev.raven.core.playback.SyncTrouble>()

    /**
     * Counts how this play went for the way its sound went out ([dev.raven.core.playback.PlayTrouble]):
     * plays too short to judge count for nothing. Then starts the count afresh for the next.
     */
    private fun closePlay() {
        val out = soundOut
        val played = smoothMs
        val seen = troublesSeen.toSet()
        val dropped = lostPictures
        val picture = pictureWay()
        // How it went, for the admin's quality summary (PlayQuality): its start, stops to buffer, conversion.
        val startedIn = firstFrameAt?.let { it - askedAt }
        val stops = stalls
        val stoppedMs = stalledMs
        val delivery = _plan.value?.let { p -> dev.raven.core.playback.PlaybackDoctor.diagnose(p, capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings(), converted = converted).quality }
        if (!quiet && delivery != null && played >= dev.raven.core.playback.PlayQuality.MIN_PLAY_MS) appScope.launch {
            // Who decoded the picture, and whether it stuttered (null when the server converted it: nothing decoded here to judge).
            val decoder = picture?.let { _videoDecoder.value?.let(dev.raven.core.playback.Decoders::tierOf) }
            val stuttered = picture != null && dev.raven.core.playback.PlayTrouble.jerky(dropped, played)
            runCatching { settings.update { it.copy(playQuality = dev.raven.core.playback.PlayQuality.record(it.playQuality ?: dev.raven.core.playback.PlayQuality(), System.currentTimeMillis(), startedIn, played, stops, stoppedMs, delivery, decoder, stuttered)) } }
        }
        smoothMs = 0
        troublesSeen.clear()
        if ((out == null && picture == null) || quiet || played < dev.raven.core.playback.PlayTrouble.MIN_PLAY_MS) return
        val output = SoundOutputs.current(appContext).value
        val outcome = dev.raven.core.playback.PlayOutcome(
            device = dev.raven.core.playback.AvSync.deviceKey(output?.key, soundTunneled),
            deviceLabel = dev.raven.core.playback.AvSync.deviceLabel(output?.label ?: dev.raven.core.words.Words.plain(deviceNoun), soundTunneled),
            output = out,
            playedMs = played,
            drifted = dev.raven.core.playback.SyncTrouble.DRIFT in seen || syncWatch.driftFixes > 0 || syncWatch.wobbles >= WOBBLES_FOR_TROUBLE,
            dropouts = dev.raven.core.playback.SyncTrouble.SOUND_GAPS in seen || dev.raven.core.playback.SyncTrouble.SOUND_RESTARTED in seen,
            jerky = dev.raven.core.playback.PlayTrouble.jerky(dropped, played),
            picture = picture,
        )
        logSaid {
            "Counted for ${outcome.deviceLabel.string()} · ${out ?: "sound not known"}" +
                (picture?.let { " · picture $it" } ?: "") + ": ${played / 60_000} min" +
                listOfNotNull("drifted".takeIf { outcome.drifted }, "dropped out".takeIf { outcome.dropouts }, "stuttered".takeIf { outcome.jerky }).joinToString("") { ", $it" }
        }
        appScope.launch { runCatching { settings.update { dev.raven.core.playback.PlayTrouble.record(it, outcome, System.currentTimeMillis()) } } }
    }

    /**
     * How this play's picture played here ([dev.raven.core.playback.PlayTrouble.pictureKey]): the
     * file's codec and bit depth, the range and size as decoded, hardware or Raven's software
     * decoder. Null when the server converted the picture (nothing on this device to fix).
     */
    private fun pictureWay(): String? {
        val plan = _plan.value ?: return null
        val converted = plan.method == dev.raven.core.model.PlayMethod.TRANSCODE && plan.transcodeReasons.any { it.contains("Video", ignoreCase = true) }
        if (converted) return null
        val stream = plan.source.streams.firstOrNull { it.kind == StreamKind.VIDEO } ?: return null
        val codec = stream.codec?.lowercase() ?: return null
        val format = videoFormat
        val height = format?.height?.takeIf { it > 0 } ?: stream.height ?: return null
        val range = ClipPlayers.rangeOf(format, baseLayer) ?: stream.rangeType?.lowercase()?.takeIf { it != "sdr" }
        val decoder = _videoDecoder.value?.let(dev.raven.core.playback.Decoders::tierOf) ?: dev.raven.core.playback.DecoderTier.HARDWARE
        return dev.raven.core.playback.PlayTrouble.pictureKey(codec, stream.bitDepth, range, height, decoder, stream.profile)
    }

    private fun syncChanged() {
        val w = syncWatch.warning
        w?.let { troublesSeen += it.trouble }
        if (w == _syncWarning.value) return
        _syncWarning.value = w
        if (w != null) log(listOf(w.trouble.title, w.text).joined(words("words_dot"))) { "Out of step: $it" }
    }
    @Volatile private var networkBps: Long? = null

    /** The profile 7 file's kind, once its first frames have been seen (cleared for each title). */
    @Volatile private var dvLayers: dev.raven.core.playback.DolbyVisionLayers? = null

    // This playback's log kept on the device every few seconds while it plays (off the main
    // thread, so a playback whose screen stops answering is still on record) and when it closes.
    private val logKeeper = appScope.launch {
        var lastKept: String? = null
        while (true) {
            kotlinx.coroutines.delay(LOG_KEEP_MS)
            // The player only answers on the main thread; when that has stopped, the last picture read stands.
            kotlinx.coroutines.withTimeoutOrNull(PICTURE_WAIT_MS) {
                kotlinx.coroutines.withContext(Dispatchers.Main) { readPicture() }
            }
            val report = runCatching { report() }.getOrNull() ?: continue
            val key = "${report.item?.id}|${report.events.size}|${report.error}"
            if (report.item != null && key != lastKept) { lastKept = key; keepLog(report) }
        }
    }

    /**
     * The picture's path, refreshed every second while collected (the Info panel): what the decoder
     * gets, HDR and how it's shown, the display's mode, smoothness and how subtitles are drawn.
     */
    fun videoPath(): kotlinx.coroutines.flow.Flow<dev.raven.core.playback.VideoPath> = kotlinx.coroutines.flow.flow {
        // What the user saw in the TV check: HDR going to a display Android says doesn't take it is
        // described with it (Raven can't see the HDMI signal).
        val showedHdr = deviceCheck()?.seen?.let(dev.raven.core.playback.TvCheck::showedHdr) == true
        while (true) {
            emit(videoSnapshot().copy(tvShowedHdr = showedHdr, fireTv = android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true)))
            delay(1_000)
        }
    }

    /** The last picture's path read on the main thread, and the plan it was read for. */
    @Volatile private var lastPicture: Pair<PlaybackPlan, dev.raven.core.playback.VideoPath>? = null

    /**
     * The picture's path right now, for a report; null when nothing plays or it can't be read. Off
     * the main thread, where the player refuses to answer, the last one read for this play.
     */
    fun pictureNow(): dev.raven.core.playback.VideoPath? {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) return readPicture()
        val now = _plan.value ?: return null
        return lastPicture?.takeIf { it.first === now }?.second
    }

    /** Main thread only. */
    private fun readPicture(): dev.raven.core.playback.VideoPath? {
        val now = _plan.value ?: return null
        return runCatching { videoSnapshot() }.getOrNull()?.also { lastPicture = now to it }
    }

    /** Whether Raven asked the server to convert the whole title, and which formats, for this play. */
    val conversionForced: Boolean get() = forcedTranscode
    val partsConverted: Set<String> get() = converted

    private fun videoSnapshot(): dev.raven.core.playback.VideoPath {
        val p = _plan.value
        val stream = p?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }
        val f = videoFormat
        val base = baseLayer
        val shownRange = when {
            f == null -> null
            f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION && !base -> "Dolby Vision"
            f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
            f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
            else -> "SDR"
        }
        val type = stream?.rangeType.orEmpty()
        val fileRange = when {
            type.startsWith("DOVIWithEL", ignoreCase = true) -> "Dolby Vision (profile 7)"
            type.startsWith("DOVI", ignoreCase = true) -> "Dolby Vision"
            type.equals("HDR10Plus", ignoreCase = true) -> "HDR10+"
            type.equals("HDR10", ignoreCase = true) -> "HDR10"
            type.equals("HLG", ignoreCase = true) -> "HLG"
            else -> null
        }
        val display = DisplayInfo.read(appContext)
        return dev.raven.core.playback.VideoPath(
            // What the decoder really gets (the server's H.264 when it converts), else the file's.
            inCodec = dev.raven.core.playback.Decoders.videoCodecOf(f?.sampleMimeType) ?: stream?.codec ?: f?.sampleMimeType?.substringAfter('/'),
            inWidth = f?.width?.takeIf { it > 0 } ?: stream?.width,
            inHeight = f?.height?.takeIf { it > 0 } ?: stream?.height,
            inFps = f?.frameRate?.takeIf { it > 0 } ?: stream?.frameRate,
            inRange = shownRange,
            inBits = f?.colorInfo?.lumaBitdepth?.takeIf { it > 0 } ?: dev.raven.core.playback.PlaybackSummary.bitsOf(f?.codecs),
            playedMs = smoothMs,
            fileRange = fileRange?.takeIf { it != shownRange },
            profile7 = profile7Now().takeIf { type.startsWith("DOVIWithEL", ignoreCase = true) },
            dvLayers = dvLayers.takeIf { type.startsWith("DOVIWithEL", ignoreCase = true) },
            software = _videoDecoder.value?.startsWith(dev.raven.core.playback.DeviceCapabilities.SOFTWARE_VIDEO_DECODER) == true,
            tunneled = runCatching { exo.isTunnelingEnabled }.getOrDefault(false),
            displayWidth = display?.width,
            displayHeight = display?.height,
            displayHz = display?.hz,
            displayHdr = display?.hdr,
            droppedFrames = droppedNow(),
            pace = paceNow(),
            syncTrouble = _syncWarning.value?.text,
            bufferedMs = exo.totalBufferedDuration.takeIf { _plan.value != null },
            networkBps = networkBps?.takeIf { p?.url?.startsWith("/") != true },
            fileBps = p?.source?.bitrate?.toLong()?.takeIf { it > 0 && p.url.startsWith("/").not() },
            subtitles = p?.let { subtitleMethod(it) },
            secondSubtitle = _secondSubtitle.value?.label,
            convertingTo = p?.takeIf { it.method == PlayMethod.TRANSCODE }?.let { dev.raven.core.playback.VideoPath.convertingTo(it.url) },
            serverReport = serverReport.takeIf { p != null && p.method != PlayMethod.DIRECT_PLAY },
            toneMapped = toneMappedHere,
            baseLayer = base,
            baseLayerWhy = if (base) dev.raven.core.jellyfin.ProfileCheck.whyNotDolbyVision(capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings()) else null,
            level = stream?.let { s -> levelLine(s) },
            decoderWhy = p?.takeIf { it.method != PlayMethod.TRANSCODE }?.let { plan ->
                val codec = stream?.codec?.lowercase()
                dev.raven.core.playback.Decoders.pictureWhy(
                    _videoDecoder.value, codec, capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings(),
                    stream?.bitDepth, stream?.profile, stream?.level, stream?.height, triedAfterFailure = codec != null && codec in ravenTried,
                )
            },
            // HDR on a screen Android says can't show it, left as HDR on purpose: why (ToneMapping).
            sentAsHdr = ToneMappingVideoRenderer.transferOf(f?.colorInfo)?.takeIf { toneMappedHere == null }?.let { t ->
                dev.raven.core.playback.ToneMapping.notAskedBecause(capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings(), t)
            },
        )
    }

    /** The file's level and reference frames, and the decoder's rating (Raven's software decoder has none), for Info. */
    private fun levelLine(s: dev.raven.core.model.MediaStream): dev.raven.core.words.Words? {
        val file = dev.raven.core.playback.CodecLevels.describeStream(s, levelWord = false) ?: return null
        val software = _videoDecoder.value?.startsWith(dev.raven.core.playback.DeviceCapabilities.SOFTWARE_VIDEO_DECODER) == true
        val rated = capabilities().video[s.codec?.lowercase()]?.takeIf { !software }?.maxLevel?.let { dev.raven.core.playback.CodecLevels.label(s.codec, it) }
        val decoder = rated?.let { dev.raven.core.words.words("lvl_decoder_up_to", it) } ?: if (software) dev.raven.core.words.words("lvl_software_decoder") else null
        return listOfNotNull(file, decoder).joined()
    }

    /** How the chosen subtitle is drawn, in plain words. */
    private fun subtitleMethod(p: PlaybackPlan): dev.raven.core.words.Words {
        val s = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == p.subtitleIndex } ?: return dev.raven.core.words.words("subdraw_off")
        val codec = s.codec?.lowercase()
        return when {
            s.delivery == SubtitleDelivery.ENCODE -> dev.raven.core.words.words("subdraw_burned")
            drawsWithLibass(p) && !dev.raven.core.playback.isStyledSubtitle(codec) -> dev.raven.core.words.words("subdraw_libass_smart", codec?.uppercase() ?: "?", _subtitleLook.value.name.lowercase())
            drawsWithLibass(p) -> if (assRestyled) dev.raven.core.words.words("subdraw_libass_restyled") else dev.raven.core.words.words("subdraw_libass_file")
            pictureFile(p) != null -> dev.raven.core.words.words("subdraw_picture_file")
            dev.raven.core.playback.isStyledSubtitle(codec) -> if (styledMode == dev.raven.core.playback.StyledSubtitles.MINE) dev.raven.core.words.words("subdraw_styled_mine") else dev.raven.core.words.words("subdraw_styled_simple")
            codec in setOf("pgssub", "pgs", "dvdsub", "dvbsub", "vobsub", "sup") -> dev.raven.core.words.words("subdraw_picture", codec?.uppercase().toString())
            else -> dev.raven.core.words.words("subdraw_text", codec?.uppercase() ?: "?")
        }
    }

    private val _videoDecoder = MutableStateFlow<String?>(null)
    val videoDecoder: StateFlow<String?> = _videoDecoder
    private val _audioDecoder = MutableStateFlow<String?>(null)
    val audioDecoder: StateFlow<String?> = _audioDecoder

    private val _segments = MutableStateFlow<List<MediaSegment>>(emptyList())

    /** Intro, credits... from the server, for skip buttons and Up Next timing. */
    val segments: StateFlow<List<MediaSegment>> = _segments
    /** A second subtitle shown at the top of the picture with the usual one (dual subtitles). */
    data class SecondSubtitle(val itemId: String, val index: Int, val label: dev.raven.core.words.Words, val cues: List<dev.raven.core.playback.Cue>)

    private val _secondSubtitle = MutableStateFlow<SecondSubtitle?>(null)
    val secondSubtitle: StateFlow<SecondSubtitle?> = _secondSubtitle

    private val _mainTopShare = MutableStateFlow(0f)

    /**
     * How far down the picture the main subtitles reach from the top right now (a share of its
     * height; 0 when none of them is at the top), when the player draws them itself rather than
     * libass: a line the file puts at the top, or a picture subtitle placed there. The apps' second
     * subtitles line sits below it.
     */
    val mainTopShare: StateFlow<Float> = _mainTopShare

    /** How far the main subtitles at the top reach, from what's on screen ([cues]) and the subtitle size ([scale]). */
    private fun topShare(cues: List<androidx.media3.common.text.Cue>, scale: Float): Float {
        val line = MAIN_LINE_SHARE * scale
        return cues.maxOfOrNull { c ->
            when {
                c.line == androidx.media3.common.text.Cue.DIMEN_UNSET -> 0f
                c.bitmap != null && c.lineType == androidx.media3.common.text.Cue.LINE_TYPE_FRACTION && c.line < 0.5f ->
                    c.line + (c.bitmapHeight.takeIf { it != androidx.media3.common.text.Cue.DIMEN_UNSET } ?: line)
                c.lineType == androidx.media3.common.text.Cue.LINE_TYPE_FRACTION && c.line < 0.5f ->
                    c.line + line * (c.text?.lines()?.size ?: 1)
                c.lineType == androidx.media3.common.text.Cue.LINE_TYPE_NUMBER && c.line >= 0f ->
                    line * (c.line + (c.text?.lines()?.size ?: 1))
                else -> 0f
            }
        } ?: 0f
    }
    private var secondJob: Job? = null

    private val _creditScenes = MutableStateFlow<dev.raven.core.playback.CreditScenesInfo?>(null)

    /** Scenes during and after this title's credits: where (to skip to them) or only that there are some. */
    val creditScenes: StateFlow<dev.raven.core.playback.CreditScenesInfo?> = _creditScenes
    private val _trickplay = MutableStateFlow<TrickplayInfo?>(null)

    /** Scrubbing thumbnails, when the server has them. */
    val trickplay: StateFlow<TrickplayInfo?> = _trickplay

    /** Position and duration (ms), updated twice a second while playing. */
    data class Progress(val positionMs: Long, val durationMs: Long)

    private val _progress = MutableStateFlow(Progress(0, 0))
    val progress: StateFlow<Progress> = _progress

    private var selectionApplied = false
    private var progressJob: Job? = null

    /** The one start in flight: a newer request (track change, retry, next item) replaces it. */
    private var startJob: Job? = null

    /** Subtitle timing per subtitle stream of this item, and the retime in flight. */
    private val subtitleOffsets = mutableMapOf<Int, Long>()
    private var retimeJob: Job? = null

    /** The last few hundred things the player did, for a playback report. */
    private val events = ArrayDeque<String>()
    private val clock = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)

    /** Adds a line to the playback log from outside the session (e.g. the refresh-rate switch). */
    fun note(message: String) = log(message)

    /** Shows a short message over the video (cleared after a few seconds). */
    fun tell(message: String) = showNotice(dev.raven.core.words.Words.plain(message))

    /** A log line with [words] in it, added once they are read in the app's language. */
    private fun log(words: Words, line: (String) -> String) { appScope.launch { log(line(words.string())) } }

    /** A log line with shared text in it, read in the app's language ([Words.string]) before it's added: never a [Words]' code. */
    private fun logSaid(line: suspend () -> String) { appScope.launch { log(line()) } }

    private fun log(message: String) = synchronized(events) {
        if (events.size >= MAX_EVENTS) events.removeFirst()
        events.addLast("${clock.format(java.util.Date())}  $message")
    }

    private fun logSkip(l: dev.raven.core.playback.SkipLog.Line) = synchronized(events) {
        if (l.replaces != null && events.lastOrNull()?.endsWith("  ${l.replaces}") == true) events.removeLast()
        log(l.text)
    }

    /**
     * Extended media information for what's playing: the file and its streams, the server's
     * picks, what the player has and what's on, how subtitles are drawn ([styled] is the user's
     * choice for ASS/SSA), and for a download what its saved ASS files hold.
     */
    suspend fun mediaInfo(styled: dev.raven.core.playback.StyledSubtitles): String {
        val p = _plan.value ?: return "Nothing is playing yet."
        val tracks = exo.currentTracks.groups.flatMap { g ->
            val type = when (g.type) { C.TRACK_TYPE_VIDEO -> "video"; C.TRACK_TYPE_AUDIO -> "audio"; C.TRACK_TYPE_TEXT -> "subtitles"; else -> "other" }
            (0 until g.length).map { i ->
                val f = g.getTrackFormat(i)
                dev.raven.core.playback.PlayerTrack(type, f.id, f.language, f.label, f.sampleMimeType, f.codecs, g.isTrackSelected(i), g.isTrackSupported(i))
            }
        }
        val local = localProgress != null
        val files = if (!local) emptyMap() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            p.externalSubtitles.filter { it.mimeType == MimeTypes.TEXT_SSA }.associate { s ->
                val file = File(s.url)
                file.name to runCatching { dev.raven.core.playback.MediaInfo.aboutAss(file.readText()) }.getOrElse { listOf("Couldn't read it: ${it.message}") }
            }
        }
        return dev.raven.core.playback.MediaInfo.render(
            item = _item.value, source = p.source, plan = p, local = local, playerTracks = tracks,
            subtitles = dev.raven.core.playback.SubtitleDrawing(
                styled, p.styledSubtitle && styled != dev.raven.core.playback.StyledSubtitles.MINE,
                libass = if (!AssSubtitleView.isAvailable) null else _assTrack.value != null,
                fonts = _assTrack.value?.fonts?.size ?: 0,
            ),
            videoDecoder = _videoDecoder.value, audioDecoder = _audioDecoder.value, subtitleFiles = files,
        )
    }

    /**
     * After the display changed mode (a refresh-rate switch re-syncs HDMI): if surround sound the
     * output takes as it is was decoded only because the output briefly took nothing but PCM, the
     * sound is rebuilt so it's passed through again (a moment's silence). Checked a few times, as
     * the receiver's abilities come back a little after the picture.
     */
    fun recheckAudioOutput() {
        scope.launch {
            for (wait in listOf(0L, 1_500L, 3_000L)) {
                delay(wait)
                val f = audioInFormat ?: return@launch
                if (_audioPath.value.delivery != dev.raven.core.playback.AudioDelivery.DECODED) return@launch
                // Decoded on purpose: Night/Clearer dialogue or another speed.
                if (nightMode.active || exo.playbackParameters.speed != 1f) return@launch
                val encoding = MimeTypes.getEncoding(f.sampleMimeType ?: return@launch, f.codecs)
                if (encoding == C.ENCODING_INVALID) return@launch
                val accepts = runCatching {
                    androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(appContext, androidx.media3.common.AudioAttributes.DEFAULT, null).supportsEncoding(encoding)
                }.getOrDefault(false)
                if (!accepts) continue
                log("The output takes ${f.sampleMimeType} again after the display change: rebuilding the sound to pass it through")
                seekedAt = System.currentTimeMillis()
                val params = exo.trackSelectionParameters
                exo.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                delay(60)
                exo.trackSelectionParameters = params
                return@launch
            }
        }
    }

    /**
     * Runs once the server's answer is in and before the player is given it (and so before any
     * sound is set up): the TV switches its refresh rate here. Null: straight on.
     */
    @Volatile var beforePlay: (suspend (PlaybackPlan) -> Unit)? = null

    /** What the device check found here (refresh-rate switch timings, for the matcher). */
    suspend fun deviceCheck(): dev.raven.core.playback.DeviceCheck? = runCatching { settings.current().deviceCheck }.getOrNull()

    /** What the player did recently, oldest first. */
    fun eventLog(): List<String> = synchronized(events) { events.toList() } +
        pieces.lines().let { if (it.isEmpty()) it else listOf("The stream's latest pieces, as asked for:") + it } // English on purpose: the playback log

    /** Notices the playback landing somewhere nobody skipped to ([lookForLeap]). */
    private val leapWatch = dev.raven.core.playback.LeapWatch()
    private val skipLog = dev.raven.core.playback.SkipLog()

    /** Where the wait after a skip goes, for the log; used by the player's threads too, locked on itself. */
    private val skipTiming = dev.raven.core.playback.SkipTiming()
    private val skipTold = object : FullFrameStart.Skips {
        override fun began(toMs: Long, frameMs: Long?) = synchronized(skipTiming) {
            skipTiming.began(toMs, frameMs, pictures.decoded.get(), pictures.decodeNs.get() / 1_000_000, android.os.SystemClock.elapsedRealtime())
        }
        override fun loadedToPlace() = synchronized(skipTiming) { skipTiming.loadedToPlace(android.os.SystemClock.elapsedRealtime()) }
    }

    /** The skip the log has a line for hasn't played yet (Raven setting the sound up again has none). */
    private var skipToTime = false

    /** Whose skip is being carried out ([skipping]); null: Raven's own. */
    private var skipBy: dev.raven.core.playback.SkipBy? = null

    /** The pieces of a converted stream, for the log. */
    private lateinit var pieces: WatchedPieces

    /** Seeks made in [block] are logged as [by]'s (the first said counts: the controls carry out others' skips too). */
    private inline fun <T> skipping(by: dev.raven.core.playback.SkipBy, block: () -> T): T {
        val outer = skipBy
        skipBy = outer ?: by
        try { return block() } finally { skipBy = outer }
    }

    /** To [positionMs], for [by] (the log says who). */
    fun skipTo(positionMs: Long, by: dev.raven.core.playback.SkipBy) = skipping(by) { seekTo(positionMs) }

    /** Whether positions in what's playing can be judged: a channel's move with its window, and a file without an index starts over by itself. */
    private fun leapsCount() = _plan.value != null && exo.isCurrentMediaItemSeekable && !exo.isCurrentMediaItemLive

    /**
     * Where the playback is, for everything that shows, saves or goes on from it: the player's
     * position, or the last good one for the moment after a leap nobody asked for.
     */
    private fun here(): Long {
        val at = exo.currentPosition
        return if (leapsCount()) leapWatch.good(at, android.os.SystemClock.elapsedRealtime(), exo.playbackParameters.speed) else at
    }

    /**
     * Playback that landed somewhere else in the title by itself goes back to where it was: the
     * stream loaded again from there, then (converted by the server) a new one, then left alone
     * ([dev.raven.core.playback.LeapWatch]). True when it's going back. Nothing is shown.
     */
    private fun lookForLeap(): Boolean {
        val p = _plan.value ?: return false
        // Already on the way to another stream: judged again once that plays (until then [here] keeps the good position).
        if (!leapsCount() || startJob?.isActive == true) return false
        val converted = p.method != PlayMethod.DIRECT_PLAY && localProgress == null
        val leap = leapWatch.look(exo.currentPosition, android.os.SystemClock.elapsedRealtime(), exo.playbackParameters.speed, converted) ?: return false
        val time = dev.raven.core.playback.SkipLog.Companion::filmTime
        log("Playback leaped ${time(leap.fromMs)} -> ${time(leap.toMs)} with nobody skipping: " + when (leap.then) { // English on purpose: the playback log
            dev.raven.core.playback.LeapWatch.Then.RELOAD -> "loading it again from where it was" // English on purpose: the playback log
            dev.raven.core.playback.LeapWatch.Then.NEW_STREAM -> "the same place again, so asking the server for a new stream" // English on purpose: the playback log
            dev.raven.core.playback.LeapWatch.Then.PLAY_ON -> "loading it again didn't help, so playing on" // English on purpose: the playback log
        })
        pieces.lines().takeLast(LEAP_PIECES).forEach(::log)
        if (leap.then == dev.raven.core.playback.LeapWatch.Then.PLAY_ON) return false
        // Raven's own reload: its buffering isn't a stall, and the sound's jump isn't a fault to offer a fix for.
        seekedAt = System.currentTimeMillis()
        stutterWatch.reset()
        syncWatch.settling(System.currentTimeMillis())
        when {
            // Watching together: the group keeps its own time, and says when to play.
            inGroup -> exo.seekTo(leap.fromMs)
            leap.then == dev.raven.core.playback.LeapWatch.Then.NEW_STREAM ->
                restart(leap.fromMs, forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
            else -> play(p, leap.fromMs, _item.value?.name.orEmpty(), keepPaused = !exo.playWhenReady)
        }
        return true
    }

    /** Set for a downloaded file: where progress goes instead of the server. */
    private var localProgress: (suspend (positionMs: Long, durationMs: Long, ended: Boolean) -> Unit)? = null

    /** Formats tried with Raven's decoder this item after the device's failed ([RavenDecoder]); once each. */
    @Volatile private var ravenTried: Set<String> = emptySet()
    @Volatile private var ravenItem: String? = null

    /**
     * This item's sound folded down by the device's decoder: the channels it gave, and whether
     * Raven's decoder took over ([deviceDecoded]); Info says so. Kept across the restart it causes.
     */
    @Volatile private var foldedTo: Folded? = null

    /** A sound format ([mime]) the device's decoder gave only [channels] of; [raven]: Raven's decoder took it over. */
    private data class Folded(val mime: String?, val channels: Int, val raven: Boolean)

    /** The mime types the device's decoders are skipped for: the formats set to Raven's decoder, and those tried with it. */
    @Volatile private var ravenMimes: Set<String> = emptySet()

    /** What opens a title's file (or the server's stream) and its subtitles. */
    private lateinit var mediaSources: DefaultMediaSourceFactory

    private val exo: ExoPlayer = run {
        // The auth header covers direct play, HLS playlists and segments, and subtitle files.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(mapOf("Authorization" to server.authorizationHeader()))
        pieces = WatchedPieces(http, skipTiming, ::log)
        // Night mode sits in the audio path; it's off (passes audio through) until switched on.
        val renderers = object : DefaultRenderersFactory(context) {
            // Raven's software video decoder, after the device's own: only for video it can't decode.
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, eventHandler: android.os.Handler, eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
                // HDR on a screen without it: the decoder is asked for SDR (ToneMapping).
                ToneMappingVideoRenderer.replaceIn(
                    out, context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs,
                    wantSdr = { t -> dev.raven.core.playback.ToneMapping.wantSdr(capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings(), t) },
                    onToneMapped = { done ->
                        toneMappedHere = done
                        log(if (done) "HDR on a screen without it: the decoder tone-maps it to SDR" else "HDR on a screen without it: the decoder ignored the request for SDR")
                    },
                    dolbyVision = { dev.raven.core.playback.CapabilityRules.dolbyVisionAllowed(capabilities(), measuredIn ?: dev.raven.core.playback.PlaybackSettings()) },
                    onCodec = { mime ->
                        videoCodecMime = mime
                        log("Video decoder opened for $mime")
                    },
                )
                out += dev.raven.ffmpeg.FfmpegVideoRenderer(context, allowedVideoJoiningTimeMs, eventHandler, eventListener, 50, pictures)
            }

            // Opus with more than two channels: FFmpeg's decoder ahead of the device's own (which on
            // some devices puts the centre in the left front, and falls behind on slower ones).
            override fun buildAudioRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, audioSink: androidx.media3.exoplayer.audio.AudioSink, eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
                // The device's sound decoders asked for every channel (and night mode on AAC: the decoder evens
                // it out from the stream's own loudness data): RavenAudioRenderer.
                RavenAudioRenderer.replaceIn(
                    out, context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink,
                    nightOn = { nightMode.enabled },
                    onLoudness = { evened ->
                        if (evened != nightMode.decoderEvensOut) log(if (evened) "Night mode: the AAC decoder evens out this sound from its own loudness data" else "Night mode: evened out here")
                        nightMode.decoderEvensOut = evened
                    },
                    onDecoded = { channels, unusualMask -> scope.launch { deviceDecoded(channels, unusualMask) } },
                )
                out.add(0, dev.raven.ffmpeg.MultichannelOpusRenderer(eventHandler, eventListener, audioSink))
            }

            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink {
                // Never handed to Media3's own sink, which skips them for float sound (ProcessingSink).
                val sink = ProcessingSink.create(context, listOf(upmix, nightMode, channelMeters), enableFloatOutput, enableAudioTrackPlaybackParams)
                // Audio sync: the player follows the audio clock, so moving the clock moves the
                // picture against the sound (decoded or passed through to a receiver alike).
                // Night mode only works on decoded sound: while it's on, encoded formats this
                // device can decode aren't passed through, so the player decodes them instead; so
                // are formats the user chose to decode here. DTS core only: see ChoosingAudioSink.
                // Processed sound (dialogue, night mode) encoded to Dolby Digital where the user asked for it.
                val encoding = DolbyEncodingSink(
                    sink, listOf(upmix, nightMode, channelMeters),
                    wanted = { processedAsDolby && nightMode.active },
                    onEncoding = { channels, bitrate ->
                        if (channels != null) log("Sound out: Dolby Digital ${if (channels >= 6) "5.1" else if (channels == 2) "2.0" else "1.0"} at ${bitrate / 1000} kbps, encoded here after ${processingLine(saySource = false)}") // English on purpose: the playback log
                    },
                )
                return object : ChoosingAudioSink(
                    encoding,
                    decode = { format ->
                        NightModeDecoding.decodeInstead(format) && (nightMode.active || NightModeDecoding.codecOf(format) in decodeHere)
                    },
                    coreOnly = { dtsCoreOnly },
                ) {
                    override fun configure(config: androidx.media3.exoplayer.audio.AudioSink.AudioSinkConfig) {
                        // Sent untouched from here: nothing of it can be measured.
                        if (config.format.sampleMimeType != MimeTypes.AUDIO_RAW) channelMeters.clear()
                        super.configure(config)
                    }

                    override fun handleBuffer(buffer: java.nio.ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
                        channelMeters.arriving(presentationTimeUs)
                        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
                    }

                    override fun flush() {
                        super.flush()
                        channelMeters.clear()
                    }

                    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                        val position = super.getCurrentPositionUs(sourceEnded)
                        if (position == androidx.media3.exoplayer.audio.AudioSink.CURRENT_POSITION_NOT_SET) return position
                        channelMeters.heard(position)
                        return dev.raven.core.playback.AudioSync.shiftedPositionUs(position, audioDelayUs + outputDelayUs)
                    }
                }
            }
        }.setEnableDecoderFallback(true)
            // Decoded sound as float where the decoder gives it (Raven's decoder, and device decoders
            // that take the request): 24-bit masters (DTS-HD MA, TrueHD, FLAC) keep their resolution
            // through the sound processing and out, instead of being cut to 16-bit first. Media3 skips
            // the processors on float, so ProcessingSink runs them.
            .setEnableAudioFloatOutput(true)
            // FFmpeg (ffmpeg-decoder) only for audio the device has no decoder for.
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            // Formats set to Raven's decoder (or tried with it after the device's failed): the
            // device's decoders aren't offered, so Raven's FFmpeg renderer takes them.
            .setMediaCodecSelector { mime, secure, tunneling ->
                if (mime in ravenMimes) emptyList() else androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            }
        // Read-ahead sized to the memory this app may use (ReadAhead): a 1 GB box can't hold Media3's default.
        val heap = Runtime.getRuntime().maxMemory()
        val lowRam = runCatching { (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice }.getOrDefault(false)
        val readAhead = dev.raven.core.playback.ReadAhead.targetBytes(heap, lowRam)
        log(dev.raven.core.playback.ReadAhead.describe(readAhead, heap))
        readAheadBytes = readAhead.toLong()
        // DefaultDataSource sends http(s) through the authorised source and reads downloaded
        // files (file://) and their subtitles itself; the http source alone can't open files.
        // Dual-layer Dolby Vision (profile 7): as it is, rewritten as profile 8.1, or its HDR10
        // base layer, by what this device decodes.
        mediaSources = DefaultMediaSourceFactory(context, DolbyVisionProfile7(
            { profile7Now() },
            onFailures = { n -> log("Dolby Vision: $n frames' metadata couldn't be converted (shown as HDR10)") },
            onProfile7 = { way -> isProfile7 = true; log(way.label) { "Dolby Vision profile 7 opened: plays $it" } },
            onLayers = { layers, bytes ->
                dvLayers = layers
                log("Dolby Vision profile 7: ${layers.label}, enhancement layer ${bytes / 1024} KB a frame, removed before the decoder")
                _item.value?.id?.let { onDvLayers(it, layers) }
            },
        )).setDataSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, pieces))
        ExoPlayer.Builder(context)
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setTargetBufferBytes(readAhead).setPrioritizeTimeOverSizeThresholds(false).build())
            .setRenderersFactory(renderers)
            .setMediaSourceFactory(mediaSources)
            .setTrackSelector(androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context, OneStream { _plan.value.let { it != null && it.isHls && it.method != PlayMethod.DIRECT_PLAY } }))
            .build()
    }

    /** The group this player follows, while watching together. */
    private var group: SyncPlayController? = null
    private val inGroup get() = group != null

    /**
     * The player for screens, notifications and media buttons. While watching together, play,
     * pause and seek here ask the group instead, and the group's commands drive [exo].
     */
    val player: Player = object : ForwardingPlayer(exo) {
        // The surface PlayerView draws on, watched for the frame-rate hint.
        override fun setVideoSurfaceView(surfaceView: android.view.SurfaceView?) { super.setVideoSurfaceView(surfaceView); watchSurface(surfaceView?.holder) }
        override fun clearVideoSurfaceView(surfaceView: android.view.SurfaceView?) { super.clearVideoSurfaceView(surfaceView); if (surfaceView?.holder === videoHolder) watchSurface(null) }
        override fun setVideoSurfaceHolder(surfaceHolder: android.view.SurfaceHolder?) { super.setVideoSurfaceHolder(surfaceHolder); watchSurface(surfaceHolder) }
        override fun clearVideoSurfaceHolder(surfaceHolder: android.view.SurfaceHolder?) { super.clearVideoSurfaceHolder(surfaceHolder); if (surfaceHolder === videoHolder) watchSurface(null) }
        override fun play() = group?.requestPlay() ?: super.play()
        override fun pause() = group?.requestPause() ?: super.pause()
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            val g = group ?: return super.setPlayWhenReady(playWhenReady)
            if (playWhenReady) g.requestPlay() else g.requestPause()
        }
        // Never a place it only leaped to: see [here].
        override fun getCurrentPosition() = here()
        override fun seekTo(positionMs: Long) = skipping(dev.raven.core.playback.SkipBy.CONTROLS) { group?.requestSeek(positionMs) ?: if (cantSkip()) offerRepackage() else super.seekTo(positionMs) }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) = skipping(dev.raven.core.playback.SkipBy.CONTROLS) {
            group?.requestSeek(positionMs)
                ?: if (mediaItemIndex == exo.currentMediaItemIndex && cantSkip()) offerRepackage() else super.seekTo(mediaItemIndex, positionMs)
        }
        override fun seekBack() = skipping(dev.raven.core.playback.SkipBy.CONTROLS) { group?.requestSeek(here() - exo.seekBackIncrement) ?: if (cantSkip()) offerRepackage() else super.seekBack() }
        override fun seekForward() = skipping(dev.raven.core.playback.SkipBy.CONTROLS) { group?.requestSeek(here() + exo.seekForwardIncrement) ?: if (cantSkip()) offerRepackage() else super.seekForward() }
    }

    /**
     * Skipping can't work in what's playing: a file streamed as it is that Media3 found no index in
     * (an MKV whose Cues players can't find), so a seek would restart it or do nothing. Not for a
     * download (nothing to repackage) or a live channel.
     */
    private fun cantSkip(): Boolean {
        val p = _plan.value ?: return false
        return p.method == PlayMethod.DIRECT_PLAY && localProgress == null && exo.playbackState != Player.STATE_IDLE &&
            !exo.isCurrentMediaItemSeekable && !exo.isCurrentMediaItemLive && exo.duration != androidx.media3.common.C.TIME_UNSET
    }

    private fun offerRepackage() {
        if (!_skipOffer.value) log("Can't skip: the file has no index the player can find; offering to repackage it on the server")
        _skipOffer.value = true
    }

    /**
     * Plays on from here repackaged on the server, for this title: the same picture and sound
     * (copied, not converted) in a stream that can be skipped through.
     */
    fun repackageForSkipping() {
        val p = _plan.value ?: return
        _skipOffer.value = false
        repackaged = true
        log("Repackaged on the server so it can be skipped through")
        restart(here(), forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
    }

    /** "Repackage" put aside: offered again at the next skip. */
    fun dismissSkipOffer() {
        _skipOffer.value = false
    }

    val controls = object : PlaybackControls {
        override val isPlaying get() = exo.isPlaying
        override fun togglePlay() = if (exo.isPlaying) player.pause() else player.play()
        override fun seekBy(deltaMs: Long) = player.seekTo((here() + deltaMs).coerceAtLeast(0))
        override val item get() = _item.value
        override val positionMs get() = here()
        override fun seekTo(ms: Long) = player.seekTo(ms.coerceAtLeast(0))
    }

    /** What SyncPlay drives: loads start paused, and the group's commands act on [exo] directly. */
    private val syncPlayer = object : SyncPlayer {
        var loading: String? = null
        override val itemId get() = loading ?: _item.value?.id
        override val positionMs get() = here()
        override val isPlaying get() = exo.isPlaying
        override val isReady get() = loading == null && _plan.value != null && exo.playbackState == Player.STATE_READY
        override fun load(itemId: String, startMs: Long) {
            loading = itemId
            scope.launch {
                runCatching { server.getItem(itemId) }
                    .onSuccess {
                        startJob?.cancel()
                        forgetItemState()
                        _item.value = it
                        _plan.value?.let { old -> server.reportStopped(old, here(), goesOn = old.itemId == itemId) }
                        _plan.value = null
                        loading = null
                        restart(startMs, forceTranscode = false, useMemory = true)
                        loadExtras(it.id)
                    }
                    .onFailure {
                        loading = null
                        _error.value = it.shown(dev.raven.core.words.words("player_load_failed"))
                    }
            }
        }
        override fun play() = exo.play()
        override fun pause() = exo.pause()
        override fun seek(positionMs: Long) = skipping(dev.raven.core.playback.SkipBy.GROUP) { exo.seekTo(positionMs.coerceAtLeast(0)) }
        override fun setRate(rate: Float) = exo.setPlaybackSpeed(rate)
        override fun stop() = onEnded()
    }

    /**
     * Follows [syncPlay]'s group whenever this device is in one: joining mid-play hands the
     * current item to the group; leaving carries on alone.
     */
    fun followGroup(syncPlay: SyncPlayController) {
        groupWatch?.cancel()
        scope.launch { syncPlay.notices.collect { showNotice(it) } }
        groupWatch = scope.launch {
            syncPlay.group.map { it != null }.distinctUntilChanged().collect { joined ->
                if (joined && group == null) {
                    group = syncPlay
                    _speed.value = 1f
                    exo.setPlaybackSpeed(1f)
                    val id = syncPlayer.itemId ?: pendingItem?.first
                    if (id != null) syncPlay.attach(syncPlayer, id, if (_plan.value != null) here() else pendingItem?.second ?: 0)
                } else if (!joined && group != null) {
                    syncPlay.detach(syncPlayer)
                    group = null
                }
            }
        }
    }
    private var groupWatch: Job? = null

    /** What [load] was asked for, in case a group is joined before it finished. */
    private var pendingItem: Pair<String, Long>? = null

    private val listener = object : Player.Listener {
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            _mainTopShare.value = if (_assTrack.value != null) 0f else topShare(cueGroup.cues, subtitleStyleNow.scale)
        }

        override fun onTracksChanged(tracks: Tracks) {
            val p = _plan.value ?: return
            if (!selectionApplied && !tracks.isEmpty) {
                selectionApplied = true
                applySelection(p)
            }
        }

        override fun onPlayerError(e: PlaybackException) {
            val format = (e as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat
            log("Error ${e.errorCodeName}: ${e.message}" + (e.cause?.let { "; cause ${it::class.simpleName}: ${it.message}" } ?: "") +
                (format?.let { "; format ${it.sampleMimeType} ${it.codecs ?: ""} ${it.width}x${it.height}" } ?: "") +
                // Where it happened (Media3's own messages don't say), so a report tells whose code failed.
                whereFailed(e)?.let { "; at $it" }.orEmpty())
            val failed = _plan.value
            if (failed != null && failed.method == PlayMethod.TRANSCODE && localProgress == null && e.errorCode in DECODER_ERRORS && retryConversion(failed, e)) return
            if (failed == null || failed.method == PlayMethod.TRANSCODE || localProgress != null) {
                _error.value = dev.raven.core.words.words("player_failed_code", e.errorCodeName)
                return
            }
            val at = here()
            // A file the server can't find (404): converting can't help, as the server can't read it either.
            val missing = (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.takeIf { it.responseCode == 404 || it.responseCode == 410 }
            if (missing != null) {
                val uri = missing.dataSpec.uri.toString()
                val subtitle = failed.externalSubtitles.firstOrNull { it.url.substringBefore('?') == uri.substringBefore('?') }
                if (subtitle != null) {
                    // A subtitle file gone (removed or renamed since the last library scan): the play goes on without it.
                    log("The subtitle file for track ${subtitle.streamIndex} is missing on the server (404): playing on without subtitles")
                    showNotice(dev.raven.core.playback.PlayerNotice.subtitleMissing())
                    stopToRestart(failed, at)
                    _plan.value = null
                    restart(at, forceTranscode = false, audioIndex = failed.audioIndex, subtitleIndex = -1)
                    return
                }
                log("The file is missing on the server (404 for ${uri.substringBefore('?').substringAfterLast("/Videos/").take(80)}): not converted, as the server can't read it either")
                scope.launch { runCatching { server.reportProblem(failed.itemId, failed = true, reason = "File missing on the server") } }
                _error.value = dev.raven.core.words.words("player_file_missing")
                return
            }
            if (e.errorCode in DECODER_ERRORS && failed.method == PlayMethod.DIRECT_PLAY) {
                val renderer = (e as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
                val videoFailed = !MimeTypes.isAudio(renderer?.rendererFormat?.sampleMimeType)
                val failedId = CapabilityRules.failureCapabilityId(failed, videoFailed)
                scope.launch { runCatching { server.reportProblem(failed.itemId, failed = true, reason = e.errorCodeName) } }
                // Only the part that failed is converted, for this play only (nothing is learned):
                // the sound alone, with the picture passed through untouched (converting the picture
                // too is costly, and some servers can't decode it at all), or the picture alone, with
                // the original sound copied. Whether a format is always converted here is the user's
                // choice: the fixer's "Always convert … here", or Settings' Formats.
                val part = failedId?.takeIf { it in dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS || it in dev.raven.core.playback.DeviceCapabilities.VIDEO_CODECS }
                // Raven's decoder first, once, before anything is converted: the step after this
                // device's decoders in the order things play (unless it's what just failed).
                val ravenFailed = part != null && (part in ravenTried || part in (measuredIn?.ravenDecoder ?: emptySet()))
                if (part != null && part !in converted && !ravenFailed && ravenTakes(part, failed, picture = videoFailed)) {
                    ravenTried = ravenTried + part
                    updateRavenMimes()
                    val name = dev.raven.core.playback.codecLabel(part)
                    showNotice(dev.raven.core.playback.PlayerNotice.ravenDecodes(deviceNoun, videoFailed, name, e.errorCodeName))
                    log("${if (videoFailed) "Picture" else "Sound"} failed in the device's decoder at ${at}ms: Raven's decoder takes it ($part), this play only")
                    stopToRestart(failed, at)
                    _plan.value = null
                    restart(at, forceTranscode = false, audioIndex = failed.audioIndex, subtitleIndex = failed.subtitleIndex, convert = converted)
                    return
                }
                if (part != null && part !in converted) {
                    val sound = part in dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS
                    val name = dev.raven.core.playback.codecLabel(part)
                    showNotice(dev.raven.core.playback.PlayerNotice.serverConvertsPart(deviceNoun, sound, name, e.errorCodeName))
                    log("${if (sound) "Sound" else "Picture"} ${failed.method} failed at ${at}ms: the server converts just that ($part), this play only")
                    stopToRestart(failed, at)
                    _plan.value = null
                    restart(at, forceTranscode = false, audioIndex = failed.audioIndex, subtitleIndex = failed.subtitleIndex, convert = converted + part)
                    return
                }
                showNotice(dev.raven.core.playback.PlayerNotice.serverConvertsFile(deviceNoun, e.errorCodeName))
            }
            log("Direct ${failed.method} failed at ${at}ms: retrying as a transcode")
            stopToRestart(failed, at)
            _plan.value = null
            restart(at, forceTranscode = true, audioIndex = failed.audioIndex, subtitleIndex = failed.subtitleIndex)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            group?.onPlayerState()
        }

        override fun onPlaybackStateChanged(state: Int) {
            // Smoothness: a stall is waiting for data after the first picture, other than just after a seek.
            val now = System.currentTimeMillis()
            if (state == Player.STATE_BUFFERING && firstFrameAt != null && now - seekedAt > 3_000) {
                stallFrom = now
                onStall(now)
            }
            if (state == Player.STATE_READY) stallFrom?.let { from -> stalls++; stalledMs += now - from; stallFrom = null }
            log("State ${when (state) { Player.STATE_BUFFERING -> "buffering"; Player.STATE_READY -> "ready"; Player.STATE_ENDED -> "ended"; else -> "idle" }} at ${exo.currentPosition}ms")
            if (state == Player.STATE_READY) {
                val raven = decodedByRaven()
                val told = synchronized(skipTiming) { skipTiming.ready(android.os.SystemClock.elapsedRealtime(), pictures.decoded.get().takeIf { raven }, pictures.decodeNs.get() / 1_000_000) }
                if (skipToTime) told?.let { log(it) }
                skipToTime = false
            }
            group?.onPlayerState()
            if (state != Player.STATE_ENDED) return
            // Ended only because it leaped to the end: back to where it was.
            if (lookForLeap()) return
            group?.let { g ->
                // The group moves on to its next item, or everyone's done.
                val q = g.queue.value
                g.onEnded()
                if (q != null && q.index < q.itemIds.lastIndex) return
            }
            localProgress?.let { record ->
                val duration = exo.duration.coerceAtLeast(0)
                localProgress = null // Recorded as watched here, not again on release.
                appScope.launch { record(duration, duration, true) }
            }
            // A title in several files: on to the next part.
            remainingParts.firstOrNull()?.let { next ->
                if (group == null) {
                    remainingParts = remainingParts.drop(1)
                    load(next.id, fromStart = true, startMs = 0L, nextPart = true)
                    return
                }
            }
            onEnded()
        }
    }

    @Volatile private var hdmiLogged: String? = null

    /** What the HDMI device says of itself (where this box lets Raven read its EDID), logged when it's new or changed. */
    private suspend fun logHdmiReport(o: dev.raven.core.playback.SoundOutput?) {
        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { EdidReader.read() } ?: return
        val notes = r.disagreements(o) + r.hdrNotes(capabilities().hdr)
        val said = r.describe().code() + notes.joinToString("") { "|${it.code()}" }
        if (said == hdmiLogged) return
        hdmiLogged = said
        log("HDMI device reports: ${r.describe().string()}")
        notes.forEach { log("HDMI device and this box disagree: ${it.string()}") }
    }

    // Declared before init: its settings collector runs at once and sets these.
    /** The device's subtitle style, as last read from the settings. */
    @Volatile private var subtitleStyleNow = dev.raven.core.playback.SubtitleStyle()

    /** Whether the current title's show has its own subtitle look picked in the player. */
    @Volatile private var showHasLook = false

    /** The current title's show's own look (its artwork's accent and genres). */
    @Volatile private var showLookNow = dev.raven.core.playback.ShowLook.PLAIN

    /** Whether libass is drawing a styled file with its dialogue restyled (hard to read as made). */
    @Volatile private var assRestyled = false

    private val _subtitleLook = MutableStateFlow(dev.raven.core.playback.SubtitleLook.SMART)

    /** The subtitle look in use for this title: the show's own when picked in the player, else the device's. */
    val subtitleLook: StateFlow<dev.raven.core.playback.SubtitleLook> = _subtitleLook

    /** The fonts shipped with the app for smart subtitles, read once. */
    private val bundledFonts: List<Pair<String, ByteArray>> by lazy {
        dev.raven.core.playback.SubtitleFont.allFiles.mapNotNull { f -> runCatching { f to appContext.assets.open("${dev.raven.core.playback.SubtitleFont.FOLDER}/$f").use { it.readBytes() } }.getOrNull() }
    }

    private val _subtitleAccent = MutableStateFlow<Long?>(null)

    /** The colour picked for this show's foreign lines and songs (ARGB), or null for the household's or the artwork's. */
    val subtitleAccent: StateFlow<Long?> = _subtitleAccent

    private val _lookFromHousehold = MutableStateFlow(false)

    /** Whether this show's look is the household's (this person hasn't picked one; someone else has). */
    val lookFromHousehold: StateFlow<Boolean> = _lookFromHousehold

    init {
        // The HDMI setup changing under a play (a receiver switching inputs, the TV turning on): read it again.
        scope.launch { EdidReader.changes(appContext).collect { logHdmiReport(soundOutput.value) } }
        // A soundbar turning on or off, headphones plugged in: upmix for the new output, or stop.
        scope.launch {
            soundOutput.collect { o ->
                log("Sound output: ${o?.key ?: "unknown"}${o?.maxChannels?.let { " (up to $it channels)" } ?: ""}")
                pauseWatch.soundRestarted(System.currentTimeMillis())
                logHdmiReport(o)
                recheckUpmix("output changed")
            }
        }
        scope.launch { setSoundMode(dev.raven.core.playback.SoundMode.of(settings.current())) }
        scope.launch { setAudioDelay(settings.current().audioDelayMs, resync = false) }
        scope.launch { setFrameRateMatch(settings.current().frameRateMatch) }
        // How styled subtitles are shown can change from the player's settings while playing.
        scope.launch {
            settings.settings.collect { s ->
                threeDMode = s.threeD
                autoResync = s.autoResync
                decodeHere = s.decodeHere
                dtsCoreOnly = s.dtsCoreOnly
                processedAsDolby = s.processedAsDolby
                measuredIn = s
                updateRavenMimes(s)
                val upmixChanged = s.upmixStereo != upmixOn || s.speakerLayouts != speakerLayouts
                upmixOn = s.upmixStereo
                speakerLayouts = s.speakerLayouts
                if (upmixChanged) recheckUpmix("settings")
                profile7 = runCatching { dev.raven.core.playback.CapabilityRules.profile7(capabilities(), s) }.getOrDefault(dev.raven.core.playback.Profile7Playback.BASE_LAYER)
                profile7Settings = s
                val mode = s.subtitleStyle.styled
                val styleChanged = s.subtitleStyle != subtitleStyleNow
                subtitleStyleNow = s.subtitleStyle
                if (styleChanged && !showHasLook) _subtitleLook.value = s.subtitleStyle.look
                if (mode != styledMode || styleChanged) {
                    styledMode = mode
                    _plan.value?.let { applySelection(it); updateAss(it) }
                }
            }
        }
        // Each title's subtitle look: its show's own when picked in the player, else the device's.
        scope.launch { _item.collect { item -> if (item != null) refreshLook(item) } }
        // Tunneled playback, when the device's settings ask for it (the player picks it only
        // when the device's decoders can tunnel this video and audio).
        scope.launch {
            val on = settings.current().tunneling
            (exo.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.let { selector ->
                // Re-choose the tracks' handling when the output's abilities change: a refresh-rate switch
                // drops the HDMI link for a moment (the output takes only PCM meanwhile), and without
                // this surround sound stayed decoded after the receiver came back.
                selector.parameters = selector.buildUponParameters().setTunnelingEnabled(on)
                    .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true).build()
            }
            if (on) log("Tunneled playback on")
        }
        scope.launch {
            while (isActive) {
                lookForLeap()
                _progress.value = Progress(here(), exo.duration.coerceAtLeast(0))
                delay(500)
            }
        }
        // Drift: the player's idea of where the sound is against real time, while playing smoothly.
        scope.launch {
            while (isActive) {
                delay(dev.raven.core.playback.SyncWatch.CLOCK_EVERY_MS)
                val steady = exo.isPlaying && exo.playbackState == Player.STATE_READY && exo.playbackParameters.speed == 1f && !quiet && group == null
                val stallsBefore = syncWatch.stalls
                if (steady) smoothMs += dev.raven.core.playback.SyncWatch.CLOCK_EVERY_MS
                if (steady && System.currentTimeMillis() - seekedAt > SETTLE_AFTER_SEEK_MS) stutterWatch.played(dev.raven.core.playback.SyncWatch.CLOCK_EVERY_MS)
                lookAtPace(steady && System.currentTimeMillis() - seekedAt > SETTLE_AFTER_SEEK_MS, dev.raven.core.playback.SyncWatch.CLOCK_EVERY_MS)
                val fixed = syncWatch.clock(here(), System.currentTimeMillis(), steady)
                if (syncWatch.stalls > stallsBefore) log(
                    if (syncWatch.lastJumpWasReturn) "Sound clock jumped back (${syncWatch.lastStallMs} ms): its timing wobbled, the sound didn't stop; not drift"
                    else "Sound clock jumped (${syncWatch.lastStallMs} ms): the sound held up, or its timing wobbled; not drift, so not lined up again",
                )
                val drift = fixed ?: continue
                if (autoResync) {
                    log("Sound and picture drifted ${drift} ms apart; lined up again")
                    // A seek to where it is sets the sound output up afresh, as stopping and playing again does.
                    exo.seekTo(here())
                } else {
                    log("Sound and picture drifted ${drift} ms apart")
                }
                syncChanged()
            }
        }
        exo.addListener(listener)
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoEnabled(e: AnalyticsListener.EventTime, decoderCounters: androidx.media3.exoplayer.DecoderCounters) {
                droppedBefore = droppedFrames
            }

            override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                decoderAt = System.currentTimeMillis()
                // Raven's software decoder reads as such in the Info panel and reports.
                _videoDecoder.value = if (name.startsWith("raven.ffmpeg.")) "${dev.raven.core.playback.DeviceCapabilities.SOFTWARE_VIDEO_DECODER} ${name.removePrefix("raven.ffmpeg.")}" else name
                applyFrameRateHint()
                log("Video decoder: ${dev.raven.core.playback.Decoders.tierOf(name).name.lowercase()} ($name, ${initializationDurationMs}ms to start)")
            }

            override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                _audioDecoder.value = name
                log("Audio decoder: ${dev.raven.core.playback.Decoders.tierOf(name).name.lowercase()} ($name, ${initializationDurationMs}ms to start)")
            }

            override fun onVideoInputFormatChanged(e: AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                videoFormat = format
                applyMeasured()
                log("Video in: ${format.sampleMimeType} ${format.codecs ?: ""} ${format.width}x${format.height} ${format.frameRate}fps ${format.colorInfo?.toLogString() ?: ""}")
                val fromServer = _plan.value?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }?.frameRate
                _videoFrameRate.value = format.frameRate.takeIf { it > 0 } ?: fromServer
                applyFrameRateHint()
            }

            override fun onAudioInputFormatChanged(e: AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                audioInFormat = format
                log("Audio in: ${format.sampleMimeType} ${format.codecs ?: ""} ${format.channelCount}ch ${format.sampleRate}Hz")
                val stream = _plan.value?.let { p -> p.source.streams.firstOrNull { it.index == p.audioIndex } }
                _audioPath.value = _audioPath.value.copy(
                    inCodec = stream?.codec ?: format.sampleMimeType?.substringAfter('/'),
                    inChannels = format.channelCount.takeIf { it > 0 } ?: stream?.channels,
                    inRateHz = format.sampleRate.takeIf { it > 0 } ?: stream?.sampleRate,
                    inBits = stream?.bitDepth,
                )
            }

            override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                val decoded = config.encoding in setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_8BIT)
                val mixer = runCatching {
                    (appContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager)
                        .getProperty(android.media.AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
                }.getOrNull()
                val output = soundOutput.value
                val layout = dev.raven.core.playback.Speakers.layout(output, speakerLayouts)
                _audioPath.value = _audioPath.value.copy(
                    output = output?.let { dev.raven.core.playback.AudioPath.outputWords(it.label, layout) },
                    upmixedTo = upmix.active?.label,
                    delivery = if (decoded) dev.raven.core.playback.AudioDelivery.DECODED else dev.raven.core.playback.AudioDelivery.BITSTREAM,
                    outFormat = encodingName(config.encoding),
                    outChannels = Integer.bitCount(config.channelConfig).takeIf { it > 0 },
                    outRateHz = config.sampleRate,
                    mixerRateHz = mixer,
                )
                updateProcessing()
                // Surround that could have gone out untouched but was decoded: say why (Info).
                val why = if (!decoded) null else {
                    val path = _audioPath.value
                    val accepts = audioInFormat?.let { f ->
                        val encoding = MimeTypes.getEncoding(f.sampleMimeType ?: "", f.codecs)
                        if (encoding == C.ENCODING_INVALID) null
                        else runCatching { androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(appContext, androidx.media3.common.AudioAttributes.DEFAULT, null).supportsEncoding(encoding) }.getOrNull()
                    }
                    val chosen = audioInFormat?.let { NightModeDecoding.codecOf(it) }?.let { it in decodeHere } == true
                    dev.raven.core.playback.AudioPath.decodeReason(path.inCodec, path.processing, exo.playbackParameters.speed, accepts, chosen)
                        ?.also { w -> log(w) { if (chosen) it else "Decoded rather than passed through: $it" } }
                }
                // A fold-down by the device's decoder, for the format playing now (another track is its own).
                val folded = foldedTo?.takeIf { it.mime == audioInFormat?.sampleMimeType }
                _audioPath.value = _audioPath.value.copy(decodedWhy = why, deviceFoldedTo = folded?.channels, ravenTookOver = folded?.raven == true)
                // What drift warnings name, and what "decode it here" would apply to.
                passedThrough = if (decoded) null else audioInFormat?.let { NightModeDecoding.codecOf(it) }
                // The audio sync the phone measured for this way out (the TV and receiver's own delay).
                soundOut = ClipPlayers.outputOf(config.encoding, Integer.bitCount(config.channelConfig))
                soundTunneled = config.tunneling
                applyMeasured()
                syncWatch.soundPath(passedThrough?.let { "${dev.raven.core.playback.codecLabel(it)} passed through to the receiver" } ?: "")
                log("Audio out: ${encodingName(config.encoding)} ${Integer.bitCount(config.channelConfig)}ch ${config.sampleRate}Hz${if (config.tunneling) " tunneled" else ""}${if (config.offload) " offloaded" else ""}; mixer ${mixer ?: "?"}Hz")
                output?.let { o -> log("Sound output ${o.key}: up to ${o.maxChannels ?: "?"} channels, says it takes ${o.claims.joinToString(", ").ifEmpty { "PCM only" }} untouched") }
            }

            override fun onBandwidthEstimate(e: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
                networkBps = bitrateEstimate
            }

            // Tried again by the player by itself: a slow start or a pause to buffer has its reason in the report.
            override fun onLoadError(
                e: AnalyticsListener.EventTime, loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData, error: java.io.IOException, wasCanceled: Boolean,
            ) {
                val why = generateSequence<Throwable>(error) { it.cause }.take(4).last()
                log("Network: reading from byte ${loadEventInfo.dataSpec.position} failed after ${loadEventInfo.loadDurationMs} ms (${why::class.java.simpleName}: ${why.message})" + if (wasCanceled) "" else "; trying again") // English on purpose: the playback log
            }

            override fun onRenderedFirstFrame(e: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                if (firstFrameAt == null) System.currentTimeMillis().let { now ->
                    firstFrameAt = now
                    // Where the wait went, for finding what's worth making faster.
                    if (answeredAt >= askedAt && fileAt >= answeredAt) log(
                        "First picture ${now - askedAt} ms after opening: the server's answers ${answeredAt - askedAt}, the TV's refresh rate and setting up ${fileAt - answeredAt}, " +
                            "opening the file ${(decoderAt.takeIf { it >= fileAt } ?: now) - fileAt}, decoding and buffering ${now - (decoderAt.takeIf { it >= fileAt } ?: now)}" +
                            // Drawn by the decoder that long before the app, busy with something else, got to showing it.
                            (android.os.SystemClock.elapsedRealtime() - renderTimeMs).let { late -> if (late in SHOWN_LATE_MS..60_000) ", of which ready but not shown $late" else "" },
                    )
                }
                _firstFrameShown.value = true
                syncWatch.settling(System.currentTimeMillis())
            }

            override fun onPositionDiscontinuity(e: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_INTERNAL) {
                    leapWatch.moved(newPosition.positionMs, android.os.SystemClock.elapsedRealtime())
                    pieces.skipped()
                }
                if (reason == Player.DISCONTINUITY_REASON_SEEK) skipLog.skipped(
                    oldPosition.positionMs, newPosition.positionMs, skipBy ?: dev.raven.core.playback.SkipBy.RAVEN, android.os.SystemClock.elapsedRealtime(),
                )?.let { logSkip(it); skipToTime = true }
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { seekedAt = System.currentTimeMillis(); stutterWatch.reset() }
                when (reason) {
                    // A jump nobody asked for, within one item: the file's own timing.
                    Player.DISCONTINUITY_REASON_INTERNAL ->
                        if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex && !lookForLeap()) { syncWatch.timingJump(System.currentTimeMillis()); syncChanged() }
                    else -> syncWatch.settling(System.currentTimeMillis())
                }
            }

            override fun onAudioUnderrun(e: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                log("Sound ran dry (buffer ${bufferSizeMs}ms, last fed ${elapsedSinceLastFeedMs}ms before)")
                syncWatch.underrun(System.currentTimeMillis())
                syncChanged()
            }

            override fun onVideoFrameProcessingOffset(e: AnalyticsListener.EventTime, totalProcessingOffsetUs: Long, frameCount: Int) {
                syncWatch.frameTiming(totalProcessingOffsetUs, frameCount, System.currentTimeMillis())
                syncChanged()
            }

            override fun onDroppedVideoFrames(e: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                this@PlaybackSession.droppedFrames += droppedFrames
                log("Dropped $droppedFrames video frames in ${elapsedMs}ms")
                // Frames dropped while it starts again after a seek or a restart aren't the decoder falling behind.
                // Raven's decoder is watched by [lookAtPace], which sees these too.
                if (System.currentTimeMillis() - seekedAt > SETTLE_AFTER_SEEK_MS && !decodedByRaven()) stutterWatch.dropped(droppedFrames)
                checkStutter()
            }

            override fun onAudioSinkError(e: AnalyticsListener.EventTime, audioSinkError: Exception) {
                log("Audio output error: ${audioSinkError::class.simpleName}: ${audioSinkError.message}")
                pauseWatch.soundRestarted(System.currentTimeMillis())
                // The sound's time leaped far away: [lookForLeap] sees to it, with nothing to offer.
                val far = (audioSinkError as? androidx.media3.exoplayer.audio.AudioSink.UnexpectedDiscontinuityException)
                    ?.let { kotlin.math.abs(it.actualPresentationTimeUs - it.expectedPresentationTimeUs) / 1000 > dev.raven.core.playback.LeapWatch.LEAP_MS } == true
                if (far && leapsCount()) return
                syncWatch.soundRestarted(System.currentTimeMillis())
                syncChanged()
            }

            override fun onAudioCodecError(e: AnalyticsListener.EventTime, audioCodecError: Exception) {
                log("Audio decoder error: ${audioCodecError::class.simpleName}: ${audioCodecError.message}")
            }

            override fun onVideoCodecError(e: AnalyticsListener.EventTime, videoCodecError: Exception) {
                log("Video decoder error: ${videoCodecError::class.simpleName}: ${videoCodecError.message}")
            }
        })
    }

    /** Loads [itemId] and starts playing: at [startMs] if given, else resuming unless [fromStart]. */
    /** The rest of a title split across several files, played on when each part ends. */
    private var remainingParts: List<MediaItem> = emptyList()

    /**
     * Plays [itemId]. [audioIndex]/[subtitleIndex] (-1: subtitles off) are picks made elsewhere, e.g.
     * on a phone that sent this here; without them the show's remembered tracks apply.
     */
    fun load(itemId: String, fromStart: Boolean, startMs: Long? = null, audioIndex: Int? = null, subtitleIndex: Int? = null) {
        requestedTracks = (audioIndex to subtitleIndex).takeIf { audioIndex != null || subtitleIndex != null }
        load(itemId, fromStart, startMs, nextPart = false)
    }

    /** The start under way picks up where the title was left ([FullFrameStart]). */
    private var resuming = false

    /** Tracks asked for by whoever started this (another device), used once. */
    private var requestedTracks: Pair<Int?, Int?>? = null

    /** A "Watch from here" stretch: nothing is reported to the server (watch history and resume points stay as they were). */
    private var quiet = false

    /** The item playing, where it counts as watched ([dev.raven.core.playback.PlaybackMoments.watchedAtMs]) and its length; noted while it plays. */
    @Volatile private var watchedAt: Triple<String, Long, Long>? = null

    /** Notes [watchedAt] for what's playing now (main thread: reads the exo). */
    private fun noteWatchedAt() {
        val id = _item.value?.id ?: return
        val duration = exo.duration.takeIf { it > 0 } ?: return
        watchedAt = Triple(id, dev.raven.core.playback.PlaybackMoments.watchedAtMs(duration, _segments.value) ?: return, duration)
    }

    /**
     * Where [itemId]'s stop is reported: past the credits (or 90 %), its end, so Jellyfin marks it
     * watched as when it plays to the end (skipping to the next episode as the ending starts
     * counts); before that, where it stopped.
     */
    private fun stopAt(itemId: String, positionMs: Long): Long =
        watchedAt?.takeIf { it.first == itemId && positionMs >= it.second && positionMs < it.third }?.third ?: positionMs

    /** Where a "Watch from here" stretch stops (null: play to the end). */
    private var clipEndMs: Long? = null

    /**
     * Plays a "Watch from here" stretch: [itemId] from [startMs] to [endMs], then ends. It isn't reported, so the
     * user's watch history and resume points don't change, and nothing plays on after it.
     */
    fun loadClip(itemId: String, startMs: Long, endMs: Long) {
        quiet = true
        clipEndMs = endMs
        log("Stretch $startMs–$endMs")
        load(itemId, fromStart = false, startMs = startMs, nextPart = true)
        scope.launch {
            while (isActive) {
                delay(250)
                if (here() >= endMs && _plan.value != null) {
                    exo.pause()
                    onEnded()
                    break
                }
            }
        }
    }

    private var holdUpJob: Job? = null

    /** While the player opens, notes each time the app's main thread was too busy to answer: nothing is drawn, nor a ready picture shown, meanwhile. */
    private fun watchForHoldUps() {
        holdUpJob?.cancel()
        holdUpJob = scope.launch {
            val watch = HeldUpBy()
            try {
                val until = android.os.SystemClock.elapsedRealtime() + HOLD_UP_WATCH_MS
                while (true) {
                    val asked = android.os.SystemClock.elapsedRealtime()
                    if (asked >= until) break
                    watch.answered()
                    delay(HOLD_UP_LOOK_MS)
                    val late = android.os.SystemClock.elapsedRealtime() - asked - HOLD_UP_LOOK_MS
                    val by = watch.taken()
                    if (late >= HOLD_UP_MS) {
                        log("The app was held up for $late ms just before this") // English on purpose: the playback log
                        by.forEach { log("  busy with: $it") } // English on purpose: the playback log
                    }
                }
            } finally { watch.stop() }
        }
    }

    private fun load(itemId: String, fromStart: Boolean, startMs: Long?, nextPart: Boolean) {
        dvLayers = null
        isProfile7 = false
        log("Load $itemId (fromStart=$fromStart, startMs=$startMs${if (nextPart) ", next part" else ""})")
        if (!nextPart) remainingParts = emptyList()
        pendingItem = itemId to (startMs ?: 0)
        // A "Watch from here" stretch is this device's own, even in a watch-together group.
        group?.takeIf { !quiet }?.let { g ->
            // Watching together: the group decides where everyone starts.
            g.attach(syncPlayer, itemId, startMs ?: 0)
            return
        }
        forgetItemState()
        watchForHoldUps()
        startJob?.cancel()
        startJob = scope.launch {
            // Asked alongside the title: nothing about it is needed for this.
            val quality = if (qualityItem != itemId) async { askQuality() } else null
            playAhead?.sincePressed(itemId)?.let(::log)
            runCatching { playAhead?.title(itemId) ?: server.itemToPlay(itemId) }
                .onSuccess { (it, file) ->
                    _item.value = it
                    val asked = requestedTracks.also { requestedTracks = null }
                    // From where it was left, a few seconds early will do; a place that was asked for is kept to.
                    resuming = startMs == null && !fromStart && !quiet
                    start(
                        startMs ?: if (fromStart) 0L else it.user.positionMs, forceTranscode = false,
                        audioIndex = asked?.first, subtitleIndex = asked?.second, useMemory = asked == null,
                        file = file, quality = quality,
                    )
                    loadExtras(it.id)
                    if (!nextPart && (it.partCount ?: 1) > 1) {
                        remainingParts = runCatching { server.additionalParts(it.id) }.getOrDefault(emptyList())
                        log("${remainingParts.size} more part(s) to play after this one")
                    }
                }
                .onFailure { _error.value = it.shown(dev.raven.core.words.words("player_load_failed")) }
        }
    }

    private suspend fun withRememberedLanguages(item: MediaItem, plan: PlaybackPlan): PlaybackPlan {
        val series = dev.raven.core.playback.TrackSelection.memoryKey(item)
        val choice = runCatching { trackMemory?.get(series) }.getOrNull() ?: return plan
        val (audio, subtitle) = TrackMemory.pick(plan.source.streams, choice)
        return plan.copy(audioIndex = audio ?: plan.audioIndex, subtitleIndex = subtitle ?: plan.subtitleIndex)
    }

    /** Plays a downloaded file from [plan] (local paths), reporting progress to [onProgress]. */
    fun loadLocal(
        item: MediaItem, plan: PlaybackPlan, startMs: Long,
        /** What the download kept for choosing its tracks by kind: its subtitles' readings and the show's original language. */
        trackFacts: dev.raven.core.playback.TrackFacts? = null, originalLanguage: String? = null,
        onProgress: suspend (positionMs: Long, durationMs: Long, ended: Boolean) -> Unit,
    ) {
        localProgress = onProgress
        _quality.value = null
        qualityItem = null
        _lowerQualityOffer.value = null
        _item.value = item
        // The show's remembered languages win over the download's defaults, as when streaming; the
        // audio-description preference applies when nothing was picked.
        scope.launch {
            val decider = trackDecider
            if (decider != null) {
                // Chosen as when streaming, from what the download kept.
                val setup = runCatching { decider.decide(item, plan.source, trackFacts, originalLanguage) }.getOrNull()
                if (setup != null) {
                    _trackSetup.value = setup
                    setup.decision?.let { log(it.describe(plan.source, setup.labels?.kinds.orEmpty())) }
                    play(plan.copy(audioIndex = setup.audioIndex ?: plan.audioIndex, subtitleIndex = setup.subtitleIndex), startMs, item.name)
                    return@launch
                }
            }
            val remembered = withRememberedLanguages(item, plan)
            val want = runCatching { describedAudio() }.getOrDefault(false)
            val picked = remembered.audioIndex != plan.audioIndex
            val audio = if (picked) remembered.audioIndex else dev.raven.core.playback.AudioDescription.apply(remembered.source, remembered.audioIndex, want)
            play(remembered.copy(audioIndex = audio), startMs, item.name)
        }
        // Skip markers still work offline if the server answers; thumbnails need it anyway.
        loadExtras(item.id, thumbnails = false)
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                noteWatchedAt()
                localProgress?.invoke(here(), exo.duration.coerceAtLeast(0), false)
            }
        }
    }

    private fun loadExtras(itemId: String, thumbnails: Boolean = true) {
        _creditScenes.value = null
        if (!quiet) {
            // The black bars inside the picture, for placing subtitles from the first frame: what's
            // known here now, then the server's measurement (the Companion's, when it has one).
            Letterboxes.playing(itemId, _item.value?.takeIf { it.id == itemId }?.seriesId)
            scope.launch {
                val bars = runCatching { server.serverBars(itemId) }.getOrNull() ?: return@launch
                Letterboxes.fromServer(itemId, bars)
            }
        }
        // The title's own dialogue level and voice body for Fuller dialogue, when the Companion
        // measured its mix; until then (and without one) they're learned while playing.
        nightMode.norms = null
        scope.launch {
            val mix = runCatching { server.mixReport(itemId) }.getOrNull() ?: return@launch
            nightMode.norms = mix.norms
            log("Mix: dialogue ${"%.1f".format(mix.dialogueLufs)} LUFS, ${"%.1f".format(mix.dialogueUnderDb)} dB under the title; Fuller dialogue aims for ${"%.1f".format(mix.voiceDb)} dBFS, body ${"%.1f".format(mix.bodyDb)} dB")
        }
        scope.launch {
            _segments.value = runCatching { server.mediaSegments(itemId) }.getOrDefault(emptyList())
            if (!quiet) runCatching { findCreditScenes(itemId, thumbnails) }.onFailure { log("Credit scenes: ${it.message}") }
        }
        if (thumbnails) scope.launch { _trickplay.value = runCatching { server.trickplay(itemId, _plan.value?.mediaSourceId) }.getOrNull() }
    }

    /**
     * Scenes in the credits: from the title's tags, the server's credit markers and the chapters
     * first; then, for films (or anything tagged as having one) with no marker, from the scrub
     * thumbnails of the last stretch.
     */
    private suspend fun findCreditScenes(itemId: String, thumbnails: Boolean) {
        val item = _item.value?.takeIf { it.id == itemId } ?: return
        val runtime = item.runtimeMs?.takeIf { it > 0 } ?: return
        if (item.mediaKind == dev.raven.core.model.MediaKind.AUDIO) return
        val first = dev.raven.core.playback.CreditScenes.info(runtime, item.tags, _segments.value, item.chapters)
        _creditScenes.value = first
        if (first.skips.isNotEmpty() || !thumbnails) return
        if (item.kind != dev.raven.core.model.ItemKind.MOVIE && !first.tagged) return
        // The server's reading (done once for every device, from the video itself) when it has one.
        val found = runCatching { server.serverCreditScenes(itemId) }.getOrNull()
        if (found != null) {
            if (_item.value?.id != itemId) return
            val read = dev.raven.core.playback.CreditScenes.info(runtime, item.tags, _segments.value, item.chapters, fromServer = found)
            log("Credit scenes from the server: ${read.skips} (${read.certainty})")
            _creditScenes.value = read
            return
        }
        val info = server.trickplay(itemId, _plan.value?.mediaSourceId) ?: return
        val features = withContext(Dispatchers.IO) { CreditFrames.read(server, itemId, info, runtime) } ?: return
        if (_item.value?.id != itemId) return
        val read = dev.raven.core.playback.CreditScenes.info(runtime, item.tags, _segments.value, item.chapters, frameIntervalMs = info.intervalMs, features = features)
        log("Credit scenes from thumbnails: ${read.skips} (${read.certainty})")
        _creditScenes.value = read
    }

    fun seekTo(positionMs: Long) = player.seekTo(positionMs.coerceAtLeast(0))

    /**
     * Shows subtitle stream [index] at the top as well as the usual one (null: off). Remembered
     * for the show (or film) while the app runs, so the next episode shows the same language.
     */
    fun setSecondSubtitle(index: Int?) {
        val p = _plan.value ?: return
        val key = _item.value?.let { dev.raven.core.playback.TrackSelection.memoryKey(it) }
        secondJob?.cancel()
        if (index == null) {
            _secondSubtitle.value = null
            key?.let { secondMemory.remove(it) }
            updateAss(p)
            return
        }
        val stream = p.source.streams.firstOrNull { it.index == index } ?: return
        key?.let { secondMemory[it] = stream.language to stream.title }
        loadSecondSubtitle(p, index)
    }

    private fun loadSecondSubtitle(p: PlaybackPlan, index: Int) {
        val label = p.source.trackName(index)
        secondJob = scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    // A download's own subtitle file (SRT or WebVTT), else the server's copy as SRT.
                    val local = p.externalSubtitles.firstOrNull { it.streamIndex == index }
                        ?.takeIf { it.url.startsWith("/") && (it.mimeType.contains("subrip", true) || it.mimeType.contains("vtt", true)) }
                    if (local != null) File(local.url).readText() else fetchText(server.subtitleFileUrl(p.itemId, p.source, index, "srt"))
                }
                val cues = dev.raven.core.playback.SecondSubtitles.parse(text)
                log("Second subtitle #$index: ${cues.size} lines")
                _secondSubtitle.value = SecondSubtitle(p.itemId, index, label, cues)
                // Drawn in the libass script with the main subtitles where they are drawn that way.
                _plan.value?.let(::updateAss)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                showNotice(dev.raven.core.playback.PlayerNotice.secondSubtitleFailed(it.message.orEmpty()))
            }
        }
    }

    /** The same second language as last time for this show, when this file has it. */
    private fun restoreSecondSubtitle(p: PlaybackPlan) {
        val item = _item.value ?: return
        val (language, title) = secondMemory[dev.raven.core.playback.TrackSelection.memoryKey(item)] ?: return
        val choices = dev.raven.core.playback.SecondSubtitles.choices(p.source, p.subtitleIndex).map { c -> p.source.streams.first { it.index == c.index } }
        val match = choices.firstOrNull { it.language == language && it.title == title } ?: choices.firstOrNull { it.language == language } ?: return
        loadSecondSubtitle(p, match.index)
    }

    private fun uriOf(url: String): Uri = if (url.startsWith("/")) Uri.fromFile(File(url)) else Uri.parse(url)

    private fun play(p: PlaybackPlan, startMs: Long, title: String, keepPaused: Boolean? = null) {
        _plan.value = p
        applyFrameRateHint()
        // The server had to convert it for this device: the household's admins hear about it
        // (Companion "problems", once per title per run; never for test or "Watch from here").
        if (p.method == PlayMethod.TRANSCODE && localProgress == null && clipEndMs == null) {
            scope.launch { runCatching { server.reportProblem(p.itemId, failed = false, reason = p.transcodeReasons.joinToString(", ").ifEmpty { null }) } }
        }
        if (_secondSubtitle.value?.itemId != p.itemId) {
            _secondSubtitle.value = null
            restoreSecondSubtitle(p)
        }
        updateAss(p)
        selectionApplied = false
        _videoDecoder.value = null
        _audioDecoder.value = null
        val subtitles = p.externalSubtitles.map { sub ->
            ExoMediaItem.SubtitleConfiguration.Builder(uriOf(sub.url))
                .setId("jf-${sub.streamIndex}")
                .setMimeType(sub.mimeType)
                .setLanguage(sub.language)
                .setLabel(sub.label)
                .build()
        }
        val media = ExoMediaItem.Builder()
            .setUri(uriOf(p.url))
            .apply { if (p.isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(subtitles)
            .setMediaMetadata(metadata(title))
            .build()
        applyThreeD()
        // Jellyfin's HLS playlists span the whole file, so every method seeks client-side.
        fileAt = System.currentTimeMillis()
        leapWatch.moved(startMs, android.os.SystemClock.elapsedRealtime())
        pieces.skipped()
        // Files played as they are: resumed on a full frame, and their skips timed.
        if (p.method == PlayMethod.DIRECT_PLAY && !p.isHls && _item.value?.kind != dev.raven.core.model.ItemKind.TV_CHANNEL) exo.setMediaSource(
            FullFrameStart(mediaSources.createMediaSource(media), resuming && startMs > 0 && !inGroup, skipTold) { from, asked -> log("Resumes from the full frame at ${from}ms, ${asked - from} ms before where it was left") }, startMs,
        ) else exo.setMediaItem(media, startMs)
        resuming = false
        exo.prepare()
        _error.value = null
        // In a group, the group says when to play once everyone is ready; a reload of what was
        // paused (e.g. a subtitle retime) stays paused.
        exo.playWhenReady = !inGroup && (keepPaused?.not() ?: true)
    }

    /** Title, and for music the artist, album and cover (shown by the player view and lock screen). */
    private fun metadata(title: String): MediaMetadata {
        val item = _item.value
        return MediaMetadata.Builder()
            .setTitle(title)
            .apply {
                if (item != null) {
                    (item.artists.firstOrNull() ?: item.albumArtist ?: item.seriesName)?.let(::setArtist)
                    item.album?.let(::setAlbumTitle)
                    item.albumArtist?.let(::setAlbumArtist)
                    runCatching { server.imageUrl(item, dev.raven.core.model.ImageKind.PRIMARY, 720) }.getOrNull()?.let { setArtworkUri(Uri.parse(it)) }
                }
            }
            .build()
    }

    /** Starts (or restarts) playback, cancelling a start still waiting on the server. */
    private fun restart(
        startMs: Long, forceTranscode: Boolean, audioIndex: Int? = null, subtitleIndex: Int? = null, useMemory: Boolean = false,
        sourceId: String? = null, before: (suspend () -> Unit)? = null, convert: Set<String>? = null,
    ) {
        startJob?.cancel()
        // Started again by Raven (a sound change, a decoder switch): its buffering isn't a stall.
        seekedAt = System.currentTimeMillis()
        stutterWatch.reset()
        _stutterOffer.value = null
        startJob = scope.launch {
            before?.invoke()
            start(startMs, forceTranscode, audioIndex, subtitleIndex, useMemory, sourceId, convert)
        }
    }

    /**
     * Formats the server converts for this item while the rest passes through untouched: a sound
     * (the picture goes as it is) or a picture (the sound goes as it is) whose decoder failed here,
     * or the fixer's "convert just the sound" / "convert this time"; kept across track changes.
     */
    @Volatile private var converted: Set<String> = emptySet()


    private fun updateRavenMimes(s: dev.raven.core.playback.PlaybackSettings? = measuredIn) {
        val ids = s?.ravenDecoder.orEmpty() + ravenTried
        ravenMimes = ids.mapNotNull { dev.raven.core.playback.DeviceCapabilities.VIDEO_CODECS[it] ?: dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS[it] }.toSet()
    }

    /** This play asks the server for the plainest conversion ([JellyfinDeviceProfile.PLAIN_CONVERSION]): its first one failed to decode here. */
    @Volatile private var plainConversion = false

    /**
     * The server's conversion failed in the device's picture decoder (a device that reports more than
     * it decodes, or a server that copied too much of the source): tried once with Raven's decoder
     * where it takes what came, else converted again as plain 8-bit H.264. This play only, nothing
     * learned. False: nothing left to try (the error shows).
     */
    private fun retryConversion(failed: PlaybackPlan, e: PlaybackException): Boolean {
        val mime = (e as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.rendererFormat?.sampleMimeType
        if (!MimeTypes.isVideo(mime)) return false
        val out = dev.raven.core.playback.DeviceCapabilities.VIDEO_CODECS.entries.firstOrNull { it.value == mime }?.key
        val at = here()
        val ravenFailed = out == null || out in ravenTried || out in (measuredIn?.ravenDecoder ?: emptySet())
        if (!ravenFailed && ravenTakes(out!!, failed, picture = true)) {
            ravenTried = ravenTried + out
            updateRavenMimes()
            showNotice(dev.raven.core.playback.PlayerNotice.ravenDecodesConversion(deviceNoun, dev.raven.core.playback.codecLabel(out), e.errorCodeName))
            log("The server's conversion ($out) failed in the device's decoder at ${at}ms: Raven's decoder takes it, this play only")
        } else if (!plainConversion) {
            plainConversion = true
            showNotice(dev.raven.core.playback.PlayerNotice.simplerConversion(deviceNoun, e.errorCodeName))
            log("The server's conversion (${out ?: mime}) failed to decode at ${at}ms: asking for plain 8-bit H.264, this play only")
        } else {
            return false
        }
        stopToRestart(failed, at)
        _plan.value = null
        restart(at, forceTranscode = true, audioIndex = failed.audioIndex, subtitleIndex = failed.subtitleIndex, convert = converted)
        return true
    }

    /**
     * The device's sound decoder started and gave [channels]: when it folded the file's surround down
     * (core `DecoderChannels`: fewer than the file has and the way out takes; some decoders, Fire
     * OS's on Android 11, give stereo whatever is asked), the play goes on from here with Raven's
     * decoder, which keeps every channel. This play only, nothing learned; Info says which decoder
     * and why. Where Raven's decoder can't take it, it stays folded down and Info says that.
     */
    private fun deviceDecoded(channels: Int, unusualMask: Int?) {
        if (unusualMask != null) {
            val usual = androidx.media3.common.util.Util.getAudioTrackChannelConfig(channels)
            log("Sound: the decoder reports $channels channels as layout 0x${unusualMask.toString(16)}, not Android's usual 0x${usual.toString(16)}; they're placed in the usual order (the playback test's walks check where they land)")
        }
        val p = _plan.value ?: return
        val format = audioInFormat ?: return
        val output = soundOutput.value
        val takes = output?.maxChannels ?: dev.raven.core.playback.Speakers.layout(output, speakerLayouts)?.upmixChannels
        if (!dev.raven.core.playback.DecoderChannels.foldedDown(format.channelCount, channels, takes)) return
        val part = dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS.entries.firstOrNull { it.value == format.sampleMimeType }?.key
        val tried = part == null || part in ravenTried || part in (measuredIn?.ravenDecoder ?: emptySet())
        if (tried || !ravenTakes(part!!, p, picture = false)) {
            foldedTo = Folded(format.sampleMimeType, channels, raven = false)
            _audioPath.value = _audioPath.value.copy(deviceFoldedTo = channels, ravenTookOver = false)
            log("Sound: the device's decoder gave $channels of the file's ${format.channelCount} channels; Raven's decoder can't take ${part ?: format.sampleMimeType}, so it stays folded down")
            return
        }
        val at = here()
        ravenTried = ravenTried + part
        foldedTo = Folded(format.sampleMimeType, channels, raven = true)
        updateRavenMimes()
        log("Sound: the device's decoder gave $channels of the file's ${format.channelCount} channels: Raven's decoder takes it ($part) from ${at}ms, this play only")
        stopToRestart(p, at)
        _plan.value = null
        restart(at, forceTranscode = false, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex, convert = converted)
    }

    /** Whether Raven's decoder is in this app and takes [part] of [p] (a picture within 1080p, progressive). */
    private fun ravenTakes(part: String, p: PlaybackPlan, picture: Boolean): Boolean {
        if (!dev.raven.core.playback.RavenDecoder.takes(part)) return false
        return if (picture) {
            val v = p.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
            val mime = dev.raven.core.playback.DeviceCapabilities.VIDEO_CODECS[part] ?: return false
            dev.raven.core.playback.RavenDecoder.takesPicture(part, v?.width, v?.height, v?.isInterlaced) &&
                runCatching { dev.raven.ffmpeg.FfmpegVideoDecoder.supports(mime) }.getOrDefault(false)
        } else {
            val mime = dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS[part] ?: return false
            runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() && androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)
        }
    }

    /** The sound's codec, when [w] is sound trouble (running dry, drifting) with the sound decoded here and not yet converted. */
    private fun soundTroubleCodec(w: dev.raven.core.playback.SyncWarning, p: dev.raven.core.model.PlaybackPlan): String? {
        if (w.trouble != dev.raven.core.playback.SyncTrouble.SOUND_GAPS && w.trouble != dev.raven.core.playback.SyncTrouble.DRIFT) return null
        if (passedThrough != null || p.method != PlayMethod.DIRECT_PLAY || localProgress != null) return null
        return p.source.streams.firstOrNull { it.index == p.audioIndex }?.codec?.lowercase()
            ?.takeIf { it in dev.raven.core.playback.DeviceCapabilities.AUDIO_CODECS }
    }

    /**
     * True while this item converts because Raven asked for it after direct play failed (not
     * because the server decided), so track changes keep converting and the fixer can offer a retry.
     */
    @Volatile private var forcedTranscode = false

    /** Why the current item doesn't play as it is here, and what would fix it. */
    suspend fun diagnosis(caps: dev.raven.core.playback.DeviceCapabilities): dev.raven.core.playback.PlaybackDiagnosis? {
        val p = _plan.value ?: return null
        val sync = _syncWarning.value?.let { w ->
            dev.raven.core.playback.PlaybackFinding(
                w.trouble.title, w.text,
                fixes = listOfNotNull(
                    // Drifting with sound passed through: decoding it here stops it for good.
                    passedThrough?.takeIf { w.trouble == dev.raven.core.playback.SyncTrouble.DRIFT }?.let { codec ->
                        dev.raven.core.playback.PlaybackFix.Change(
                            dev.raven.core.playback.SettingsChange.DecodeHere(codec),
                            words("doctor_decode_device", dev.raven.core.playback.codecLabel(codec)),
                            words("doctor_sent_receiver_pcm_from", dev.raven.core.playback.codecLabel(codec)),
                        )
                    },
                    dev.raven.core.playback.PlaybackFix.Resync(words("doctor_line_them_up_again"), words("doctor_reloads_from_moment")),
                    // Sound decoded here that kept running dry or drifting: the server converts only the
                    // sound (the picture plays as it is), never the picture for a sound problem.
                    soundTroubleCodec(w, p)?.let { codec ->
                        dev.raven.core.playback.PlaybackFix.ConvertPart(
                            codec, words("doctor_have_server_convert_just"),
                            words("doctor_from_moment_playback_becomes", dev.raven.core.playback.codecLabel(codec)),
                        )
                    },
                    dev.raven.core.playback.PlaybackFix.Convert(words("doctor_have_server_convert"), words("doctor_from_moment_playback_smoother"))
                        .takeIf { w.convertHelps && soundTroubleCodec(w, p) == null && p.method != PlayMethod.TRANSCODE && localProgress == null },
                ),
            )
        }
        if (localProgress != null) return sync?.let { dev.raven.core.playback.PlaybackDiagnosis(dev.raven.core.playback.PlaybackQuality.ORIGINAL, words("doctor_plays_from_device"), listOf(it), p) }
        val d = dev.raven.core.playback.PlaybackDoctor.diagnose(p, caps, settings.current(), forcedTranscode, quality = _quality.value, converted = converted, stutter = lostPictures to smoothMs)
        return if (sync == null) d else d.copy(findings = listOf(sync) + d.findings)
    }

    @Volatile private var displayHzBefore: Float? = null
    @Volatile private var askedAt = System.currentTimeMillis()

    /** When the server said how to play it, when the file was opened, and when the picture's decoder was ready: for the first picture's line in the log. */
    @Volatile private var answeredAt = 0L
    @Volatile private var fileAt = 0L
    @Volatile private var decoderAt = 0L
    @Volatile private var firstFrameAt: Long? = null
    @Volatile private var seekedAt = 0L
    @Volatile private var stallFrom: Long? = null
    @Volatile private var stalls = 0
    @Volatile private var stalledMs = 0L
    @Volatile private var serverReport: dev.raven.core.playback.ServerConversion? = null
    private var serverReportJob: kotlinx.coroutines.Job? = null
    @Volatile private var serverReportLogged: String? = null
    @Volatile private var serverBehindLogged = false

    /** Whether the first picture has been shown for this title. */
    val hasShownPicture: Boolean get() = firstFrameAt != null

    private val _firstFrameShown = MutableStateFlow(false)

    /** [hasShownPicture], to follow: the TV's refresh-rate check waits for it. */
    val firstFrameShown: StateFlow<Boolean> = _firstFrameShown

    /** How smoothly it's gone so far ([extra] adds what a test play measured, e.g. its seek). */
    fun smoothness(): dev.raven.core.playback.Smoothness {
        val p = _plan.value
        val streamBps = serverReport?.bitrate?.toLong()?.takeIf { it > 0 }
            ?: p?.let { dev.raven.core.playback.VideoPath.convertingTo(it.url)?.let { _ -> Regex("[?&]VideoBitrate=(\\d+)", RegexOption.IGNORE_CASE).find(it.url)?.groupValues?.get(1)?.toLongOrNull() } }
            ?: p?.source?.bitrate?.toLong()?.takeIf { it > 0 }
        return dev.raven.core.playback.Smoothness(
            startMs = firstFrameAt?.let { it - askedAt },
            stalls = stalls,
            stalledMs = stalledMs,
            droppedFrames = lostPictures,
            syncTrouble = _syncWarning.value?.let { it.line },
            networkBps = networkBps?.takeIf { p?.url?.startsWith("/") != true },
            streamBps = streamBps?.takeIf { p?.url?.startsWith("/") != true },
        )
    }

    /** While the server converts or repackages: what it reports doing, every few seconds (Info, the log and the trail). */
    private fun followServerReport(p: PlaybackPlan) {
        serverReportJob?.cancel()
        serverReportLogged = null
        serverBehindLogged = false
        if (p.method == PlayMethod.DIRECT_PLAY || p.url.startsWith("/") && !p.url.contains("://")) return
        serverReportJob = scope.launch {
            delay(3_000)
            val readings = ArrayDeque<dev.raven.core.playback.ServerConversion>()
            var offeredBehind = false
            while (isActive) {
                runCatching { server.serverConversion(p.playSessionId) }.getOrNull()?.let { r ->
                    serverReport = r
                    readings.addLast(r)
                    if (readings.size > dev.raven.core.playback.ServerBehind.NEEDED) readings.removeFirst()
                    // Converting slower than the film plays (and not far ahead): offer a smaller conversion, once per play; never by itself.
                    val film = p.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.frameRate
                    val behind = dev.raven.core.playback.ServerBehind.behind(readings.toList(), film, exo.duration.takeIf { it > 0 }, here())
                    if (behind != null && !offeredBehind && _lowerQualityOffer.value == null && _plan.value?.playSessionId == p.playSessionId) {
                        nextLowerQuality(p)?.let { to ->
                            offeredBehind = true
                            log(behind.headline) { "Server can't keep up: $it; offering $to bps" }
                            _lowerQualityWhy.value = behind
                            _lowerQualityOffer.value = to
                            scope.launch {
                                delay(OFFER_SHOWN_MS)
                                if (_lowerQualityOffer.value == to && _lowerQualityWhy.value === behind) {
                                    _lowerQualityOffer.value = null
                                    _lowerQualityWhy.value = null
                                }
                            }
                        }
                    }
                    // In the log when it first arrives and whenever what it does changes (not every speed reading).
                    val said = r.copy(fps = null).describe(null)
                    val doing = said.code()
                    if (doing != serverReportLogged) {
                        serverReportLogged = doing
                        log(said) { "Server doing: $it" + (r.fps?.takeIf { f -> f > 0 }?.let { f -> " · ${f.toInt()} fps" } ?: "") }
                    }
                    if (r.keepsUp(p.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.frameRate) == false && !serverBehindLogged) {
                        serverBehindLogged = true
                        log("Server falling behind: converting at ${r.fps?.toInt()} fps")
                    }
                }
                delay(5_000)
            }
        }
    }
    @Volatile private var frameRateChoice: dev.raven.core.playback.FrameRateMatch? = null

    /** Frames dropped since this title started. */
    val droppedFrameCount: Int get() = lostPictures

    /**
     * Every decision from the file to what left this device, as far as it's gone: the file, what
     * Raven asked for, what the server did, what arrived, the decoder, Raven's processing and
     * what went out, each marked where it differs from the prediction (the Info's Path, test plays).
     */
    /** The last prediction [trail] worked out, with what it was worked out from. */
    @Volatile private var trailPrediction: Pair<Triple<PlaybackPlan, dev.raven.core.playback.PlaybackSettings, dev.raven.core.playback.DeviceCapabilities>, dev.raven.core.playback.PlaybackPrediction?>? = null

    suspend fun trail(
        caps: dev.raven.core.playback.DeviceCapabilities,
        extra: (dev.raven.core.playback.Smoothness) -> dev.raven.core.playback.Smoothness = { it },
    ): dev.raven.core.playback.PlaybackTrail? {
        val p = _plan.value ?: return null
        val s = settings.current()
        // Working out the server's decision is heavy (a whole device profile, then Jellyfin's rules):
        // off the main thread, and once per plan and settings rather than on every Info refresh
        // (on a Fire TV Stick it took ~200 ms a time, and every frame drawn meanwhile was late).
        val key = Triple(p, s, caps)
        val prediction = trailPrediction?.takeIf { it.first == key }?.second ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                dev.raven.core.jellyfin.ProfileCheck.predict(caps, s, p.source, p.audioIndex, p.subtitleIndex.takeIf { it >= 0 }, p.itemId, picturesFromCompanion = p.pictureSubtitles.any { it.streamIndex == p.subtitleIndex })
            }.getOrNull()
        }.also { trailPrediction = key to it }
        val name = _item.value?.let { i ->
            if (i.kind == dev.raven.core.model.ItemKind.EPISODE) listOfNotNull(i.seriesName, "S${i.seasonNumber ?: "?"} E${i.indexNumber ?: "?"}").joinToString(" · ")
            else i.name + (i.productionYear?.let { " ($it)" } ?: "")
        } ?: p.itemId
        return dev.raven.core.playback.PlaybackTrail.build(
            dev.raven.core.playback.TrailInput(
                title = name,
                source = p.source,
                plan = p,
                caps = caps,
                settings = s,
                prediction = prediction,
                video = videoSnapshot().copy(
                    tvShowedHdr = s.deviceCheck?.seen?.let(dev.raven.core.playback.TvCheck::showedHdr) == true,
                    fireTv = android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true),
                ),
                audio = _audioPath.value,
                arrivedVideoCodec = videoFormat?.sampleMimeType,
                arrivedAudioCodec = audioInFormat?.sampleMimeType,
                videoDecoder = _videoDecoder.value,
                audioDecoder = _audioDecoder.value,
                displayHzBefore = displayHzBefore,
                frameRateMatch = frameRateChoice,
                serverReport = serverReport,
                smoothness = extra(smoothness()),
            ),
        )
    }

    /** Applies a fix from [diagnosis] and asks the server again from the same spot. */
    fun applyFix(fix: dev.raven.core.playback.PlaybackFix) {
        val p = _plan.value ?: return
        val at = here()
        log(fix.label) { "Fix: $it" }
        when (fix) {
            is dev.raven.core.playback.PlaybackFix.UseAudio -> { forcedTranscode = false; selectTrack(StreamKind.AUDIO, fix.index) }
            is dev.raven.core.playback.PlaybackFix.UseSubtitle -> { forcedTranscode = false; selectTrack(StreamKind.SUBTITLE, fix.index) }
            is dev.raven.core.playback.PlaybackFix.UseVersion -> {
                _item.value?.let { VersionChoices.set(it.id, fix.versionId) }
                restart(at, forceTranscode = false, sourceId = fix.versionId)
            }
            is dev.raven.core.playback.PlaybackFix.Retry ->
                restart(at, forceTranscode = false, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
            // Sound and picture out of step: the same way again (or converted), and watch afresh.
            is dev.raven.core.playback.PlaybackFix.Resync -> {
                syncWatch.reset(System.currentTimeMillis()); _syncWarning.value = null
                restart(at, forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
            }
            is dev.raven.core.playback.PlaybackFix.Convert -> {
                syncWatch.reset(System.currentTimeMillis()); _syncWarning.value = null
                restart(at, forceTranscode = true, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
            }
            is dev.raven.core.playback.PlaybackFix.PlayOriginal -> {
                forcedTranscode = false
                restart(at, forceTranscode = false, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex, convert = emptySet())
            }
            is dev.raven.core.playback.PlaybackFix.ConvertPart -> {
                syncWatch.reset(System.currentTimeMillis()); _syncWarning.value = null
                restart(at, forceTranscode = false, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex, convert = converted + fix.codec)
            }
            is dev.raven.core.playback.PlaybackFix.Change ->
                restart(at, forceTranscode = false, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex, before = { settings.updateBy(dev.raven.core.playback.SetBySource.FIXER, fix.change::apply) })
        }
    }

    /**
     * A stall while playing: the second within a minute for want of data (`PauseWatch`: not the sound starting again) offers "Lower the quality", or lowers it at
     * once with the user's "Lower the quality automatically". Not for files on the device.
     */
    private fun onStall(now: Long) {
        val p = _plan.value ?: return
        if (localProgress != null || p.url.startsWith("/")) return
        val ahead = exo.totalBufferedDuration
        when (pauseWatch.paused(now, ahead)) {
            dev.raven.core.playback.PauseWatch.Pause.SOUND_RESTARTED -> return log("Paused as the sound output restarted, not for the connection ($ahead ms loaded ahead)")
            dev.raven.core.playback.PauseWatch.Pause.ENOUGH_LOADED -> return log("Paused with $ahead ms loaded ahead: not for the connection")
            dev.raven.core.playback.PauseWatch.Pause.RAN_OUT -> return
            dev.raven.core.playback.PauseWatch.Pause.KEEPS_RUNNING_OUT -> Unit
        }
        val next = nextLowerQuality(p) ?: run { log("Kept buffering; the quality is as low as it goes"); return }
        scope.launch {
            if (runCatching { settings.current().autoLowerQuality }.getOrDefault(false)) {
                lowerQuality(next)
                showNotice(dev.raven.core.playback.PlayerNotice.loweredQuality(next))
            } else {
                log("Kept buffering: offering to lower the quality to $next bps")
                _lowerQualityWhy.value = null
                _lowerQualityOffer.value = next
                // Not answered in a while: put aside (it comes back if the buffering does).
                delay(OFFER_SHOWN_MS)
                if (_lowerQualityOffer.value == next) _lowerQualityOffer.value = null
            }
        }
    }

    /**
     * Before any stall: whether this device's network keeps up with the file played as it is (its
     * peaks as the Companion measured them, else its average, against the link's speed and what the
     * player holds ahead; `NetworkFit`). When it won't, "Lower the quality" is offered at once with
     * why; never lowered by itself. Once per title; not for conversions or files on the device.
     */
    private suspend fun checkNetwork(p: PlaybackPlan) {
        if (p.method == PlayMethod.TRANSCODE || localProgress != null || p.url.startsWith("/") || p.url.startsWith("file:")) return
        val average = p.source.bitrate?.toLong()
        val peaks = runCatching { server.bitratePeaks(p.mediaSourceId?.takeIf { it.isNotBlank() } ?: p.itemId) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        val top = dev.raven.core.playback.NetworkFit.top(peaks, average) ?: return
        val link = NetworkLink.current(appContext)
        var usable = link?.usableBps
        _quality.value?.measuredBps?.let { m -> usable = minOf(usable ?: m, m) }
        // A wired port whose speed can't be read: a short speed test to the server, for files fast enough to matter (kept per network).
        if (usable == null && top >= MEASURE_FROM_BPS && _quality.value?.place != dev.raven.core.playback.NetworkPlace.MOBILE_DATA) {
            val key = NetworkLink.key(appContext)
            usable = key?.let { NetworkLink.measured[it] } ?: runCatching { server.measureBitrate() }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                ?.also { bps -> key?.let { NetworkLink.measured[it] = bps } }
        }
        val fileWords = peaks?.let { pk -> "peaks " + pk.peaks.joinToString(", ") { "${it.seconds} s ${it.bps / 1_000_000} Mbps" } + ", average ${pk.averageBps / 1_000_000} Mbps" }
            ?: average?.let { "average ${it / 1_000_000} Mbps (no peaks measured)" }
        log("Network: ${link?.describe() ?: usable?.let { "measured ${it / 1_000_000} Mbps" } ?: "speed unknown"}; file $fileWords; read-ahead ${readAheadBytes / dev.raven.core.playback.ReadAhead.MB} MB")
        val short = dev.raven.core.playback.NetworkFit.shortfall(peaks, average, usable, readAheadBytes) ?: return
        log(short.describe())
        if (_plan.value?.playSessionId != p.playSessionId || _lowerQualityOffer.value != null) return
        val to = dev.raven.core.playback.NetworkFit.lowerTo(short.usableBps, peaks?.averageBps ?: average)
        _lowerQualityWhy.value = short
        _lowerQualityOffer.value = to
        // Not answered in a while: put aside (stalls bring the usual offer).
        delay(OFFER_SHOWN_MS)
        if (_lowerQualityOffer.value == to) {
            _lowerQualityOffer.value = null
            _lowerQualityWhy.value = null
        }
    }

    /** Half of what's playing now (the limit, else the stream's own rate), or null when it's as low as it goes. */
    private fun nextLowerQuality(p: PlaybackPlan): Int? {
        val limit = _quality.value?.limitBps ?: dev.raven.core.playback.PlaybackSettings.NO_LIMIT
        val streamBps = smoothness().streamBps?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
        return dev.raven.core.playback.TravelQuality.stepDown(limit, streamBps ?: p.source.bitrate)
    }

    /**
     * Plays on from here at a lower quality ([bps], else the offer's), for this title: the server
     * converts it down; the next title starts at the usual quality again.
     */
    fun lowerQuality(bps: Int? = null) {
        val p = _plan.value ?: return
        val to = bps ?: _lowerQualityOffer.value ?: nextLowerQuality(p) ?: return
        _lowerQualityOffer.value = null
        pauseWatch.reset()
        val before = _quality.value ?: dev.raven.core.playback.QualityDecision(dev.raven.core.playback.NetworkPlace.HOME, dev.raven.core.playback.PlaybackSettings.NO_LIMIT)
        _quality.value = before.copy(limitBps = to, lowered = true)
        val why = _lowerQualityWhy.value?.headline
        logSaid { "Lowered the quality to $to bps: " + (why?.string() ?: "it kept buffering") }
        _lowerQualityWhy.value = null
        restart(here(), forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex)
    }

    /** Another quality was chosen in the player (`AppContainer.playerQuality`): plays on from here with it. */
    fun qualityChosen() {
        val p = _plan.value ?: return
        _lowerQualityOffer.value = null
        _lowerQualityWhy.value = null
        pauseWatch.reset()
        restart(here(), forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = p.subtitleIndex, before = {
            _quality.value = askQuality()
            _quality.value?.let { q -> log(q.describe()) { "Quality chosen in the player: $it" } }
        })
    }

    private fun pictureRate(): Float? =
        videoFormat?.frameRate?.takeIf { it > 0 } ?: _plan.value?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }?.frameRate

    private fun decodedByRaven() = _videoDecoder.value?.startsWith(dev.raven.core.playback.DeviceCapabilities.SOFTWARE_VIDEO_DECODER) == true

    /**
     * Whether Raven's decoder kept up over the last [ms], if they were played steadily: a decoder too
     * slow for Media3 to drop anything ([dev.raven.ffmpeg.PictureCounts]) is still seen struggling.
     */
    private fun lookAtPace(steady: Boolean, ms: Long) {
        if (!decodedByRaven()) return
        val shown = pictures.shown.get()
        val late = pictures.late.get()
        val missed = if (steady) dev.raven.core.playback.PicturePace.missed(pictureRate(), ms, shown - shownSeen, late - lateSeen) else 0
        shownSeen = shown
        lateSeen = late
        if (missed == 0) return
        missedPictures += missed
        stutterWatch.dropped(missed)
        checkStutter()
    }

    /** Every drop so far: Media3 announces them only in fifties, its counters have the rest. */
    private fun droppedNow(): Int = maxOf(droppedFrames, droppedBefore + (exo.videoDecoderCounters?.let { it.ensureUpdated(); it.droppedBufferCount } ?: 0))

    private fun paceNow(): dev.raven.core.playback.PicturePace? {
        val decoded = pictures.decoded.get().takeIf { it > 0 && decodedByRaven() } ?: return null
        val shown = pictures.shown.get()
        return dev.raven.core.playback.PicturePace(
            shown = shown, late = pictures.late.get(), worstLateMs = pictures.worstLateUs.get() / 1000,
            decodeMs = pictures.decodeNs.get() / 1e6 / decoded, worstDecodeMs = pictures.worstDecodeNs.get() / 1_000_000,
            drawMs = pictures.drawNs.get() / 1e6 / shown.coerceAtLeast(1), worstDrawMs = pictures.worstDrawNs.get() / 1_000_000,
            decoded = decoded, interlaced = pictures.interlaced.get(), reordered = pictures.reordered,
            screen = pictures.onScreen.get().takeIf { it > 0 }?.let { seen ->
                dev.raven.core.playback.PicturePace.OnScreen(
                    seen = seen + pictures.neverOnScreen.get(), never = pictures.neverOnScreen.get(), uneven = pictures.uneven.get(),
                    behindMs = pictures.behindNs.get() / 1e6 / seen, worstBehindMs = pictures.worstBehindNs.get() / 1_000_000,
                    waitedMs = pictures.waitedNs.get() / 1e6 / seen,
                )
            },
        )
    }

    /**
     * Offers the stutter fixes once the picture is plainly struggling ([stutterOffer]): once per title,
     * not over another offer, not in a test play or a group's play (the group's pace is the group's).
     */
    private fun checkStutter() {
        if (stutterOffered || quiet || group != null || localProgress != null || _lowerQualityOffer.value != null) return
        val fps = pictureRate()
        if (!stutterWatch.struggling(fps)) return
        stutterOffered = true
        val p = _plan.value ?: return
        val codec = p.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }?.codec
        val way = pictureWay()
        scope.launch {
            val current = runCatching { settings.current() }.getOrNull() ?: return@launch
            val offer = dev.raven.core.playback.StutterOffer.of(way, codec, current, capabilities().ravenDecodes) ?: return@launch
            log("Stuttering: ${stutterWatch.dropped} frames dropped or late in ${stutterWatch.playedMs / 1000} s of steady play (${way ?: "?"}); offering to convert")
            _stutterOffer.value = offer
            // Not answered in a while: put aside.
            delay(OFFER_SHOWN_MS)
            if (_stutterOffer.value === offer) _stutterOffer.value = null
        }
    }

    /** One of [stutterOffer]'s fixes, chosen: applied from here (a lasting one saved for this device). */
    fun takeStutterFix(fix: dev.raven.core.playback.PlaybackFix) {
        _stutterOffer.value = null
        applyFix(fix)
    }

    /** The stutter offer put aside: not offered again for this title. */
    fun dismissStutter() { _stutterOffer.value = null }

    /** "Lower the quality" put aside: offered again if it keeps buffering. */
    fun dismissLowerQuality() {
        _lowerQualityOffer.value = null
        _lowerQualityWhy.value = null
    }

    /** A new item: subtitle timing and its cached files belong to the old one. */
    private fun forgetItemState() {
        closePlay()
        videoFormat = null
        droppedFrames = 0
        droppedBefore = 0
        missedPictures = 0
        pictures.reset()
        shownSeen = 0
        lateSeen = 0
        stutterWatch.reset()
        stutterOffered = false
        _stutterOffer.value = null
        toneMappedHere = null
        leapWatch.reset()
        pieces.reset()
        syncWatch.reset(System.currentTimeMillis())
        _syncWarning.value = null
        firstFrameAt = null
        _firstFrameShown.value = false
        stalls = 0
        stalledMs = 0
        stallFrom = null
        serverReport = null
        askedAt = System.currentTimeMillis()
        _audioPath.value = dev.raven.core.playback.AudioPath()
        secondJob?.cancel()
        _secondSubtitle.value = null
        retimeJob?.cancel()
        assJob?.cancel()
        _assTrack.value = null
        _pictureTrack.value = null
        subtitleOriginals.clear()
        subtitleOffsets.clear()
        _subtitleOffsetMs.value = 0
        _error.value = null
    }

    /** The quality for where the device is now ([qualityFor]); null when it can't be told. */
    private suspend fun askQuality(): dev.raven.core.playback.QualityDecision? =
        runCatching { qualityFor() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    private suspend fun start(
        startMs: Long, forceTranscode: Boolean, audioIndex: Int? = null, subtitleIndex: Int? = null, useMemory: Boolean = false,
        sourceId: String? = null, convert: Set<String>? = null,
        /** The title's file and the quality, when [load] has asked for them already. */
        file: dev.raven.core.model.MediaSource? = null, quality: kotlinx.coroutines.Deferred<dev.raven.core.playback.QualityDecision?>? = null,
    ) {
        val current = _item.value ?: return
        // Nothing learned from earlier failures any more (a failure converts that play only, and the
        // user chooses whether a format is always converted): what older versions kept is let go.
        runCatching { settings.clearFailures() }
        // The same item (a track change, a fix) keeps what was converted; another item starts afresh.
        val kept = if (_plan.value?.itemId == current.id) converted else emptySet()
        // Another item: what was tried with Raven's decoder starts afresh.
        if (ravenItem != current.id) {
            ravenItem = current.id
            ravenTried = emptySet()
            foldedTo = null
            plainConversion = false
            updateRavenMimes()
        }
        val sound = convert ?: kept
        converted = sound
        forcedTranscode = forceTranscode
        // What the user picked for this show (matched to this episode's streams) or this title.
        var audio = audioIndex
        var subtitle = subtitleIndex
        val decider = trackDecider
        if (useMemory && audio == null && subtitle == null && decider != null) {
            // The order of choice: the show's way of watching or picks, the starting way, the file's
            // trusted tags, the server's picks (logged with the step that chose each).
            (file ?: runCatching { server.mediaSource(current.id) }.getOrNull())?.let { src ->
                runCatching { decider.decide(current, src) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()?.let { setup ->
                    audio = setup.audioIndex
                    subtitle = setup.subtitleIndex
                    _trackSetup.value = setup
                    setup.decision?.let { log(it.describe(src, setup.labels?.kinds.orEmpty())) }
                }
            }
        } else if (useMemory && audio == null && subtitle == null) {
            val choice = runCatching { trackMemory?.get(dev.raven.core.playback.TrackSelection.memoryKey(current)) }.getOrNull()
            val wantDescribed = runCatching { describedAudio() }.getOrDefault(false)
            // The file's tracks are only needed for a remembered pick or the audio-description choice
            // (which also steers away from a described track the server would start with).
            (file ?: runCatching { server.mediaSource(current.id) }.getOrNull())?.let { src ->
                if (choice != null) {
                    val (a, sub) = TrackMemory.pick(src.streams, choice)
                    audio = a
                    subtitle = sub
                }
                if (audio == null) {
                    val serverPick = src.defaultAudioIndex.takeIf { src.defaultsKnown }
                    dev.raven.core.playback.AudioDescription.apply(src, serverPick, wantDescribed)
                        ?.takeIf { it != serverPick }?.let { audio = it; log("Audio description ${if (wantDescribed) "on" else "off"}: audio #$it") }
                }
            }
        }
        // Where the device is and the quality for it, once per title (Auto's speed test is kept a while).
        if (qualityItem != current.id) {
            qualityItem = current.id
            _lowerQualityOffer.value = null
            // Repackaging was for that title.
            repackaged = false
            _skipOffer.value = false
            pauseWatch.reset()
            _quality.value = if (quality != null) quality.await() else askQuality()
            _quality.value?.let { q -> log(q.describe()) { "Quality: $it" } }
        }
        // At home (not lowered) the settings' own limit, so a change made while playing counts.
        val maxBitrate = _quality.value?.askBps
        val audioIndex = audio
        val subtitleIndex = subtitle
        log("Ask the server how to play ${current.id} from ${startMs}ms (forceTranscode=$forceTranscode, audio=$audioIndex, subtitle=$subtitleIndex" + (if (sound.isNotEmpty()) ", converted: ${sound.joinToString()}" else "") + (if (plainConversion) ", plain 8-bit H.264 conversion" else "") + ")")
        // The same version on a track change; otherwise the one chosen on the details page, if any.
        val versionId = sourceId ?: _plan.value?.takeIf { it.itemId == current.id }?.mediaSourceId ?: VersionChoices[current.id]
        runCatching {
            // Answered already, when it was asked as Play was pressed and nothing about it is different.
            val ahead = if (useMemory && !forceTranscode && sound.isEmpty() && !plainConversion && !repackaged)
                playAhead?.how(PlayAhead.HowAsked(current.id, startMs, audioIndex, subtitleIndex, maxBitrate, versionId, current.mediaKind == MediaKind.AUDIO, _quality.value?.askHeight)) else null
            ahead?.also { log("Answered ahead, while the checks ran") } ?: server.resolvePlayback(
                itemId = current.id,
                isAudio = current.mediaKind == MediaKind.AUDIO,
                startMs = startMs,
                forceTranscode = forceTranscode,
                audioIndex = audioIndex,
                subtitleIndex = subtitleIndex,
                convert = if (plainConversion) sound + dev.raven.core.jellyfin.JellyfinDeviceProfile.PLAIN_CONVERSION else sound,
                maxBitrate = maxBitrate,
                maxHeight = _quality.value?.askHeight,
                repackage = repackaged,
                mediaSourceId = versionId,
            )
        }.onSuccess { p ->
            answeredAt = System.currentTimeMillis()
            // The plan this replaces (a track change): stopped now that the new one exists, so the
            // server doesn't end the old stream while it's still playing.
            _plan.value?.takeIf { !quiet && (it.playSessionId != p.playSessionId || it.itemId != p.itemId) }?.let { old ->
                // Another item (not a track change): past the credits it was watched.
                server.reportStopped(old, if (old.itemId != p.itemId) stopAt(old.itemId, here()) else here(), goesOn = old.itemId == p.itemId)
            }
            logSaid { "Server: ${dev.raven.core.playback.Decoders.serverWords(p).string()} (${p.method})" + (if (p.transcodeReasons.isNotEmpty()) " because ${p.transcodeReasons.joinToString(", ")}" else "") + "; ${dev.raven.core.playback.PlaybackReport.streamSummary(p) { it.string() }}" }
            // The TV's refresh-rate switch, before the player sets anything up: the HDMI link drops
            // while the TV changes mode, and sound prepared then is decoded (the output takes only
            // PCM for that moment). The gate keeps its own time limits.
            // The display before any switch, for the trail's refresh-rate step.
            if (_plan.value?.itemId != p.itemId) displayHzBefore = DisplayInfo.read(appContext)?.hz
            beforePlay?.let { gate -> runCatching { gate(p) }.onFailure { e -> if (e is kotlinx.coroutines.CancellationException) throw e; log("Before play: ${e.message}") } }
            play(p, startMs, current.name)
            followServerReport(p)
            if (networkChecked != p.itemId) {
                networkChecked = p.itemId
                scope.launch { checkNetwork(p) }
            }
            if (!quiet) {
                restarting = null
                server.reportStart(p, startMs)
                startProgressReports(p)
            }
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            log("Couldn't start: ${it.message ?: it::class.simpleName}")
            _error.value = it.shown(dev.raven.core.words.words("player_start_failed"))
        }
    }

    /** The playback stopped to be started again another way, and where, until that has started. */
    private var restarting: Pair<PlaybackPlan, Long>? = null

    /** [p]'s stream stops at [at], for the same title to go on in another. */
    private fun stopToRestart(p: PlaybackPlan, at: Long) {
        restarting = p to at
        server.reportStopped(p, at, goesOn = true)
    }

    /** Periodic progress so the server's "Continue Watching" stays accurate. */
    private fun startProgressReports(p: PlaybackPlan) {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                // Track changes made on the device keep the session (and update the plan).
                val now = _plan.value ?: break
                if (now.playSessionId != p.playSessionId || now.itemId != p.itemId) break
                noteWatchedAt()
                server.reportProgress(now, here(), isPaused = !exo.isPlaying)
            }
        }
    }

    /** Picks a new audio or subtitle stream: in the exo when it has the track, else via the server. */
    override fun selectTrack(kind: StreamKind, index: Int) {
        val p = _plan.value ?: return
        val stream = p.source.streams.firstOrNull { it.index == index }
        val clientSide = when {
            kind == StreamKind.SUBTITLE && index == -1 -> true
            kind == StreamKind.SUBTITLE && stream?.delivery == SubtitleDelivery.EXTERNAL -> true
            // Direct play has every embedded track; HLS only carries what the server chose.
            p.method == PlayMethod.DIRECT_PLAY -> stream?.delivery != SubtitleDelivery.ENCODE
            else -> false
        }
        val updated = if (kind == StreamKind.AUDIO) p.copy(audioIndex = index) else p.copy(subtitleIndex = index)
        rememberLanguages(kind, index)
        // Each subtitle keeps its own timing.
        if (kind == StreamKind.SUBTITLE) _subtitleOffsetMs.value = subtitleOffsets[index] ?: 0
        // A downloaded file has only what's in it.
        if (clientSide || localProgress != null) {
            _plan.value = updated
            applySelection(updated)
            updateAss(updated)
            // Tell the server straight away (same session): the dashboard shows it, and with
            // Remember selections on, the server keeps it for this title.
            if (!quiet && localProgress == null) scope.launch { server.reportProgress(updated, here(), isPaused = !exo.isPlaying) }
        } else {
            // The current stream plays on until the new one is ready (start() then stops it on the server).
            val at = here()
            // Converting stays on only when Raven forced it; otherwise the server decides afresh
            // (a new track, like text subtitles instead of burned-in ones, may play as it is).
            restart(at, forceTranscode = forcedTranscode, audioIndex = updated.audioIndex, subtitleIndex = updated.subtitleIndex)
        }
    }

    /** Remembers, for the show (or this title), only the kind of track the user just picked. */
    private fun rememberLanguages(kind: StreamKind, index: Int) {
        val decider = trackDecider
        val item = _item.value
        val plan = _plan.value
        if (decider != null && item != null && plan != null) {
            // The person's pick: remembered for the show, and the show's way of watching follows it.
            // The tracks playing until now, not those it started with: Off depends on what was turned off.
            val setup = _trackSetup.value?.takeIf { it.source.id == plan.source.id }?.copy(audioIndex = plan.audioIndex, subtitleIndex = plan.subtitleIndex)
                ?: dev.raven.core.playback.TrackSetup(plan.source, plan.audioIndex, plan.subtitleIndex)
            val audio = if (kind == StreamKind.AUDIO) index else plan.audioIndex
            val subtitle = if (kind == StreamKind.SUBTITLE) index else (plan.subtitleIndex)
            appScope.launch { runCatching { decider.picked(item, setup, kind, index, audio, subtitle) } }
            return
        }
        val series = _item.value?.let(dev.raven.core.playback.TrackSelection::memoryKey) ?: return
        val memory = trackMemory ?: return
        val streams = _plan.value?.source?.streams ?: return
        appScope.launch { memory.set(series, TrackMemory.remember(kind, streams, index, memory.get(series))) }
    }

    // ---- Speed, night mode, subtitle timing ----

    fun setSpeed(speed: Float) {
        if (inGroup) {
            showNotice(dev.raven.core.playback.PlayerNotice.speedTogether())
            return
        }
        _speed.value = speed
        exo.setPlaybackSpeed(speed)
    }

    /**
     * Moves the sound by [ms] against the picture (see [dev.raven.core.playback.AudioSync]).
     * Applied at once by re-seeking where it is (the player won't step its clock back otherwise).
     */
    fun setAudioDelay(ms: Int, resync: Boolean = true) {
        val clamped = dev.raven.core.playback.AudioSync.clamp(ms)
        _audioDelayMs.value = clamped
        audioDelayUs = clamped * 1000L
        if (resync && exo.playbackState != Player.STATE_IDLE) exo.seekTo(here())
    }

    private fun encodingName(encoding: Int): String = when (encoding) {
        C.ENCODING_PCM_16BIT -> "PCM 16-bit"
        C.ENCODING_PCM_24BIT -> "PCM 24-bit"
        C.ENCODING_PCM_32BIT -> "PCM 32-bit"
        C.ENCODING_PCM_FLOAT -> "PCM float"
        C.ENCODING_PCM_8BIT -> "PCM 8-bit"
        C.ENCODING_AC3 -> "Dolby Digital"
        C.ENCODING_E_AC3 -> "Dolby Digital Plus"
        C.ENCODING_E_AC3_JOC -> "Dolby Digital Plus (Atmos)"
        C.ENCODING_AC4 -> "Dolby AC-4"
        C.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD"
        C.ENCODING_DTS -> "DTS"
        C.ENCODING_DTS_HD -> "DTS-HD"
        C.ENCODING_DTS_UHD_P2 -> "DTS:X"
        else -> "Encoding $encoding"
    }

    /** Sets night mode, dialogue boost and Fuller dialogue for [mode], deciding the sound path once. */
    fun setSoundMode(mode: dev.raven.core.playback.SoundMode) {
        val wasActive = nightMode.active
        _soundMode.value = mode
        _nightModeOn.value = mode == dev.raven.core.playback.SoundMode.NIGHT
        _dialogueBoostOn.value = mode == dev.raven.core.playback.SoundMode.CLEARER_DIALOGUE || mode == dev.raven.core.playback.SoundMode.NIGHT
        nightMode.enabled = _nightModeOn.value
        nightMode.dialogueBoost = _dialogueBoostOn.value
        nightMode.fullerDialogue = mode == dev.raven.core.playback.SoundMode.FULLER_DIALOGUE
        val logged = redecideAudio(wasActive, "Sound ${mode.name}", mode != dev.raven.core.playback.SoundMode.NORMAL)
        // Every change is written down, also between modes that decode alike (Fuller, Clearer, Night), so a report shows what was on when.
        if (!logged) log("Sound ${mode.name}: ${processingLine()}")
        updateProcessing()
    }

    /** What the sound processing does now, for the log. */
    private fun processingLine(saySource: Boolean = true): String { // English on purpose: the playback log
        val on = listOfNotNull("fuller dialogue".takeIf { nightMode.fullerDialogue }, "dialogue boost".takeIf { nightMode.dialogueBoost }, "night mode".takeIf { nightMode.enabled })
        if (on.isEmpty()) return "no sound processing"
        if (!saySource) return on.joinToString(" and ")
        val how = if (exo.audioFormat?.sampleMimeType?.let { it != MimeTypes.AUDIO_RAW && NightModeDecoding.decodeInstead(exo.audioFormat!!) } == true) "decoded here" else "on the decoded sound"
        return "${on.joinToString(" and ")} ($how)"
    }

    /** Makes the player choose the sound path again when [nightMode] now needs it decoded here (or no longer does); true when it wrote a log line. */
    private fun redecideAudio(wasActive: Boolean, what: String, on: Boolean): Boolean {
        val changed = wasActive != nightMode.active
        // AAC decoded here takes night mode's loudness settings as its decoder starts: started afresh, it takes the new ones.
        if (nightMode.enabled != aacNightAsked && exo.playbackState != Player.STATE_IDLE && exo.audioFormat?.sampleMimeType == MimeTypes.AUDIO_AAC && android.os.Build.VERSION.SDK_INT >= 28) {
            aacNightAsked = nightMode.enabled
            nightMode.decoderEvensOut = false
            val params = exo.trackSelectionParameters
            seekedAt = System.currentTimeMillis()
            exo.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            exo.trackSelectionParameters = params
            return false
        }
        aacNightAsked = nightMode.enabled
        // Sound passed through to a receiver can't be evened out: switching the audio off and on
        // makes the player choose again, decoding it here while night mode is on (and passing it
        // through again once it's off).
        val passable = exo.audioFormat?.sampleMimeType?.let { it != MimeTypes.AUDIO_RAW && NightModeDecoding.decodeInstead(exo.audioFormat!!) } == true
        // Sound decoded here anyway goes out as Dolby Digital only while processed: started again to switch.
        if (changed && exo.playbackState != Player.STATE_IDLE && (passable || processedAsDolby)) {
            log("$what: ${if (!passable) "${processingLine()}; the sound restarted to go out as ${if (on) "Dolby Digital" else "PCM"}" else if (on) "decoding the sound here for ${processingLine(saySource = false)}" else "passing the sound through again"}")
            // The rebuffer this causes is Raven's own, not the network's: no stall.
            seekedAt = System.currentTimeMillis()
            val params = exo.trackSelectionParameters
            exo.trackSelectionParameters = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            exo.trackSelectionParameters = params
            return true
        }
        return false
    }

    /**
     * Moves the shown subtitles by [offsetMs]. The subtitle is fetched as a file, retimed and
     * side-loaded in its place (text subtitles only), then playback continues where it was.
     */
    fun setSubtitleOffset(offsetMs: Long) {
        val p = _plan.value ?: return
        val index = p.subtitleIndex.takeIf { it >= 0 } ?: run { showNotice(dev.raven.core.playback.PlayerNotice.subtitleFirst()); return }
        val stream = p.source.streams.firstOrNull { it.index == index } ?: return
        // libass (or the picture-subtitle layer) draws it: its layer just shows each moment that much later or earlier.
        if (drawsWithLibass(p) || pictureFile(p) != null) {
            subtitleOffsets[index] = offsetMs
            _subtitleOffsetMs.value = offsetMs
            return
        }
        val codec = stream.codec?.lowercase()
        if (codec !in setOf("srt", "subrip", "vtt", "webvtt")) {
            showNotice(dev.raven.core.playback.PlayerNotice.timingFormats())
            return
        }
        val itemId = _item.value?.id ?: return
        // Shown at once and taken from here by the next press; only the latest retime runs.
        val previous = subtitleOffsets[index] ?: 0
        subtitleOffsets[index] = offsetMs
        _subtitleOffsetMs.value = offsetMs
        retimeJob?.cancel()
        retimeJob = scope.launch {
            runCatching {
                val original = subtitleOriginals[index] ?: withContext(Dispatchers.IO) {
                    val local = p.externalSubtitles.firstOrNull { it.streamIndex == index }?.url?.takeIf { it.startsWith("/") }
                    if (local != null) File(local).readText() else fetchText(server.subtitleFileUrl(itemId, p.source, index, "srt"))
                }.also { subtitleOriginals[index] = it }
                val file = File(appContext.cacheDir, "subtitle-$index-shifted.srt")
                withContext(Dispatchers.IO) { file.writeText(SubtitleShift.shift(original, offsetMs)) }
                val shifted = ExternalSubtitle(index, file.absolutePath, "application/x-subrip", stream.language, stream.title ?: stream.language ?: "Subtitle")
                val updated = p.copy(
                    externalSubtitles = p.externalSubtitles.filterNot { it.streamIndex == index } + shifted,
                    // Delivered from the side-loaded file now, but still in the container: embedded
                    // streams keep their order (it stays non-external for that mapping).
                    source = p.source.copy(streams = p.source.streams.map { if (it.index == index) it.copy(delivery = SubtitleDelivery.EXTERNAL) else it }),
                )
                play(updated, here(), _item.value?.name.orEmpty(), keepPaused = !exo.playWhenReady)
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                subtitleOffsets[index] = previous
                if (_plan.value?.subtitleIndex == index) _subtitleOffsetMs.value = previous
                showNotice(dev.raven.core.playback.PlayerNotice.retimeFailed(it.message.orEmpty()))
            }
        }
    }

    private fun fetchBytes(url: String): ByteArray {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("Authorization", server.authorizationHeader())
        return connection.inputStream.use { it.readBytes() }
    }

    // ---- Picture subtitles (PGS, DVD, DVB) handed out as a file ----

    private val _pictureTrack = MutableStateFlow<PictureTrack?>(null)

    /**
     * A picture subtitle drawn in each app's player view, or null: PGS the server hands out as a .sup
     * file while it converts the video, or a DVD/DVB track the Companion hands out as a pack.
     */
    val pictureTrack: StateFlow<PictureTrack?> = _pictureTrack

    private fun pictureFile(p: PlaybackPlan): dev.raven.core.model.ExternalSubtitle? =
        p.pictureSubtitles.firstOrNull { it.streamIndex == p.subtitleIndex }

    private fun updatePictureSubtitle(p: PlaybackPlan) {
        val file = pictureFile(p)
        val key = file?.let { "${p.itemId}/${p.mediaSourceId}/${it.streamIndex}" }
        // The same track again (another plan for the same title) keeps what's loaded or on its way.
        if (key != _pictureTrack.value?.key) {
            _pictureTrack.value = file?.let { PictureTrack(key!!, it.url, mapOf("Authorization" to server.authorizationHeader()), it.mimeType, { said -> heardPicture(key, said) }, it.liveUrl) }
        }
        if (file != null && _pictureTrack.value?.key != pictureLogged) {
            pictureLogged = _pictureTrack.value?.key
            log(
                if (file.mimeType == "application/pgs") "Subtitles: PGS from the server as a file, drawn here (the converted stream can't carry them)"
                else "Subtitles: ${if (file.mimeType == "application/dvbsubs") "DVB" else "DVD"} pictures from the Companion, drawn here (the server would burn them in)",
            )
        }
    }
    @Volatile private var pictureLogged: String? = null

    /** How fetching the picture subtitle [key] goes: written down, and said on screen when it takes long or fails. */
    private fun heardPicture(key: String, said: PictureFetch) {
        log(
            when (said) {
                PictureFetch.Waiting -> "Subtitles: the server is still copying them out of the file"
                is PictureFetch.Again -> "Subtitles: no file yet (${said.why}), asking again"
                is PictureFetch.Ready -> "Subtitles: the file came after ${said.tookMs} ms (${said.bytes / 1024} KB, ${said.sets} display sets)"
                is PictureFetch.Live -> "Subtitles: coming from the video as the server reads it, from ${said.fromMs} ms (answered after ${said.tookMs} ms)"
                is PictureFetch.Failed -> "Subtitles: the file didn't come (${said.why})"
            },
        )
        val notice = when (said) {
            PictureFetch.Waiting -> dev.raven.core.playback.PlayerNotice.subtitlesOnTheirWay()
            is PictureFetch.Failed -> dev.raven.core.playback.PlayerNotice.subtitlesDidNotCome()
            else -> return
        }
        scope.launch { if (_pictureTrack.value?.key == key) showNotice(notice) }
    }

    // ---- Styled subtitles with libass ----

    private val _assTrack = MutableStateFlow<AssTrack?>(null)

    /** The styled subtitle libass draws over the picture (in each app's player view), or null. */
    val assTrack: StateFlow<AssTrack?> = _assTrack
    @Volatile private var threeDMode = dev.raven.core.playback.ThreeDMode.TWO_D
    private var threeDApplied = false

    /**
     * Side-by-side or top-and-bottom 3D shown in 2D: one eye's view, stretched back to its shape,
     * through Media3's video effects. Only 3D films go through them (they're SDR, and effects
     * would get in the way of HDR and tunneling); the effects are taken off again afterwards.
     */
    private fun applyThreeD() {
        val view = dev.raven.core.playback.ThreeD.view(_item.value?.video3D, threeDMode)
        if (view == null) {
            if (threeDApplied) { exo.setVideoEffects(emptyList()); threeDApplied = false }
            return
        }
        runCatching {
            exo.setVideoEffects(
                listOf(
                    androidx.media3.effect.Crop(view.left, view.right, view.bottom, view.top),
                    androidx.media3.effect.ScaleAndRotateTransformation.Builder().setScale(view.scaleX, view.scaleY).build(),
                ),
            )
            threeDApplied = true
            log("3D (${_item.value?.video3D?.name}) shown in 2D: one eye's view")
        }.onFailure { log("Couldn't show 3D in 2D: ${it.message}") }
    }

    /**
     * The innermost cause's first few stack frames, plus the first of Raven's own if those are
     * all Media3's or Android's ("MatroskaExtractor.readBlock:1234 < … ; Raven: DolbyVisionProfile7…").
     */
    private fun whereFailed(e: Throwable): String? {
        var root: Throwable = e
        while (root.cause != null && root.cause !== root) root = root.cause!!
        val frames = root.stackTrace.takeIf { it.isNotEmpty() } ?: return null
        fun name(f: StackTraceElement) = "${f.className.substringAfterLast('.')}.${f.methodName}:${f.lineNumber}"
        val top = frames.take(FAILURE_FRAMES).joinToString(" < ", transform = ::name)
        val ours = frames.firstOrNull { it.className.startsWith("dev.raven.") }
        val oursNote = ours?.takeIf { it !in frames.take(FAILURE_FRAMES) }?.let { "; Raven: ${name(it)}" }.orEmpty()
        return "${root::class.simpleName} " + top + oursNote
    }

    /** Read when each file is opened: how dual-layer Dolby Vision (profile 7) plays. */
    @Volatile private var profile7 = dev.raven.core.playback.Profile7Playback.BASE_LAYER

    /** The settings profile 7's way was worked out from (the device check included). */
    @Volatile private var profile7Settings: dev.raven.core.playback.PlaybackSettings? = null

    /**
     * How this file's profile 7 plays: as the settings and device say, unless the playback test
     * found its kind (MEL or FEL, when known from playing it here before) shows no picture that way.
     */
    private fun profile7Now(): dev.raven.core.playback.Profile7Playback {
        val s = profile7Settings ?: return profile7
        val layers = _item.value?.id?.let { runCatching { layersOf(it) }.getOrNull() }
        return runCatching { dev.raven.core.playback.CapabilityRules.profile7(capabilities(), s, layers) }.getOrDefault(profile7)
    }

    @Volatile private var styledMode = dev.raven.core.playback.StyledSubtitles.FILE
    private var assJob: Job? = null

    // ---- Smart subtitle styling ----

    /** Reads [item]'s show's subtitle look and own look, then redraws its subtitles if they changed. */
    private suspend fun refreshLook(item: dev.raven.core.model.MediaItem) {
        val picked = runCatching { trackDecider?.subtitleLook(item) }.getOrNull()
        showHasLook = picked != null
        _lookFromHousehold.value = runCatching { trackDecider?.lookFromHousehold(item) }.getOrNull() == true
        _subtitleAccent.value = runCatching { trackDecider?.subtitleAccent(item) }.getOrNull()
        val show = runCatching { trackDecider?.showLook(item) }.getOrNull() ?: dev.raven.core.playback.ShowLook.of(item.genres, null)
        val showChanged = show != showLookNow
        showLookNow = show
        val look = picked ?: subtitleStyleNow.look
        if (look != _subtitleLook.value || showChanged) {
            _subtitleLook.value = look
            _plan.value?.let { applySelection(it); updateAss(it) }
        }
    }

    /**
     * The colour for this show's foreign lines and songs ([argb]; null: the household's, else the
     * artwork's), for every episode on all this person's devices. Redraws once remembered.
     */
    fun chooseSubtitleAccent(argb: Long?) {
        val item = _item.value ?: return
        _subtitleAccent.value = argb
        log("Subtitle color for this show: ${argb?.let { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0') } ?: "from the artwork"}")
        scope.launch {
            runCatching { trackDecider?.setSubtitleAccent(item, argb) }
            refreshLook(item)
        }
    }

    /**
     * The player's subtitle look for this show (every episode): smart styling, the file's own
     * styling, my style only, or smart styling in my colours. Redraws at once.
     */
    fun chooseSubtitleLook(look: dev.raven.core.playback.SubtitleLook) {
        val item = _item.value
        showHasLook = true
        _lookFromHousehold.value = false
        _subtitleLook.value = look
        log("Subtitle look for this show: ${look.name.lowercase()}")
        _plan.value?.let { applySelection(it); updateAss(it) }
        if (item != null) scope.launch { runCatching { trackDecider?.setSubtitleLook(item, look) } }
    }

    /** Plain text subtitle codecs smart styling draws (SRT, WebVTT, MP4 text). */
    private fun isSmartText(codec: String?) = dev.raven.core.playback.isPlainTextSubtitle(codec)

    /** Tracks libass couldn't load: Media3 shows those its simpler way. */
    private val assFailed = mutableSetOf<String>()

    private fun assKey(p: PlaybackPlan) = "${p.itemId}/${p.mediaSourceId}/${p.subtitleIndex}"

    /** The key of what libass draws: the track, and the look and style it was drawn in. */
    private fun drawKey(p: PlaybackPlan) = "${assKey(p)}/${_subtitleLook.value}/${subtitleStyleNow.hashCode()}/${showLookNow.hashCode()}/$pictureRound/${secondFor(p)?.index}"

    /** The second subtitles to draw in the libass script with [p]'s own: those of the same title, once loaded. */
    private fun secondFor(p: PlaybackPlan): SecondSubtitle? = _secondSubtitle.value?.takeIf { it.itemId == p.itemId && it.index != p.subtitleIndex }

    /**
     * [track] with the second subtitles [second] drawn in its script, so libass keeps the two apart
     * (stacked where both want the top); the bundled fonts come along for the second line. [track]
     * as it is when there are none, or its script can't take them (the apps then draw them).
     */
    private fun withSecond(track: AssTrack, second: SecondSubtitle?, scale: Float): AssTrack {
        second ?: return track
        val merged = dev.raven.core.playback.SmartSubtitles.withSecond(track.script.decodeToString(), second.cues, scale) ?: return track
        val fonts = if (track.fonts.any { it.first in bundledFonts.map { f -> f.first } }) track.fonts else track.fonts + bundledFonts
        return AssTrack(track.key, merged.encodeToByteArray(), fonts, second = second.index, marginShare = track.marginShare)
    }

    /** Bumped when the Companion has read the picture of what's playing (signs, low writing): the smart script is made again. */
    private var pictureRound = 0
    private var pictureWait: Job? = null

    /**
     * The Companion is reading [itemId]'s picture for smart styling (asked by the first look): asks
     * again every two minutes, a few times, and redraws as each part is in (signs and low writing
     * first, the scene cuts after).
     */
    private fun waitForPicture(itemId: String, index: Int) {
        if (pictureWait?.isActive == true) return
        pictureWait = scope.launch {
            var had: Pair<Boolean, Boolean>? = null
            repeat(10) {
                delay(120_000)
                val p = _plan.value ?: return@launch
                if (p.itemId != itemId || p.subtitleIndex != index) return@launch
                val lines = runCatching { server.smartLines(itemId, index) }.getOrNull() ?: return@repeat
                val now = lines.pictureRead to lines.cutsRead
                if (now != had && (lines.pictureRead || lines.cutsRead)) {
                    log("Smart subtitles: the picture has been read, ${lines.signs.size} signs placed, ${lines.cuts.size} scene cuts${if (lines.cutsRead) "" else " (cuts still being read)"}")
                    pictureRound++
                    updateAss(p)
                }
                had = now
                if (lines.complete) return@launch
            }
        }
    }

    /**
     * Whether libass draws [p]'s subtitle (built in, not burned in by the server): a styled (ASS/SSA)
     * file in any look but My style only, when styled files are drawn as the file styles them; a plain
     * text track in the smart looks, as a script made from it ([dev.raven.core.playback.SmartSubtitles]).
     */
    private fun drawsWithLibass(p: PlaybackPlan): Boolean {
        if (!AssSubtitleView.isAvailable) return false
        val stream = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == p.subtitleIndex } ?: return false
        if (stream.delivery == SubtitleDelivery.ENCODE || assKey(p) in assFailed) return false
        val look = _subtitleLook.value
        return if (dev.raven.core.playback.isStyledSubtitle(stream.codec)) {
            look != dev.raven.core.playback.SubtitleLook.MINE && styledMode == dev.raven.core.playback.StyledSubtitles.FILE
        } else {
            isSmartText(stream.codec) && (look == dev.raven.core.playback.SubtitleLook.SMART || look == dev.raven.core.playback.SubtitleLook.SMART_MINE)
        }
    }

    /** Loads (or drops) the libass track for [p]: the whole script and its fonts, from the download or the server. */
    private fun updateAss(p: PlaybackPlan) {
        updatePictureSubtitle(p)
        if (!drawsWithLibass(p)) {
            assJob?.cancel()
            _assTrack.value = null
            return
        }
        val key = drawKey(p)
        if (_assTrack.value?.key == key) return
        assJob?.cancel()
        val itemId = p.itemId
        val index = p.subtitleIndex
        val look = _subtitleLook.value
        val style = subtitleStyleNow
        val show = showLookNow
        val stream = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == index }
        val styledFile = dev.raven.core.playback.isStyledSubtitle(stream?.codec)
        val second = secondFor(p)
        assJob = scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (!styledFile) {
                        // A plain text track in a smart look: a script made from its lines, the bundled fonts.
                        val local = p.externalSubtitles.firstOrNull { it.streamIndex == index && it.url.startsWith("/") && it.mimeType != MimeTypes.TEXT_SSA }?.url
                        val text = local?.let { File(it).readText() } ?: fetchText(server.subtitleFileUrl(itemId, p.source, index, "srt"))
                        val lines = if (localProgress != null) dev.raven.core.playback.SmartLines.NONE
                        else kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { server.smartLines(itemId, index) }.getOrNull() } ?: dev.raven.core.playback.SmartLines.NONE
                        val cues = dev.raven.core.playback.SmartSubtitles.parse(text)
                        val script = dev.raven.core.playback.SmartSubtitles.toAss(cues, lines, style, look, show)
                        assRestyled = false
                        if (!lines.complete) withContext(Dispatchers.Main) { waitForPicture(itemId, index) }
                        log("Smart subtitles: ${cues.size} lines, ${lines.foreign.size} in another language, ${lines.signs.size} signs placed, ${lines.lowText.size} times with writing low in the picture, ${look.name.lowercase()}, ${show.font.family}")
                        return@withContext AssTrack(key, script.encodeToByteArray(), bundledFonts, marginShare = style.bottomMargin)
                    }
                    val local = p.assScripts[index]
                        ?: p.externalSubtitles.firstOrNull { it.streamIndex == index && it.url.startsWith("/") && it.mimeType == MimeTypes.TEXT_SSA }?.url
                    val raw = local?.let { File(it).readBytes() } ?: fetchBytes(server.subtitleFileUrl(itemId, p.source, index, "ass"))
                    // The smart looks keep a fansub as made unless its dialogue is hard to read.
                    val styled = dev.raven.core.playback.FansubReadability.forLook(raw.decodeToString(), look, style)
                    val restyled = styled != raw.decodeToString()
                    assRestyled = restyled
                    val script = if (restyled) styled.encodeToByteArray() else raw
                    val fonts = if (p.fontFiles.isNotEmpty()) {
                        p.fontFiles.mapNotNull { path -> runCatching { File(path).name to File(path).readBytes() }.getOrNull() }
                    } else if (localProgress == null) {
                        p.source.attachments.filter { it.isFont }.mapNotNull { a ->
                            runCatching { (a.fileName ?: "font-${a.index}") to fetchBytes(server.attachmentUrl(itemId, p.source, a.index)) }.getOrNull()
                        }
                    } else emptyList()
                    AssTrack(key, script, if (restyled) fonts + bundledFonts else fonts)
                }
            }.mapCatching { withSecond(it, second, style.scale) }.onSuccess { track ->
                log("Subtitles drawn by libass (${track.script.size / 1024} KB, ${track.fonts.size} fonts${if (assRestyled) ", dialogue restyled" else ""}${if (track.second != null) ", with the second subtitles" else ""})")
                _assTrack.value = track
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("libass couldn't load the subtitle (${e.message}): shown the simpler way")
                assFailed += key
                _assTrack.value = null
                _plan.value?.let(::applySelection)
            }
        }
    }

    private fun fetchText(url: String): String {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.setRequestProperty("Authorization", server.authorizationHeader())
        return connection.inputStream.use { it.readBytes().decodeToString() }
    }

    /** After downloading a subtitle on the server: picks it up and switches to it. */
    fun reloadWithNewSubtitle(language: String?) {
        val p = _plan.value ?: return
        val before = p.source.streams.filter { it.kind == StreamKind.SUBTITLE }.map { it.index }.toSet()
        val at = here()
        startJob?.cancel()
        startJob = scope.launch {
            val source = runCatching { server.mediaSource(p.itemId) }.getOrNull()
            val added = source?.streams?.filter { it.kind == StreamKind.SUBTITLE && it.index !in before }
                ?.let { list -> list.firstOrNull { it.language.equals(language, ignoreCase = true) } ?: list.firstOrNull() }
            // A new playback session (the server's new subtitle list); start() stops the old one.
            start(at, forceTranscode = forcedTranscode, audioIndex = p.audioIndex, subtitleIndex = added?.index ?: p.subtitleIndex)
        }
    }

    /** Carries out a playback command sent from another app (pause, seek, next...). */
    override fun nowPlaying(): dev.raven.android.remote.NowPlaying? {
        val item = _item.value ?: return null
        return dev.raven.android.remote.NowPlaying(item, exo.isPlaying, here(), exo.duration.takeIf { it > 0 } ?: 0)
    }

    override fun quieter(fraction: Float) {
        exo.volume = fraction.coerceIn(0f, 1f)
    }

    override fun handleRemote(command: String, seekMs: Long?): Unit = skipping(dev.raven.core.playback.SkipBy.ANOTHER_DEVICE) {
        when (command) {
            "Pause" -> player.pause()
            "Unpause" -> player.play()
            "PlayPause" -> controls.togglePlay()
            "Seek" -> seekMs?.let(::seekTo)
            "Rewind" -> controls.seekBy(-10_000)
            "FastForward" -> controls.seekBy(30_000)
            "Stop" -> onEnded()
            "NextTrack" -> player.seekTo(exo.duration.coerceAtLeast(0))
            "PreviousTrack" -> seekTo(0)
        }
    }

    private fun showNotice(message: dev.raven.core.words.Words) {
        _notice.value = message
        scope.launch {
            delay(NOTICE_MS)
            if (_notice.value == message) _notice.value = null
        }
    }

    /**
     * Points the exo at the plan's audio and subtitle streams. Embedded tracks line up with the
     * server's streams by order within their type, in the file's order ([inFileOrder]); side-loaded
     * subtitles carry a "jf-<index>" id.
     */
    private fun applySelection(plan: PlaybackPlan) {
        val streams = plan.source.streams
        val groups = exo.currentTracks.groups
        val params = exo.trackSelectionParameters.buildUpon()

        // HLS carries only the audio the server picked, so there is nothing to choose client-side.
        if (plan.method == PlayMethod.DIRECT_PLAY) {
            val embeddedAudio = streams.filter { it.kind == StreamKind.AUDIO && !it.isExternal }.map { it.index }
            val audioGroups = inFileOrder(groups.filter { it.type == C.TRACK_TYPE_AUDIO })
            audioGroups.getOrNull(embeddedAudio.indexOf(plan.audioIndex))?.let {
                params.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, 0))
            }
        }

        val textGroups = inFileOrder(groups.filter { it.type == C.TRACK_TYPE_TEXT })
        val (sideLoaded, embeddedText) = textGroups.partition { g -> g.getTrackFormat(0).id?.contains("jf-") == true }
        val subtitle = streams.firstOrNull { it.index == plan.subtitleIndex && it.kind == StreamKind.SUBTITLE }
        // Drawn by libass in its own layer: Media3 shows no text for it.
        val target = when {
            drawsWithLibass(plan) -> null
            subtitle == null -> null
            subtitle.delivery == SubtitleDelivery.EXTERNAL ->
                sideLoaded.firstOrNull { it.getTrackFormat(0).id?.endsWith("jf-${subtitle.index}") == true }
            // Burned in by the server: nothing to show client-side.
            subtitle.delivery == SubtitleDelivery.ENCODE -> null
            plan.method == PlayMethod.DIRECT_PLAY -> {
                val embedded = streams.filter { it.kind == StreamKind.SUBTITLE && !it.isExternal }.map { it.index }
                embeddedText.getOrNull(embedded.indexOf(subtitle.index))
            }
            else -> embeddedText.firstOrNull()
        }
        if (target != null) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            params.setOverrideForType(TrackSelectionOverride(target.mediaTrackGroup, 0))
        } else {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        exo.trackSelectionParameters = params.build()
    }

    /** [groups] in the file's track order, which Media3's list isn't (core `TrackOrder`). */
    private fun inFileOrder(groups: List<Tracks.Group>): List<Tracks.Group> =
        dev.raven.core.playback.TrackOrder.inFileOrder(groups.map { it.mediaTrackGroup.id }).map { groups[it] }

    /** Reports the stop to the server and frees the exo. Call once, when leaving playback. */
    fun release() {
        logKeeper.cancel()
        runCatching { closePlay() }
        runCatching { report() }.getOrNull()?.takeIf { it.item != null }?.let(keepLog)
        val local = localProgress
        if (local != null) {
            val position = here()
            val duration = exo.duration.coerceAtLeast(0)
            noteWatchedAt()
            // Past the credits counts as watched, as when it plays to the end.
            val watched = _item.value?.let { stopAt(it.id, position) != position } == true
            // Outlives this session, so leaving the exo still saves where it stopped.
            appScope.launch { local(position, duration, watched) }
        } else if (!quiet) {
            noteWatchedAt()
            val now = _plan.value
            // Closed before a restart got going (it failed, or the player was left meanwhile): that was the end after all.
            if (now != null) server.reportStopped(now, stopAt(now.itemId, here())) else restarting?.let { (p, at) -> server.reportStopped(p, at) }
        }
        group?.detach(syncPlayer)
        group = null
        exo.removeListener(listener)
        exo.release()
        scope.cancel()
    }

    private companion object {
        /** One main subtitle line's height as a share of the picture at subtitle size 1 (Media3's text size with its line spacing). */
        const val MAIN_LINE_SHARE = 0.0533f * 1.3f

        /** How often this playback's log is kept on the device while it plays. */
        const val LOG_KEEP_MS = 10_000L
        /** How long the kept log waits for the main thread to read the picture's path. */
        const val PICTURE_WAIT_MS = 1_000L

        /** The sound's clock jumping and straight back this often in one play counts as drift (Fire TV passing DTS-HD through). */
        const val WOBBLES_FOR_TROUBLE = 3

        /** Stack frames of a playback error kept in the log. */
        private const val FAILURE_FRAMES = 4

        /** Second subtitle language per show (or film), for this app run. */
        private val secondMemory = java.util.concurrent.ConcurrentHashMap<String, Pair<String?, String?>>()

        const val PROGRESS_INTERVAL_MS = 10_000L

        /** Later than this from decoded to shown, the first picture's log line says so. */
        const val SHOWN_LATE_MS = 100L

        /** How long after opening the app being held up is watched for ([watchForHoldUps]), how often it looks, and the shortest worth a line. */
        const val HOLD_UP_WATCH_MS = 8_000L
        const val HOLD_UP_LOOK_MS = 50L
        const val HOLD_UP_MS = 200L

        /** How long "Lower the quality" stays offered without an answer. */
        const val OFFER_SHOWN_MS = 30_000L

        /** After a seek or a restart: frames dropped and time played while it settles don't count toward a stutter. */
        const val SETTLE_AFTER_SEEK_MS = 3_000L

        /** A file whose peaks reach this is worth a speed test when the link's own speed can't be read. */
        const val MEASURE_FROM_BPS = 60_000_000L
        const val NOTICE_MS = 8_000L

        /** How many of the stream's latest pieces a leap logs. */
        const val LEAP_PIECES = 6

        /** Events kept for a playback report. */
        const val MAX_EVENTS = 300

        /** Error codes that mean "this device couldn't decode it", as opposed to network or server errors. */
        val DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        )
    }
}

/** Which encoded audio night mode decodes on the device instead of passing it through. */
internal object NightModeDecoding {
    private val known = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** The server's codec name for an encoded sound format ("dts" for DTS and DTS-HD alike). */
    fun codecOf(format: androidx.media3.common.Format): String? = when (format.sampleMimeType) {
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X -> "dts"
        MimeTypes.AUDIO_AC3 -> "ac3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "eac3"
        MimeTypes.AUDIO_TRUEHD -> "truehd"
        else -> null
    }

    /**
     * [format] as plain DTS when [on] and it's DTS-HD MA or DTS:X (both carry a DTS core; DTS Express
     * has none), so passthrough sends only the core. Otherwise [format] itself.
     */
    fun coreOnly(format: androidx.media3.common.Format, on: Boolean): androidx.media3.common.Format =
        if (on && format.sampleMimeType in CORE_CARRYING) format.buildUpon().setSampleMimeType(MimeTypes.AUDIO_DTS).build() else format

    private val CORE_CARRYING = setOf(MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X)

    /** An encoded (not PCM) format this device can decode itself, with its own decoder or FFmpeg. */
    fun decodeInstead(format: androidx.media3.common.Format): Boolean {
        val mime = format.sampleMimeType ?: return false
        if (mime == MimeTypes.AUDIO_RAW || !MimeTypes.isAudio(mime)) return false
        return known.getOrPut(mime) {
            val device = runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false).isNotEmpty() }.getOrDefault(false)
            val ffmpeg = runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() && androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)
            device || ffmpeg
        }
    }
}
