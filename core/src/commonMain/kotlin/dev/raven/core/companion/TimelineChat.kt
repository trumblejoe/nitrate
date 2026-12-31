package dev.raven.core.companion

import dev.raven.core.words.Words
import dev.raven.core.words.joined
import dev.raven.core.words.isBlank
import dev.raven.core.words.WordsException
import dev.raven.core.words.words
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * A chat message or reaction pinned to a point in a film or episode (Companion `notes`), readable
 * by its audience: who was in the conversation when it was written (the writer's watch groups on
 * that title then, or a live session's participants). Older "Mark this moment" bookmarks read as
 * notes too.
 */
data class TimelineNote(
    val id: String,
    val userId: String,
    val userName: String,
    val itemId: String,
    val positionMs: Long,
    val kind: ChatKind,
    val text: String,
    /** The viewer's groups it was shared in. */
    val groupIds: List<String> = emptyList(),
    val atMs: Long = 0,
    /** An older moment (kept before notes; may have no words). */
    val moment: Boolean = false,
    /** Came live from this device's Live Group Session's chat. */
    val live: Boolean = false,
    /** From an older thread someone in this live session is replaying for everyone there: for this session only. */
    val brought: Boolean = false,
    /** Who picked that replay (their user id). */
    val broughtBy: String? = null,
    /** The chat history it was written in (Companion `chats`; older notes: the one they're read as). */
    val chatId: String? = null,
    /** Reactions to it (Companion `notereactions`), in the order left. */
    val reactions: List<NoteReaction> = emptyList(),
    /** The message it answers (Companion `notereplies`). */
    val replyTo: String? = null,
)

/** One person's reaction to a message: one emoji. */
data class NoteReaction(val userId: String, val userName: String, val emoji: String, val atMs: Long = 0)

/** One of the viewer's watch groups on a title. */
data class NoteGroup(val id: String, val title: String)

/** A title's notes the viewer may read, and their watch groups on it (none: nobody to write to). */
data class TitleNotes(val groups: List<NoteGroup>, val notes: List<TimelineNote>)

object Notes {
    /** What a note says: an older moment without words is "Marked this moment". */
    fun text(n: TimelineNote): Words = if (n.text.isBlank() && n.moment) words("chat_marked_moment") else Words.plain(n.text)

    /** "1:02:03 · what a twist · Sam" (the name only for someone else's). */
    fun line(n: TimelineNote, me: String?): Words =
        listOfNotNull(Words.plain(Moments.clock(n.positionMs)), text(n).takeUnless { it.isBlank }, n.userName.takeIf { n.userId != me }?.let(Words::plain)).joined()

    /** The notes at or before [upToMs], in the title's order: never anything further on (spoilers). */
    fun reached(notes: List<TimelineNote>, upToMs: Long): List<TimelineNote> =
        notes.filter { it.positionMs <= upToMs }.sortedWith(compareBy({ it.positionMs }, { it.atMs }))

    /**
     * How far a details page may list a title's notes: all of them once it's watched, else up to
     * where the viewer has got (its resume point; nothing when not started).
     */
    fun listableUpTo(item: MediaItem): Long = if (item.user.played) Long.MAX_VALUE else item.user.positionMs

    /**
     * A live chat message read as a note at the sender's position (where they were, else
     * [fallbackMs]); one kept as a note (`livenotes`) carries that note's id, so loading the notes
     * again finds the same one.
     */
    fun fromLive(m: ChatMessage, itemId: String, fallbackMs: Long): TimelineNote =
        TimelineNote(m.noteId ?: "live-${m.seq}", m.userId, m.userName, m.itemId ?: itemId, m.positionMs ?: fallbackMs, m.kind, m.text, atMs = m.sentAtMs, live = true)

    /**
     * The same message seen twice: live from the group, then loaded with the notes (the same note,
     * or from older servers the same sender and words within [SAME_MS] of the title).
     */
    fun same(a: TimelineNote, b: TimelineNote): Boolean =
        a.id == b.id || a.userId == b.userId && a.text == b.text && a.kind == b.kind && abs(a.positionMs - b.positionMs) <= SAME_MS

    const val SAME_MS = 5_000L
}

/**
 * Which pinned notes pop up as one playback goes (no I/O; [TimelineChat] drives it). A note pops up
 * once, when continuous playback passes its point, never ahead of where the viewer is; a jump
 * (seek) skips the notes it jumps over, and the viewer's own never pop up. With group chat off,
 * nothing pops up; turning it on shows what follows, and [missed] lists what was passed before.
 */
class NoteClock(private val selfId: () -> String?) {
    private var notes: List<TimelineNote> = emptyList()
    private val shown = mutableSetOf<String>()
    private var lastMs: Long? = null

    /** The furthest point reached in this playback (its start, at first). */
    var reachedMs: Long = 0
        private set

    var on: Boolean = true
        private set

    /** Where group chat was turned on in this playback (earlier notes wait for "Show what I missed"); null: on from the start. */
    var onSinceMs: Long? = null
        private set

    /** Playback starts (or restarts) at [atMs]. */
    fun start(atMs: Long, on: Boolean) {
        lastMs = atMs
        reachedMs = atMs
        this.on = on
        onSinceMs = null
    }

    /** The title's notes as loaded (again): live ones already shown keep their place; pinned copies of them don't pop up again. */
    fun setNotes(loaded: List<TimelineNote>) {
        val live = notes.filter { it.live && loaded.none { l -> Notes.same(l, it) } }
        loaded.forEach { l -> if (notes.any { it.id in shown && Notes.same(it, l) }) shown += l.id }
        notes = (loaded + live).sortedWith(compareBy({ it.positionMs }, { it.atMs }))
    }

    /**
     * One of the viewer's own, just sent: kept (for the history), never popped. Playback has got to where
     * it was written, though the clock may not have been told yet (paused, it isn't): it lists at once.
     */
    fun own(note: TimelineNote) {
        reachedMs = maxOf(reachedMs, note.positionMs)
        if (notes.any { Notes.same(it, note) && !it.live }) return
        notes = (notes.filterNot { it.live && Notes.same(it, note) } + note).sortedWith(compareBy({ it.positionMs }, { it.atMs }))
        shown += note.id
    }

    /** A message from the live session (a Live Group Session): shown at once when on, unless already shown pinned. */
    fun live(note: TimelineNote): TimelineNote? {
        if (notes.any { Notes.same(it, note) && it.id in shown }) return null
        // The live copy of a note already loaded (not reached yet) takes its place: one entry each.
        notes = (notes.filterNot { it.id == note.id } + note).sortedWith(compareBy({ it.positionMs }, { it.atMs }))
        if (!on || note.userId == selfId()) return null
        shown += note.id
        return note
    }

    /** Playback is at [positionMs]: the notes passed since the last time, to pop up (in order). */
    fun at(positionMs: Long): List<TimelineNote> {
        val from = lastMs ?: positionMs
        lastMs = positionMs
        reachedMs = maxOf(reachedMs, positionMs)
        // Backwards, or a jump forward: nothing pops up for what was jumped over.
        if (positionMs < from || positionMs - from > MAX_STEP_MS || !on) return emptyList()
        val me = selfId()
        return notes.filter { it.positionMs > from && it.positionMs <= positionMs && it.userId != me && it.id !in shown && !it.live }
            .onEach { shown += it.id }
    }

    /** On or off as the playback's starting choice (once the title's groups are known), not a switch mid-play. */
    fun initially(on: Boolean) {
        this.on = on
        onSinceMs = null
    }

    /** Group chat on or off at [positionMs]; turned on mid-play, what came before waits in [missed]. */
    fun turn(on: Boolean, positionMs: Long) {
        if (on && !this.on) onSinceMs = positionMs
        this.on = on
        lastMs = positionMs
        reachedMs = maxOf(reachedMs, positionMs)
    }

    /** The history so far: every note up to where the viewer has got (live ones too), from [onSinceMs] on unless [all]. */
    fun history(all: Boolean = false): List<TimelineNote> {
        val since = onSinceMs.takeUnless { all }
        return notes.filter { (it.live || it.positionMs <= reachedMs) && (since == null || it.positionMs >= since || it.live || it.userId == selfId()) }
    }

    /** A loaded note by id (null: not on this part, or not loaded). */
    fun find(id: String): TimelineNote? = notes.firstOrNull { it.id == id }

    /** Whether the viewer may read [note] yet: their own, a live one, or one at or before where they've got. */
    fun reached(note: TimelineNote): Boolean = note.live || note.userId == selfId() || note.positionMs <= reachedMs

    /** [note]'s reactions changed (the viewer reacted). */
    fun reactions(note: TimelineNote) {
        notes = notes.map { if (it.id == note.id) it.copy(reactions = note.reactions) else it }
    }

    /** Others' notes passed before group chat was turned on in this playback ("Show what I missed"). */
    fun missed(): List<TimelineNote> {
        val since = onSinceMs ?: return emptyList()
        val me = selfId()
        return notes.filter { !it.live && it.positionMs < since && it.userId != me }
    }

    companion object {
        /** Steps longer than this between two readings are jumps, not playing. */
        const val MAX_STEP_MS = 10_000L
    }
}

/**
 * Group chat for one playback. With threads (Companion `threads`) the playback is in the watch
 * group's conversation on the title: one request gives the viewer's groups on the part, each
 * group's threads and the current threads' messages, which pop up as playback reaches them (only
 * the groups the playback counts for, [focus]); what's written goes into the group's current thread
 * (the server picks it). [play] replays an older thread too (its messages pop up the same way); in a
 * Live Group Session a replay picked by anyone there plays for everyone. Without `threads` it is as before: the title's pinned notes
 * (loaded once as it starts, again only every [REFRESH_MS] or when the chat is opened after
 * [REOPEN_MS]) pop up as they're reached. Live messages from this device's Live Group Session show at once.
 */
class TimelineChat(
    private val server: MediaServer,
    private val scope: CoroutineScope,
    private val selfId: () -> String?,
    /** The live chat of the Live Group Session this device is in, if any (its messages pop up at once). */
    private val live: GroupChat? = null,
    /** Whether the server writes live messages as notes (`livenotes`); older ones get them twice, live and pinned. */
    private val liveNotes: () -> Boolean = { true },
    /** The title turned out to be shared with a watch group (once per playback): the app reloads its groups. */
    private val onShared: () -> Unit = {},
    /** Whether the server keeps each group's conversation per title (`threads`). */
    private val threadsOn: () -> Boolean = { false },
    /** Whether the server keeps Individual threads (`solothreads`): watching Individual, the chat writes into the viewer's own. */
    private val soloOn: () -> Boolean = { false },
    private val nowMs: () -> Long,
) {
    private val clock = NoteClock(selfId)
    private var itemId: String? = null
    private var loadedAt = Long.MIN_VALUE / 2
    private var loadJob: Job? = null
    private var liveJob: Job? = null
    private var broughtJob: Job? = null
    private var pageNotes: List<TimelineNote> = emptyList()
    private var sharedTold = false
    private var chatsMode = false
    private var allThreads: List<ThreadGroup> = emptyList()
    private var along: List<TimelineNote> = emptyList()
    private var here: List<TimelineNote> = emptyList()

    /** The live session this device is in, if any. */
    private val sessionId: String? get() = live?.groupId?.value

    /** This device is in a Live Group Session: reactions show with who left them ([sessionReactions]). */
    val inSession: Boolean get() = sessionId != null

    private val _picks = MutableStateFlow(QuickPicks.PLAIN)
    /** The title's quick replies: the usual ones until its conversations are loaded, which bring its own. */
    val picks: StateFlow<QuickPicks> = _picks
    private var quick: TitleReplies? = null

    private val _groups = MutableStateFlow<List<NoteGroup>>(emptyList())
    /** The viewer's watch groups on this title (empty: notes can't be written here). */
    val groups: StateFlow<List<NoteGroup>> = _groups

    private val _on = MutableStateFlow(true)
    val on: StateFlow<Boolean> = _on

    private val _history = MutableStateFlow<List<TimelineNote>>(emptyList())
    /** Notes up to where the viewer has got (see [NoteClock.history]). */
    val history: StateFlow<List<TimelineNote>> = _history

    private val _missed = MutableStateFlow<List<TimelineNote>>(emptyList())
    /** Others' notes passed before group chat was turned on in this playback. */
    val missed: StateFlow<List<TimelineNote>> = _missed

    private val _showAll = MutableStateFlow(false)
    /** "Show what I missed" pressed: the history holds what came before too. */
    val showAll: StateFlow<Boolean> = _showAll


    private val _threads = MutableStateFlow<List<ThreadGroup>>(emptyList())
    /** The threads of the groups this playback counts for (each group's current one first), for the replay choice and the hearts. */
    val threads: StateFlow<List<ThreadGroup>> = _threads

    private val _hasThreads = MutableStateFlow(false)
    /** The server keeps each group's conversation per title (`threads`). */
    val hasThreads: StateFlow<Boolean> = _hasThreads

    private val _solo = MutableStateFlow<List<ChatThread>>(emptyList())
    /** The viewer's own Individual threads on the title (the current one first) and those shared with them. */
    val solo: StateFlow<List<ChatThread>> = _solo

    private val _soloAvailable = MutableStateFlow(false)
    /** Individual chat is kept on this title (`solothreads`): the Chat button is there even without a group, writing into the viewer's own thread. */
    val soloAvailable: StateFlow<Boolean> = _soloAvailable

    private val _replaying = MutableStateFlow<String?>(null)
    /** The older thread replayed too (null: none). In a Live Group Session, the one picked for everyone. */
    val replaying: StateFlow<String?> = _replaying

    private val _popups = MutableSharedFlow<TimelineNote>(extraBufferCapacity = 32)
    /** Notes to pop up over the video, as they're reached (or arrive live). */
    val popups: SharedFlow<TimelineNote> = _popups

    private val _sessionReactions = MutableSharedFlow<TimelineNote>(extraBufferCapacity = 32)
    /**
     * Reactions left in this device's Live Group Session just now, the viewer's own included: shown with
     * who left them (`SessionReactions`), so they aren't among the [popups]. None while chat is off.
     */
    val sessionReactions: SharedFlow<TimelineNote> = _sessionReactions

    private val _unread = MutableStateFlow(0)
    /** Notes popped up since the chat was last looked at ([read]), for the Chat button's count. */
    val unread: StateFlow<Int> = _unread

    /** The chat is being looked at: nothing unread. */
    fun read() { _unread.value = 0 }

    private fun pop(n: TimelineNote) {
        if (n.live && n.kind == ChatKind.REACTION && sessionId != null) {
            _sessionReactions.tryEmit(n)
            return
        }
        _unread.value += 1
        _popups.tryEmit(n)
    }

    /** Whether there's a chat here: a watch group on the title, a live group, or Individual chat. */
    val available: Boolean get() = _groups.value.isNotEmpty() || live?.groupId?.value != null || _soloAvailable.value

    /** This playback is Individual ([focus] empty) outside a live session: the chat is the viewer's own thread. */
    val individual: Boolean get() = focus?.isEmpty() == true && sessionId == null

    private var onFor: (List<String>) -> Boolean = { true }
    private var turned = false

    /** The older thread picked on the details page, replayed once the part's threads are known. */
    private var replay: String? = null

    /** What the on/off choice is remembered under: the title's watch groups (those in [focus]), else the live group. */
    val keys: List<String> get() = _groups.value.map { it.id }.filter { f -> focus?.let { f in it } ?: true }.ifEmpty { listOfNotNull(live?.groupId?.value) }

    private var focus: List<String>? = null

    /**
     * The watch groups this playback counts for (the player's chip, "Counts for"; empty: just the
     * viewer; null: all their groups on the title, as in a watch party). Only those groups' notes pop
     * up and list (the viewer's own, and a party's or brought ones, always do), and new notes go to
     * them only (servers with `notegroups`); with none, nothing is written outside a party.
     */
    fun focus(groupIds: List<String>?) {
        // A chat is the whole group's, whichever of its titles this counts in.
        @Suppress("NAME_SHADOWING") val groupIds = groupIds?.map(dev.raven.core.partners.GroupIds::whole)?.distinct()
        if (focus == groupIds) return
        focus = groupIds
        offer()
        showNotes()
    }

    private fun offer() {
        _threads.value = allThreads.filter { g -> focus?.let { g.groupId in it } ?: true }
    }

    private fun inFocus(n: TimelineNote): Boolean {
        // Individual: only the viewer's own Individual thread; a group's viewing never shows it.
        if (writesSolo) return n.chatId != null && n.chatId in soloIds()
        val f = focus ?: return n.chatId == null || n.chatId !in soloIds()
        if (n.chatId != null && n.chatId in soloIds()) return false
        return n.groupIds.isEmpty() || n.userId == selfId() || n.groupIds.any { it in f }
    }

    /**
     * The conversation here is the viewer's own Individual thread: watching Individual, or a title no
     * watch group of theirs is on ([focus] is null there too). What's written and what's shown both go by
     * this, so a message sent is always in the list.
     */
    private val writesSolo: Boolean
        get() = sessionId == null && _soloAvailable.value && (focus?.isEmpty() == true || _groups.value.isEmpty())

    private fun soloIds(): Set<String> = _solo.value.mapTo(HashSet()) { it.id }

    /**
     * A playback of [itemId] starts at [startMs]: one request for its notes. Group chat starts as
     * [onFor] says for the groups (asked again once they're known, unless switched meanwhile), or
     * as [pick] says (chosen on the details page for this playback: Off, on, or an older thread to
     * replay too, once the part's threads are known).
     */
    fun start(itemId: String, startMs: Long, pick: ChatPick? = null, onFor: (List<String>) -> Boolean) {
        if (this.itemId != itemId) {
            quick = null
            _picks.value = QuickPicks.PLAIN
        }
        this.itemId = itemId
        this.onFor = onFor
        turned = pick != null
        replay = (pick as? ChatPick.Replay)?.threadId
        val on = if (pick != null) pick != ChatPick.Off else onFor(keys)
        clock.start(startMs, on)
        _on.value = on
        _showAll.value = false
        _unread.value = 0
        pageNotes = emptyList()
        sharedTold = false
        chatsMode = threadsOn()
        _hasThreads.value = false
        along = emptyList()
        here = emptyList()
        _replaying.value = null
        _solo.value = emptyList()
        _soloAvailable.value = false
        allThreads = emptyList()
        _threads.value = emptyList()
        clock.setNotes(emptyList())
        _groups.value = emptyList()
        publish()
        load()
        liveJob?.cancel()
        broughtJob?.cancel()
        liveJob = live?.let { chat ->
            scope.launch {
                chat.incoming.collect { m ->
                    val id = this@TimelineChat.itemId ?: return@collect
                    clock.live(Notes.fromLive(m, id, clock.reachedMs))?.let(::pop)
                    publish()
                }
            }
        }
        // Someone in the session picked a thread to replay (or stopped): ask again.
        broughtJob = live?.let { chat ->
            scope.launch {
                var seen: Long? = null
                chat.brought.collect { n ->
                    if (seen != null && n != seen && chatsMode) loadSessionChat()
                    seen = n
                }
            }
        }
    }

    private fun showNotes() {
        if (chatsMode) {
            // The group's conversation (the groups this counts for) and the thread replayed too.
            clock.setNotes(Threads.showing(along, here.filter(::inFocus)))
            publish()
            return
        }
        clock.setNotes(pageNotes.filter(::inFocus))
        publish()
    }

    /** This device's Live Group Session's conversation on the title: the thread replayed for everyone, if any. */
    private fun loadSessionChat() {
        val id = itemId ?: return
        val session = sessionId ?: return
        scope.launch {
            val shared = try {
                server.sessionChat(session, id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            if (itemId != id) return@launch
            applySession(shared)
        }
    }

    private fun applySession(shared: SessionChat) {
        _replaying.value = shared.along
        along = shared.notes
        showNotes()
    }

    /**
     * Replays an older thread too ([threadId]; null: just the group's conversation): its messages pop
     * up as continuous playback passes them and list up to the furthest point reached; what's
     * written still goes into the current thread. In a Live Group Session it replays for everyone
     * there. Fails without threads, or outside the session.
     */
    suspend fun play(threadId: String?): Result<Unit> {
        val id = itemId ?: return Result.failure(WordsException(words("chat_nothing_playing")))
        if (!chatsMode) return Result.failure(WordsException(words("chat_no_conversations")))
        val session = sessionId
        if (session != null) {
            return runCatching { server.playAlong(session, id, threadId) }.onSuccess { loadSessionChat() }
        }
        _replaying.value = threadId
        if (threadId == null) {
            along = emptyList()
            showNotes()
            return Result.success(Unit)
        }
        return runCatching { server.threadNotes(id, threadId) }.onSuccess { notes ->
            if (itemId == id && _replaying.value == threadId) {
                along = notes
                showNotes()
            }
        }.map { }
    }

    /** The viewer starts a new Individual thread on this title (a rewatch alone); the part's threads are read again. */
    suspend fun startSoloThread(): Result<Unit> {
        val id = itemId ?: return Result.failure(WordsException(words("chat_nothing_playing")))
        return runCatching { server.startSoloThread(id) }.onSuccess { load() }
    }

    /** Someone in the group starts a new thread for [groupId] on this title (a rewatch); the part's threads are read again. */
    suspend fun startThread(groupId: String): Result<Unit> {
        val id = itemId ?: return Result.failure(WordsException(words("chat_nothing_playing")))
        return runCatching { server.startThread(id, groupId) }.onSuccess { load() }
    }

    private fun load() {
        val id = itemId ?: return
        loadedAt = nowMs()
        loadJob?.cancel()
        if (chatsMode) {
            loadJob = scope.launch { loadThreads(id) }
            return
        }
        loadJob = scope.launch {
            val page = try {
                server.titleNotes(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            if (itemId != id) return@launch
            _groups.value = page.groups
            if (page.groups.isNotEmpty() && !sharedTold) {
                sharedTold = true
                onShared()
            }
            if (!turned) {
                val on = onFor(keys)
                clock.initially(on)
                _on.value = on
            }
            pageNotes = page.notes
            showNotes()
        }
    }

    /** The part's threads and the current threads' messages (one request) and, in a session, what's replayed for everyone. */
    private suspend fun loadThreads(id: String) {
        val page = try {
            server.titleThreads(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val session = sessionId
        val shared = if (session == null) null else try {
            server.sessionChat(session, id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (itemId != id) return
        if (page == null) {
            // A server without threads (or couldn't answer): as before.
            if (!_hasThreads.value && !threadsOn()) {
                chatsMode = false
                load()
            }
            return
        }
        if (page.quick != null && page.quick != quick) {
            quick = page.quick
            _picks.value = QuickReplies.picks(page.quick)
        }
        _hasThreads.value = true
        _groups.value = page.groups
        allThreads = page.threads
        _solo.value = page.solo
        _soloAvailable.value = page.soloOn && soloOn()
        // What was written here meanwhile stays until the page has it too.
        here = page.notes + here.filter { mine -> page.notes.none { it.id == mine.id } && !mine.live }
        if (page.groups.isNotEmpty() && !sharedTold) {
            sharedTold = true
            onShared()
        }
        if (!turned) {
            val on = onFor(keys)
            clock.initially(on)
            _on.value = on
        }
        offer()
        if (shared != null) applySession(shared) else showNotes()
        // The details page's pick (outside a session, where what's replayed is the session's).
        val picked = replay
        replay = null
        if (picked != null && shared == null && session == null) scope.launch { play(picked) }
    }

    /** Playback is at [positionMs] (call about once a second): pops up what's been reached; reloads rarely. */
    fun at(positionMs: Long) {
        clock.at(positionMs).forEach(::pop)
        publish()
        if (nowMs() - loadedAt >= REFRESH_MS) load()
    }

    /**
     * Makes one of the groups' threads a favourite of the viewer's, or not (the server never deletes a
     * favourite by its time rules): changed only once the server says so.
     */
    suspend fun favourite(threadId: String, favourite: Boolean): Result<Unit> {
        val id = itemId ?: return Result.failure(WordsException(words("chat_nothing_playing")))
        return runCatching { server.favouriteThread(id, threadId, favourite) }.onSuccess {
            if (itemId != id) return@onSuccess
            allThreads = allThreads.map { g -> g.copy(threads = g.threads.map { if (it.id == threadId) it.copy(favourite = favourite) else it }) }
            offer()
        }
    }

    /** The chat was opened: notes written since they were loaded, if it's been a while. */
    fun opened() {
        if (nowMs() - loadedAt >= REOPEN_MS) load()
    }

    /** Group chat on or off (the app remembers it per watch group). */
    fun turn(on: Boolean, positionMs: Long) {
        turned = true
        clock.turn(on, positionMs)
        _on.value = on
        _showAll.value = false
        publish()
    }

    /**
     * A message as the chat shows it: the message it answers quoted only once the viewer has reached
     * it (else who wrote it, further on; one on another part isn't quoted), its reactions counted.
     */
    fun line(note: TimelineNote): ConversationLine.Message {
        val me = selfId()
        val reply = note.replyTo?.let { id ->
            clock.find(id)?.let { target -> if (clock.reached(target)) Reply.Quoted(target) else Reply.FurtherOn(target.userName) }
        }
        return ConversationLine.Message(note, mine = note.userId == me, between = false, new = false, reply = reply, reactions = Conversations.reactions(note, me))
    }

    /** Whether what's written here can answer a message or take reactions: not the viewer's own Individual thread. */
    val answerable: Boolean
        get() = !(chatsMode && writesSolo)

    /** Leaves or takes back the viewer's reaction to [note] (Companion `notereactions`). */
    suspend fun react(note: TimelineNote, emoji: String, on: Boolean): Result<TimelineNote> =
        runCatching { server.react(note, emoji, on) }.onSuccess { changed ->
            fun List<TimelineNote>.swap() = map { if (it.id == changed.id) it.copy(reactions = changed.reactions) else it }
            pageNotes = pageNotes.swap()
            along = along.swap()
            here = here.swap()
            clock.reactions(changed)
            publish()
        }

    /** "Show what I missed": the history includes what came before turning it on. */
    fun showMissed() {
        _showAll.value = true
        publish()
    }

    private fun publish() {
        _history.value = clock.history(_showAll.value)
        _missed.value = if (_showAll.value) emptyList() else clock.missed()
    }

    /**
     * Sends a message at [positionMs], written once as a note: in this device's live session with
     * the session (its participants get it at once), else for the viewer's watch groups on the
     * title. Older servers without `livenotes` get it twice, as before: to the live group and pinned.
     */
    suspend fun send(text: String, kind: ChatKind, positionMs: Long, replyTo: TimelineNote? = null): Result<TimelineNote> {
        val inSession = sessionId != null
        return write(text, kind, positionMs, replyTo).onSuccess { if (inSession && kind == ChatKind.REACTION) _sessionReactions.tryEmit(it) }
    }

    private suspend fun write(text: String, kind: ChatKind, positionMs: Long, replyTo: TimelineNote?): Result<TimelineNote> {
        val id = itemId ?: return Result.failure(WordsException(words("chat_nothing_playing")))
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.failure(ChatRejected(words("chat_empty"), tooFast = false))
        val session = sessionId
        if (chatsMode) return sendToChat(id, trimmed, kind, positionMs, session, replyTo)
        if (session != null && liveNotes()) {
            return runCatching { if (replyTo == null) server.pinNote(id, positionMs, kind, trimmed, sessionId = session) else server.pinNote(id, positionMs, kind, trimmed, session, null, replyTo) }.onSuccess {
                clock.own(it)
                publish()
            }
        }
        val to = focus
        if (session == null && to != null && _groups.value.none { it.id in to }) {
            return Result.failure(ChatRejected(words("chat_individual_unsent"), tooFast = false))
        }
        val liveSent = live?.takeIf { session != null }?.send(trimmed, kind, positionMs)
        val pinned = when {
            _groups.value.isEmpty() -> null
            to != null -> runCatching { if (replyTo == null) server.pinNote(id, positionMs, kind, trimmed, null, to) else server.pinNote(id, positionMs, kind, trimmed, null, to, replyTo) }
            else -> runCatching { if (replyTo == null) server.pinNote(id, positionMs, kind, trimmed) else server.pinNote(id, positionMs, kind, trimmed, null, null, replyTo) }
        }
        val note = pinned?.getOrNull()
            ?: liveSent?.getOrNull()?.let { Notes.fromLive(it, id, positionMs) }
            ?: return Result.failure(pinned?.exceptionOrNull() ?: liveSent?.exceptionOrNull() ?: WordsException(words("chat_no_group")))
        clock.own(note)
        publish()
        return Result.success(note)
    }

    /** Written into the group's current thread (the server picks it): for the groups this counts for, or in the live session; Individual, into the viewer's own thread. */
    private suspend fun sendToChat(id: String, text: String, kind: ChatKind, positionMs: Long, session: String?, replyTo: TimelineNote?): Result<TimelineNote> {
        val to = focus
        if (writesSolo) {
            return runCatching { server.pinSoloNote(id, positionMs, kind, text) }.onSuccess { note ->
                // The first message makes the thread when there was none: its id is the note's.
                val chat = note.chatId
                if (chat != null && _solo.value.none { it.id == chat }) {
                    _solo.value = listOf(ChatThread(chat, nowMs(), current = true, owner = selfId())) + _solo.value.map { if (it.sharedBy == null) it.copy(current = false) else it }
                }
                here = here + note
                clock.own(note)
                showNotes()
            }
        }
        if (session == null && (_groups.value.isEmpty() || to != null && _groups.value.none { it.id in to })) {
            return Result.failure(
                ChatRejected(
                    if (_groups.value.isEmpty()) words("chat_no_group") else words("chat_individual_unsent"),
                    tooFast = false,
                ),
            )
        }
        return runCatching {
            if (replyTo == null) server.pinNote(id, positionMs, kind, text, session, to.takeIf { session == null }) else server.pinNote(id, positionMs, kind, text, session, to.takeIf { session == null }, replyTo)
        }.onSuccess { note ->
            here = here + note
            clock.own(note)
            showNotes()
        }
    }

    /** Stops listening to the live group (the player closed). */
    fun close() {
        liveJob?.cancel()
        broughtJob?.cancel()
        loadJob?.cancel()
        itemId = null
    }

    companion object {
        /** How often notes are loaded again while playing (others may have written meanwhile). */
        const val REFRESH_MS = 10 * 60_000L

        /** Opening the chat loads them again only when they're older than this. */
        const val REOPEN_MS = 60_000L
    }
}
