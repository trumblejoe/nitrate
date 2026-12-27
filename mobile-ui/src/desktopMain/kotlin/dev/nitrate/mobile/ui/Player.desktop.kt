package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.problem_reports_open
import dev.nitrate.mobile.ui.res.player_overlays_watch_credits
import dev.nitrate.mobile.ui.res.player_overlays_skip_to_it

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.playback.CreditSkipper
import dev.nitrate.core.playback.NextInCollection
import dev.nitrate.core.playback.PlaybackMoments
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.infoSections
import dev.nitrate.core.playback.subtitleChoices
import dev.nitrate.mobile.platform.DesktopVolume
import dev.nitrate.mobile.platform.DesktopWindow
import dev.nitrate.mobile.platform.PlatformBackHandler
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.desktop_player_hwdec_off
import dev.nitrate.mobile.ui.res.desktop_player_window_title
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.player_desktop_audio
import dev.nitrate.mobile.ui.res.player_desktop_back
import dev.nitrate.mobile.ui.res.player_desktop_cannot_play
import dev.nitrate.mobile.ui.res.player_desktop_chapters
import dev.nitrate.mobile.ui.res.player_desktop_copied_log
import dev.nitrate.mobile.ui.res.player_desktop_copy
import dev.nitrate.mobile.ui.res.player_desktop_exit_full_screen
import dev.nitrate.mobile.ui.res.player_desktop_full_screen
import dev.nitrate.mobile.ui.res.player_desktop_full_size
import dev.nitrate.mobile.ui.res.player_desktop_hide_lyrics
import dev.nitrate.mobile.ui.res.player_desktop_info
import dev.nitrate.mobile.ui.res.player_desktop_info_audio_processing
import dev.nitrate.mobile.ui.res.player_desktop_info_downloaded
import dev.nitrate.mobile.ui.res.player_desktop_info_graphics_card
import dev.nitrate.mobile.ui.res.player_desktop_info_path
import dev.nitrate.mobile.ui.res.player_desktop_info_player
import dev.nitrate.mobile.ui.res.player_desktop_info_playing
import dev.nitrate.mobile.ui.res.player_desktop_info_source
import dev.nitrate.mobile.ui.res.player_desktop_info_streaming
import dev.nitrate.mobile.ui.res.player_desktop_info_stuttering
import dev.nitrate.mobile.ui.res.player_desktop_info_this_computer
import dev.nitrate.mobile.ui.res.player_desktop_info_why_converting
import dev.nitrate.mobile.ui.res.player_desktop_loading
import dev.nitrate.mobile.ui.res.player_desktop_lyrics
import dev.nitrate.mobile.ui.res.player_desktop_more
import dev.nitrate.mobile.ui.res.player_desktop_mute
import dev.nitrate.mobile.ui.res.player_desktop_muted
import dev.nitrate.mobile.ui.res.player_desktop_pause
import dev.nitrate.mobile.ui.res.player_desktop_pip
import dev.nitrate.mobile.ui.res.player_desktop_play
import dev.nitrate.mobile.ui.res.player_desktop_subtitles
import dev.nitrate.mobile.ui.res.player_desktop_timeline
import dev.nitrate.mobile.ui.res.player_desktop_timeline_state
import dev.nitrate.mobile.ui.res.player_desktop_unmute
import dev.nitrate.mobile.ui.res.player_desktop_volume
import dev.nitrate.mobile.ui.res.player_desktop_write
import dev.nitrate.mobile.ui.res.player_overlays_buffering
import dev.nitrate.mobile.ui.res.player_screen_test_play_left
import dev.nitrate.mobile.ui.res.player_screen_test_play_starting
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The desktop player: libmpv (LGPL build) for the picture and sound, Nitrate's own controls over
 * it. Plays [itemId] from its resume point (or the start, or [startMs]); [local] plays a download.
 * Without libmpv (a build that has none) it says so.
 */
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
    val factory = DesktopMpv.factory
    if (factory == null) {
        NoPlayer(onExit)
        return
    }
    val container = actions.container
    val settings = remember(container) { DesktopPlayerSettings.shared(container.platform.filesDir) }
    // Clearer dialogue and Night work on decoded sound: nothing goes to the receiver untouched while either is on.
    val soundMode = container.playbackSettings.settings.collectAsState(null).value?.let(dev.nitrate.core.playback.SoundMode::of)
    val session = remember(itemId) {
        val s = settings.values.value
        val player = factory(
            MpvConfig(
                output = DesktopPlayerSettings.output,
                hardwareDecoding = s.hardwareDecoding,
                spdif = if (soundMode != null && soundMode != dev.nitrate.core.playback.SoundMode.NORMAL) "" else dev.nitrate.core.playback.DesktopPlayback.spdifOption(s.bitstream),
                volume = s.volume,
                userAgent = "Nitrate/${container.platform.identity.version}",
            ),
        )
        DesktopPlayerSession(container, reported = clipEndMs == null && testPlay == null, player = player, keepsLog = testPlay == null, testPlay = testPlay != null)
    }
    DisposableEffect(session) {
        // Written as it starts, removed when the player closes cleanly: if the app dies while playing,
        // the next start says so and offers a report (LastRunNotice).
        val s = settings.values.value
        PlayingMarker.started(PlayingMarker.Note(title = "", output = DesktopPlayerSettings.output, mediaOverlay = s.mediaOverlay && DesktopMediaControls.system != null && clipEndMs == null && testPlay == null))
        // A test play is loaded below, once the title's length is known.
        if (testPlay != null) Unit
        else if (local) session.loadLocal(itemId, fromStart, startMs) else session.load(itemId, fromStart, startMs)
        session.setVolume(settings.values.value.volume)
        container.remote.active = session
        DesktopVolume.handler = session::adjustVolume
        onDispose {
            if (container.remote.active === session) container.remote.active = null
            if (DesktopVolume.handler != null) DesktopVolume.handler = null
            settings.update { it.copy(volume = session.volume.value) }
            session.release()
            PlayingMarker.stopped()
        }
    }
    // A test play: a short stretch a few minutes in, then what happened on the way out, for the overview.
    var testLeft by remember(itemId) { mutableStateOf<Long?>(null) }
    if (testPlay != null) LaunchedEffect(session) {
        val result = session.runTestPlay(itemId, container.capabilities) { testLeft = it }
        testPlay(result)
        if (result.error != null) onExit() else onEnded()
    }
    DesktopPlayer(actions, session, settings, local, onExit, onEnded, onPlayNext, clipEndMs, testPlay != null, testLeft)
}

