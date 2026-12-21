package dev.nitrate.android.writing

import dev.nitrate.core.writing.ReadingPresence
import dev.nitrate.core.writing.TableRead
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A voice the device can speak in. */
data class Voice(val id: String, val name: String, val language: String)

/** The device's text-to-speech, for table reads (each app's platform gives one, or none). */
interface Speech {
    /** The voices installed, the device's own language first. */
    suspend fun voices(): List<Voice>

    /** Says [text] in [voice] (null: the default) at [rate] (1 is normal) and returns when it's done; false when it couldn't. Cancelling stops it. */
    suspend fun say(text: String, voice: String?, rate: Float): Boolean

    /** Stops speaking at once. */
    fun stop()
}

/**
 * Someone else in a shared script, as reading together sees them: their [name] and what they
 * share ([ReadingPresence]).
 */
data class Reader(val userId: String, val name: String, val reading: ReadingPresence)

/** How reading together reaches the others: the shared script's live session. */
interface ReadingLink {
    val selfId: String
    /** The others reading (or offering to): changes as they do. */
    val readers: StateFlow<List<Reader>>
    /** Shares what this user does (null when not reading together). */
    fun share(reading: ReadingPresence?)
}

/**
 * A table read, on its own or together: the script's lines (core `TableRead`) spoken by the
 * device's voices, one per character and one for the narrator.
 *
 * Together (a shared script, [link]): one writer leads; the others follow the leader's place.
 * Anyone can take parts (characters) to read themselves; the voices read the rest. The leader's
 * device moves the reading on: after a voice's line, or when the person reading a line says
 * they've done it. Followers hear the voices too, on their own device, unless they turn them off.
 */
class TableReader(private val speech: Speech?, private val scope: CoroutineScope, private val link: ReadingLink? = null) {
    enum class Mode { ALONE, LEADING, FOLLOWING }

    data class State(
        val lines: List<TableRead.Line> = emptyList(),
        val line: Int = 0,
        val playing: Boolean = false,
        val rate: Float = 1f,
        /** The narrator reads headings, action and transitions. */
        val narrator: Boolean = true,
        val voices: List<Voice> = emptyList(),
        /** Each character's voice (ids of [voices]). */
        val cast: Map<String, String> = emptyMap(),
        val narratorVoice: String? = null,
        val mode: Mode = Mode.ALONE,
        val leaderId: String? = null,
        val leaderName: String? = null,
        /** Parts this user reads. */
        val mine: Set<String> = emptySet(),
        /** Parts others read: character to their name. */
        val othersParts: Map<String, String> = emptyMap(),
        /** Following: the voices speak here too. */
        val hearVoices: Boolean = true,
        /** The line now is this user's to read. */
        val yourLine: Boolean = false,
        /** The line now is someone else's to read: their name. */
        val waitingFor: String? = null,
        /** Others reading together, as offers to join (when not already in one). */
        val offers: List<Reader> = emptyList(),
        val noSpeech: Boolean = false,
    ) {
        val current: TableRead.Line? get() = lines.getOrNull(line)
        val castOrder: List<String> get() = TableRead.cast(lines)
    }

    private val _state = MutableStateFlow(State(noSpeech = speech == null))
    val state: StateFlow<State> = _state
    private val s get() = _state.value
    private var job: Job? = null
    private var listenJob: Job? = null
    /** The last line this user said they'd read (together). */
    private var myDone = MutableStateFlow(-1)
    private val readersNow get() = link?.readers?.value.orEmpty()

    private var prepared = false

    init {
        if (link != null) listenJob = scope.launch { link.readers.collect { onReaders(it) } }
    }

    /** Gets the voices ready (the device's speech starts only when a table read is first opened). */
    fun prepare() {
        if (prepared || speech == null) return
        prepared = true
        scope.launch {
            val voices = runCatching { speech.voices() }.getOrDefault(emptyList())
            _state.value = s.copy(voices = voices, narratorVoice = s.narratorVoice ?: voices.firstOrNull()?.id)
            recast()
        }
    }

    /** The script changed (or opened): its lines again, the place kept. */
    fun setScript(text: String) {
        val lines = TableRead.lines(text)
        _state.value = s.copy(lines = lines, line = s.line.coerceIn(0, (lines.size - 1).coerceAtLeast(0)))
        recast()
    }

