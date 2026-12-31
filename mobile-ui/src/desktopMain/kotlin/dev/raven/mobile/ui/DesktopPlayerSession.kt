package dev.raven.mobile.ui

import dev.raven.core.playback.marginsInFrame
import dev.raven.android.words.said
import dev.raven.android.words.string
import dev.raven.android.AppContainer
import dev.raven.android.remote.RemotePlayer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind
import dev.raven.core.model.TrickplayInfo
import dev.raven.core.playback.CreditScenes
import dev.raven.core.playback.CreditScenesInfo
import dev.raven.core.playback.MpvTracks
import dev.raven.core.playback.TrackSetup
import dev.raven.core.playback.trackName
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import dev.raven.core.playback.soundMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.desktop_player_session_download_failed
import dev.raven.mobile.ui.res.desktop_player_session_download_file_missing
import dev.raven.mobile.ui.res.desktop_refresh_switched
import dev.raven.mobile.ui.res.desktop_player_session_download_gone
import dev.raven.mobile.ui.res.desktop_player_session_fix_failed
import dev.raven.mobile.ui.res.desktop_player_session_graphics_card
import dev.raven.mobile.ui.res.player_quality_failed
import dev.raven.mobile.ui.res.desktop_player_session_lowered
import dev.raven.mobile.ui.res.desktop_player_session_no_response
import dev.raven.mobile.ui.res.desktop_player_session_play_failed
import dev.raven.mobile.ui.res.desktop_player_session_repackage_failed
import dev.raven.mobile.ui.res.desktop_player_session_start_failed
import dev.raven.mobile.ui.res.desktop_player_session_subtitles_failed
import dev.raven.mobile.ui.res.desktop_player_session_track_failed
import org.jetbrains.compose.resources.getString

/**
 * One title playing in mpv on the desktop, with what the player screen needs: where it is, the
 * server's decision (the file as it is, almost always: the desktop profile takes everything), the
 * tracks (the show's remembered pick or the server's; switched inside mpv without restarting when
 * the file plays as it is), skippable segments, scenes in the credits and scrub thumbnails.
 * Start, progress (with the track indices) and stop are reported unless it's a "Watch from here" stretch; a
 * download's watch state is kept on the device instead. If mpv can't play the file as it is, it
 * asks the server once to convert it from the same spot.
 */
