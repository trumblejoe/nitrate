package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import dev.nitrate.tv.ui.components.fadingEdges

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.playback.DeviceProbe
import dev.nitrate.android.playback.assSubtitles
import dev.nitrate.tv.ui.player.findActivity
import dev.nitrate.core.playback.ClipKind
import dev.nitrate.core.playback.ClipResult
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.Outcome
import dev.nitrate.android.storage.PlaybackSettingsStore
import dev.nitrate.core.playback.PlaybackTest
import dev.nitrate.core.playback.Suggestion
import dev.nitrate.core.playback.TestClip
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val PagePadding = 58.dp
private const val CLIP_TIMEOUT_MS = 12_000L

/** The Companion's heavy clip (about 28 MB) is fetched as it plays. */
private const val SERVER_CLIP_TIMEOUT_MS = 60_000L

/** More than this share of frames dropped means the decoder can't keep up in real time. */
private const val MAX_DROPPED_SHARE = 0.3

/**
 * Plays each bundled clip and records what really happens, next to what the TV claims.
 * The two often differ: decoders that list a format but fail on it, or work but aren't listed.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlaybackTestScreen(
    store: PlaybackSettingsStore,
    capabilities: DeviceCapabilities,
    /** The server, for the Companion's heavy profile 7 clip (null: bundled clips only). */
    server: dev.nitrate.core.MediaServer? = null,
    /** Start at once (the Checkup's Run what's due); [onlyNew]: just the clips an update added. */
    start: Boolean = false,
    onlyNew: Boolean = false,
) {
    val context = LocalContext.current
    // Profile 7 clips are opened the way real files are (DolbyVisionProfile7), converted or as their base layer.
    val profile7Way = remember { java.util.concurrent.atomic.AtomicReference(dev.nitrate.core.playback.Profile7Playback.AS_PROFILE_8) }
    var decoder by remember { mutableStateOf<String?>(null) }
    // HDR clips on a screen without that HDR are asked for as SDR, as playback asks: whether the decoder did (ToneMapping).
    val toneMapped = remember { java.util.concurrent.atomic.AtomicReference<Boolean?>(null) }
    val settingsNow = remember { java.util.concurrent.atomic.AtomicReference(dev.nitrate.core.playback.PlaybackSettings()) }
    // How the last clip's sound went out: untouched (bitstream) or decoded.
    var audioEncoding by remember { mutableStateOf<Int?>(null) }
    // The decoded sound, channel by channel, for the 5.1 walks (ChannelPlacement).
    val tap = remember { dev.nitrate.android.playback.ChannelLevelTap() }
    // A "decoded here" clip: its sound isn't passed through, as a Sound choice has it (TestClip.decodedHere).
    val decodeNow = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    // How a profile 7 file really opened (converted, base layer, as it is), as the extractor says.
    val profile7Used = remember { java.util.concurrent.atomic.AtomicReference<dev.nitrate.core.playback.Profile7Playback?>(null) }
    // The preview, for the subtitle kinds: whether a line really reached the screen.
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    val player = remember {
        // Bundled clips from the app, the heavy one from the Companion (signed in, like playback).
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(server?.let { mapOf("Authorization" to it.authorizationHeader()) }.orEmpty())
        ExoPlayer.Builder(context)
            // Same fallback as real playback, so results match what playback would do.
            .setRenderersFactory(object : DefaultRenderersFactory(context) {
                // Opus with more than two channels to Nitrate's FFmpeg first, as playback has it (MultichannelOpusRenderer).
                override fun buildAudioRenderers(
                    context: android.content.Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                    enableDecoderFallback: Boolean, audioSink: androidx.media3.exoplayer.audio.AudioSink, eventHandler: android.os.Handler,
                    eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
                ) {
                    super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
                    // The device's decoders asked for every channel, as playback asks (NitrateAudioRenderer).
                    dev.nitrate.android.playback.NitrateAudioRenderer.replaceIn(
                        out, context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink,
                        nightOn = { false }, onLoudness = {}, onDecoded = {},
                    )
                    out.add(0, dev.nitrate.ffmpeg.MultichannelOpusRenderer(eventHandler, eventListener, audioSink))
                }

                // The tap hears decoded sound unchanged on its way out; "decoded here" clips are never passed through.
                override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
                    dev.nitrate.android.playback.ChoosingAudioSink(
                        androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(tap))
                            .setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build(),
                        decode = { f -> decodeNow.get() && f.sampleMimeType != androidx.media3.common.MimeTypes.AUDIO_RAW },
                        coreOnly = { false },
                    )

                override fun buildVideoRenderers(
                    context: android.content.Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                    enableDecoderFallback: Boolean, eventHandler: android.os.Handler, eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                    allowedVideoJoiningTimeMs: Long, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
                ) {
                    super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
                    dev.nitrate.android.playback.ToneMappingVideoRenderer.replaceIn(
                        out, context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs,
                        wantSdr = { t -> !dev.nitrate.core.playback.ToneMapping.screenShows(capabilities, settingsNow.get(), t) },
                        onToneMapped = { toneMapped.set(it) },
                    )
                }
            }.setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    androidx.media3.datasource.DefaultDataSource.Factory(context, http),
                    dev.nitrate.android.playback.DolbyVisionProfile7({ profile7Way.get() }, onProfile7 = { profile7Used.set(it) }),
                ),
            )
            .build()
            .apply {
                volume = 0.3f
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        decoder = name
                    }
                    override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        if (decoder == null) decoder = name
                    }
                    override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                        audioEncoding = config.encoding
                    }
                })
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    val results = remember { mutableStateListOf<ClipResult>() }
    // The profile 7 clips this run (with the Companion's heavy one when it has it).
    // A device that reports a profile 7 decoder also plays each clip as Dolby Vision 7.
    val native = 7 in capabilities.dolbyVisionProfiles
    var profile7List by remember { mutableStateOf(PlaybackTest.profile7Clips(heavy = false, native = native)) }
    // A stretch of the library's hardest file of each format decoded only in software here (with the Companion).
    var libraryList by remember { mutableStateOf<List<TestClip>>(emptyList()) }
    // The library's own HE-AAC and profile 7 files, when it has them (no free encoder makes either).
    var ownFiles by remember { mutableStateOf<List<TestClip>>(emptyList()) }
    // A profile 7 clip that showed frames, looping in the preview while the user says whether there's a picture
    // (frames can be decoded and still be black, as a FEL film was on a MediaTek box).
    var asking by remember { mutableStateOf<TestClip?>(null) }
    var answer by remember { mutableStateOf<kotlinx.coroutines.CompletableDeferred<dev.nitrate.core.playback.Answer>?>(null) }
    val stopFocus = remember { FocusRequester() }
    val passthrough = remember { mutableMapOf<String, Boolean>() }
    var refresh by remember { mutableStateOf<dev.nitrate.core.playback.RefreshCheck?>(null) }
    var testingRefresh by remember { mutableStateOf(false) }
    val saved by store.settings.collectAsState(initial = null)
    LaunchedEffect(saved) { saved?.let(settingsNow::set) }
    val activity = remember(context) { context.findActivity() }
    var running by remember { mutableStateOf<TestClip?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var applied by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val startFocus = remember { FocusRequester() }
    // Start takes focus once it's placed (asked a few times: the list lays out a beat later).
    var startFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(10) {
            kotlinx.coroutines.delay(60)
            runCatching { startFocus.requestFocus() }
            if (startFocused) return@LaunchedEffect
        }
    }

    // Picture & Sound as they are before this sitting, for the Checkup's Undo.
    LaunchedEffect(Unit) { store.beforeCheck(dev.nitrate.core.setup.CheckupPart.PLAYBACK_TEST.id, System.currentTimeMillis()) }

    /** The library's own HE-AAC and profile 7 files (the Companion's format index), each played as real playback would here. */
    suspend fun ownFilesNow(): List<TestClip> {
        val s = server ?: return emptyList()
        val heAac = runCatching { s.soundFiles(listOf(PlaybackTest.HE_AAC)) }.getOrDefault(emptyList()).firstOrNull { it.codec == PlaybackTest.HE_AAC }
        val p7 = runCatching { s.heaviestFiles(listOf(PlaybackTest.PROFILE_7)) }.getOrDefault(emptyList()).firstOrNull { it.codec == PlaybackTest.PROFILE_7 }
        val way = runCatching { dev.nitrate.core.playback.CapabilityRules.profile7(capabilities, store.current()) }.getOrDefault(dev.nitrate.core.playback.Profile7Playback.BASE_LAYER)
        return listOfNotNull(heAac?.let(PlaybackTest::heAacSample), p7?.let { PlaybackTest.profile7Sample(it, way) })
    }

    /** Plays [clip] as the test does: its picture question for profile 7, its channels for a walk, its lines for subtitles. */
    suspend fun playOne(clip: TestClip): ClipResult {
        running = clip
        decoder = null
        audioEncoding = null
        toneMapped.set(null)
        profile7Used.set(null)
        tap.clear()
        decodeNow.set(clip.decodedHere)
        clip.profile7?.let(profile7Way::set)
        if (clip.kind == ClipKind.SUBTITLE) return player.runSubtitleClip(clip, context, playerView)
        val uri = clip.fromServer?.let { id -> server?.checkClipUrl(id) }
            ?: clip.fromLibrary?.let { id -> server?.videoFileUrl(id) } ?: clip.uri
        var result = player.runClip(clip, uri, context) { decoder }.copy(toneMapped = toneMapped.get())
        if (clip.kind == ClipKind.AUDIO && result.ok && audioEncoding in PCM_ENCODINGS) {
            val channels = tap.channels.takeIf { it > 0 }
            result = result.copy(channels = channels, placement = if (clip.channels > 2) dev.nitrate.core.playback.ChannelPlacement.judge(tap.levels()) else null)
            if (clip.channels > 2) result = result.copy(detail = listOf(result.detail, dev.nitrate.core.playback.ChannelPlacement.words(result.placement, channels, inSentence = true)).joined(dev.nitrate.core.words.words("words_semicolon")))
            // Decoded here: whether every channel came through (a folded-down one says how many did).
            if (clip.decodedHere && channels != null && channels < PlaybackTest.SURROUND_CHANNELS) {
                result = result.copy(detail = listOf(result.detail, dev.nitrate.core.playback.ChannelPlacement.words(null, channels, inSentence = true)).joined(dev.nitrate.core.words.words("words_semicolon")))
            }
        }
        if (clip.profile7 != null && result.outcome != Outcome.FAILED) {
            val waiting = kotlinx.coroutines.CompletableDeferred<dev.nitrate.core.playback.Answer>()
            answer = waiting
            player.repeatMode = Player.REPEAT_MODE_ONE
            player.seekTo(0)
            player.play()
            asking = clip
            val said = try { waiting.await() } finally {
                asking = null
                answer = null
                player.repeatMode = Player.REPEAT_MODE_OFF
            }
            result = sawPicture(context, result, said)
            runCatching { stopFocus.requestFocus() }
        }
        // Your own profile 7 file: how it really played (shown without a Dolby Vision decoder, it was its base layer).
        if (clip.fromLibrary != null && clip.profile7 != null) {
            val way = if (result.outcome == Outcome.FALLBACK) dev.nitrate.core.playback.Profile7Playback.BASE_LAYER else profile7Used.get() ?: clip.profile7
            result = result.copy(profile7 = way)
        }
        if (clip.kind == ClipKind.AUDIO && result.ok) audioEncoding?.let { passthrough[clip.key] = it !in PCM_ENCODINGS }
        return result
    }

    fun checked(r: ClipResult) = dev.nitrate.core.playback.CheckedClip(
        r.outcome, r.decoder, passthrough[r.clip.key], r.framesRendered, r.framesDropped, r.toneMapped,
        channels = r.channels, placement = r.placement, drawer = r.drawer, profile7 = r.profile7,
        detail = r.detail.takeIf { r.clip.kind == ClipKind.SUBTITLE || r.clip.channels > 2 || r.clip.decodedHere || r.clip.fromLibrary != null },
    )

    /** The whole test, or (an update added formats) only [only]'s clips, kept beside the earlier results. */
    fun runAll(only: Set<String>? = null) {
        job?.cancel()
        results.clear()
        job = scope.launch {
            passthrough.clear()
            refresh = null
            if (only != null) {
                // With them, the library's own HE-AAC and profile 7 files not tried here yet.
                val kept = store.current().deviceCheck?.clips.orEmpty()
                ownFiles = ownFilesNow().filter { it.key !in kept }
                // Formats the library gained since (a 4:2:2 show added): their hardest files.
                val newLibrary = only.filter { it.startsWith(PlaybackTest.libraryKey("")) }.map { it.removePrefix(PlaybackTest.libraryKey("")) }
                libraryList = if (newLibrary.isEmpty()) emptyList() else runCatching { server?.heaviestFiles(newLibrary).orEmpty() }.getOrDefault(emptyList())
                    .filter { it.codec in newLibrary && PlaybackTest.worthSampling(capabilities, it) && server?.videoFileUrl(it.itemId) != null }.map(PlaybackTest::librarySample)
                for (clip in PlaybackTest.CLIPS.filter { it.key in only } + libraryList + ownFiles) results += playOne(clip)
                running = null
                player.stop()
                store.update { s ->
                    val old = s.deviceCheck ?: return@update s
                    s.copy(deviceCheck = old.copy(clips = old.clips + results.associate { r -> r.clip.key to checked(r) }))
                }
                return@launch
            }

            // The profile 7 clips after the rest; the heavy one only when the Companion has it.
            val heavy = runCatching { server?.checkClips().orEmpty().any { it.id == PlaybackTest.HEAVY_FEL_CLIP } }.getOrDefault(false)
            profile7List = PlaybackTest.profile7Clips(heavy, native)
            // The library's hardest file of each format decoded only in software, and of hardware ones near their limits.
            // With the kinds of a codec decoded in software here (10-bit, 4:2:2 H.264), timed apart from it.
            val heaviest = runCatching { server?.heaviestFiles(PlaybackTest.sampleCodecs(capabilities, store.current())) }.getOrNull()
            heaviest?.let { files -> store.update { it.copy(libraryFormats = PlaybackTest.libraryFormats(capabilities, files)) } }
            libraryList = heaviest.orEmpty()
                .filter { PlaybackTest.worthSampling(capabilities, it) && server?.videoFileUrl(it.itemId) != null }.map(PlaybackTest::librarySample)
            ownFiles = ownFilesNow()
            for (clip in PlaybackTest.CLIPS + libraryList + ownFiles + profile7List) results += playOne(clip)
            running = null
            player.stop()
            // One real refresh-rate switch: how long it takes, and whether surround passthrough comes back.
            activity?.let { a ->
                testingRefresh = true
                refresh = runCatching { dev.nitrate.tv.ui.player.refreshCheck(a) }.getOrNull()
                testingRefresh = false
            }
            // Kept, so How it plays and the playback overview can say what's confirmed here.
            store.update { s ->
                s.copy(deviceCheck = dev.nitrate.core.playback.DeviceCheck(
                    atMs = System.currentTimeMillis(),
                    model = capabilities.model,
                    clips = results.associate { r -> r.clip.key to checked(r) },
                    refresh = refresh,
                    // What only the TV & receiver check and the sound timing check found stays.
                    seen = s.deviceCheck?.seen.orEmpty(),
                    sound = s.deviceCheck?.sound.orEmpty(),
                    system = dev.nitrate.android.playback.DeviceProbe.systemBuild(),
                ))
            }
        }
    }

    // From the Checkup's Run what's due: under way at once.
    LaunchedEffect(Unit) {
        if (start) {
            val new = dev.nitrate.core.setup.Checkup.newPlaybackClips(store.current(), capabilities)
            runAll(if (onlyNew && new.isNotEmpty()) new.toSet() else null)
        }
    }

    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    LaunchedEffect(results.size, running, applied) {
        suggestions = if (running == null && results.isNotEmpty()) {
            PlaybackTest.suggestions(results.toList(), capabilities, store.current())
        } else {
            emptyList()
        }
    }

    Row(Modifier.fillMaxSize().padding(start = PagePadding, end = 32.dp, top = 32.dp)) {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.weight(1f).fillMaxHeight().fadingEdges(listState), state = listState, contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp)) {
            item {
                Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.playback_test_title), style = MaterialTheme.typography.headlineMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { runAll() }, enabled = running == null, modifier = Modifier.focusRequester(startFocus).onFocusChanged { startFocused = it.isFocused }) {
                            Text(if (results.isEmpty()) stringResource(R.string.playback_test_start) else stringResource(R.string.playback_test_run_again))
                        }
                        // An update added formats: just those, the rest kept.
                        val new = saved?.takeIf { it.deviceCheck?.clips?.isNotEmpty() == true }?.let { dev.nitrate.core.setup.Checkup.newPlaybackClips(it, capabilities) }.orEmpty()
                        if (new.isNotEmpty() && running == null) OutlinedButton(onClick = { runAll(new.toSet()) }) { Text(stringResource(R.string.playback_test_new_only, new.size)) }
                        if (running != null) OutlinedButton(onClick = { job?.cancel(); running = null; player.stop() }, modifier = Modifier.focusRequester(stopFocus)) { Text(stringResource(R.string.playback_test_stop)) }
                    }
                }
            }

            if (suggestions.isNotEmpty()) {
                item {
                    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.playback_test_suggested), style = MaterialTheme.typography.titleLarge)
                        for (s in suggestions) Text("• ${s.description.text()}", style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = {
                            scope.launch {
                                store.update { current -> suggestions.fold(current) { acc, s -> s.apply(acc) } }
                                applied++
                            }
                        }) { Text(stringResource(R.string.playback_test_apply)) }
                    }
                }
            } else if (running == null && results.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.playback_test_no_changes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }

            item(key = "refresh") {
                val shown = refresh ?: saved?.deviceCheck?.refresh.takeIf { results.isEmpty() }
                ListItem(
                    selected = false, onClick = {},
                    headlineContent = { Text(stringResource(R.string.playback_test_refresh_title)) },
                    supportingContent = {
                        Text(when {
                            testingRefresh -> stringResource(R.string.playback_test_refresh_testing)
                            shown == null -> stringResource(R.string.playback_test_not_tested)
                            else -> refreshText(context, shown)
                        }, style = MaterialTheme.typography.bodySmall)
                    },
                )
            }
            saved?.deviceCheck?.takeIf { running == null && !testingRefresh }?.let { check ->
                item(key = "saved") {
                    Text(
                        stringResource(R.string.playback_test_saved, java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(check.atMs))),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            items(PlaybackTest.CLIPS, key = { it.key }) { clip ->
                ResultRow(clip, results.firstOrNull { it.clip == clip }, clip.claimed(capabilities), clip == running)
            }
            // The library's hardest file of each format decoded only in software, and of hardware ones near their limits, timed as a real watch.
            val software = PlaybackTest.softwareOnly(capabilities) + dev.nitrate.core.playback.DecodeGroups.here(capabilities, saved ?: dev.nitrate.core.playback.PlaybackSettings())
            if (software.isNotEmpty() || libraryList.isNotEmpty()) item(key = "library") {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.playback_test_hardest_files), style = MaterialTheme.typography.titleMedium)
                    Text(
                        software.takeIf { it.isNotEmpty() }?.joinToString { dev.nitrate.core.playback.DecodeGroups.label(it) }?.let { stringResource(R.string.playback_test_hardest_software, it) }
                            ?: stringResource(R.string.playback_test_hardest_hardware),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    saved?.deviceCheck?.takeIf { libraryList.isEmpty() }?.let { check ->
                        PlaybackTest.sampleCodecs(capabilities, saved ?: dev.nitrate.core.playback.PlaybackSettings()).mapNotNull { c -> check.clips[PlaybackTest.libraryKey(c)]?.let { c to it } }.forEach { (c, r) ->
                            Text(if (r.shown + r.dropped > 0) stringResource(R.string.playback_test_library_result_dropped, dev.nitrate.core.playback.DecodeGroups.label(c), r.outcome.label, r.dropped, r.shown + r.dropped) else stringResource(R.string.playback_test_library_result, dev.nitrate.core.playback.DecodeGroups.label(c), r.outcome.label),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            items(libraryList, key = { it.key }) { clip ->
                ResultRow(clip, results.firstOrNull { it.clip == clip }, clip.claimed(capabilities), clip == running)
            }
            // HE-AAC and Dolby Vision profile 7 have no free encoder, so they're tried on the library's own files, when it has some.
            item(key = "own-files") {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.playback_test_own_files), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.playback_test_own_files_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    saved?.deviceCheck?.takeIf { ownFiles.isEmpty() }?.let { check ->
                        PlaybackTest.LIBRARY_ONLY.mapNotNull { PlaybackTest.libraryOnly(check, it) }.forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            items(ownFiles, key = { it.key }) { clip ->
                ResultRow(clip, results.firstOrNull { it.clip == clip }, clip.claimed(capabilities), clip == running)
            }
            // Profile 7: each kind both ways; what they find chooses how profile 7 plays here, by itself.
            item(key = "profile7") {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.playback_test_profile7), style = MaterialTheme.typography.titleMedium)
                }
            }
            items(profile7List, key = { it.key }) { clip ->
                ResultRow(clip, results.firstOrNull { it.clip == clip }, clip.claimed(capabilities), clip == running)
            }
        }

        // Live preview of the clip being tested.
        Column(Modifier.width(420.dp).padding(start = 24.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                AndroidView(
                    factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false }.also { playerView = it } },
                    modifier = Modifier.fillMaxSize(),
                )
                running?.let {
                    Text(it.label, color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                }
            }
            decoder?.let {
                Text(stringResource(R.string.playback_test_decoder, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            asking?.let { clip -> PictureQuestion(clip) { said -> answer?.complete(said) } }
        }
    }
}

/** A profile 7 clip's result after the user said whether the preview showed a picture. */
internal fun sawPicture(context: android.content.Context, result: ClipResult, said: dev.nitrate.core.playback.Answer): ClipResult = when (said) {
    dev.nitrate.core.playback.Answer.NO -> result.copy(outcome = Outcome.FAILED, detail = dev.nitrate.core.words.words("ptd_saw_black", result.detail))
    dev.nitrate.core.playback.Answer.YES -> result.copy(detail = dev.nitrate.core.words.words("ptd_saw_picture", result.detail))
    dev.nitrate.core.playback.Answer.UNSURE -> result.copy(detail = dev.nitrate.core.words.words("ptd_saw_unsure", result.detail))
}

/**
 * Asked after a profile 7 clip that showed frames, while it loops in the preview: decoders can turn
 * out frames that are all black, which only someone looking can tell. Takes focus as it appears.
 */
@Composable
internal fun PictureQuestion(clip: TestClip, onAnswer: (dev.nitrate.core.playback.Answer) -> Unit) {
    val yes = remember { FocusRequester() }
    LaunchedEffect(clip) {
        repeat(10) {
            runCatching { yes.requestFocus() }
            kotlinx.coroutines.delay(60)
        }
    }
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.playback_test_picture_question), style = MaterialTheme.typography.titleMedium)
        Text(
            clip.shown.text(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onAnswer(dev.nitrate.core.playback.Answer.YES) }, modifier = Modifier.focusRequester(yes)) { Text(stringResource(R.string.playback_test_picture_yes)) }
            OutlinedButton(onClick = { onAnswer(dev.nitrate.core.playback.Answer.NO) }) { Text(stringResource(R.string.playback_test_picture_no)) }
            OutlinedButton(onClick = { onAnswer(dev.nitrate.core.playback.Answer.UNSURE) }) { Text(stringResource(R.string.playback_test_picture_unsure)) }
        }
    }
}