    private fun recast() {
        val st = s
        val ids = st.voices.map { it.id }
        _state.value = st.copy(cast = TableRead.assignVoices(st.castOrder, ids, st.cast.filterValues { it in ids }, st.narratorVoice))
    }

    // ---- Controls ----

    fun play() {
        if (s.mode == Mode.FOLLOWING || s.lines.isEmpty()) return
        if (s.line >= s.lines.size) _state.value = s.copy(line = 0)
        _state.value = s.copy(playing = true)
        restart()
    }

    fun pause() {
        if (s.mode == Mode.FOLLOWING) return
        _state.value = s.copy(playing = false)
        stopSpeaking()
        publish()
    }

    fun next() = goTo(s.line + 1)
    fun previous() = goTo(s.line - 1)

    /** Goes to line [index] (reading on from there when playing). */
    fun goTo(index: Int) {
        if (s.mode == Mode.FOLLOWING) return
        _state.value = s.copy(line = index.coerceIn(0, (s.lines.size - 1).coerceAtLeast(0)))
        if (s.playing) restart() else { stopSpeaking(); publish(); refreshTurn() }
    }

    fun setRate(rate: Float) { _state.value = s.copy(rate = rate.coerceIn(0.5f, 2f)) }
    fun setNarrator(on: Boolean) { _state.value = s.copy(narrator = on) }
    fun setHearVoices(on: Boolean) { _state.value = s.copy(hearVoices = on); if (!on) speech?.stop() }

    /** Gives [character] (null: the narrator) [voiceId]. */
    fun setVoice(character: String?, voiceId: String) {
        _state.value = if (character == null) s.copy(narratorVoice = voiceId) else s.copy(cast = s.cast + (character to voiceId))
    }

    /** This user reads [character] themselves (or no longer). */
    fun takePart(character: String, mine: Boolean) {
        _state.value = s.copy(mine = if (mine) s.mine + character else s.mine - character)
        publish()
        refreshTurn()
    }

    /** This user has read their line: the reading goes on. */
    fun doneMyLine() {
        val line = s.line
        myDone.value = line
        if (s.mode == Mode.FOLLOWING) publish()
    }

    // ---- Together ----

    /** Leads a reading of the shared script: the others can follow. */
    fun lead() {
        if (link == null) return
        prepare()
        _state.value = s.copy(mode = Mode.LEADING, leaderId = link.selfId, leaderName = null)
        publish()
        refreshTurn()
    }

    /** Follows [reader]'s reading. */
    fun follow(reader: Reader) {
        if (link == null) return
        prepare()
        job?.cancel()
        _state.value = s.copy(mode = Mode.FOLLOWING, leaderId = reader.userId, leaderName = reader.name, playing = reader.reading.playing, line = reader.reading.line)
        publish()
        onReaders(readersNow)
    }

    /** Stops reading together (the reading here goes on alone, paused). */
    fun leave() {
        job?.cancel()
        stopSpeaking()
        _state.value = s.copy(mode = Mode.ALONE, leaderId = null, leaderName = null, playing = false, othersParts = emptyMap(), yourLine = false, waitingFor = null)
        link?.share(null)
        onReaders(readersNow)
    }

    fun close() {
        job?.cancel()
        listenJob?.cancel()
        stopSpeaking()
        link?.share(null)
    }

    private fun publish() {
        val l = link ?: return
        when (s.mode) {
            Mode.ALONE -> l.share(null)
            Mode.LEADING -> l.share(ReadingPresence(leads = true, line = s.line, playing = s.playing, parts = s.mine.toList()))
            Mode.FOLLOWING -> l.share(ReadingPresence(follow = s.leaderId, parts = s.mine.toList(), done = myDone.value))
        }
    }

    /** Who reads [character] together: this user, another (their id), or nobody (a voice). */
    private fun ownerOf(character: String?): String? {
        if (character == null) return null
        if (character in s.mine) return link?.selfId ?: SELF
        if (s.mode == Mode.ALONE) return null
        val leader = s.leaderId
        val group = readersNow.filter { it.userId == leader || it.reading.follow == leader }.sortedBy { it.userId }
        return group.firstOrNull { character in it.reading.parts }?.userId
    }

