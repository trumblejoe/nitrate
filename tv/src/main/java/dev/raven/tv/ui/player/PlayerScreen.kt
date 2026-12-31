package dev.raven.tv.ui.player

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusGroup
import dev.raven.tv.ui.isFirst
import dev.raven.tv.ui.record
import dev.raven.android.words.said
import dev.raven.android.words.text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import dev.raven.tv.R
import kotlinx.coroutines.flow.map
import dev.raven.android.playback.applySubtitleStyle
import dev.raven.core.playback.forLook
import dev.raven.android.playback.assSubtitles
import dev.raven.android.playback.pictureSubtitles
import dev.raven.android.playback.showCover
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.MediaServer
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.plugins.PlaybackControls
import dev.raven.tv.plugins.core.PanelPicture
import dev.raven.tv.plugins.core.PlayerPanel
import dev.raven.tv.plugins.core.PluginContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import dev.raven.android.playback.PlaybackSession
import dev.raven.android.report
import dev.raven.android.playback.runTestPlay
import dev.raven.core.model.MediaItem
import dev.raven.core.playback.audioChoices
import dev.raven.core.playback.subtitleChoices
import dev.raven.core.playback.CapabilityRules
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.model.StreamKind
import dev.raven.core.model.MediaKind
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.SubtitleDelivery



private enum class Panel { NONE, AUDIO, SUBTITLES, INFO, MORE, FIX, GROUP, CHAT }

/**
 * The whole chat left open as the player moved on to the next episode: it opens with it too
 * (once, within a few minutes). In memory only.
 */
private object ChatKeptOpen {
    private var open = false
    private var atMs = 0L

    fun left(open: Boolean) {
        this.open = open
        atMs = System.currentTimeMillis()
    }

    fun take(): Boolean {
        val kept = open && System.currentTimeMillis() - atMs < 5 * 60_000L
        open = false
        return kept
    }
}

/** The lists and the fixer, over the controls: they hold focus until they close. */
private val LIST_PANELS = setOf(Panel.AUDIO, Panel.SUBTITLES, Panel.FIX)

/** The With… button's place for focus (its label changes with who's watching). */
private const val WITH_KEY = "with"
private const val CHAT_KEY = "chat"

