package dev.raven.android.viewmodel

import dev.raven.android.words.said
import dev.raven.core.words.words
import dev.raven.android.words.string
import dev.raven.core.words.Words
import dev.raven.core.words.code
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.MediaServer
import dev.raven.core.pages.PageComposer
import dev.raven.core.pages.PageLayout
import dev.raven.core.pages.RowEntry
import dev.raven.core.pages.RowSource
import dev.raven.core.pages.titleBySource
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RowsState {
    data object Loading : RowsState
    data class Loaded(val rows: List<MediaRow>) : RowsState
    data class Error(val message: String) : RowsState
}

/**
 * One page of rows (Home, a library's overview, or a custom page): the app's own rows and the
 * user's custom rows, in the user's order with their hidden rows left out. Also edits the layout.
 */
class RowsViewModel(
    /** What the layout is saved against: PageKeys.HOME, PageKeys.library(id) or PageKeys.custom(id). */
    val pageKey: String,
    private val loadBuiltIn: suspend () -> List<MediaRow>,
    private val store: DisplaySettingsStore,
    private val server: MediaServer,
    /** Fires when the server says something changed (new items, watch state); rows reload quietly. */
    private val changes: Flow<Unit> = emptyFlow(),
    /** A built-in row's look until the user picks one, as it changes (the phone Home's arrangement); rows are kept and cached as the server gave them. */
    defaults: Flow<(MediaRow) -> RowDisplay> = flowOf { it.defaultDisplay },
    /** Rows as last loaded, shown at once while fresh ones load. */
    private val cache: dev.raven.android.storage.DataCache? = null,
    /** The built-in rows as each arrives (instead of [loadBuiltIn]), so the page needn't wait for its slowest row. */
    private val loadProgress: (() -> kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress>)? = null,
    /**
     * As [loadProgress], told which built-in rows the page hides, so they're never queried (a
     * hidden row is off, not just out of sight); preferred over [loadProgress] when given.
     */
    private val loadProgressSkipping: ((Set<String>) -> kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress>)? = null,
) : ViewModel() {
    /** The app rows as last loaded, for their own titles ("Because you watched Dune") and looks. */
    private val appRows = mutableMapOf<String, MediaRow>()

    /** What this page's requests are put down to in the query analyzer. */
    private val origin = dev.raven.core.diagnostics.QueryLog.pageLabel(pageKey)
    private val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
    private val userId = server.userId
    private val _refreshing = MutableStateFlow(false)
    /** A reload is running (for a pull-to-refresh indicator). */
    val refreshing: StateFlow<Boolean> = _refreshing
    private val builtIn = MutableStateFlow<Result<List<MediaRow>>?>(null)
    private val custom = MutableStateFlow<Map<String, MediaRow>>(emptyMap())

    /** Titles of built-in rows seen so far, for the editor (empty rows aren't in [builtIn]). */
    private val knownTitles = mutableMapOf<String, Words>()

    val layout: StateFlow<PageLayout> = (userId?.let { store.layout(it, pageKey) } ?: flowOf(PageLayout()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, PageLayout())

    /** The looks chosen for rows, as saved. */
    val saved: StateFlow<Map<String, RowDisplay>> =
        (userId?.let(store::overrides) ?: emptyFlow())
            // Retired styles show as what replaced them; what's stored stays as it is until changed.
            .map { all -> all.mapValues { it.value.normalized() } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** A row's look being tried in Customize (a choice in focus, not made yet), by its key; never saved. */
    private val trying = MutableStateFlow<Map<String, RowDisplay>>(emptyMap())

    /** Each row's look as it's drawn: the one being tried, else the saved one. */
    val overrides: StateFlow<Map<String, RowDisplay>> =
        combine(saved, trying) { s, t -> if (t.isEmpty()) s else s + t }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Shows [row] as [display] without saving it; null: back as it was. */
    fun tryLook(row: MediaRow, display: RowDisplay?) { trying.value = if (display == null) emptyMap() else mapOf(row.key to display) }

    /** Shows every row on the page as [look] makes it, without saving; null: back as they were. */
    fun tryEveryRow(look: ((MediaRow) -> RowDisplay)?) {
        trying.value = if (look == null) emptyMap() else (state.value as? RowsState.Loaded)?.rows.orEmpty().associate { it.key to look(it) }
    }

    /** [row]'s look as the server or its own settings give it, before every row's or how Home opens has a say. */
    fun comesAs(row: MediaRow): RowDisplay =
        (builtIn.value?.getOrNull()?.firstOrNull { it.key == row.key } ?: custom.value.values.firstOrNull { it.key == row.key } ?: row).defaultDisplay

    /** The looks being tried were saved elsewhere (for every row): they go once the page shows the same, so no row flicks back. */
    fun settleTried() {
        if (tryingPlain.value) viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(SAVED_LOOK_MS) { everyRow.first { it == null } }
            tryingPlain.value = false
        }
        val tried = trying.value
        if (tried.isEmpty()) return
        viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(SAVED_LOOK_MS) {
                combine(saved, state) { s, now -> (now as? RowsState.Loaded)?.rows.orEmpty().filter { it.key in tried }.all { (s[it.key] ?: it.defaultDisplay) == tried[it.key] } }.first { it }
            }
            if (trying.value == tried) trying.value = emptyMap()
        }
    }

    /** Saves the look [look] makes of each row on this page as its own. */
    fun saveEveryRow(look: (MediaRow) -> RowDisplay) {
        val rows = (state.value as? RowsState.Loaded)?.rows.orEmpty()
        val (custom, app) = rows.partition { r -> entries.value.any { it.isCustom && it.rowKey == r.key } }
        val looks = custom.associate { it.key to look(it) }
        if (looks.isNotEmpty()) updateEntries { list -> list.map { e -> looks[e.rowKey]?.takeIf { e.isCustom }?.let { e.copy(display = it) } ?: e } }
        val user = userId ?: return
        viewModelScope.launch { app.forEach { store.save(user, it, look(it)) } }
        settleTried()
    }

    /** The look every row without its own has ("Use on every row"). */
    private val everyRow: Flow<RowDisplay?> = (userId?.let { u -> store.prefs(u).map { it.rowLook?.normalized() } } ?: flowOf(null)).distinctUntilChanged()

    /** Trying the rows without that look, each as it comes ([tryRowsAsTheyCome]). */
    private val tryingPlain = MutableStateFlow(false)

    /** Shows the rows without a look of their own as they come, without "Use on every row"'s; false: back as it was. */
    fun tryRowsAsTheyCome(on: Boolean) { tryingPlain.value = on }

    /** Every entry on the page, hidden ones included, in order: what the editor shows. */
    val entries: StateFlow<List<RowEntry>> = combine(layout, builtIn) { l, b -> PageComposer.entries(b?.getOrNull().orEmpty().map { it.key }, l) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * Watch states heard since the rows on screen were read, put on their cards at once (`RowMarks`) while
     * the page loads again: a press shows here before the server has saved it. [saved]: the server has it,
     * so rows read from now on have it too.
     */
    private class HeardMark(val state: dev.raven.core.model.UserState, val saved: Boolean, val atMs: Long)
    private val heardMarks = MutableStateFlow<Map<String, HeardMark>>(emptyMap())

    val state: StateFlow<RowsState> = combine(builtIn, entries, custom, combine(defaults, combine(everyRow, tryingPlain) { look, plain -> look.takeUnless { plain } }, ::Pair), heardMarks) { b, e, loaded, (look, every), heard ->
        // Custom rows with no look of their own take every row's too.
        val c = if (every == null) loaded else loaded.mapValues { (id, row) -> if (e.any { it.id == id && it.display != null }) row else row.copy(defaultDisplay = every) }
        when {
            b == null -> RowsState.Loading
            b.isFailure && c.isEmpty() -> RowsState.Error(b.exceptionOrNull()?.said() ?: words("rows_failed_to_load").string())
            else -> RowsState.Loaded(RowMarks.on(PageComposer.rows(e, b.getOrNull().orEmpty().map { it.copy(defaultDisplay = every ?: look(it).normalized()) }, c), heard.mapValues { it.value.state }))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RowsState.Loading)

    /** The built-in rows as last loaded whole (or kept from last time), and the server's change counters then. */
    private var lastRows: List<MediaRow>? = null
    private var stamps: String? = null

    /** Each custom row's change counters and source when it was loaded (`RowChanges.stampOf`). */
    private val customStamps = mutableMapOf<String, String>()
    private var lastToken: Pair<Long, String>? = null

    // One custom-row load at a time: opening a page starts two (the layout arriving, the first load),
    // and the second then keeps what the first just read instead of reading it again.
    private val customLock = kotlinx.coroutines.sync.Mutex()

    /** Last time's page has been read from the device (or there's none): custom rows wait for it, to know what they can keep. */
    private val cacheRead = kotlinx.coroutines.CompletableDeferred<Unit>()

    // (Declared before `init`, which already uses them.)
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun watchChanges() = viewModelScope.launch {
        // Changes close together reload once (a library scan's are let settle before they get here).
        // The server's counters read before a change are no use after it.
        changes.onEach { lastToken = null }.debounce(LIVE_REFRESH_DEBOUNCE_MS).collect { refresh(checked = true) }
    }

    /** The page's load under way; a newer one takes its place, so an answer from before a change never lands on top of one from after it. */
    private var loading: kotlinx.coroutines.Job? = null
    /** A load of every row was asked for and hasn't finished: whatever replaces it loads every row too. */
    private var wholeDue = false

    private fun loadInPlace(load: suspend () -> Unit) {
        loading?.cancel()
        loading = viewModelScope.launch {
            // What the server already had as this load began is in what it reads.
            val now = dev.raven.android.nowMs()
            val had = heardMarks.value.filterValues { it.saved || now - it.atMs > UNSAVED_MARK_MS }
            load()
            heardMarks.value = heardMarks.value.filter { (id, m) -> had[id] !== m }
        }
    }

    private fun hearMarks() = viewModelScope.launch {
        server.watchChanges().collect { e ->
            val now = dev.raven.android.nowMs()
            heardMarks.value += e.states.mapValues { HeardMark(it.value, e.reload, now) }
        }
    }

    init {
        // Last time's rows straight away (read first, so the load knows they're on screen); the
        // fresh page replaces them once it has arrived.
        viewModelScope.launch {
            runCatching { cache?.read(account, pageKey) }.getOrNull()?.let { cached ->
                if (builtIn.value == null && cached.builtIn.isNotEmpty()) builtIn.value = Result.success(cached.builtIn.map { it.copy(defaultDisplay = it.defaultDisplay.normalized()) })
                if (custom.value.isEmpty()) custom.value = cached.custom
                if (lastRows == null) { lastRows = cached.builtIn; stamps = cached.stamps; customStamps.putAll(cached.customStamps) }
            }
            // Titles per row: the server asks for the user's count from the first load on.
            runCatching { rowTitles().first() }.getOrNull()?.let { server.rowLimit = it }
            cacheRead.complete(Unit)
            refresh(checked = true)
        }
        watchChanges()
        hearMarks()
        // Titles per row changed: every row loaded again at the new length (none kept as unchanged).
        viewModelScope.launch {
            rowTitles().drop(1).collect { n ->
                server.rowLimit = n
                lastToken = null
                customStamps.clear()
                refresh()
                loadCustom(layout.value.entries.filter { it.isCustom })
            }
        }
        // A built-in row shown again (here, on another page or device, or by another display profile) was never
        // loaded while hidden: load the page now.
        userId?.let { id ->
            viewModelScope.launch {
                var hidden: Set<String>? = null
                store.layout(id, pageKey).map { l -> l.entries.filter { it.hidden && !it.isCustom }.map { it.rowKey }.toSet() }.distinctUntilChanged().collect { now ->
                    if (hidden.orEmpty().any { it !in now }) refresh(checked = true)
                    hidden = now
                }
            }
        }
        // Load custom rows whenever the page's custom entries change.
        viewModelScope.launch {
            layout.map { l -> l.entries.filter { it.isCustom } }.collect { loadCustom(it) }
        }
    }

    /** The built-in rows the saved layout hides (read from the store, not the not-yet-loaded [layout]). */
    private suspend fun hiddenBuiltIn(): Set<String> {
        val saved = userId?.let { runCatching { store.layout(it, pageKey).first() }.getOrNull() } ?: return emptySet()
        return saved.entries.filter { it.hidden && !it.isCustom }.map { it.rowKey }.toSet()
    }

    /** The user's Titles per row (`rows/RowTitles`), as it changes. */
    private fun rowTitles(): Flow<Int> =
        (userId?.let { id -> store.prefs(id).map { dev.raven.core.rows.RowTitles.of(it.rowTitles) } } ?: flowOf(dev.raven.core.rows.RowTitles.DEFAULT))
            .distinctUntilChanged()

    /** Loads the page again, every row (pull to refresh, a setting changed). */
    fun refresh() = refresh(checked = false)

    /**
     * Loads the page. [checked] (opening it, or the server saying something changed): first asks the
     * server what changed since the rows on screen were loaded (`MediaServer.changeCheck`, one tiny
     * request with the Companion), and keeps the rows nothing has changed for, only their watched
     * marks read afresh when the user's watch state changed (`RowChanges`).
     */
    private fun refresh(checked: Boolean) {
        if (!checked) wholeDue = true
        val skipping = loadProgressSkipping
        if (skipping != null) {
            loadInPlace {
                _refreshing.value = true
                val whole = wholeDue
                // Back from the player: what the playback did, not what was true before it.
                server.stopsSettled()
                val check = runCatching { dev.raven.core.diagnostics.withQueryOrigin(origin) { server.changeCheck(stamps) } }.getOrNull()
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                check?.let { checked(it.token) }
                val before = lastRows.orEmpty()
                val kept = if (whole || check == null || stamps == null) emptyList() else {
                    val keep = dev.raven.core.rows.RowChanges.keepable(before, check.changed, dev.raven.android.nowMs())
                    if (keep.isNotEmpty() && dev.raven.core.rows.ChangeArea.WATCH in check.changed)
                        dev.raven.core.diagnostics.withQueryOrigin(origin) { server.withFreshMarks(keep) } else keep
                }
                val keptKeys = kept.map { it.key }.toSet()
                load(check?.token) {
                    skipping(hiddenBuiltIn() + keptKeys).map { p ->
                        if (kept.isEmpty()) p else p.copy(rows = dev.raven.core.rows.RowChanges.merge(before, kept, p.rows), skipped = p.skipped - keptKeys)
                    }
                }
            }
            return
        }
        val progressive: (suspend () -> kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress>)? =
            loadProgress?.let { lp -> { lp.invoke() } }
        if (progressive != null) {
            loadInPlace {
                _refreshing.value = true
                server.stopsSettled()
                load(null, progressive)
            }
            return
        }
        refreshAll()
    }

    /** One load of the page's built-in rows as they arrive; [token] is saved with them once they're whole. */
    private suspend fun load(token: String?, progressive: suspend () -> kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress>) {
        var finished: List<MediaRow>? = null
        // Rows aren't shown one by one as they answer (the page would keep jumping): the
        // whole page swaps in at the end, or once at the patience mark if that's long.
        val reveal = dev.raven.core.rows.PageReveal
        var latest: dev.raven.core.rows.RowsProgress? = null
        var partialShown = false
        fun showPartial(p: dev.raven.core.rows.RowsProgress) {
            builtIn.value = Result.success(reveal.partial(builtIn.value?.getOrNull(), p))
            partialShown = true
        }
        val outcome = runCatching {
            kotlinx.coroutines.coroutineScope {
                val patience = launch {
                    kotlinx.coroutines.delay(reveal.patienceMs(builtIn.value?.getOrNull()))
                    latest?.let(::showPartial)
                }
                dev.raven.core.diagnostics.withQueryOrigin(origin) { progressive().collect { raw ->
                    val fresh = raw.rows.map { it.copy(defaultDisplay = it.defaultDisplay.normalized()) }
                    fresh.forEach { knownTitles[it.key] = it.title }
                    raw.skipped.forEach { (key, title) -> knownTitles.getOrPut(key) { title } }
                    val p = raw.copy(rows = fresh)
                    latest = p
                    when {
                        p.complete -> {
                            patience.cancel()
                            builtIn.value = Result.success(fresh)
                            finished = fresh
                        }
                        // Nothing had answered by the patience mark: show the first answer.
                        patience.isCompleted && !partialShown -> showPartial(p)
                    }
                } }
                patience.cancel()
            }
        }
        // Replaced by a newer load: that one shows the page.
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        // Keep showing old rows if a background refresh fails.
        outcome.exceptionOrNull()?.let { e -> if (builtIn.value?.isSuccess != true) builtIn.value = Result.failure(e) }
        loadCustom(layout.value.entries.filter { it.isCustom })
        val rows = finished
        _refreshing.value = false
        if (rows != null) { lastRows = rows; stamps = token; wholeDue = false }
        if (cache != null && rows != null) cache.write(account, pageKey, dev.raven.android.storage.CachedPage(rows, custom.value, token, customStamps.toMap()))
    }

    private fun refreshAll() {
        loadInPlace {
            _refreshing.value = true
            server.stopsSettled()
            val result = runCatching { dev.raven.core.diagnostics.withQueryOrigin(origin) { loadBuiltIn() }.map { it.copy(defaultDisplay = it.defaultDisplay.normalized()) } }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            result.getOrNull()?.forEach { knownTitles[it.key] = it.title }
            // Keep showing old rows if a background refresh fails.
            if (result.isSuccess || builtIn.value?.isSuccess != true) builtIn.value = result
            loadCustom(layout.value.entries.filter { it.isCustom })
            val rows = result.getOrNull()
            _refreshing.value = false
            if (cache != null && rows != null) cache.write(account, pageKey, dev.raven.android.storage.CachedPage(rows, custom.value, stamps, customStamps.toMap()))
        }
    }

    private fun checked(token: String) { lastToken = dev.raven.android.nowMs() to token }

    /** The server's change counters now (one tiny request, reused for a few seconds), or null without them. */
    private suspend fun tokenNow(): String? {
        lastToken?.takeIf { dev.raven.android.nowMs() - it.first < TOKEN_REUSE_MS }?.let { return it.second }
        return runCatching { dev.raven.core.diagnostics.withQueryOrigin(origin) { server.changeCheck(null) } }.getOrNull()?.token?.also(::checked)
    }

    private suspend fun loadCustom(all: List<RowEntry>) = customLock.withLock { cacheRead.await(); loadCustomNow(all) }

    private suspend fun loadCustomNow(all: List<RowEntry>) = coroutineScope {
        // A hidden custom row is off: never queried.
        val entries = all.filterNot { it.hidden }
        // Rows nothing has changed for since they were loaded are kept (`RowChanges.dependsOn`).
        val token = if (entries.isEmpty()) null else tokenNow()
        val before = custom.value
        val keep = if (token == null) emptySet() else entries.filter { e ->
            e.id in before && dev.raven.core.rows.RowChanges.keepCustom(e.source, customStamps[e.id], token)
        }.map { it.id }.toSet()
        // Their watched marks read afresh when watch state changed (one request for all of them).
        val kept = keep.takeIf { it.isNotEmpty() }?.let { ids ->
            val rows = ids.mapNotNull { id -> before[id]?.let { id to it } }
            val watchChanged = entries.filter { it.id in ids }.any { e ->
                customStamps[e.id]?.substringBefore('#')?.let { dev.raven.core.rows.ChangeArea.WATCH in dev.raven.core.rows.RowChanges.compare(it, token!!) } != false
            }
            if (!watchChanged) rows.toMap() else {
                val fresh = runCatching { dev.raven.core.diagnostics.withQueryOrigin(origin) { server.withFreshMarks(rows.map { it.second }) } }.getOrNull()
                if (fresh == null || fresh.size != rows.size) rows.toMap() else rows.map { it.first }.zip(fresh).toMap()
            }
        }.orEmpty()
        val loaded = entries.filter { it.id !in keep }.map { e ->
            async {
                val items = runCatching {
                    dev.raven.core.diagnostics.withQueryOrigin("$origin › ${titleOf(e).code()}") { when (val src = e.source) {
                        is RowSource.Query -> server.queryItems(src.query)
                        is RowSource.Collection -> server.collectionItems(src.id)
                        // Only the row's first page: a long playlist is never read whole for a row.
                        is RowSource.Playlist -> server.playlistRow(src.id, server.rowLimit)
                        is RowSource.BuiltIn -> emptyList()
                        // The app's own rows answer from Home's shared requests.
                        is RowSource.AppRow -> server.appRow(src.key, src.libraryId)?.also { appRows[e.id] = it }?.items.orEmpty()
                    } }
                }.getOrNull()
                val app = appRows[e.id]?.takeIf { e.source is RowSource.AppRow }
                val more = when (val src = e.source) {
                    is RowSource.Query -> server.moreOfQuery(src.query)
                    is RowSource.Playlist -> server.moreOfPlaylist(src.id)
                    else -> null
                } ?: app?.more
                items?.let { e.id to MediaRow(e.rowKey, e.title?.takeIf { it.isNotBlank() }?.let(Words::plain) ?: app?.title ?: defaultTitle(e), it, (e.display ?: app?.defaultDisplay ?: PageComposer.defaultDisplay(e.source)).normalized(), more, mixesNext = app?.mixesNext == true) }
            }
        }.awaitAll().filterNotNull().toMap()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (token != null) (kept.keys + loaded.keys).forEach { id -> entries.firstOrNull { it.id == id }?.let { customStamps[id] = dev.raven.core.rows.RowChanges.stampOf(it.source, token) } }
        // A kept row takes its entry's current title and look (only its cards were kept).
        val keptNow = kept.mapNotNull { (id, row) ->
            entries.firstOrNull { it.id == id }?.let { e -> id to row.copy(title = e.title?.takeIf { it.isNotBlank() }?.let(Words::plain) ?: row.title, defaultDisplay = (e.display ?: appRows[e.id]?.takeIf { e.source is RowSource.AppRow }?.defaultDisplay ?: PageComposer.defaultDisplay(e.source)).normalized()) }
        }.toMap()
        // Keep earlier results for rows that failed this time.
        custom.value = before.filterKeys { id -> entries.any { it.id == id } } + keptNow + loaded
    }

    /** What the editor calls a row. */
    fun titleOf(entry: RowEntry): Words = entry.titleBySource() ?: defaultTitle(entry)

    private fun defaultTitle(e: RowEntry): Words = when (val s = e.source) {
        is RowSource.BuiltIn -> knownTitles[s.key] ?: Words.plain(s.key.substringAfterLast('/').replace('_', ' ').replaceFirstChar(Char::uppercase))
        else -> e.copy(title = null).titleBySource() ?: Words.plain("")
    }

    /** Saves [display] as the row's own look; the job ends once it's stored. */
    fun save(row: MediaRow, display: RowDisplay): Job? {
        val user = userId ?: return null
        // Custom rows keep their display in the layout entry, so it travels with the row.
        val entry = entries.value.firstOrNull { it.isCustom && it.rowKey == row.key }
        val saving = if (entry != null) updateEntries { list -> list.map { if (it.id == entry.id) it.copy(display = display) else it } }
        else viewModelScope.launch { store.save(user, row, display) }
        // Being tried and now chosen: what's tried goes only once what's saved shows the same, so the row never flicks back.
        if (row.key in trying.value) viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(SAVED_LOOK_MS) {
                combine(saved, state) { s, now -> s[row.key] ?: (now as? RowsState.Loaded)?.rows?.firstOrNull { it.key == row.key }?.defaultDisplay }.first { it == display }
            }
            if (trying.value[row.key] == display) trying.value = emptyMap()
        }
        return saving
    }

    // ---- Editing ----

    fun updateEntries(change: (List<RowEntry>) -> List<RowEntry>): Job? {
        val user = userId ?: return null
        val appRows = builtIn.value?.getOrNull().orEmpty().map { it.key }
        // From the layout as it's stored then, so rows moved quickly one after the other all move.
        return viewModelScope.launch { store.updateLayout(user, pageKey) { PageLayout(change(PageComposer.entries(appRows, it))) } }
    }

    fun move(id: String, delta: Int) = updateEntries { PageComposer.move(it, id, delta) }
    fun arrange(ids: List<String>) = updateEntries { PageComposer.arrange(it, ids) }
    fun setHidden(id: String, hidden: Boolean) = updateEntries { list -> list.map { if (it.id == id) it.copy(hidden = hidden) else it } }
    fun rename(id: String, title: String?) = updateEntries { list -> list.map { if (it.id == id) it.copy(title = title?.takeIf(String::isNotBlank)) else it } }
    fun remove(id: String) = updateEntries { list -> list.filterNot { it.id == id && it.isCustom } }
    fun add(entry: RowEntry, atTop: Boolean = false) = updateEntries { if (atTop) listOf(entry) + it else it + entry }
    fun replace(entry: RowEntry) = updateEntries { list -> list.map { if (it.id == entry.id) entry else it } }

    /** Back to the app's own rows and order (custom rows are removed). */
    fun reset() {
        val user = userId ?: return
        viewModelScope.launch { store.saveLayout(user, pageKey, PageLayout()) }
    }

    /** Current rows once loaded, for one-off use. */
    suspend fun loadedRows(): List<MediaRow> = (state.first { it !is RowsState.Loading } as? RowsState.Loaded)?.rows.orEmpty()
}

private const val LIVE_REFRESH_DEBOUNCE_MS = 300L

/** The longest a look just chosen keeps showing before what was saved does. */
private const val SAVED_LOOK_MS = 2_000L

/** How long a press the server never said it saved keeps showing over what the server has. */
private const val UNSAVED_MARK_MS = 35_000L

/** How long the server's change counters, once asked, serve a page's custom rows without asking again. */
private const val TOKEN_REUSE_MS = 5_000L

/** How many titles a custom playlist row reads at first (more as it's scrolled, `RowMore`). */

/**
 * Home's rows for [RowsViewModel] (`loadProgressSkipping`): the page's hidden rows left out, and
 * the user's [playlists] under way among Continue Watching and Next Up (core `ContinueAndNext.withPlaylists`) with what their watchlists carry on with ([listCards]), read side by side with
 * the rest.
 */
fun homeRowsLoader(
    server: MediaServer,
    store: DisplaySettingsStore,
    playlists: dev.raven.android.playlists.PlaylistPlaying? = null,
    listCards: (suspend () -> List<dev.raven.core.model.MediaItem>)? = null,
    /** Told what's in the user's own row, with when each of their playlists was last played from (`WatchlistBook.lookForReturns`). */
    ownSeen: (suspend (List<dev.raven.core.model.MediaItem>, Map<String, Long>) -> Unit)? = null,
): (Set<String>) -> kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress> = { hidden ->
    kotlinx.coroutines.flow.channelFlow {
        val rows = dev.raven.core.rows.ContinueAndNext
        // Their row isn't loaded (hidden, or kept as it is): nothing to place them in.
        val wanted = playlists != null && rows.KEY !in hidden
        val lock = kotlinx.coroutines.sync.Mutex()
        var latest: dev.raven.core.rows.RowsProgress? = null
        var under: dev.raven.core.rows.PlaylistsUnderWay? = null
        var played = emptyMap<String, Long>()
        var done = !wanted
        val listed = listCards.takeIf { rows.KEY !in hidden }
        var onLists = emptyList<dev.raven.core.model.MediaItem>()
        var listsDone = listed == null
        suspend fun emitMerged() {
            val p = latest ?: return
            val merged = under?.let { rows.withPlaylists(p.rows, it, played, hidden, whole = p.complete) } ?: p.rows
            send(p.copy(rows = rows.withLists(merged, onLists, hidden, whole = p.complete && done), complete = p.complete && done && listsDone))
        }
        val job = if (wanted) launch {
            dev.raven.core.diagnostics.withQueryOrigin("Home › Playlists under way") {
                val found = runCatching { playlists!!.underWayOnHome() }.getOrNull()
                // Asked only when a playlist's next title is to go among the shows' next episodes.
                val dates = if (found?.places.orEmpty().any { !it.due && !rows.started(it.card) }) playlists!!.showsPlayed() else emptyMap()
                lock.withLock { under = found; played = dates; done = true; emitMerged() }
            }
        } else null
        val lists = if (listed != null) launch {
            dev.raven.core.diagnostics.withQueryOrigin("Home › Watchlists") {
                val found = try { listed() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
                lock.withLock { onLists = found; listsDone = true; emitMerged() }
            }
        } else null
        server.homeRowsProgress(hidden).collect { p -> lock.withLock { latest = p; emitMerged() } }
        job?.join()
        lists?.join()
        if (ownSeen != null && rows.KEY !in hidden) {
            val places = under?.places.orEmpty().filter { !it.due }.mapNotNull { p -> p.card.playlistId?.let { it to p.atMs } }.toMap()
            dev.raven.core.diagnostics.withQueryOrigin("Home › Watchlists") {
                try { ownSeen(latest?.rows?.firstOrNull { it.key == rows.KEY }?.items.orEmpty(), places) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
            }
        }
    }
}
