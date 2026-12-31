package dev.raven.mobile.ui

import dev.raven.core.playback.marginsInFrame
import dev.raven.android.words.said
import dev.raven.android.words.string
import dev.raven.android.AppContainer
import dev.raven.android.remote.RemotePlayer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind
import dev.raven.core.playback.CreditScenes
import dev.raven.core.playback.CreditScenesInfo
import dev.raven.core.playback.TrackSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import dev.raven.core.playback.trackName
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.rate
import platform.AVFoundation.volume
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.apple_player_session_bad_address
import dev.raven.mobile.ui.res.player_ios_device_hardware
import dev.raven.mobile.ui.res.apple_player_session_download_failed
import dev.raven.mobile.ui.res.apple_player_session_download_file_missing
import dev.raven.mobile.ui.res.apple_player_session_download_gone
import dev.raven.mobile.ui.res.player_quality_failed
import dev.raven.mobile.ui.res.apple_player_session_lowered_quality
import dev.raven.mobile.ui.res.apple_player_session_start_failed
import dev.raven.mobile.ui.res.apple_player_session_track_failed
import org.jetbrains.compose.resources.getString

/** Which player shows the title. */
enum class IosEngine { APPLE, MPV }

/**
 * One title playing in Apple's player, or in mpv when the server would otherwise have to convert
 * it for Apple's (styled or image subtitles, DTS/TrueHD, Hi10P, odd containers), with what the
 * shared player screen needs: where it is,
 * the server's decision, the tracks (starting as the show's remembered pick or the server's,
 * changed by asking the server again from the same spot), skippable segments and scenes in the
 * credits. Start, progress (with the track indices) and stop are reported unless it's a "Watch from here" stretch.
 */
class ApplePlayerSession(private val container: AppContainer, private val reported: Boolean) : RemotePlayer {
    private val server = container.server
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val player = AVPlayer()

    private val _item = MutableStateFlow<MediaItem?>(null)
    val item: StateFlow<MediaItem?> = _item
    private val _plan = MutableStateFlow<PlaybackPlan?>(null)
    val plan: StateFlow<PlaybackPlan?> = _plan
    private val conversion = dev.raven.android.ServerConversionWatch(server, scope)
    /** What the server says it's doing with this play while it converts it, for Info. */
    val serverReport: StateFlow<dev.raven.core.playback.ServerConversion?> = conversion.report
    init {
        scope.launch { _plan.collect { conversion.follow(it, local = download != null, positionMs = ::currentMs, durationMs = { _durationMs.value.takeIf { d -> d > 0 } }) } }
    }
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs
    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs
    private val _trickplay = MutableStateFlow<dev.raven.core.model.TrickplayInfo?>(null)

    /** The server's preview pictures along the title, for the timeline (null: it has none). */
    val trickplay: StateFlow<dev.raven.core.model.TrickplayInfo?> = _trickplay

    private val _segments = MutableStateFlow<List<MediaSegment>>(emptyList())
    val segments: StateFlow<List<MediaSegment>> = _segments
    private val _creditScenes = MutableStateFlow<CreditScenesInfo?>(null)
    val creditScenes: StateFlow<CreditScenesInfo?> = _creditScenes
    private val _ended = MutableStateFlow(false)
    val ended: StateFlow<Boolean> = _ended
    private val _engine = MutableStateFlow(IosEngine.APPLE)
    val engine: StateFlow<IosEngine> = _engine

    /** The second subtitle shown at the top (dual subtitles): its stream index, name and lines. */
    data class Second(val index: Int, val label: dev.raven.core.words.Words, val cues: List<dev.raven.core.playback.Cue>)

    private val _second = MutableStateFlow<Second?>(null)
    val secondSubtitle: StateFlow<Second?> = _second
    private var secondJob: Job? = null

    /** One smart subtitle line drawn by Raven over Apple's player: when, what kind, and its pieces. */
    data class SmartLine(val startMs: Long, val endMs: Long, val top: Boolean, val kind: dev.raven.core.playback.LineKind, val pieces: List<dev.raven.core.playback.SmartSubtitles.Piece>)

    /** The smart subtitles drawn now (Apple's player shows none of its own then), with the show's look. */
    data class Smart(val index: Int, val lines: List<SmartLine>, val show: dev.raven.core.playback.ShowLook, val look: dev.raven.core.playback.SubtitleLook)

    private val _smart = MutableStateFlow<Smart?>(null)
    val smartSubtitles: StateFlow<Smart?> = _smart
    private var smartJob: Job? = null

    private val _look = MutableStateFlow(dev.raven.core.playback.SubtitleLook.SMART)
    /** The subtitle look for this show (the device's until one is picked in the player). */
    val subtitleLook: StateFlow<dev.raven.core.playback.SubtitleLook> = _look