/** No libmpv in this build: what's missing, and back. */
@Composable
private fun NoPlayer(onExit: () -> Unit) {
    PlatformBackHandler(onBack = onExit)
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(24.dp)) {
            Text(stringResource(Res.string.player_desktop_cannot_play), color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(androidx.compose.runtime.produceState("", DesktopMpv.missing) { value = mpvMissingText(DesktopMpv.missing) }.value, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
            Button(onClick = onExit) { Text(stringResource(Res.string.player_desktop_back)) }
        }
    }
}

/** What's open over the video besides the controls. */
private enum class Panel { AUDIO, SUBTITLES, CHAPTERS, MORE, INFO, GROUP, CHAT }

/**
 * The player's screen for a [session]: the video, Nitrate's controls (shown on mouse movement,
 * hidden after a few seconds while playing), the keyboard (Space/K play-pause, ←/→ 10 s (with
 * Shift 30 s), ↑/↓ volume, M mute, F or a double-click full screen, Esc back), and the shared
 * overlays: skip intro/recap, Up Next, scenes in the credits, "Still watching?", group chat notes,
 * the With chip, a second subtitle line.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DesktopPlayer(
    actions: AppActions,
    session: DesktopPlayerSession,
    settings: DesktopPlayerSettings,
    local: Boolean,
    onExit: () -> Unit,
    onEnded: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)?,
    clipEndMs: Long?,
    testPlay: Boolean = false,
    /** A test play's time still to go; null until it starts. */
    testLeftMs: Long? = null,
) {
    val container = actions.container
    val item by session.item.collectAsState()
    val plan by session.plan.collectAsState()
    val error by session.error.collectAsState()
    val positionMs by session.positionMs.collectAsState()
    val durationMs by session.durationMs.collectAsState()
    val segments by session.segments.collectAsState()
    val creditScenes by session.creditScenes.collectAsState()
    val ended by session.ended.collectAsState()
    val paused by session.paused.collectAsState()
    val buffering by session.buffering.collectAsState()
    val easy = LocalDisplayPrefs.current.easyMode
    var panel by remember { mutableStateOf<Panel?>(null) }
    var upNext by remember(item?.id) { mutableStateOf<MediaItem?>(null) }
    var inPlaylist by remember(item?.id) { mutableStateOf(false) }
    // The playlist whose order Up Next follows (its name), for the card's heading.
    var upNextFrom by remember { mutableStateOf<String?>(null) }
    var upNextHidden by remember(item?.id) { mutableStateOf(false) }
    val fullscreen by DesktopWindow.fullscreen.collectAsState()
    val pip by DesktopWindow.pip.collectAsState()
    // Leaving the player (whatever way) leaves picture in picture.
    DisposableEffect(Unit) { onDispose { DesktopWindow.pip.value = false } }

    // Controls: up while the mouse moves or something's pressed, gone a few seconds later while playing.
    var shownAt by remember { mutableLongStateOf(dev.nitrate.android.nowMs()) }
    var controls by remember { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    fun touch() { controls = true; shownAt = dev.nitrate.android.nowMs() }
    // Where the mouse last was: Windows sends "moved" for a pointer that hasn't (as a window over
    // mpv's redraws, or another window shows), which kept the controls up for good; only a real
    // move counts.
    var mouseAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    LaunchedEffect(controls, shownAt, paused, panel, dragging) {
        if (!controls || paused || panel != null || dragging) return@LaunchedEffect
        kotlinx.coroutines.delay(HIDE_AFTER_MS)
        controls = false
    }

    // "Still watching?": asked instead of rolling on when nothing's been pressed for a while.
    val still = container.stillWatching
    var stillAsk by remember { mutableStateOf<MediaItem?>(null) }
    val playerPrefs by container.playbackSettings.settings.collectAsState(null)
    LaunchedEffect(item?.id) { item?.let { i -> if (clipEndMs == null && !testPlay) still.started(i.id, i.user.positionMs, i.user.played) } }
    DisposableEffect(session) {
        session.onInput = { session.item.value?.let { i -> still.input(i.id, session.currentMs(), i.user.played) } }
        onDispose { session.onInput = null }
    }
    fun pressed() { touch(); session.onInput?.invoke() }
    // Moving on to the next one: the chat stays as it was (ChatKeptOpen).
    fun playNext(next: MediaItem) {
        ChatKeptOpen.left(panel == Panel.CHAT)
        onPlayNext?.invoke(next)
    }
    fun rollOn(next: MediaItem) {
        if (playerPrefs?.askStillWatching != false && still.shouldAsk()) stillAsk = next
        else { still.rollingOn(next.id); playNext(next) }
    }

    // Windows' media overlay and the keyboard's media keys: what's playing, and its buttons (not for "Watch from here" or test plays).
    // Off in More → This PC.
    val overlayOn = settings.values.collectAsState().value.mediaOverlay
    if (clipEndMs == null && !testPlay && overlayOn) {
        val nextUp = upNext
        LaunchedEffect(item?.id, paused, nextUp?.id) {
            val i = item ?: return@LaunchedEffect
            runCatching { DesktopMediaControls.system?.show(DesktopMediaControls.shown(i, playing = !paused, canNext = nextUp != null && onPlayNext != null)) }
        }
        DisposableEffect(session) {
            DesktopMediaControls.handler = { b ->
                pressed()
                when (b) {
                    MediaButton.PLAY -> session.play()
                    MediaButton.PAUSE -> session.pause()
                    MediaButton.STOP -> onExit()
                    MediaButton.NEXT -> upNext?.let { n -> playNext(n) }
                    MediaButton.PREVIOUS -> session.seekBy(-10_000)
                    MediaButton.FAST_FORWARD -> session.seekBy(10_000)
                    MediaButton.REWIND -> session.seekBy(-10_000)
                }
            }
            onDispose {
                DesktopMediaControls.handler = null
                runCatching { DesktopMediaControls.system?.clear() }
            }
        }
    }

    // Sleep timer: pauses at a time, or stops at the end of this instead of rolling on.
    var sleepAt by remember { mutableStateOf<Long?>(null) }
    var sleepAtEnd by remember { mutableStateOf(false) }
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - dev.nitrate.android.nowMs()).coerceAtLeast(0))
        session.pause()
        sleepAt = null
    }

    // A "Watch from here" stretch ends at its end; an episode rolls on (unless Up Next was put away); else it ends.
    LaunchedEffect(positionMs, ended) {
        val next = upNext
        when {
            // A test play ends itself (runTestPlay).
            testPlay -> Unit
            clipEndMs != null && positionMs >= clipEndMs -> onEnded()
            !ended -> Unit
            sleepAtEnd -> onExit()
            clipEndMs == null && next != null && (next.isEpisode || inPlaylist) && onPlayNext != null && !upNextHidden -> rollOn(next)
            else -> onEnded()
        }
    }
    // What comes next: the following episode, the playlist's next, or the next film of a small collection.
    LaunchedEffect(item?.id) {
        val current = item ?: return@LaunchedEffect
        upNextFrom = null
        // A channel with a group: the channel says what follows, once this ends.
        if (container.groupSessions.rollsOn(current.id)) return@LaunchedEffect
        // A sitting of a playlist (started from it; queues too, so its own record counts it): its order decides. Asked first.
        val ctx = if (!local && clipEndMs == null && !testPlay) runCatching { container.playlists.contextOf(current) }.getOrNull() else null
        if (onPlayNext == null) return@LaunchedEffect
        if (ctx != null) {
            inPlaylist = true
            upNext = ctx.next
            upNextFrom = ctx.name
            return@LaunchedEffect
        }
        upNext = when {
            current.kind == ItemKind.MOVIE -> runCatching { actions.server.nextInCollection(current) }.getOrNull()
            local -> container.downloads.nextDownloaded(current)
            current.isEpisode -> current.seriesId?.let { s -> runCatching { dev.nitrate.core.episodes.UpNext.after(current, actions.server.allEpisodes(s)) }.getOrNull() }
            else -> null
        }
    }

    // Group chat (Companion) and who this is watched with, as on the other players.
    // Live chat in a Group Watch Session (or, kept for older apps, a SyncPlay group).
    val syncGroup = container.syncPlay.group.collectAsState().value
    val groupSession = container.groupSessions.current.collectAsState().value
    val chatGroup = container.chat.groupId.collectAsState().value?.takeIf { !local && ((groupSession != null && it == groupSession.id) || (syncGroup != null && it == syncGroup.id)) }
    val groupChat = if (easy) null else rememberGroupChat(actions, item?.id, enabled = !local && clipEndMs == null && !testPlay) { session.currentMs() }
    val chatAvailable = groupChatAvailable(groupChat, chatGroup != null)
    val company = rememberWatchCompany(
        actions, item, enabled = !local && clipEndMs == null && !testPlay, groupChat,
        positionMs = { session.currentMs() }, durationMs = { session.durationMs.value },
        segments = { session.segments.value },
    )
    val withChip = company?.chip?.collectAsState()?.value
    // A Group Watch Session on this part: the countdown, reports, and the others' pauses and jumps offered.
    val sessionPlayback = rememberSessionPlayback(
        container, item?.id, enabled = !local && clipEndMs == null && !testPlay,
        position = { session.currentMs() }, paused = { session.isPaused },
        play = { if (session.isPaused) session.togglePlay() }, pause = { session.pause() }, seekTo = { session.seekTo(it) },
    )

    // The writing pane beside the video (Writing plugin): Write or Ctrl+E, as on the phone.
    val enabledPlugins by container.plugins.enabledIds.collectAsState(emptySet())
    val canWrite = !testPlay && clipEndMs == null && dev.nitrate.core.writing.WritingPlugin.id in enabledPlugins
    var writing by remember { mutableStateOf(false) }
    val toggleWriting = if (canWrite) ({ writing = !writing; touch() }) else null
    // A song's lyrics, when the server has them; shown over the picture when asked for.
    val lyrics by androidx.compose.runtime.produceState<dev.nitrate.core.music.Lyrics?>(null, item?.id) {
        value = item?.takeIf { it.mediaKind == dev.nitrate.core.model.MediaKind.AUDIO }?.let { runCatching { actions.server.lyrics(it.id) }.getOrNull() }
    }
    var showLyrics by remember { mutableStateOf(false) }

    fun back() {
        when {
            panel != null -> panel = null
            writing -> writing = false
            pip -> DesktopWindow.pip.value = false
            fullscreen -> DesktopWindow.fullscreen.value = false
            else -> onExit()
        }
    }
    PlatformBackHandler(onBack = ::back)

    val focus = remember { FocusRequester() }
    val keys = rememberUpdatedState { e: KeyEvent -> handleKey(e, session, ::pressed, ::back, toggleWriting) }

    // Where the video is in the window (AWT units): the controls' own window covers just that.
    var videoArea by remember { mutableStateOf<java.awt.Rectangle?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val videoAspect = plan?.source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }
        ?.let { v -> v.width?.takeIf { it > 0 }?.let { w -> v.height?.takeIf { it > 0 }?.let { h -> w.toFloat() / h } } }
    // The chat beside the picture (or under it in a tall window), in place of the writing pane.
    val chatPane = panel == Panel.CHAT && !easy && groupChat != null && chatAvailable
    LaunchedEffect(item?.id, chatAvailable) { if (chatAvailable && ChatKeptOpen.take()) panel = Panel.CHAT }
    // Writing has the window and the picture plays on small (unless another split is chosen in it).
    val small = writing && canWrite && !chatPane && !pip && (playerPrefs?.writingSplit ?: dev.nitrate.core.playback.WritingSplit.AUTO) == dev.nitrate.core.playback.WritingSplit.AUTO
    PlayerLayout(
        writing = !pip && (chatPane || writing && canWrite),
        split = if (chatPane) dev.nitrate.core.playback.WritingSplit.AUTO else playerPrefs?.writingSplit ?: dev.nitrate.core.playback.WritingSplit.AUTO,
        videoAspect = videoAspect,
        // Ctrl+E from the pane (it's in the main window; the controls' window has its own keys).
        modifier = Modifier.onPreviewKeyEvent { e ->
            if (toggleWriting != null && e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.E) { toggleWriting(); true } else false
        },
        pane = { picture ->
            if (chatPane && groupChat != null) PlayerChatPane(
                actions, withChip, item, groupChat,
                chatTitle = groupSession?.title ?: syncGroup?.name ?: groupChat.groups.collectAsState().value.firstOrNull()?.title,
                positionMs = { session.currentMs() },
            ) { panel = null }
            else WritingScreen(
                actions, onBack = { writing = false }, pane = true, playback = session.controls,
                headerActions = {
                    SplitChooser(playerPrefs?.writingSplit ?: dev.nitrate.core.playback.WritingSplit.AUTO) { choice ->
                        actions.scope.launch { container.playbackSettings.update { it.copy(writingSplit = choice) } }
                    }
                },
                picture = picture,
            )
        },
        small = small,
    ) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { c ->
            val b = c.boundsInWindow()
            videoArea = java.awt.Rectangle((b.left / density).toInt(), (b.top / density).toInt(), (b.width / density).toInt(), (b.height / density).toInt())
        })
        session.player.Video(Modifier.fillMaxSize())
        OverlayHost(native = session.player.nativeWindow, area = videoArea.takeUnless { small && stillAsk != null }, takeFocus = { !writing && panel != Panel.CHAT }) {
            Box(
                Modifier.fillMaxSize()
                    // Almost clear rather than clear: a window drawn fully transparent lets clicks through to mpv's.
                    .background(Color.Black.copy(alpha = 0.004f))
                    .focusRequester(focus).focusable()
                    .onPreviewKeyEvent { keys.value(it) }
                    .onPointerEvent(PointerEventType.Move) { e ->
                        val at = e.changes.firstOrNull()?.position
                        if (at != null && at != mouseAt) { mouseAt = at; touch() }
                    }
                    .pointerHoverIcon(if (controls) PointerIcon.Default else HiddenCursor)
                    .pointerInput(session) {
                        detectTapGestures(
                            onTap = { if (small) Unit else if (controls) { session.togglePlay(); pressed() } else touch() },
                            onDoubleTap = { if (DesktopWindow.pip.value) DesktopWindow.pip.value = false else DesktopWindow.toggleFullscreen(); touch() },
                        )
                    }
                    .testTag("player"),
            ) {
                // The controls take the keys as the player opens and when the writing pane closes
                // (here, composed with them: the split layout composes its parts in its own pass).
                LaunchedEffect(writing) { if (!writing) runCatching { focus.requestFocus() } }
                // Scenes in the credits: skipped to when sure (and allowed), else offered or a heads-up.
                val next = upNext
                val film = next != null && !next.isEpisode && !inPlaylist
                val upNextAt = (if (film) NextInCollection.offerAtMs(durationMs, segments, item?.chapters.orEmpty()) else PlaybackMoments.upNextAtMs(durationMs, segments))
                    .let { at -> creditScenes?.upNextAt(at, durationMs) ?: at }
                val showUpNext = next != null && onPlayNext != null && !upNextHidden && !sleepAtEnd && upNextAt != null && positionMs >= upNextAt

                val secondInScript by session.secondInScript.collectAsState()
                session.secondSubtitle.collectAsState().value?.takeIf { it.index != secondInScript && !small }?.let { second ->
                    dev.nitrate.core.playback.SecondSubtitles.at(second.cues, positionMs)?.let { line ->
                        Text(
                            line, color = Color.White,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize * (playerPrefs?.subtitleStyle?.scale ?: 1f)),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 24.dp, end = 24.dp)
                                .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                lyrics?.takeIf { showLyrics && !pip && !small }?.let { LyricsView(it, positionMs, onSeek = { ms -> session.seekTo(ms); pressed() }) }

                // Picture in picture: only play/pause and the way back, over the video.
                if (pip) AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = { session.togglePlay(); pressed() }) {
                                Icon(if (paused) Icons.Default.PlayArrow else PauseIcon, if (paused) stringResource(Res.string.player_desktop_play) else stringResource(Res.string.player_desktop_pause), tint = Color.White, modifier = Modifier.size(36.dp))
                            }
                            TextButton(onClick = { DesktopWindow.pip.value = false; pressed() }) { Text(stringResource(Res.string.player_desktop_full_size), color = Color.White) }
                        }
                    }
                }
                if (!pip && !small) AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        TopBar(
                            item = item, plan = plan != null && clipEndMs == null, easy = easy,
                            chapters = !easy && item?.chapters.orEmpty().isNotEmpty(),
                            chat = groupChat?.takeIf { chatAvailable }, withChip = withChip,
                            onBack = { pressed(); onExit() }, onPanel = { pressed(); panel = it },
                            onWrite = toggleWriting?.takeIf { !writing && !easy },
                            lyricsShown = showLyrics.takeIf { lyrics != null }, onLyrics = { showLyrics = !showLyrics; pressed() },
                        )
                        BottomBar(
                            actions, session, item, positionMs, durationMs, paused, fullscreen,
                            onDragging = { dragging = it; touch() }, onPressed = ::pressed,
                        )
                    }
                }

                val skipNow = PlaybackMoments.skippable(segments, positionMs).takeIf { !showUpNext && clipEndMs == null && !testPlay }
                val lowerOffer by session.travel.offer.collectAsState()
                val lowerWhy by session.travel.why.collectAsState()
                if (!small) LowerQualityPrompt(lowerOffer?.takeIf { skipNow == null && !showUpNext }, onLower = session::lowerQuality, onDismiss = session.travel::dismiss, headline = lowerWhy?.short?.text() ?: stringResource(Res.string.player_overlays_buffering))
                val skipOffer by session.skipOffer.collectAsState()
                if (!small) RepackagePrompt(skipOffer && lowerOffer == null && skipNow == null && !showUpNext, onRepackage = session::repackageForSkipping, onDismiss = session::dismissSkipOffer)
                session.notice.collectAsState().value?.takeIf { !small }?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 24.dp).widthIn(max = 420.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(16.dp),
                    )
                }
                if (clipEndMs == null && !small) SkipButton(skipNow) {
                    item?.let { i -> container.skipWatch.skipped(i.id, it, dev.nitrate.android.nowMs()) }
                    session.seekTo(it.endMs)
                }
                if (!testPlay) LaunchedEffect(positionMs / 1000) { item?.let { i -> container.skipWatch.position(i.id, positionMs, dev.nitrate.android.nowMs()) } }
                if (showUpNext && next != null && !small) {
                    val remaining = ((durationMs - positionMs) / 1000).toInt()
                    UpNextCard(next, actions.server, seconds = remaining.coerceIn(5, 15).takeIf { !film }, onPlay = { pressed(); playNext(next) }, onHide = { pressed(); upNextHidden = true }, onCountdownEnd = { rollOn(next) }, playlist = upNextFrom)
                }

                val autoSkip = LocalDisplayPrefs.current.creditScenes && syncGroup == null && groupSession == null
                val skipper = remember(creditScenes, autoSkip) { creditScenes?.let { CreditSkipper(it, autoSkip) } }
                var creditAction by remember(item?.id) { mutableStateOf<CreditSkipper.Action?>(null) }
                LaunchedEffect(skipper, positionMs / 500) {
                    if (clipEndMs != null || testPlay) return@LaunchedEffect
                    val a = skipper?.at(positionMs) ?: return@LaunchedEffect
                    if (a is CreditSkipper.Action.Skip) session.seekTo(a.toMs)
                    creditAction = a
                }
                if (!small) CreditSceneBanner(creditAction.takeIf { !showUpNext }, onAct = { a ->
                    when (a) {
                        is CreditSkipper.Action.Skip -> session.seekTo(a.backMs)
                        is CreditSkipper.Action.Offer -> session.seekTo(a.toMs)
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
                        next = next.takeIf { showUpNext }, nextSeconds = ((durationMs - positionMs) / 1000).toInt().coerceIn(5, 15).takeIf { !film },
                        onPlayNext = { next?.let { playNext(it) } }, onHideNext = { upNextHidden = true }, onCountdownEnd = { next?.let { rollOn(it) } },
                        skip = skipNow, onSkip = {
                            item?.let { i -> container.skipWatch.skipped(i.id, it, dev.nitrate.android.nowMs()) }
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
                        error = error,
                        // The click was on the controls' own window: the keys go back to the script.
                        onTapped = { DesktopWindow.frame?.requestFocus() },
                    )
                    // The offer goes by itself, as the full-size banner does.
                    LaunchedEffect(creditAction) { if (creditAction != null) { kotlinx.coroutines.delay(10_000); creditAction = null } }
                }
                if (groupChat != null && chatAvailable && panel != Panel.CHAT && !small) NoteToasts(groupChat.popups, Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
                SessionOverlay(sessionPlayback, container, Modifier.matchParentSize())

                if (testPlay) Text(
                    testLeftMs?.let { stringResource(Res.string.player_screen_test_play_left, (it + 999) / 1000) } ?: stringResource(Res.string.player_screen_test_play_starting),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 72.dp, end = 24.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 8.dp),
                )

                val loadingLabel = stringResource(Res.string.player_desktop_loading)
                when {
                    small && error != null -> Unit
                    error != null -> Column(
                        Modifier.align(Alignment.Center).background(Color(0xCC000000), RoundedCornerShape(12.dp)).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                        Button(onClick = onExit) { Text(stringResource(Res.string.player_desktop_back)) }
                    }
                    plan == null || buffering -> CircularProgressIndicator(Modifier.align(Alignment.Center).semantics { contentDescription = loadingLabel }, color = accentColor())
                }

                stillAsk?.let { nextUp ->
                    val rewind = remember(nextUp) { still.rewind() }
                    StillWatchingPrompt(
                        next = nextUp,
                        rewind = rewind,
                        onKeepWatching = { stillAsk = null; still.clear(); playNext(nextUp) },
                        onGoBack = {
                            stillAsk = null
                            actions.scope.launch {
                                rewind?.let { container.rewindStillWatching(it) }
                                val back = rewind?.let { runCatching { actions.server.getItem(it.back.itemId) }.getOrNull() }
                                if (back != null) playNext(back) else onExit()
                            }
                        },
                        onStop = { stillAsk = null; still.clear(); onExit() },
                        onNoAnswer = {
                            actions.scope.launch {
                                rewind?.let { container.rewindStillWatching(it) }
                                onExit()
                            }
                        },
                    )
                }

                val p = plan
                val close = { panel = null; runCatching { focus.requestFocus() }; Unit }
                when (panel) {
                    null -> Unit
                    Panel.AUDIO -> if (p != null) TrackPicker(stringResource(Res.string.player_desktop_audio), p.source.audioChoices(session.trackLabels(p)), p.audioIndex, { session.selectTrack(StreamKind.AUDIO, it); close() }, onDismiss = close)
                    Panel.SUBTITLES -> if (p != null) TrackPicker(stringResource(Res.string.player_desktop_subtitles), p.source.subtitleChoices(session.trackLabels(p)), p.subtitleIndex, { session.selectTrack(StreamKind.SUBTITLE, it); close() }, onDismiss = close)
                    Panel.CHAPTERS -> item?.let { ChapterSheet(it, container.server, session.currentMs(), onSeek = { at -> session.seekTo(at); close() }, onDismiss = close) }
                    Panel.INFO -> if (p != null) PlayerInfoDialog(session, p, local, onDismiss = close)
                    Panel.MORE -> if (p != null) DesktopPlayerMore(
                        session, settings, p, sleepAt, sleepAtEnd, onSleep = { at, end -> sleepAt = at; sleepAtEnd = end },
                        actions = actions,
                        // Sent to another device: the player here closes, the remote opens (PlayOnDevices).
                        onPlayedElsewhere = { close(); onExit() },
                        onDismiss = close,
                    )
                    Panel.GROUP -> if (!easy && withChip != null) PlayerGroupSheet(actions, company, withChip, item, positionMs = { session.currentMs() }, onDismiss = close)
                    // Beside the picture, in the player's split.
                    Panel.CHAT -> Unit
                }
            }
        }
    }
}

