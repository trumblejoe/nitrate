package dev.nitrate.android.remote

import dev.nitrate.core.MediaServer
import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.remote.RemotePrompt
import dev.nitrate.core.syncplay.SyncPlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A player that other apps can steer through the server (pause, seek, change tracks). */
interface RemotePlayer {
    /** A playstate command from the server ("Pause", "Seek" with [seekMs]…). */
    fun handleRemote(command: String, seekMs: Long?)
    fun selectTrack(kind: StreamKind, index: Int)

    /** What's playing here and how far in, for a child's screen time and bedtime; null when nothing is. */
    fun nowPlaying(): NowPlaying? = null

    /** The bedtime wind-down: the sound at [fraction] of what it was (1: as it was). */
    fun quieter(fraction: Float) {}
}

/** The title on screen in a player, [playing] (not paused), at [positionMs] of [durationMs] (0: not known yet). */
data class NowPlaying(val item: dev.nitrate.core.model.MediaItem, val playing: Boolean, val positionMs: Long, val durationMs: Long) {
    val remainingMs: Long get() = if (durationMs > 0) (durationMs - positionMs).coerceAtLeast(0) else Long.MAX_VALUE
}

/**
 * The server's live connection while signed in. Playback commands from other apps go straight
 * to the [active] player; everything else (play this, messages, volume, library changes) is
 * passed on through [events] for the app to act on.
 */