    private fun onReaders(readers: List<Reader>) {
        val st = s
        val leader = st.leaderId
        val offers = if (st.mode == Mode.ALONE) readers.filter { it.reading.leads } else emptyList()
        val group = readers.filter { it.userId == leader || it.reading.follow == leader }.sortedBy { it.userId }
        val parts = buildMap { for (r in group.reversed()) for (p in r.reading.parts) if (p !in st.mine) put(p, r.name) }
        _state.value = st.copy(offers = offers, othersParts = if (st.mode == Mode.ALONE) emptyMap() else parts)
        if (st.mode == Mode.FOLLOWING) {
            val lead = readers.firstOrNull { it.userId == leader }
            if (lead == null || !lead.reading.leads) {
                // The leader stopped: the reading ends here.
                leave()
                return
            }
            if (lead.reading.line != st.line || lead.reading.playing != st.playing) {
                _state.value = s.copy(line = lead.reading.line.coerceIn(0, (s.lines.size - 1).coerceAtLeast(0)), playing = lead.reading.playing)
                followLine()
            }
        }
        refreshTurn()
    }

    private fun refreshTurn() {
        val owner = ownerOf(s.current?.speaker)
        val me = link?.selfId ?: SELF
        _state.value = s.copy(
            yourLine = owner == me && s.current != null,
            waitingFor = owner?.takeIf { it != me }?.let { id -> readersNow.firstOrNull { it.userId == id }?.name },
        )
    }

    // ---- Reading ----

    private fun stopSpeaking() {
        job?.cancel()
        job = null
        speech?.stop()
    }

    /** A follower: the leader moved on, so this device says the new line (when it's a voice's). */
    private fun followLine() {
        stopSpeaking()
        val line = s.current ?: return
        if (!s.playing || !s.hearVoices || ownerOf(line.speaker) != null || (line.narrated && !s.narrator)) return
        val at = s.line
        job = scope.launch { if (s.line == at) say(line) }
    }

    private fun restart() {
        stopSpeaking()
        publish()
        job = scope.launch { readOn() }
    }

    private suspend fun say(line: TableRead.Line): Boolean {
        val sp = speech ?: return false
        val voice = if (line.speaker == null) s.narratorVoice else s.cast[line.speaker]
        return try { sp.say(line.spoken, voice, s.rate) } catch (e: CancellationException) { sp.stop(); throw e }
    }

    /** Alone or leading: reads line after line until the end or a pause. */
    private suspend fun readOn() {
        while (s.playing && s.line < s.lines.size) {
            refreshTurn()
            val at = s.line
            val line = s.lines[at]
            val owner = ownerOf(line.speaker)
            when {
                line.narrated && !s.narrator -> Unit
                owner == null -> if (!say(line)) delay(SILENT_LINE_MS)
                owner == (link?.selfId ?: SELF) -> myDone.first { it >= at }
                // Someone else's line: until they say they've read it (or stop reading together).
                else -> waitForReader(owner, at)
            }
            if (s.line != at) return // moved by hand: that move restarted the reading
            if (at + 1 >= s.lines.size) {
                _state.value = s.copy(playing = false)
                publish()
                refreshTurn()
                return
            }
            _state.value = s.copy(line = at + 1)
            publish()
        }
    }

    private suspend fun waitForReader(owner: String, at: Int) {
        val l = link ?: return
        l.readers.first { rs ->
            val r = rs.firstOrNull { it.userId == owner }
            r == null || r.reading.done >= at || ownerOf(s.lines.getOrNull(at)?.speaker) != owner
        }
    }

    companion object {
        private const val SELF = "self"
        /** How long a line shows when there's no voice to say it. */
        const val SILENT_LINE_MS = 1_500L
    }
}

/** Reading together through a shared script's live session (others' presence, this user's own). */
class SessionReadingLink(private val session: dev.nitrate.core.writing.SharedScriptSession, override val selfId: String, scope: CoroutineScope) : ReadingLink {
    private val _readers = MutableStateFlow<List<Reader>>(emptyList())
    override val readers: StateFlow<List<Reader>> = _readers

    init {
        scope.launch {
            session.readings.collect { list ->
                _readers.value = list.mapNotNull { p -> ReadingPresence.decode(p.reading)?.let { Reader(p.userId, p.userName, it) } }
            }
        }
    }

    override fun share(reading: ReadingPresence?) = session.shareReading(reading?.encode())
}
