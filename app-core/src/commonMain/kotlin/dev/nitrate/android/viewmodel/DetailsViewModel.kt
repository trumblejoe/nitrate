package dev.nitrate.android.viewmodel

import dev.nitrate.android.words.string
import dev.nitrate.android.words.said
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nitrate.core.MediaServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind

@kotlinx.serialization.Serializable
data class DetailsState(
    val item: MediaItem? = null,
    val error: String? = null,
    val similar: List<MediaItem> = emptyList(),
    // A show's (and an episode's own show's): its seasons, the one chosen and that season's episodes.
    val seasons: List<MediaItem> = emptyList(),
    val selectedSeason: Int = 0,
    val episodes: List<MediaItem> = emptyList(),
    val nextUp: MediaItem? = null,
    /** What a collection (box set) holds. */
    val contents: List<MediaItem> = emptyList(),
    /** What the Companion adds about a collection: its missing titles, film series and orders. */
    val inCollection: dev.nitrate.core.collections.CollectionDetail? = null,
    /** An album's tracks. */
    val tracks: List<MediaItem> = emptyList(),
    /** An artist's albums. */
    val albums: List<MediaItem> = emptyList(),
    /** Trailers first, then behind the scenes, deleted scenes and other extras. */
    val extras: List<MediaItem> = emptyList(),
    /** A book's series, in reading order (more than just this book). */
    val issues: List<MediaItem> = emptyList(),
    /** A film's collection (a saga: films only, in release order, this one included); empty when it's in none. */
    val collection: List<MediaItem> = emptyList(),
    /** A show's (or an episode's own show's) episodes in viewing order, for the page's progress, specials and previous/next; empty until asked for. */
    @kotlinx.serialization.Transient val allEpisodes: List<MediaItem> = emptyList(),
    /** A show's next episode still to air ("Next: S3:E5 · Fri 12 Dec"). */
    @kotlinx.serialization.Transient val nextAiring: MediaItem? = null,
    /** Who is in each of the show's episodes, for "Cast so far" (asked only with spoilers hidden). */
    @kotlinx.serialization.Transient val episodePeople: Map<String, List<dev.nitrate.core.model.Person>> = emptyMap(),
    /** How often the user finished this film or episode on their own (the Companion's diary); null: not known. */
    @kotlinx.serialization.Transient val watches: dev.nitrate.core.diary.OwnWatches? = null,
    /** Why the last change didn't happen ("Could not mark it watched: …"); the marks stay as the server has them. Not kept. */
    @kotlinx.serialization.Transient val actionError: String? = null,
) {
    /** The seasons' counts brought in step with [allEpisodes] (after either changed): a double episode counts as two. */
    internal fun seasonsCounted() = copy(seasons = dev.nitrate.core.details.ShowPages.counted(seasons, allEpisodes))
}