    /**
     * Picks the subtitle look for this show (every episode) and plays on from here with it: smart
     * styling is drawn by Raven, the other looks by Apple's player.
     */
    fun chooseSubtitleLook(look: dev.raven.core.playback.SubtitleLook) {
        val item = _item.value ?: return
        val p = _plan.value ?: return
        _look.value = look
        _lookFromHousehold.value = false
        scope.launch {
            runCatching { container.rememberSubtitleLook(item, look) }
            if (usingMpv || download != null) return@launch
            runCatching { play(item.id, currentMs(), p.audioIndex, p.subtitleIndex) }
        }
    }

    private val _subtitleAccent = MutableStateFlow<Long?>(null)

    /** The colour picked for this show's foreign lines and songs (ARGB), or null for the household's or the artwork's. */
    val subtitleAccent: StateFlow<Long?> = _subtitleAccent

    private val _lookFromHousehold = MutableStateFlow(false)

    /** Whether this show's look is the household's (this person hasn't picked one; someone else has). */
    val lookFromHousehold: StateFlow<Boolean> = _lookFromHousehold

    /** The colour for this show's foreign lines and songs (null: the household's, else the artwork's): the lines are drawn again. */
    fun chooseSubtitleAccent(argb: Long?) {
        val item = _item.value ?: return
        _subtitleAccent.value = argb
        scope.launch {
            runCatching { container.rememberSubtitleAccent(item, argb) }
            val p = _plan.value ?: return@launch
            _smart.value?.let { loadSmart(item.id, p, it.index) }
        }
    }

