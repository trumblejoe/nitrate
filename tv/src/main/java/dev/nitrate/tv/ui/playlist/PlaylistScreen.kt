package dev.nitrate.tv.ui.playlist

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.partners.spoilerBlur
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.android.playlists.PlaylistPlaying
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.playlists.PlaylistPlaces
import dev.nitrate.core.playlists.PlaylistRuns
import dev.nitrate.tv.ui.components.Backdrop
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.TitleOrLogo
import dev.nitrate.tv.ui.components.onPlayKey
import dev.nitrate.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val PagePadding = 58.dp

/** Where a playlist is pinned: [onHome] as a section of Home, [inMenu] as a menu stop; the setters save it. */
class PlaylistPinning(
    val onHome: Boolean,
    val inMenu: Boolean,
    val setHome: (id: String, name: String, on: Boolean) -> Unit,
    val setMenu: (id: String, name: String, on: Boolean) -> Unit,
)

/**
 * A playlist's page. A video playlist plays as itself, in its own order: how much is watched, Continue
 * from where it was left (Jellyfin's play dates, any app), Play from the start, the entry you're up to
 * marked NEXT; holding OK on an entry offers playing from there, opening it and marking watched up to
 * it or unwatched from it on. A music playlist plays as a queue.
 */
@Composable
fun PlaylistScreen(
    repository: MediaServer,
    @Suppress("UNUSED_PARAMETER") settings: DisplaySettingsStore,
    playlistId: String,
    /** Play [items] in order, starting with the first. */
    onPlayQueue: (items: List<MediaItem>) -> Unit,
    onOpen: (MediaItem) -> Unit,
    /** Leaves the page after the playlist was deleted. */
    onDeleted: () -> Unit = {},
    /** In story order: carries on from [next]. Null: no story-order switch. */
    onContinue: ((playlist: MediaItem, next: MediaItem, rest: List<MediaItem>) -> Unit)? = null,
    /** Marks the playlist in story order, or not. */
    onCatchUp: ((playlist: MediaItem, next: MediaItem) -> Unit)? = null,
    onStoryOrder: ((playlistId: String, on: Boolean) -> Unit)? = null,
    /** Keeps the playlist out of the Playlists page's stacks, or not. */
    onApart: ((playlistId: String, on: Boolean) -> Unit)? = null,
    /** Leaves watched titles out of every video playlist's page, or not (`DisplayPrefs.hideWatchedInPlaylists`). */
    onHideWatched: ((Boolean) -> Unit)? = null,
    /**
     * A video playlist: plays [item] as part of it, so it carries on in the playlist's order (Up Next,
     * Continue Watching, Home) from where it's left; resuming, not from the top. Null: played as a queue.
     */
    onPlayFrom: ((playlist: MediaItem, item: MediaItem) -> Unit)? = null,
    /** Everything in a video playlist (whole shows as their episodes), for where the user is and marking watched. */
    playlists: PlaylistPlaying? = null,
    /** Shown at the top (Home's label, when the playlist is pinned there as a section of Home). */
    header: (@Composable () -> Unit)? = null,
    /** Pinned to Home as a section / in the menu (`DisplayPrefs.homePlaylists`/`menuPlaylists`), and changing that. Null: not offered. */
    pinning: PlaylistPinning? = null,
    /** Opens at this title's entry (a "Continue your playlists" card): scrolled to and focused. Null: the page's first button. */
    focusOn: String? = null,
) {
    val id = PlaylistRuns.playlist(playlistId)
    // At the user's own pace, or on its broadcast schedule, each with a record of its own: a card says which,
    // else the one watched last; the page's switch changes it.
    val known = playlists?.recordsNow?.collectAsState()?.value
    var chosenRun by androidx.compose.runtime.saveable.rememberSaveable(playlistId) { mutableStateOf(playlistId.takeIf { focusOn != null || PlaylistRuns.isBroadcast(it) }) }
    val run = remember(known, chosenRun, id) { (chosenRun ?: playlists?.currentRun(id) ?: id).takeIf { it == id || playlists?.followedFrom(it) != null } ?: id }
    var refresh by remember { mutableStateOf(0) }
    // Kept while the page is in the back stack: coming back shows it at once, then refreshes quietly.
    var playlist by dev.nitrate.tv.ui.components.retained<MediaItem?>("playlist/$id") { null }
    var items by dev.nitrate.tv.ui.components.retained<List<MediaItem>?>("playlist-items/$id") { null }
    var entries by dev.nitrate.tv.ui.components.retained<List<MediaItem>?>("playlist-entries/$run") { null }
    LaunchedEffect(id, run, refresh) {
        runCatching { repository.getItem(id) }.getOrNull()?.let { playlist = it }
        items = runCatching { repository.playlistItems(id) }.getOrElse { items ?: emptyList() }
        if (playlists != null && items.orEmpty().any { it.mediaKind != MediaKind.AUDIO }) {
            if (entries == null) entries = playlists.cached(run)
            entries = runCatching { playlists.entries(run, fresherThanMs = if (refresh > 0) 0 else PlaylistPlaying.KEEP_MS) }.getOrNull() ?: entries
        }
    }
    var editing by remember { mutableStateOf(false) }
    var entryActions by remember { mutableStateOf<Int?>(null) }
    var entryMenu by remember { mutableStateOf<MediaItem?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    val playFocus = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current

    val listed = items
    val pl = playlist
    if (pl == null || listed == null) {
        dev.nitrate.tv.ui.components.ListPlaceholder()
        return
    }
    // A video playlist plays as itself: from where it was left, carrying on in its order.
    val video = onPlayFrom != null && listed.any { it.mediaKind != MediaKind.AUDIO }
    // The playlist as what's played from it says it: which of the two ways it's watched.
    val sitting = pl.copy(id = run)
    // Watched in a group: its marks say what's watched and what's next; else the playlist's own record.
    val group = dev.nitrate.tv.ui.partners.groupWatching(id).takeIf { video }
    val viewing = dev.nitrate.tv.ui.partners.LocalViewing.current
    val marked = (entries ?: listed).let { if (group != null) dev.nitrate.core.partners.GroupMarks.playlistAsGroupSees(group, it) else it }
    val reader = dev.nitrate.android.playlists.followPauses(playlists, fresh = true, group = group)
    // On its broadcast schedule (the user's, or the group's): in the order titles come round, its dates saying
    // what's next. Put in order as the playlist itself is.
    val pace = reader.pace(run, marked.takeIf { video && entries != null }, group)
    val all = pace?.entries ?: marked
    val list = pace?.entries?.takeIf { !editing } ?: listed
    // Spoilers by everything the user has seen (their own marks too); then ticked by the playlist's own record.
    val shownList = dev.nitrate.tv.ui.partners.spoilerSafe(list).let { safe -> if (video && entries != null) PlaylistPlaces.asListed(safe, all) else safe }
    // Watched ones left out where asked (never while editing: moving needs every entry), each keeping its number.
    val hideWatched = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.hideWatchedInPlaylists && video && entries != null && !editing
    val shownEntries = PlaylistPlaces.shown(shownList, hideWatched)
    // Opened at a title (a "Continue your playlists" card): its entry, once the playlist's run is known
    // (an episode of a show put in whole is found through it).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val target = focusOn?.let { PlaylistPlaces.pageIndexOf(list, all, it) }?.takeIf { at -> shownEntries.any { it.index == at } } ?: -1
    val targetFocus = remember { FocusRequester() }
    var placed by remember { mutableStateOf(false) }
    // In a look, the header is the list's first item: an entry's place is one further on.
    val lookShift = if (dev.nitrate.core.details.LookPages.draws(dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.detailsStyle, dev.nitrate.core.details.LookPage.PLAYLIST)) 1 else 0
    LaunchedEffect(target, entries != null) {
        if (placed) return@LaunchedEffect
        when {
            focusOn == null -> { runCatching { playFocus.requestFocus() }; placed = true }
            target >= 0 -> {
                listState.scrollToItem(shownEntries.indexOfFirst { it.index == target } + lookShift)
                // Asked over the next frames until the entry is laid out and takes it; else the page's first button.
                var took = false
                for (frame in 0 until 20) {
                    androidx.compose.runtime.withFrameNanos { }
                    took = runCatching { targetFocus.requestFocus() }.getOrDefault(false)
                    if (took) break
                }
                if (!took) runCatching { playFocus.requestFocus() }
                placed = true
            }
            // Not in it (any more): the page's first button.
            entries != null || !video -> { runCatching { playFocus.requestFocus() }; placed = true }
        }
    }
    // The entry in focus (its place in the playlist), until the header takes focus. Marked watched while watched
    // ones are left out, it goes: focus moves to the one now in its place, else the page's first button.
    var entryInFocus by remember { mutableStateOf<Int?>(null) }
    val keepFocus = remember { FocusRequester() }
    val keepAt = entryInFocus?.let { at -> if (shownEntries.any { it.index == at }) null else (shownEntries.firstOrNull { it.index > at } ?: shownEntries.lastOrNull())?.index }
    LaunchedEffect(shownEntries.map { it.index }) {
        val at = entryInFocus ?: return@LaunchedEffect
        if (shownEntries.any { it.index == at }) return@LaunchedEffect
        if (keepAt != null) {
            listState.scrollToItem((shownEntries.indexOfFirst { it.index == keepAt } + lookShift - 1).coerceAtLeast(0))
            for (frame in 0 until 20) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { keepFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            }
        }
        listState.scrollToItem(0)
        androidx.compose.runtime.withFrameNanos { }
        runCatching { playFocus.requestFocus() }
    }
    val entryFocus: (Int) -> Modifier = { index ->
        Modifier.onFocusChanged { if (it.hasFocus) entryInFocus = index }
            .then(if (index == target) Modifier.focusRequester(targetFocus) else Modifier)
            .then(if (index == keepAt) Modifier.focusRequester(keepFocus) else Modifier)
    }
    val hiddenFact = (shownList.size - shownEntries.size).takeIf { it > 0 }?.let { stringResource(R.string.playlist_screen_hidden, it) }
    val status = if (video) PlaylistPlaces.progress(all) else null
    // Just reset: Continue has gone, so focus goes to the page's first button, Play from the start.
    var wasReset by remember { mutableStateOf(false) }
    LaunchedEffect(wasReset, PlaylistPlaces.started(all)) {
        if (!wasReset || PlaylistPlaces.started(all)) return@LaunchedEffect
        listState.scrollToItem(0)
        for (frame in 0 until 20) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { playFocus.requestFocus() }.getOrDefault(false)) break
        }
        wasReset = false
    }
    val runPill: @Composable () -> Unit = { if (video && group == null && playlists?.followedFrom(id) != null) RunPill(run) { chosenRun = it } }
    // Recommended and the breaks the Watch Order Playlists plugin puts in (core `PlaylistGuide`); one counting down stands in Continue's place.
    val pauses = reader.of(run, all.takeIf { video && entries != null }, group)
    val recommended = reader.recommended(id)
    val missing = reader.missing(id)
    val tvContainer = dev.nitrate.tv.ui.pages.LocalTvContainer.current
    val schedules = tvContainer?.companion?.collectAsState()?.value?.features?.contains(dev.nitrate.core.playlists.BroadcastSchedule.FEATURE) == true
    var comingShown by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf(false) }
    // Nothing due: when the next one is, in Continue's place, opening the coming weeks.
    val waits = pace != null && !pace.isDue
    val paceLine = pace?.line?.text()
    var breakShown by remember { mutableStateOf<dev.nitrate.core.playlists.PlaylistBreak?>(null) }
    val breakRow: @Composable (Int) -> Unit = { index ->
        pauses.guide?.breaks?.firstOrNull { b -> list.indexOfLast { it.id == b.afterId } == index }?.let { b ->
            BreakRow(b, pauses.line(b).text(), isNow = pauses.now?.pause?.id == b.id) { breakShown = b }
        }
    }
    val placeAt = if (video) PlaylistPlaces.lastPlayed(all) else null
    val next = if (video) PlaylistPlaces.nextUp(all) else null
    // The playlist's own entry holding what's next (a whole show or season stands for its episodes).
    val nextEntry = next?.let { n -> list.indexOfFirst { it.id == n.id || it.id == n.seriesId || it.id == n.seasonId } }?.takeIf { it >= 0 }
    val prefsNow = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val inOrder = pl.id in prefsNow.recapPlaylists

    val shown = dev.nitrate.tv.ui.partners.spoilerSafe(focused ?: pl)
    // A look other than Classic draws the page as a title's is drawn (core `LookPages`).
    val look = prefsNow.detailsStyle.takeIf { dev.nitrate.core.details.LookPages.draws(it, dev.nitrate.core.details.LookPage.PLAYLIST) }?.let(dev.nitrate.core.details.LookPages::forList)
    if (look != null) {
        val canContinue = video && next != null && (pace != null || placeAt != null || next.id != all.firstOrNull()?.id)
        val storyNext = list.firstOrNull { !it.user.played }
        val storyContinue = !video && inOrder && storyNext != null && storyNext != list.first() && onContinue != null
        val runtime = all.sumOf { it.runtimeMs ?: 0L }
        PlaylistLook(
            look, pl, art = dev.nitrate.core.details.LookPages.listArt(pl, list, next) { repository.backdropUrl(it) != null },
            poster = dev.nitrate.core.details.LookPages.listPoster(pl, list, next),
            repository = repository, listState = listState, header = header,
            facts = listOfNotNull(pluralStringResource(R.plurals.playlist_screen_items, all.size, all.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }, hiddenFact).joinToString("  ·  "),
            status = status,
            recommended = recommended,
            missing = missing,
            onBreak = pauses.now != null || waits,
            runPill = runPill,
            line = paceLine?.takeIf { !waits }?.let { it to { comingShown = true } },
            restToo = pace == null,
            main = when {
                waits -> paceLine!! to { comingShown = true }
                pauses.now != null -> pauses.nowLine!!.text() to { breakShown = pauses.now!!.pause }
                canContinue -> stringResource(R.string.playlist_screen_continue, dev.nitrate.core.recap.CatchUps.label(next!!).text()) to { onPlayFrom!!(sitting, next) }
                storyContinue -> stringResource(R.string.playlist_screen_continue, dev.nitrate.core.recap.CatchUps.label(storyNext!!).text()) to { onContinue!!(sitting, storyNext, list.dropWhile { it.id != storyNext.id }) }
                else -> null
            },
            playAll = (if (video) stringResource(R.string.playlist_screen_play_from_start) else stringResource(R.string.playlist_screen_play_all)) to { if (list.isNotEmpty()) { if (video) onPlayFrom!!(sitting, list.first()) else onPlayQueue(list) } },
            onShuffle = { if (list.isNotEmpty()) onPlayQueue(list.shuffled()) },
            onMore = { more = true },
            editing = editing, onDoneEditing = { editing = false },
            playFocus = playFocus,
            onHeaderFocus = { entryInFocus = null },
        ) {
            items(shownEntries, key = { (i, it) -> it.playlistEntryId ?: "$i-${it.id}" }) { (index, item) ->
                val itemVideo = item.mediaKind != MediaKind.AUDIO
                Column(Modifier.padding(horizontal = PagePadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlaylistEntry(
                        index = index, item = item, isNext = index == nextEntry && pauses.now == null, airs = pace?.schedule?.dayOf(item.id), repository = repository,
                        onClick = {
                            when {
                                editing -> entryActions = index
                                video && itemVideo -> onPlayFrom!!(sitting, item)
                                else -> onPlayQueue(list.drop(index))
                            }
                        },
                        onLongClick = {
                            when {
                                editing -> entryActions = index
                                video && itemVideo -> entryMenu = item
                                else -> onOpen(item.copy(playlistId = run))
                            }
                        },
                        modifier = entryFocus(index),
                    )
                    breakRow(index)
                }
            }
        }
    } else Box(Modifier.fillMaxSize()) {
        Backdrop(repository.backdropUrl(shown) ?: list.firstNotNullOfOrNull(repository::backdropUrl), Modifier.fillMaxSize())
        // Title theme: the cutout of the entry in focus, else of what's NEXT, standing beside the header.
        val themed = (focused ?: next)?.takeIf { it.kind in dev.nitrate.core.themes.TitleThemes.WITH_ART && dev.nitrate.core.themes.TitleThemes.on(prefsNow, dev.nitrate.core.pages.PageKeys.PLAYLISTS) }
        if (themed != null) androidx.compose.runtime.key(dev.nitrate.core.themes.themeOwnerId(themed)) {
            val owner = dev.nitrate.core.themes.themeOwnerId(themed)
            repository.clearArtUrl(themed)?.let { cutout ->
                val treatment = dev.nitrate.showviews.look.rememberTitleTreatment(dev.nitrate.tv.ui.pages.LocalTvContainer.current?.titleThemes, owner, owner)
                dev.nitrate.showviews.look.TitleCutout(
                    cutout, dev.nitrate.tv.ui.effects.rememberArtColor(repository.backdropUrl(shown)),
                    Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = PagePadding).fillMaxWidth(0.38f).height(300.dp),
                    treatment = treatment, still = dev.nitrate.core.themes.TitleThemes.still(prefsNow),
                )
            }
        }

        Column(Modifier.fillMaxSize()) {
            header?.invoke()
            // Large header for whatever is focused: the playlist itself until the list takes focus.
            Column(
                Modifier.padding(start = PagePadding, end = PagePadding, top = 40.dp).fillMaxWidth(0.55f).height(230.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                TitleOrLogo(shown, repository.logoUrl(shown))
                // Group or Individual: the playlist's pill (in one of the user's groups), always there to switch.
                // While its broadcast schedule is followed, Individual is one of two: that, or the user's own pace.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    dev.nitrate.tv.ui.partners.ViewingPill(pl)
                    runPill()
                }
                if (shown.id == pl.id) {
                    GuidePills(recommended, missing)
                    val runtime = all.sumOf { it.runtimeMs ?: 0L }
                    Text(
                        listOfNotNull(pluralStringResource(R.plurals.playlist_screen_items, all.size, all.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }, hiddenFact).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    status?.takeIf { it.total > 0 }?.let { dev.nitrate.tv.ui.details.WatchedBar(it.share, it.line.text()) }
                } else {
                    shown.episodeLabel?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    ItemMetaLine(shown)
                    shown.overview?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(
                Modifier.padding(start = PagePadding, end = PagePadding, top = 20.dp, bottom = 12.dp).onFocusChanged { if (it.hasFocus) entryInFocus = null },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // As on a details page: one primary button, a second way to play, then round Shuffle and
                // More (editing, renaming, deleting, story order), the focused one's name under the row.
                // Continue from where it was left (or the first one under way), when that isn't the very start.
                val canContinue = video && next != null && (pace != null || placeAt != null || next.id != all.firstOrNull()?.id)
                // Story order (not a video playlist played as itself): carry on from the first unwatched, with a recap after a break.
                val storyNext = list.firstOrNull { !it.user.played }
                val storyContinue = !video && inOrder && storyNext != null && storyNext != list.first() && onContinue != null
                if (waits) {
                    Button(onClick = { comingShown = true }, modifier = Modifier.focusRequester(playFocus)) { Text(paceLine!!) }
                } else if (pauses.now != null) {
                    Button(onClick = { breakShown = pauses.now!!.pause }, modifier = Modifier.focusRequester(playFocus)) { Text(pauses.nowLine!!.text()) }
                } else if (canContinue) {
                    Button(onClick = { onPlayFrom!!(sitting, next!!) }, modifier = Modifier.focusRequester(playFocus)) { Text(stringResource(R.string.playlist_screen_continue, dev.nitrate.core.recap.CatchUps.label(next!!).text())) }
                } else if (storyContinue) {
                    Button(onClick = { onContinue!!(sitting, storyNext!!, list.dropWhile { it.id != storyNext.id }) }, modifier = Modifier.focusRequester(playFocus)) {
                        Text(stringResource(R.string.playlist_screen_continue, dev.nitrate.core.recap.CatchUps.label(storyNext!!).text()))
                    }
                }
                val playAll: () -> Unit = { if (video) onPlayFrom!!(sitting, list.first()) else onPlayQueue(list) }
                val playAllLabel = if (video) stringResource(R.string.playlist_screen_play_from_start) else stringResource(R.string.playlist_screen_play_all)
                if (pace != null) {
                    if (!waits && paceLine != null) OutlinedButton(onClick = { comingShown = true }, modifier = if (canContinue) Modifier else Modifier.focusRequester(playFocus)) { Text(paceLine) }
                } else if (canContinue || storyContinue) OutlinedButton(onClick = playAll, enabled = list.isNotEmpty()) { Text(playAllLabel) }
                else Button(onClick = playAll, enabled = list.isNotEmpty(), modifier = Modifier.focusRequester(playFocus)) { Text(playAllLabel) }
                if (pace == null) dev.nitrate.tv.ui.components.RoundAction(dev.nitrate.tv.ui.components.ShuffleIcon, stringResource(R.string.playlist_screen_shuffle), onHint = { hint = it }) { if (list.isNotEmpty()) onPlayQueue(list.shuffled()) }
                dev.nitrate.tv.ui.components.RoundAction(androidx.compose.material.icons.Icons.Filled.MoreVert, stringResource(R.string.playlist_screen_more), onHint = { hint = it }) { more = true }
                if (editing) OutlinedButton(onClick = { editing = false }) { Text(stringResource(R.string.playlist_screen_done_editing)) }
            }
            Box(Modifier.padding(start = PagePadding)) { dev.nitrate.tv.ui.components.ActionHint(hint) }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shownEntries, key = { (i, it) -> it.playlistEntryId ?: "$i-${it.id}" }) { (index, item) ->
                    val itemVideo = item.mediaKind != MediaKind.AUDIO
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PlaylistEntry(
                            index = index,
                            item = item,
                            isNext = index == nextEntry && pauses.now == null, airs = pace?.schedule?.dayOf(item.id),
                            repository = repository,
                            // Selecting an entry plays from there (or, editing, offers moves); holding OK offers the rest.
                            onClick = {
                                when {
                                    editing -> entryActions = index
                                    video && itemVideo -> onPlayFrom!!(sitting, item)
                                    else -> onPlayQueue(list.drop(index))
                                }
                            },
                            onLongClick = {
                                when {
                                    editing -> entryActions = index
                                    video && itemVideo -> entryMenu = item
                                    else -> onOpen(item.copy(playlistId = run))
                                }
                            },
                            modifier = Modifier.onFocusChanged { if (it.hasFocus) focused = item }.then(entryFocus(index)),
                        )
                        breakRow(index)
                    }
                }
            }
        }
    }

    if (more) {
        val first = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ more = false }) {
            Text(pl.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = false, onClick = { more = false; editing = !editing }, headlineContent = { Text(if (editing) stringResource(R.string.playlist_screen_done_editing) else stringResource(R.string.playlist_screen_edit)) },
                modifier = Modifier.focusRequester(first))
            // At one's own pace, or on its broadcast schedule: the user's own choice, or the group's whose page this is.
            if (video && schedules) ListItem(
                selected = false, onClick = { more = false; scheduling = true },
                headlineContent = { Text((if (reader.followedFrom(id, group) != null) dev.nitrate.core.playlists.BroadcastWords.change else dev.nitrate.core.playlists.BroadcastWords.follow).text()) },
            )
            // Pictures from what was last watched here, before carrying on.
            if (onCatchUp != null && next != null && dev.nitrate.core.recap.CatchUps.lastWatched(all, next) != null) ListItem(
                selected = false, onClick = { more = false; onCatchUp(sitting, next) }, headlineContent = { Text(stringResource(R.string.catch_up)) },
            )
            if (onStoryOrder != null) ListItem(
                selected = false, onClick = { onStoryOrder(pl.id, !inOrder) },
                headlineContent = { Text(stringResource(R.string.playlist_screen_story_order)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = inOrder, onCheckedChange = null) },
            )
            pinning?.let { pin ->
                ListItem(
                    selected = false, onClick = { pin.setHome(pl.id, pl.name.orEmpty(), !pin.onHome) },
                    headlineContent = { Text(if (pin.onHome) stringResource(R.string.playlist_screen_unpin_home) else stringResource(R.string.playlist_screen_pin_home)) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = pin.onHome, onCheckedChange = null) },
                )
                ListItem(
                    selected = false, onClick = { pin.setMenu(pl.id, pl.name.orEmpty(), !pin.inMenu) },
                    headlineContent = { Text(if (pin.inMenu) stringResource(R.string.playlist_screen_remove_menu) else stringResource(R.string.playlist_screen_add_menu)) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = pin.inMenu, onCheckedChange = null) },
                )
            }
            // Every video playlist's page begins with what's not watched yet.
            if (onHideWatched != null && video) ListItem(
                selected = false, onClick = { onHideWatched(!prefsNow.hideWatchedInPlaylists) },
                headlineContent = { Text(stringResource(R.string.playlist_screen_hide_watched)) },
                supportingContent = { Text(stringResource(R.string.playlist_screen_hide_watched_detail)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = prefsNow.hideWatchedInPlaylists, onCheckedChange = null) },
            )
            // Out of the Playlists page's stacks, a tile of its own (core `PlaylistStacks`).
            if (onApart != null && video) ListItem(
                selected = false, onClick = { onApart(pl.id, pl.id !in prefsNow.apartPlaylists) },
                headlineContent = { Text(stringResource(R.string.playlist_screen_apart)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = pl.id in prefsNow.apartPlaylists, onCheckedChange = null) },
            )
            // From the beginning again: only once something in it was watched, by the record the page shows.
            if (video && playlists != null && entries != null && PlaylistPlaces.started(all)) ListItem(
                selected = false, onClick = { more = false; resetting = true }, headlineContent = { Text(stringResource(R.string.playlist_screen_reset)) },
            )
            ListItem(selected = false, onClick = { more = false; renaming = true }, headlineContent = { Text(stringResource(R.string.playlist_screen_rename)) })
            ListItem(selected = false, onClick = { more = false; deleting = true }, headlineContent = { Text(stringResource(R.string.playlist_screen_delete_playlist)) }, supportingContent = { Text(stringResource(R.string.playlist_screen_delete_playlist_detail)) })
        }
        TakeFocus(first)
    }

    fun change(block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }
            refresh++
        }
    }
    // Up to an entry watched, or from it on not: in the group's record on its page, else the playlist's own.
    suspend fun markUpTo(p: PlaylistPlaying, itemId: String, watched: Boolean) {
        val g = group
        if (g != null && viewing != null) viewing.container.markUpToForGroup(g.id, all, itemId, watched) else p.markUpTo(run, itemId, watched)
    }
    entryMenu?.let { item ->
        EntryMenu(
            item,
            onPlay = { entryMenu = null; onPlayFrom?.invoke(sitting, item) },
            onOpen = { entryMenu = null; onOpen(item.copy(playlistId = run)) },
            onMark = playlists?.let { p -> { watched: Boolean -> entryMenu = null; change { markUpTo(p, item.id, watched) } } },
            onDismiss = { entryMenu = null },
        )
    }
    if (playlists != null) {
        // The one shown as it is now: changed meanwhile, or gone.
        breakShown?.let { b -> pauses.guide?.breaks?.firstOrNull { it.id == b.id } }?.let { b ->
            BreakDialog(
                b, pauses,
                onWatched = { watched ->
                    breakShown = null
                    scope.launch {
                        if (group != null && viewing != null) viewing.container.passGroupBreak(group.id, b.afterId, watched)
                            .onFailure { android.widget.Toast.makeText(context, it.said() ?: context.getString(R.string.playlist_screen_not_saved), android.widget.Toast.LENGTH_LONG).show() }
                        else playlists.markBreak(run, b.id, watched)
                    }
                },
                onDismiss = { breakShown = null },
            )
        }
    }
    if (comingShown && pace != null) BroadcastDialog(
        pace, playlists?.today() ?: 0,
        onWatchNow = { item -> comingShown = false; onPlayFrom?.invoke(sitting, item) },
        onJoinNow = playlists?.let { p -> { item -> comingShown = false; change { markUpTo(p, item.id, true) } } },
        onChange = if (schedules) ({ comingShown = false; scheduling = true }) else null,
        onDismiss = { comingShown = false },
    )
    if (scheduling && tvContainer != null) PlaylistScheduleDialog(tvContainer, pl, group, onChanged = { following -> chosenRun = if (following) PlaylistRuns.broadcast(id) else id }) { scheduling = false }
    entryActions?.let { index ->
        val item = list.getOrNull(index)
        val entry = item?.playlistEntryId
        if (item == null || entry == null) {
            entryActions = null
        } else {
            dev.nitrate.tv.ui.lists.PlaylistEntryDialog(
                item,
                canMoveUp = index > 0,
                canMoveDown = index < list.lastIndex,
                onMove = { delta -> entryActions = null; change { repository.movePlaylistItem(id, entry, index + delta) } },
                onRemove = { entryActions = null; change { repository.removeFromPlaylist(id, listOf(entry)) } },
                onOpen = { entryActions = null; onOpen(item.copy(playlistId = run)) },
                // The visible way to what holding OK offers: marking watched up to here, or unwatched from here on.
                onMark = playlists?.takeIf { item.mediaKind != MediaKind.AUDIO }?.let { p -> { watched: Boolean -> entryActions = null; change { markUpTo(p, item.id, watched) } } },
                onDismiss = { entryActions = null },
            )
        }
    }
    if (renaming) {
        var name by remember { mutableStateOf(pl.name) }
        dev.nitrate.tv.ui.lists.TvDialog({ renaming = false }) {
            Text(stringResource(R.string.playlist_screen_rename_title), style = MaterialTheme.typography.headlineSmall)
            dev.nitrate.tv.ui.components.TvTextField(name, { name = it }, placeholder = stringResource(R.string.playlist_screen_name))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(enabled = name.isNotBlank(), onClick = { renaming = false; change { repository.renamePlaylist(id, name.trim()) } }) { Text(stringResource(R.string.playlist_screen_save)) }
                OutlinedButton(onClick = { renaming = false }) { Text(stringResource(R.string.playlist_screen_cancel)) }
            }
        }
    }
    if (resetting && playlists != null) {
        val confirm = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ resetting = false }) {
            Text(stringResource(R.string.playlist_screen_reset_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (group != null) stringResource(R.string.playlist_screen_reset_note_group, pl.name, dev.nitrate.core.partners.GroupMarks.caption(group).text())
                else stringResource(R.string.playlist_screen_reset_note, pl.name),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { resetting = false }, modifier = Modifier.focusRequester(confirm)) { Text(stringResource(R.string.playlist_screen_cancel)) }
                Button(onClick = {
                    resetting = false
                    change {
                        val done = if (group != null && viewing != null) viewing.container.resetForGroup(group, all, pauses.guide?.breaks.orEmpty().map { it.afterId }) else runCatching { playlists.reset(run) }
                        done.onSuccess { wasReset = true }.onFailure { android.widget.Toast.makeText(context, it.said() ?: context.getString(R.string.playlist_screen_not_saved), android.widget.Toast.LENGTH_LONG).show() }
                    }
                }) { Text(stringResource(R.string.playlist_screen_reset_confirm)) }
            }
            TakeFocus(confirm)
        }
    }
    if (deleting) {
        val confirm = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ deleting = false }) {
            Text(stringResource(R.string.playlist_screen_delete_title, pl.name.toString()), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.playlist_screen_delete_note))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { deleting = false }, modifier = Modifier.focusRequester(confirm)) { Text(stringResource(R.string.playlist_screen_keep_it)) }
                Button(onClick = { deleting = false; scope.launch { runCatching { repository.deleteList(id) }.onSuccess { onDeleted() } } }) { Text(stringResource(R.string.playlist_screen_delete)) }
            }
            TakeFocus(confirm)
        }
    }
}

