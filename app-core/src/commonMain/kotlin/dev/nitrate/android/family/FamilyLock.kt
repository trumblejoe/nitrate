package dev.nitrate.android.family

import dev.nitrate.android.words.string
import dev.nitrate.android.nowMs
import dev.nitrate.android.storage.ProfileStore
import dev.nitrate.core.MediaServer
import dev.nitrate.core.family.RatingScale
import dev.nitrate.core.family.TitleLock
import dev.nitrate.core.family.TitleLockSettings
import dev.nitrate.core.family.Unlocks
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * This device's lock on grown-up titles, as every screen and play path asks it: the settings and
 * parent PIN (device-only, [ProfileStore]), the server's rating scale, each show's rating for its
 * episodes, and what's unlocked right now (memory only: [relock] when the device sleeps, the
 * screensaver starts or the account changes). Never fails open: a rating it can't read counts as
 * unrated, which follows the "unrated" choice.
 */
class FamilyLock(private val profiles: ProfileStore, private val server: () -> MediaServer, private val clock: () -> Long = ::nowMs) {
    val settings: Flow<TitleLockSettings> = profiles.titleLock
    val hasParentPin: Flow<Boolean> = profiles.hasParentPin

    /** Whether the lock is on, as last read (false until the first read): for pages that mustn't wait for it. */
    val on: StateFlow<Boolean> get() = onState
    internal val onState = MutableStateFlow(false)

    private val unlocksState = MutableStateFlow(Unlocks.NONE)
    val unlocks: StateFlow<Unlocks> = unlocksState.asStateFlow()

    private val mutex = Mutex()
    private var scale: RatingScale? = null
    private val seriesRatings = mutableMapOf<String, String?>()

    /** The rating scale, from the server once per account (Nitrate's own table where it can't say). */
    suspend fun scale(): RatingScale = mutex.withLock {
        scale ?: runCatching { server().parentalRatings() }.getOrNull()
            ?.let { RatingScale.of(it) }
            ?.also { scale = it }
            ?: RatingScale.BUILT_IN
    }

    /** [item]'s show's rating, where an episode or season has none of its own. */
    suspend fun seriesRating(item: MediaItem): String? {
        if (!TitleLock.needsSeriesRating(item)) return null
        val id = item.seriesId ?: return null
        mutex.withLock { if (id in seriesRatings) return seriesRatings[id] }
        val rating = runCatching { TitleLock.ownRating(server().getItem(id)) }.getOrElse { return null }
        mutex.withLock { seriesRatings[id] = rating }
        return rating
    }

    /** Remembers shows' ratings already known (a page that has the shows), sparing a lookup each. */
    suspend fun knowSeries(shows: List<MediaItem>) = mutex.withLock {
        shows.forEach { s -> if (s.kind == dev.nitrate.core.model.ItemKind.SERIES) seriesRatings[s.id] = TitleLock.ownRating(s) }
    }

    /** Whether [item] needs the parent PIN on this device now. An extra is asked with its title's [ownerRating]. */
    suspend fun isLocked(item: MediaItem, ownerRating: String? = null): Boolean {
        val settings = settings.first()
        if (!settings.on) return false
        if (unlocksState.value.covers(item, clock())) return false
        return TitleLock.isLocked(item, settings, scale(), unlocksState.value, clock(), seriesRating(item), ownerRating)
    }

    /**
     * [items] without the titles locked here (all of them while the lock is off or everything is
     * unlocked): what every list shows. Episodes' shows are looked up once each, together.
     */
    suspend fun shown(items: List<MediaItem>): List<MediaItem> = shown(items, unlocksState.value)

    /** [items] without anything the lock covers, unlocked for now or not: for what stays on show after the app is left. */
    suspend fun shownLocked(items: List<MediaItem>): List<MediaItem> = shown(items, Unlocks.NONE)

