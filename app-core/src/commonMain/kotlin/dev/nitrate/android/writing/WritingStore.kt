package dev.nitrate.android.writing

import dev.nitrate.core.MediaServer
import dev.nitrate.core.writing.DeletedScript
import dev.nitrate.core.writing.Scripts
import dev.nitrate.core.writing.WritingDoc
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import dev.nitrate.android.files.File
import okio.ByteString.Companion.encodeUtf8

@Serializable
private data class BackupEntry(val text: String, val modifiedMs: Long, val story: Map<String, dev.nitrate.core.writing.story.StoryRecord>? = null, val fadeIn: FadeInPair? = null)

/**
 * The script in Fade In Access this one is a copy of: its [key] there (core `FadeInAccess.key`) and name,
 * when the two were last brought together, and what its file looked like then ([stamp]).
 */
@Serializable
data class FadeInPair(val key: String, val name: String, val broughtMs: Long, val stamp: String? = null)

/**
 * A script here that is also a shared script: which one, on which account ("serverUrl|userId"),
 * and what the shared-script session keeps between runs.
 */
@Serializable
data class SharedLink(
    val sharedId: String,
    val account: String,
    val state: dev.nitrate.core.writing.SharedScriptState,
    /** Who else writes in it (names), as last heard from the server. */
    val members: List<String> = emptyList(),
    /** The owner's name when it's someone else's script shared with this user. */
    val ownerName: String? = null,
)

/**
 * Screenplays saved as Fountain files in the app's private storage, one file per document.
 * When backup is on, each document is also kept in the user's Jellyfin display preferences
 * (a slot of its own), so a reset TV or another TV can restore it. The newest copy is the one
 * opened; when both were changed, the other is kept as a script of its own.
 */