/** The keyboard in the player; true when it used the key. */
private fun handleKey(e: KeyEvent, session: DesktopPlayerSession, pressed: () -> Unit, back: () -> Unit, write: (() -> Unit)?): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    if (write != null && e.isCtrlPressed && e.key == Key.E) { write(); return true }
    val step = if (e.isShiftPressed) 30_000L else 10_000L
    when (e.key) {
        Key.Spacebar, Key.K, Key.MediaPlayPause -> session.togglePlay()
        Key.MediaPlay -> if (session.isPaused) session.togglePlay()
        Key.MediaPause -> session.pause()
        Key.DirectionLeft, Key.J -> session.seekBy(-step)
        Key.DirectionRight, Key.L -> session.seekBy(step)
        Key.DirectionUp -> session.setVolume(session.volume.value + 5)
        Key.DirectionDown -> session.setVolume(session.volume.value - 5)
        Key.M -> session.setMuted(!session.muted.value)
        Key.F -> DesktopWindow.toggleFullscreen()
        Key.P -> DesktopWindow.togglePip()
        Key.Escape -> back()
        else -> return false
    }
    pressed()
    return true
}

/**
 * Where the controls go: over frames Nitrate draws itself they're simply on top; over mpv's own
 * window (a native window inside Nitrate's, which nothing drawn in Nitrate's window can cover)
 * they go in [PlayerOverlayWindow].
 */
