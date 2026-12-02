package dev.nitrate.tv.ui.settings

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.DeviceCheck
import dev.nitrate.core.playback.SeenClip
import dev.nitrate.core.playback.TvCheck
import kotlinx.coroutines.launch

/** Amber for "No", green for "Yes" (whatever the theme's own colours). */
private val Amber = Color(0xFFFFB74D)
private val Green = Color(0xFF81C784)

private val PCM = setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_8BIT)

/**
 * Settings → Tools → TV & receiver check: the Companion plugin's clips (HDR10, Dolby Vision, HLG;
 * Dolby Digital, DD+, TrueHD, DTS, 7.1 PCM) played full screen one by one, each followed by "Did
 * you see it?", since only the person in front of the TV can see its badge or the receiver's
 * display. Answers are kept per device ([DeviceCheck.seen]), quoted by How it plays, and turned
 * into settings to change ([TvCheck.advice]).
 */
@OptIn(UnstableApi::class)
@Composable
fun TvCheckScreen(
    container: AppContainer,
    /** Start at once (the Checkup's Run what's due); [onlyNew]: just the clips not answered yet. */
    start: Boolean = false,
    onlyNew: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clips by produceState<List<CheckClip>?>(null) {
        // Clips for the playback test ("Playback") and the phone's audio sync check ("Sync") aren't for looking at the TV or receiver.
        value = runCatching { container.server.checkClips().filter { it.isPicture || it.isDecode || it.isLook || it.kind.equals("Sound", ignoreCase = true) } }.getOrDefault(emptyList())
    }
    val settings by container.playbackSettings.settings.collectAsState(null)
    val seen = settings?.deviceCheck?.seen.orEmpty()
    // The clips still to play when checking them all, and the one playing or being asked about.
    var queue by remember { mutableStateOf(emptyList<CheckClip>()) }
    var playing by remember { mutableStateOf<CheckClip?>(null) }
    var asking by remember { mutableStateOf<CheckClip?>(null) }
    var encoding by remember { mutableStateOf<Int?>(null) }
    // What a receiver on the network said while a sound clip played (it answers for the user when it can tell).
    var receiverSaid by remember { mutableStateOf<dev.nitrate.core.receiver.ReceiverSignal?>(null) }
    var applied by remember { mutableStateOf(emptySet<String>()) }
    // A decode clip's decoder, frames and error, measured while it plays.
    var decoder by remember { mutableStateOf<String?>(null) }
    var dropped by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // What the screen and sound output already tell the box: clips whose answer this gives are
    // known, left out of Check them all, and still playable on their own.
    val soundOutput by dev.nitrate.android.playback.SoundOutputs.current(context).collectAsState()
    val baseline = dev.nitrate.core.playback.Baseline.of(container.capabilities, soundOutput)
    fun toRun(list: List<CheckClip>) = list.filter { baseline.known(it, seen) == null }
    // Picture & sound as they are before this sitting, for the Checkup's Undo.
    LaunchedEffect(Unit) { container.beforeCheck(dev.nitrate.core.setup.CheckupPart.TV_CHECK.id) }
    // From the Checkup's Run what's due: the first clip plays as soon as the list is here.
    var started by remember { mutableStateOf(false) }

    fun play(clip: CheckClip) {
        encoding = null
        receiverSaid = null
        decoder = null
        dropped = null
        failed = null
        playing = clip
    }

    fun answer(clip: CheckClip, a: Answer, fromReceiver: String? = null) {
        val record = SeenClip(
            answer = a, format = clip.format, title = clip.title, atMs = System.currentTimeMillis(),
            passthrough = encoding?.let { it !in PCM }?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook },
            displayHdr = dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr?.takeIf { clip.isPicture },
            receiver = fromReceiver,
            decoder = decoder.takeIf { clip.isDecode || clip.isLook },
            dropped = dropped.takeIf { clip.isDecode },
            error = failed.takeIf { clip.isDecode },
        )
        scope.launch {
            container.playbackSettings.update { s ->
                val check = s.deviceCheck ?: DeviceCheck(System.currentTimeMillis(), container.capabilities.model)
                s.copy(deviceCheck = check.copy(seen = check.seen + (clip.id to record)))
            }
            container.shareWithAdmin()
        }
        asking = null
        queue.firstOrNull()?.let { next -> queue = queue.drop(1); play(next) }
    }

    LaunchedEffect(clips, settings != null) {
        val all = clips ?: return@LaunchedEffect
        if (!start || started || all.isEmpty() || settings == null) return@LaunchedEffect
        started = true
        val list = toRun(if (onlyNew && seen.isNotEmpty()) dev.nitrate.core.setup.Checkup.newTvClips(seen.keys, all).ifEmpty { all } else all)
        if (list.isEmpty()) return@LaunchedEffect
        queue = list.drop(1)
        play(list.first())
    }

    // The black-level advice says more when the TV's EDID says whether it follows the box's colour range.
    val rgbSelectable by produceState<Boolean?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.nitrate.android.playback.EdidReader.read()?.rgbRangeSelectable }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("TV & receiver check", style = MaterialTheme.typography.headlineMedium)
                when {
                    clips == null -> Text("Asking the server…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    clips!!.isEmpty() -> Text("Needs the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val all = toRun(clips!!)
                        Button(onClick = { if (all.isNotEmpty()) { queue = all.drop(1); play(all.first()) } }, modifier = Modifier.focusRequester(first)) {
                            Text("Check them all (${all.size}, about ${(all.size * 30 + 59) / 60} min)")
                        }
                        // An update brought clips this device hasn't answered: just those.
                        val new = if (seen.isEmpty()) emptyList() else toRun(dev.nitrate.core.setup.Checkup.newTvClips(seen.keys, clips!!))
                        if (new.isNotEmpty()) OutlinedButton(onClick = { queue = new.drop(1); play(new.first()) }) { Text("New ones only (${new.size})") }
                    }
                }
            }
        }
        val list = clips.orEmpty()
        listOf(
            "Picture: does the TV switch?" to list.filter { it.isPicture },
            "Picture: does it look right?" to list.filter { it.isLook },
            "Sound: what does the receiver show?" to list.filter { !it.isPicture && !it.isDecode && !it.isLook },
            "Decoding: does it play here?" to list.filter { it.isDecode },
        ).forEach { (title, group) ->
            if (group.isNotEmpty()) item { Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
            items(group, key = { it.id }) { clip ->
                val s = seen[clip.id]
                ListItem(
                    selected = false,
                    onClick = { queue = emptyList(); play(clip) },
                    headlineContent = { Text(clip.title) },
                    supportingContent = { Text(clip.lookFor, style = MaterialTheme.typography.bodySmall) },
                    trailingContent = {
                        s?.let {
                            if (clip.isDecode) Text(
                                when {
                                    it.error != null -> "Doesn't play"
                                    it.format == TvCheck.INTERLACED -> when (it.answer) { Answer.YES -> "Smooth"; Answer.NO -> "Combed"; Answer.UNSURE -> "Not sure" }
                                    else -> when (it.answer) { Answer.YES -> "Plays"; Answer.NO -> "Stutters"; Answer.UNSURE -> "Not sure" }
                                } + (it.decoder?.let { d -> " · ${TvCheck.decoderKind(d)}" } ?: ""),
                                color = when (it.answer) { Answer.NO -> Amber; Answer.YES -> Green; Answer.UNSURE -> MaterialTheme.colorScheme.onSurfaceVariant },
                            ) else Text(
                                (if (clip.isLook) when (it.answer) { Answer.YES -> "Looks right"; Answer.NO -> "Looks wrong"; Answer.UNSURE -> "Not sure" }
                                else when (it.answer) { Answer.YES -> "Seen"; Answer.NO -> "Not seen"; Answer.UNSURE -> "Not sure" }) +
                                    (it.passthrough?.let { p -> if (p) " · sent untouched" else " · decoded here" } ?: "") +
                                    (it.receiver?.let { r -> " · Receiver: $r" } ?: ""),
                                color = when (it.answer) { Answer.NO -> Amber; Answer.YES -> Green; Answer.UNSURE -> MaterialTheme.colorScheme.onSurfaceVariant },
                            )
                        } ?: Text(baseline.known(clip, seen)?.let { "Known: $it" } ?: "Not checked", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                )
            }
        }
        val advice = settings?.let { TvCheck.advice(seen, container.capabilities, it, rgbSelectable) }.orEmpty()
        if (advice.isNotEmpty()) {
            item { Text("What to do", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
            items(advice, key = { it.text }) { a ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(a.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    val change = a.change
                    if (change != null) {
                        val key = a.changeLabel ?: a.text
                        if (key in applied) Text("Done", color = MaterialTheme.colorScheme.primary)
                        else OutlinedButton(onClick = { scope.launch { container.playbackSettings.update(change::apply); applied = applied + key } }) { Text(a.changeLabel ?: "Change it") }
                    }
                }
            }
        }
    }
    LaunchedEffect(clips) { if (!clips.isNullOrEmpty()) runCatching { first.requestFocus() } }

    // A receiver on the network asked what it's playing every few seconds while a sound clip plays.
    val link = settings?.receiver
    LaunchedEffect(playing?.id, link) {
        val clip = playing ?: return@LaunchedEffect
        if (clip.isPicture || clip.isDecode || clip.isLook || link == null) return@LaunchedEffect
        kotlinx.coroutines.delay(2_500)
        while (true) {
            container.receivers.signal(link)?.let { receiverSaid = it }
            kotlinx.coroutines.delay(2_000)
        }
    }
    // When it can tell, the receiver answers for the user.
    LaunchedEffect(asking?.id) {
        val clip = asking ?: return@LaunchedEffect
        val said = receiverSaid?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook } ?: return@LaunchedEffect
        dev.nitrate.core.receiver.ReceiverSignals.matches(said, clip.format)?.let { shows ->
            answer(clip, if (shows) Answer.YES else Answer.NO, said.label)
        }
    }

    playing?.let { clip ->
        Dialog(onDismissRequest = { playing = null; asking = clip }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val player = remember(clip.id) {
                val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf("Authorization" to container.server.authorizationHeader()))
                // Decode and look clips play as real playback does here (Nitrate's own decoders included), so what plays here is what they prove.
                val built = if (clip.isDecode || clip.isLook) dev.nitrate.android.playback.ClipPlayers.create(context, container.server, settings ?: dev.nitrate.core.playback.PlaybackSettings(), container.capabilities)
                else ExoPlayer.Builder(context)
                    .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
                    .setMediaSourceFactory(DefaultMediaSourceFactory(http))
                    .build()
                built.apply {
                        addAnalyticsListener(object : AnalyticsListener {
                            override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                                encoding = config.encoding
                            }
                            override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                                decoder = name
                            }
                            override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                                // The MP2 clip is about its sound; the others about their picture.
                                if (clip.format == TvCheck.MP2) decoder = name
                            }
                        })
                        addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(state: Int) {
                                if (state != Player.STATE_ENDED) return
                                playing = null
                                if (clip.isDecode) {
                                    val counters = videoDecoderCounters?.also { it.ensureUpdated() }
                                    val rendered = counters?.renderedOutputBufferCount ?: 0
                                    dropped = counters?.droppedBufferCount ?: 0
                                    // Only the interlaced clip needs eyes: the others say themselves whether they played smoothly,
                                    // unless no frame was counted (tunneled playback, or nothing shown): then eyes decide.
                                    if (clip.format != TvCheck.INTERLACED && rendered > 0) answer(clip, TvCheck.decoded(rendered, dropped ?: 0)) else asking = clip
                                } else asking = clip
                            }
                            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                if (!clip.isDecode) return
                                failed = error.errorCodeName
                                playing = null
                                answer(clip, Answer.NO)
                            }
                        })
                        container.server.checkClipUrl(clip.id)?.let { setMediaItem(MediaItem.fromUri(it)) }
                        prepare()
                        playWhenReady = true
                    }
            }
            DisposableEffect(player) { onDispose { player.release() } }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                // One window for the whole run: each clip's own player is put on it as that clip starts
                // (left to the first, the next clips played with nowhere to show and the first's last picture stayed).
                AndroidView(
                    factory = { ctx -> PlayerView(ctx).apply { useController = false } },
                    update = { view -> if (view.player !== player) view.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    "${clip.title} · Back to stop",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.TopEnd).padding(24.dp).background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    asking?.let { clip ->
        dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { asking = null; queue = emptyList() }, width = 760) {
            Text(clip.title, style = MaterialTheme.typography.headlineSmall)
            Text(clip.lookFor, style = MaterialTheme.typography.bodyMedium)
            receiverSaid?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook }?.let { Text("Receiver: ${it.label}", style = MaterialTheme.typography.bodyMedium) }
            Text(
                when {
                    clip.format == TvCheck.INTERLACED -> "Were the moving bars' edges smooth?"
                    clip.format == TvCheck.BLACK_LEVEL -> "Bars 1 to 5 all showed, and nothing under the ×?"
                    clip.format == TvCheck.FILM_GRAIN -> "Fine moving grain over the grey?"
                    clip.isDecode -> "Did it play smoothly?"
                    clip.isPicture -> "Did the TV show it?"
                    else -> "Did the receiver show it?"
                },
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp),
            )
            // Where to look: the TV's own word for it, never the clip's words or Nitrate's label in the corner.
            if (clip.isPicture) {
                val displayHdr = remember { dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr }
                Text("The TV's own badge or picture info (its remote's Info or Display button) · not the clip's words or the label in the corner", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // What the box itself knows, for a TV that shows no badge: what the screen said it takes.
                val wanted = when (clip.format) { "HDR10" -> "HDR10"; "HLG" -> "HLG"; "HDR10Plus" -> "HDR10+"; "DOVI" -> "Dolby Vision"; else -> null }
                when {
                    displayHdr == null || wanted == null -> {}
                    displayHdr.isEmpty() ->
                        Text("This box says the TV takes no HDR: it shows HDR as ordinary picture, so the TV shows SDR · a TV that does HDR: Settings → Picture & sound → How to set it up", style = MaterialTheme.typography.bodyMedium, color = Amber)
                    wanted in displayHdr ->
                        Text("This box says the TV takes $wanted: it's sent as $wanted · no badge on this TV? Not sure is fine", style = MaterialTheme.typography.bodyMedium, color = Green)
                    else ->
                        Text("This box says the TV takes ${displayHdr.sorted().joinToString(", ")}, not $wanted: it's sent as ${if ("HDR10" in displayHdr) "HDR10" else "ordinary picture"}", style = MaterialTheme.typography.bodyMedium, color = Amber)
                }
            }
            val firstAnswer = remember { FocusRequester() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Answer.entries.forEachIndexed { i, a ->
                    FilterChip(false, { answer(clip, a) }, modifier = if (i == 0) Modifier.focusRequester(firstAnswer) else Modifier) { Text(a.label) }
                }
                OutlinedButton(onClick = { asking = null; play(clip) }) { Text("Play it again") }
            }
            if (queue.isNotEmpty()) Text("${queue.size} more to go", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            LaunchedEffect(Unit) { runCatching { firstAnswer.requestFocus() } }
        }
    }
}
