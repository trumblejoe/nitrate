package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.problem_reports_open
import dev.nitrate.mobile.ui.res.player_overlays_watch_credits
import dev.nitrate.mobile.ui.res.player_overlays_skip_to_it

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.playback.forLook
import dev.nitrate.android.playbackReport
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.map
import dev.nitrate.core.writing.WritingPlugin
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.android.report
import dev.nitrate.android.playback.runTestPlay
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.infoSections
import dev.nitrate.core.playback.subtitleChoices
import dev.nitrate.mobile.platform.FullscreenPlayback
import dev.nitrate.mobile.platform.BackgroundPlayback
import dev.nitrate.mobile.platform.rememberPictureInPicture
import dev.nitrate.mobile.platform.rememberPictureInPictureController
import androidx.compose.material.icons.filled.MoreVert
import dev.nitrate.mobile.platform.PlayerGestures
import dev.nitrate.mobile.platform.Scrub
import dev.nitrate.mobile.platform.rememberBrightnessControl
import dev.nitrate.core.episodes.UpNext
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.PlaybackMoments
import kotlinx.coroutines.delay
import dev.nitrate.mobile.platform.VideoSurface
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.player_screen_audio
import dev.nitrate.mobile.ui.res.player_screen_back
import dev.nitrate.mobile.ui.res.player_screen_chapters
import dev.nitrate.mobile.ui.res.player_screen_direct_stream
import dev.nitrate.mobile.ui.res.player_screen_downloaded
import dev.nitrate.mobile.ui.res.player_screen_fix_converting
import dev.nitrate.mobile.ui.res.player_screen_fix_stutter
import dev.nitrate.mobile.ui.res.player_screen_fix_sync
import dev.nitrate.mobile.ui.res.player_screen_hide_lyrics
import dev.nitrate.mobile.ui.res.player_screen_info
import dev.nitrate.mobile.ui.res.player_screen_keeps_buffering
import dev.nitrate.mobile.ui.res.player_screen_log_share_title
import dev.nitrate.mobile.ui.res.player_screen_log_subject
import dev.nitrate.mobile.ui.res.player_screen_lyrics
import dev.nitrate.mobile.ui.res.player_screen_media_info
import dev.nitrate.mobile.ui.res.player_screen_more
import dev.nitrate.mobile.ui.res.player_screen_path
import dev.nitrate.mobile.ui.res.player_screen_share
import dev.nitrate.mobile.ui.res.player_screen_subtitles
import dev.nitrate.mobile.ui.res.player_screen_test_play_left
import dev.nitrate.mobile.ui.res.player_screen_test_play_starting
import dev.nitrate.mobile.ui.res.player_screen_this_device
import dev.nitrate.mobile.ui.res.player_screen_transcoding
import dev.nitrate.mobile.ui.res.player_screen_write
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private enum class PlayerDialog { NONE, AUDIO, SUBTITLES, INFO, MEDIA_INFO, MORE, CHAPTERS, FIX }