class RemoteControlHub(
    private val server: MediaServer,
    private val syncPlay: SyncPlayController? = null,
    /** The server added items to libraries (e.g. look for new episodes). */
    private val onItemsAdded: () -> Unit = {},
    /** Another device asks to play something here, with what it said it's a sitting of: the request the app acts on. */
    private val onPlay: (ServerEvent.Play, dev.nitrate.core.remote.RemoteSitting?) -> ServerEvent.Play = { play, _ -> play },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<ServerEvent> = _events
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    /** The player on screen, if any; set by player screens. */
    @kotlin.concurrent.Volatile
    var active: RemotePlayer? = null

    /** Connects (once) and keeps reconnecting until [stop]. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            server.events().collect { e ->
                when (e) {
                    ServerEvent.Connected -> {
                        _connected.value = true
                        // Whatever was said while it was down never reached this app.
                        if (connectedBefore) _reconnected.tryEmit(Unit)
                        connectedBefore = true
                        launch { server.reportCapabilities() }
                    }
                    ServerEvent.Disconnected -> _connected.value = false
                    is ServerEvent.Playstate -> active?.handleRemote(e.command, e.seekMs)
                    is ServerEvent.SyncPlayCommand, is ServerEvent.SyncPlayGroupUpdate -> syncPlay?.handle(e)
                    is ServerEvent.LibraryChanged -> if (e.added.isNotEmpty()) onItemsAdded()
                    // Watch party news from the Companion: never shown as a message.
                    is ServerEvent.General if e.name == "DisplayMessage" && e.arguments["Header"] == dev.nitrate.core.partners.PartyNews.HEADER -> {
                        val text = e.arguments["Text"].orEmpty()
                        // A new invite into a watch group: the invites are read again (and notified).
                        if (dev.nitrate.core.jellyfin.isInviteNews(text)) { _inviteNews.tryEmit(Unit); return@collect }
                        // Schedule changes, Live Group Sessions and asks to watch together come the same way, told apart by their kind.
                        dev.nitrate.core.partners.AskNews.decode(text)?.let { _askNews.tryEmit(it) }
                            ?: dev.nitrate.core.nights.NightNews.decode(text)?.let { _nightNews.tryEmit(it) }
                            ?: dev.nitrate.core.partners.SessionNews.decode(text)?.let { _sessionNews.tryEmit(it) }
                            ?: dev.nitrate.core.partners.ScheduleNews.decode(text)?.let { _scheduleNews.tryEmit(it) }
                            ?: dev.nitrate.core.partners.PartyNews.decode(text)?.let { _partyNews.tryEmit(it) }
                        return@collect
                    }
                    // Questions between the user's own TV and phones: never shown as messages.
                    is ServerEvent.General if e.name == "DisplayMessage" && RemotePrompt.isOurs(e.arguments["Header"]) -> {
                        prompted(e.arguments["Header"], e.arguments["Text"].orEmpty())
                        return@collect
                    }
                    is ServerEvent.General -> when (e.name) {
                        "SetAudioStreamIndex" -> e.arguments["Index"]?.toIntOrNull()?.let { active?.selectTrack(StreamKind.AUDIO, it) }
                        "SetSubtitleStreamIndex" -> e.arguments["Index"]?.toIntOrNull()?.let { active?.selectTrack(StreamKind.SUBTITLE, it) }
                        else -> Unit
                    }
                    else -> Unit
                }
                _events.emit(if (e is ServerEvent.Play) onPlay(e, sitting.also { sitting = null }?.takeIf { it.itemId == e.itemIds.firstOrNull() }) else e)
            }
        }
    }

    private var connectedBefore = false

    /** What the next Play is a sitting of, as the device sending it said just before. */
    private var sitting: dev.nitrate.core.remote.RemoteSitting? = null

    /** Tells the device whose session is [sessionId] what the title sent to it next is a sitting of. */
    suspend fun tellSitting(sessionId: String, sitting: dev.nitrate.core.remote.RemoteSitting) =
        server.sendMessage(sessionId, dev.nitrate.core.remote.RemoteSitting.HEADER, dev.nitrate.core.remote.RemoteSitting.encode(sitting))

    private val _reconnected = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The live connection is back after a break: news sent meanwhile is lost, so what waits for the user is looked at again. */
    val reconnected: SharedFlow<Unit> = _reconnected

    /** Connects afresh now (another address, or the wait between tries cut short); nothing when it isn't started. */
    fun reconnect() {
        if (job?.isActive != true) return
        job?.cancel()
        job = null
        _connected.value = false
        start()
    }

    /** The app is in view, or the network is back: a connection that's down is tried now, not after its wait (up to a minute). */
    fun hurry() { if (!_connected.value) reconnect() }

    private val _inviteNews = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** The Companion says the user has a new invite into a watch group (nothing more: their invites are read again). */
    val inviteNews: SharedFlow<Unit> = _inviteNews

    private val _partyNews = MutableSharedFlow<dev.nitrate.core.partners.PartyNews>(extraBufferCapacity = 16)

    /** What the Companion tells this app about the user's groups' watch parties (reminders, postponements, requests), as it happens. */
    val partyNews: SharedFlow<dev.nitrate.core.partners.PartyNews> = _partyNews

    private val _sessionNews = MutableSharedFlow<dev.nitrate.core.partners.SessionNews>(extraBufferCapacity = 32)

    /** What the Companion tells this app about Live Group Sessions in the user's groups (started, countdown, pauses, jumps…), as it happens. */
    val sessionNews: SharedFlow<dev.nitrate.core.partners.SessionNews> = _sessionNews

    private val _askNews = MutableSharedFlow<dev.nitrate.core.partners.AskNews>(extraBufferCapacity = 16)

    /** What the Companion tells this app about asks to watch together in the user's groups, as it happens. */
    val askNews: SharedFlow<dev.nitrate.core.partners.AskNews> = _askNews

    private val _nightNews = MutableSharedFlow<dev.nitrate.core.nights.NightNews>(extraBufferCapacity = 16)

    /** Movie night news (Companion `nights`): which night and what happened; the app reads the night. */
    val nightNews: SharedFlow<dev.nitrate.core.nights.NightNews> = _nightNews

    private val _scheduleNews = MutableSharedFlow<dev.nitrate.core.partners.ScheduleNews>(extraBufferCapacity = 16)

    /** What the Companion tells this app about the user's groups' schedule changes (asked for, settled), as it happens. */
    val scheduleNews: SharedFlow<dev.nitrate.core.partners.ScheduleNews> = _scheduleNews

    // ---- Questions the TV asks, answered from a phone ----

    private val _prompts = MutableStateFlow<Map<String, Pair<RemotePrompt, Long>>>(emptyMap())
    /** Phone: questions the user's TVs are asking, by the asking device's id, with when they were last heard. */
    val prompts: StateFlow<Map<String, Pair<RemotePrompt, Long>>> = _prompts

    /** Phone: what the device [deviceId] is asking now, if heard lately. */
    fun promptFrom(deviceId: String?, nowMs: Long): RemotePrompt? =
        _prompts.value[deviceId]?.takeIf { nowMs - it.second < RemotePrompt.FORGET_MS }?.first

    private val _answers = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)
    /** TV: answers from a phone, as (question id, choice id). */
    val answers: SharedFlow<Pair<String, String>> = _answers

    private fun prompted(header: String?, text: String) {
        when (header) {
            RemotePrompt.PROMPT -> RemotePrompt.decode(text)?.let { p -> _prompts.value = _prompts.value + (p.deviceId to (p to dev.nitrate.android.nowMs())) }
            RemotePrompt.PROMPT_GONE -> _prompts.value = _prompts.value.filterValues { it.first.id != text }
            RemotePrompt.ANSWER -> RemotePrompt.readAnswer(text)?.let { _answers.tryEmit(it) }
            dev.nitrate.core.remote.RemoteSitting.HEADER -> sitting = dev.nitrate.core.remote.RemoteSitting.decode(text)
            dev.nitrate.core.remote.RemoteSessionStart.HEADER -> dev.nitrate.core.remote.RemoteSessionStart.decode(text)?.let { _sessionStarts.tryEmit(it) }
            dev.nitrate.core.remote.RemoteChatState.STATE -> dev.nitrate.core.remote.RemoteChatState.decode(text)?.let { c -> _chats.value = _chats.value + (c.deviceId to (c to dev.nitrate.android.nowMs())) }
            dev.nitrate.core.remote.RemoteChatState.GONE -> _chats.value = _chats.value - text
            dev.nitrate.core.remote.RemoteChatDo.HEADER -> dev.nitrate.core.remote.RemoteChatDo.decode(text)?.let { _chatDos.tryEmit(it) }
            dev.nitrate.core.remote.RemoteSync.HEADER -> dev.nitrate.core.remote.RemoteSync.decode(text)?.let { m ->
                // To the TV's side, the phone's, or (UNWATCH) whichever end is listening.
                when (dev.nitrate.core.remote.RemoteSync.forTv(m.kind)) {
                    true -> _syncAsks.tryEmit(m)
                    false -> _syncNews.tryEmit(m)
                    null -> { _syncAsks.tryEmit(m); _syncNews.tryEmit(m) }
                }
            }
        }
    }

    // ---- The phone's audio sync check (core AvSync), and the phone watching the TV check (core PhoneWatch) ----

    private val _syncAsks = MutableSharedFlow<dev.nitrate.core.remote.RemoteSync>(extraBufferCapacity = 16)
    /** TV: a phone's audio sync check asks to play a clip, stop, or save what it measured; a phone watches the TV check, sends what it saw, or leaves. */
    val syncAsks: SharedFlow<dev.nitrate.core.remote.RemoteSync> = _syncAsks

    private val _syncNews = MutableSharedFlow<dev.nitrate.core.remote.RemoteSync>(extraBufferCapacity = 16)
    /** Phone: the TV's answers (playing and how its sound goes out, ended, saved; a clip to look at; the check done). */
    val syncNews: SharedFlow<dev.nitrate.core.remote.RemoteSync> = _syncNews

    /** TV: the name of the user's phone [deviceId] (its session's device name), if it's signed in now. */
    suspend fun phoneName(deviceId: String?): String? =
        runCatching { phones() }.getOrDefault(emptyList()).firstOrNull { it.deviceId == deviceId }?.deviceName?.takeIf { it.isNotBlank() }

    /** Sends [message] to the session [sessionId] (phone to TV). */
    suspend fun sendSync(sessionId: String, message: dev.nitrate.core.remote.RemoteSync) =
        server.sendMessage(sessionId, dev.nitrate.core.remote.RemoteSync.HEADER, dev.nitrate.core.remote.RemoteSync.encode(message.copy(deviceId = server.deviceId)))

    /** TV: answers the phone whose device is [phoneDeviceId] (the user's own sessions only). */
    suspend fun answerSync(phoneDeviceId: String?, message: dev.nitrate.core.remote.RemoteSync) {
        val text = dev.nitrate.core.remote.RemoteSync.encode(message.copy(deviceId = server.deviceId))
        runCatching { phones() }.getOrDefault(emptyList()).filter { phoneDeviceId == null || it.deviceId == phoneDeviceId }
            .forEach { runCatching { server.sendMessage(it.id, dev.nitrate.core.remote.RemoteSync.HEADER, text) } }
    }

    /** TV: [answerSync] without waiting (a clip starting, the TV check closing). */
    fun answerSyncSoon(phoneDeviceId: String?, message: dev.nitrate.core.remote.RemoteSync) {
        scope.launch { answerSync(phoneDeviceId, message) }
    }

    /** The user's phones running Nitrate (not this device), which may answer for it. */
    private suspend fun phones() = server.controllableSessions().filter {
        it.client == RemotePrompt.PHONE_CLIENT && it.deviceId != server.deviceId && (it.userId == null || it.userId == server.userId)
    }

    /** TV: tells the user's phones what it's asking (again every [RemotePrompt.REPEAT_MS] while asked from [ask]). */
    suspend fun offer(prompt: RemotePrompt) {
        val text = RemotePrompt.encode(prompt)
        runCatching { phones() }.getOrDefault(emptyList()).forEach { runCatching { server.sendMessage(it.id, RemotePrompt.PROMPT, text) } }
    }

    /** TV: the question was answered or went away. */
    suspend fun withdraw(promptId: String) {
        runCatching { phones() }.getOrDefault(emptyList()).forEach { runCatching { server.sendMessage(it.id, RemotePrompt.PROMPT_GONE, promptId) } }
    }

    /** TV: [withdraw] without waiting (a question leaving the screen). */
    fun withdrawSoon(promptId: String) { scope.launch { withdraw(promptId) } }

    private val _sessionStarts = MutableSharedFlow<dev.nitrate.core.remote.RemoteSessionStart>(extraBufferCapacity = 2)
    /** TV: a phone's remote asks it to start a Live Group Session, hosted here. */
    val sessionStarts: SharedFlow<dev.nitrate.core.remote.RemoteSessionStart> = _sessionStarts

    /** Phone: asks the TV whose session is [sessionId] to start a Live Group Session of [groupId] on [itemId] there. */
    suspend fun askToStartSession(sessionId: String, groupId: String, itemId: String) =
        server.sendMessage(sessionId, dev.nitrate.core.remote.RemoteSessionStart.HEADER, dev.nitrate.core.remote.RemoteSessionStart.encode(dev.nitrate.core.remote.RemoteSessionStart(groupId, itemId)))

    /** Phone: answers [prompt] on the device whose session is [sessionId]. */
    suspend fun answer(sessionId: String, prompt: RemotePrompt, choiceId: String) {
        _prompts.value = _prompts.value - prompt.deviceId
        server.sendMessage(sessionId, RemotePrompt.ANSWER, RemotePrompt.answer(prompt.id, choiceId))
    }

    // ---- The TV's chat, chatted in from a phone (relayed through the TV) ----

    private val _chats = MutableStateFlow<Map<String, Pair<dev.nitrate.core.remote.RemoteChatState, Long>>>(emptyMap())

    /** Phone: the chats of what the user's TVs are playing, by the TV's device id, with when last heard. */
    val chats: StateFlow<Map<String, Pair<dev.nitrate.core.remote.RemoteChatState, Long>>> = _chats

    /** Phone: the chat on the device [deviceId] now, if heard lately. */
    fun chatFrom(deviceId: String?, nowMs: Long): dev.nitrate.core.remote.RemoteChatState? =
        _chats.value[deviceId]?.takeIf { nowMs - it.second < RemotePrompt.FORGET_MS }?.first

    private val _chatDos = MutableSharedFlow<dev.nitrate.core.remote.RemoteChatDo>(extraBufferCapacity = 16)

    /** TV: what a phone's remote asks its chat to do. */
    val chatDos: SharedFlow<dev.nitrate.core.remote.RemoteChatDo> = _chatDos

    /** TV: tells the user's phones what its chat shows. */
    suspend fun tellChat(state: dev.nitrate.core.remote.RemoteChatState) {
        val text = dev.nitrate.core.remote.RemoteChatState.encode(state)
        runCatching { phones() }.getOrDefault(emptyList()).forEach { runCatching { server.sendMessage(it.id, dev.nitrate.core.remote.RemoteChatState.STATE, text) } }
    }

    /** TV: its chat went away (the player closed, or there's no one to chat with), without waiting. */
    fun chatGoneSoon() {
        val id = server.deviceId ?: return
        scope.launch { runCatching { phones() }.getOrDefault(emptyList()).forEach { runCatching { server.sendMessage(it.id, dev.nitrate.core.remote.RemoteChatState.GONE, id) } } }
    }

    /** Phone: asks the chat on the device whose session is [sessionId] to do [what] (it posts, as that TV). */
    suspend fun chatDo(sessionId: String, what: dev.nitrate.core.remote.RemoteChatDo) =
        server.sendMessage(sessionId, dev.nitrate.core.remote.RemoteChatDo.HEADER, dev.nitrate.core.remote.RemoteChatDo.encode(what))

    fun stop() {
        job?.cancel()
        job = null
        _connected.value = false
        connectedBefore = false
    }
}
