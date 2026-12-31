package dev.raven.mobile.ui

import platform.UIKit.additionalSafeAreaInsets
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import dev.raven.core.playback.infoSections
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitViewController
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.StreamKind
import dev.raven.core.playback.CreditSkipper
import dev.raven.core.playback.NextInCollection
import dev.raven.core.playback.PlaybackMoments
import dev.raven.core.playback.audioChoices
import dev.raven.core.playback.subtitleChoices
import kotlinx.coroutines.launch
import platform.AVKit.AVPlayerViewController
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.player_overlays_watch_credits
import dev.raven.mobile.ui.res.player_overlays_skip_to_it
import dev.raven.mobile.ui.res.player_desktop_timeline
import dev.raven.mobile.ui.res.player_desktop_timeline_state
import dev.raven.mobile.ui.res.player_ios_apple_player
import dev.raven.mobile.ui.res.player_ios_audio
import dev.raven.mobile.ui.res.player_ios_audio_sync
import dev.raven.mobile.ui.res.player_ios_back
import dev.raven.mobile.ui.res.player_ios_device_hardware
import dev.raven.mobile.ui.res.player_ios_downloaded_copy
import dev.raven.mobile.ui.res.player_ios_end_of_this
import dev.raven.mobile.ui.res.player_ios_how_it_plays
import dev.raven.mobile.ui.res.player_ios_in_sync
import dev.raven.mobile.ui.res.player_ios_keeps_buffering
import dev.raven.mobile.ui.res.player_ios_media_info
import dev.raven.mobile.ui.res.player_ios_minutes
import dev.raven.mobile.ui.res.player_ios_off
import dev.raven.mobile.ui.res.player_ios_pause
import dev.raven.mobile.ui.res.player_ios_play
import dev.raven.mobile.ui.res.player_ios_player
import dev.raven.mobile.ui.res.player_ios_playing
import dev.raven.mobile.ui.res.player_ios_reset
import dev.raven.mobile.ui.res.player_ios_second_subtitles
import dev.raven.mobile.ui.res.player_ios_sleep_timer
import dev.raven.mobile.ui.res.player_ios_sleep_timer_at
import dev.raven.mobile.ui.res.player_ios_sleep_timer_end
import dev.raven.mobile.ui.res.player_ios_source
import dev.raven.mobile.ui.res.player_ios_speed
import dev.raven.mobile.ui.res.player_ios_speed_normal
import dev.raven.mobile.ui.res.player_ios_streaming
import dev.raven.mobile.ui.res.player_ios_subtitle_timing
import dev.raven.mobile.ui.res.player_ios_subtitles
import dev.raven.mobile.ui.res.subtitle_look_file
import dev.raven.mobile.ui.res.subtitle_look_mine
import dev.raven.mobile.ui.res.subtitle_look_smart
import dev.raven.mobile.ui.res.subtitle_look_smart_mine
import dev.raven.mobile.ui.res.subtitle_look_title
import dev.raven.mobile.ui.res.player_ios_find_subtitles
import dev.raven.mobile.ui.res.player_ios_find_subtitles_more
import dev.raven.mobile.ui.res.player_ios_find_subtitles_detail
import dev.raven.mobile.ui.res.player_ios_play_on
import dev.raven.mobile.ui.res.player_ios_play_on_more
import dev.raven.mobile.ui.res.player_ios_play_on_detail
import dev.raven.mobile.platform.PlatformBackHandler
import org.jetbrains.compose.resources.stringResource