@Composable
actual fun PlayerScreen(
    actions: AppActions,
    itemId: String,
    fromStart: Boolean,
    onExit: () -> Unit,
    onEnded: () -> Unit,
    local: Boolean,
    startMs: Long?,
    onPlayNext: ((MediaItem) -> Unit)?,
    clipEndMs: Long?,
    testPlay: ((dev.nitrate.core.playback.TestPlayResult) -> Unit)?,
) {
    // Counted while it's open, so an update never installs under it (AppContainer.busyPlaying).
    androidx.compose.runtime.DisposableEffect(Unit) {
        actions.container.playersOpen.value++
        onDispose { actions.container.playersOpen.value-- }
    }
    val context = LocalContext.current
    val downloads = actions.container.downloads
    var upNext by remember { mutableStateOf<MediaItem?>(null) }
    // Watching through a playlist: what follows is the playlist's next, and it rolls on whatever it is.
    var inPlaylist by remember { mutableStateOf(false) }
    // The playlist whose order Up Next follows (its name), for the card's heading.
    var upNextFrom by remember { mutableStateOf<String?>(null) }
    var upNextHidden by remember { mutableStateOf(false) }
    // "Still watching?": asked instead of rolling on when nothing's been pressed for a while.
    val still = actions.container.stillWatching
    var stillAsk by remember { mutableStateOf<MediaItem?>(null) }
    val askStill by actions.container.playbackSettings.settings.map { it.askStillWatching }.collectAsState(true)
    // The chat beside the picture (sideways) or under it (upright); moving on to the next one, it stays as it was (ChatKeptOpen).
    var chatOpen by remember { mutableStateOf(false) }
    fun playNext(next: MediaItem) {
        ChatKeptOpen.left(chatOpen)
        onPlayNext?.invoke(next)
    }
    val rollOn by rememberUpdatedState { next: MediaItem ->
        if (askStill && still.shouldAsk()) stillAsk = next
        else { still.rollingOn(next.id); playNext(next) }
    }
    // At the end: roll into the next episode unless Up Next was dismissed.
    var sleepAtEndRef by remember { mutableStateOf(false) }
    // A test play's end waits here until its result is kept: closing the player first would lose it.
    val testEnd = remember(itemId) { dev.nitrate.android.playback.TestPlayEnd() }
    val ended by rememberUpdatedState {
        val next = upNext
        when {
            testPlay != null && testEnd.waits() -> Unit
            // "Sleep at the end of this": stop here, not on to the next episode or queue item.
            sleepAtEndRef -> onExit()
            // The next episode rolls on; the next film in a collection waits to be asked for.
            next != null && onPlayNext != null && !upNextHidden && (next.isEpisode || inPlaylist) -> rollOn(next)
            else -> onEnded()
        }
    }
    var logMessage by remember { mutableStateOf<String?>(null) }
    // "Send a report…" from Info: this playback as it was when pressed.
    var reportOf by remember { mutableStateOf<dev.nitrate.android.PlayerReport?>(null) }
    reportOf?.let { r -> SendReportDialog(actions.container, onDismiss = { reportOf = null }, playing = r) }
    val logScope = rememberCoroutineScope()
    val thisDevice = stringResource(Res.string.player_screen_this_device)
    val session = remember(itemId) {
        PlaybackSession(
            context, actions.server, actions.container.playbackSettings, deviceNoun = thisDevice, onEnded = { ended() },
            trackMemory = actions.container.trackMemory, describedAudio = actions.container::prefersDescribedAudio,
            trackDecider = actions.container.trackDecider,
            // A profile 7 file's kind remembered for How it plays; this playback's log kept on the phone.
            onDvLayers = actions.container::rememberDvLayers,
            layersOf = actions.container::dvLayersOf,
            keepLog = { report -> if (testPlay == null) actions.container.keepPlaybackLog(report) },
            // Away or on mobile data: a lower quality (test plays check the file as it is).
            qualityFor = { if (testPlay == null) actions.container.qualityDecision() else null },
        )
            .also {
                if (testPlay != null) Unit // loaded below, once the title's length is known
                else if (clipEndMs != null) it.loadClip(itemId, startMs ?: 0, clipEndMs)
                else if (!local) {
                    it.followGroup(actions.container.syncPlay)
                    it.load(itemId, fromStart, startMs)
                }
            }
    }
    // A test play: a short stretch a few minutes in, then what happened on the way out, for the overview.
    var testLeft by remember { mutableStateOf<Long?>(null) }
    if (testPlay != null) LaunchedEffect(session) {
        val caps = actions.container.capabilities
        val result = session.runTestPlay(actions.server, itemId, caps) { testLeft = it }
        testPlay(result)
        if (result.error != null) onExit() else if (testEnd.kept()) onEnded()
    }
    // Live chat, while this device is in a Live Group Session (or, kept for older apps, a SyncPlay group) with the Companion plugin on the server.
    val syncGroup = actions.container.syncPlay.group.collectAsState().value
    val groupSession = actions.container.groupSessions.current.collectAsState().value
    val chatGroup = actions.container.chat.groupId.collectAsState().value?.takeIf { !local && ((groupSession != null && it == groupSession.id) || (syncGroup != null && it == syncGroup.id)) }
    if (local) {
        LaunchedEffect(session) {
            // Downloads saved before they kept the server's track picks learn them now (if it answers).
            val record = downloads.find(itemId)?.let { downloads.withServerDefaults(it) }
            // Converted before downloads were indexed: give it a length and seeking first.
            record?.let { downloads.makeSeekable(it) }
            val plan = record?.let(downloads::playbackPlan)
            if (record == null || plan == null) {
                session.load(itemId, fromStart) // Deleted meanwhile: stream it instead.
                return@LaunchedEffect
            }
            // Who it counts for, said where it was started (a group's card, a playlist), as an online play.
            val counts = actions.container.downloadCounts(record.item)
            val start = if (fromStart) 0L else downloads.resumePositionMs(record, counts)
            session.loadLocal(record.item, plan, start, record.trackFacts, record.originalLanguage) { position, duration, ended ->
                downloads.recordPlayback(itemId, position, duration, ended, counts)
            }
        }
    }
    // Commands from other apps (pause, seek...) reach this player while it's on screen.
    DisposableEffect(session) {
        actions.container.remote.active = session
        onDispose {
            if (actions.container.remote.active === session) actions.container.remote.active = null
            BackgroundPlayback.stop()
            session.release()
        }
    }
    val playbackSettings by actions.container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
    val inPip by rememberPictureInPicture()
    val pip = rememberPictureInPictureController()
    var playingNow by remember { mutableStateOf(false) }
    DisposableEffect(session) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playingNow = isPlaying }
        }
        session.player.addListener(listener)
        onDispose { session.player.removeListener(listener); pip.disable() }
    }
    val aspect = session.player.videoSize.let { v -> if (v.width > 0 && v.height > 0) android.util.Rational(v.width, v.height) else null }
    LaunchedEffect(playbackSettings.pictureInPicture, playingNow, aspect) { pip.update(playbackSettings.pictureInPicture, playingNow, aspect) }
    // Leaving the app: keep audio going if asked to (with a media notification), else pause, unless shrunk to a window.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        // Shown in a PiP window the activity is only paused, so a stop here means the window was
        // closed (Android stops the activity before telling it PiP ended): same as leaving.
        when {
            playbackSettings.backgroundAudio && session.player.isPlaying -> BackgroundPlayback.start(context, session.player)
            else -> session.player.pause()
        }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { BackgroundPlayback.stop() }
    // Sleep timer: pauses at a time or at the end of this episode.
    var sleepAt by remember { mutableStateOf<Long?>(null) }
    var sleepAtEnd by remember { mutableStateOf(false) }
    LaunchedEffect(sleepAtEnd) { sleepAtEndRef = sleepAtEnd }
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - System.currentTimeMillis()).coerceAtLeast(0))
        session.player.pause()
        sleepAt = null
    }
    // The writing pane beside the video (Writing plugin): Write button or Ctrl+E.
    val enabledPlugins by actions.container.plugins.enabledIds.collectAsState(emptySet())
    val canWrite = WritingPlugin.id in enabledPlugins
    var writing by rememberSaveable { mutableStateOf(false) }
    FullscreenPlayback(lockLandscape = !writing && !chatOpen)
    BackHandler(onBack = { if (chatOpen) chatOpen = false else if (writing) writing = false else onExit() })
    val keys = remember { FocusRequester() }
    LaunchedEffect(writing) { if (!writing) runCatching { keys.requestFocus() } }

    val item by session.item.collectAsState()
    val plan by session.plan.collectAsState()
    // Group chat: the watch group's notes along this title pop up as they're reached (live in a Live Group Session too).
    val groupChat = rememberGroupChat(actions, item?.id, enabled = !local && clipEndMs == null && testPlay == null) { session.player.currentPosition }
    val chatAvailable = groupChatAvailable(groupChat, chatGroup != null)
    // Who this is watched with: the group button, for titles shared with a watch group and Live Group Sessions.
    val company = rememberWatchCompany(
        actions, item, enabled = !local && clipEndMs == null && testPlay == null, groupChat,
        positionMs = { session.player.currentPosition }, durationMs = { session.player.duration.coerceAtLeast(0) },
        segments = { session.segments.value },
    )
    val withChip = company?.chip?.collectAsState()?.value
    var withOpen by remember { mutableStateOf(false) }
    LaunchedEffect(item?.id, chatAvailable) { if (chatAvailable && ChatKeptOpen.take()) chatOpen = true }
    // A Live Group Session on this part: the countdown, reports, and the others' pauses and jumps offered.
    val sessionPlayback = rememberSessionPlayback(
        actions.container, item?.id, enabled = !local && clipEndMs == null && testPlay == null,
        position = { session.player.currentPosition }, paused = { !session.player.playWhenReady },
        play = { session.player.play() }, pause = { session.player.pause() }, seekTo = { session.seekTo(it) },
    )
    val error by session.error.collectAsState()
    val notice by session.notice.collectAsState()
    val videoDecoder by session.videoDecoder.collectAsState()
    val audioDecoder by session.audioDecoder.collectAsState()
    val segments by session.segments.collectAsState()
    val trickplay by session.trickplay.collectAsState()
    val creditScenes by session.creditScenes.collectAsState()
    val progress by session.progress.collectAsState()
    var controlsVisible by remember { mutableStateOf(true) }
    var dialog by remember { mutableStateOf(PlayerDialog.NONE) }
    val fillState = remember { mutableStateOf(false) }
    val scrubState = remember { mutableStateOf<Scrub?>(null) }
    val fill by fillState
    val scrub by scrubState
    var feedback by remember { mutableStateOf<GestureFeedback?>(null) }
    var feedbackAt by remember { mutableStateOf(0L) }
    val brightness = rememberBrightnessControl()
    val volume = remember { dev.nitrate.mobile.platform.VolumeControl(context) }
    val view = androidx.compose.ui.platform.LocalView.current
    // Easy mode: no swipes or pinches, and only the essential buttons.
    val easy = LocalDisplayPrefs.current.easyMode
    val chatPane = chatOpen && !easy && groupChat != null && chatAvailable
    val swipesOn by rememberUpdatedState(playbackSettings.swipeControls && !easy)
    val easyNow by rememberUpdatedState(easy)

    // The next episode in viewing order: from the server, or from downloads when offline.
    LaunchedEffect(item?.id) {
        val current = item ?: return@LaunchedEffect
        inPlaylist = false
        upNextFrom = null
        // A channel with a group: the channel says what follows, once this ends.
        if (actions.container.groupSessions.rollsOn(current.id)) return@LaunchedEffect
        // A sitting of a playlist (started from it; queues too, so its own record counts it): its order decides. Asked first.
        val ctx = if (!local && clipEndMs == null) runCatching { actions.container.playlists.contextOf(current) }.getOrNull() else null
        if (onPlayNext == null) return@LaunchedEffect
        if (ctx != null) {
            inPlaylist = true
            upNext = ctx.next
            upNextFrom = ctx.name
            return@LaunchedEffect
        }
        if (current.kind == dev.nitrate.core.model.ItemKind.MOVIE) {
            // A film in a saga: the next one, offered at the credits.
            if (!local) upNext = runCatching { actions.server.nextInCollection(current) }.getOrNull()
            return@LaunchedEffect
        }
        if (!current.isEpisode) return@LaunchedEffect
        upNext = (if (local) null else current.seriesId?.let { series -> runCatching { UpNext.after(current, actions.server.allEpisodes(series)) }.getOrNull() })
            ?: downloads.nextDownloaded(current)
    }
    // Gesture feedback fades shortly after the last change.
    LaunchedEffect(feedbackAt) {
        // A level stays a little longer, so its "Set to 50%" can be reached.
        delay(if (feedback is GestureFeedback.Level) 3_000 else 800)
        feedback = null
    }
    fun show(f: GestureFeedback) {
        feedback = f
        feedbackAt = System.nanoTime()
    }
    // The swipe under way: its level follows the finger and rests at 50% for a stretch.
    var drag by remember { mutableStateOf<dev.nitrate.core.playback.LevelDrag?>(null) }
    fun setLevel(isBrightness: Boolean, level: Float) =
        show(GestureFeedback.Level(isBrightness, if (isBrightness) brightness.set(level) else volume.set(level)))
    val gestures = remember(session) {
        object : PlayerGestures {
            override val swipes: Boolean get() = swipesOn
            override fun onSwipe(isBrightness: Boolean, delta: Float) {
                val d = drag ?: dev.nitrate.core.playback.LevelDrag(if (isBrightness) brightness.level else volume.level).also { drag = it }
                setLevel(isBrightness, d.move(delta))
                if (d.reachedMiddle) view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            override fun onSwipeEnd() { drag = null }
            override fun onSeek(deltaMs: Long) {
                // Repeated taps on the same side add up: +10s, +20s...
                val previous = (feedback as? GestureFeedback.Seek)?.totalMs?.takeIf { (it > 0) == (deltaMs > 0) } ?: 0L
                session.seekTo(session.player.currentPosition + deltaMs)
                show(GestureFeedback.Seek(previous + deltaMs))
            }
            override fun onTogglePlay() = session.controls.togglePlay()
            override fun onZoom(fill: Boolean) {
                if (easyNow) return
                if (fill == fillState.value) return
                fillState.value = fill
                show(GestureFeedback.Zoom(fill))
            }
            override fun onScrub(scrub: Scrub?) {
                scrubState.value = scrub
            }
        }
    }

    val playingItem by session.item.collectAsState()
    // Started by itself (rolled on) or asked for; any touch or key after is a press.
    LaunchedEffect(playingItem?.id) {
        val i = playingItem ?: return@LaunchedEffect
        if (clipEndMs == null) still.started(i.id, i.user.positionMs, i.user.played)
    }
    var lastPress by remember { mutableStateOf(0L) }
    fun pressed() {
        val i = playingItem ?: return
        val now = System.currentTimeMillis()
        if (now - lastPress < 2_000 || clipEndMs != null) return
        lastPress = now
        still.input(i.id, session.player.currentPosition, i.user.played)
    }
    // A song's lyrics, when the server has them; shown over the cover when asked for.
    val lyrics by androidx.compose.runtime.produceState<dev.nitrate.core.music.Lyrics?>(null, playingItem?.id) {
        value = playingItem?.takeIf { it.mediaKind == dev.nitrate.core.model.MediaKind.AUDIO }?.let { runCatching { actions.server.lyrics(it.id) }.getOrNull() }
    }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    // Writing has the screen and the picture plays on small (unless another split is chosen in it).
    val small = writing && canWrite && !chatPane && !inPip && playbackSettings.writingSplit == dev.nitrate.core.playback.WritingSplit.AUTO
    PlayerLayout(
        writing = !inPip && (chatPane || writing && canWrite),
        split = if (chatPane) dev.nitrate.core.playback.WritingSplit.AUTO else playbackSettings.writingSplit,
        videoAspect = aspect?.toFloat(),
        modifier = Modifier.focusRequester(keys).focusable()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        pressed()
                    }
                }
            }
            .onPreviewKeyEvent { event ->
            pressed()
            if (canWrite && event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.E) {
                writing = !writing
                true
            } else {
                false
            }
        },
        pane = { picture ->
            if (chatPane && groupChat != null) PlayerChatPane(
                actions, withChip, item, groupChat,
                chatTitle = groupSession?.title ?: syncGroup?.name ?: groupChat.groups.collectAsState().value.firstOrNull()?.title,
                positionMs = { session.player.currentPosition },
            ) { chatOpen = false }
            else WritingScreen(
                actions, onBack = { writing = false }, pane = true, playback = session.controls,
                headerActions = {
                    SplitChooser(playbackSettings.writingSplit) { choice ->
                        logScope.launch { actions.container.playbackSettings.update { it.copy(writingSplit = choice) } }
                    }
                },
                picture = picture,
            )
        },
        small = small,
    ) {
        val subtitleLookNow by session.subtitleLook.collectAsState()
        VideoSurface(
            session.player,
            onControlsVisible = { controlsVisible = it },
            modifier = Modifier.fillMaxSize(),
            gestures = gestures.takeIf { !inPip && !small },
            fill = fill,
            subtitleStyle = playbackSettings.subtitleStyle.forLook(subtitleLookNow),
            styledSubtitle = plan?.styledSubtitle == true,
            assTrack = session.assTrack.collectAsState().value,
            pictureTrack = session.pictureTrack.collectAsState().value,
            subtitleOffsetMs = session.subtitleOffsetMs.collectAsState().value,
            hideControls = inPip || small,
            simple = easy,
            coverUrl = playingItem?.takeIf { it.mediaKind == dev.nitrate.core.model.MediaKind.AUDIO }?.let { actions.server.imageUrl(it, dev.nitrate.core.model.ImageKind.PRIMARY, 720) },
        )
        lyrics?.takeIf { showLyrics && !inPip && !small }?.let { LyricsView(it, progress.positionMs, onSeek = { ms -> session.seekTo(ms) }) }
        if (!small) GestureFeedbackView(feedback, onMiddle = { isBrightness -> setLevel(isBrightness, 0.5f) })

        // Top bar that shows and hides with the player's own controls.
        AnimatedVisibility(controlsVisible && !inPip && !small, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.player_screen_back), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item?.displayTitle.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(item?.episodeLabel, stringResource(Res.string.player_screen_downloaded).takeIf { local }, plan?.method?.takeIf { it != PlayMethod.DIRECT_PLAY }?.let { if (it == PlayMethod.TRANSCODE) stringResource(Res.string.player_screen_transcoding) else stringResource(Res.string.player_screen_direct_stream) })
                    if (sub.isNotEmpty()) Text(sub.joinToString(" · "), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                // The group button: who it counts for and Live Group Sessions (easy mode: who it counts for, said).
                GroupButton(withChip, easy, onOpen = { withOpen = true }, modifier = Modifier.padding(horizontal = 4.dp))
                // The chat has its own button, opening on the conversation.
                if (groupChat != null && chatAvailable && !easy) ChatButton(groupChat, onOpen = { writing = false; chatOpen = true })
                if (canWrite && !writing && !easy) IconButton(onClick = { writing = true }) { Icon(Icons.Default.Edit, stringResource(Res.string.player_screen_write), tint = Color.White) }
                if ((item?.chapters?.size ?: 0) > 1 && !easy) TextButton(onClick = { dialog = PlayerDialog.CHAPTERS }) { Text(stringResource(Res.string.player_screen_chapters), color = Color.White) }
                if (lyrics != null) TextButton(onClick = { showLyrics = !showLyrics }) { Text(if (showLyrics) stringResource(Res.string.player_screen_hide_lyrics) else stringResource(Res.string.player_screen_lyrics), color = Color.White) }
                TextButton(onClick = { dialog = PlayerDialog.AUDIO }, enabled = plan != null) { Text(stringResource(Res.string.player_screen_audio), color = Color.White) }
                TextButton(onClick = { dialog = PlayerDialog.SUBTITLES }, enabled = plan != null) { Text(stringResource(Res.string.player_screen_subtitles), color = Color.White) }
                if (!easy) IconButton(onClick = { dialog = PlayerDialog.INFO }, enabled = plan != null) { Icon(Icons.Default.Info, stringResource(Res.string.player_screen_info), tint = Color.White) }
                if (!easy) IconButton(onClick = { dialog = PlayerDialog.MORE }, enabled = plan != null) { Icon(Icons.Default.MoreVert, stringResource(Res.string.player_screen_more), tint = Color.White) }
            }
        }

        val next = upNext
        val film = next != null && !next.isEpisode && !inPlaylist
        val upNextAt = (if (film) dev.nitrate.core.playback.NextInCollection.offerAtMs(progress.durationMs, segments, item?.chapters.orEmpty())
            else PlaybackMoments.upNextAtMs(progress.durationMs, segments))
            .let { at -> creditScenes?.upNextAt(at, progress.durationMs) ?: at }
        val showUpNext = next != null && onPlayNext != null && !upNextHidden && !sleepAtEnd && upNextAt != null && progress.positionMs >= upNextAt && scrub == null
        if (!inPip && !small) SecondSubtitleLine(session, playbackSettings.subtitleStyle.scale, Modifier.align(Alignment.TopCenter).padding(top = if (controlsVisible) 76.dp else 20.dp, start = 24.dp, end = 24.dp))
        val lowerOffer by session.lowerQualityOffer.collectAsState()
        val lowerWhy by session.lowerQualityWhy.collectAsState()
        val skipNow = PlaybackMoments.skippable(segments, progress.positionMs).takeIf { !showUpNext && scrub == null }
        if (!inPip && !small) LowerQualityPrompt(lowerOffer?.takeIf { skipNow == null && !showUpNext }, onLower = session::lowerQuality, onDismiss = session::dismissLowerQuality, headline = lowerWhy?.short?.text() ?: stringResource(Res.string.player_screen_keeps_buffering))
        val skipOffer by session.skipOffer.collectAsState()
        if (!inPip && !small) RepackagePrompt(skipOffer && lowerOffer == null && skipNow == null && !showUpNext, onRepackage = session::repackageForSkipping, onDismiss = session::dismissSkipOffer)
        val stutterOffer by session.stutterOffer.collectAsState()
        if (!inPip && !small) StutterPrompt(stutterOffer?.takeIf { lowerOffer == null && !skipOffer && skipNow == null && !showUpNext }, onFix = session::takeStutterFix, onDismiss = session::dismissStutter)
        if (!small) SkipButton(skipNow) {
            item?.let { i -> actions.container.skipWatch.skipped(i.id, it, dev.nitrate.android.nowMs()) }
            session.seekTo(it.endMs)
        }
        // Going straight back into what was just skipped tells the Companion it was found wrong.
        LaunchedEffect(progress.positionMs / 1000) { item?.let { i -> actions.container.skipWatch.position(i.id, progress.positionMs, dev.nitrate.android.nowMs()) } }
        if (showUpNext && next != null && !small) {
            val remaining = ((progress.durationMs - progress.positionMs) / 1000).toInt()
            UpNextCard(next, actions.server, seconds = remaining.coerceIn(5, 15).takeIf { !film }, onPlay = { playNext(next) }, onHide = { upNextHidden = true }, onCountdownEnd = { rollOn(next) }, playlist = upNextFrom)
        }
        // Scenes in the credits: skipped to when the credits start (not in a watch-together group,
        // where a seek moves everyone), else offered; a heads-up when only the tags know of one.
        val autoSkip = LocalDisplayPrefs.current.creditScenes && syncGroup == null && groupSession == null
        val skipper = remember(creditScenes, autoSkip) { creditScenes?.let { dev.nitrate.core.playback.CreditSkipper(it, autoSkip) } }
        var creditAction by remember(item?.id) { mutableStateOf<dev.nitrate.core.playback.CreditSkipper.Action?>(null) }
        LaunchedEffect(skipper, progress.positionMs / 500) {
            val a = skipper?.at(progress.positionMs) ?: return@LaunchedEffect
            if (a is dev.nitrate.core.playback.CreditSkipper.Action.Skip) session.seekTo(a.toMs)
            creditAction = a
        }
        if (!small) CreditSceneBanner(creditAction.takeIf { scrub == null && !showUpNext }, onAct = { a ->
            when (a) {
                is dev.nitrate.core.playback.CreditSkipper.Action.Skip -> session.seekTo(a.backMs)
                is dev.nitrate.core.playback.CreditSkipper.Action.Offer -> session.seekTo(a.toMs)
                else -> Unit
            }
        }) { creditAction = null }
        if (small) {
            val label = when (creditAction) {
                is dev.nitrate.core.playback.CreditSkipper.Action.Skip -> stringResource(Res.string.player_overlays_watch_credits)
                is dev.nitrate.core.playback.CreditSkipper.Action.Offer -> stringResource(Res.string.player_overlays_skip_to_it)
                else -> null
            }
            SmallPictureOverlay(
                session.controls,
                next = next.takeIf { showUpNext }, nextSeconds = ((progress.durationMs - progress.positionMs) / 1000).toInt().coerceIn(5, 15).takeIf { !film },
                onPlayNext = { next?.let { playNext(it) } }, onHideNext = { upNextHidden = true }, onCountdownEnd = { next?.let { rollOn(it) } },
                skip = skipNow, onSkip = {
                    item?.let { i -> actions.container.skipWatch.skipped(i.id, it, dev.nitrate.android.nowMs()) }
                    session.seekTo(it.endMs)
                },
                offer = label?.let { l -> l to {
                    when (val a = creditAction) {
                        is dev.nitrate.core.playback.CreditSkipper.Action.Skip -> session.seekTo(a.backMs)
                        is dev.nitrate.core.playback.CreditSkipper.Action.Offer -> session.seekTo(a.toMs)
                        else -> Unit
                    }
                    creditAction = null
                } },
                error = error?.text(),
            )
            // The offer goes by itself, as the full-size banner does.
            LaunchedEffect(creditAction) { if (creditAction != null) { kotlinx.coroutines.delay(10_000); creditAction = null } }
        }
        scrub?.let { s -> item?.let { TrickplayPreview(actions.server, it.id, trickplay, s.positionMs, s.x, s.barTop) } }

        // A stereo film or episode is playing on a new output with more than two speakers: a quiet
        // note once a day per output (never a dialog over the video); "Set up" asks.
        val output by session.soundOutput.collectAsState()
        val stereoNow = session.audioPath.collectAsState().value.inChannels == 2 && session.item.collectAsState().value?.mediaKind != dev.nitrate.core.model.MediaKind.AUDIO
        var speakerBanner by remember { mutableStateOf<dev.nitrate.core.playback.SoundOutput?>(null) }
        var speakerAsk by remember { mutableStateOf<dev.nitrate.core.playback.SoundOutput?>(null) }
        LaunchedEffect(output?.key, stereoNow) {
            val o = output ?: return@LaunchedEffect
            val s = playbackSettings
            if (stereoNow && s.upmixStereo && dev.nitrate.core.playback.Speakers.shouldAsk(o, s.speakerLayouts, s.speakerAskLater, System.currentTimeMillis())) {
                speakerBanner = o
                actions.container.playbackSettings.update { it.copy(speakerAskLater = dev.nitrate.core.playback.Speakers.askLater(it.speakerAskLater, o, System.currentTimeMillis())) }
            }
        }
        speakerBanner?.takeIf { !small }?.let { o -> SpeakersBanner(o, onSetUp = { speakerAsk = o }, onDone = { speakerBanner = null }) }
        speakerAsk?.let { o ->
            SpeakersQuestion(o, onAnswer = { l ->
                speakerAsk = null
                actions.scope.launch { actions.container.playbackSettings.update { it.copy(speakerLayouts = it.speakerLayouts + (o.key to l)) } }
            }, onLater = { speakerAsk = null })
        }

        stillAsk?.let { next ->
            val rewind = remember(next) { still.rewind() }
            StillWatchingPrompt(
                next = next,
                rewind = rewind,
                onKeepWatching = { stillAsk = null; still.clear(); playNext(next) },
                onGoBack = {
                    stillAsk = null
                    actions.scope.launch {
                        rewind?.let { actions.container.rewindStillWatching(it) }
                        val back = rewind?.let { actions.container.titleAfter(it) }
                        if (back != null) playNext(back) else onExit()
                    }
                },
                onStop = { stillAsk = null; still.clear(); onExit() },
                onNoAnswer = {
                    // Dozed off: put things back as they were at the last press, and stop.
                    actions.scope.launch {
                        rewind?.let { actions.container.rewindStillWatching(it) }
                        onExit()
                    }
                },
            )
        }

        notice?.takeIf { !small }?.let {
            Text(
                it.text(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center).padding(24.dp).width(420.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(16.dp),
            )
        }
        error?.takeIf { !small }?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp)) }
        if (testPlay != null) Text(
            testLeft?.let { stringResource(Res.string.player_screen_test_play_left, (it + 999) / 1000) } ?: stringResource(Res.string.player_screen_test_play_starting),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 48.dp, end = 16.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 8.dp),
        )
        if (groupChat != null && chatAvailable && !chatOpen && !small) NoteToasts(groupChat.popups, Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
        if (!inPip) SessionOverlay(sessionPlayback, actions.container, Modifier.matchParentSize())
    }
    if (withOpen && !easy && withChip != null) {
        PlayerGroupSheet(actions, company, withChip, item, positionMs = { session.player.currentPosition }) { withOpen = false }
    }

    val p = plan
    when {
        p == null || dialog == PlayerDialog.NONE -> Unit
        dialog == PlayerDialog.AUDIO -> TrackPicker(stringResource(Res.string.player_screen_audio), p.source.audioChoices(session.trackLabels(p)), p.audioIndex, { session.selectTrack(StreamKind.AUDIO, it); dialog = PlayerDialog.NONE }) { dialog = PlayerDialog.NONE }
        dialog == PlayerDialog.SUBTITLES -> TrackPicker(stringResource(Res.string.player_screen_subtitles), p.source.subtitleChoices(session.trackLabels(p)), p.subtitleIndex, { session.selectTrack(StreamKind.SUBTITLE, it); dialog = PlayerDialog.NONE }) { dialog = PlayerDialog.NONE }
        dialog == PlayerDialog.CHAPTERS && item != null -> ChapterSheet(item!!, actions.server, session.player.currentPosition, onSeek = { session.seekTo(it); dialog = PlayerDialog.NONE }) { dialog = PlayerDialog.NONE }
        dialog == PlayerDialog.MORE -> PlayerMoreSheet(
            actions = actions,
            session = session,
            sleepAt = sleepAt,
            sleepAtEnd = sleepAtEnd,
            onSleep = { at, end -> sleepAt = at; sleepAtEnd = end },
            onPictureInPicture = { dialog = PlayerDialog.NONE; pip.enterNow(aspect) },
            onPlayedElsewhere = { dialog = PlayerDialog.NONE; onExit() },
            onDismiss = { dialog = PlayerDialog.NONE },
        )
        dialog == PlayerDialog.FIX -> {
            val diagnosis by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackDiagnosis?>(null, p) {
                value = session.diagnosis(actions.container.capabilities)
            }
            PlaybackFixDialog(
                diagnosis = diagnosis,
                error = null,
                onFix = { fix -> session.applyFix(fix); dialog = PlayerDialog.NONE },
                onDismiss = { dialog = PlayerDialog.NONE },
                report = actions.container,
                playing = { session.report() },
            )
        }
        dialog == PlayerDialog.MEDIA_INFO -> {
            val text by androidx.compose.runtime.produceState<String?>(null, p) { value = session.mediaInfo(playbackSettings.subtitleStyle.styled) }
            MediaInfoDialog(text) { dialog = PlayerDialog.INFO }
        }
        dialog == PlayerDialog.INFO -> NitrateDialog(
            onDismissRequest = { dialog = PlayerDialog.NONE },
            title = { Text(stringResource(Res.string.player_screen_info)) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    val audioPath by session.audioPath.collectAsState()
                    val videoPath by androidx.compose.runtime.produceState<dev.nitrate.core.playback.VideoPath?>(null, session) { session.videoPath().collect { value = it } }
                    @Composable
                    fun rows(list: List<Pair<dev.nitrate.core.words.Words, dev.nitrate.core.words.Words>>) = list.forEach { (label, value) ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(label.text(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
                            Text(value.text(), style = MaterialTheme.typography.bodyMedium, color = if (label.key.endsWith("_note")) accentColor() else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    val quality by session.quality.collectAsState()
                    // In the order the picture travels: the file, the server, this device, the screen.
                    p.infoSections(videoDecoder, audioDecoder, soundPassedThrough = audioPath.delivery == dev.nitrate.core.playback.AudioDelivery.BITSTREAM, quality = quality, video = videoPath).forEachIndexed { i, section ->
                        Text(section.title.text(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (i == 0) 0.dp else 12.dp, bottom = 4.dp))
                        rows(section.rows)
                    }
                    val sound = audioPath.rows()
                    if (sound.isNotEmpty()) {
                        Text(stringResource(Res.string.player_screen_audio), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        rows(sound)
                    }
                    dev.nitrate.showviews.LiveChannelMeters(
                        session.channelMeters::levels, { session.channelMeters.listening = it },
                        dev.nitrate.showviews.MeterStyle(
                            title = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                            label = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                            value = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            bar = accentColor(),
                            track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                            peak = MaterialTheme.colorScheme.onSurface,
                            labelWidth = 110.dp,
                        ),
                        channels = audioPath.outChannels, untouched = audioPath.delivery == dev.nitrate.core.playback.AudioDelivery.BITSTREAM,
                    )
                    // Every decision from the file to what left the device, and who made it.
                    val trail by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackTrail?>(null, session) {
                        while (true) {
                            value = runCatching { session.trail(actions.container.capabilities) }.getOrNull()
                            kotlinx.coroutines.delay(2_000)
                        }
                    }
                    trail?.let {
                        Text(stringResource(Res.string.player_screen_path), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        TrailView(it)
                    }
                    logMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor(), modifier = Modifier.padding(top = 10.dp)) }
                    androidx.compose.material3.OutlinedButton(onClick = { dialog = PlayerDialog.MEDIA_INFO }, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(CopyIcon, null, modifier = Modifier.size(16.dp))
                        Text(stringResource(Res.string.player_screen_media_info), modifier = Modifier.padding(start = 8.dp))
                    }
                    // Sound and picture knocked out of step (SyncWatch): the fixes for that, even when it plays as it is.
                    val outOfStep by session.syncWarning.collectAsState()
                    // Also while a format with no decoder of its own here plays as it is: Convert this time / Always convert.
                    val software = !local && dev.nitrate.core.playback.PlaybackDoctor.softwarePicture(p, actions.container.capabilities)
                    if (outOfStep != null || (p.method != dev.nitrate.core.model.PlayMethod.DIRECT_PLAY && !local) || software) {
                        androidx.compose.material3.OutlinedButton(onClick = { dialog = PlayerDialog.FIX }, modifier = Modifier.padding(top = 12.dp)) {
                            Text(when {
                                outOfStep != null -> stringResource(Res.string.player_screen_fix_sync)
                                p.method == dev.nitrate.core.model.PlayMethod.DIRECT_PLAY -> stringResource(Res.string.player_screen_fix_stutter)
                                else -> stringResource(Res.string.player_screen_fix_converting)
                            })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = PlayerDialog.NONE }) { Text(stringResource(Res.string.close)) } },
            dismissButton = {
                Row {
                    // A report with this playback in it (the one report dialog), or this playback's report out through the share sheet.
                    TextButton(onClick = { reportOf = session.report() }) { Text(stringResource(Res.string.problem_reports_open)) }
                    TextButton(onClick = {
                        logScope.launch {
                            val text = actions.container.playbackReport(session)
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(android.content.Intent.EXTRA_SUBJECT, getString(Res.string.player_screen_log_subject))
                                .putExtra(android.content.Intent.EXTRA_TEXT, text)
                            context.startActivity(android.content.Intent.createChooser(send, getString(Res.string.player_screen_log_share_title)))
                        }
                    }) { Text(stringResource(Res.string.player_screen_share)) }
                }
            },
        )
    }
}