/** Holding OK on a video playlist's entry. */
@Composable
private fun EntryMenu(item: MediaItem, onPlay: () -> Unit, onOpen: () -> Unit, onMark: ((Boolean) -> Unit)?, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 520) {
        Text(item.displayTitle, style = MaterialTheme.typography.headlineSmall)
        item.episodeLabel?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ListItem(selected = false, onClick = onPlay, headlineContent = { Text(stringResource(R.string.playlist_screen_play_from_here)) }, modifier = Modifier.focusRequester(first).ignoreHeldSelect())
        ListItem(selected = false, onClick = onOpen, headlineContent = { Text(stringResource(R.string.playlist_screen_open_it)) })
        if (onMark != null) {
            ListItem(selected = false, onClick = { onMark(true) }, headlineContent = { Text(stringResource(R.string.playlist_screen_mark_watched)) })
            ListItem(selected = false, onClick = { onMark(false) }, headlineContent = { Text(stringResource(R.string.playlist_screen_mark_unwatched)) })
        }
        TakeFocus(first)
    }
}


@Composable
private fun PlaylistEntry(
    index: Int,
    item: MediaItem,
    isNext: Boolean,
    /** The day it comes round on its broadcast schedule. */
    airs: Long?,
    repository: MediaServer,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    // Spoiler-safe: an episode not seen yet is "Episode 5", blurred.
    val audio = item.mediaKind == MediaKind.AUDIO
    val thumb = if (audio) {
        repository.imageUrl(item, ImageKind.PRIMARY, 120)
    } else {
        repository.imageUrl(item, ImageKind.THUMB, 160) ?: repository.backdropUrl(item) ?: repository.imageUrl(item, ImageKind.PRIMARY, 160)
    }
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onPlayKey(onClick),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 14.dp))
                Box(
                    Modifier.height(48.dp).aspectRatio(if (audio) 1f else 16f / 9f)
                        .clip(androidx.tv.material3.MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                }
            }
        },
        headlineContent = { Text(item.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                listOfNotNull(airs?.let { dev.nitrate.core.words.Words("", listOf(dev.nitrate.core.words.DayDate(it, short = true))).text() }, item.episodeLabel ?: item.productionYear?.toString()).joinToString(" · "),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isNext) {
                    Text(
                        stringResource(R.string.playlist_screen_next_badge), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color.Black,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                // Group: the people mark (lit when watched in the group); Individual: the check. Never both.
                val group = dev.nitrate.tv.ui.partners.groupMarkFor(item)
                if (group != null) androidx.tv.material3.Icon(
                    dev.nitrate.tv.ui.partners.GroupIcon, dev.nitrate.core.partners.GroupMarks.label(group, item).text(),
                    tint = if (dev.nitrate.core.partners.GroupMarks.watched(group, item)) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp),
                ) else if (item.user.played) Text("✓", color = MaterialTheme.colorScheme.primary)
                item.runtimeMs?.let { Text(formatRuntime(it).text()) }
            }
        },
    )
}