class DetailsViewModel(
    private val repository: MediaServer,
    private val itemId: String,
    private val initialSeasonId: String?,
    /** What this page showed last time, shown at once while it reloads. */
    private val cache: dev.nitrate.android.storage.DataCache? = null,
    /**
     * Whether "More like this" shows (`DisplayPrefs.similar`): the server's similar-titles search is
     * one of the costliest things it's asked for, so it isn't asked when the section is off.
     */
    private val wantsSimilar: suspend () -> Boolean = { true },
    /** Whether the page shows a part (`DisplayPrefs.shows`): what a part needs is asked for only when it shows. */
    private val wants: suspend (dev.nitrate.core.details.DetailsPart) -> Boolean = { true },
    /** Whether spoilers are hidden (only then is each episode's cast asked for, for "Cast so far"). */
    private val spoilersHidden: suspend () -> Boolean = { false },
    /** The show's next episode where the page opens as its rewatch (from its episodes in watch order), for the season it opens on; null: the user's own. */
    private val opensOn: (List<MediaItem>) -> MediaItem? = { null },
) : ViewModel() {
    private val _state = MutableStateFlow(DetailsState())
    val state: StateFlow<DetailsState> = _state
    private val account = repository.currentAccountKey ?: "${repository.serverUrl}|${repository.userId}"
    private val key = "details/$itemId"
    private fun seasonKey(seasonId: String) = "$key/season/$seasonId"

    init {
        if (cache != null) viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            val cached = cache.read(account, key, DetailsState.serializer()) ?: return@launch
            // Only while nothing fresh has arrived.
            if (_state.value.item == null) _state.value = cached.copy(error = null)
        }
        load()
    }

    /** Loads everything the page shows (once on opening; coming back uses [refresh]). */
    fun load() {
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            val item = runCatching { repository.getItem(itemId) }
                .getOrElse { e -> val why = e.said() ?: words("rows_failed_to_load").string(); _state.update { it.copy(error = why) }; return@launch }
            _state.update { it.copy(item = item, error = null) }
            // Beside the rest, so nothing on the page waits for it.
            launch { loadWatches(item) }

            if (item.kind == ItemKind.SERIES) loadSeries(item.id)
            // An episode's page shows the rest of its season (and the show's other seasons) too.
            if (item.kind == ItemKind.EPISODE) item.seriesId?.let { loadSeries(it, item.seasonId) }
            if (item.kind == ItemKind.MOVIE) {
                // The same requests as the player's Next in collection, so the kept answers serve both.
                val sagas = runCatching { repository.sagasOf(item.id) }.getOrDefault(emptyList())
                val saga = if (sagas.isEmpty()) emptyList() else dev.nitrate.core.playback.NextInCollection.saga(item, sagas)
                _state.update { it.copy(collection = saga.takeIf { l -> l.size > 1 }.orEmpty()) }
            }
            if (item.kind == ItemKind.MUSIC_ALBUM) _state.update { it.copy(tracks = runCatching { repository.albumTracks(itemId) }.getOrDefault(emptyList())) }
            if (item.kind == ItemKind.MUSIC_ARTIST) _state.update { it.copy(albums = runCatching { repository.artistAlbums(itemId) }.getOrDefault(emptyList())) }
            if (item.kind == ItemKind.BOOK) {
                _state.update { it.copy(issues = runCatching { repository.seriesIssues(item) }.getOrDefault(emptyList()).takeIf { l -> l.size > 1 }.orEmpty()) }
            }
            if (item.kind == ItemKind.BOX_SET) {
                val asked = async { runCatching { repository.collectionDetail(itemId) } }
                val contents = runCatching { repository.collectionItems(itemId) }.getOrDefault(emptyList())
                // Couldn't be read this time: what the page showed last time stays.
                val detail = asked.await().getOrElse { _state.value.inCollection }
                _state.update { it.copy(contents = detail?.onto(contents) ?: contents, inCollection = detail) }
            }
            if (item.localTrailerCount + item.specialFeatureCount > 0) {
                _state.update { it.copy(extras = runCatching { repository.extras(itemId) }.getOrDefault(it.extras)) }
            }
            loadShowExtras(item)
            val similar = if (runCatching { wantsSimilar() }.getOrDefault(true)) runCatching { repository.similar(itemId) }.getOrDefault(emptyList()) else emptyList()
            _state.update { it.copy(similar = similar) }
            cache?.write(account, key, _state.value.copy(error = null), DetailsState.serializer())
        }
    }

    /**
     * Coming back to the page (from the player, after marking something watched): the title itself
     * and the watch marks of what the page shows, in two light requests; what the page holds (seasons,
     * episodes, collections, similar titles) stays as it was. Before the first load, a full [load].
     */
    fun refresh() {
        if (_state.value.item == null) { load(); return }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            // Back from the player: what the playback did, not what was true before it.
            repository.stopsSettled()
            val item = runCatching { repository.getItem(itemId) }.getOrNull() ?: return@launch
            val shown = _state.value
            val ids = (shown.episodes + shown.collection + shown.contents + shown.issues + shown.similar + shown.allEpisodes).map { it.id }.distinct()
            val states = if (ids.isEmpty()) emptyMap() else runCatching { repository.userStates(ids) }.getOrDefault(emptyMap())
            fun List<MediaItem>.fresh() = map { e -> states[e.id]?.let { e.copy(user = it) } ?: e }
            launch { loadWatches(item) }
            val detail = if (item.kind == ItemKind.BOX_SET) runCatching { repository.collectionDetail(itemId) }.getOrDefault(shown.inCollection) else null
            // A show's next episode may have moved on.
            val nextUp = if (item.kind == ItemKind.SERIES) dev.nitrate.core.playback.PlayTargets.nextOf(repository, item.id) ?: shown.nextUp else shown.nextUp
            _state.update {
                it.copy(
                    item = item, error = null, nextUp = nextUp,
                    episodes = it.episodes.fresh(), collection = it.collection.fresh(), contents = it.contents.fresh().let { l -> detail?.onto(l) ?: l }, inCollection = detail,
                    issues = it.issues.fresh(), similar = it.similar.fresh(), allEpisodes = it.allEpisodes.fresh(),
                ).seasonsCounted()
            }
            cache?.write(account, key, _state.value.copy(error = null), DetailsState.serializer())
        }
    }

    /** The diary's count for the page's "Watched twice" line, asked only when it shows. */
    private suspend fun loadWatches(item: MediaItem) {
        if (item.kind != ItemKind.MOVIE && item.kind != ItemKind.EPISODE) return
        if (!runCatching { wants(dev.nitrate.core.details.DetailsPart.HISTORY) }.getOrDefault(true)) return
        val watches = runCatching { repository.ownWatches(item.id) }.getOrNull() ?: return
        _state.update { it.copy(watches = watches) }
    }

    /**
     * What the show's and episode's extra parts need, each only when it shows: the show's episodes in
     * viewing order (progress, time left, specials in their season, previous/next, cast so far), the
     * next episode to air, and who is in each episode (cast so far, with spoilers hidden).
     */
    /**
     * Asks for what a part turned on since the page loaded needs (the page calls this as the
     * display settings change); what's already here isn't asked again.
     */
    fun partsChanged() {
        val item = _state.value.item ?: return
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            if (_state.value.watches == null) launch { loadWatches(item) }
            loadShowExtras(item)
        }
    }

    private suspend fun loadShowExtras(item: MediaItem) {
        if (item.kind != ItemKind.SERIES && item.kind != ItemKind.EPISODE) return
        val series = if (item.kind == ItemKind.SERIES) item.id else item.seriesId ?: return
        suspend fun on(part: dev.nitrate.core.details.DetailsPart) = runCatching { wants(part) }.getOrDefault(true)
        val castSoFar = item.kind == ItemKind.SERIES && on(dev.nitrate.core.details.DetailsPart.CAST_SO_FAR) && runCatching { spoilersHidden() }.getOrDefault(false)
        val needsAll = if (item.kind == ItemKind.SERIES) on(dev.nitrate.core.details.DetailsPart.PROGRESS) || on(dev.nitrate.core.details.DetailsPart.TIME_LEFT) || on(dev.nitrate.core.details.DetailsPart.SPECIALS) || on(dev.nitrate.core.details.DetailsPart.HISTORY) || castSoFar else on(dev.nitrate.core.details.DetailsPart.NEIGHBOURS)
        if (needsAll && _state.value.allEpisodes.isEmpty()) {
            val all = runCatching { dev.nitrate.core.episodes.UpNext.inOrder(repository.allEpisodes(series)) }.getOrNull()
            if (all != null) _state.update { it.copy(allEpisodes = all).seasonsCounted() }
        }
        if (item.kind == ItemKind.SERIES && item.airing?.ended != true && _state.value.nextAiring == null && on(dev.nitrate.core.details.DetailsPart.AIRING)) {
            _state.update { it.copy(nextAiring = runCatching { repository.nextAiring(series) }.getOrNull()) }
        }
        if (castSoFar && _state.value.episodePeople.isEmpty()) _state.update { it.copy(episodePeople = runCatching { repository.episodePeople(series) }.getOrDefault(emptyMap())) }
    }

    /** Tracks like this album or artist, for "Instant mix". */
    suspend fun instantMix(): List<MediaItem> = runCatching { repository.instantMix(itemId) }.getOrDefault(emptyList())

    /** Takes [member] out of this collection. */
    fun removeFromCollection(member: MediaItem) {
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            runCatching { repository.removeFromCollection(itemId, listOf(member.id)) }
                .onSuccess { _state.update { s -> s.copy(contents = s.contents.filterNot { it.id == member.id }) } }
                .onFailure { e -> val why = e.said() ?: words("details_collection_remove_failed").string(); _state.update { it.copy(error = why) } }
        }
    }

    /** The show these seasons and episodes belong to: the page's own item, or an episode's show. */
    private var seriesId: String = itemId

    private suspend fun loadSeries(series: String, ownSeason: String? = null) {
        seriesId = series
        // Specials after the numbered seasons; the page opens on the season holding the next episode in watch order (a placed special: the season it airs in).
        val seasons = dev.nitrate.core.details.ShowPages.specialsLast(runCatching { repository.seasons(series) }.getOrDefault(emptyList()))
        // A show's page reads its episodes once, for the next one and for the seasons' counts together.
        val all = if (ownSeason == null) runCatching { repository.allEpisodes(series) }.getOrDefault(emptyList()) else emptyList()
        val nextUp = if (ownSeason == null) dev.nitrate.core.playback.PlayTargets.nextOf(repository, series, all) else null
        val opening = (if (ownSeason == null) opensOn(dev.nitrate.core.episodes.UpNext.inOrder(all)) else null) ?: nextUp
        val current = _state.value
        // Keep the user's season on reload; otherwise open on the episode's own, the requested or the next-up season.
        val seasonIndex = when {
            current.seasons.isNotEmpty() -> current.selectedSeason
            ownSeason != null -> seasons.indexOfFirst { it.id == ownSeason }
            initialSeasonId != null -> seasons.indexOfFirst { it.id == initialSeasonId }
            opening != null -> dev.nitrate.core.details.ShowPages.seasonIndexOf(seasons, opening)
            else -> 0
        }.coerceIn(0, (seasons.size - 1).coerceAtLeast(0))
        _state.update { it.copy(
            seasons = seasons, nextUp = nextUp, selectedSeason = seasonIndex,
            allEpisodes = if (all.isEmpty()) it.allEpisodes else dev.nitrate.core.episodes.UpNext.inOrder(all),
        ).seasonsCounted() }
        loadEpisodes(seasonIndex)
    }

    fun selectSeason(index: Int) {
        if (index == _state.value.selectedSeason && _state.value.episodes.isNotEmpty()) return
        _state.update { it.copy(selectedSeason = index, episodes = emptyList()) }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            // That season's episodes as last seen, while they reload.
            val season = _state.value.seasons.getOrNull(index)
            if (cache != null && season != null) {
                val cached = cache.read(account, seasonKey(season.id), kotlinx.serialization.builtins.ListSerializer(MediaItem.serializer()))
                if (cached != null && _state.value.selectedSeason == index && _state.value.episodes.isEmpty()) _state.update { it.copy(episodes = cached) }
            }
            loadEpisodes(index)
        }
    }

    private suspend fun loadEpisodes(index: Int) {
        val season = _state.value.seasons.getOrNull(index) ?: return
        val episodes = runCatching { repository.episodes(seriesId, season.id) }.getOrNull() ?: return
        if (_state.value.selectedSeason == index) _state.update { it.copy(episodes = episodes) }
        cache?.write(account, seasonKey(season.id), episodes, kotlinx.serialization.builtins.ListSerializer(MediaItem.serializer()))
    }

    /**
     * Watched/Unwatched shows at once (the title, and the episodes on show when it's a show or a season; a
     * season's page marks its season, not the whole show),
     * while the server does it. Once it's saved the page is read again; taken to be saved a moment later
     * (the Companion's queue), what's shown stays. Not done: the page shows what the server has, and why.
     */
    fun togglePlayed() {
        val item = _state.value.marks(initialSeasonId != null) ?: return
        val played = !item.user.played
        val now = dev.nitrate.android.nowMs()
        fun inside(e: MediaItem) = e.id == item.id || e.seriesId == item.id || e.seasonId == item.id
        // A show's or season's parts as this page has them: shown changed at once, and read back once saved.
        val container = item.kind == dev.nitrate.core.model.ItemKind.SERIES || item.kind == dev.nitrate.core.model.ItemKind.SEASON
        val parts = if (!container) emptyMap() else (_state.value.episodes + _state.value.contents).filter { it.id != item.id && inside(it) }.associate { it.id to it.user }
        _state.update { s ->
            s.copy(
                actionError = null,
                item = s.item?.let { if (it.id == item.id) it.copy(user = item.user.marked(played, now)) else it },
                seasons = s.seasons.map { if (it.id == item.id) it.copy(user = item.user.marked(played, now)) else it },
                episodes = s.episodes.map { e -> if (inside(e)) e.copy(user = e.user.marked(played, now)) else e },
                contents = s.contents.map { e -> if (inside(e)) e.copy(user = e.user.marked(played, now)) else e },
                allEpisodes = s.allEpisodes.map { e -> if (inside(e)) e.copy(user = e.user.marked(played, now)) else e },
            ).seasonsCounted()
        }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            val saved = runCatching { if (container) repository.setPlayed(item.id, played, item.user, parts.ifEmpty { mapOf(item.id to item.user) }) else repository.setPlayed(item.id, played, item.user) }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                val why = e.said() ?: words("server_no_response").string()
                val said = (if (played) words("details_mark_watched_failed", why) else words("details_mark_unwatched_failed", why)).string()
                _state.update { it.copy(actionError = said) }
            }.getOrNull()
            if (saved != false) refresh()
        }
    }

    /**
     * Watched/Unwatched in the show's rewatch ([mark] saves it, `PlaylistPlaying.markInRewatch`): the user's own
     * marks stay as they are. Not done: the page says why.
     */
    fun toggleInRewatch(played: Boolean, mark: suspend (item: MediaItem, watched: Boolean) -> Unit) {
        val item = _state.value.marks(initialSeasonId != null) ?: return
        _state.update { it.copy(actionError = null) }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            runCatching { mark(item, !played) }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                val why = e.said() ?: words("server_no_response").string()
                val said = (if (played) words("details_mark_unwatched_failed", why) else words("details_mark_watched_failed", why)).string()
                _state.update { it.copy(actionError = said) }
            }
        }
    }

    fun toggleFavorite() = mutate(if (_state.value.item?.user?.isFavorite == true) words("details_unfavourite_failed") else words("details_favourite_failed")) { item ->
        repository.setFavorite(item.id, item.user.isFavorite.not())
    }

    /**
     * Asks the server for a change, then shows what the server has: nothing on screen changes
     * until it has (never a mark that didn't happen). A refusal or no answer says why ([failed]: …).
     */
    private fun mutate(failed: Words, action: suspend (MediaItem) -> Unit) {
        val item = _state.value.item ?: return
        _state.update { it.copy(actionError = null) }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Details")) {
            runCatching { action(item) }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                val said = words("details_action_failed_why", failed, e.said() ?: words("server_no_response").string()).string()
                _state.update { it.copy(actionError = said) }
            }
            refresh()
        }
    }
}