@Composable
private fun OverlayHost(native: Boolean, area: java.awt.Rectangle?, takeFocus: () -> Boolean, content: @Composable () -> Unit) {
    val owner = DesktopWindow.frame
    if (native && owner != null) PlayerOverlayWindow(owner, area, takeFocus, content) else content()
}

/**
 * The player's controls over mpv's own window: one see-through, undecorated window Nitrate makes,
 * owned by the main window (so it stays above it, hides when it's minimised and has no taskbar
 * entry of its own), placed over the main window's content and following it as it moves, resizes,
 * goes full screen or picture in picture. Made once as the player opens and closed with it; the
 * controls' own menus and dialogs are drawn inside it, so no other window comes and goes. (Every
 * popup as a window of its own, `compose.layers.type=WINDOW`, crashed in Compose's drawing of
 * those windows on 1.12 and sized them 1×1 on 1.13.) Keys reach the player here; the main window's
 * own (F11, Escape) are taken here too, and focus comes back here when the main window is activated.
 */
@Composable
fun PlayerOverlayWindow(
    owner: java.awt.Window,
    /** The video's part of [owner]'s content, in its coordinates (null: all of it; the writing pane takes the rest). */
    area: java.awt.Rectangle? = null,
    /** Whether the controls take the keys back when the main window is activated (not while the writing pane is being typed in). */
    takeFocus: () -> Boolean = { true },
    content: @Composable () -> Unit,
) {
    val currentArea by rememberUpdatedState(area)
    val currentTakeFocus by rememberUpdatedState(takeFocus)
    val windowTitle = org.jetbrains.compose.resources.stringResource(Res.string.desktop_player_window_title)
    androidx.compose.ui.awt.SwingDialog(
        visible = true,
        onPreviewKeyEvent = { DesktopWindow.shortcut(it) },
        onKeyEvent = { false },
        create = {
            androidx.compose.ui.awt.ComposeDialog(owner, java.awt.Dialog.ModalityType.MODELESS).apply {
                isUndecorated = true
                // Clear where nothing is drawn, so the video shows through (Windows' per-pixel transparency).
                runCatching { isTransparent = true }
                isResizable = false
                type = java.awt.Window.Type.UTILITY
                title = windowTitle
                placeOver(owner, area)
            }
        },
        dispose = { it.dispose() },
    ) {
        val dialog = window
        androidx.compose.runtime.DisposableEffect(owner, dialog) {
            val place = { dialog.placeOver(owner, currentArea) }
            val follow = object : java.awt.event.ComponentAdapter() {
                override fun componentMoved(e: java.awt.event.ComponentEvent) = place()
                override fun componentResized(e: java.awt.event.ComponentEvent) = place()
                override fun componentShown(e: java.awt.event.ComponentEvent) = place()
            }
            val states = java.awt.event.WindowStateListener { place() }
            // The main window brought forward (taskbar, Alt+Tab): the controls take the keys again.
            val focus = object : java.awt.event.WindowAdapter() {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent) {
                    if (dialog.isShowing && currentTakeFocus()) java.awt.EventQueue.invokeLater { dialog.toFront(); dialog.requestFocus() }
                }
            }
            val onTop = java.beans.PropertyChangeListener { dialog.isAlwaysOnTop = owner.isAlwaysOnTop }
            val pane = (owner as? javax.swing.RootPaneContainer)?.contentPane
            owner.addComponentListener(follow)
            pane?.addComponentListener(follow)
            owner.addWindowStateListener(states)
            owner.addWindowFocusListener(focus)
            owner.addPropertyChangeListener("alwaysOnTop", onTop)
            dialog.isAlwaysOnTop = owner.isAlwaysOnTop
            place()
            onDispose {
                owner.removeComponentListener(follow)
                pane?.removeComponentListener(follow)
                owner.removeWindowStateListener(states)
                owner.removeWindowFocusListener(focus)
                owner.removePropertyChangeListener("alwaysOnTop", onTop)
                // Back to the main window, which has the keys again once the player has gone.
                owner.toFront()
            }
        }
        // The video's area changed (the writing pane opened, closed or moved): the controls follow it.
        androidx.compose.runtime.LaunchedEffect(area) { dialog.placeOver(owner, area) }
        Box(Modifier.fillMaxSize()) { content() }
    }
}