    /** Whether Raven draws stream [index] itself: a plain text track in a smart look, streamed in Apple's player. */
    private fun drawsSmart(p: PlaybackPlan, index: Int?): Boolean {
        if (index == null || index < 0 || download != null) return false
        if (_look.value != dev.raven.core.playback.SubtitleLook.SMART && _look.value != dev.raven.core.playback.SubtitleLook.SMART_MINE) return false
        val stream = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == index } ?: return false
        return dev.raven.core.playback.isPlainTextSubtitle(stream.codec) && stream.delivery != dev.raven.core.model.SubtitleDelivery.ENCODE
    }

    /** Loads stream [index]'s lines (the server's copy as SRT) and how each is drawn. */
    private fun loadSmart(itemId: String, p: PlaybackPlan, index: Int, redo: Int = 8) {
        smartJob?.cancel()
        if (_smart.value?.index != index) _smart.value = null
        val item = _item.value
        smartJob = scope.launch {
            runCatching {
                val text = server.subtitleText(itemId, p.source, index, "srt")
                val known = runCatching { server.smartLines(itemId, index) }.getOrDefault(dev.raven.core.playback.SmartLines.NONE)
                val chosenStyle = container.playbackSettings.current().subtitleStyle
                val show = item?.let { container.showLookFor(it) } ?: dev.raven.core.playback.ShowLook.PLAIN
                val read = dev.raven.core.playback.SmartSubtitles.parse(text)
                val readKinds = read.map { dev.raven.core.playback.SmartSubtitles.kindOf(it, known) }
                // Sound descriptions as chosen, or by default as the track is; lines broken again where they'd read badly.
                val style = chosenStyle.copy(sounds = chosenStyle.sounds.forTrack(read))
                val parsed = read.mapIndexed { i, cue ->
                    if (readKinds[i] == dev.raven.core.playback.LineKind.SIGN) cue
                    else cue.copy(text = dev.raven.core.playback.FansubPractice.rebreak(cue.text, dev.raven.core.playback.FansubPractice.capacity(style.scale)))
                }
                val kinds = parsed.map { dev.raven.core.playback.SmartSubtitles.kindOf(it, known) }
                // Fansub timing (tiny gaps closed, brief lines held), and a second speaker at the top.
                val cues = dev.raven.core.playback.FansubPractice.retime(parsed, kinds, known.cuts)
                val talking = setOf(dev.raven.core.playback.LineKind.DIALOGUE, dev.raven.core.playback.LineKind.FOREIGN, dev.raven.core.playback.LineKind.SOUND)
                val interrupting = dev.raven.core.playback.FansubPractice.overlapping(cues) { i -> kinds[i] in talking && !cues[i].top && !known.overLowText(cues[i]) }
                val lines = cues.indices.mapNotNull { i ->
                    val cue = cues[i]
                    val pieces = dev.raven.core.playback.SmartSubtitles.pieces(cue, kinds[i], style)
                    // Signs at the top (no typesetting here), and any line while writing sits low in the picture.
                    if (pieces.isEmpty()) null else SmartLine(cue.startMs, cue.endMs, cue.top || known.overLowText(cue) || i in interrupting, kinds[i], pieces)
                }
                _smart.value = Smart(index, lines, show, _look.value)
                // The Companion reads the picture the first time: the lines are made again once it has.
                if (!known.complete && redo > 0) {
                    kotlinx.coroutines.delay(120_000)
                    if (_plan.value?.itemId == itemId && _plan.value?.subtitleIndex == index) _plan.value?.let { loadSmart(itemId, it, index, redo - 1) }
                }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
    }

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed

    /** Plays faster or slower, in either player. */
    fun setSpeed(rate: Float) {
        _speed.value = rate
        if (usingMpv) { mpv?.setProperty("speed", rate.toString()); return }
        // Playing again after a pause comes back at 1×: the progress loop puts the speed back.
        if (player.rate != 0f) player.rate = rate
    }

    private val _audioDelay = MutableStateFlow(0)
    /** Sound later (+) or earlier (−) than the picture, in ms: this device's setting, as on Android. */
    val audioDelayMs: StateFlow<Int> = _audioDelay
    private val _subtitleOffset = MutableStateFlow(0L)
    /** Subtitles later (+) or earlier (−), for this playback. */
    val subtitleOffsetMs: StateFlow<Long> = _subtitleOffset

    /** Whether the timings can change: mpv only (Apple's player keeps its own). */
    val canTime: Boolean get() = usingMpv

    fun setAudioDelay(ms: Int) {
        _audioDelay.value = dev.raven.core.playback.AudioSync.clamp(ms)
        mpv?.takeIf { usingMpv }?.setProperty("audio-delay", (_audioDelay.value / 1000.0).toString())
    }

    fun setSubtitleOffset(ms: Long) {
        _subtitleOffset.value = ms
        mpv?.takeIf { usingMpv }?.setProperty("sub-delay", (ms / 1000.0).toString())
    }

    /** mpv takes this playback's speed and timings (each time it loads a file). */
    private suspend fun timeMpv(m: MpvPlayer) {
        m.setProperty("speed", _speed.value.toString())
        m.setProperty("audio-delay", (_audioDelay.value / 1000.0).toString())
        m.setProperty("sub-delay", (_subtitleOffset.value / 1000.0).toString())
        // Subtitles in the black bars, or kept inside the picture (plain and styled alike).
        val inBars = if (container.playbackSettings.current().subtitleStyle.inBars) "yes" else "no"
        m.setProperty("sub-use-margins", inBars)
        m.setProperty("sub-ass-use-margins", inBars)
        placeInBars(m)
    }

    /** Black bars inside the playing video, as the Companion measured them (null: none known). */
    private var bars: dev.raven.core.playback.Letterbox? = null

    /**
     * Bars inside the video (a scope film encoded 16:9): mpv draws over the whole frame, so its
     * lines are lifted into the bottom bar, as low as two lines need; else its own margin.
     */
    private suspend fun placeInBars(m: MpvPlayer) {
        val frame = container.playbackSettings.current().subtitleStyle.marginsInFrame(bars)
        m.setProperty("sub-margin-y", ((frame?.bottom ?: MPV_MARGIN_SHARE) * 720).toInt().toString())
    }

    /** Asks the server for [itemId]'s black bars, and places mpv's subtitles in them when they're known. */
    private fun askForBars(itemId: String) {
        bars = null
        scope.launch {
            val found = runCatching { server.serverBars(itemId) }.getOrNull() ?: return@launch
            if (_item.value?.id != itemId) return@launch
            bars = found
            mpv?.takeIf { usingMpv }?.let { placeInBars(it) }
        }
    }

    /**
     * Shows a second subtitle (text tracks only) at the top: a download's own SRT/WebVTT file, else
     * the server's copy as SRT. Null turns it off.
     */
    fun setSecondSubtitle(index: Int?) {
        secondJob?.cancel()
        val p = _plan.value
        if (index == null || p == null) {
            _second.value = null
            return
        }
        val label = p.source.trackName(index)
        secondJob = scope.launch {
            runCatching {
                val local = p.externalSubtitles.firstOrNull { it.streamIndex == index }
                    ?.takeIf { it.url.startsWith("/") && (it.mimeType.contains("subrip", true) || it.mimeType.contains("vtt", true)) }
                val text = if (local != null) {
                    okio.FileSystem.SYSTEM.read(okio.Path.Companion.run { local.url.toPath() }) { readUtf8() }
                } else {
                    io.ktor.client.HttpClient(container.platform.serverEngine()).use { http ->
                        http.get(server.subtitleFileUrl(p.itemId, p.source, index, "srt")) {
                            headers.append("Authorization", server.authorizationHeader())
                        }.bodyAsText()
                    }
                }
                _second.value = Second(index, label, dev.raven.core.playback.SecondSubtitles.parse(text))
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
    }

    /** Away or on mobile data: the quality limit, stalls watched (Apple's player waiting for data, mpv's paused-for-cache) and "Lower the quality". */
    val travel = dev.raven.android.playback.QualityKeeper(
        decide = { if (reported) container.qualityDecision() else null },
        autoLower = { container.playbackSettings.current().autoLowerQuality },
    )

    init {
        // The server converting slower than the film plays: "Lower the quality" offered with why (never done by itself).
        scope.launch { conversion.behind.collect { r -> r?.let { travel.serverBehind(it, _plan.value?.let(dev.raven.core.playback.TravelQuality::streamBps)) } } }
    }
    private val _notice = MutableStateFlow<String?>(null)

    /** A one-off message ("Lowered the quality…"), cleared after a few seconds. */
    val notice: StateFlow<String?> = _notice

    /** mpv, once a title needs it (kept for the rest of this session's titles). */
    var mpv: MpvPlayer? = null
        private set

    private var tracks: TrackSetup? = null

    /** What the track lists know beyond the file's labels (kinds, the household's recommendation), for the playing file. */
    fun trackLabels(plan: dev.raven.core.model.PlaybackPlan?): dev.raven.core.playback.TrackLabels? =
        tracks?.takeIf { plan != null && it.source.id == plan.source.id }?.labels
    private var progressJob: Job? = null
    private var endObserver: Any? = null

    /** Plays [itemId] from [startMs] (null: its resume point, or the start with [fromStart]). */
    fun load(itemId: String, fromStart: Boolean, startMs: Long?) {
        scope.launch {
            runCatching {
                // Asked alongside the title, and kept for [play].
                val quality = launch { travel.maxBitrateFor(itemId) }
                val (item, file) = container.playAhead.title(itemId)
                _item.value = item
                askForBars(item.id)
                val start = startMs ?: if (fromStart) 0L else item.user.positionMs
                tracks = runCatching { file?.let { container.playAhead.tracks(item, it) } ?: container.trackSetup(item, usingFile = true, source = file) }.getOrNull()
                quality.join()
                // From where it was left, a few seconds early will do; a place that was asked for is kept to.
                play(itemId, start, tracks?.audioIndex, tracks?.subtitleIndex, resuming = startMs == null && !fromStart)
                launch { _trickplay.value = runCatching { server.trickplay(itemId, _plan.value?.mediaSourceId) }.getOrNull() }
                launch {
                    _segments.value = runCatching { server.mediaSegments(itemId) }.getOrDefault(emptyList())
                    updateCredits()
                }
            }.onFailure { _error.value = getString(Res.string.apple_player_session_start_failed, it.said().toString()) }
        }
    }

    /** The download being played (null: streaming). Its watch state is kept on the device, never reported. */
    private var download: dev.raven.core.downloads.DownloadRecord? = null

    /** Who this download's play counts for, said where it was started (a group's card, a playlist), taken once as it starts. */
    private var counts: dev.raven.core.downloads.PlayCounts? = null

    /**
     * Plays a download from the device: MP4/MOV (a converted copy) in Apple's player, anything else
     * (an original MKV...) in mpv. Where it stops is saved for [dev.raven.core.downloads.DownloadManager.syncWatchState].
     */
    fun loadLocal(itemId: String, fromStart: Boolean, startMs: Long?) {
        scope.launch {
            runCatching {
                val downloads = container.downloads
                var record = downloads.find(itemId) ?: error(getString(Res.string.apple_player_session_download_gone))
                travel.local()
                downloads.makeSeekable(record)
                record = downloads.withServerDefaults(downloads.find(itemId) ?: record)
                download = record
                counts = container.downloadCounts(record.item)
                _item.value = record.item
                askForBars(record.item.id)
                val p = downloads.chosenPlaybackPlan(record) ?: error(getString(Res.string.apple_player_session_download_file_missing))
                val start = startMs ?: if (fromStart) 0L else downloads.resumePositionMs(record, counts)
                val fileContainer = p.source.container.orEmpty().lowercase()
                val apple = fileContainer.split(',').any { it.trim() in setOf("mp4", "m4v", "mov") }
                val factory = Mpv.factory
                if (!apple && factory != null) {
                    player.pause()
                    val m = mpv ?: factory.create().also { mpv = it }
                    _audioDelay.value = dev.raven.core.playback.AudioSync.clamp(container.playbackSettings.current().audioDelayMs)
                    m.setProperty("hr-seek", "default")
                    m.load(p.url, "", start / 1000.0,
                        dev.raven.core.playback.MpvTracks.audioId(p, p.audioIndex) ?: -1,
                        dev.raven.core.playback.MpvTracks.subtitleId(p, p.subtitleIndex),
                        p.externalSubtitles.map { it.url })
                    timeMpv(m)
                    _engine.value = IosEngine.MPV
                } else {
                    _engine.value = IosEngine.APPLE
                    val playerItem = AVPlayerItem(asset = AVURLAsset(uRL = NSURL.fileURLWithPath(p.url), options = null))
                    endObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
                    endObserver = NSNotificationCenter.defaultCenter.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, playerItem, NSOperationQueue.mainQueue) { _ -> _ended.value = true }
                    player.replaceCurrentItemWithPlayerItem(playerItem)
                    if (start > 0) player.seekToTime(CMTimeMakeWithSeconds(start / 1000.0, 600))
                    player.play()
                }
                _plan.value = p
                _ended.value = false
                // Skip Intro and the credits from the server when it answers (offline: none).
                _segments.value = kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { server.mediaSegments(itemId) }.getOrNull() }.orEmpty()
                updateCredits()
                followProgress()
            }.onFailure { _error.value = getString(Res.string.apple_player_session_download_failed, it.said().toString()) }
        }
    }

    /** Saves where a download is (every few seconds, and when it stops). */
    private suspend fun recordLocal(ended: Boolean = false) {
        val r = download ?: return
        runCatching { container.downloads.recordPlayback(r.itemId, currentMs(), _durationMs.value, ended, counts) }
    }

    /** Where a resumed file was left, until mpv is there: its last full frame may be far back. */
    private var resumeAtMs: Long? = null

    private suspend fun play(itemId: String, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, resuming: Boolean = false) {
        resumeAtMs = null
        val previous = _plan.value
        val version = dev.raven.android.playback.VersionChoices[itemId]
        val limit = travel.maxBitrateFor(itemId)
        // Answered already, when it was asked as Play was pressed and nothing about it is different.
        var p = container.playAhead.how(dev.raven.android.playback.PlayAhead.HowAsked(itemId, startMs, audioIndex, subtitleIndex, limit, version, maxHeight = travel.maxHeight))
            ?: server.resolvePlayback(itemId, isAudio = false, startMs = startMs, audioIndex = audioIndex, subtitleIndex = subtitleIndex, mediaSourceId = version, maxBitrate = limit, maxHeight = travel.maxHeight)
        // Apple's player would need the server to convert it: mpv plays the file as it is instead.
        val factory = Mpv.factory
        if (p.method == dev.raven.core.model.PlayMethod.TRANSCODE && factory != null) {
            val forMpv = runCatching {
                server.resolvePlayback(itemId, isAudio = false, startMs = startMs, audioIndex = audioIndex, subtitleIndex = subtitleIndex, mediaSourceId = version,
                    deviceCaps = Mpv.capabilities(container.capabilities), maxBitrate = limit, maxHeight = travel.maxHeight)
            }.getOrNull()
            if (forMpv != null && forMpv.method != dev.raven.core.model.PlayMethod.TRANSCODE) {
                // The Apple play session the server opened is closed straight away (a "Watch from here" stretch,
                // never reported, sends nothing: no resume point at the clip's start).
                if (reported) server.reportStopped(p, startMs, goesOn = true)
                p = forMpv
                player.pause()
                player.replaceCurrentItemWithPlayerItem(null)
                val m = mpv ?: factory.create().also { mpv = it }
                // Picking up where it was left starts on the full frame before, rather than decoding up to the
                // exact place first (Apple's player does so by itself). seek() always asks for the exact place.
                val early = resuming && startMs > 0 && p.method == dev.raven.core.model.PlayMethod.DIRECT_PLAY && container.syncPlay.group.value == null
                m.setProperty("hr-seek", if (early) "no" else "default")
                resumeAtMs = startMs.takeIf { early }
                m.load(
                    p.url, server.authorizationHeader(), startMs / 1000.0,
                    dev.raven.core.playback.MpvTracks.audioId(p, p.audioIndex) ?: -1,
                    dev.raven.core.playback.MpvTracks.subtitleId(p, p.subtitleIndex),
                    p.externalSubtitles.map { it.url },
                )
                _audioDelay.value = dev.raven.core.playback.AudioSync.clamp(container.playbackSettings.current().audioDelayMs)
                timeMpv(m)
                _engine.value = IosEngine.MPV
                started(p, previous, startMs)
                return
            }
        }
        mpv?.pause()
        _engine.value = IosEngine.APPLE
        _item.value?.let { item ->
            _look.value = runCatching { container.subtitleLookFor(item) }.getOrNull() ?: container.playbackSettings.current().subtitleStyle.look
            _lookFromHousehold.value = runCatching { container.subtitleLookIsHouseholds(item) }.getOrNull() == true
            _subtitleAccent.value = runCatching { container.subtitleAccentFor(item) }.getOrNull()
        }
        // Smart styling: Apple's player shows no subtitles, Raven draws the track's lines over it.
        val drawn = p.subtitleIndex.takeIf { drawsSmart(p, it) }
        if (drawn != null) {
            val bare = runCatching {
                server.resolvePlayback(itemId, isAudio = false, startMs = startMs, audioIndex = p.audioIndex, subtitleIndex = -1, mediaSourceId = version, maxBitrate = limit, maxHeight = travel.maxHeight)
            }.getOrNull()
            if (bare != null) {
                p = bare.copy(subtitleIndex = drawn)
                loadSmart(itemId, p, drawn)
            }
        } else {
            smartJob?.cancel()
            _smart.value = null
        }
        val url = NSURL.URLWithString(p.url) ?: error(getString(Res.string.apple_player_session_bad_address))
        val headers = mapOf<Any?, Any?>("Authorization" to server.authorizationHeader())
        val asset = AVURLAsset(uRL = url, options = mapOf<Any?, Any?>(HEADER_FIELDS to headers))
        val playerItem = AVPlayerItem(asset = asset)
        endObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        endObserver = NSNotificationCenter.defaultCenter.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, playerItem, NSOperationQueue.mainQueue) { _ -> _ended.value = true }
        player.replaceCurrentItemWithPlayerItem(playerItem)
        if (startMs > 0) player.seekToTime(CMTimeMakeWithSeconds(startMs / 1000.0, 600))
        player.play()
        started(p, previous, startMs)
    }

    private suspend fun started(p: PlaybackPlan, previous: PlaybackPlan?, startMs: Long) {
        _plan.value = p
        _ended.value = false
        if (reported) {
            // A track change restarts the stream: the old play session ends where it was.
            previous?.let { server.reportStopped(it, startMs, goesOn = it.itemId == p.itemId) }
            runCatching { server.reportStart(p, startMs) }
        }
        followProgress()
    }

    private val usingMpv get() = _engine.value == IosEngine.MPV

    /** Where the title is now, in ms, in whichever player shows it. */
    fun currentMs(): Long = if (usingMpv) ((mpv?.position() ?: 0.0) * 1000).toLong() else player.positionMs()

    private fun paused(): Boolean = if (usingMpv) mpv?.isPaused() ?: true else player.rate == 0f

    /** Called when the viewer did something (paused, played, jumped): for "Still watching?". */
    var onInput: (() -> Unit)? = null

    private fun followProgress() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var lastReport = 0L
            var wasPaused = paused()
            while (true) {
                delay(250)
                val before = _positionMs.value
                _positionMs.value = currentMs()
                // A file with few full frames would start long before where it was left: then the exact place after all.
                resumeAtMs?.let { at ->
                    val now = _positionMs.value
                    // While it opens, mpv says the place it was asked for, not yet where it starts: past that is there.
                    if (now > at + 500) resumeAtMs = null
                    else if (now > 0 && now < at - 12_000) seekTo(at)
                }
                // Apple's own controls take the touches: a pause, a play or a jump means someone's there.
                val pausedNow = paused()
                if (pausedNow != wasPaused || kotlin.math.abs(_positionMs.value - before) > 3_000) onInput?.invoke()
                wasPaused = pausedNow
                if (!usingMpv && !pausedNow && _speed.value != 1f && player.rate != _speed.value) player.rate = _speed.value
                if (download == null && _plan.value != null) {
                    if (kotlin.math.abs(_positionMs.value - before) > 3_000) travel.seeked()
                    val buffering = if (usingMpv) mpv?.property("paused-for-cache") == "yes"
                    else player.timeControlStatus == platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
                    travel.look(buffering, playing = !pausedNow && !buffering, streamBps = _plan.value?.let(dev.raven.core.playback.TravelQuality::streamBps))
                        ?.let { to -> restartLower(); showNotice(getString(Res.string.apple_player_session_lowered_quality, dev.raven.core.playback.formatBitrate(to).string())) }
                }
                if (usingMpv) {
                    mpv?.let { m ->
                        m.duration().takeIf { it > 0 }?.let { _durationMs.value = (it * 1000).toLong() }
                        if (m.isEnded()) _ended.value = true
                    }
                } else {
                    player.currentItem?.let { current ->
                        val seconds = CMTimeGetSeconds(current.duration)
                        if (!seconds.isNaN() && seconds > 0) _durationMs.value = (seconds * 1000).toLong()
                    }
                }
                val now = dev.raven.android.nowMs()
                if (download != null && now - lastReport >= 10_000) {
                    lastReport = now
                    recordLocal()
                } else if (reported && now - lastReport >= 10_000) {
                    lastReport = now
                    _plan.value?.let { p -> runCatching { server.reportProgress(p, _positionMs.value, isPaused = paused()) } }
                }
                if (_creditScenes.value == null && _durationMs.value > 0) updateCredits()
            }
        }
    }

    private fun updateCredits() {
        val item = _item.value ?: return
        val runtime = item.runtimeMs ?: _durationMs.value.takeIf { it > 0 } ?: return
        // Markers, chapters and tags (reading the scrub thumbnails is Android's for now).
        _creditScenes.value = CreditScenes.info(runtime, item.tags, _segments.value, item.chapters)
    }

    /** "Lower the quality": plays on from here at the offered quality, for this title. */
    fun lowerQuality(bps: Int) {
        travel.lowered(bps)
        scope.launch { restartLower() }
    }

    /** Another quality was chosen in More (`AppContainer.playerQuality`): plays on from here with it. */
    fun qualityChosen() {
        scope.launch {
            travel.chosen()
            restartLower()
        }
    }

    private suspend fun restartLower() {
        val p = _plan.value ?: return
        val item = _item.value ?: return
        runCatching { play(item.id, currentMs(), p.audioIndex, p.subtitleIndex) }
            .onFailure { _error.value = getString(Res.string.player_quality_failed, it.said().toString()) }
    }

    private fun showNotice(message: String) {
        _notice.value = message
        scope.launch {
            delay(8_000)
            if (_notice.value == message) _notice.value = null
        }
    }

    fun seekTo(ms: Long) {
        resumeAtMs = null
        travel.seeked()
        if (usingMpv) mpv?.seek(ms.coerceAtLeast(0) / 1000.0) else player.seekToTime(CMTimeMakeWithSeconds(ms.coerceAtLeast(0) / 1000.0, 600))
        _positionMs.value = ms
    }

    fun togglePlay() {
        if (usingMpv) mpv?.let { if (it.isPaused()) it.play() else it.pause() }
        else if (player.rate == 0f) player.play() else player.pause()
    }

    /** Jumps by [deltaMs] from here (the writing pane's playback keys). */
    fun seekBy(deltaMs: Long) = seekTo((currentMs() + deltaMs).coerceAtLeast(0))

    /** What the writing pane's playback keys drive (play/pause, jumps), as on the phone and the PC. */
    val controls = object : dev.raven.core.plugins.PlaybackControls {
        override val isPlaying get() = !paused()
        override fun togglePlay() = this@ApplePlayerSession.togglePlay()
        override fun seekBy(deltaMs: Long) = this@ApplePlayerSession.seekBy(deltaMs)
        override val item get() = _item.value
        override val positionMs get() = currentMs()
        override fun seekTo(ms: Long) = this@ApplePlayerSession.seekTo(ms)
    }

    /**
     * After More → Find subtitles had the server download one: the server's subtitle list read again
     * and playing carries on from here with the new subtitle in [language] (or the first new one),
     * the audio and version as they were (a new play session, as a track change makes).
     */
    fun reloadWithNewSubtitle(language: String?) {
        val p = _plan.value ?: return
        if (download != null) return
        val before = p.source.streams.filter { it.kind == StreamKind.SUBTITLE }.map { it.index }.toSet()
        val at = currentMs()
        scope.launch {
            val source = runCatching { server.mediaSource(p.itemId) }.getOrNull()
            val added = source?.streams?.filter { it.kind == StreamKind.SUBTITLE && it.index !in before }
                ?.let { list -> list.firstOrNull { it.language.equals(language, ignoreCase = true) } ?: list.firstOrNull() }
            runCatching { play(p.itemId, at, p.audioIndex, added?.index ?: p.subtitleIndex) }
                .onFailure { _error.value = getString(Res.string.apple_player_session_track_failed, it.said().toString()) }
        }
    }

    /** This playback for a report (More → Send a report…): what was played and how, with mpv's readings when it plays. */
    suspend fun report(): dev.raven.android.PlayerReport {
        val m = mpv?.takeIf { usingMpv }
        val decoding = m?.let { dev.raven.core.playback.MpvDecoding.read { name -> it.property(name) } }
        val apple = dev.raven.core.playback.Decoders.APPLE_PLAYER.string()
        return dev.raven.android.PlayerReport(
            item = _item.value,
            plan = _plan.value,
            videoDecoder = if (m == null) apple else decoding?.let { dev.raven.core.playback.Decoders.mpvPicture(it, getString(Res.string.player_ios_device_hardware))?.string() },
            audioDecoder = if (m == null) apple else decoding?.let { dev.raven.core.playback.Decoders.mpvSound(it)?.string() },
            events = emptyList(),
            error = _error.value?.let { dev.raven.core.words.Words.plain(it) },
            video = decoding?.videoPath(convertingTo = _plan.value?.takeIf { it.method == dev.raven.core.model.PlayMethod.TRANSCODE }?.let { dev.raven.core.playback.VideoPath.convertingTo(it.url) }),
        )
    }

    /** Pauses (the sleep timer, "Pause too" in a Live Group Session). */
    fun pause() {
        if (usingMpv) mpv?.pause() else player.pause()
    }

    /** Plays (a Live Group Session's start, "Play too"). */
    fun play() {
        if (usingMpv) mpv?.play() else player.play()
    }

    val isPaused: Boolean get() = paused()

    /** Picks a track: remembered for the show (or title), then the stream restarts from here with it. */
    override fun selectTrack(kind: StreamKind, index: Int) {
        val item = _item.value ?: return
        val p = _plan.value ?: return
        scope.launch {
            tracks?.let { setup -> tracks = runCatching { container.pickTrack(item, setup, kind, index) }.getOrNull() ?: setup }
            val audio = if (kind == StreamKind.AUDIO) index else p.audioIndex
            val subtitle = if (kind == StreamKind.SUBTITLE) index else p.subtitleIndex
            val m = mpv
            // mpv has a file's own tracks at hand: switch without restarting.
            if (usingMpv && m != null && p.method == dev.raven.core.model.PlayMethod.DIRECT_PLAY) {
                if (download != null) {
                    if (kind == StreamKind.AUDIO) dev.raven.core.playback.MpvTracks.audioId(p, index)?.let(m::setAudio) else m.setSubtitle(dev.raven.core.playback.MpvTracks.subtitleId(p, index))
                    _plan.value = p.copy(audioIndex = audio, subtitleIndex = subtitle)
                    return@launch
                }
                if (kind == StreamKind.AUDIO) dev.raven.core.playback.MpvTracks.audioId(p, index)?.let(m::setAudio) else m.setSubtitle(dev.raven.core.playback.MpvTracks.subtitleId(p, index))
                _plan.value = p.copy(audioIndex = audio, subtitleIndex = subtitle)
                if (reported) runCatching { server.reportProgress(_plan.value!!, currentMs(), isPaused = paused()) }
                return@launch
            }
            // A download in Apple's player has the tracks it was saved with.
            if (download != null) return@launch
            runCatching { play(item.id, currentMs(), audio, subtitle) }.onFailure { _error.value = getString(Res.string.apple_player_session_track_failed, it.said().toString()) }
        }
    }

    override fun nowPlaying(): dev.raven.android.remote.NowPlaying? {
        val item = _item.value ?: return null
        return dev.raven.android.remote.NowPlaying(item, !paused(), currentMs(), _durationMs.value)
    }

    override fun quieter(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        if (usingMpv) mpv?.setProperty("volume", (f * 100).toInt().toString()) else player.volume = f
    }

    override fun handleRemote(command: String, seekMs: Long?) {
        when (command) {
            "Pause", "Stop" -> if (usingMpv) mpv?.pause() else player.pause()
            "Unpause" -> if (usingMpv) mpv?.play() else player.play()
            "PlayPause" -> togglePlay()
            "Seek" -> seekMs?.let(::seekTo)
        }
    }

    fun release() {
        if (download != null) {
            // Outlives the screen: the last position is saved after the player's gone.
            val at = currentMs()
            val d = download!!
            // Past the credits counts as watched, as when it plays to the end (PlaybackMoments.watchedAtMs).
            val ended = _ended.value || dev.raven.core.playback.PlaybackMoments.stopAtMs(at, _durationMs.value, _segments.value) != at
            val c = counts
            kotlinx.coroutines.MainScope().launch { runCatching { container.downloads.recordPlayback(d.itemId, at, _durationMs.value, ended, c) } }
        } else if (reported) _plan.value?.let { server.reportStopped(it, dev.raven.core.playback.PlaybackMoments.stopAtMs(currentMs(), _durationMs.value, _segments.value)) }
        mpv?.release()
        endObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        scope.cancel()
    }

    private companion object {
        /** AVURLAsset's (long-standing, unlisted) option for request headers, used by most players. */
        const val HEADER_FIELDS = "AVURLAssetHTTPHeaderFieldsKey"
    }
}

private fun AVPlayer.positionMs(): Long {
    if (currentItem == null) return 0
    val seconds = CMTimeGetSeconds(currentTime())
    return if (seconds.isNaN()) 0 else (seconds * 1000).toLong()
}

/** mpv's own bottom margin for subtitles (22 lines of its 720), used when no bars are known. */
private const val MPV_MARGIN_SHARE = 22f / 720f
