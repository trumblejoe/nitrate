package dev.nitrate.android.family

import dev.nitrate.android.words.string
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.android.nowMs
import dev.nitrate.android.remote.RemoteControlHub
import dev.nitrate.android.storage.ProfileStore
import dev.nitrate.core.family.AtStop
import dev.nitrate.core.family.ChildDay
import dev.nitrate.core.family.ChildLimits
import dev.nitrate.core.family.ScreenTime
import dev.nitrate.core.family.TimeStatus
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * A child's screen time and bedtime on this device, while their display profile is in use
 * ([activeKey]: "<userId>:<display profile id>", marked a child's in Settings → Family). Counts the
 * minutes video actually plays (paused time and music never count), says when ten minutes are left,
 * lets what's playing finish (a long film winds down and pauses instead), dims and quietens the last
 * minutes, then shows the goodnight screen; a grown-up's PIN gives more time. Kept on this device.
 */
class ChildTime(
    private val profiles: ProfileStore,
    private val remote: RemoteControlHub,
    private val activeKey: Flow<String?>,
    private val activeName: Flow<String?>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = ::nowMs,
    /** The Companion, when it keeps children's time (feature "family"): limits and every device's minutes. */
    private val companion: () -> dev.nitrate.core.MediaServer? = { null },
    /** This device's id, to report its own minutes under. */
    private val deviceId: () -> String? = { null },
) {
    /** The device's time zone offset at a moment (ms), set by the app. */
    var zoneOffset: (Long) -> Long = { 0L }

    /** What a child's device shows now; null on a grown-up's profile. */
    data class State(
        val key: String,
        val name: String,
        val limits: ChildLimits,
        val day: ChildDay,
        val status: TimeStatus,
        /** The goodnight screen ("That's all for today" when the allowance ran out). */
        val goodnight: Boolean,
        /** How bright the picture is (1: as it is), during the wind-down. */
        val brightness: Float,
    )

    private val stateFlow = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = stateFlow.asStateFlow()

    /** A grown-up asked for: more time (after the PIN), or tonight's "One more" (no PIN). */
    class Ask(val state: State, val oneMore: MediaItem?, internal val answer: CompletableDeferred<Boolean> = CompletableDeferred())

    enum class More(val minutes: Int?, val label: Words) {
        QUARTER(15, words("child_more_quarter")), HALF(30, words("child_more_half")), HOUR(60, words("child_more_hour")),
        UNTIL_MORNING(null, words("child_more_until_morning")),
    }

    private val askingState = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> = askingState.asStateFlow()

    private var job: Job? = null
    private var lastTick = 0L
    private var unsavedMs = 0L
    /** The title playing when time ran out, and what happens to it. */
    private var stopping: Pair<String, AtStop>? = null

    fun start() {
        if (job?.isActive == true) return
        // Off the main thread (reading and saving the day); only the player is asked on it.
        job = scope.launch(kotlinx.coroutines.Dispatchers.Default) {
            while (isActive) {
                runCatching { tick() }
                delay(TICK_MS)
            }
        }
    }

    private fun today(limits: ChildLimits, now: Long) = ChildDay.dayOf(now + zoneOffset(now), limits.wakeUp)

    private suspend fun current(): Triple<String, ChildLimits, ChildDay>? {
        val key = activeKey.first() ?: return null
        val limits = profiles.childLimits.first()[key] ?: return null
        val today = today(limits, clock())
        return Triple(key, limits, withOthers(key, (profiles.childDays.first()[key] ?: ChildDay()).on(today)))
    }

    // With the Companion: the day as every device has it (this device's own minutes kept here, the others' from there).
    private var shared: Triple<String, String, dev.nitrate.core.family.FamilyDay>? = null
    private var reportedMs = 0L
    private var lastSync = 0L

    private fun withOthers(key: String, local: ChildDay): ChildDay {
        val (k, day, total) = shared ?: return local
        if (k != key || day != local.day) return local
        val others = (total.watchedMs - reportedMs).coerceAtLeast(0)
        return local.copy(
            watchedMs = local.watchedMs + others,
            extraMs = maxOf(local.extraMs, total.extraMs),
            freeUntilMorning = local.freeUntilMorning || total.freeUntilMorning,
            usedOneMore = local.usedOneMore || total.usedOneMore,
        )
    }

    /** About once a minute: the account's children's limits from the Companion, and this device's minutes to it. */
    private suspend fun sync(now: Long, force: Boolean = false) {
        val server = companion() ?: return
        if (!force && now - lastSync < SYNC_MS) return
        lastSync = now
        val key = activeKey.first()
        val user = key?.substringBefore(':') ?: return
        runCatching { server.familyLimits() }.onSuccess { kept ->
            profiles.replaceChildLimits("$user:", kept.mapKeys { "$user:${it.key}" }.mapValues { it.value.second })
        }
        val limits = profiles.childLimits.first()[key] ?: run { shared = null; return }
        val local = (profiles.childDays.first()[key] ?: ChildDay()).on(today(limits, now))
        val device = deviceId() ?: return
        runCatching { server.reportFamilyDay(key.substringAfter(':'), local.day, device, local.watchedMs, local.usedOneMore, 0) }.onSuccess {
            shared = Triple(key, local.day, it)
            reportedMs = local.watchedMs
        }
    }

    private fun statusOf(limits: ChildLimits, day: ChildDay, now: Long): TimeStatus {
        val local = now + zoneOffset(now)
        return ScreenTime.status(limits, ChildDay.minuteOfDay(local), ChildDay.weekend(local), day.watchedMs, day.extraMs, day.freeUntilMorning)
    }

    /** Every few seconds: count what played, and act on the time left. */
    internal suspend fun tick() = ticking.withLock { tickNow() }

    private val ticking = kotlinx.coroutines.sync.Mutex()

    private suspend fun tickNow() {
        val now = clock()
        val elapsed = if (lastTick == 0L) 0L else (now - lastTick).coerceIn(0, TICK_MS * 4)
        lastTick = now
        sync(now)
        val (key, limits, dayNow) = current() ?: run { stateFlow.value = null; stopping = null; return }
        val player = remote.active
        val playing = player?.let { p -> onMain { p.nowPlaying() } }
        val counts = playing != null && playing.playing && countsAsVideo(playing.item)
        if (counts) unsavedMs += elapsed
        var day = dayNow
        if (unsavedMs >= SAVE_MS || (unsavedMs > 0 && !counts)) {
            val add = unsavedMs
            unsavedMs = 0
            profiles.updateChildDay(key, day.day) { it.copy(watchedMs = it.watchedMs + add) }
            day = day.copy(watchedMs = day.watchedMs + add)
        }
        val status = statusOf(limits, day.copy(watchedMs = day.watchedMs + unsavedMs), now)
        var brightness = 1f
        if (!status.stopped) stopping = null
        if (status.stopped && playing != null && countsAsVideo(playing.item)) {
            val decided = stopping?.takeIf { it.first == playing.item.id }
                ?: (playing.item.id to ScreenTime.atStop(playing.item.kind == ItemKind.EPISODE, playing.remainingMs)).also { stopping = it }
            when (decided.second) {
                // Finish it, the last minutes dimmer and quieter.
                AtStop.FINISH -> {
                    val (dim, sound) = ScreenTime.windDown(limits, playing.remainingMs)
                    brightness = dim
                    onMain { player.quieter(sound) }
                }
                // A long film: wind down over a minute, then pause for tomorrow.
                AtStop.PAUSE -> {
                    val since = pauseStarted ?: now.also { pauseStarted = it }
                    val left = (PAUSE_WIND_MS - (now - since)).coerceAtLeast(0)
                    val (dim, sound) = ScreenTime.windDown(limits, left * ScreenTime.WIND_DOWN_MS / PAUSE_WIND_MS)
                    brightness = dim
                    onMain {
                        player.quieter(sound)
                        if (left == 0L && playing.playing) player.handleRemote("Pause", null)
                    }
                }
            }
        } else {
            pauseStarted = null
        }
        val name = activeName.first() ?: words("child_your_child").string()
        stateFlow.value = State(key, name, limits, day, status, goodnight = status.stopped && (playing == null || !playing.playing), brightness = brightness)
    }

    private var pauseStarted: Long? = null

    /** Players are asked and told only on the main thread. */
    private suspend fun <T> onMain(block: () -> T): T = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { block() }

    private fun countsAsVideo(item: MediaItem) =
        item.mediaKind != MediaKind.AUDIO && item.kind !in setOf(ItemKind.AUDIO, ItemKind.AUDIOBOOK, ItemKind.MUSIC_ALBUM)

    /**
     * True when [item] may start now on a child's profile: time is left, or tonight's "One more"
     * was taken, or a grown-up gave more time. Every play path asks this, after the title lock.
     */
    suspend fun mayStart(item: MediaItem): Boolean {
        if (!countsAsVideo(item)) return true
        val (key, limits, day) = current() ?: return true
        val status = statusOf(limits, day, clock())
        if (!status.stopped) return true
        val oneMore = item.takeIf { ScreenTime.offersOneMore(limits, status.reason, it.runtimeMs, day.usedOneMore) }
        val ask = Ask(State(key, activeName.first() ?: words("child_your_child").string(), limits, day, status, goodnight = true, brightness = 1f), oneMore, CompletableDeferred())
        askingState.value?.answer?.complete(false)
        askingState.value = ask
        return try { ask.answer.await() } finally { askingState.compareAndSet(ask, null) }
    }

    /** "Ask a grown-up" from the goodnight screen (nothing waiting to play). */
    fun askGrownUp() {
        val s = stateFlow.value ?: return
        val ask = Ask(s, null, CompletableDeferred())
        askingState.value?.answer?.complete(false)
        askingState.value = ask
        scope.launch { runCatching { ask.answer.await() }; askingState.compareAndSet(ask, null) }
    }

    /** Tonight's "One more" (no PIN): the one title may start. */
    fun takeOneMore(ask: Ask) {
        scope.launch {
            val s = ask.state
            val more = ask.oneMore?.runtimeMs ?: 0L
            profiles.updateChildDay(s.key, s.day.day) { it.copy(usedOneMore = true, extraMs = it.extraMs + more) }
            // Every device hears it was taken tonight.
            companion()?.let { server -> deviceId()?.let { d -> runCatching { server.reportFamilyDay(s.key.substringAfter(':'), s.day.day, d, 0, true, more) } } }
            sync(clock(), force = true)
            ask.answer.complete(true)
        }
    }

    /** After the parent PIN: [more] time, counted on this device. */
    fun give(ask: Ask, more: More) {
        scope.launch {
            val s = ask.state
            val extra = more.minutes?.let { it * 60_000L + overdueMs(s) }
            profiles.updateChildDay(s.key, s.day.day) { d ->
                if (extra == null) d.copy(freeUntilMorning = true) else d.copy(extraMs = d.extraMs + extra)
            }
            // Counted on every device of the child's (the PIN itself stays here).
            companion()?.let { server -> runCatching { server.giveFamilyTime(null, s.key.substringAfter(':'), s.day.day, extra?.let { ((it + 59_999) / 60_000).toInt() }) } }
            sync(clock(), force = true)
            onMain { remote.active?.quieter(1f) }
            stopping = null
            pauseStarted = null
            tick()
            ask.answer.complete(true)
        }
    }

    /** Time already over the allowance, so "15 minutes" means fifteen from now. */
    private fun overdueMs(s: State): Long {
        val allowance = s.limits.allowance(ChildDay.weekend(clock() + zoneOffset(clock()))) ?: return 0
        return (s.day.watchedMs - s.day.extraMs - allowance * 60_000L).coerceAtLeast(0)
    }

    /** Goodnight, or Back: nothing more plays. */
    fun decline(ask: Ask) { ask.answer.complete(false) }

    private val leavingState = MutableStateFlow<(() -> Unit)?>(null)

    /** Something that would leave a child's profile, waiting for the parent PIN (each app shows the PIN for it). */
    val leaving: StateFlow<(() -> Unit)?> = leavingState.asStateFlow()

    /** Runs [then] (signing out, another display profile...) at once on a grown-up's profile; on a child's, after the parent PIN. */
    fun leave(then: () -> Unit) {
        scope.launch { if (childActive()) leavingState.value = then else then() }
    }

    /** The parent PIN was right ([ok]), or Back. */
    fun leaveAnswered(ok: Boolean) {
        val then = leavingState.value
        leavingState.value = null
        if (ok) then?.invoke()
    }

    /** Whether a child's profile is in use now (leaving it, or its limits, needs the parent PIN). */
    suspend fun childActive(): Boolean = current() != null

    suspend fun limitsOf(key: String): ChildLimits? = profiles.childLimits.first()[key]
    suspend fun setLimits(key: String, limits: ChildLimits?) = profiles.setChildLimits(key, limits)
    val allLimits: Flow<Map<String, ChildLimits>> = profiles.childLimits
    val days: Flow<Map<String, ChildDay>> = profiles.childDays

    companion object {
        const val TICK_MS = 5_000L
        /** Limits and minutes to and from the Companion. */
        const val SYNC_MS = 60_000L
        /** Minutes watched are saved about once a minute (and whenever playback stops). */
        const val SAVE_MS = 60_000L
        /** A long film's wind-down before it pauses. */
        const val PAUSE_WIND_MS = 60_000L
    }
}