/** Keys that, with the controls hidden, only bring them back. */
private val OK_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
private val WAKE_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    repository: MediaServer,
    playbackSettings: PlaybackSettingsRepository,
    itemId: String,
    fromStart: Boolean,
    onExit: () -> Unit,
    onEnded: () -> Unit = onExit,
    /** Plugin panels that can open beside the video (e.g. the writing pane). */
    panels: List<PlayerPanel> = emptyList(),
    pluginContext: PluginContext? = null,
    /** Shared per-show language memory and the live-connection hub (remote commands). */
    trackMemory: dev.raven.core.playback.TrackMemoryStore? = null,
    remote: dev.raven.android.remote.RemoteControlHub? = null,
    startMs: Long? = null,
    /** Tracks another device asked for when it sent this here (null: the usual picks). */
    audioIndex: Int? = null,
    subtitleIndex: Int? = null,
    /** SyncPlay, kept for compatibility (older apps' groups): follows this device's group when it's in one. */
    syncPlay: dev.raven.core.syncplay.SyncPlayController? = null,
    /** "Send a report…" (the report panel, with this playback in it); null: not offered. */
    reports: dev.raven.android.AppContainer? = null,
    /** What this TV reports, for "Why converting?" (left out: no fixer). */
    capabilities: dev.raven.core.playback.DeviceCapabilities? = null,
    /** Watch-together chat (Companion plugin), live while this TV is in a SyncPlay group. */
    chat: dev.raven.core.companion.GroupChat? = null,
    /**
     * Group chat for this playback: the watch group's notes pinned along the title pop up as they're
     * reached, and the chat panel writes new ones here (Companion `notes`; live in a SyncPlay group too).
     */
    groupChat: dev.raven.core.companion.TimelineChat? = null,
    /** A stretch from [startMs] to here ("Watch from here" in Catch up), unreported, then it ends. */
    clipEndMs: Long? = null,
    /** The user's audio-description preference. */
    describedAudio: suspend () -> Boolean = { false },
    /** Plays the next episode, or the next film in a collection (null: nothing follows, e.g. in a queue). */
    onPlayNext: ((MediaItem) -> Unit)? = null,
    /** Plays an extra (trailer, featurette…) on top of this, coming back to where this was (null: no extras strip). */
    onPlayExtra: ((MediaItem, Long) -> Unit)? = null,
    /** "Still watching?" (episodes rolling on with nothing pressed), and putting things back. */
    stillWatching: dev.raven.core.playback.StillWatching? = null,
    stillWatchingRewind: ((dev.raven.core.playback.StillWatching.Rewind?, (MediaItem?) -> Unit) -> Unit)? = null,
    /**
     * A test play from the playback overview: [TestPlay.PLAY_MS] of the title a few minutes in,
     * unreported (like "Watch from here"), then its trail is handed here before the player leaves.
     */
    testPlay: ((dev.raven.core.playback.TestPlayResult) -> Unit)? = null,
    /** The playlist this title is being watched through, if any, and what follows it there (`PlaylistPlaying.contextOf`). */
    playlistNext: (suspend (MediaItem) -> dev.raven.android.playlists.PlaylistContext?)? = null,
    /** Hears skips and jumps back into what was skipped, so wrong intro/recap marks get fixed (Companion). */
    skipWatch: dev.raven.core.companion.SkipWatch? = null,
    /**
     * Who this is watched with (the With… button: watch groups, watch parties, the same room), from
     * the app's groups, standings and watch party; null: no button.
     */
    watchGroups: dev.raven.android.AppContainer? = null,
    /** Leaves the player for someone's full page, from the cast pop-up (null: no link). */
    onOpenPerson: ((dev.raven.core.model.Person) -> Unit)? = null,
) {
    // Counted for the test that keeps the controls and More from rebuilding the whole player.
    PlayerBuilds.count++
    val context = LocalContext.current
    // Moving on to the next one (Up Next, the queue, Still watching): the chat stays as it was.
    val beforeRollOn = remember { arrayOf<() -> Unit>({}) }
    fun rollOnTo(next: MediaItem) {
        beforeRollOn[0]()
        onPlayNext?.invoke(next)
    }
    // "End of this" sleep timer: when it ends, leave instead of rolling on through a queue.
    val sleepAtEndState = remember { mutableStateOf(false) }
    var upNext by remember { mutableStateOf<MediaItem?>(null) }
    // Watching through a playlist: what follows is the playlist's next, and it rolls on whatever it is.
    var inPlaylist by remember { mutableStateOf(false) }
    // The playlist whose order Up Next follows (its name), for the card's heading.
    var upNextFrom by remember { mutableStateOf<String?>(null) }
    var upNextHidden by remember { mutableStateOf(false) }
    var stillAsk by remember { mutableStateOf<MediaItem?>(null) }
    val askStill by playbackSettings.settings.map { it.askStillWatching }.collectAsState(true)
    val rollOn by rememberUpdatedState { next: MediaItem ->
        if (askStill && stillWatching?.shouldAsk() == true) stillAsk = next
        else { stillWatching?.rollingOn(next.id); rollOnTo(next) }
    }
    // A test play's end waits here until its result is kept: closing the player first would lose it.
    val testEnd = remember(itemId) { dev.raven.android.playback.TestPlayEnd() }
    val ended by rememberUpdatedState {
        val next = upNext
        when {
            testPlay != null && testEnd.waits() -> Unit
            sleepAtEndState.value -> onExit()
            // The next episode rolls on; the next film in a collection waits to be asked for.
            next != null && (next.isEpisode || inPlaylist) && !upNextHidden && onPlayNext != null -> rollOn(next)
            else -> onEnded()
        }
    }
    // Negotiation, track mapping, reporting and transcode fallback live in the shared session.
    val session = remember(itemId) {
        PlaybackSession(
            context, repository, playbackSettings, deviceNoun = "This TV", onEnded = { ended() }, trackMemory = trackMemory, describedAudio = describedAudio,
            trackDecider = watchGroups?.trackDecider,
            // A profile 7 file's kind remembered for How it plays; this playback's log kept on the TV.
            onDvLayers = { id, layers -> watchGroups?.rememberDvLayers(id, layers) },
            layersOf = { id -> watchGroups?.dvLayersOf(id) },
            keepLog = { report -> if (testPlay == null) watchGroups?.keepPlaybackLog(report) },
            // Away or on a slow line: a lower quality (test plays check the file as it is).
            qualityFor = { if (testPlay == null) watchGroups?.qualityDecision() else null },
            playAhead = watchGroups?.playAhead,
        )
            .also {
                if (testPlay != null) Unit // loaded below, once the title's length is known
                else if (clipEndMs != null) it.loadClip(itemId, startMs ?: 0, clipEndMs)
                else {
                    syncPlay?.let(it::followGroup)
                    it.load(itemId, fromStart, startMs, audioIndex, subtitleIndex)
                }
            }
    }
    DisposableEffect(session) {
        remote?.active = session
        onDispose {
            if (remote?.active === session) remote.active = null
            session.release()
        }
    }
    // A test play: a short stretch a few minutes in, then what happened on the way out, for the overview.
    var testLeft by remember { mutableStateOf<Long?>(null) }
    if (testPlay != null) LaunchedEffect(session) {
        val caps = capabilities ?: return@LaunchedEffect
        val result = session.runTestPlay(repository, itemId, caps) { testLeft = it }
        testPlay(result)
        if (result.error != null) onExit() else if (testEnd.kept()) onEnded()
    }
    val settingsNow by playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
    val assTrack by session.assTrack.collectAsState()
    val pictureTrack by session.pictureTrack.collectAsState()
    val subtitleOffset by session.subtitleOffsetMs.collectAsState()
    // Sound and picture knocked out of step (SyncWatch): the fix panel offers what helps.
    val outOfStep by session.syncWarning.collectAsState()
    // The TV's refresh rate follows the video's frame rate, as set in Playback settings.
    // This playback's choice from More → Settings, else the device's.
    var frameRateOverride by remember { mutableStateOf<dev.raven.core.playback.FrameRateMatch?>(null) }
    // Null until the device's settings have loaded (the default read first would hand a kept rate back).
    val savedFrameRate by playbackSettings.settings.map<dev.raven.core.playback.PlaybackSettings, dev.raven.core.playback.FrameRateMatch?> { it.frameRateMatch }.collectAsState(null)
    val refreshHold by playbackSettings.settings.map { it.refreshHold }.collectAsState(dev.raven.core.playback.RefreshHold.ALWAYS)
    val matchingRate = FrameRateMatcher(session, frameRateOverride ?: savedFrameRate, refreshHold)
    var sleepAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - System.currentTimeMillis()).coerceAtLeast(0))
        session.player.pause()
        sleepAt = null
    }
    val player = session.player
    val item by session.item.collectAsState()
    val plan by session.plan.collectAsState()
    val error by session.error.collectAsState()
    val notice by session.notice.collectAsState()
    val lowerOffer by session.lowerQualityOffer.collectAsState()
    val lowerWhy by session.lowerQualityWhy.collectAsState()
    val skipOffer by session.skipOffer.collectAsState()
    val stutterOffer by session.stutterOffer.collectAsState()
    // The result of "Send log", shown like a notice for a while.
    // "Send a report…": this playback as it was when pressed, in the report panel.
    var reportOf by remember { mutableStateOf<dev.raven.android.PlayerReport?>(null) }
    // Live chat is there while this TV is in a Live Group Session and the server has the Companion plugin
    // (or, kept for older apps, a SyncPlay group).
    val syncGroup = syncPlay?.group?.collectAsState()?.value
    val groupSession = watchGroups?.groupSessions?.current?.collectAsState()?.value
    val chatGroup = chat?.groupId?.collectAsState()?.value?.takeIf { (groupSession != null && it == groupSession.id) || (syncGroup != null && it == syncGroup.id) }
    val videoDecoder by session.videoDecoder.collectAsState()
    val audioDecoder by session.audioDecoder.collectAsState()
    val segments by session.segments.collectAsState()
    // A song's lyrics, when the server has them; shown beside the cover when asked for.
    val lyrics by androidx.compose.runtime.produceState<dev.raven.core.music.Lyrics?>(null, item?.id) {
        value = item?.takeIf { it.mediaKind == dev.raven.core.model.MediaKind.AUDIO }?.let { runCatching { repository.lyrics(it.id) }.getOrNull() }
    }
    var showLyrics by remember { mutableStateOf(false) }
    val easy = dev.raven.tv.ui.components.LocalDisplayPrefs.current.easyMode
    // Group chat: the title's notes load once as it starts; on or off as remembered for its groups.
    val displayPrefs by rememberUpdatedState(dev.raven.tv.ui.components.LocalDisplayPrefs.current)
    val noteGroups = groupChat?.groups?.collectAsState()?.value.orEmpty()
    val soloChat = groupChat?.soloAvailable?.collectAsState()?.value == true
    val chatAvailable = groupChat != null && clipEndMs == null && testPlay == null && (noteGroups.isNotEmpty() || chatGroup != null || soloChat)
    LaunchedEffect(groupChat, item?.id) {
        val i = item ?: return@LaunchedEffect
        if (groupChat == null || clipEndMs != null || testPlay != null) return@LaunchedEffect
        // As picked on the details page it was played from, else as remembered for its groups.
        groupChat.start(i.id, player.currentPosition, dev.raven.android.playback.ChatChoices.take(i.id)) { ids -> displayPrefs.groupChatOn(ids) }
    }
    DisposableEffect(groupChat) { onDispose { groupChat?.close() } }
    // Who it's watched with: the group button, for titles shared with a watch group and Live Group Sessions.
    val company = rememberWatchCompany(
        watchGroups, item, enabled = clipEndMs == null && testPlay == null, groupChat,
        positionMs = { player.currentPosition }, durationMs = { player.duration.coerceAtLeast(0L) },
        segments = { session.segments.value },
    )
    // Only what's drawn of it is read here: the group's own news (where others are, a resume point) comes in
    // while a title plays, and read whole it rebuilt the player each time.
    val withChip = company?.chip?.collectAsState()
    val chipFace by remember(withChip) { derivedStateOf { withChip?.value?.let(::ChipFace) } }
    // The group button (counting for, Live Group Session): only where a group is involved.
    val groupLabel = chipFace?.button.takeIf { !easy }
    // The Chat button (its strip across the bottom), with a dot when something popped up since it was last open.
    val chatNew = (groupChat?.unread?.collectAsState()?.value ?: 0) > 0
    val chatLabel = stringResource(R.string.player_screen_chat).takeIf { chatAvailable && !easy }
    // A Live Group Session on this part: the countdown, reports, and the others' pauses and jumps offered.
    val sessionPlayback = rememberSessionPlayback(watchGroups, item?.id, player, enabled = clipEndMs == null && testPlay == null) { session.skipTo(it, dev.raven.core.playback.SkipBy.GROUP) }
    // Who else is in it, and their reactions (read only where they're drawn).
    val sessionScene = dev.raven.showviews.rememberSessionScene(sessionPlayback, groupChat, positionMs = { player.currentPosition }, durationMs = { player.duration }, segments = { session.segments.value })
    val sessionNotice = sessionPlayback?.notice?.collectAsState()?.value
    val sessionCountdown = sessionPlayback?.countdown?.collectAsState()?.value
    val sessionWaiting = sessionPlayback?.waiting?.collectAsState()?.value == true
    // What follows: the next episode in viewing order, or the next film in its collection.
    LaunchedEffect(item?.id) {
        val current = item ?: return@LaunchedEffect
        upNext = null
        upNextHidden = false
        inPlaylist = false
        upNextFrom = null
        if (clipEndMs != null) return@LaunchedEffect
        // Live with a group: the channel, or the group's choice, says what follows once this ends.
        if (watchGroups?.groupSessions?.rollsOn(current.id) == true) return@LaunchedEffect
        // A sitting of a playlist (started from it: its page, its card, the one before it in it; queues
        // too, so the playlist's own record counts it): its order decides what's next. Asked first.
        val inList = playlistNext?.let { runCatching { it(current) }.getOrNull() }
        if (onPlayNext == null) return@LaunchedEffect
        if (inList != null) {
            inPlaylist = true
            upNext = inList.next
            upNextFrom = inList.name
            return@LaunchedEffect
        }
        upNext = runCatching {
            when {
                current.isEpisode -> current.seriesId?.let { dev.raven.core.episodes.UpNext.after(current, repository.episodesForPlay(it)) }
                else -> repository.nextInCollection(current)
            }
        }.getOrNull()
    }

    // Hidden until a key asks for them: from Play to the picture nothing comes up over the black.
    var controlsVisible by remember { mutableStateOf(false) }
    val controlsTimer = remember { ControlsTimer() }
    var panel by remember { mutableStateOf(Panel.NONE) }
    val panelNow = androidx.compose.runtime.rememberUpdatedState(panel)
    // Left open as the player moved on: open again for the next one (this run only).
    // The whole conversation is up, rather than the corner to answer from.
    var chatWhole by remember { mutableStateOf(false) }
    val chatWholeNow = androidx.compose.runtime.rememberUpdatedState(chatWhole)
    // The chat went by itself after something was sent: back to just the picture, not the controls (a plain holder).
    val chatFaded = remember { booleanArrayOf(false) }
    beforeRollOn[0] = { ChatKeptOpen.left(panelNow.value == Panel.CHAT && chatWholeNow.value) }
    LaunchedEffect(item?.id, chatLabel != null) {
        if (chatLabel != null && ChatKeptOpen.take()) { chatWhole = true; panel = Panel.CHAT }
    }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var openPanel by remember { mutableStateOf<PlayerPanel?>(null) }
    var creditAction by remember(item?.id) { mutableStateOf<dev.raven.core.playback.CreditSkipper.Action?>(null) }
    var panelFocused by remember { mutableStateOf(false) }
    val panelFocus = remember { FocusRequester() }
    val pictureFocus = remember { dev.raven.tv.plugins.core.PanelPictureFocus() }
    // The More panel's tab, kept between openings.
    var moreTab by remember { mutableStateOf<String?>(null) }
    var person by remember { mutableStateOf<dev.raven.core.model.Person?>(null) }
    val showCast = dev.raven.tv.ui.components.LocalDisplayPrefs.current.cast
    val playbackControls = session.controls
    val rootFocus = remember { FocusRequester() }
    val controlFocus = remember { ControlFocus() }
    // A list opened from its button (the one focused last) opens beside it; from the remote's Captions key, in the side panel.
    fun besideButton(key: String) = controlFocus.bounds[key]?.takeIf { controlFocus.last == key }
    // The OK or arrow press that brings the controls back only does that (its release is ignored too).
    var swallowRelease by remember { mutableStateOf<Key?>(null) }
    var rootFocused by remember { mutableStateOf(false) }

    // Started by itself (rolled on) or asked for; any key after is a press.
    LaunchedEffect(item?.id) {
        val i = item ?: return@LaunchedEffect
        if (clipEndMs == null && testPlay == null) stillWatching?.started(i.id, i.user.positionMs, i.user.played)
    }
    var lastPress by remember { mutableLongStateOf(0L) }
    fun pressed() {
        val i = item ?: return
        val now = System.currentTimeMillis()
        if (now - lastPress < 2_000 || clipEndMs != null || testPlay != null) return
        lastPress = now
        stillWatching?.input(i.id, player.currentPosition, i.user.played)
    }

    fun touch() {
        controlsTimer.touched()
        controlsVisible = true
    }

    // Where focus is: on the controls, anywhere in the player, or (side panel) beside it.
    var controlsHaveFocus by remember { mutableStateOf(false) }
    var playerHasFocus by remember { mutableStateOf(false) }

    /**
     * Something focused went away (a banner, Up Next, a pop-up): focus goes to the controls' last
     * button when they're showing, else to the player itself, never nowhere (keys would do nothing).
     */
    fun refocus() {
        // Writing beside the picture: back to it.
        if (openPanel != null) { if (!runCatching { pictureFocus.main.requestFocus() }.getOrDefault(false)) runCatching { panelFocus.requestFocus() }; return }
        if (controlsVisible && panel == Panel.NONE) controlFocus.restore() else runCatching { rootFocus.requestFocus() }
    }

    /**
     * A pop-up skipped ahead (Skip intro, a scene in the credits): back to watching, so the controls
     * fade and the player itself has focus. Paused, or writing beside the picture, they stay as they were.
     */
    fun watchOn() {
        if (openPanel == null && panel == Panel.NONE && player.playWhenReady) controlsVisible = false
        refocus()
    }

    fun selectTrack(kind: StreamKind, index: Int) = session.selectTrack(kind, index)

    var lostFocusTicks by remember { mutableIntStateOf(0) }
    // Clock for the seek bar, and auto-hide of the controls while playing.
    LaunchedEffect(Unit) {
        while (isActive) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            playing = player.isPlaying
            if (controlsTimer.over(listOpen = panel != Panel.NONE || person != null) && controlsVisible && playing) {
                controlsVisible = false
                // Only take focus from the controls themselves (not a banner, Up Next or a side panel).
                if (controlsHaveFocus) runCatching { rootFocus.requestFocus() }
            }
            // Focus lost (what had it went away) with no pop-up, dialog or side panel open: put it
            // back after a moment, so the remote never goes dead.
            val dialogOpen = panel in LIST_PANELS || person != null || stillAsk != null || openPanel != null || panelFocused
            lostFocusTicks = if (!playerHasFocus && !dialogOpen) lostFocusTicks + 1 else 0
            if (lostFocusTicks >= 3) { lostFocusTicks = 0; refocus() }
            delay(250)
        }
    }

    // Focus goes to play/pause only from the player itself (or from nowhere): a pop-up that has
    // it (Up Next, Skip intro/recap/credits, a credits-scene banner) keeps it, so the key that
    // brought the controls back, and OK after it, act on the pop-up. Keyed in a scope of its own
    // (a key read by the screen rebuilt it all), and run once the controls are built again.
    Reading({ controlsVisible }) { visible ->
        LaunchedEffect(visible) {
            if (visible && openPanel == null && (rootFocused || !playerHasFocus) && creditAction == null && lowerOffer == null && !skipOffer && stutterOffer == null) controlFocus.playPause()
        }
    }
    // The player itself has the keys from the start, so the first one brings the controls up.
    LaunchedEffect(Unit) { if (!playerHasFocus && openPanel == null) runCatching { rootFocus.requestFocus() } }
    // It couldn't start: what can be done about it is in the controls.
    val couldNotStart = error != null && plan == null
    LaunchedEffect(couldNotStart) { if (couldNotStart) touch() }
    // A pop-up closed: the controls stay up a while longer (presses in it weren't counted) and focus
    // goes back to the button that opened it, so one Back closes it and the next hides the controls.
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(panel) {
        if (chatFaded[0]) {
            chatFaded[0] = false
            panelWasOpen = false
            runCatching { rootFocus.requestFocus() }
            return@LaunchedEffect
        }
        // As the player opens there's nothing to come back from: the controls stay hidden.
        if (panel == Panel.NONE && !panelWasOpen) return@LaunchedEffect
        touch()
        if (panel != Panel.NONE) { panelWasOpen = true; return@LaunchedEffect }
        panelWasOpen = false
        // Once what had focus has gone.
        delay(50)
        controlFocus.restore()
    }

    fun togglePanel(target: PlayerPanel) {
        if (openPanel == target) {
            openPanel = null
            touch()
        } else {
            // The panel has the screen and focus: nothing of the player's stays open over it.
            panel = Panel.NONE
            person = null
            controlsVisible = false
            openPanel = target
        }
    }
    pictureFocus.close = { openPanel?.let(::togglePanel) }
    // The panel closed (Back, its key): focus goes back to the controls, on the button it was opened from.
    var hadPanel by remember { mutableStateOf(false) }
    LaunchedEffect(openPanel) {
        if (openPanel != null) { hadPanel = true; return@LaunchedEffect }
        if (!hadPanel) return@LaunchedEffect
        hadPanel = false
        delay(50)
        refocus()
    }

    // Extras (the title's, else its show's) and what it sits among: the season's episodes, or the
    // films of its collection. Not in easy mode, "Watch from here" or (for extras) a watch-together group.
    val extras by androidx.compose.runtime.produceState(emptyList<MediaItem>(), item?.id, easy) {
        val i = item
        value = if (i == null || easy || clipEndMs != null || onPlayExtra == null) emptyList() else runCatching {
            repository.extras(i.id).ifEmpty { i.seriesId?.let { repository.extras(it) }.orEmpty() }
        }.getOrDefault(emptyList())
    }
    val siblings by androidx.compose.runtime.produceState(emptyList<MediaItem>(), item?.id, easy) {
        val i = item
        value = if (i == null || easy || onPlayNext == null) emptyList() else runCatching {
            when {
                i.isEpisode -> {
                    val series = i.seriesId
                    val season = i.seasonId
                    if (series == null || season == null) emptyList() else repository.episodes(series, season).filter { !it.isMissing }
                }
                i.kind == dev.raven.core.model.ItemKind.MOVIE ->
                    dev.raven.core.playback.NextInCollection.saga(i, repository.sagasOf(i.id))
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
    }
    val titleStrips = run {
        val current = item
        listOfNotNull(
            extras.takeIf { it.isNotEmpty() && syncGroup == null && groupSession == null }?.let { list ->
                TitleStrip(EXTRAS, list.map { e -> TitleCard(e, e.name, listOfNotNull(e.extraType, e.runtimeMs?.let { stringResource(R.string.player_screen_extra_minutes, (it / 60_000).coerceAtLeast(1)) }).joinToString(" · ").ifEmpty { null }, repository.imageUrl(e, dev.raven.core.model.ImageKind.PRIMARY, 320)) }) { e ->
                    onPlayExtra?.invoke(e, player.currentPosition)
                }
            },
            siblings.takeIf { it.size > 1 && current != null }?.let { list ->
                val episodes = current!!.isEpisode
                TitleStrip(
                    if (episodes) current.seasonNumber?.let { stringResource(R.string.player_screen_season, it) } ?: stringResource(R.string.player_screen_episodes) else stringResource(R.string.player_screen_in_collection),
                    list.map { t ->
                        TitleCard(
                            t,
                            t.name,
                            if (episodes) listOfNotNull(t.indexNumber?.let { stringResource(R.string.player_screen_episode, it) }, t.runtimeMs?.let { stringResource(R.string.player_screen_extra_minutes, it / 60_000) }).joinToString(" · ").ifEmpty { null }
                            else t.productionYear?.toString(),
                            if (episodes) repository.imageUrl(t, dev.raven.core.model.ImageKind.PRIMARY, 320)
                            else repository.imageUrl(t, dev.raven.core.model.ImageKind.BACKDROP, 320) ?: repository.imageUrl(t, dev.raven.core.model.ImageKind.PRIMARY, 320),
                            now = t.id == current.id,
                        )
                    },
                    start = list.indexOfFirst { it.id == current.id }.coerceAtLeast(0),
                ) { t -> if (t.id != current.id) rollOnTo(t) }
            },
        )
    }
    val nextUp = upNext
    val film = nextUp != null && !nextUp.isEpisode && !inPlaylist
    val creditScenes by session.creditScenes.collectAsState()
    val upNextAt = (if (film) dev.raven.core.playback.NextInCollection.offerAtMs(duration, segments, item?.chapters.orEmpty())
        else dev.raven.core.playback.PlaybackMoments.upNextAtMs(duration, segments))
        .let { at -> creditScenes?.upNextAt(at, duration) ?: at }

    // Scenes in the credits: skipped to when the credits start (not in a watch-together group,
    // where a seek moves everyone), else offered; a heads-up when only the tags know of one.
    val autoSkip = dev.raven.tv.ui.components.LocalDisplayPrefs.current.creditScenes && syncGroup == null && groupSession == null
    val skipper = remember(creditScenes, autoSkip) { creditScenes?.let { dev.raven.core.playback.CreditSkipper(it, autoSkip) } }
    // The clock (`position`, every 250 ms) is read only where it's shown or in effects like these
    // (snapshotFlow, derivedStateOf): read in the screen itself, it rebuilt the whole player (controls,
    // More's tabs, the subtitle view) four times a second, and the menus lagged on slower TVs.
    LaunchedEffect(skipper) {
        val s = skipper ?: return@LaunchedEffect
        snapshotFlow { position / 500 }.collect {
            val a = s.at(position) ?: return@collect
            if (a is dev.raven.core.playback.CreditSkipper.Action.Skip) session.skipTo(a.toMs, dev.raven.core.playback.SkipBy.CREDIT_SCENES)
            creditAction = a
        }
    }
    // Skip intro / Skip recap: shown on entering one for 10 s by itself, and whenever the controls are up
    // while it lasts. Not in a "Watch from here" stretch or test plays.
    val skippableNow by remember(segments) {
        derivedStateOf { dev.raven.core.playback.PlaybackMoments.skippable(segments, position)?.takeIf { skipLabel(it) != null } }
    }
    val skipSegment = skippableNow?.takeIf { clipEndMs == null && testPlay == null }
    var skipFaded by remember { mutableStateOf<dev.raven.core.model.MediaSegment?>(null) }
    var skipFocused by remember { mutableStateOf(false) }
    LaunchedEffect(skipSegment) {
        if (skipSegment == null) return@LaunchedEffect
        delay(10_000)
        skipFaded = skipSegment
    }
    LaunchedEffect(item?.id) {
        val i = item ?: return@LaunchedEffect
        snapshotFlow { position / 1000 }.collect {
            skipWatch?.position(i.id, position, System.currentTimeMillis())
            // Notes pop up as playback reaches them (never ahead).
            if (clipEndMs == null && testPlay == null) groupChat?.at(position)
        }
    }
    // For this playback only: the setting (Settings, Group chat) stays as it is.
    fun turnGroupChat(on: Boolean) {
        groupChat?.turn(on, player.currentPosition)
    }
    val pastUpNext by remember(upNextAt) { derivedStateOf { upNextAt != null && position >= upNextAt } }
    val showUpNext = nextUp != null && onPlayNext != null && !upNextHidden && !sleepAtEndState.value && panel == Panel.NONE && pastUpNext
    // Whether the controls are up changes this only while a faded skip lasts (derived, so the screen
    // isn't rebuilt each time the controls come and go).
    val skipStillOffered by remember(skipSegment, skipFaded) { derivedStateOf { skipSegment != skipFaded || controlsVisible } }
    val showSkip = skipSegment != null && skipStillOffered && !showUpNext && creditAction == null &&
        panel == Panel.NONE && person == null && stillAsk == null
    // The controls as drawn (More, Info and Chat take their place). A function, called only where it's
    // used (the controls, the action corner, the subtitle view, the drawing tally): read in the screen
    // itself, the controls coming and going rebuilt the whole player, about 0.4 s a time on a Fire TV.
    fun controlsShown() = controlsVisible && openPanel == null && panel != Panel.MORE && panel != Panel.INFO && panel != Panel.CHAT

    // How smoothly the screen draws, by what's open, for the playback report ("Screen drawing"),
    // read as each frame is counted, so measuring never redraws anything.
    fun drawingWhat() = when {
        panel == Panel.MORE -> "More open"
        panel == Panel.INFO -> "Info open"
        panel == Panel.CHAT -> "the chat open"
        panel != Panel.NONE || person != null || openPanel != null -> "a pop-up or panel open"
        controlsShown() -> "the controls up"
        else -> "nothing open"
    }
    val hostView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(session, hostView) {
        val window = hostView.context.findActivity()?.window
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (!metrics.isFirst()) {
                val hz = hostView.display?.refreshRate?.takeIf { it > 1f } ?: 60f
                session.frames.record(drawingWhat(), metrics, hz)
            }
        }
        runCatching { window?.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
        onDispose { runCatching { window?.removeOnFrameMetricsAvailableListener(listener) } }
    }

    // Where things go over the video. Everything OK acts on (Up Next, Skip intro/recap/credits, a
    // scene in the credits; one at a time) is in the action corner, bottom right: 48 dp up with the
    // controls hidden, docked at the right end of their buttons' row when they're up and there's
    // room (else just above them), gliding between. Subtitles lift above it, and above the controls.
    // It kept buffering: "Lower the quality", when nothing else is in the corner or open.
    val showLower = lowerOffer != null && !showUpNext && !showSkip && creditAction == null && panel == Panel.NONE && person == null && stillAsk == null
    // A skip in a file that can't be skipped through: "Repackage", likewise.
    val showRepackage = skipOffer && !showLower && !showUpNext && !showSkip && creditAction == null && panel == Panel.NONE && person == null && stillAsk == null
    // The picture stuttering: "Convert this time" and the lasting fix, likewise.
    val showStutter = stutterOffer != null && !showLower && !showRepackage && !showUpNext && !showSkip && creditAction == null && panel == Panel.NONE && person == null && stillAsk == null
    val actionShowing = showUpNext || showSkip || creditAction != null || showLower || showRepackage || showStutter
    var actionSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // What the subtitle view was last styled with (a plain holder: not state, nothing redraws for it).
    val subtitleLook = remember { arrayOfNulls<Any>(1) }
    val lookNow by session.subtitleLook.collectAsState()
    var buttonsRow by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var playerBox by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Both read by what they place (the action corner, the subtitle view), never by the screen itself.
    fun actionBottom() = with(density) {
        val row = buttonsRow
        val box = playerBox
        when {
            !controlsShown() -> 48.dp
            row == null || box == null || actionSize.width == 0 -> CONTROLS_HEIGHT
            // Docked: centred on the buttons, with a gap after the last one.
            box.right - 48.dp.toPx() - actionSize.width >= row.right + 24.dp.toPx() -> (box.bottom - row.center.y - actionSize.height / 2f).coerceAtLeast(0f).toDp()
            else -> CONTROLS_HEIGHT
        }
    }
    fun subtitleLift() = with(density) {
        when {
            openPanel != null -> 0.dp
            controlsShown() -> CONTROLS_HEIGHT + 8.dp
            actionShowing && actionSize.height > 0 -> 48.dp + actionSize.height.toDp() + 12.dp
            else -> 0.dp
        }
    }

    // Back closes the topmost thing. Handled as a key (below) as well as here: unhandled, Compose's own
    // Back first moves focus out of the group it's in (More's tabs or row, Info), so it took two presses.
    fun goBack() {
        when {
            // What's open goes first (a banner appearing meanwhile doesn't take Back from it).
            panel == Panel.CHAT && chatWhole -> chatWhole = false
            panel != Panel.NONE -> panel = Panel.NONE
            openPanel != null -> { openPanel = null; touch() }
            showUpNext -> { upNextHidden = true; refocus() }
            creditAction != null -> { creditAction = null; refocus() }
            showLower -> { session.dismissLowerQuality(); refocus() }
            showRepackage -> { session.dismissSkipOffer(); refocus() }
            showStutter -> { session.dismissStutter(); refocus() }
            skipSegment != null && skipFocused -> { skipFaded = skipSegment; skipFocused = false; refocus() }
            // The same whether playing or paused: Back hides the controls, then leaves.
            controlsVisible -> { controlsVisible = false; runCatching { rootFocus.requestFocus() } }
            else -> onExit()
        }
    }
    BackHandler { goBack() }

    // Home while playing: on in a corner window (not for "Watch from here" or test plays).
    val inPip by rememberTvPictureInPicture(player, settingsNow.pictureInPicture && clipEndMs == null)
    // Out of sight (Home without the small window, or the small window closed): pause, never play on unseen.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle, player) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Back as a key, after anything inside had its say (a More sub-page goes back one step first).
            .onKeyEvent { event ->
                if (event.key != Key.Back && event.key != Key.Escape) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp) goBack()
                true
            }
            // Ctrl + a panel's key toggles it from anywhere, including while typing in it.
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return@onPreviewKeyEvent false
                val target = panels.firstOrNull { it.shortcut == event.key } ?: return@onPreviewKeyEvent false
                if (openPanel == target && pictureFocus.keepsShortcut) return@onPreviewKeyEvent false
                togglePanel(target)
                true
            },
    ) {
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .onPreviewKeyEvent { event ->
                pressed()
                // Back is handled on its own (BackHandler): showing the controls here would make
                // it hide them again instead of leaving.
                if (event.key == Key.Back || event.key == Key.Escape) return@onPreviewKeyEvent false
                // The remote's menu key (≡) shows the controls, and hides them again; with More or
                // Info (or a list) open it closes that, back to the controls.
                if (event.key == Key.Menu && openPanel == null) {
                    if (event.type == KeyEventType.KeyUp) when {
                        panel == Panel.MORE || panel == Panel.INFO || panel == Panel.CHAT || panel in LIST_PANELS -> panel = Panel.NONE
                        // A pop-up that has focus (Skip intro) keeps it.
                        controlsVisible -> { controlsVisible = false; if (controlsHaveFocus) runCatching { rootFocus.requestFocus() } }
                        else -> touch()
                    }
                    return@onPreviewKeyEvent true
                }
                val wasHidden = !controlsVisible
                // OK on a pop-up that skips ahead, with only the picture up: it skips, and the controls stay away.
                if (wasHidden && event.key in OK_KEYS && !rootFocused && openPanel == null && panel == Panel.NONE &&
                    (skipFocused || creditAction != null) && player.playWhenReady
                ) return@onPreviewKeyEvent false
                touch()
                // With the controls hidden, OK or an arrow only brings them back (focus on play/pause),
                // never also presses or moves on the button that gets focus.
                if (event.key in WAKE_KEYS) {
                    if (event.type == KeyEventType.KeyDown && wasHidden && rootFocused) { swallowRelease = event.key; return@onPreviewKeyEvent true }
                    if (event.type == KeyEventType.KeyDown && swallowRelease == event.key) return@onPreviewKeyEvent true
                    if (event.type == KeyEventType.KeyUp && swallowRelease == event.key) { swallowRelease = null; return@onPreviewKeyEvent true }
                }
                false
            }
            // While controls are hidden the root has focus; keys act directly on playback.
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyUp) return@onKeyEvent false
                when (event.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { if (player.isPlaying) player.pause() else player.play(); true }
                    Key.MediaFastForward -> { player.seekTo(player.currentPosition + SEEK_FORWARD_MS); true }
                    Key.MediaRewind -> { player.seekTo(player.currentPosition - SEEK_BACK_MS); true }
                    Key.Captions -> { panel = Panel.SUBTITLES; true }
                    // Next/previous: by chapter, when the title has them.
                    Key.MediaNext -> item?.chapters?.let { dev.raven.core.playback.Chapters.next(it, player.currentPosition) }?.let { player.seekTo(it); true } ?: false
                    Key.MediaPrevious -> item?.chapters?.let { dev.raven.core.playback.Chapters.previous(it, player.currentPosition) }?.let { player.seekTo(it); true } ?: false
                    else -> false
                }
            }
            .onFocusChanged { rootFocused = it.isFocused; playerHasFocus = it.hasFocus }
            .onGloballyPositioned { playerBox = it.boundsInRoot() }
            // With the controls hidden focus is here: a screen reader says what's playing.
            .semantics { item?.displayTitle?.let { contentDescription = it } }
            .focusRequester(rootFocus)
            .focusable(enabled = openPanel == null),
    ) {
        // Writing has the screen and the picture plays on in its corner. Drawn before the picture, which goes over it.
        val shownPanel = openPanel
        // Left and down out of the picture (its controls and prompts): to what the panel has there, else the panel.
        val offPicture = Modifier.leavingPicture(pictureFocus, panelFocus)
        if (shownPanel != null && pluginContext != null) androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.plugins.core.LocalPanelPicture provides pictureFocus) {
            shownPanel.Panel(
                pluginContext,
                playbackControls,
                Modifier.fillMaxSize().onFocusChanged { panelFocused = it.hasFocus }.focusRequester(panelFocus).focusGroup(),
            )
        }
        // The whole chat is over the picture's right side: subtitles keep to what's left of it.
        val chatAside = if (panel == Panel.CHAT && chatWhole && chatLabel != null && !inPip) CHAT_COLUMN_WIDTH + CHAT_COLUMN_EDGE * 2 else 0.dp
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                }
            },
            update = {
                // Restyled only when something about it changed (each restyle lays the subtitles out again).
                // The lift is read here, so it moving with the controls reruns only this, not the screen.
                val lift = subtitleLift()
                val look = listOf(settingsNow.subtitleStyle, lookNow, plan?.styledSubtitle == true, lift, it.height, chatAside)
                if (look != subtitleLook[0]) {
                    subtitleLook[0] = look
                    // Above the action pop-up or the controls, never under them (and never lower than the user's own margin).
                    it.applySubtitleStyle(settingsNow.subtitleStyle.forLook(lookNow), plan?.styledSubtitle == true, with(density) { lift.roundToPx() }, with(density) { chatAside.roundToPx() })
                }
                // Styled subtitles drawn by libass in their own layer over the picture.
                it.assSubtitles().apply {
                    this.player = it.player
                    offsetMs = subtitleOffset
                    setTrack(assTrack)
                }
                // PGS from the server as a file (while it converts the video), drawn by Media3's PGS decoder.
                it.pictureSubtitles().apply {
                    this.player = it.player
                    offsetMs = subtitleOffset
                    setTrack(pictureTrack)
                }
                it.showCover(item?.takeIf { i -> i.mediaKind == dev.raven.core.model.MediaKind.AUDIO }?.let { i -> repository.imageUrl(i, dev.raven.core.model.ImageKind.PRIMARY, 720) })
            },
            modifier = if (shownPanel != null && !inPip) Modifier.align(Alignment.TopEnd).padding(top = PanelPicture.TOP, end = PanelPicture.END).size(PanelPicture.WIDTH, PanelPicture.HEIGHT) else Modifier.fillMaxSize(),
        )
        // In the small window: just the picture, no controls or pop-ups.
        if (inPip) return@Box

        if (shownPanel != null) PanelPictureControls(
            playing = { playing },
            onPlayPause = { if (player.isPlaying) player.pause() else player.play() },
            onSeek = { playbackControls.seekBy(it) },
            focus = pictureFocus.picture,
            leaving = Modifier.leavingPicture(
                pictureFocus, panelFocus,
                prompt = showUpNext || showSkip || creditAction.let { it != null && it !is dev.raven.core.playback.CreditSkipper.Action.HeadsUp },
            ),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = PanelPicture.TOP, end = PanelPicture.END).size(PanelPicture.WIDTH, PanelPicture.HEIGHT),
        )

        lyrics?.takeIf { showLyrics && shownPanel == null }?.let { l -> val at = Modifier.align(Alignment.CenterEnd); Reading({ position }) { LyricsView(l, it, at) } }

        // The TV changing its refresh rate: a quiet screen rather than a frozen frame before the black.
        if (matchingRate) MatchingRefreshRate()

        val p = plan
        // The More panel takes the controls' place while it's open.
        // More and Info take the controls' place while they're open.
        // Whether they're up is read in a scope of its own: showing or hiding them rebuilds only them.
        Reading({ controlsShown() }) { shown -> androidx.compose.animation.AnimatedVisibility(
            visible = shown, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart).onFocusChanged { controlsHaveFocus = it.hasFocus },
        ) {
            // Info and Chat open beside the video: their buttons close them again.
            fun toggle(target: Panel) { panel = if (panel == target) Panel.NONE else target }
            val ready = p != null
            // The server's pictures along the title, for picking a spot on the seek bar.
            val pictures by session.trickplay.collectAsState()
            val preview = remember(pictures, item?.id) {
                val info = pictures
                val id = item?.id
                if (info == null || id == null) null else SeekPreview(info, repository.authorizationHeader()) { repository.trickplaySheetUrl(id, info, it) }
            }
            PlayerControls(
                item = item,
                plan = p,
                position = { position },
                duration = { duration },
                playing = playing,
                focus = controlFocus,
                onPlayPause = { if (player.isPlaying) player.pause() else player.play() },
                onSeek = { delta ->
                    // Duration is 0 while unknown (live TV, still loading): don't clamp to it.
                    val target = (player.currentPosition + delta).coerceAtLeast(0)
                    player.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
                },
                preview = preview,
                onSeekTo = { player.seekTo(it) },
                // Easy mode: play/pause, the seek bar, audio and subtitles (and lyrics) only.
                buttons = listOfNotNull(
                    // The Live Group Session: the starter's Start now while it gathers; the others' pause or jump offered ("Pause too", "Catch up").
                    PlayerAction(stringResource(R.string.player_screen_start_now), key = "session-start") { sessionPlayback?.startNow(); controlFocus.last = null; refocus() }.takeIf { sessionWaiting && groupSession?.startedByMe == true },
                    sessionNotice?.action?.let { a -> PlayerAction(a.text(), key = SESSION_KEY) { sessionPlayback?.act(); controlFocus.last = null; refocus() } },
                    PlayerAction(stringResource(R.string.player_screen_audio), ready) { panel = Panel.AUDIO },
                    PlayerAction(stringResource(R.string.player_screen_subtitles), ready) { panel = Panel.SUBTITLES },
                    // The group button (who it counts for, Live Group Sessions); in easy mode only who it counts for, said beside the buttons.
                    // The viewing pill: the people mark and the group, or the check and Individual (one look on the page and here).
                    groupLabel?.let { PlayerAction(it.text(), key = WITH_KEY, icon = if (chipFace?.isGroup == true) dev.raven.tv.ui.partners.GroupIcon else if (chipFace?.isList == true) androidx.compose.material.icons.Icons.AutoMirrored.Filled.List else androidx.compose.material.icons.Icons.Filled.Check) { toggle(Panel.GROUP) } },
                    // The chat: the last few messages and a row to answer from, over the picture.
                    chatLabel?.let { PlayerAction(it, key = CHAT_KEY, mark = chatNew, markWords = stringResource(R.string.player_screen_new_messages)) { chatWhole = false; panel = Panel.CHAT } },
                    PlayerAction(stringResource(R.string.player_screen_more), ready) { panel = Panel.MORE }.takeIf { !easy },
                    PlayerAction(if (showLyrics) stringResource(R.string.player_screen_hide_lyrics) else stringResource(R.string.player_screen_lyrics)) { showLyrics = !showLyrics }.takeIf { lyrics != null },
                    // Also while a format with no decoder of its own here plays as it is: Convert this time / Always convert.
                    PlayerAction(
                        when {
                            outOfStep != null -> stringResource(R.string.player_screen_fix_sync)
                            p?.method == dev.raven.core.model.PlayMethod.DIRECT_PLAY -> stringResource(R.string.player_screen_stuttering)
                            else -> stringResource(R.string.player_screen_why_converting)
                        },
                    ) { panel = Panel.FIX }
                        .takeIf {
                            !easy && capabilities != null && p != null && (outOfStep != null || p.method != dev.raven.core.model.PlayMethod.DIRECT_PLAY ||
                                dev.raven.core.playback.PlaybackDoctor.softwarePicture(p, capabilities))
                        },
                    // In More with Info and Write once it plays; here when it couldn't start, as More has nothing to show then.
                    reports?.takeIf { !easy && !ready && error != null }?.let {
                        PlayerAction(stringResource(R.string.send_report_open)) { reportOf = session.report() }
                    },
                ),
                // Down opens More (not in easy mode, which has no More).
                onDown = { if (!easy && ready) panel = Panel.MORE },
                note = chipFace?.label?.takeIf { easy }?.text(),
                onButtonsPlaced = { buttonsRow = it },
            )
        } }

        if (groupChat != null && chatAvailable) Reading({ withChip?.value }) { chip -> PlayerChat(
            // Over the picture: messages pass by at the top left; Chat brings them back to answer; Show all has the whole conversation.
            watchGroups, chip, item, groupChat,
            chatTitle = groupSession?.title ?: syncGroup?.name ?: noteGroups.firstOrNull()?.title,
            open = panel == Panel.CHAT && chatLabel != null, whole = chatWhole,
            onShowAll = { chatWhole = true },
            onDone = { if (panel == Panel.CHAT) { chatFaded[0] = true; controlsVisible = false; panel = Panel.NONE } },
            onTurn = ::turnGroupChat, positionMs = { player.currentPosition }, below = notice != null,
        ) }
        if (panel == Panel.GROUP && groupLabel != null) Reading({ withChip?.value }) { chip ->
            // Back goes back a page, then closes it; focus returns to the group button.
            if (chip != null) PlayerGroupPanel(
                watchGroups, company, chip, item, positionMs = { player.currentPosition }, onClose = { panel = Panel.NONE },
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
        if (groupChat != null && chatLabel != null && item != null) {
            // The chat on the user's phones' remotes too: what they send is posted here, as this TV.
            val chatPicks by remember(groupChat, watchGroups) { watchGroups?.chatPicks(groupChat) ?: groupChat.picks }.collectAsState(groupChat.picks.value)
            Reading({ dev.raven.core.partners.WithChip.chatWho(withChip?.value, groupSession?.title ?: syncGroup?.name ?: noteGroups.firstOrNull()?.title) }) { who -> ChatOnPhones(
                remote, repository.deviceId, item!!.id, groupChat,
                who = who.text(),
                onSaid = { watchGroups?.replySent(it, chatPicks) },
                picks = chatPicks, positionMs = { player.currentPosition }, onTurn = ::turnGroupChat,
            ) }
        }
        if (showUpNext && nextUp != null) {
            // Read once (the card counts down by itself), not from the clock state, so the screen isn't rebuilt by it.
            val remaining = remember(nextUp.id) { ((player.duration - player.currentPosition) / 1000).toInt() }
            // Over the small picture (writing) it's small too, and never takes focus from the script.
            if (shownPanel != null) SmallUpNext(
                nextUp, seconds = remaining.coerceIn(5, 15).takeIf { !film },
                onPlay = { rollOnTo(nextUp) }, onCountdownEnd = { rollOn(nextUp) }, onHide = { upNextHidden = true; refocus() }, playlist = upNextFrom,
                modifier = offPicture.align(Alignment.TopEnd).padding(top = PanelPicture.TOP, end = PanelPicture.END).size(PanelPicture.WIDTH, PanelPicture.HEIGHT),
            )
            else ActionCorner({ actionBottom() }, onSize = { actionSize = it }) {
                UpNextCard(
                    nextUp, repository, seconds = remaining.coerceIn(5, 15).takeIf { !film },
                    onPlay = { rollOnTo(nextUp) },
                    onCountdownEnd = { rollOn(nextUp) },
                    onHide = { upNextHidden = true; refocus() },
                    playlist = upNextFrom,
                )
            }
            // The same question on the phone's remote.
            val ask = remember(nextUp.id) {
                dev.raven.core.remote.RemotePrompt(
                    "upnext-${nextUp.id}-${System.currentTimeMillis()}", dev.raven.core.remote.RemotePrompt.Kind.UP_NEXT, repository.deviceId.orEmpty(),
                    nextUp.displayTitle, nextUp.episodeLabel,
                    listOf(dev.raven.core.remote.RemotePrompt.Choice("play"), dev.raven.core.remote.RemotePrompt.Choice("hide")),
                )
            }
            AskPhones(remote, ask) { choice -> if (choice == "play") rollOnTo(nextUp) else { upNextHidden = true; refocus() } }
        }


        // Who is in the Live Group Session, above the title and the timeline: with the controls, as it starts and ends, and as they react.
        if (sessionScene != null && shownPanel == null && !(panel == Panel.CHAT && chatWhole) && panel != Panel.MORE && panel != Panel.INFO) {
            SessionScenePeople(sessionScene, groupSession?.id.orEmpty(), repository) { controlsShown() }
        }

        // The Live Group Session: the countdown in the middle, the others' news top right; neither ever takes focus.
        SessionCountdown(
            sessionCountdown,
            if (sessionWaiting) groupSession?.let { s -> dev.raven.core.partners.SessionPrompt.waiting(s, watchGroups?.partners?.value?.wholeGroup(s.groupId)) }?.text() else null,
            starter = groupSession?.startedByMe == true,
            modifier = Modifier.align(Alignment.Center),
        )
        // The second subtitles keep the top centre to themselves (measured, so the notices sit below them).
        var secondLineHeight by remember { mutableIntStateOf(0) }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 36.dp, start = 96.dp, end = 96.dp).onSizeChanged { secondLineHeight = it.height }) {
            if (shownPanel == null) SecondSubtitleLine(session, settingsNow.subtitleStyle.scale)
        }

        // A stereo film or episode is playing on a new output with more than two speakers: a quiet
        // note once a day per output, never a dialog over the video or a change of focus.
        val output by session.soundOutput.collectAsState()
        val stereoNow = session.audioPath.collectAsState().value.inChannels == 2 && session.item.collectAsState().value?.mediaKind != dev.raven.core.model.MediaKind.AUDIO
        var speakerBanner by remember { mutableStateOf<dev.raven.core.playback.SoundOutput?>(null) }
        LaunchedEffect(output?.key, stereoNow) {
            val o = output ?: return@LaunchedEffect
            val s = settingsNow
            if (stereoNow && s.upmixStereo && dev.raven.core.playback.Speakers.shouldAsk(o, s.speakerLayouts, s.speakerAskLater, System.currentTimeMillis())) {
                speakerBanner = o
                playbackSettings.update { it.copy(speakerAskLater = dev.raven.core.playback.Speakers.askLater(it.speakerAskLater, o, System.currentTimeMillis())) }
            }
        }
        // Notices that never take focus, in one stack at the top right (below the second subtitles when
        // they're showing): the Live Group Session's news, which group this counts for, a new sound output.
        val stackTop by androidx.compose.animation.core.animateDpAsState(
            if (secondLineHeight > 0) 36.dp + with(density) { secondLineHeight.toDp() } + 16.dp else 32.dp, label = "notices",
        )
        androidx.compose.foundation.layout.Column(
            Modifier.align(Alignment.TopEnd).padding(top = stackTop, end = 48.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Reading({ controlsVisible }) { up -> SessionNoticeBanner(sessionNotice, controlsUp = up) }
            speakerBanner?.let { o -> SpeakersBanner(o, { speakerBanner = null }) }
        }

        stillAsk?.let { next ->
            val rewind = remember(next) { stillWatching?.rewind() }
            val keep = { stillAsk = null; stillWatching?.clear(); rollOnTo(next); Unit }
            val goBack = {
                stillAsk = null
                stillWatchingRewind?.invoke(rewind) { back -> if (back != null) rollOnTo(back) else onExit() } ?: onExit()
            }
            val stop = { stillAsk = null; stillWatching?.clear(); onExit() }
            val ask = remember(next.id) {
                dev.raven.core.remote.RemotePrompt(
                    "still-${next.id}-${System.currentTimeMillis()}", dev.raven.core.remote.RemotePrompt.Kind.STILL_WATCHING, repository.deviceId.orEmpty(),
                    next.displayTitle, next.episodeLabel,
                    listOfNotNull(
                        dev.raven.core.remote.RemotePrompt.Choice("keep"),
                        dev.raven.core.remote.RemotePrompt.Choice("back").takeIf { rewind != null },
                        dev.raven.core.remote.RemotePrompt.Choice("stop"),
                    ),
                )
            }
            AskPhones(remote, ask) { choice -> when (choice) { "keep" -> keep(); "back" -> goBack(); else -> stop() } }
            StillWatchingDialog(
                next = next,
                rewind = rewind,
                onKeepWatching = keep,
                onGoBack = goBack,
                onStop = stop,
                // Dozed off: put things back as they were at the last press, and stop.
                onNoAnswer = { stillWatchingRewind?.invoke(rewind) { onExit() } ?: onExit() },
            )
        }

        if (showSkip && skipSegment != null) {
            val seg = skipSegment
            PromptCorner(small = offPicture.takeIf { shownPanel != null }, { actionBottom() }, onSize = { actionSize = it }) { Reading({ rootFocused }) { rootHasIt -> SkipSegmentButton(
                seg,
                // Only when nothing else is in use: never from the controls someone is moving through.
                takeFocus = rootHasIt,
                onSkip = {
                    item?.let { skipWatch?.skipped(it.id, seg, System.currentTimeMillis()) }
                    session.skipTo(seg.endMs, dev.raven.core.playback.SkipBy.SKIP_BUTTON)
                    skipFaded = seg
                    skipFocused = false
                    watchOn()
                },
                onFocus = { skipFocused = it },
            ) } }
        }
        // Gone while it had focus (faded or its part ended): focus goes back where it belongs.
        LaunchedEffect(showSkip) { if (!showSkip && skipFocused) { skipFocused = false; refocus() } }

        if (showRepackage && shownPanel == null) {
            ActionCorner({ actionBottom() }, onSize = { actionSize = it }) {
                RepackageBanner(takeFocus = true, onRepackage = { session.repackageForSkipping(); refocus() })
            }
        }

        if (showStutter && shownPanel == null) stutterOffer?.let { offer ->
            ActionCorner({ actionBottom() }, onSize = { actionSize = it }) {
                StutterBanner(offer, takeFocus = true, onFix = { session.takeStutterFix(it); refocus() })
            }
        }

        if (showLower && shownPanel == null) lowerOffer?.let { to ->
            ActionCorner({ actionBottom() }, onSize = { actionSize = it }) {
                LowerQualityBanner(to, takeFocus = true, onLower = { session.lowerQuality(to); refocus() }, headline = lowerWhy?.headline?.text() ?: stringResource(R.string.player_screen_keeps_buffering))
            }
        }

        creditAction?.takeIf { !showUpNext }?.let { a ->
            // The banner's button on the phone too.
            val ask = remember(a) {
                (a is dev.raven.core.playback.CreditSkipper.Action.Skip || a is dev.raven.core.playback.CreditSkipper.Action.Offer).takeIf { it }?.let {
                    dev.raven.core.remote.RemotePrompt(
                        "credits-${System.currentTimeMillis()}", dev.raven.core.remote.RemotePrompt.Kind.CREDIT_SCENE, repository.deviceId.orEmpty(),
                        dev.raven.core.playback.CreditSkipper.code(a), null, listOf(dev.raven.core.remote.RemotePrompt.Choice("act")),
                    )
                }
            }
            AskPhones(remote, ask) {
                when (a) {
                    is dev.raven.core.playback.CreditSkipper.Action.Skip -> session.skipTo(a.backMs, dev.raven.core.playback.SkipBy.CREDIT_SCENES)
                    is dev.raven.core.playback.CreditSkipper.Action.Offer -> session.skipTo(a.toMs, dev.raven.core.playback.SkipBy.CREDIT_SCENES)
                    else -> Unit
                }
                creditAction = null
                refocus()
            }
            PromptCorner(small = offPicture.takeIf { shownPanel != null }, { actionBottom() }, onSize = { actionSize = it }) { CreditSceneBanner(
                a, small = shownPanel != null,
                // Never takes focus from More, Info or a dialog; Back closes those first anyway.
                takeFocus = panel == Panel.NONE && person == null && shownPanel == null,
                onAct = { act ->
                    when (act) {
                        is dev.raven.core.playback.CreditSkipper.Action.Skip -> session.skipTo(act.backMs, dev.raven.core.playback.SkipBy.CREDIT_SCENES)
                        is dev.raven.core.playback.CreditSkipper.Action.Offer -> session.skipTo(act.toMs, dev.raven.core.playback.SkipBy.CREDIT_SCENES)
                        else -> Unit
                    }
                    watchOn()
                },
                onDone = {
                    creditAction = null
                    refocus()
                },
            ) }
        }

        // In a scope of its own: its Settings tab follows the speed, sound mode and delays, and a change
        // to one rebuilds only More, not the player.
        if (panel == Panel.MORE && p != null) Apart {
            MoreSheet(
                moreTabs(
                    current = item,
                    titleStrips = titleStrips,
                    // The cast (as on the details page, when shown there); OK opens a pop-up over the video.
                    cast = if (showCast) item?.people.orEmpty().filter { it.imageTag != null || !it.role.isNullOrBlank() }.take(30) else emptyList(),
                    chapterImage = { i -> item?.let { repository.chapterImageUrl(it, i, 320) } },
                    personImage = repository::personImageUrl,
                    position = { position },
                    onChapter = { player.seekTo(it) },
                    onPerson = { person = it },
                    tools = listOfNotNull(
                        PlayerAction(stringResource(R.string.player_screen_info)) { panel = Panel.INFO },
                        *panels.map { PlayerAction(stringResource(it.panelLabel)) { panel = Panel.NONE; togglePanel(it) } }.toTypedArray(),
                        reports?.let { PlayerAction(stringResource(R.string.send_report_open)) { panel = Panel.NONE; reportOf = session.report() } },
                    ),
                    choices = rememberPlayerChoices(session, playbackSettings, repository, sleepAt, sleepAtEndState.value,
                        onSleep = { at, end -> sleepAt = at; sleepAtEndState.value = end }, onDone = { panel = Panel.NONE }, app = watchGroups,
                        frameRate = frameRateOverride, onFrameRate = { frameRateOverride = it }, displayHz = rememberDisplayHz(),
                        onSaveStyled = watchGroups?.takeIf { c ->
                            c.account.value?.isAdmin == true && c.companion.value?.features?.contains(dev.raven.core.diagnostics.TrackFixes.FEATURE) == true
                        }?.let { c ->
                            suspend {
                                val pl = session.plan.value
                                val title = item
                                if (pl != null && title != null) c.saveStyledTrack(title, pl.source, pl.subtitleIndex, session.subtitleLook.value)
                                Unit
                            }
                        }),
                ),
                // Never reopens on the episodes or collection (spoilers): Settings instead.
                initial = moreTab?.takeIf { it != "siblings" },
                onTab = { moreTab = it },
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }

        if (panel == Panel.INFO && p != null) {
            // Over the video with the controls out of the way; ▲▼ scroll it, Back closes it.
            // Its own composable, so what keeps changing (every second or two) rebuilds only the panel, never the player.
            LivePlaybackInfoPanel(session, capabilities, p, videoDecoder, audioDecoder, Modifier.align(Alignment.Center).padding(horizontal = 32.dp, vertical = 24.dp))
        }

        notice?.text()?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.TopStart).padding(32.dp).fillMaxWidth(0.55f)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), MaterialTheme.shapes.medium).padding(16.dp),
            )
        }
        error?.let {
            // While writing it's said on the small picture, never over the script.
            if (shownPanel != null) Text(
                it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = PanelPicture.TOP, end = PanelPicture.END).width(PanelPicture.WIDTH).padding(8.dp),
            )
            else Text(it.text(), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center))
        }
        if (testPlay != null) Text(
            testLeft?.let { stringResource(R.string.player_screen_test_play_left, (it + 999) / 1000) } ?: stringResource(R.string.player_screen_test_play_starting),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.TopEnd).padding(32.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), MaterialTheme.shapes.medium).padding(horizontal = 16.dp, vertical = 10.dp),
        )

        // The lists and the fixer are drawn here, in the player's own window, over everything else: in one of their own
        // they blinked over the pictures Raven's decoder draws (a Fire TV has one layer more to put together, and a dim one).
        if (panel in LIST_PANELS) Apart {
            // Where the button was as it was pressed: it shrinks back once the list has focus.
            val audio = stringResource(R.string.player_screen_audio)
            val subtitles = stringResource(R.string.player_screen_subtitles)
            val beside = remember(panel) { besideButton(if (panel == Panel.AUDIO) audio else subtitles) }
            when {
                panel == Panel.FIX && capabilities != null -> {
                    val diagnosis by androidx.compose.runtime.produceState<dev.raven.core.playback.PlaybackDiagnosis?>(null, plan) {
                        value = session.diagnosis(capabilities)
                    }
                    PlaybackFixDialog(
                        diagnosis = diagnosis,
                        error = null,
                        onFix = { fix -> session.applyFix(fix); panel = Panel.NONE },
                        onDismiss = { panel = Panel.NONE },
                        report = reports,
                        playing = { session.report() },
                        inPage = true,
                    )
                }
                p != null && panel == Panel.AUDIO -> TrackDialog(
                    audio, p.source.audioChoices(session.trackLabels(p)), p.audioIndex,
                    onSelect = { selectTrack(StreamKind.AUDIO, it); panel = Panel.NONE }, onDismiss = { panel = Panel.NONE },
                    anchor = beside, inPage = true,
                )
                p != null && panel == Panel.SUBTITLES -> TrackDialog(
                    subtitles, p.source.subtitleChoices(session.trackLabels(p)), p.subtitleIndex,
                    onSelect = { selectTrack(StreamKind.SUBTITLE, it); panel = Panel.NONE }, onDismiss = { panel = Panel.NONE },
                    anchor = beside, inPage = true,
                )
            }
        }
    }
    }

    // The button went (the title stopped being shared, or the session ended) while its panel was open.
    LaunchedEffect(groupLabel == null) { if (groupLabel == null && panel == Panel.GROUP) panel = Panel.NONE }
    LaunchedEffect(chatLabel == null) { if (chatLabel == null && panel == Panel.CHAT) panel = Panel.NONE }
    reportOf?.let { r -> reports?.let { c -> dev.raven.tv.ui.settings.SendReportPanel(c, onDismiss = { reportOf = null }, playing = r) } }
    person?.let { who ->
        // Focus stays on their photo in the cast strip; the controls stay up a while longer.
        PersonDialog(repository, who, item, onDismiss = { person = null; touch() }, onOpenPage = onOpenPerson?.let { open -> { person = null; open(who) } })
    }
}

