package dev.raven.core.plugins

import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * A feature that can be switched on and off in Settings → Plugins. This is the
 * platform-neutral part; each app adds its own screens for a plugin (see the apps' plugin UI).
 * Plugins are compiled in: app stores don't allow downloading and running code.
 */
interface RavenPlugin {
    /** Stable id; settings are stored under it, so never change it. */
    val id: String
    /** The plugin's name and what it does, for Settings → Plugins. */
    val name: dev.raven.core.words.Words
    val description: dev.raven.core.words.Words
    val enabledByDefault: Boolean get() = false
}

/** What plugins get to work with; [together]: this device's watch-together session (null where there's none to ask). */
class PluginHost(
    val server: MediaServer, val store: PluginStorage, val together: TogetherSession? = null,
    /** The user's playlists and collections, as something played from one needs them (null: none to ask). */
    val lists: dev.raven.core.episodes.PlayedLists? = null,
)

/** This device's watch-together (SyncPlay) session, as plugins see it. */
interface TogetherSession {
    /** The names of the people in this device's Live Group Session (the user among them); empty outside one. */
    fun participants(): List<String>

    /** The id of this device's Live Group Session, null outside one. */
    fun sessionId(): String? = null

    /** Whether "Start a Live Group Session" can start one (the server has Live Group Sessions). */
    fun available(): Boolean = true

    /**
     * Starts watching [item] together: a Live Group Session of group [groupId] on it (or the
     * group's live one), the members ([userIds], [names]) told at once. The item is then played as usual.
     */
    suspend fun start(item: MediaItem, groupId: String, userIds: List<String>, names: dev.raven.core.words.Words)
}

/** Runs before an item plays and may warn or suggest something else. */
interface PlaybackGuard : RavenPlugin {
    suspend fun beforePlay(item: MediaItem, host: PluginHost): GuardDecision

    /**
     * The same, knowing where the playback started ([origin]: a watch group's card, elsewhere, or
     * "for myself"; null: not said, taken as elsewhere; see [dev.raven.core.partners.WatchPartners.countingFor]).
     */
    suspend fun beforePlay(item: MediaItem, host: PluginHost, origin: dev.raven.core.partners.PlayOrigin?): GuardDecision = beforePlay(item, host)

    /**
     * Before [items] (a playlist's or collection's, in a random order) play as a queue: what to queue, or null
     * for nothing. [ask] shows a question.
     */
    suspend fun beforeShuffle(items: List<MediaItem>, host: PluginHost, ask: suspend (GuardDecision.Ask) -> GuardAction): List<MediaItem>? = items

    /** The user said "Not now" (or the play went no further): forget anything kept for [item]'s playback. */
    fun cancelled(item: MediaItem, host: PluginHost) {}

    /**
     * Where [item]'s playback started, told to every guard before any of them asks: the first guard
     * that asks decides, so one that comes later would otherwise never hear it (a group's card
     * then played as if from elsewhere, and counted for no group).
     */
    fun noteOrigin(item: MediaItem, host: PluginHost, origin: dev.raven.core.partners.PlayOrigin?) {}
}

sealed interface GuardDecision {
    data object Allow : GuardDecision

    /** Ask the user; [choices] are shown in order, the first focused. */
    data class Ask(val title: dev.raven.core.words.Words, val message: dev.raven.core.words.Words, val choices: List<GuardChoice>) : GuardDecision
}

data class GuardChoice(val label: dev.raven.core.words.Words, val action: GuardAction)

sealed interface GuardAction {
    data object PlayAnyway : GuardAction
    data object Cancel : GuardAction
    data class PlayInstead(val item: MediaItem) : GuardAction

    /**
     * Runs [run] (a plugin's own step, e.g. noting who's watching, or starting a watch-together
     * session), then plays the original item; if [run] fails, plays only when [playIfFailed].
     */
    class RunThenPlay(val playIfFailed: Boolean = true, val run: suspend () -> Unit) : GuardAction

    /** Marks [itemIds] watched, then plays the original item. */
    data class MarkWatchedThenPlay(val itemIds: List<String>) : GuardAction
}

/** Lets a panel or page control playback without owning the player. */
interface PlaybackControls {
    val isPlaying: Boolean
    fun togglePlay()
    fun seekBy(deltaMs: Long)
    /** What's playing, for saving a moment of it (a script's reference clips); null when not known. */
    val item: dev.raven.core.model.MediaItem? get() = null
    /** Where the playback is, in ms. */
    val positionMs: Long get() = 0
    /** Goes to [ms] in what's playing. */
    fun seekTo(ms: Long) = seekBy(ms - positionMs)
}

/** Per-device plugin state: which plugins are on, and each plugin's own settings as JSON. */
interface PluginStorage {
    /** Explicit on/off choices; plugins without one use their default. */
    val enabledOverrides: Flow<Map<String, Boolean>>
    suspend fun setEnabled(pluginId: String, enabled: Boolean)
    fun raw(pluginId: String): Flow<String?>
    suspend fun saveRaw(pluginId: String, value: String)
}

val pluginJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

inline fun <reified T> PluginStorage.settings(pluginId: String, default: T): Flow<T> = raw(pluginId).map { value ->
    value?.let { runCatching { pluginJson.decodeFromString<T>(it) }.getOrNull() } ?: default
}

suspend inline fun <reified T> PluginStorage.current(pluginId: String, default: T): T = settings(pluginId, default).first()

suspend inline fun <reified T> PluginStorage.update(pluginId: String, default: T, transform: (T) -> T) =
    saveRaw(pluginId, pluginJson.encodeToString(transform(current(pluginId, default))))

/** Runs [block] and tells [took] how long it was, under [what]. */
inline fun <T> timing(what: String, took: (String, Long) -> Unit, block: () -> T): T {
    val from = kotlin.time.TimeSource.Monotonic.markNow()
    return block().also { took(what, from.elapsedNow().inWholeMilliseconds) }
}

/** Hears how long the steps inside one check took ([step]), for the playback log. */
internal class CheckSteps(val took: (what: String, ms: Long) -> Unit) : kotlin.coroutines.AbstractCoroutineContextElement(CheckSteps) {
    companion object Key : kotlin.coroutines.CoroutineContext.Key<CheckSteps>
}

/** Runs [block], one step of a check, telling [PluginRegistry.checkBeforePlay]'s caller how long it took (outside a check: just runs it). */
internal suspend inline fun <T> step(what: String, block: () -> T): T {
    val steps = kotlin.coroutines.coroutineContext[CheckSteps] ?: return block()
    return timing(what, steps.took, block)
}

/** Every plugin in the app, and which are switched on. */
class PluginRegistry(val all: List<RavenPlugin>, val host: PluginHost) {
    init {
        require(all.map { it.id }.toSet().size == all.size) { "Plugin ids must be unique" }
    }

    val enabledIds: Flow<Set<String>> = host.store.enabledOverrides.map { overrides ->
        all.filter { overrides[it.id] ?: it.enabledByDefault }.map { it.id }.toSet()
    }

    val enabled: Flow<List<RavenPlugin>> = enabledIds.map { ids -> all.filter { it.id in ids } }

    suspend fun enabledNow(): List<RavenPlugin> = enabled.first()

    suspend fun setEnabled(id: String, on: Boolean) = host.store.setEnabled(id, on)

    /**
     * Runs enabled guards before [item] plays. [ask] shows a guard's question and returns the
     * user's choice; the first guard that asks decides. A failing guard never blocks playback. They
     * look at the title together, as each may ask the server something and the play waits for them all.
     */
    suspend fun checkBeforePlay(
        item: MediaItem,
        /** Where the playback started (a watch group's card, elsewhere); null: not said. */
        origin: dev.raven.core.partners.PlayOrigin? = null,
        /** Hears how long each guard looked (by its id) and how long the user took to answer, for the playback log. */
        took: (what: String, ms: Long) -> Unit = { _, _ -> },
        ask: suspend (GuardDecision.Ask) -> GuardAction,
    ): GuardAction {
        val guards = enabledNow().filterIsInstance<PlaybackGuard>()
        guards.forEach { g -> runCatching { g.noteOrigin(item, host, origin) } }
        val question = coroutineScope {
            val looking = guards.map { g -> async(CheckSteps { what, ms -> took("${g.id} ($what)", ms) }) { timing(g.id, took) { runCatching { g.beforePlay(item, host, origin) }.getOrDefault(GuardDecision.Allow) } } }
            looking.firstNotNullOfOrNull { it.await() as? GuardDecision.Ask }.also { looking.forEach { l -> l.cancel() } }
        } ?: return GuardAction.PlayAnyway
        return timing("the question's answer", took) { ask(question) }.also { if (it == GuardAction.Cancel) guards.forEach { g -> g.cancelled(item, host) } }
    }

    /** The guards' say on a playlist or collection about to be shuffled: what to queue, or null for nothing. A failing guard never blocks playback. */
    suspend fun checkBeforeShuffle(items: List<MediaItem>, ask: suspend (GuardDecision.Ask) -> GuardAction): List<MediaItem>? {
        var left = items
        for (guard in enabledNow().filterIsInstance<PlaybackGuard>()) {
            left = runCatching { guard.beforeShuffle(left, host, ask) }.getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e else left } ?: return null
        }
        return left
    }

    /**
     * Before this device tells another one to play [item] (the phone as a remote, "Play on…"): the
     * same guards, asked here with [ask]. The item to send there, or null when nothing should be
     * sent: Cancel sends nothing, "play this instead" sends that one, marking watched happens first
     * (through [markWatched]), and a plugin's own step runs first, sending only if it worked or the
     * guard plays anyway on failure.
     */
    suspend fun checkBeforeSending(
        item: MediaItem,
        ask: suspend (GuardDecision.Ask) -> GuardAction,
        origin: dev.raven.core.partners.PlayOrigin? = null,
        markWatched: suspend (String) -> Unit,
    ): MediaItem? = when (val action = checkBeforePlay(item, origin, ask = ask)) {
        GuardAction.PlayAnyway -> item
        GuardAction.Cancel -> null
        is GuardAction.PlayInstead -> action.item
        is GuardAction.MarkWatchedThenPlay -> item.also { action.itemIds.forEach { id -> runCatching { markWatched(id) } } }
        is GuardAction.RunThenPlay -> item.takeIf { runCatching { action.run() }.isSuccess || action.playIfFailed }
    }
}