/** Over [owner]'s content (where the player is), or [part] of it, in screen coordinates; nothing while it isn't on screen. */
private fun java.awt.Window.placeOver(owner: java.awt.Window, part: java.awt.Rectangle?) {
    if (!owner.isShowing) return
    val area: java.awt.Component = (owner as? javax.swing.RootPaneContainer)?.contentPane ?: owner
    val at = area.locationOnScreen
    if (part == null || part.width <= 0 || part.height <= 0) setBounds(at.x, at.y, area.width, area.height)
    else setBounds(at.x + part.x, at.y + part.y, part.width, part.height)
}

/** Back, the title, the group button and the player's menus. */
@Composable
private fun BoxScope.TopBar(
    item: MediaItem?, plan: Boolean, easy: Boolean, chapters: Boolean, chat: dev.nitrate.core.companion.TimelineChat?, withChip: dev.nitrate.core.partners.WithChip?,
    onBack: () -> Unit, onPanel: (Panel) -> Unit,
    /** Write beside the video (null: the Writing plugin is off, or the pane is open). */
    onWrite: (() -> Unit)? = null,
    /** Whether the lyrics show (null: this has none). */
    lyricsShown: Boolean? = null,
    onLyrics: () -> Unit = {},
) {
    Row(
        Modifier.align(Alignment.TopStart).fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent)))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.player_desktop_back), tint = Color.White) }
        Text(
            listOfNotNull(item?.displayTitle, item?.episodeLabel).joinToString(" · "),
            color = Color.White, style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        // The group button: who it counts for and Group Watch Sessions (easy mode: who it counts for, said); the chat its own button.
        GroupButton(withChip, easy, onOpen = { onPanel(Panel.GROUP) }, modifier = Modifier.padding(horizontal = 4.dp))
        if (chat != null && !easy) ChatButton(chat, onOpen = { onPanel(Panel.CHAT) })
        if (lyricsShown != null) TextButton(onClick = onLyrics) { Text(if (lyricsShown) stringResource(Res.string.player_desktop_hide_lyrics) else stringResource(Res.string.player_desktop_lyrics), color = Color.White) }
        if (onWrite != null) IconButton(onClick = onWrite) { Icon(Icons.Default.Edit, stringResource(Res.string.player_desktop_write), tint = Color.White) }
        if (plan) {
            TextButton(onClick = { onPanel(Panel.AUDIO) }) { Text(stringResource(Res.string.player_desktop_audio), color = Color.White) }
            TextButton(onClick = { onPanel(Panel.SUBTITLES) }) { Text(stringResource(Res.string.player_desktop_subtitles), color = Color.White) }
            if (chapters) TextButton(onClick = { onPanel(Panel.CHAPTERS) }) { Text(stringResource(Res.string.player_desktop_chapters), color = Color.White) }
            if (!easy) {
                TextButton(onClick = { onPanel(Panel.INFO) }) { Text(stringResource(Res.string.player_desktop_info), color = Color.White) }
                TextButton(onClick = { onPanel(Panel.MORE) }) { Text(stringResource(Res.string.player_desktop_more), color = Color.White) }
            }
        }
    }
}

