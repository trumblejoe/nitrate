package dev.nitrate.android.writing

import dev.nitrate.core.writing.SharedScriptSession
import dev.nitrate.core.writing.story.RecordChange
import dev.nitrate.core.writing.story.Story
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A script's story data (scene details, lists, links, comments) and the way to change it. */
interface ScriptStory {
    val story: StateFlow<Story>
    fun change(changes: List<RecordChange>)
    /** Returns once [story] holds what's kept. */
    suspend fun ready() = Unit
}

/** A shared script's story: the live session's. */
class SharedStory(private val session: SharedScriptSession) : ScriptStory {
    override val story get() = session.story
    override fun change(changes: List<RecordChange>) = session.changeStory(changes)
}

/** An unshared script's story, kept on the device with the script (and in its backups). */
class LocalStory(
    private val store: WritingStore,
    private val localId: String,
    private val scope: CoroutineScope,
    private val selfId: String?,
    private val selfName: () -> String?,
) : ScriptStory {
    private val state = MutableStateFlow(Story())
    override val story: StateFlow<Story> = state

    private val reading = scope.launch { state.value = Story(store.readStory(localId)) }
    override suspend fun ready() = reading.join()

    override fun change(changes: List<RecordChange>) {
        var s = state.value
        val now = dev.nitrate.android.nowMs()
        changes.forEach { s = s.apply(it, selfId, selfName(), now) }
        state.value = s
        scope.launch {
            store.saveStory(localId, s.records)
            store.recordStory(localId, changes)
        }
    }
}

/** A synced script's story while its server is away: changes wait in the link, for the session to send. */
class WaitingStory(
    private val store: WritingStore,
    private val localId: String,
    link: SharedLink,
    private val scope: CoroutineScope,
    private val selfId: String,
    private val selfName: String,
) : ScriptStory {
    private val state = MutableStateFlow(
        link.state.pendingRecords.flatMap { it.changes }.fold(Story(link.state.records)) { s, c -> s.apply(c, selfId, selfName, dev.nitrate.android.nowMs()) },
    )
    override val story: StateFlow<Story> = state

    override fun change(changes: List<RecordChange>) {
        if (changes.isEmpty()) return
        val now = dev.nitrate.android.nowMs()
        state.value = changes.fold(state.value) { s, c -> s.apply(c, selfId, selfName, now) }
        val waiting = dev.nitrate.core.writing.PendingRecords(kotlin.uuid.Uuid.random().toString(), changes)
        scope.launch { store.updateLink(localId) { l -> l.copy(state = l.state.copy(pendingRecords = l.state.pendingRecords + waiting)) } }
    }
}