class DesktopPlayerSession(
    internal val container: AppContainer,
    private val reported: Boolean,
    val player: MpvPlayer,
    /** Keeps this playback's log for details' "Send the last playback's log" (not for a device check's test play). */
    private val keepsLog: Boolean = true,
    /** A test play: the file as it is, whatever stalls (no lower quality offered or taken). */
    internal val testPlay: Boolean = false,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) : RemotePlayer {
    private val server = container.server

    private val _item = MutableStateFlow<MediaItem?>(null)
    val item: StateFlow<MediaItem?> = _item
    private val _plan = MutableStateFlow<PlaybackPlan?>(null)
    val plan: StateFlow<PlaybackPlan?> = _plan
    private val conversion = dev.raven.android.ServerConversionWatch(server, scope)

    /** Each channel's level for Info, measured only while it's open. */
    val channelMeter = DesktopChannelMeter(player, scope)

    /** What's done to the sound for Info ("Upmixed to 5.1 · Clearer dialogue"), or null. */
    private val _soundProcessing = MutableStateFlow<dev.raven.core.words.Words?>(null)
    val soundProcessing: StateFlow<dev.raven.core.words.Words?> = _soundProcessing

    /** The output's speakers (the HDMI receiver or TV the display report reads), read once per session. */
    private var output: dev.raven.core.playback.SoundOutput? = null
    private var outputRead = false

    /**
     * The sound mode (Clearer dialogue, Night) and stereo upmixed to the output's speakers, as on
     * Android: worked out for the track playing whenever it or the settings change, and set on mpv.
     */
    private fun followSound() {
        scope.launch {
            kotlinx.coroutines.flow.combine(_plan, container.playbackSettings.settings) { p, s -> p to s }.collect { (p, s) ->
                p ?: return@collect
                if (!outputRead) {
                    outputRead = true
                    output = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { container.soundOutputOrHdmi() }.getOrNull() }
                }
                val audio = p.source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == p.audioIndex }
                    ?: p.source.streams.firstOrNull { it.kind == StreamKind.AUDIO }
                val channels = audio?.channels
                val upmix = dev.raven.core.playback.Speakers.upmixTo(s.upmixStereo, channels ?: 2, isVideo = true, output, s.speakerLayouts)
                val mode = s.soundMode
                player.setAudioFilter(dev.raven.core.playback.DesktopPlayback.audioFilter(mode, channels, upmix), upmix?.takeIf { (channels ?: 2) == 2 })
                _soundProcessing.value = dev.raven.core.playback.DesktopPlayback.processingWords(mode, channels, upmix)
            }
        }
    }

    init {
        followSound()
    }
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
    private val _segments = MutableStateFlow<List<MediaSegment>>(emptyList())
    val segments: StateFlow<List<MediaSegment>> = _segments
    private val _creditScenes = MutableStateFlow<CreditScenesInfo?>(null)
    val creditScenes: StateFlow<CreditScenesInfo?> = _creditScenes
    private val _ended = MutableStateFlow(false)
    val ended: StateFlow<Boolean> = _ended
    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering
    private val _trickplay = MutableStateFlow<TrickplayInfo?>(null)
    val trickplay: StateFlow<TrickplayInfo?> = _trickplay

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed
    private val _volume = MutableStateFlow(100)
    val volume: StateFlow<Int> = _volume
    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted
    private val _audioDelayMs = MutableStateFlow(0)
    val audioDelayMs: StateFlow<Int> = _audioDelayMs
    private val _subtitleDelayMs = MutableStateFlow(0)
    val subtitleDelayMs: StateFlow<Int> = _subtitleDelayMs

    /** The second subtitle shown at the top (dual subtitles): its stream index, name and lines. */
    data class Second(val index: Int, val label: dev.raven.core.words.Words, val cues: List<dev.raven.core.playback.Cue>)

    private val _second = MutableStateFlow<Second?>(null)
    val secondSubtitle: StateFlow<Second?> = _second

    private val _secondInScript = MutableStateFlow<Int?>(null)

    /** The second subtitles' stream while they're drawn in the smart script with the main ones (the player then doesn't draw them itself). */
    val secondInScript: StateFlow<Int?> = _secondInScript
    private var secondJob: Job? = null

    /** Away or on a slow line: the quality limit, stalls watched (mpv's paused-for-cache) and "Lower the quality". */
    val travel = dev.raven.android.playback.QualityKeeper(
        decide = { if (reported) container.qualityDecision() else null },
        autoLower = { container.playbackSettings.current().autoLowerQuality },
    )

    init {
        // The server converting slower than the film plays: "Lower the quality" offered with why (never done by itself).
        scope.launch { conversion.behind.collect { r -> r?.takeIf { !testPlay }?.let { travel.serverBehind(it, _plan.value?.let(dev.raven.core.playback.TravelQuality::streamBps)) } } }
    }
    private val _notice = MutableStateFlow<String?>(null)

    /** A one-off message ("Lowered the quality…"), cleared after a few seconds. */
    val notice: StateFlow<String?> = _notice

    /** Called when the viewer did something (paused, played, jumped): for "Still watching?". */
    var onInput: (() -> Unit)? = null

    private val _skipOffer = MutableStateFlow(false)
    /** A skip the file can't take (mpv found no index): offers to repackage it on the server ([repackageForSkipping]). */
    val skipOffer: StateFlow<Boolean> = _skipOffer

    /** This title plays repackaged on the server so it can be skipped through. */
    private var repackaged = false

    private var tracks: TrackSetup? = null

    /** Black bars inside the playing video, as the Companion measured them (null: none known). */
    private var bars: dev.raven.core.playback.Letterbox? = null

    /** Asks the server for [itemId]'s black bars, and places the subtitles in them when they're known. */
    private fun askForBars(itemId: String) {
        bars = null
        scope.launch {
            val found = runCatching { server.serverBars(itemId) }.getOrNull() ?: return@launch
            if (_item.value?.id != itemId) return@launch
            bars = found
            applySubtitles()
        }
    }

    // ---- Smart subtitle styling ----

    private val _subtitleLook = MutableStateFlow(dev.raven.core.playback.SubtitleLook.SMART)

    /** The subtitle look in use for this title: its show's own when picked in the player, else this PC's. */
    val subtitleLook: StateFlow<dev.raven.core.playback.SubtitleLook> = _subtitleLook

    /** Whether the current title's show has its own subtitle look picked in the player. */
    private var showHasLook = false
    private var smartJob: Job? = null

    init {
        // The PC's subtitle style and default look: applied again whenever they change.
        scope.launch {
            container.playbackSettings.settings.map { it.subtitleStyle }.distinctUntilChanged().collect { style ->
                if (!showHasLook) _subtitleLook.value = style.look
                applySubtitles()
            }
        }
    }

    /** The player's subtitle look for this show (every episode): redrawn at once. */
    fun chooseSubtitleLook(look: dev.raven.core.playback.SubtitleLook) {
        showHasLook = true
        _lookFromHousehold.value = false
        _subtitleLook.value = look
        _item.value?.let { item -> scope.launch { runCatching { container.rememberSubtitleLook(item, look) } } }
        applySubtitles()
    }

    private val _subtitleAccent = MutableStateFlow<Long?>(null)

    /** The colour picked for this show's foreign lines and songs (ARGB), or null for the household's or the artwork's. */
    val subtitleAccent: StateFlow<Long?> = _subtitleAccent

    private val _lookFromHousehold = MutableStateFlow(false)

    /** Whether this show's look is the household's (this person hasn't picked one; someone else has). */
    val lookFromHousehold: StateFlow<Boolean> = _lookFromHousehold

    /** The colour for this show's foreign lines and songs (null: the household's, else the artwork's): redrawn once remembered. */
    fun chooseSubtitleAccent(argb: Long?) {
        val item = _item.value ?: return
        _subtitleAccent.value = argb
        scope.launch {
            runCatching { container.rememberSubtitleAccent(item, argb) }
            applySubtitles()
        }
    }

    /** Reads the title's show's subtitle look (its own, else the household's, else this PC's) before its subtitles are drawn. */
    private suspend fun readLook(item: MediaItem) {
        val picked = runCatching { container.subtitleLookFor(item) }.getOrNull()
        _lookFromHousehold.value = runCatching { container.subtitleLookIsHouseholds(item) }.getOrNull() == true
        _subtitleAccent.value = runCatching { container.subtitleAccentFor(item) }.getOrNull()
        showHasLook = picked != null
        _subtitleLook.value = picked ?: container.playbackSettings.current().subtitleStyle.look
    }

    /**
     * Sets this PC's subtitle style on mpv, and in the smart looks shows a script made here in place
     * of the track's own: a plain text track styled line by line, or a fansub whose dialogue is hard to
     * read with that dialogue restyled. Every other way, the track's own shows.
     */
    private fun applySubtitles() {
        val p = _plan.value ?: return
        val item = _item.value ?: return
        smartJob?.cancel()
        smartJob = scope.launch {
            val style = container.playbackSettings.current().subtitleStyle
            val look = _subtitleLook.value
            // Bars inside the video (a scope film encoded 16:9): mpv draws over the whole frame, so the lines are told where they are.
            val frame = style.marginsInFrame(bars)
            player.setSubtitleStyle(dev.raven.core.playback.MpvSubtitleOptions.of(style, look, if (p.fontFiles.isEmpty()) DesktopSubtitleFonts.dir() else null, frame))
            val stream = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == p.subtitleIndex }
            val trackId = MpvTracks.subtitleId(p, p.subtitleIndex)
            val smart = look == dev.raven.core.playback.SubtitleLook.SMART || look == dev.raven.core.playback.SubtitleLook.SMART_MINE
            val own = if (stream == null || !smart || stream.delivery == dev.raven.core.model.SubtitleDelivery.ENCODE) null
            else withContext(Dispatchers.IO) { runCatching { smartScript(p, item, stream, look, style, frame) }.getOrNull() }
            // The second subtitles drawn in the same script, so they're kept apart from the main ones.
            val second = _second.value?.takeIf { it.index != p.subtitleIndex }
            val merged = if (own != null && second != null) dev.raven.core.playback.SmartSubtitles.withSecond(own, second.cues, style.scale) else null
            val script = merged ?: own
            _secondInScript.value = if (merged != null) second?.index else null
            // mpv adds a subtitle file only to a loaded file.
            kotlinx.coroutines.withTimeoutOrNull(15_000) { while (!player.state.value.loaded) delay(100) }
            if (script == null) { player.setStyledSubtitle(null, trackId); return@launch }
            val file = java.io.File(System.getProperty("java.io.tmpdir"), "raven-smart-${p.itemId}-${p.subtitleIndex}.ass")
            withContext(Dispatchers.IO) { file.writeText(script) }
            player.setStyledSubtitle(file.absolutePath, trackId)
        }
    }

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
                if (now != had && (lines.pictureRead || lines.cutsRead)) applySubtitles()
                had = now
                if (lines.complete) return@launch
            }
        }
    }

    /** The script to show for [stream] in a smart look, or null when the track's own shows as it is. */
    private suspend fun smartScript(p: PlaybackPlan, item: MediaItem, stream: dev.raven.core.model.MediaStream, look: dev.raven.core.playback.SubtitleLook, style: dev.raven.core.playback.SubtitleStyle, frame: dev.raven.core.playback.FrameMargins? = null): String? {
        val index = stream.index
        if (dev.raven.core.playback.isPlainTextSubtitle(stream.codec)) {
            val local = p.externalSubtitles.firstOrNull { it.streamIndex == index && !it.url.startsWith("http") }?.url
            val text = local?.let { java.io.File(it).readText() } ?: server.subtitleText(p.itemId, p.source, index, "srt")
            val lines = if (download != null) dev.raven.core.playback.SmartLines.NONE
            else runCatching { server.smartLines(p.itemId, index) }.getOrDefault(dev.raven.core.playback.SmartLines.NONE)
            if (!lines.complete) waitForPicture(p.itemId, index)
            return dev.raven.core.playback.SmartSubtitles.toAss(dev.raven.core.playback.SmartSubtitles.parse(text), lines, style, look, container.showLookFor(item), frame)
        }
        if (!dev.raven.core.playback.isStyledSubtitle(stream.codec)) return null
        val local = p.assScripts[index]
        val raw = local?.let { java.io.File(it).readText() } ?: server.subtitleText(p.itemId, p.source, index, "ass")
        return dev.raven.core.playback.FansubReadability.forLook(raw, look, style).takeIf { it != raw }
    }

    /** What the track lists know beyond the file's labels (kinds, the household's recommendation), for the playing file. */
    fun trackLabels(plan: dev.raven.core.model.PlaybackPlan?): dev.raven.core.playback.TrackLabels? =
        tracks?.takeIf { plan != null && it.source.id == plan.source.id }?.labels
    private var progressJob: Job? = null
    private var convertedAfterFailure = false

    /** The download being played (null: streaming). Its watch state is kept on the device, never reported. */
    private var download: dev.raven.core.downloads.DownloadRecord? = null

    /** Who this download's play counts for, said where it was started (a group's card, a playlist), taken once as it starts. */
    private var counts: dev.raven.core.downloads.PlayCounts? = null

    /** Plays [itemId] from [startMs] (null: its resume point, or the start with [fromStart]). */
    fun load(itemId: String, fromStart: Boolean, startMs: Long?) {
        scope.launch {
            runCatching {
                // Asked alongside the title, and kept for [play].
                val quality = launch { travel.maxBitrateFor(itemId) }
                val (item, file) = container.playAhead.title(itemId)
                _item.value = item
                askForBars(item.id)
                PlayingMarker.titled(item.spokenTitle)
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
            }.onFailure { _error.value = getString(Res.string.desktop_player_session_start_failed, it.said().toString()) }
        }
    }

    /** Plays a download from this PC (mpv plays any container). Where it stops is saved on the device. */
    fun loadLocal(itemId: String, fromStart: Boolean, startMs: Long?) {
        scope.launch {
            runCatching {
                val downloads = container.downloads
                var record = downloads.find(itemId) ?: error(getString(Res.string.desktop_player_session_download_gone))
                travel.local()
                downloads.makeSeekable(record)
                record = downloads.withServerDefaults(downloads.find(itemId) ?: record)
                download = record
                counts = container.downloadCounts(record.item)
                _item.value = record.item
                askForBars(record.item.id)
                PlayingMarker.titled(record.item.spokenTitle)
                val p = downloads.chosenPlaybackPlan(record) ?: error(getString(Res.string.desktop_player_session_download_file_missing))
                val start = startMs ?: if (fromStart) 0L else downloads.resumePositionMs(record, counts)
                matchRefresh(p)
                player.load(media(p, start, headers = emptyMap()))
                _plan.value = p
                PlayingMarker.described(dev.raven.core.diagnostics.PlayedFile.describe(p))
                _ended.value = false
                // Skip Intro and the credits from the server when it answers (offline: none).
                _segments.value = kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { server.mediaSegments(itemId) }.getOrNull() }.orEmpty()
                updateCredits()
                followProgress()
            }.onFailure { _error.value = getString(Res.string.desktop_player_session_download_failed, it.said().toString()) }
        }
    }

    private fun media(p: PlaybackPlan, startMs: Long, headers: Map<String, String>) = MpvMedia(
        url = p.url,
        headers = headers,
        startSeconds = startMs / 1000.0,
        audioId = MpvTracks.audioId(p, p.audioIndex),
        subtitleId = MpvTracks.subtitleId(p, p.subtitleIndex),
        subtitleUrls = p.externalSubtitles.map { it.url },
        fontsDir = p.fontFiles.firstOrNull()?.let { path -> path.substring(0, maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\')).coerceAtLeast(0)) }?.takeIf { it.isNotEmpty() },
    )

    private fun authHeaders(): Map<String, String> = server.authorizationHeader().takeIf { it.isNotEmpty() }?.let { mapOf("Authorization" to it) }.orEmpty()

    /** Formats this play has the server convert alone (Info's Fix: "Have the server convert just the sound"). */
    private var converted: Set<String> = emptySet()

    private suspend fun play(itemId: String, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, forceTranscode: Boolean = false, resuming: Boolean = false) {
        val previous = _plan.value
        val version = dev.raven.android.playback.VersionChoices[itemId]
        // Answered already, when it was asked as Play was pressed and nothing about it is different.
        val limit = travel.maxBitrateFor(itemId)
        val ahead = if (!forceTranscode && converted.isEmpty() && !repackaged)
            container.playAhead.how(dev.raven.android.playback.PlayAhead.HowAsked(itemId, startMs, audioIndex, subtitleIndex, limit, version, maxHeight = travel.maxHeight)) else null
        val p = ahead ?: server.resolvePlayback(
            itemId, isAudio = false, startMs = startMs, forceTranscode = forceTranscode,
            audioIndex = audioIndex, subtitleIndex = subtitleIndex, mediaSourceId = version, convert = converted,
            maxBitrate = limit, maxHeight = travel.maxHeight, repackage = repackaged,
        )
        matchRefresh(p)
        player.load(media(p, startMs, authHeaders()).copy(resuming = resuming && startMs > 0 && p.method == dev.raven.core.model.PlayMethod.DIRECT_PLAY && container.syncPlay.group.value == null))
        // The saved Audio sync, plus the display's own lip-sync report when it was taken as a start,
        // once per session: a change made in the player stands for the rest of it.
        if (previous == null && _audioDelayMs.value == 0) {
            val settings = container.playbackSettings.current()
            val display = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { container.platform.hdmiReport() }.getOrNull() }
            // Kept for the receiver it reads over HDMI, as offers keep it, else for the display.
            val key = container.soundOutputOrHdmi(display)?.let { dev.raven.core.playback.AvSync.deviceKey(it.key, tunneled = false) }
                ?: display?.name?.takeIf { it.isNotBlank() }?.let(dev.raven.core.playback.AvSync::displayKey)
            val start = dev.raven.core.playback.AvSync.delayFor(settings, key, null)
            if (start != 0) setAudioDelay(start)
        }
        _item.value?.let { readLook(it) }
        _plan.value = p
        applySubtitles()
        PlayingMarker.described(dev.raven.core.diagnostics.PlayedFile.describe(p))
        _ended.value = false
        _error.value = null
        if (reported) {
            // A track change or a conversion restarts the stream: the old play session ends where it was.
            previous?.let { server.reportStopped(it, startMs, goesOn = it.itemId == p.itemId) }
            runCatching { server.reportStart(p, startMs) }
        }
        followProgress()
    }

    private fun followProgress() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var lastReport = dev.raven.android.nowMs()
            var wasPaused = player.state.value.paused
            while (true) {
                delay(250)
                val s = player.state.value
                val before = _positionMs.value
                _positionMs.value = (s.positionSeconds * 1000).toLong()
                if (s.durationSeconds > 0) _durationMs.value = (s.durationSeconds * 1000).toLong()
                _paused.value = s.paused
                _buffering.value = s.buffering
                if (download == null && !testPlay && _plan.value != null) {
                    if (kotlin.math.abs(_positionMs.value - before) > 3_000) travel.seeked()
                    travel.look(s.buffering, playing = !s.paused && !s.buffering, streamBps = _plan.value?.let(dev.raven.core.playback.TravelQuality::streamBps))
                        ?.let { to -> restartLower(to); showNotice(getString(Res.string.desktop_player_session_lowered, dev.raven.core.playback.formatBitrate(to).string())) }
                }
                if (s.ended && !_ended.value) {
                    _ended.value = true
                    recordLocal(ended = true)
                }
                // A pause, a play or a jump made in mpv (a remote's, a media key) means someone's there.
                if (s.paused != wasPaused || kotlin.math.abs(_positionMs.value - before) > 3_000) onInput?.invoke()
                wasPaused = s.paused
                s.error?.let { failed(it) }
                val now = dev.raven.android.nowMs()
                if (now - lastReport >= 10_000) {
                    lastReport = now
                    if (download != null) recordLocal()
                    else if (reported) _plan.value?.let { p -> runCatching { server.reportProgress(p, _positionMs.value, isPaused = s.paused) } }
                }
                if (_creditScenes.value == null && _durationMs.value > 0) updateCredits()
            }
        }
    }

    /** mpv couldn't play it: the file as it is gets one more go converted by the server, from here. */
    private suspend fun failed(message: String) {
        val p = _plan.value
        val item = _item.value
        if (p != null && item != null && download == null && p.method == PlayMethod.DIRECT_PLAY && !convertedAfterFailure) {
            convertedAfterFailure = true
            runCatching { play(item.id, _positionMs.value, p.audioIndex, p.subtitleIndex, forceTranscode = true) }
                .onFailure { _error.value = getString(Res.string.desktop_player_session_play_failed, message) }
        } else if (_error.value == null) {
            _error.value = getString(Res.string.desktop_player_session_play_failed, message)
            progressJob?.cancel()
        }
    }

    /** Saves where a download is (every few seconds, and when it stops). */
    private suspend fun recordLocal(ended: Boolean = false) {
        val r = download ?: return
        runCatching { container.downloads.recordPlayback(r.itemId, currentMs(), _durationMs.value, ended, counts) }
    }

    private fun updateCredits() {
        val item = _item.value ?: return
        val runtime = item.runtimeMs ?: _durationMs.value.takeIf { it > 0 } ?: return
        _creditScenes.value = CreditScenes.info(runtime, item.tags, _segments.value, item.chapters)
    }

    /** Where the title is now, in ms. */
    fun currentMs(): Long = (player.state.value.positionSeconds * 1000).toLong()

    val isPaused: Boolean get() = player.state.value.paused

    /** "Lower the quality": plays on from here at the offered quality, for this title. */
    fun lowerQuality(bps: Int) {
        travel.lowered(bps)
        scope.launch { restartLower(bps) }
    }

    /** Another quality was chosen in More (`AppContainer.playerQuality`): plays on from here with it. */
    fun qualityChosen() {
        scope.launch {
            travel.chosen()
            restartLower(0)
        }
    }

    private suspend fun restartLower(bps: Int) {
        val p = _plan.value ?: return
        val item = _item.value ?: return
        runCatching { play(item.id, currentMs(), p.audioIndex, p.subtitleIndex, forceTranscode = convertedAfterFailure) }
            .onFailure { _error.value = getString(Res.string.player_quality_failed, it.said().toString()) }
    }

    /** Refresh-rate matching: the display switched to suit the film before it starts, put back on leaving ([DesktopRefresh]). */
    private val refresh = DesktopRefresh()

    private suspend fun matchRefresh(p: PlaybackPlan) {
        val fps = p.source.streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.VIDEO }?.frameRate
        val match = runCatching { container.playbackSettings.current().frameRateMatch }.getOrNull() ?: return
        kotlinx.coroutines.withContext(Dispatchers.IO) { refresh.match(fps, match) }?.let { PlayingMarker.refreshSwitched(); showNotice(getString(Res.string.desktop_refresh_switched, it)) }
    }

    private fun showNotice(message: String) {
        _notice.value = message
        scope.launch {
            delay(8_000)
            if (_notice.value == message) _notice.value = null
        }
    }

    fun seekTo(ms: Long) {
        if (cantSkip()) {
            _skipOffer.value = true
            return
        }
        travel.seeked()
        val to = ms.coerceAtLeast(0).let { t -> _durationMs.value.takeIf { it > 0 }?.let { d -> minOf(t, d - 500) } ?: t }
        player.seek(to / 1000.0)
        _positionMs.value = to
        if (_ended.value && to < _durationMs.value - 1_000) _ended.value = false
    }

    fun seekBy(deltaMs: Long) = seekTo(currentMs() + deltaMs)

    /** The file as it is, streamed, and mpv says it can't seek in it (no index it can find). */
    private fun cantSkip(): Boolean {
        val p = _plan.value ?: return false
        val s = player.state.value
        return p.method == PlayMethod.DIRECT_PLAY && download == null && s.loaded && !s.seekable && s.durationSeconds > 0
    }

    /**
     * Plays on from here repackaged on the server, for this title: the same picture and sound
     * (copied, not converted) in a stream that can be skipped through.
     */
    fun repackageForSkipping() {
        val p = _plan.value ?: return
        val item = _item.value ?: return
        _skipOffer.value = false
        repackaged = true
        scope.launch {
            runCatching { play(item.id, currentMs(), p.audioIndex, p.subtitleIndex, forceTranscode = convertedAfterFailure) }
                .onFailure { _error.value = getString(Res.string.desktop_player_session_repackage_failed, it.said().toString()) }
        }
    }

    /** "Repackage" put aside: offered again at the next skip. */
    fun dismissSkipOffer() {
        _skipOffer.value = false
    }

    /** What the writing pane's playback keys drive (play/pause, jumps), as on the phone. */
    val controls = object : dev.raven.core.plugins.PlaybackControls {
        override val isPlaying get() = !player.state.value.paused
        override fun togglePlay() = this@DesktopPlayerSession.togglePlay()
        override fun seekBy(deltaMs: Long) = this@DesktopPlayerSession.seekBy(deltaMs)
        override val item get() = _item.value
        override val positionMs get() = _positionMs.value
        override fun seekTo(ms: Long) = this@DesktopPlayerSession.seekTo(ms)
    }

    /** This playback as a report (Info's Send log and Copy, and the kept log): what was played and how, with mpv's readings. */
    suspend fun report(): dev.raven.android.PlayerReport {
        val decoding = player.decoding()
        return dev.raven.android.PlayerReport(
            item = _item.value,
            plan = _plan.value,
            videoDecoder = dev.raven.core.playback.Decoders.mpvPicture(decoding, getString(Res.string.desktop_player_session_graphics_card))?.string(),
            audioDecoder = dev.raven.core.playback.Decoders.mpvSound(decoding)?.string(),
            events = player.describe().map { (k, v) -> "mpv · ${k.key.removePrefix("mpvinfo_")}: $v" } + listOfNotNull(_soundProcessing.value?.let { "Sound processing: ${it.string()}" }),
            error = _error.value?.let { dev.raven.core.words.Words.plain(it) },
            video = decoding.videoPath(serverReport.value, _plan.value?.takeIf { it.method == dev.raven.core.model.PlayMethod.TRANSCODE }?.let { dev.raven.core.playback.VideoPath.convertingTo(it.url) }),
            forcedConversion = convertedAfterFailure,
            convertedParts = converted,
        )
    }

    // The log kept as it plays (every few seconds when it changed, so a playback that ends with the
    // app is still on record) and when it closes.
    private val logKeeper = if (!keepsLog) null else scope.launch {
        var lastKept: List<Any?>? = null
        while (true) {
            delay(LOG_KEEP_MS)
            val r = runCatching { report() }.getOrNull() ?: continue
            val key = listOf(r.item?.id, r.plan, r.events, r.error)
            if (r.item != null && key != lastKept) { lastKept = key; container.keepPlaybackLog(r) }
        }
    }

    fun togglePlay() {
        if (player.state.value.paused) player.play() else player.pause()
        _paused.value = !_paused.value
    }

    /** Plays on (a media key, the system's overlay). */
    fun play() {
        player.play()
        _paused.value = false
    }

    /** Pauses (the sleep timer). */
    fun pause() {
        player.pause()
        _paused.value = true
    }

    fun setSpeed(rate: Float) {
        _speed.value = rate
        player.setSpeed(rate.toDouble())
    }

    fun setVolume(volume: Int) {
        val v = volume.coerceIn(0, 130)
        _volume.value = v
        player.setVolume(v)
        if (_muted.value && v > 0) setMuted(false)
    }

    fun setMuted(muted: Boolean) {
        _muted.value = muted
        player.setMuted(muted)
    }

    fun setAudioDelay(ms: Int) {
        _audioDelayMs.value = ms
        player.setAudioDelay(ms)
    }

    /**
     * After More → Find subtitles had the server download one: the server's subtitle list read again
     * and playing carries on from here with the new subtitle in [language] (or the first new one),
     * the audio and version as they were (a new play session, as a track change makes).
     */
    fun reloadWithNewSubtitle(language: String?) {
        val p = _plan.value ?: return
        val before = p.source.streams.filter { it.kind == StreamKind.SUBTITLE }.map { it.index }.toSet()
        val at = currentMs()
        scope.launch {
            val source = runCatching { server.mediaSource(p.itemId) }.getOrNull()
            val added = source?.streams?.filter { it.kind == StreamKind.SUBTITLE && it.index !in before }
                ?.let { list -> list.firstOrNull { it.language.equals(language, ignoreCase = true) } ?: list.firstOrNull() }
            runCatching { play(p.itemId, at, p.audioIndex, added?.index ?: p.subtitleIndex) }
                .onFailure { showNotice(getString(Res.string.desktop_player_session_subtitles_failed, it.said() ?: getString(Res.string.desktop_player_session_no_response))) }
        }
    }

    fun setSubtitleDelay(ms: Int) {
        _subtitleDelayMs.value = ms
        player.setSubtitleDelay(ms)
    }

    /** Volume commands from other apps (the phone as a remote). */
    fun adjustVolume(command: String) {
        when (command) {
            "VolumeUp" -> setVolume(_volume.value + 5)
            "VolumeDown" -> setVolume(_volume.value - 5)
            "Mute" -> setMuted(true)
            "Unmute" -> setMuted(false)
            "ToggleMute" -> setMuted(!_muted.value)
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
            if (_secondInScript.value != null) applySubtitles()
            return
        }
        val label = p.source.trackName(index)
        secondJob = scope.launch {
            runCatching {
                val local = p.externalSubtitles.firstOrNull { it.streamIndex == index }
                    ?.takeIf { !it.url.startsWith("http") && (it.mimeType.contains("subrip", true) || it.mimeType.contains("vtt", true)) }
                val text = if (local != null) {
                    java.io.File(local.url).readText()
                } else {
                    io.ktor.client.HttpClient(container.platform.serverEngine()).use { http ->
                        http.get(server.subtitleFileUrl(p.itemId, p.source, index, "srt")) {
                            headers.append("Authorization", server.authorizationHeader())
                        }.bodyAsText()
                    }
                }
                _second.value = Second(index, label, dev.raven.core.playback.SecondSubtitles.parse(text))
                // In a smart look, drawn in the script with the main subtitles.
                applySubtitles()
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
    }

    /** Picks a track: remembered for the show (or title), switched in mpv, or the stream restarts from here with it. */
    /** Info's Fix: what the server does with this play and why, in plain words, with fixes (as the phone's). */
    suspend fun diagnosis(caps: dev.raven.core.playback.DeviceCapabilities): dev.raven.core.playback.PlaybackDiagnosis? {
        val p = _plan.value ?: return null
        if (download != null) return null
        return dev.raven.core.playback.PlaybackDoctor.diagnose(
            p, caps, container.playbackSettings.current(),
            forcedTranscode = convertedAfterFailure, quality = travel.quality.value, converted = converted,
        )
    }

    /**
     * Info's Path: every decision from the file to what left this PC (the file, what Raven asked
     * for, what the server did, mpv's decoder and sound), marked where it differs from the prediction;
     * after a test play with how [smoothness] went too.
     */
    suspend fun trail(caps: dev.raven.core.playback.DeviceCapabilities, smoothness: dev.raven.core.playback.Smoothness? = null): dev.raven.core.playback.PlaybackTrail? {
        val p = _plan.value ?: return null
        val s = container.playbackSettings.current()
        val prediction = kotlinx.coroutines.withContext(Dispatchers.Default) {
            runCatching { dev.raven.core.jellyfin.ProfileCheck.predict(caps, s, p.source, p.audioIndex, p.subtitleIndex.takeIf { it >= 0 }, p.itemId) }.getOrNull()
        }
        val decoding = player.decoding()
        val display = dev.raven.mobile.platform.readDisplaySeen(emptySet())
        val hz = display?.hz?.takeIf { it > 0 }?.let(DesktopRefresh::rateOf)
        val audio = p.source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == p.audioIndex } ?: p.source.streams.firstOrNull { it.kind == StreamKind.AUDIO }
        val subtitle = p.source.streams.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == p.subtitleIndex }
        val drawn = subtitle?.let { s ->
            val codec = s.codec?.uppercase() ?: "?"
            when {
                s.delivery == dev.raven.core.model.SubtitleDelivery.ENCODE -> dev.raven.core.words.words("subdraw_burned")
                dev.raven.core.playback.isPlainTextSubtitle(s.codec) || dev.raven.core.playback.isStyledSubtitle(s.codec) -> dev.raven.core.words.words("subdraw_mpv", codec)
                else -> dev.raven.core.words.words("subdraw_picture", codec)
            }
        }
        val name = _item.value?.let { i ->
            if (i.kind == dev.raven.core.model.ItemKind.EPISODE) listOfNotNull(i.seriesName, "S${i.seasonNumber ?: "?"} E${i.indexNumber ?: "?"}").joinToString(" · ")
            else i.name + (i.productionYear?.let { " ($it)" } ?: "")
        } ?: p.itemId
        return dev.raven.core.playback.PlaybackTrail.build(
            dev.raven.core.playback.TrailInput(
                title = name, source = p.source, plan = p, caps = caps, settings = s, prediction = prediction,
                video = decoding.trailVideo(display, hz, drawn),
                audio = decoding.trailAudio(audio?.codec, audio?.channels, _soundProcessing.value),
                arrivedAudioCodec = decoding.audioCodec,
                videoDecodedBy = dev.raven.core.playback.Decoders.mpvPicture(decoding, getString(Res.string.desktop_player_session_graphics_card)),
                audioDecodedBy = dev.raven.core.playback.Decoders.mpvSound(decoding),
                displayHzBefore = refresh.before ?: hz,
                serverReport = serverReport.value,
                smoothness = smoothness,
            ),
        )
    }

    /** Applies a fix from [diagnosis] and plays on from here as it says (as the phone's). */
    fun applyFix(fix: dev.raven.core.playback.PlaybackFix) {
        val p = _plan.value ?: return
        val item = _item.value ?: return
        val at = currentMs()
        when (fix) {
            is dev.raven.core.playback.PlaybackFix.UseAudio -> selectTrack(StreamKind.AUDIO, fix.index)
            is dev.raven.core.playback.PlaybackFix.UseSubtitle -> selectTrack(StreamKind.SUBTITLE, fix.index)
            else -> scope.launch {
                runCatching {
                    when (fix) {
                        is dev.raven.core.playback.PlaybackFix.UseVersion -> {
                            dev.raven.android.playback.VersionChoices.set(item.id, fix.versionId)
                            play(item.id, at, null, null)
                        }
                        is dev.raven.core.playback.PlaybackFix.Convert -> { convertedAfterFailure = true; play(item.id, at, p.audioIndex, p.subtitleIndex, forceTranscode = true) }
                        is dev.raven.core.playback.PlaybackFix.PlayOriginal -> { convertedAfterFailure = false; converted = emptySet(); play(item.id, at, p.audioIndex, p.subtitleIndex) }
                        is dev.raven.core.playback.PlaybackFix.ConvertPart -> { converted = converted + fix.codec; play(item.id, at, p.audioIndex, p.subtitleIndex) }
                        is dev.raven.core.playback.PlaybackFix.Change -> {
                            container.playbackSettings.update(fix.change::apply)
                            play(item.id, at, p.audioIndex, p.subtitleIndex, forceTranscode = convertedAfterFailure)
                        }
                        // Retry, Resync and anything new: the same way again from here.
                        else -> play(item.id, at, p.audioIndex, p.subtitleIndex, forceTranscode = convertedAfterFailure)
                    }
                }.onFailure { showNotice(getString(Res.string.desktop_player_session_fix_failed, it.said() ?: getString(Res.string.desktop_player_session_no_response))) }
            }
        }
    }

    override fun selectTrack(kind: StreamKind, index: Int) {
        val item = _item.value ?: return
        val p = _plan.value ?: return
        scope.launch {
            if (download == null) tracks?.let { setup -> tracks = runCatching { container.pickTrack(item, setup, kind, index) }.getOrNull() ?: setup }
            val audio = if (kind == StreamKind.AUDIO) index else p.audioIndex
            val subtitle = if (kind == StreamKind.SUBTITLE) index else p.subtitleIndex
            // mpv has the file's own tracks (and the subtitle files it added) at hand: switch without restarting.
            val inPlace = p.method == PlayMethod.DIRECT_PLAY || download != null ||
                (kind == StreamKind.SUBTITLE && (index < 0 || p.externalSubtitles.any { it.streamIndex == index }))
            if (inPlace) {
                if (kind == StreamKind.AUDIO) MpvTracks.audioId(p, index)?.let(player::setAudio) else player.setSubtitle(MpvTracks.subtitleId(p, index))
                _plan.value = p.copy(audioIndex = audio, subtitleIndex = subtitle)
                if (kind == StreamKind.SUBTITLE) applySubtitles()
                if (reported && download == null) runCatching { server.reportProgress(_plan.value!!, currentMs(), isPaused = isPaused) }
                return@launch
            }
            runCatching { play(item.id, currentMs(), audio, subtitle) }.onFailure { _error.value = getString(Res.string.desktop_player_session_track_failed, it.said().toString()) }
        }
    }

    override fun nowPlaying(): dev.raven.android.remote.NowPlaying? {
        val item = _item.value ?: return null
        return dev.raven.android.remote.NowPlaying(item, !_paused.value, _positionMs.value, _durationMs.value)
    }

    /** The wind-down: lower than the chosen volume, which comes back with the next title. */
    override fun quieter(fraction: Float) {
        player.setVolume((_volume.value * fraction.coerceIn(0f, 1f)).toInt())
    }

    override fun handleRemote(command: String, seekMs: Long?) {
        when (command) {
            "Pause", "Stop" -> pause()
            "Unpause" -> { player.play(); _paused.value = false }
            "PlayPause" -> togglePlay()
            "Seek" -> seekMs?.let(::seekTo)
        }
    }

    fun release() {
        logKeeper?.cancel()
        if (keepsLog) kotlinx.coroutines.runBlocking { runCatching { report() }.getOrNull() }?.takeIf { it.item != null }?.let(container::keepPlaybackLog)
        if (download != null) {
            // Outlives the screen: the last position is saved after the player's gone.
            val at = currentMs()
            val d = download!!
            // Past the credits counts as watched, as when it plays to the end (PlaybackMoments.watchedAtMs).
            val ended = _ended.value || dev.raven.core.playback.PlaybackMoments.stopAtMs(at, _durationMs.value, _segments.value) != at
            val c = counts
            kotlinx.coroutines.MainScope().launch { runCatching { container.downloads.recordPlayback(d.itemId, at, _durationMs.value, ended, c) } }
        } else if (reported) _plan.value?.let { server.reportStopped(it, dev.raven.core.playback.PlaybackMoments.stopAtMs(currentMs(), _durationMs.value, _segments.value)) }
        channelMeter.listening = false
        player.release()
        refresh.restore()
        scope.cancel()
    }

    private companion object {
        const val LOG_KEEP_MS = 10_000L
    }
}