/**
 * The action corner, bottom right: where whatever OK acts on over the video shows (Up Next, Skip
 * intro/recap/credits, a scene in the credits), sliding in from the right; [bottom] (read here) glides as the
 * controls come and go. [onSize]: how big it is, so subtitles lift above it and it docks in the controls.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ActionCorner(bottom: () -> androidx.compose.ui.unit.Dp, onSize: (androidx.compose.ui.unit.IntSize) -> Unit, content: @Composable () -> Unit) {
    // Read here, so the corner gliding as the controls come and go never rebuilds the player.
    val y by androidx.compose.animation.core.animateDpAsState(bottom(), label = "action-corner")
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false) }.apply { targetState = true }
    androidx.compose.animation.AnimatedVisibility(
        visibleState = shown,
        enter = androidx.compose.animation.slideInHorizontally { it / 2 } + fadeIn(),
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = y).onSizeChanged(onSize),
    ) { content() }
}

/** The action corner, or with [small] (the picture small while writing) the bottom of the small picture. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.PromptCorner(small: Modifier?, bottom: () -> androidx.compose.ui.unit.Dp, onSize: (androidx.compose.ui.unit.IntSize) -> Unit, content: @Composable () -> Unit) {
    if (small != null) Box(
        small.align(Alignment.TopEnd).padding(top = PanelPicture.TOP, end = PanelPicture.END).size(PanelPicture.WIDTH, PanelPicture.HEIGHT).padding(bottom = 6.dp),
        contentAlignment = Alignment.BottomCenter,
    ) { content() }
    else ActionCorner(bottom, onSize, content)
}

/** [read] read in a scope of its own, so a value that changes often (the clock) redraws only [content]. */
@Composable
internal fun <T> Reading(read: () -> T, content: @Composable (T) -> Unit) = content(read())

/** What the controls draw of who it's watched with ([dev.raven.core.partners.WithChip]): the same while only the group's own news changes. */
private data class ChipFace(val button: dev.raven.core.words.Words, val isGroup: Boolean, val isList: Boolean, val label: dev.raven.core.words.Words) {
    constructor(chip: dev.raven.core.partners.WithChip) : this(chip.button, chip.isGroup, chip.isList, chip.label)
}

/** [content] in a scope of its own: what it reads rebuilds only it, never the screen around it. */
@Composable
internal fun Apart(content: @Composable () -> Unit) = content()

/**
 * How many times the player's screen has been built, for tests: whatever keeps changing (the clock,
 * the controls coming and going, More's settings) must rebuild only its own part. A plain count, not
 * state, so counting never redraws anything.
 */
internal object PlayerBuilds {
    @Volatile var count = 0
}