    private suspend fun shown(items: List<MediaItem>, unlocks: Unlocks): List<MediaItem> {
        val settings = settings.first()
        if (!settings.on || items.isEmpty()) return items
        val now = clock()
        if (unlocks.everything(now)) return items
        val scale = scale()
        val missing = mutex.withLock {
            items.filter { TitleLock.needsSeriesRating(it) && it.seriesId !in seriesRatings }.mapNotNull { it.seriesId }.distinct()
        }
        if (missing.isNotEmpty()) kotlinx.coroutines.coroutineScope {
            val found = missing.map { id -> async { id to runCatching { TitleLock.ownRating(server().getItem(id)) }.getOrNull() } }.map { it.await() }
            mutex.withLock { found.forEach { (id, rating) -> seriesRatings[id] = rating } }
        }
        val ratings = mutex.withLock { seriesRatings.toMap() }
        return items.filterNot { TitleLock.isLocked(it, settings, scale, unlocks, now, it.seriesId?.let(ratings::get)) }
    }

    /** "Rated 15" or "Not rated", for the PIN pad's heading. */
    suspend fun ratedLabel(item: MediaItem): String = TitleLock.ratedLabel(item, seriesRating(item)).string()

    suspend fun checkParent(pin: String): Boolean = profiles.checkParent(pin)

    /** Sets or changes the parent PIN; null removes it, and the lock with it (everything unlocked). */
    suspend fun setParentPin(pin: String?) {
        profiles.setParentPin(pin)
        if (pin == null) relock()
    }
    val tryAgainAt: Flow<Long> = profiles.tryAgainAt

    /** "Just this title": the title (an episode's whole show) until [relock]. */
    fun unlockTitle(item: MediaItem) { unlocksState.value = unlocksState.value.withTitle(item) }

    /** "Everything for 2 hours", and "Show locked titles". */
    fun unlockEverything() { unlocksState.value = unlocksState.value.withEverything(clock()) }

    /** Locks everything again: the device slept, the screensaver started, or the account changed. */
    fun relock() { unlocksState.value = Unlocks.NONE }

    /** Another account or server: its scale and shows are its own. */
    suspend fun forgetServer() {
        relock()
        mutex.withLock { scale = null; seriesRatings.clear() }
    }

    suspend fun setSettings(settings: TitleLockSettings) = profiles.setTitleLock(settings)

    // Asking for the PIN: each app shows [asking] (its PIN pad, then "Just this title" / "Everything for 2 hours").

    /** A locked title waiting for the parent PIN; [label] is "Rated 15" or "Not rated". */
    class Ask(val item: MediaItem, val label: String, internal val answer: kotlinx.coroutines.CompletableDeferred<Boolean>)

    enum class Unlock { TITLE, EVERYTHING }

    private val askingState = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> = askingState.asStateFlow()

    /**
     * True when [item] may play here: it isn't locked, or the parent PIN unlocked it just now. Every
     * play path asks this (the apps' play checks first, then the player itself as it loads).
     */
    suspend fun mayPlay(item: MediaItem, ownerRating: String? = null): Boolean {
        if (!isLocked(item, ownerRating)) return true
        val ask = Ask(item, ratedLabel(item), kotlinx.coroutines.CompletableDeferred())
        askingState.value?.answer?.complete(false)
        askingState.value = ask
        return try { ask.answer.await() } finally { askingState.compareAndSet(ask, null) }
    }

    /** The answer to [ask]: unlocked one way or the other (after the right PIN), or null for Back. */
    fun answer(ask: Ask, unlock: Unlock?) {
        when (unlock) {
            Unlock.TITLE -> unlockTitle(ask.item)
            Unlock.EVERYTHING -> unlockEverything()
            null -> {}
        }
        ask.answer.complete(unlock != null)
    }

    /**
     * The player's own check as it loads [itemId] (queues, Up Next, another app's Play on, SyncPlay
     * and Catch up all arrive here): [load] gives the item, else (offline, gone) it's taken as unrated.
     */
    suspend fun mayPlayId(itemId: String, load: suspend (String) -> MediaItem?): Boolean {
        if (!settings.first().on) return true
        val item = runCatching { load(itemId) }.getOrNull()
            ?: MediaItem(itemId, "", dev.nitrate.core.model.ItemKind.MOVIE)
        return mayPlay(item)
    }
}