/** The timeline (with scrub thumbnails on hover and drag), times, play/pause, jumps, volume and full screen. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BoxScope.BottomBar(
    actions: AppActions, session: DesktopPlayerSession, item: MediaItem?, positionMs: Long, durationMs: Long,
    paused: Boolean, fullscreen: Boolean, onDragging: (Boolean) -> Unit, onPressed: () -> Unit,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var hover by remember { mutableStateOf<Float?>(null) }
    var barX by remember { mutableStateOf(0f) }
    var barWidth by remember { mutableStateOf(1f) }
    var barTop by remember { mutableStateOf(0f) }
    val trickplay by session.trickplay.collectAsState()
    val volume by session.volume.collectAsState()
    val muted by session.muted.collectAsState()
    val duration = durationMs.coerceAtLeast(1)
    val timelineLabel = stringResource(Res.string.player_desktop_timeline)
    val timelineState = stringResource(Res.string.player_desktop_timeline_state, formatClock(positionMs), formatClock(durationMs))
    val volumeLabel = stringResource(Res.string.player_desktop_volume)
    val mutedLabel = stringResource(Res.string.player_desktop_muted)
    // Where the scrub preview points: the dragged spot, else the one under the mouse.
    (drag ?: hover)?.let { f ->
        item?.let { TrickplayPreview(actions.server, it.id, trickplay, (f * duration).toLong(), barX + f * barWidth, barTop) }
    }
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Slider(
            value = drag ?: (positionMs.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { drag = it; onDragging(true) },
            onValueChangeFinished = { drag?.let { session.seekTo((it * duration).toLong()) }; drag = null; onDragging(false); onPressed() },
            modifier = Modifier.fillMaxWidth()
                .onGloballyPositioned { c -> barX = c.positionInRoot().x; barWidth = c.size.width.toFloat().coerceAtLeast(1f); barTop = c.positionInRoot().y }
                .onPointerEvent(PointerEventType.Move) { e -> hover = (e.changes.first().position.x / barWidth).coerceIn(0f, 1f) }
                .onPointerEvent(PointerEventType.Exit) { hover = null }
                .semantics { contentDescription = timelineLabel; stateDescription = timelineState },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.togglePlay(); onPressed() }) {
                Icon(if (paused) Icons.Default.PlayArrow else PauseIcon, if (paused) stringResource(Res.string.player_desktop_play) else stringResource(Res.string.player_desktop_pause), tint = Color.White, modifier = Modifier.size(32.dp))
            }
            TextButton(onClick = { session.seekBy(-10_000); onPressed() }) { Text("−10 s", color = Color.White) }
            TextButton(onClick = { session.seekBy(10_000); onPressed() }) { Text("+10 s", color = Color.White) }
            Text(
                "${formatClock(drag?.let { (it * duration).toLong() } ?: positionMs)} / ${formatClock(durationMs)}",
                color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { session.setMuted(!muted); onPressed() }) { Text(if (muted) stringResource(Res.string.player_desktop_unmute) else stringResource(Res.string.player_desktop_mute), color = Color.White) }
            Slider(
                value = if (muted) 0f else volume / 130f,
                onValueChange = { session.setVolume((it * 130).toInt()); onPressed() },
                modifier = Modifier.width(120.dp).semantics { contentDescription = volumeLabel; stateDescription = if (muted) mutedLabel else "$volume%" },
            )
            TextButton(onClick = { DesktopWindow.pip.value = true; onPressed() }) { Text(stringResource(Res.string.player_desktop_pip), color = Color.White) }
            TextButton(onClick = { DesktopWindow.toggleFullscreen(); onPressed() }) {
                Text(if (fullscreen) stringResource(Res.string.player_desktop_exit_full_screen) else stringResource(Res.string.player_desktop_full_screen), color = Color.White)
            }
        }
    }
}

/** Info: how it plays (the server's decision) and what mpv says (decoder, picture, sound), refreshed each second. */
@Composable
private fun PlayerInfoDialog(session: DesktopPlayerSession, plan: dev.nitrate.core.model.PlaybackPlan, local: Boolean, onDismiss: () -> Unit) {
    var mpvRows by remember { mutableStateOf(session.player.describe()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1_000)
            mpvRows = session.player.describe()
        }
    }
    val decoding = remember(mpvRows) { session.player.decoding() }
    val processing = session.soundProcessing.collectAsState().value
    val processingText = processing?.text()
    val hwdecOff = stringResource(Res.string.desktop_player_hwdec_off)
    // This playback as a report, as the phone's Info sends: what was played and how, with mpv's readings.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    var logMessage by remember { mutableStateOf<String?>(null) }
    var reportOf by remember { mutableStateOf<dev.nitrate.android.PlayerReport?>(null) }
    reportOf?.let { r -> SendReportDialog(session.container, onDismiss = { reportOf = null }, playing = r) }
    // Info's Fix: the phone's "Why converting? / Stuttering?" helper, over this PC's play.
    var fixing by remember { mutableStateOf(false) }
    if (fixing) {
        val caps = session.container.capabilities
        val diagnosis by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackDiagnosis?>(null, plan) { value = session.diagnosis(caps) }
        PlaybackFixDialog(
            diagnosis = diagnosis,
            error = null,
            onFix = { fix -> session.applyFix(fix); fixing = false; onDismiss() },
            onDismiss = { fixing = false },
            report = session.container,
            playing = { session.report() },
        )
        return
    }
    // Every decision from the file to what left this PC, and who made it (refreshed while open).
    val trail by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackTrail?>(null, session) {
        while (true) {
            value = runCatching { session.trail(session.container.capabilities) }.getOrNull()
            kotlinx.coroutines.delay(2_000)
        }
    }
    // In the order the picture travels: the file, the server, this computer (mpv's own readings with it).
    val thisComputer = stringResource(Res.string.player_desktop_info_this_computer)
    val audioProcessing = stringResource(Res.string.player_desktop_info_audio_processing)
    val sections = listOf(stringResource(Res.string.player_desktop_info_playing) to listOf(stringResource(Res.string.player_desktop_info_player) to "mpv", stringResource(Res.string.player_desktop_info_source) to (if (local) stringResource(Res.string.player_desktop_info_downloaded) else stringResource(Res.string.player_desktop_info_streaming)))) +
        plan.infoSections(
            null, null, pictureWords = dev.nitrate.core.playback.Decoders.mpvPicture(decoding, stringResource(Res.string.player_desktop_info_graphics_card)), soundWords = dev.nitrate.core.playback.Decoders.mpvSound(decoding),
            quality = session.travel.quality.collectAsState().value,
            serverReport = session.serverReport.collectAsState().value,
        ).map { s ->
            val rows = s.rows.map { (k, v) -> k.text() to v.text() }
            if (s.title.key == "info_this_device") thisComputer to rows + listOfNotNull(processingText?.let { p -> audioProcessing to p }) + mpvRows.map { (k, v) -> k.text() to (if (k.key == "mpvinfo_hardware_decoding" && v == "no") hwdecOff else v) } else s.title.text() to rows
        }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.player_desktop_info)) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                sections.forEachIndexed { i, (title, rows) ->
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (i == 0) 0.dp else 10.dp, bottom = 4.dp))
                    rows.forEach { (label, value) ->
                        Row(Modifier.padding(vertical = 2.dp)) {
                            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
                            Text(value, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                // What each channel carries, live, as on Android; mpv's own measure, off once this closes.
                val into = plan.source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == plan.audioIndex }?.channels
                val layout by session.channelMeter.layout.collectAsState()
                dev.nitrate.showviews.LiveChannelMeters(
                    session.channelMeter::levels, { session.channelMeter.listening = it },
                    dev.nitrate.showviews.MeterStyle(
                        title = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                        label = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                        value = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        bar = accentColor(),
                        track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                        peak = MaterialTheme.colorScheme.onSurface,
                        labelWidth = 140.dp,
                    ),
                    channels = into, untouched = decoding.untouched, layout = layout,
                    note = decoding.audioChannels?.takeIf { out -> !decoding.untouched && into != null && out < into }?.let { out -> dev.nitrate.core.words.words("meters_before_mix", into!!, out) },
                )
                trail?.let {
                    Text(stringResource(Res.string.player_desktop_info_path), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    TrailView(it)
                }
                // Converting, or playing on the processor here: why, and what would change it.
                if (!local && (plan.method != dev.nitrate.core.model.PlayMethod.DIRECT_PLAY || dev.nitrate.core.playback.PlaybackDoctor.softwarePicture(plan, session.container.capabilities))) {
                    androidx.compose.material3.OutlinedButton(onClick = { fixing = true }, modifier = Modifier.padding(top = 12.dp)) {
                        Text(if (plan.method == dev.nitrate.core.model.PlayMethod.DIRECT_PLAY) stringResource(Res.string.player_desktop_info_stuttering) else stringResource(Res.string.player_desktop_info_why_converting))
                    }
                }
                logMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        dismissButton = {
            Row {
                // A report with this playback in it: the one report dialog, as everywhere.
                TextButton(onClick = { scope.launch { reportOf = session.report() } }) { Text(stringResource(Res.string.problem_reports_open)) }
                // A PC's share sheet: the clipboard.
                TextButton(onClick = {
                    scope.launch {
                        platform.copy(session.container.playbackReport(session.report()), "Nitrate playback log")
                        logMessage = getString(Res.string.player_desktop_copied_log)
                    }
                }) { Text(stringResource(Res.string.player_desktop_copy)) }
            }
        },
    )
}

private const val HIDE_AFTER_MS = 3_000L

/** No pointer while the controls are hidden over the video. */
private val HiddenCursor: PointerIcon by lazy {
    runCatching {
        PointerIcon(java.awt.Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "none"))
    }.getOrDefault(PointerIcon.Default)
}

/** Two bars (Material's core icons have no pause). */
private val PauseIcon: ImageVector by lazy {
    ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
            moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
        }
    }.build()
}