/**
 * A playlist's page in a look (core `DetailsStyle`): its artwork (else what's next's) behind, the header in the
 * look's arrangement, type and touches (how many, how long, how far through), everything to do in the bar
 * under the words ([main], Continue, bright where there is one, else [playAll]; then Play from the start,
 * Shuffle and More), then its entries ([entries]). The list's first item is the header, so an entry's place
 * in [listState] is one further on.
 */
@Composable
private fun PlaylistLook(
    look: dev.nitrate.core.details.DetailsStyle,
    playlist: MediaItem,
    art: MediaItem,
    poster: MediaItem,
    repository: MediaServer,
    listState: androidx.compose.foundation.lazy.LazyListState,
    header: (@Composable () -> Unit)?,
    facts: String,
    /** Its own pace or its broadcast schedule, while both are watched. */
    runPill: @Composable () -> Unit,
    status: dev.nitrate.core.playlists.PlaylistStatus?,
    recommended: Boolean,
    missing: Int,
    /** [main] is a break counting down (or a channel's next date), not Continue. */
    onBreak: Boolean,
    /** On its broadcast schedule: where the user is ("2 to catch up on"), opening its coming weeks. */
    line: Pair<String, () -> Unit>?,
    /** Play from the start and Shuffle: not on a channel, which goes by its dates. */
    restToo: Boolean,
    main: Pair<String, () -> Unit>?,
    playAll: Pair<String, () -> Unit>,
    onShuffle: () -> Unit,
    onMore: () -> Unit,
    editing: Boolean,
    onDoneEditing: () -> Unit,
    playFocus: FocusRequester,
    onHeaderFocus: () -> Unit,
    entries: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val steady = look.top == dev.nitrate.core.details.DetailsTop.STEADY
    val tint = dev.nitrate.tv.ui.effects.rememberArtColor(repository.backdropUrl(art))
    androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.details.LocalTint provides tint, dev.nitrate.tv.ui.lists.LocalDialogTint provides tint) {
        Box(Modifier.fillMaxSize()) {
            dev.nitrate.tv.ui.details.LookBackdrop(look, art, repository, tint)
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "header") {
                    Column(Modifier.onFocusChanged { if (it.hasFocus) onHeaderFocus() }) {
                        header?.invoke()
                        dev.nitrate.tv.ui.details.LookFrame(
                            look, poster = poster, letterbox = art, repository = repository,
                            title = { dev.nitrate.tv.ui.details.LookTitle(playlist, playlist.name, look.title, null, null, null) },
                            words = { inBand ->
                                if (steady) dev.nitrate.tv.ui.components.SteadyKicker(stringResource(R.string.playlist_screen_kind))
                                if (!inBand) dev.nitrate.tv.ui.details.LookTitle(playlist, playlist.name, look.title, null, null, null)
                                GuidePills(recommended, missing)
                                Text(
                                    facts, style = if (steady) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                                    color = if (steady) dev.nitrate.tv.ui.components.steadyQuiet else Color.White.copy(alpha = 0.78f),
                                )
                                status?.takeIf { it.total > 0 }?.let { dev.nitrate.tv.ui.details.WatchedBar(it.share, it.line.text(), short = steady) }
                                line?.let { Text(it.first, style = MaterialTheme.typography.titleSmall, color = Color.White) }
                                playlist.overview?.takeIf { it.isNotBlank() }?.let { Box { dev.nitrate.tv.ui.details.Description(it, playlist.name) } }
                            },
                            actions = {
                                // Group or Individual: the playlist's pill (in one of the user's groups).
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    dev.nitrate.tv.ui.partners.ViewingPill(playlist)
                                    runPill()
                                }
                                dev.nitrate.showviews.look.LookButtonBar(dev.nitrate.tv.ui.components.LocalCentred.current, choices = {}) {
                                    dev.nitrate.showviews.look.LookWrapping(gap = dev.nitrate.tv.ui.details.ButtonGap) {
                                        if (editing) dev.nitrate.tv.ui.details.BrightButton(stringResource(R.string.playlist_screen_done_editing), null, focus = playFocus, onClick = onDoneEditing)
                                        else if (main != null) dev.nitrate.tv.ui.details.BrightButton(main.first, null, focus = playFocus, icon = if (onBreak) androidx.compose.material.icons.Icons.Filled.DateRange else androidx.compose.material.icons.Icons.Filled.PlayArrow, onClick = main.second)
                                        else dev.nitrate.tv.ui.details.BrightButton(playAll.first, null, focus = playFocus, onClick = playAll.second)
                                        line?.let { dev.nitrate.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.DateRange, it.first, onClick = it.second) }
                                        if (!editing && main != null && restToo) dev.nitrate.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.Refresh, playAll.first, onClick = playAll.second)
                                        if (!editing && restToo) dev.nitrate.tv.ui.details.RoundAction(dev.nitrate.tv.ui.components.ShuffleIcon, stringResource(R.string.playlist_screen_shuffle), onClick = onShuffle)
                                        dev.nitrate.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.MoreVert, stringResource(R.string.playlist_screen_more), onClick = onMore)
                                    }
                                }
                            },
                            below = {},
                        )
                    }
                }
                entries()
            }
        }
    }
}