class WritingStore(filesDir: String, private val repository: MediaServer) {
    private val lock = SynchronizedObject()
    private val dir = File(File(filesDir), "writing").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }
    private val backupLock = Mutex()
    private val _docs = MutableStateFlow<List<WritingDoc>>(emptyList())
    /** The signed-in profile's scripts (each script belongs to the account that made it). */
    val docs: StateFlow<List<WritingDoc>> = _docs

    private fun file(id: String) = File(dir, "$id.fountain")

    // ---- Copies of scripts in Fade In Access ----

    private val fadeInDir = File(dir, "fadein").apply { mkdirs() }
    private fun pairFile(id: String) = File(fadeInDir, "$id.json")
    private fun waitingFile(id: String) = File(fadeInDir, "$id.txt")
    private fun pair(id: String): FadeInPair? = runCatching { json.decodeFromString<FadeInPair>(pairFile(id).readText()) }.getOrNull()

    private val _pairs = MutableStateFlow<Map<String, FadeInPair>>(emptyMap())
    /** The signed-in account's scripts that are copies of one in Fade In Access. */
    val pairs: StateFlow<Map<String, FadeInPair>> = _pairs

    private val _waiting = MutableStateFlow<Map<String, String>>(emptyMap())
    /** What Fade In has of a script that isn't in it yet: its editor has it open, or both changed and the writer chooses. */
    val waiting: StateFlow<Map<String, String>> = _waiting

    /** Each script's story data (scene details, lists, links, comments), kept with it. */
    private val storyDir = File(dir, "story").apply { mkdirs() }
    private fun storyFile(id: String) = File(storyDir, "$id.json")

    /** A script's own story data (a shared script's lives in its link while shared). */
    suspend fun readStory(id: String): Map<String, dev.nitrate.core.writing.story.StoryRecord> = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<Map<String, dev.nitrate.core.writing.story.StoryRecord>>(storyFile(id).readText()) }.getOrDefault(emptyMap())
    }

    suspend fun saveStory(id: String, records: Map<String, dev.nitrate.core.writing.story.StoryRecord>) = withContext(Dispatchers.IO) {
        storyFile(id).writeSafely(json.encodeToString(records))
    }

    /** One change to a script's files at a time (saving, linking, restoring, deleting). */
    private val saveLock = Mutex()

    /** Links to shared scripts, one file per linked script (never backed up: they're per account). */
    private val linkDir = File(dir, "shared").apply { mkdirs() }
    private fun linkFile(id: String) = File(linkDir, "$id.json")

    /**
     * The signed-in account ("serverUrl|userId"): only its scripts are listed. Scripts from
     * before scripts had owners become the first signed-in account's.
     */
    @kotlin.concurrent.Volatile var account: String? = null
        set(value) {
            field = value
            if (value != null) claimUnowned(value)
            _docs.value = scan()
            _deleted.value = scanDeleted()
        }

    /** Who's writing here (user id, name), for the history kept on the device. */
    @kotlin.concurrent.Volatile var author: () -> Pair<String, String> = { "" to "" }

    // ---- Owners ----

    private val ownersFile = File(dir, "owners.json")
    private var owners: MutableMap<String, String> = runCatching { json.decodeFromString<Map<String, String>>(ownersFile.readText()) }.getOrDefault(emptyMap()).toMutableMap()

    private fun saveOwners() = synchronized(lock) {
        ownersFile.writeSafely(json.encodeToString(owners.toMap()))
    }

    fun ownerOf(id: String): String? = synchronized(lock) { owners[id] }

    private fun claimUnowned(account: String) = synchronized(lock) {
        val unowned = dir.listFiles { f -> f.extension == "fountain" }.orEmpty().map { it.nameWithoutExtension }.filter { it !in owners }
        if (unowned.isNotEmpty()) {
            unowned.forEach { owners[it] = account }
            saveOwners()
        }
    }

    /** Gives a script to another account (moving it to that account's server). */
    suspend fun setOwner(id: String, account: String) = withContext(Dispatchers.IO) {
        synchronized(lock) { owners[id] = account; saveOwners() }
        _docs.value = scan()
    }

    // ---- Sync choices (device-only) ----

    private val syncFile = File(dir, "sync.json")

    @Serializable
    private data class SyncChoices(val accounts: Map<String, Boolean> = emptyMap(), val deviceOnly: Set<String> = emptySet())

    private fun syncChoices(): SyncChoices = runCatching { json.decodeFromString<SyncChoices>(syncFile.readText()) }.getOrDefault(SyncChoices())
    private fun saveSyncChoices(c: SyncChoices) = synchronized(lock) { syncFile.writeSafely(json.encodeToString(c)) }

    /** This device's choice for syncing [account]'s scripts (null: not chosen, so the default applies). */
    fun syncChoice(account: String): Boolean? = syncChoices().accounts[account]

    fun setSyncChoice(account: String, on: Boolean) = saveSyncChoices(syncChoices().let { it.copy(accounts = it.accounts + (account to on)) })

    /** Scripts kept on this device only (never synced, whatever the account's choice). */
    fun isDeviceOnly(id: String) = id in syncChoices().deviceOnly

    fun setDeviceOnly(id: String, deviceOnly: Boolean) = saveSyncChoices(syncChoices().let { it.copy(deviceOnly = if (deviceOnly) it.deviceOnly + id else it.deviceOnly - id) })

    // ---- History kept on the device (scripts not synced with a server) ----

    private val historyDir = File(dir, "history").apply { mkdirs() }
    private fun logFile(id: String) = File(historyDir, "$id.log")
    private fun startFile(id: String) = File(historyDir, "$id.start.json")

    /** Where this device's history of a script starts (made with the first change). */
    suspend fun historyStart(id: String): dev.nitrate.core.writing.story.LocalHistoryStart? = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<dev.nitrate.core.writing.story.LocalHistoryStart>(startFile(id).readText()) }.getOrNull()
    }

    /** This device's history of a script, oldest first. */
    suspend fun localLog(id: String): List<dev.nitrate.core.writing.story.LocalEdit> = withContext(Dispatchers.IO) {
        logFile(id).takeIf { it.exists() }?.readLines().orEmpty().mapNotNull { line ->
            runCatching { json.decodeFromString<dev.nitrate.core.writing.story.LocalEdit>(line) }.getOrNull()
        }
    }

    /** Adds a change to the device's history (text from [before] to [after], and/or story changes). */
    private suspend fun record(id: String, before: String?, after: String?, changes: List<dev.nitrate.core.writing.story.RecordChange>) = withContext(Dispatchers.IO) {
        if (link(id) != null) return@withContext // a synced script's history is the server's
        val (userId, userName) = author()
        val now = dev.nitrate.android.nowMs()
        if (!startFile(id).exists()) {
            startFile(id).writeSafely(json.encodeToString(dev.nitrate.core.writing.story.LocalHistoryStart(before ?: read(id), readStory(id), now, userId)))
        }
        val next = (logFile(id).takeIf { it.exists() }?.useLines { it.count() } ?: 0) + 1L
        val edit = when {
            before != null && after != null -> dev.nitrate.core.writing.story.LocalEdit.text(next, userId, userName, now, before, after)?.copy(records = changes)
            changes.isNotEmpty() -> dev.nitrate.core.writing.story.LocalEdit(next, userId, userName, now, records = changes)
            else -> null
        } ?: return@withContext
        logFile(id).appendText(json.encodeToString(edit) + "\n")
        if (next > MAX_LOCAL_EDITS) compact(id)
    }

    /** Story changes made on the device, for its history. */
    suspend fun recordStory(id: String, changes: List<dev.nitrate.core.writing.story.RecordChange>) = record(id, null, null, changes)

    /** Folds the oldest changes into the start, so the history stays a reasonable size. */
    private fun compact(id: String) {
        val log = logFile(id).readLines().mapNotNull { runCatching { json.decodeFromString<dev.nitrate.core.writing.story.LocalEdit>(it) }.getOrNull() }
        val start = runCatching { json.decodeFromString<dev.nitrate.core.writing.story.LocalHistoryStart>(startFile(id).readText()) }.getOrNull() ?: return
        val drop = log.size - MAX_LOCAL_EDITS / 2
        if (drop <= 0) return
        val (text, story) = dev.nitrate.core.writing.story.History.replay(start, log.map { it.toScriptEdit() }, log[drop - 1].version)
        startFile(id).writeSafely(json.encodeToString(start.copy(text = text, records = story.records, atMs = log[drop - 1].atMs)))
        logFile(id).writeSafely(log.drop(drop).joinToString("") { json.encodeToString(it) + "\n" })
    }

    // ---- Daily writing (goals): what each account typed on this device, day by day ----

    private val writtenFile = File(dir, "written.json")

    @Serializable
    private data class WrittenDays(val accounts: Map<String, List<dev.nitrate.core.writing.WritingDay>> = emptyMap())

    private val _written = MutableStateFlow(runCatching { json.decodeFromString<WrittenDays>(writtenFile.readText()) }.getOrDefault(WrittenDays()).accounts)

    /** Every account's days of writing on this device (see [writtenDays]). */
    val written: StateFlow<Map<String, List<dev.nitrate.core.writing.WritingDay>>> = _written

    /** The signed-in account's days of writing on this device, oldest first. */
    fun writtenDays(all: Map<String, List<dev.nitrate.core.writing.WritingDay>> = _written.value): List<dev.nitrate.core.writing.WritingDay> =
        account?.let { all[it] }.orEmpty()

    private val io = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** [addWritten] from somewhere that can't wait (an editor closing). */
    fun addWrittenLater(day: String, w: dev.nitrate.core.writing.Written) {
        io.launch { addWritten(day, w) }
    }

    /** Adds what the signed-in account wrote on [day] ("2026-12-21"); a year of days is kept. */
    suspend fun addWritten(day: String, w: dev.nitrate.core.writing.Written) = withContext(Dispatchers.IO) {
        val a = account ?: return@withContext
        if (w.isEmpty) return@withContext
        synchronized(lock) {
            val days = _written.value[a].orEmpty()
            val today = (days.lastOrNull { it.day == day } ?: dev.nitrate.core.writing.WritingDay(day)) + w
            val next = (days.filter { it.day != day } + today).sortedBy { it.day }.takeLast(MAX_WRITTEN_DAYS)
            val all = _written.value + (a to next)
            _written.value = all
            writtenFile.writeSafely(json.encodeToString(WrittenDays(all)))
        }
    }

    // Backups that haven't reached the server yet (offline, server down). Survive restarts.
    private val pendingFile = File(dir, "pending-backup.json")

    @Serializable
    private data class Pending(val upload: Set<String> = emptySet(), val delete: Set<String> = emptySet())

    private fun pending(): Pending = runCatching { json.decodeFromString<Pending>(pendingFile.readText()) }.getOrDefault(Pending())

    private fun updatePending(change: (Pending) -> Pending) = synchronized(lock) { pendingFile.writeSafely(json.encodeToString(change(pending()))) }

    // What each script's server copy last held as far as this device knows (a hash), to tell a
    // copy that only fell behind from one another device changed meanwhile.
    private val agreedFile = File(dir, "agreed.json")

    private fun agreed(): Map<String, String> = synchronized(lock) { runCatching { json.decodeFromString<Map<String, String>>(agreedFile.readText()) }.getOrDefault(emptyMap()) }

    private fun updateAgreed(changes: Map<String, String?>) {
        if (changes.isEmpty()) return
        synchronized(lock) {
            val next = agreed().toMutableMap()
            changes.forEach { (id, text) -> if (text == null) next.remove(id) else next[id] = hash(text) }
            agreedFile.writeSafely(json.encodeToString(next.toMap()))
        }
    }

    private fun hash(text: String) = text.encodeUtf8().sha256().hex()

    // Second versions kept because two devices had changed the same script.
    private val copiesFile = File(dir, "copies.json")

    private fun copies(): Set<String> = runCatching { json.decodeFromString<Set<String>>(copiesFile.readText()) }.getOrDefault(emptySet())

    private val _copiesKept = MutableStateFlow(0)

    /** How many second versions were kept since the app started, for the editors to say so. */
    val copiesKept: StateFlow<Int> = _copiesKept

    /** Keeps another version of a script as a script of its own, marked as one. */
    private fun keepCopy(text: String, story: Map<String, dev.nitrate.core.writing.story.StoryRecord>) {
        val id = add(text)
        if (story.isNotEmpty()) storyFile(id).writeSafely(json.encodeToString(story))
        synchronized(lock) { copiesFile.writeSafely(json.encodeToString(copies() + id)) }
        updatePending { it.copy(upload = it.upload + id) }
        _copiesKept.value++
    }

    /** Number of scripts waiting to be backed up. */
    val pendingCount: Int get() = pending().let { it.upload.size + it.delete.size }

    init {
        _docs.value = scan()
    }

    private fun scan(): List<WritingDoc> = scanDocs().also { scanFadeIn(it) }

    private fun scanDocs(): List<WritingDoc> {
        val links = links()
        val current = account
        val owned = synchronized(lock) { owners.toMap() }
        val copies = copies()
        return dir.listFiles { f -> f.extension == "fountain" }.orEmpty()
            .filter { f -> owned[f.nameWithoutExtension] == current }
            .map { f ->
                val link = links[f.nameWithoutExtension]
                WritingDoc(f.nameWithoutExtension, Scripts.titleOf(f.readText()).orEmpty(), f.lastModified(), link?.sharedId, link?.members.orEmpty(), link?.ownerName, keptCopy = f.nameWithoutExtension in copies)
            }
            .sortedByDescending { it.modifiedMs }
    }

    /** This account's links, by local script id. */
    fun links(): Map<String, SharedLink> {
        val current = account ?: return emptyMap()
        return linkDir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f ->
            runCatching { json.decodeFromString<SharedLink>(f.readText()) }.getOrNull()?.takeIf { it.account == current }?.let { f.nameWithoutExtension to it }
        }.toMap()
    }

    fun link(id: String): SharedLink? = runCatching { json.decodeFromString<SharedLink>(linkFile(id).readText()) }.getOrNull()?.takeIf { it.account == account }

    /**
     * Links a script here to a shared one (or updates what the session keeps), and saves its text.
     * With [keepText] what's written here now stays, as a change the session still has to send
     * (the script was typed in while it was being put on the server).
     */
    suspend fun saveLink(id: String, link: SharedLink, keepText: Boolean = false) = locked {
        // Deleted meanwhile: a save still on its way never brings it back.
        val f = file(id)
        if (!f.exists()) return@locked
        val here = f.readText()
        val next = if (keepText) link.copy(state = link.state.copy(text = here)) else link
        linkFile(id).writeSafely(json.encodeToString(next))
        if (here != next.state.text) f.writeSafely(next.state.text)
        _docs.value = scan()
    }

    /** Changes a link as it is now (its names, or story changes made while the server is away). */
    suspend fun updateLink(id: String, change: (SharedLink) -> SharedLink) = locked {
        link(id)?.let { linkFile(id).writeSafely(json.encodeToString(change(it))) }
        _docs.value = scan()
    }

    private fun scanFadeIn(docs: List<WritingDoc>) {
        val ids = docs.map { it.id }
        _pairs.value = ids.mapNotNull { id -> pair(id)?.let { id to it } }.toMap()
        _waiting.value = ids.mapNotNull { id -> waitingFile(id).takeIf { it.exists() }?.let { id to it.readText() } }.toMap()
    }

    /** The script an editor has open: what arrives for it from Fade In is that editor's to bring in. */
    @kotlin.concurrent.Volatile private var editing: String? = null

    /** [read] for an editor, which has the script from then on until [closeEditing]. */
    suspend fun openEditing(id: String): String = locked {
        editing = id
        file(id).takeIf { it.exists() }?.readText().orEmpty()
    }

    fun closeEditing(id: String?) { if (editing == id) editing = null }

    enum class Received { SAME, UPDATED, WAITING, REVIEW }

    /**
     * Brings Fade In's version of a script, [file], into its copy here. Straight in when only Fade In's changed
     * (the script as it was kept as the draft called [draftName]); else it waits in [waiting].
     */
    suspend fun receive(id: String, file: String, pair: FadeInPair, draftName: String, backup: Boolean): Received {
        val done = locked {
            val text = file(id).takeIf { it.exists() }?.readText() ?: return@locked Received.SAME
            val merge = dev.nitrate.core.writing.FileUpdate.compare(text, file, dev.nitrate.core.writing.Exchanges.bases(storyOf(id)))
            val outcome = when {
                merge.changes.isEmpty() -> Received.SAME
                editing == id -> Received.WAITING
                merge.unrelated || merge.changes.any { it.conflict } -> Received.REVIEW
                else -> Received.UPDATED
            }
            if (outcome == Received.WAITING || outcome == Received.REVIEW) {
                waitingFile(id).writeSafely(file)
                // Not together yet: only what its file looks like is new.
                pairFile(id).writeSafely(json.encodeToString(pair.copy(broughtMs = pair(id)?.broughtMs ?: 0)))
            } else {
                if (outcome == Received.UPDATED) {
                    changeStoryOf(id) { listOf(dev.nitrate.core.writing.story.Drafts.save(FADE_IN_DRAFT, draftName, text)) }
                    saveText(id, merge.apply { dev.nitrate.core.writing.FileUpdate.Side.FILE }.apply(text), backup, live = false)
                }
                changeStoryOf(id) { dev.nitrate.core.writing.Exchanges.add(it, file, kotlin.uuid.Uuid.random().toString()) }
                waitingFile(id).delete()
                pairFile(id).writeSafely(json.encodeToString(pair))
                if (backup) updatePending { it.copy(upload = it.upload + id) }
            }
            _docs.value = scan()
            outcome
        }
        if (backup && done != Received.WAITING && done != Received.REVIEW) flushPending()
        return done
    }

    /** What was [waiting] is in the script now: its editor brought it in, as the writer chose. */
    suspend fun received(id: String, file: String) = locked {
        // A newer version that came meanwhile still waits.
        if (_waiting.value[id] == file) waitingFile(id).delete()
        pair(id)?.let { pairFile(id).writeSafely(json.encodeToString(it.copy(broughtMs = dev.nitrate.android.nowMs()))) }
        _docs.value = scan()
    }

    /** Whether a copy has changes made here that Fade In doesn't have. */
    suspend fun changedHere(id: String): Boolean = withContext(Dispatchers.IO) {
        val last = dev.nitrate.core.writing.Exchanges.texts(storyOf(id)).firstOrNull() ?: return@withContext false
        !dev.nitrate.core.writing.FileUpdate.same(read(id), last)
    }

    /** A copy as it and Fade In's were when they last matched. */
    suspend fun lastExchanged(id: String): String? = withContext(Dispatchers.IO) { dev.nitrate.core.writing.Exchanges.texts(storyOf(id)).firstOrNull() }

    /** Fade In has [text] of a script now, as [pair] says: what's changed there or here is counted from it. */
    suspend fun sent(id: String, text: String, pair: FadeInPair, backup: Boolean) {
        locked {
            if (!file(id).exists()) return@locked
            // The open script's story is its editor's to change.
            if (editing == id) downloaded(id, text)
            else changeStoryOf(id) { dev.nitrate.core.writing.Exchanges.add(it, text, kotlin.uuid.Uuid.random().toString()) }
            pairFile(id).writeSafely(json.encodeToString(pair))
            if (backup) updatePending { it.copy(upload = it.upload + id) }
            _docs.value = scan()
        }
        if (backup) flushPending()
    }

    private val _downloads = kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)

    /** Scripts (id, text) downloaded from the transfer page for another app, for the open editor to keep as exported. */
    val downloads: kotlinx.coroutines.flow.SharedFlow<Pair<String, String>> = _downloads

    internal fun downloaded(id: String, text: String) { _downloads.tryEmit(id to text) }

    /** Keeps [text] as the version of a script that isn't open another app was given. */
    suspend fun noteExported(id: String, text: String) = locked {
        changeStoryOf(id) { dev.nitrate.core.writing.Exchanges.add(it, text, kotlin.uuid.Uuid.random().toString()) }
    }

    /** A script's story as it stands here, with what its session still has to send. */
    private suspend fun storyOf(id: String): dev.nitrate.core.writing.story.Story {
        val link = link(id) ?: return dev.nitrate.core.writing.story.Story(readStory(id))
        val (userId, userName) = author()
        return link.state.pendingRecords.flatMap { it.changes }.fold(dev.nitrate.core.writing.story.Story(link.state.records)) { s, c -> s.apply(c, userId, userName, dev.nitrate.android.nowMs()) }
    }

    /** Changes the story of a script that isn't open; a synced one's change waits for its session. */
    private suspend fun changeStoryOf(id: String, make: (dev.nitrate.core.writing.story.Story) -> List<dev.nitrate.core.writing.story.RecordChange>) {
        val link = link(id)
        if (!file(id).exists()) return
        val now = dev.nitrate.android.nowMs()
        val (userId, userName) = author()
        val seen = storyOf(id)
        val changes = make(seen).ifEmpty { return }
        if (link != null) {
            val waiting = dev.nitrate.core.writing.PendingRecords(kotlin.uuid.Uuid.random().toString(), changes)
            linkFile(id).writeSafely(json.encodeToString(link.copy(state = link.state.copy(pendingRecords = link.state.pendingRecords + waiting))))
        } else saveStory(id, changes.fold(seen) { s, c -> s.apply(c, userId, userName, now) }.records)
    }

    /** Runs a change to the scripts' files to its end, one at a time, even when the screen that asked for it has gone. */
    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { saveLock.withLock { block() } }

    /** Makes a script here plain again (it stays, as this user's own copy, with its story data). */
    suspend fun unlink(id: String) = locked {
        link(id)?.let { l ->
            var story = dev.nitrate.core.writing.story.Story(l.state.records)
            l.state.pendingRecords.forEach { p -> p.changes.forEach { story = story.apply(it, null, null, dev.nitrate.android.nowMs()) } }
            saveStory(id, story.records)
        }
        linkFile(id).delete()
        _docs.value = scan()
    }


    suspend fun read(id: String): String = withContext(Dispatchers.IO) { file(id).takeIf { it.exists() }?.readText().orEmpty() }

    suspend fun create(text: String = ""): String = locked { add(text).also { _docs.value = scan() } }

    private fun add(text: String): String {
        val id = kotlin.uuid.Uuid.random().toString()
        file(id).writeSafely(text)
        account?.let { a -> synchronized(lock) { owners[id] = a; saveOwners() } }
        return id
    }

    /**
     * Saves a script's text, with [backup] queueing it for the server copy too. A synced script
     * written in without its session (not [live]: the server is away) keeps the change in its
     * link, so the session sends it once the server is back.
     */
    suspend fun save(id: String, text: String, backup: Boolean = false, live: Boolean = false) = locked {
        saveText(id, text, backup, live)
        _docs.value = scan()
    }

    private suspend fun saveText(id: String, text: String, backup: Boolean, live: Boolean) {
        // Deleted meanwhile: never brought back by a save still on its way.
        val before = file(id).takeIf { it.exists() }?.readText() ?: return
        if (before != text) {
            file(id).writeSafely(text)
            if (!live) link(id)?.let { l -> linkFile(id).writeSafely(json.encodeToString(l.copy(state = l.state.copy(text = text)))) }
            if (backup) updatePending { it.copy(upload = it.upload + id) }
            record(id, before, text, emptyList())
        }
    }

    /** [save] from somewhere that can't wait (an editor closing, the app going to the background), then what's queued is sent. */
    fun saveLater(id: String, text: String, backup: Boolean, live: Boolean) {
        io.launch {
            runCatching { save(id, text, backup, live) }
            if (backup) flushPending()
        }
    }

    // ---- Recently deleted: kept on the device for a while, to bring back ----

    @Serializable
    private data class DeletedEntry(
        val text: String,
        val owner: String?,
        val deletedMs: Long,
        val story: Map<String, dev.nitrate.core.writing.story.StoryRecord> = emptyMap(),
        val link: SharedLink? = null,
        val fadeIn: FadeInPair? = null,
    )

    private val deletedDir = File(dir, "deleted").apply { mkdirs() }
    private fun deletedFile(id: String) = File(deletedDir, "$id.json")
    private fun deletedLog(id: String) = File(deletedDir, "$id.log")
    private fun deletedStart(id: String) = File(deletedDir, "$id.start")
    private fun deletedEntry(id: String): DeletedEntry? = runCatching { json.decodeFromString<DeletedEntry>(deletedFile(id).readText()) }.getOrNull()

    private val _deleted = MutableStateFlow<List<DeletedScript>>(emptyList())

    /** The signed-in account's scripts deleted here in the last [DELETED_KEPT_DAYS] days, newest first. */
    val deleted: StateFlow<List<DeletedScript>> = _deleted

    private fun scanDeleted(): List<DeletedScript> {
        val oldest = dev.nitrate.android.nowMs() - DELETED_KEPT_DAYS * 86_400_000L
        return deletedDir.listFiles { it.extension == "json" }.orEmpty().mapNotNull { f ->
            val id = f.nameWithoutExtension
            val e = deletedEntry(id) ?: return@mapNotNull null
            if (e.deletedMs < oldest) { forget(id); null }
            else DeletedScript(id, Scripts.titleOf(e.text).orEmpty(), e.deletedMs).takeIf { e.owner == account }
        }.sortedByDescending { it.deletedMs }
    }

    private fun forget(id: String) {
        deletedFile(id).delete(); deletedLog(id).delete(); deletedStart(id).delete()
    }

    /** Keeps a version of a script in Recently deleted (nothing for an empty one). */
    private fun keepDeleted(id: String, entry: DeletedEntry) {
        if (Scripts.titleOf(entry.text) != null) deletedFile(id).writeSafely(json.encodeToString(entry))
    }

    /** Deletes a script, kept in Recently deleted (with its story and history) for [DELETED_KEPT_DAYS] days. */
    suspend fun delete(id: String, backup: Boolean) {
        locked {
            val f = file(id)
            if (f.exists()) {
                val link = link(id)
                keepDeleted(id, DeletedEntry(f.readText(), ownerOf(id), dev.nitrate.android.nowMs(), link?.state?.records ?: readStory(id), link, pair(id)))
                if (deletedFile(id).exists()) { logFile(id).renameTo(deletedLog(id)); startFile(id).renameTo(deletedStart(id)) }
            }
            f.delete(); linkFile(id).delete(); storyFile(id).delete(); logFile(id).delete(); startFile(id).delete(); pairFile(id).delete(); waitingFile(id).delete()
            synchronized(lock) { if (owners.remove(id) != null) saveOwners() }
            updateAgreed(mapOf(id to null))
            if (backup) updatePending { it.copy(upload = it.upload - id, delete = it.delete + id) }
            _docs.value = scan()
            _deleted.value = scanDeleted()
        }
        if (backup) flushPending()
    }

    /** Brings a deleted script back with its story and history, as a script of its own; returns its id. */
    suspend fun undelete(id: String, backup: Boolean): String? {
        val back = locked {
            val e = deletedEntry(id)?.takeIf { it.owner == account } ?: return@locked null
            // A synced script may be back already, brought in from the server.
            val again = e.link?.let { l -> links().entries.firstOrNull { it.value.sharedId == l.sharedId } }
            val newId = again?.key?.takeIf { file(it).readText() == e.text } ?: add(e.text).also { added ->
                if (e.link != null && again == null) linkFile(added).writeSafely(json.encodeToString(e.link.copy(state = e.link.state.copy(text = e.text))))
                else if (e.story.isNotEmpty()) storyFile(added).writeSafely(json.encodeToString(e.story))
                e.fadeIn?.takeIf { p -> _pairs.value.values.none { it.key == p.key } }?.let { pairFile(added).writeSafely(json.encodeToString(it)) }
                deletedLog(id).renameTo(logFile(added)); deletedStart(id).renameTo(startFile(added))
                if (backup) updatePending { it.copy(upload = it.upload + added) }
            }
            forget(id)
            _docs.value = scan()
            _deleted.value = scanDeleted()
            newId
        }
        if (backup) flushPending()
        return back
    }

    /** Removes a deleted script for good. */
    suspend fun deleteForGood(id: String) = locked {
        forget(id)
        _deleted.value = scanDeleted()
    }

    /** Queues one document for the server copy and tries to send everything queued. */
    suspend fun backUp(id: String): Boolean {
        withContext(Dispatchers.IO) { updatePending { it.copy(upload = it.upload + id) } }
        return flushPending()
    }

    /**
     * Sends queued uploads and deletions in one update. Returns true when nothing is left
     * waiting; on failure (e.g. offline) everything stays queued for the next attempt. A server
     * copy another device changed meanwhile is kept as a script of its own before it's replaced.
     */
    suspend fun flushPending(): Boolean = backupLock.withLock {
        // Each account's backup holds only its own scripts; others' wait for their account.
        val mine = account
        val queued = withContext(Dispatchers.IO) { pending() }.let { p -> p.copy(upload = p.upload.filter { ownerOf(it) == mine || ownerOf(it) == null }.toSet()) }
        if (queued.upload.isEmpty() && queued.delete.isEmpty()) return@withLock pendingCount == 0
        var sent = emptyMap<String, String>()
        val ok = runCatching {
            val current = repository.loadCustomPrefs(PREFS_ID, fresh = true)
            val entries = locked {
                val known = agreed()
                queued.upload.mapNotNull { id ->
                    file(id).takeIf { it.exists() }?.let { f ->
                        val text = f.readText()
                        val theirs = current[id]?.let { raw -> runCatching { json.decodeFromString<BackupEntry>(raw) }.getOrNull() }
                        // A synced script's versions are merged by its session; others' are kept side by side.
                        if (theirs != null && theirs.text != text && link(id) == null) {
                            val changedElsewhere = known[id]?.let { it != hash(theirs.text) } ?: (theirs.modifiedMs > f.lastModified())
                            if (changedElsewhere) {
                                keepCopy(theirs.text, theirs.story.orEmpty())
                                updateAgreed(mapOf(id to theirs.text)) // kept once, even if sending fails now
                                _docs.value = scan()
                            }
                        }
                        // A shared script's story is backed up as it stands here, like its text.
                        val story = link(id)?.state?.records ?: readStory(id)
                        id to BackupEntry(text, f.lastModified(), story.takeIf { it.isNotEmpty() }, pair(id))
                    }
                }.toMap()
            }
            repository.saveCustomPrefs(current - queued.delete + entries.mapValues { json.encodeToString(it.value) }, PREFS_ID)
            sent = entries.mapValues { it.value.text }
        }.isSuccess
        if (ok) {
            // Only clear what was sent; edits made meanwhile stay queued.
            locked {
                updateAgreed(sent)
                val done = queued.upload.filter { id -> !file(id).exists() || file(id).readText() == sent[id] }.toSet()
                updatePending { Pending(it.upload - done, it.delete - queued.delete) }
            }
        }
        ok && withContext(Dispatchers.IO) { pending().let { it.upload.isEmpty() && it.delete.isEmpty() } }
    }

    /**
     * Brings in server copies that are newer than, or missing from, this device. Returns how many.
     * What was written here since the two last agreed is kept as a script of its own; when that
     * isn't known, the version replaced goes to Recently deleted.
     */
    suspend fun restore(): Int {
        val remote = runCatching { repository.loadCustomPrefs(PREFS_ID) }.getOrNull() ?: return 0
        return locked {
            var restored = 0
            val deletedHere = pending().delete
            val known = agreed()
            val nowAgreed = mutableMapOf<String, String?>()
            for ((id, raw) in remote) {
                if (id in deletedHere) continue
                val entry = runCatching { json.decodeFromString<BackupEntry>(raw) }.getOrNull() ?: continue
                val local = file(id)
                // Someone else's script on this device keeps its owner; a backup never takes it.
                val owner = ownerOf(id)
                if (owner != null && owner != account) continue
                val here = local.takeIf { it.exists() }?.readText()
                // A synced script here is brought up to date by its session, never by a backup.
                if (here != null && link(id) != null) continue
                // Together with Fade In later on another device: so is this copy, once it has the same text.
                fun pairToo() { entry.fadeIn?.takeIf { p -> p.broughtMs > (pair(id)?.broughtMs ?: -1) }?.let { pairFile(id).writeSafely(json.encodeToString(it)) } }
                if (here == entry.text) {
                    pairToo()
                    nowAgreed[id] = entry.text
                    continue
                }
                if (here == null || local.lastModified() < entry.modifiedMs) {
                    if (here != null) {
                        val base = known[id]
                        if (base == null) keepDeleted(kotlin.uuid.Uuid.random().toString(), DeletedEntry(here, account, dev.nitrate.android.nowMs(), readStory(id)))
                        else if (base != hash(here)) keepCopy(here, readStory(id))
                    }
                    account?.let { a -> synchronized(lock) { owners[id] = a; saveOwners() } }
                    local.writeSafely(entry.text)
                    local.setLastModified(entry.modifiedMs)
                    pairToo()
                    // Its history here goes on from the version brought in.
                    if (here != null) record(id, here, entry.text, emptyList())
                    entry.story?.let { if (link(id) == null) saveStory(id, it) }
                    nowAgreed[id] = entry.text
                    restored++
                }
            }
            updateAgreed(nowAgreed)
            _docs.value = scan()
            _deleted.value = scanDeleted()
            restored
        }
    }

    companion object {
        const val PREFS_ID = "nitrate-writing"
        /** The draft a script as it was before Fade In's changes is kept as: the last time's only. */
        const val FADE_IN_DRAFT = "before-fade-in"
        /** Changes kept in a device's history of one script before the oldest are folded in. */
        const val MAX_LOCAL_EDITS = 20_000
        /** Days of writing kept for goals and streaks. */
        const val MAX_WRITTEN_DAYS = 366
        /** How long a deleted script can be brought back. */
        const val DELETED_KEPT_DAYS = 30
    }
}
