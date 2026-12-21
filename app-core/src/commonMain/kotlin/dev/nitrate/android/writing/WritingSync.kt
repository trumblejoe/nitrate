package dev.nitrate.android.writing

import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.app.words.res.Res
import dev.nitrate.core.pages.DisplayProfiles
import dev.nitrate.core.writing.SpellCheck
import dev.nitrate.core.writing.WritingDay
import dev.nitrate.core.writing.WritingGoal
import dev.nitrate.core.writing.WritingGoals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Writing that follows the writer from device to device, in their synced display settings
 * (shared entries, so every display profile sees the same): the daily goal, their own spelling
 * words, and what each device counted towards the goal, one entry per device so devices never
 * write over each other; the days are added together.
 */
class WritingSync(
    private val settings: DisplaySettingsStore,
    private val store: WritingStore,
    private val deviceId: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun goal(userId: String?): Flow<WritingGoal> = userId?.let {
        settings.entriesStartingWith(it, GOAL).map { e -> e[GOAL]?.let { raw -> runCatching { json.decodeFromString<WritingGoal>(raw) }.getOrNull() } ?: WritingGoal() }
            .distinctUntilChanged()
    } ?: flowOf(WritingGoal())

    suspend fun setGoal(userId: String?, goal: WritingGoal) {
        settings.saveEntry(userId ?: return, GOAL, if (goal.goal > 0) json.encodeToString(goal) else null)
    }

    /** Every device's days of writing added together: this device's as counted here, the others' as they last synced. */
    fun days(userId: String?): Flow<List<WritingDay>> {
        val others: Flow<List<List<WritingDay>>> = userId?.let {
            settings.entriesStartingWith(it, DAYS).map { e ->
                e.filterKeys { k -> k != DAYS + deviceId }.values.mapNotNull { raw -> runCatching { json.decodeFromString<List<WritingDay>>(raw) }.getOrNull() }
            }
        } ?: flowOf(emptyList())
        return combine(others, store.written) { o, _ -> WritingGoals.combine(o + listOf(store.writtenDays())) }.distinctUntilChanged()
    }

    /** The writer's own spelling words (lower case). */
    fun words(userId: String?): Flow<Set<String>> = userId?.let {
        settings.entriesStartingWith(it, WORDS).map { e -> e[WORDS]?.let { raw -> runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull() }.orEmpty().toSet() }
            .distinctUntilChanged()
    } ?: flowOf(emptySet())

    suspend fun addWord(userId: String?, word: String) {
        val user = userId ?: return
        val now = words(user).first()
        val w = word.trim().lowercase().replace('\u2019', '\'')
        if (w.isEmpty() || w in now) return
        settings.saveEntry(user, WORDS, json.encodeToString((now + w).sorted().takeLast(MAX_WORDS)))
    }

    /** Keeps this device's entry in step with what it counts (a few seconds after writing stops). */
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope, userId: () -> String?) = scope.launch {
        store.written.map { store.writtenDays().takeLast(SYNCED_DAYS) }.distinctUntilChanged().debounce(5_000).collect { days ->
            val user = userId() ?: return@collect
            if (days.isNotEmpty()) settings.saveEntry(user, DAYS + deviceId, json.encodeToString(days))
        }
    }

    private val dictionaryLock = Mutex()
    private var dictionary: SpellCheck? = null

    /** The English word list, read once, when spell checking first needs it; null if it can't be read. */
    suspend fun dictionary(): SpellCheck? = dictionaryLock.withLock {
        dictionary ?: withContext(Dispatchers.IO) {
            runCatching { SpellCheck.of(Res.readBytes("files/spelling/en.txt").decodeToString()) }.getOrNull()
        }?.also { dictionary = it }
    }

    private companion object {
        const val GOAL = DisplayProfiles.WRITING + "goal"
        const val WORDS = DisplayProfiles.WRITING + "words"
        const val DAYS = DisplayProfiles.WRITING + "days:"
        /** Days each device keeps in its synced entry: enough for a long streak, small enough to sync. */
        const val SYNCED_DAYS = 120
        const val MAX_WORDS = 2_000
    }
}