/** Media3's decoded (PCM) sound encodings; anything else went out untouched. */
private val PCM_ENCODINGS = setOf(
    androidx.media3.common.C.ENCODING_PCM_16BIT, androidx.media3.common.C.ENCODING_PCM_FLOAT, androidx.media3.common.C.ENCODING_PCM_24BIT,
    androidx.media3.common.C.ENCODING_PCM_32BIT, androidx.media3.common.C.ENCODING_PCM_8BIT,
)

/** The refresh-rate test in words. */
internal fun refreshText(context: android.content.Context, r: dev.nitrate.core.playback.RefreshCheck): String {
    fun hz(v: Float) = "%.3f".format(v).trimEnd('0').trimEnd('.')
    if (r.fromHz == r.toHz) return context.getString(R.string.playback_test_refresh_no_film_rate, hz(r.fromHz))
    if (!r.switched) return if (dev.nitrate.tv.ui.player.isFireTv()) context.getString(R.string.playback_test_refresh_stayed_fire_tv, hz(r.toHz), hz(r.fromHz)) else context.getString(R.string.playback_test_refresh_stayed, hz(r.toHz), hz(r.fromHz))
    val black = r.blackMs?.let { context.getString(R.string.playback_test_refresh_black_about, it / 1000.0) } ?: context.getString(R.string.playback_test_refresh_black_moment)
    val back = r.surroundBackMs
    val surround = when {
        r.surroundBefore.isEmpty() -> context.getString(R.string.playback_test_refresh_no_surround)
        back != null -> context.getString(R.string.playback_test_refresh_surround_back, back / 1000.0)
        else -> context.getString(R.string.playback_test_refresh_surround_lost)
    }
    return context.getString(R.string.playback_test_refresh_result, hz(r.fromHz), hz(r.toHz), black, surround)
}