/**
 * Apple's player (AVPlayerViewController: its own controls, picture-in-picture and AirPlay) with
 * Raven's shared overlays on top: Audio and Subtitles menus, skip intro/recap, Up Next for
 * episodes and the next film of a collection, and scenes in the credits.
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
    testPlay: ((dev.raven.core.playback.TestPlayResult) -> Unit)?,
) {
    val container = actions.container
    val session = remember(itemId) { ApplePlayerSession(container, reported = clipEndMs == null) }
    DisposableEffect(session) {
        container.playersOpen.value++
        if (local) session.loadLocal(itemId, fromStart, startMs) else session.load(itemId, fromStart, startMs)
        container.remote.active = session
        onDispose {
            if (container.remote.active === session) container.remote.active = null
            session.release()
            container.playersOpen.value--
        }
    }

    val item by session.item.collectAsState()
    val plan by session.plan.collectAsState()
    val error by session.error.collectAsState()
    val positionMs by session.positionMs.collectAsState()
    val durationMs by session.durationMs.collectAsState()
    val segments by session.segments.collectAsState()
    val creditScenes by session.creditScenes.collectAsState()
    val ended by session.ended.collectAsState()
    var picking by remember { mutableStateOf<StreamKind?>(null) }
    var upNext by remember(itemId) { mutableStateOf<MediaItem?>(null) }
    var inPlaylist by remember(itemId) { mutableStateOf(false) }
    // The playlist whose order Up Next follows (its name), for the card's heading.
    var upNextFrom by remember { mutableStateOf<String?>(null) }
    var upNextHidden by remember(itemId) { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val easy = LocalDisplayPrefs.current.easyMode

    // "Still watching?": asked instead of rolling on when nothing's been pressed for a while.
    val still = container.stillWatching
    var stillAsk by remember { mutableStateOf<MediaItem?>(null) }
    val askStill by container.playbackSettings.settings.collectAsState(null)
    LaunchedEffect(item?.id) { item?.let { i -> if (clipEndMs == null) still.started(i.id, i.user.positionMs, i.user.played) } }
    DisposableEffect(session) {
        session.onInput = { session.item.value?.let { i -> still.input(i.id, session.currentMs(), i.user.played) } }
        onDispose { session.onInput = null }
    }
    fun pressed() = session.onInput?.invoke()
    // Moving on to the next one: the chat stays as it was (ChatKeptOpen).
    val chatOpenNow = remember { booleanArrayOf(false) }
    fun playNext(next: MediaItem) {
        ChatKeptOpen.left(chatOpenNow[0])
        onPlayNext?.invoke(next)
    }
    fun rollOn(next: MediaItem) {
        if (askStill?.askStillWatching != false && still.shouldAsk()) stillAsk = next
        else { still.rollingOn(next.id); playNext(next) }
    }

    // Sleep timer: pauses at a time, or stops at the end of this instead of rolling on.
    var sleepAt by remember { mutableStateOf<Long?>(null) }
    var sleepAtEnd by remember { mutableStateOf(false) }
    LaunchedEffect(sleepAt) {
        val at = sleepAt ?: return@LaunchedEffect
        kotlinx.coroutines.delay((at - dev.raven.android.nowMs()).coerceAtLeast(0))
        session.pause()
        sleepAt = null
    }

    // A "Watch from here" stretch ends at its end; an episode rolls on to the next (unless Up Next was put away);
    // anything else ends when the stream does.
    LaunchedEffect(positionMs, ended) {
        val next = upNext
        when {
            clipEndMs != null && positionMs >= clipEndMs -> onEnded()
            !ended -> Unit
            sleepAtEnd -> onExit()
            clipEndMs == null && next != null && (next.isEpisode || inPlaylist) && onPlayNext != null && !upNextHidden -> rollOn(next)
            else -> onEnded()
        }
    }
    // What comes next: the following episode, or the next film of a small collection.
    LaunchedEffect(item?.id) {
        val current = item ?: return@LaunchedEffect
        upNextFrom = null
        // A channel with a group: the channel says what follows, once this ends.
        if (container.groupSessions.rollsOn(current.id)) return@LaunchedEffect
        // A sitting of a playlist (started from it; queues too, so its own record counts it): its order decides. Asked first.
        val ctx = if (!local && clipEndMs == null) runCatching { actions.container.playlists.contextOf(current) }.getOrNull() else null
        if (onPlayNext == null) return@LaunchedEffect
        if (ctx != null) {
            inPlaylist = true
            upNext = ctx.next
            upNextFrom = ctx.name
            return@LaunchedEffect
        }
        upNext = when {
            current.kind == ItemKind.MOVIE -> runCatching { actions.server.nextInCollection(current) }.getOrNull()
            local -> actions.container.downloads.nextDownloaded(current)
            current.isEpisode -> current.seriesId?.let { s -> runCatching { dev.raven.core.episodes.UpNext.after(current, actions.server.episodesForPlay(s)) }.getOrNull() }
            else -> null
        }
    }

    // Live chat, while this device is in a Live Group Session (or, kept for older apps, a SyncPlay group) with chat (Companion plugin).
    val syncGroup = container.syncPlay.group.collectAsState().value
    val groupSession = container.groupSessions.current.collectAsState().value
    val chatGroup = container.chat.groupId.collectAsState().value?.takeIf { !local && ((groupSession != null && it == groupSession.id) || (syncGroup != null && it == syncGroup.id)) }
    // Group chat: the watch group's notes along this title pop up as they're reached (live in a Live Group Session too).
    val groupChat = rememberGroupChat(actions, item?.id, enabled = !local && clipEndMs == null) { session.currentMs() }
    val chatAvailable = groupChatAvailable(groupChat, chatGroup != null)
    val playerPrefs by container.playbackSettings.settings.collectAsState(null)
    // Who this is watched with: the group button, for titles shared with a watch group and Live Group Sessions.
    val company = rememberWatchCompany(
        actions, item, enabled = !local && clipEndMs == null && testPlay == null, groupChat,
        positionMs = { session.currentMs() }, durationMs = { session.durationMs.value },
        segments = { session.segments.value },
    )
    val withChip = company?.chip?.collectAsState()?.value
    var withOpen by remember { mutableStateOf(false) }
    var chatOpen by remember { mutableStateOf(false) }
    var chatWhole by remember { mutableStateOf(false) }
    fun closeChat() {
        chatOpen = false
        chatWhole = false
    }
    // How far in from the right the whole chat reaches (px).
    var chatAside by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    chatOpenNow[0] = chatOpen && chatWhole
    LaunchedEffect(item?.id, chatAvailable) { if (chatAvailable && ChatKeptOpen.take()) { chatWhole = true; chatOpen = true } }
    // The chat over the picture: the corner to answer from, or the whole of it (sideways over the right side, upright under the picture).
    val chatPane = chatOpen && chatWhole && !easy && groupChat != null && chatAvailable
    val chatCorner = chatOpen && !chatWhole && !easy && groupChat != null && chatAvailable
    // A Live Group Session on this part: the countdown, reports, and the others' pauses and jumps offered.
    val sessionPlayback = rememberSessionPlayback(
        container, item?.id, enabled = !local && clipEndMs == null && testPlay == null,
        position = { session.currentMs() }, paused = { session.isPaused },
        play = { session.play() }, pause = { session.pause() }, seekTo = { session.seekTo(it) },
    )
    // Who else is in it, and their reactions.
    val sessionScene = dev.raven.showviews.rememberSessionScene(sessionPlayback, groupChat, positionMs = { session.currentMs() }, durationMs = { session.durationMs.value }, segments = { session.segments.value })

    // The writing pane beside the picture (Writing plugin), as on the other players.
    val enabledPlugins by container.plugins.enabledIds.collectAsState(emptySet())
    val canWrite = testPlay == null && clipEndMs == null && dev.raven.core.writing.WritingPlugin.id in enabledPlugins
    var writing by remember { mutableStateOf(false) }
    // A song's lyrics, when the server has them; shown over the picture when asked for.
    val lyrics by androidx.compose.runtime.produceState<dev.raven.core.music.Lyrics?>(null, item?.id) {
        value = item?.takeIf { it.mediaKind == dev.raven.core.model.MediaKind.AUDIO }?.let { runCatching { actions.server.lyrics(it.id) }.getOrNull() }
    }
    var showLyrics by remember { mutableStateOf(false) }
    var chapters by remember { mutableStateOf(false) }
    var reportOf by remember { mutableStateOf<dev.raven.android.PlayerReport?>(null) }
    PlatformBackHandler(enabled = writing && !chatPane) { writing = false }

    // Writing has the screen and the picture plays on small (unless another split is chosen in it).
    val small = writing && canWrite && !easy && !chatPane && !chatCorner && (playerPrefs?.writingSplit ?: dev.raven.core.playback.WritingSplit.AUTO) == dev.raven.core.playback.WritingSplit.AUTO
    val asideWidth = with(androidx.compose.ui.platform.LocalDensity.current) { chatAside.toDp() }
    PlayerLayout(
        writing = chatPane || (writing && canWrite && !easy),
        split = if (chatPane) dev.raven.core.playback.WritingSplit.AUTO else playerPrefs?.writingSplit ?: dev.raven.core.playback.WritingSplit.AUTO,
        videoAspect = null,
        modifier = Modifier,
        pane = { picture ->
            if (chatPane && groupChat != null) PlayerChatPane(
                actions, withChip, item, groupChat,
                chatTitle = groupSession?.title ?: syncGroup?.name ?: groupChat.groups.collectAsState().value.firstOrNull()?.title,
                positionMs = { session.currentMs() },
                glass = true,
            ) { closeChat() }
            else WritingScreen(
                actions, onBack = { writing = false }, pane = true, playback = session.controls,
                headerActions = {
                    SplitChooser(playerPrefs?.writingSplit ?: dev.raven.core.playback.WritingSplit.AUTO) { choice ->
                        actions.scope.launch { container.playbackSettings.update { it.copy(writingSplit = choice) } }
                    }
                },
                picture = picture,
            )
        },
        small = small,
        over = chatPane,
        onAside = { chatAside = it },
        picture = {
        val engine by session.engine.collectAsState()
        val mpv = session.mpv
        if (engine == IosEngine.MPV && mpv != null) {
            androidx.compose.ui.viewinterop.UIKitView(factory = { mpv.view() }, modifier = Modifier.fillMaxSize())
        } else {
            UIKitViewController(
                factory = { AVPlayerViewController().apply { player = session.player; showsPlaybackControls = true } },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it.showsPlaybackControls = !small && !chatCorner
                    // Apple's controls keep to the left of the whole chat.
                    it.additionalSafeAreaInsets = platform.UIKit.UIEdgeInsetsMake(0.0, 0.0, 0.0, asideWidth.value.toDouble())
                },
            )
        }
        },
    ) {
        val engine by session.engine.collectAsState()
        if (engine == IosEngine.MPV && session.mpv != null && !small && !chatCorner) MpvControls(actions.server, session, item?.id, positionMs, durationMs)
        if (chatCorner) ChatTapAway { pressed(); closeChat() }
        var barHeight by remember { mutableStateOf(0.dp) }
        val density = androidx.compose.ui.platform.LocalDensity.current
        lyrics?.takeIf { showLyrics && !small }?.let { LyricsView(it, positionMs, onSeek = { ms -> pressed(); session.seekTo(ms) }) }

        // Back, the title, and the track menus (Apple's own controls stay below).
        if (!small && !chatCorner) PlayerTopBar(
            title = item?.displayTitle.orEmpty(), sub = item?.episodeLabel, easy = easy,
            onBack = { pressed(); onExit() },
            modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing).onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            // Who it counts for, the chat and Live Group Sessions (easy mode: who it counts for, said).
            withChip = withChip, onGroup = { pressed(); withOpen = true },
            chat = groupChat?.takeIf { chatAvailable }, onChat = { pressed(); chatWhole = false; chatOpen = true },
            lyricsShown = showLyrics.takeIf { lyrics != null }, onLyrics = { pressed(); showLyrics = !showLyrics },
            ready = plan != null,
            onChapters = { pressed(); chapters = true }.takeIf { !easy && clipEndMs == null && item?.chapters.orEmpty().isNotEmpty() },
            onAudio = { pressed(); picking = StreamKind.AUDIO }.takeIf { clipEndMs == null },
            onSubtitles = { pressed(); picking = StreamKind.SUBTITLE }.takeIf { clipEndMs == null },
            onMore = { pressed(); more = true }.takeIf { !easy && clipEndMs == null },
            onReport = { pressed(); actions.scope.launch { reportOf = session.report() }; Unit }.takeIf { !easy && clipEndMs == null && plan == null && error != null },
        )

        val next = upNext
        val film = next != null && !next.isEpisode && !inPlaylist
        val upNextAt = (if (film) NextInCollection.offerAtMs(durationMs, segments, item?.chapters.orEmpty()) else PlaybackMoments.upNextAtMs(durationMs, segments))
            .let { at -> creditScenes?.upNextAt(at, durationMs) ?: at }
        val showUpNext = next != null && onPlayNext != null && !upNextHidden && !sleepAtEnd && upNextAt != null && positionMs >= upNextAt
        val skipNow = PlaybackMoments.skippable(segments, positionMs).takeIf { !showUpNext && clipEndMs == null }
        val lowerOffer by session.travel.offer.collectAsState()
        val lowerWhy by session.travel.why.collectAsState()
        if (!small) LowerQualityPrompt(lowerOffer?.takeIf { skipNow == null && !showUpNext }, onLower = session::lowerQuality, onDismiss = session.travel::dismiss, headline = lowerWhy?.short?.text() ?: stringResource(Res.string.player_ios_keeps_buffering))
        session.notice.collectAsState().value?.takeIf { !small }?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp, start = 24.dp, end = 24.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(16.dp),
            )
        }
        if (clipEndMs == null && !small) SkipButton(skipNow) {
            item?.let { i -> container.skipWatch.skipped(i.id, it, dev.raven.android.nowMs()) }
            session.seekTo(it.endMs)
        }
        LaunchedEffect(positionMs / 1000) { item?.let { i -> container.skipWatch.position(i.id, positionMs, dev.raven.android.nowMs()) } }
        if (showUpNext && next != null && !small) {
            val remaining = ((durationMs - positionMs) / 1000).toInt()
            UpNextCard(next, actions.server, seconds = remaining.coerceIn(5, 15).takeIf { !film }, onPlay = { pressed(); playNext(next) }, onHide = { pressed(); upNextHidden = true }, onCountdownEnd = { rollOn(next) }, playlist = upNextFrom)
        }

        // Scenes in the credits: skipped to when sure (and allowed), else offered or a heads-up.
        val autoSkip = LocalDisplayPrefs.current.creditScenes && container.syncPlay.group.collectAsState().value == null && groupSession == null
        val skipper = remember(creditScenes, autoSkip) { creditScenes?.let { CreditSkipper(it, autoSkip) } }
        var creditAction by remember(item?.id) { mutableStateOf<CreditSkipper.Action?>(null) }
        LaunchedEffect(skipper, positionMs / 500) {
            if (clipEndMs != null) return@LaunchedEffect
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

        // Smart styling in Apple's player: Raven draws the track's lines (signs at the top).
        session.smartSubtitles.collectAsState().value?.let { smart ->
            SmartSubtitleLines(smart, positionMs, playerPrefs?.subtitleStyle ?: dev.raven.core.playback.SubtitleStyle())
        }

        // Dual subtitles: the second one's current line at the top.
        session.secondSubtitle.collectAsState().value?.takeIf { !small }?.let { second ->
            dev.raven.core.playback.SecondSubtitles.at(second.cues, positionMs)?.let { line ->
                Text(
                    line, color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize * (playerPrefs?.subtitleStyle?.scale ?: 1f)),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 52.dp, start = 24.dp, end = 24.dp)
                        .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (small) {
            val label = when (creditAction) {
                is dev.raven.core.playback.CreditSkipper.Action.Skip -> stringResource(Res.string.player_overlays_watch_credits)
                is dev.raven.core.playback.CreditSkipper.Action.Offer -> stringResource(Res.string.player_overlays_skip_to_it)
                else -> null
            }
            SmallPictureOverlay(
                session.controls,
                next = next.takeIf { showUpNext }, nextSeconds = ((durationMs - positionMs) / 1000).toInt().coerceIn(5, 15).takeIf { !film },
                onPlayNext = { next?.let { playNext(it) } }, onHideNext = { upNextHidden = true }, onCountdownEnd = { next?.let { rollOn(it) } },
                skip = skipNow, onSkip = {
                    item?.let { i -> container.skipWatch.skipped(i.id, it, dev.raven.android.nowMs()) }
                    session.seekTo(it.endMs)
                },
                offer = label?.let { l -> l to {
                    when (val a = creditAction) {
                        is dev.raven.core.playback.CreditSkipper.Action.Skip -> session.seekTo(a.backMs)
                        is dev.raven.core.playback.CreditSkipper.Action.Offer -> session.seekTo(a.toMs)
                        else -> Unit
                    }
                    creditAction = null
                } },
                error = null,
            )
            // The offer goes by itself, as the full-size banner does.
            LaunchedEffect(creditAction) { if (creditAction != null) { kotlinx.coroutines.delay(10_000); creditAction = null } }
        }
        // Under the top row, which is always up here.
        if (groupChat != null && chatAvailable && !easy && !small) PlayerChatOver(
            actions, withChip, item, groupChat, open = chatCorner, passing = !chatPane,
            onShowAll = { pressed(); chatWhole = true }, onClose = { closeChat() }, positionMs = { session.currentMs() },
            below = barHeight,
        )
        // Apple's controls don't say when they're up: here the names show as it starts, at the credits and with a reaction.
        SessionOverlay(sessionPlayback, container, Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing), sessionScene.takeIf { !small })

        stillAsk?.let { next ->
            val rewind = remember(next) { still.rewind() }
            StillWatchingPrompt(
                next = next,
                rewind = rewind,
                onKeepWatching = { stillAsk = null; still.clear(); playNext(next) },
                onGoBack = {
                    stillAsk = null
                    actions.scope.launch {
                        rewind?.let { container.rewindStillWatching(it) }
                        val back = rewind?.let { actions.container.titleAfter(it) }
                        if (back != null) playNext(back) else onExit()
                    }
                },
                onStop = { stillAsk = null; still.clear(); onExit() },
                onNoAnswer = {
                    // Dozed off: put things back as they were at the last press, and stop.
                    actions.scope.launch {
                        rewind?.let { container.rewindStillWatching(it) }
                        onExit()
                    }
                },
            )
        }

        when {
            error != null -> Column(Modifier.align(Alignment.Center).background(Color(0xCC000000), RoundedCornerShape(12.dp)).padding(24.dp)) {
                Text(error!!, color = MaterialTheme.colorScheme.error)
                Button(onClick = onExit, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(Res.string.player_ios_back)) }
            }
            plan == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = accentColor())
        }
    }

    val p = plan
    if (withOpen && !easy && withChip != null) {
        PlayerGroupSheet(actions, company, withChip, item, positionMs = { session.currentMs() }) { withOpen = false }
    }
    if (more && p != null) IosPlayerMore(
        actions, session, p, local, sleepAt, sleepAtEnd, onSleep = { at, end -> sleepAt = at; sleepAtEnd = end },
        // Sent to another device: the player here closes (PlayOnDevices opens the remote).
        onPlayedElsewhere = { more = false; onExit() },
        onReport = { more = false; actions.scope.launch { reportOf = session.report() } },
        onWrite = { more = false; writing = true }.takeIf { canWrite && !writing && !chatPane },
        choosesQuality = !local && testPlay == null,
    ) { more = false }
    if (chapters) item?.let { ChapterSheet(it, actions.server, session.currentMs(), onSeek = { at -> session.seekTo(at); chapters = false }, onDismiss = { chapters = false }) }
    reportOf?.let { r -> SendReportDialog(container, onDismiss = { reportOf = null }, playing = r) }
    when {
        p == null || picking == null -> Unit
        picking == StreamKind.AUDIO -> TrackPicker(stringResource(Res.string.player_ios_audio), p.source.audioChoices(session.trackLabels(p)), p.audioIndex, { session.selectTrack(StreamKind.AUDIO, it); picking = null }) { picking = null }
        else -> TrackPicker(stringResource(Res.string.player_ios_subtitles), p.source.subtitleChoices(session.trackLabels(p)), p.subtitleIndex, { session.selectTrack(StreamKind.SUBTITLE, it); picking = null }) { picking = null }
    }
}

/**
 * mpv has no controls of its own: a tap shows these (play/pause, 10 seconds back and on, the
 * timeline with times, and the server's picture of the spot while it's dragged) and they fade after a few seconds.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MpvControls(
    server: dev.raven.core.MediaServer, session: ApplePlayerSession, itemId: String?, positionMs: Long, durationMs: Long,
) {
    val trickplay by session.trickplay.collectAsState()
    // Where the picture and the timeline are, for the preview over it (the picture may share the screen with a pane).
    var area by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var bar by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var shown by remember { mutableStateOf(false) }
    var touchedAt by remember { mutableStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(shown, touchedAt) {
        if (!shown) return@LaunchedEffect
        kotlinx.coroutines.delay(4_000)
        if (dragging == null) shown = false
    }
    fun touch() { shown = true; touchedAt = dev.raven.android.nowMs() }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { area = it.positionInRoot() }.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
        ) { if (shown) shown = false else touch() },
    )
    androidx.compose.animation.AnimatedVisibility(shown && dragging == null, modifier = Modifier.align(Alignment.Center)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
            PlayerPill("−10", { session.seekTo(positionMs - 10_000); touch() })
            PlayerPill(if (session.isPaused) stringResource(Res.string.player_ios_play) else stringResource(Res.string.player_ios_pause), { session.togglePlay(); touch() })
            PlayerPill("+10", { session.seekTo(positionMs + 10_000); touch() })
        }
    }
    androidx.compose.animation.AnimatedVisibility(shown, modifier = Modifier.align(Alignment.BottomCenter)) {
        Column(Modifier.fillMaxWidth().background(playerFade(top = false)).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp)) {
            val duration = durationMs.coerceAtLeast(1)
            val timelineLabel = stringResource(Res.string.player_desktop_timeline)
            val timelineState = stringResource(Res.string.player_desktop_timeline_state, clockOf(positionMs), clockOf(durationMs))
            androidx.compose.material3.Slider(
                value = dragging ?: (positionMs.toFloat() / duration),
                onValueChange = { dragging = it; touch() },
                onValueChangeFinished = { dragging?.let { session.seekTo((it * duration).toLong()) }; dragging = null },
                modifier = Modifier.onGloballyPositioned { bar = it.boundsInRoot() }
                    .semantics { contentDescription = timelineLabel; stateDescription = timelineState },
                colors = playerSliderColors(),
            )
            Row {
                Text(clockOf(dragging?.let { (it * duration).toLong() } ?: positionMs), color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(clockOf(durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    dragging?.let { at ->
        itemId?.let { TrickplayPreview(server, it, trickplay, (at * durationMs).toLong(), bar.left - area.x + at * bar.width, bar.top - area.y) }
    }
}

private fun clockOf(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

/**
 * The iOS player's More: speed, the sleep timer, subtitle timing and audio sync (in mpv; Apple's
 * player keeps its own), a second subtitle at the top, and how it plays (the plan's rows, with the
 * full media info a press away). Android's sound modes stay Android's.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun IosPlayerMore(
    actions: AppActions, session: ApplePlayerSession, plan: dev.raven.core.model.PlaybackPlan, local: Boolean,
    sleepAt: Long?, sleepAtEnd: Boolean, onSleep: (at: Long?, atEnd: Boolean) -> Unit,
    onPlayedElsewhere: () -> Unit, onReport: () -> Unit, onWrite: (() -> Unit)?,
    groupChat: (@Composable () -> Unit)? = null, choosesQuality: Boolean = true, onDismiss: () -> Unit,
) {
    // Find subtitles and Play on another device open in More's place, with Back (as on the others).
    var page by remember { mutableStateOf(IosMorePage.MAIN) }
    val itemNow by session.item.collectAsState()
    if (page != IosMorePage.MAIN) {
        RavenSheet(onDismissRequest = onDismiss, solid = false) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { page = IosMorePage.MAIN }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.player_ios_back)) }
                    Text(
                        if (page == IosMorePage.SUBTITLES) stringResource(Res.string.player_ios_find_subtitles) else stringResource(Res.string.player_ios_play_on),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                when (page) {
                    IosMorePage.SUBTITLES -> SubtitleSearch(actions.server, itemNow?.id, onDone = { language ->
                        session.reloadWithNewSubtitle(language)
                        onDismiss()
                    })
                    IosMorePage.PLAY_ON -> PlayOnDevices(actions, itemNow, positionMs = { session.currentMs() }, plan = { session.plan.value }, onPlayed = onPlayedElsewhere)
                    IosMorePage.MAIN -> Unit
                }
            }
        }
        return
    }
    val speed by session.speed.collectAsState()
    val offset by session.subtitleOffsetMs.collectAsState()
    val audioDelay by session.audioDelayMs.collectAsState()
    val engine by session.engine.collectAsState()
    val second by session.secondSubtitle.collectAsState()
    val item by session.item.collectAsState()
    var info by remember { mutableStateOf(false) }
    if (info) {
        val text = remember(plan, item) { dev.raven.core.playback.MediaInfo.render(item, plan.source, plan, local = local) }
        MediaInfoDialog(text) { info = false }
        return
    }
    RavenSheet(onDismissRequest = onDismiss, solid = false) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            // How it plays is further down this sheet.
            PlayerTools(onInfo = null, onWrite = onWrite, onReport = onReport)
            groupChat?.invoke()
            if (choosesQuality) PlayerQualityChoice(actions.container, plan, item?.runtimeMs, onChosen = session::qualityChosen)
            Text(stringResource(Res.string.player_ios_speed), style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                    androidx.compose.material3.FilterChip(selected = speed == s, onClick = { session.setSpeed(s) }, label = { Text(if (s == 1f) stringResource(Res.string.player_ios_speed_normal) else "${s}×") })
                }
            }
            if (engine == IosEngine.MPV) {
                Text(stringResource(Res.string.player_ios_subtitle_timing, if (offset != 0L) "${if (offset > 0) "+" else ""}${offset / 1000.0}s" else stringResource(Res.string.player_ios_in_sync)), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    listOf(-1000L, -250L, 250L, 1000L).forEach { d ->
                        androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(offset + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d) / 1000.0}s") })
                    }
                    if (offset != 0L) androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(0) }, label = { Text(stringResource(Res.string.player_ios_reset)) })
                }
                // Remembered for this device (Bluetooth headphones, AirPlay to a receiver that adds lag).
                Text(stringResource(Res.string.player_ios_audio_sync, dev.raven.core.playback.AudioSync.label(audioDelay).text()), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    fun set(ms: Int) {
                        session.setAudioDelay(ms)
                        actions.scope.launch { actions.container.playbackSettings.update { it.copy(audioDelayMs = session.audioDelayMs.value) } }
                    }
                    dev.raven.core.playback.AudioSync.STEPS.forEach { d ->
                        androidx.compose.material3.AssistChip(onClick = { set(audioDelay + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms") })
                    }
                    if (audioDelay != 0) androidx.compose.material3.AssistChip(onClick = { set(0) }, label = { Text(stringResource(Res.string.player_ios_reset)) })
                }
            }
            // Sleep timer, as on Android: after a while, or at the end of this (no rolling on).
            Text(
                sleepAt?.let { stringResource(Res.string.player_ios_sleep_timer_at, dev.raven.mobile.platform.formatTime(it)) } ?: if (sleepAtEnd) stringResource(Res.string.player_ios_sleep_timer_end) else stringResource(Res.string.player_ios_sleep_timer),
                style = MaterialTheme.typography.titleSmall,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(selected = sleepAt == null && !sleepAtEnd, onClick = { onSleep(null, false) }, label = { Text(stringResource(Res.string.player_ios_off)) })
                listOf(15, 30, 45, 60, 90).forEach { m ->
                    androidx.compose.material3.FilterChip(selected = false, onClick = { onSleep(dev.raven.android.nowMs() + m * 60_000L, false) }, label = { Text(stringResource(Res.string.player_ios_minutes, m)) })
                }
                androidx.compose.material3.FilterChip(selected = sleepAtEnd, onClick = { onSleep(null, true) }, label = { Text(stringResource(Res.string.player_ios_end_of_this)) })
            }
            if (plan.subtitleIndex >= 0) {
                val look by session.subtitleLook.collectAsState()
                Text(stringResource(Res.string.subtitle_look_title), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    listOf(
                        dev.raven.core.playback.SubtitleLook.SMART to Res.string.subtitle_look_smart,
                        dev.raven.core.playback.SubtitleLook.FILE to Res.string.subtitle_look_file,
                        dev.raven.core.playback.SubtitleLook.MINE to Res.string.subtitle_look_mine,
                        dev.raven.core.playback.SubtitleLook.SMART_MINE to Res.string.subtitle_look_smart_mine,
                    ).forEach { (l, name) ->
                        androidx.compose.material3.FilterChip(selected = look == l, onClick = { session.chooseSubtitleLook(l) }, label = { Text(stringResource(name)) })
                    }
                }
                val fromHousehold by session.lookFromHousehold.collectAsState()
                SubtitleLookNote(fromHousehold)
                if (look == dev.raven.core.playback.SubtitleLook.SMART) {
                    val accent by session.subtitleAccent.collectAsState()
                    SubtitleAccentChoice(accent, session::chooseSubtitleAccent)
                }
            }
            val choices = dev.raven.core.playback.SecondSubtitles.choices(plan.source, plan.subtitleIndex)
            if (choices.isNotEmpty()) {
                Text(stringResource(Res.string.player_ios_second_subtitles), style = MaterialTheme.typography.titleSmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }, label = { Text(stringResource(Res.string.player_ios_off)) })
                    choices.forEach { c ->
                        androidx.compose.material3.FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }, label = { Text(trackTitle(c) + (trackDetail(c)?.let { " · $it" } ?: "")) })
                    }
                }
            }
            Text(stringResource(Res.string.player_ios_how_it_plays), style = MaterialTheme.typography.titleSmall)
            // Who decodes: mpv says (its properties); Apple's player names no decoder.
            val decoding = remember(engine) { session.mpv?.takeIf { engine == IosEngine.MPV }?.let { m -> dev.raven.core.playback.MpvDecoding.read { m.property(it) } } }
            // In the order the picture travels: the file, the server, this device.
            val sections = listOf(stringResource(Res.string.player_ios_playing) to listOf(stringResource(Res.string.player_ios_player) to (if (engine == IosEngine.MPV) "mpv" else stringResource(Res.string.player_ios_apple_player)), stringResource(Res.string.player_ios_source) to (if (local) stringResource(Res.string.player_ios_downloaded_copy) else stringResource(Res.string.player_ios_streaming)))) +
                plan.infoSections(
                    null, null,
                    pictureWords = decoding?.let { dev.raven.core.playback.Decoders.mpvPicture(it, stringResource(Res.string.player_ios_device_hardware)) } ?: dev.raven.core.playback.Decoders.APPLE_PLAYER.takeIf { decoding == null },
                    soundWords = decoding?.let { dev.raven.core.playback.Decoders.mpvSound(it) } ?: dev.raven.core.playback.Decoders.APPLE_PLAYER.takeIf { decoding == null },
                    quality = session.travel.quality.collectAsState().value,
                    serverReport = session.serverReport.collectAsState().value,
                ).map { s -> s.title.text() to s.rows.map { (k, v) -> k.text() to v.text() } }
            sections.forEach { (title, rows) ->
                Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
                rows.forEach { (label, value) ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            TextButton(onClick = { info = true }) { Text(stringResource(Res.string.player_ios_media_info)) }
            // Subtitles from the server's providers (not for a downloaded copy), and carrying on elsewhere.
            if (!local) PlayerMenuRow(stringResource(Res.string.player_ios_find_subtitles_more), stringResource(Res.string.player_ios_find_subtitles_detail)) { page = IosMorePage.SUBTITLES }
            if (!local) PlayerMenuRow(stringResource(Res.string.player_ios_play_on_more), stringResource(Res.string.player_ios_play_on_detail)) { page = IosMorePage.PLAY_ON }
        }
    }
}

private enum class IosMorePage { MAIN, SUBTITLES, PLAY_ON }

/**
 * Smart subtitles over Apple's player (the iPhone's simpler version): each kind of line in its
 * colour (foreign lines the show's accent, songs its second colour, sounds grey; all the device's
 * text colour in Smart styling, my colours), italics and dimmed sound descriptions as the pieces
 * say, signs and lines placed at the top drawn at the top, the rest at the bottom.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.SmartSubtitleLines(smart: ApplePlayerSession.Smart, positionMs: Long, style: dev.raven.core.playback.SubtitleStyle) {
    val now = smart.lines.filter { positionMs in it.startMs until it.endMs }
    if (now.isEmpty()) return
    val mine = smart.look == dev.raven.core.playback.SubtitleLook.SMART_MINE
    fun colourOf(kind: dev.raven.core.playback.LineKind): Color = Color(
        when (kind) {
            dev.raven.core.playback.LineKind.FOREIGN -> if (mine) style.textColor else smart.show.accent
            dev.raven.core.playback.LineKind.SONG -> if (mine) style.textColor else smart.show.accent2
            dev.raven.core.playback.LineKind.SOUND -> 0xFFB8B8B8L
            dev.raven.core.playback.LineKind.SIGN -> 0xFFFFFFFFL
            else -> style.textColor
        }.toInt(),
    )
    val box = when (style.background) {
        dev.raven.core.playback.SubtitleBackground.SOLID -> Color.Black
        dev.raven.core.playback.SubtitleBackground.SHADED -> Color(0x99000000)
        else -> Color.Transparent
    }
    val shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 2f), blurRadius = 4f)
    val base = MaterialTheme.typography.titleLarge
    @Composable
    fun lines(group: List<ApplePlayerSession.SmartLine>, modifier: Modifier) {
        if (group.isEmpty()) return
        androidx.compose.foundation.layout.Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            group.forEach { line ->
                val colour = colourOf(line.kind)
                val text = androidx.compose.ui.text.buildAnnotatedString {
                    line.pieces.forEach { piece ->
                        pushStyle(androidx.compose.ui.text.SpanStyle(
                            color = if (piece.dim) colour.copy(alpha = 0.62f) else colour,
                            fontStyle = if (piece.italic || line.kind == dev.raven.core.playback.LineKind.FOREIGN || line.kind == dev.raven.core.playback.LineKind.SONG) androidx.compose.ui.text.font.FontStyle.Italic else null,
                        )); append(piece.text); pop()
                    }
                }
                val sign = line.kind == dev.raven.core.playback.LineKind.SIGN
                Text(
                    text,
                    style = base.copy(fontSize = base.fontSize * style.scale * (if (sign) 0.8f else 1f), shadow = if (box == Color.Transparent && !sign) shadow else null),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.background(if (sign) Color(0xB3000000) else box, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
    val (top, bottom) = now.partition { it.top || it.kind == dev.raven.core.playback.LineKind.SIGN }
    lines(top, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 24.dp, start = 24.dp, end = 24.dp))
    lines(bottom, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = (style.bottomMargin * 400).dp + 16.dp, start = 24.dp, end = 24.dp))
}