@Composable
private fun ResultRow(clip: TestClip, result: ClipResult?, claimed: Boolean, active: Boolean) {
    val mismatch = result != null && claimed != result.ok && clip.kind != ClipKind.SUBTITLE
    ListItem(
        selected = active,
        onClick = {},
        headlineContent = { Text(clip.shown.text()) },
        supportingContent = {
            Column {
                if (clip.kind != ClipKind.SUBTITLE) Text(if (claimed) stringResource(R.string.playback_test_reports_supported) else stringResource(R.string.playback_test_reports_unsupported), style = MaterialTheme.typography.bodySmall)
                result?.let {
                    val decoderNote = it.decoder?.let { d -> " · " + if (it.softwareDecoder) stringResource(R.string.playback_test_decoder_software, d) else d }.orEmpty() +
                        when (it.toneMapped) { true -> " · " + stringResource(R.string.playback_test_tone_mapped); false -> " · " + stringResource(R.string.playback_test_not_tone_mapped); null -> "" }
                    Text(it.detail.text() + decoderNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (mismatch) {
                    Text(
                        if (claimed) stringResource(R.string.playback_test_mismatch_claimed) else stringResource(R.string.playback_test_mismatch_unclaimed),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (claimed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        },
        trailingContent = {
            Text(
                when {
                    active -> stringResource(R.string.playback_test_testing)
                    result == null -> "–"
                    else -> result.outcome.label.text()
                },
                color = when (result?.outcome) {
                    Outcome.PASSED -> MaterialTheme.colorScheme.primary
                    Outcome.FALLBACK -> MaterialTheme.colorScheme.secondary
                    Outcome.SLOW, Outcome.FAILED -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
    )
}

/** Plays one clip to the end (or failure/timeout) and grades it. */
@OptIn(UnstableApi::class)
private suspend fun ExoPlayer.runClip(clip: TestClip, uri: String, context: android.content.Context, decoderName: () -> String?): ClipResult {
    stop()
    clearMediaItems()
    // A library file's sound alone (its HE-AAC test) leaves its picture out, so only the sound is tried.
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, clip.kind == ClipKind.AUDIO && clip.fromLibrary != null)
        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
    setMediaItem(
        if (clip.fromLibrary == null) MediaItem.fromUri(uri) else MediaItem.Builder().setUri(uri)
            // A stretch of a real film: from a third of the way in, for 20 seconds (its sound alone, 15).
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.startMs)
                    .setEndPositionMs(clip.startMs + if (clip.kind == ClipKind.AUDIO) PlaybackTest.LIBRARY_SOUND_MS else PlaybackTest.LIBRARY_SAMPLE_MS)
                    .build(),
            ).build(),
    )
    prepare()
    play()

    // Ended normally -> success; player error -> failure carrying it; null -> timed out (the
    // Companion's clip is downloaded as it plays, so it's given longer).
    val finished: Result<Unit>? = withTimeoutOrNull(if (clip.fromServer != null || clip.fromLibrary != null) SERVER_CLIP_TIMEOUT_MS else CLIP_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED && cont.isActive) { removeListener(this); cont.resume(Result.success(Unit)) }
                }
                override fun onPlayerError(e: PlaybackException) {
                    if (cont.isActive) { removeListener(this); cont.resume(Result.failure(e)) }
                }
            }
            addListener(listener)
            cont.invokeOnCancellation { removeListener(listener) }
        }
    }

    if (finished == null) return ClipResult(clip, Outcome.FAILED, decoderName(), dev.nitrate.core.words.words("ptd_timed_out"))
    (finished.exceptionOrNull() as? PlaybackException)?.let {
        return ClipResult(clip, Outcome.FAILED, decoderName(), dev.nitrate.core.words.Words.plain(it.errorCodeName))
    }

    if (clip.kind == ClipKind.AUDIO) return ClipResult(clip, Outcome.PASSED, decoderName(), dev.nitrate.core.words.words("ptd_played_to_end"))

    val counters = videoDecoderCounters?.also { it.ensureUpdated() }
    // Profile 8.1 falls back to plain HEVC without a Dolby Vision decoder; that isn't Dolby Vision.
    // Profile 7 as its base layer is HDR10 by design: no Dolby Vision decoder is expected.
    val dvFallback = clip.dolbyVisionProfile != null && clip.profile7 != dev.nitrate.core.playback.Profile7Playback.BASE_LAYER &&
        !DeviceProbe.isDolbyVisionDecoder(decoderName())
    val rendered = counters?.renderedOutputBufferCount ?: 0
    // A stretch of a film starts after a seek: the frames decoded only to reach its start are
    // "skipped", not late, so there only frames dropped for being late count.
    val dropped = (counters?.droppedBufferCount ?: 0) + if (clip.fromLibrary != null) 0 else (counters?.skippedOutputBufferCount ?: 0)
    val total = rendered + dropped
    return when {
        rendered < 5 -> ClipResult(clip, Outcome.FAILED, decoderName(), dev.nitrate.core.words.words("ptd_no_frames"), rendered, dropped)
        total > 0 && dropped.toDouble() / total > (if (clip.fromLibrary != null) PlaybackTest.LIBRARY_MAX_DROPPED_SHARE else MAX_DROPPED_SHARE) ->
            ClipResult(clip, Outcome.SLOW, decoderName(), dev.nitrate.core.words.words("ptd_dropped_frames", dropped, total), rendered, dropped)
        dvFallback && clip.dolbyVisionProfile == 5 ->
            ClipResult(clip, Outcome.FAILED, decoderName(), dev.nitrate.core.words.words("ptd_dv_wrong_colours"), rendered, dropped)
        dvFallback -> ClipResult(clip, Outcome.FALLBACK, decoderName(), dev.nitrate.core.words.words("ptd_dv_base_layer"), rendered, dropped)
        else -> ClipResult(clip, Outcome.PASSED, decoderName(), if (dropped > 0) dev.nitrate.core.words.words("ptd_showed_frames_dropped", rendered, dropped) else dev.nitrate.core.words.words("ptd_showed_frames", rendered), rendered, dropped)
    }
}

/**
 * Plays the subtitle clip with [clip]'s kind chosen and looks at the screen every
 * [SubtitleCheck.SAMPLE_MS]: Media3's cues reaching the preview's subtitle view (text, or pictures for
 * PGS and VobSub), or for ASS libass's own layer showing a picture (fed the whole script, as playback
 * feeds it the server's copy; Media3's view gets nothing then). Where libass isn't built in, ASS goes
 * to Media3 as plain text, as in playback. Judged by [SubtitleCheck.judge].
 */
@OptIn(UnstableApi::class)
private suspend fun ExoPlayer.runSubtitleClip(clip: TestClip, context: android.content.Context, view: PlayerView?): ClipResult {
    val kind = clip.subtitle ?: return ClipResult(clip, Outcome.FAILED, null, dev.nitrate.core.words.words("ptd_not_subtitle_clip"))
    if (view == null) return ClipResult(clip, Outcome.FAILED, null, dev.nitrate.core.words.words("ptd_no_preview"))
    val libass = kind == dev.nitrate.core.playback.SubtitleKind.ASS && dev.nitrate.android.playback.AssSubtitleView.isAvailable
    stop()
    clearMediaItems()
    trackSelectionParameters = trackSelectionParameters.buildUpon().clearOverrides()
        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, false).setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, libass).build()
    setMediaItem(MediaItem.fromUri(clip.uri))
    prepare()
    // The clip's tracks, to choose this kind's by its name.
    val tracks = withTimeoutOrNull(CLIP_TIMEOUT_MS) {
        while (currentTracks.groups.none { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }) kotlinx.coroutines.delay(50)
        currentTracks
    } ?: return ClipResult(clip, Outcome.FAILED, null, playerError?.errorCodeName?.let { dev.nitrate.core.words.Words.plain(it) } ?: dev.nitrate.core.words.words("ptd_did_not_open"))
    val ass = view.assSubtitles()
    if (libass) {
        val script = context.assets.open("testclips/${PlaybackTest.SUBTITLE_CLIP.removeSuffix(".mkv")}.ass").use { it.readBytes() }
        ass.player = this
        ass.setTrack(dev.nitrate.android.playback.AssTrack("playback-test", script, emptyList()))
    } else {
        val group = tracks.groups.firstOrNull { g -> g.type == androidx.media3.common.C.TRACK_TYPE_TEXT && g.mediaTrackGroup.getFormat(0).label == kind.trackTitle }
            ?: return ClipResult(clip, Outcome.FAILED, null, dev.nitrate.core.words.words("ptd_track_not_offered"))
        trackSelectionParameters = trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
    }
    seekTo(0)
    play()
    val samples = mutableListOf<dev.nitrate.core.playback.SubtitleCheck.Sample>()
    withTimeoutOrNull(CLIP_TIMEOUT_MS) {
        while (playbackState != Player.STATE_ENDED && playerError == null) {
            if (isPlaying) {
                val cues = currentCues.cues
                val shown = view.subtitleView?.visibility == android.view.View.VISIBLE
                samples += when {
                    libass -> dev.nitrate.core.playback.SubtitleCheck.Sample(currentPosition, ass.showing, dev.nitrate.core.playback.SubtitleDrawer.LIBASS)
                    else -> dev.nitrate.core.playback.SubtitleCheck.Sample(
                        currentPosition, shown && cues.isNotEmpty(),
                        if (cues.any { it.bitmap != null }) dev.nitrate.core.playback.SubtitleDrawer.PICTURES else dev.nitrate.core.playback.SubtitleDrawer.TEXT,
                    )
                }
            }
            kotlinx.coroutines.delay(dev.nitrate.core.playback.SubtitleCheck.SAMPLE_MS)
        }
    }
    if (libass) ass.setTrack(null)
    trackSelectionParameters = trackSelectionParameters.buildUpon().clearOverrides().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
    playerError?.let { return ClipResult(clip, Outcome.FAILED, null, dev.nitrate.core.words.Words.plain(it.errorCodeName)) }
    val verdict = dev.nitrate.core.playback.SubtitleCheck.judge(kind, samples)
    return ClipResult(clip, verdict.outcome, null, verdict.detail, drawer = verdict.drawer)
}
