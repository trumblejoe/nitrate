package dev.raven.tv.ui.playlist

import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.partners.spoilerBlur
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
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.playlists.PlaylistPlaying
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.MediaServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaKind
import dev.raven.core.model.formatRuntime
import dev.raven.core.playlists.PlaylistPlaces
import dev.raven.core.playlists.PlaylistRuns
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.tv.ui.components.TitleOrLogo
import dev.raven.tv.ui.components.onPlayKey
import dev.raven.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

private val PagePadding = 58.dp

/**
 * The menu around a playlist's own page, its stop marked when the playlist is in the menu. The page's artwork fills
 * the screen, so the Top bar lies over it and [page] is given the room it takes (a `header`), kept as the bar gives
 * way to the entries (`onTop`), so nothing moves under the user.
 */
@Composable
fun PlaylistInMenu(playlistId: String, page: @Composable (header: @Composable () -> Unit, onTop: (Boolean) -> Unit) -> Unit) {
    dev.raven.tv.ui.home.MainMenu(dev.raven.core.pages.MenuStops.playlist(PlaylistRuns.playlist(playlistId)), overlay = true) { insets ->
        val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
        // As the page opens, with the bar showing. Classic's own header leaves that much free above its words.
        val bar = remember(prefs.tvMenu) { insets.top }
        val room = if (dev.raven.core.details.LookPages.draws(prefs.detailsStyle, dev.raven.core.details.LookPage.PLAYLIST)) bar else 0.dp
        page({ androidx.compose.foundation.layout.Spacer(Modifier.height(room)) }, dev.raven.tv.ui.home.LocalMenuRows.current)
    }
}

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
    /** Opens Catch up before the next one. */
    onCatchUp: ((playlist: MediaItem, next: MediaItem) -> Unit)? = null,
    /** A music playlist carries on from its first track not played yet, or not. */
    onStoryOrder: ((playlistId: String, on: Boolean) -> Unit)? = null,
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
    /** The collection it was opened from (a franchise's Watch orders): its artwork stays behind the page. */
    from: String? = null,
    /** Whether the page is at its top (its header in use, not the entries): the Top bar gives way to them. */
    onTop: (Boolean) -> Unit = {},
) {
    val id = PlaylistRuns.playlist(playlistId)
    // At the user's own pace, or on its broadcast schedule, each with a record of its own: a card says which,
    // else the one watched last; the page's switch changes it.
    val known = playlists?.recordsNow?.collectAsState()?.value
    var chosenRun by androidx.compose.runtime.saveable.rememberSaveable(playlistId) { mutableStateOf(playlistId.takeIf { !PlaylistRuns.isListed(it) && (focusOn != null || PlaylistRuns.isBroadcast(it)) }) }
    // The page shows it on one of the user's watchlists: its place there.
    val onList = dev.raven.tv.ui.partners.LocalViewing.current?.rewatch?.playlistId
    val run = remember(known, chosenRun, id, onList) { onList ?: (chosenRun ?: playlists?.currentRun(id) ?: id).takeIf { it == id || playlists?.followedFrom(it) != null } ?: id }
    var refresh by remember { mutableStateOf(0) }
    // Kept while the page is in the back stack: coming back shows it at once, then refreshes quietly.
    var playlist by dev.raven.tv.ui.components.retained<MediaItem?>("playlist/$id") { null }
    var items by dev.raven.tv.ui.components.retained<List<MediaItem>?>("playlist-items/$id") { null }
    var entries by dev.raven.tv.ui.components.retained<List<MediaItem>?>("playlist-entries/$run") { null }
    // The run was asked for: the list waits for it, as it says what's watched and so what folds away.
    var read by remember(id, run) { mutableStateOf(false) }
    var franchise by dev.raven.tv.ui.components.retained<MediaItem?>("playlist-from/$from") { null }
    LaunchedEffect(id, run, refresh) {
        // Before the page is drawn, so the artwork never changes under it.
        if (from != null && franchise == null) franchise = runCatching { repository.getItem(from) }.getOrNull()
        runCatching { repository.getItem(id) }.getOrNull()?.let { playlist = it }
        items = runCatching { repository.playlistItems(id) }.getOrElse { items ?: emptyList() }
        if (playlists != null && items.orEmpty().any { it.mediaKind != MediaKind.AUDIO }) {
            if (entries == null) entries = playlists.cached(run)
            entries = runCatching { playlists.entries(run, fresherThanMs = if (refresh > 0) 0 else PlaylistPlaying.KEEP_MS) }.getOrNull() ?: entries
        }
        read = true
    }
    var editing by remember { mutableStateOf(false) }
    var entryActions by remember { mutableStateOf<Int?>(null) }
    var entryMenu by remember { mutableStateOf<MediaItem?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var placing by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<dev.raven.core.playlists.WatchlistAction?>(null) }
    var changing by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    val playFocus = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current

    val listed = items
    val pl = playlist
    if (pl == null || listed == null) {
        dev.raven.tv.ui.components.ListPlaceholder()
        return
    }
    // A video playlist plays as itself: from where it was left, carrying on in its order.
    val video = onPlayFrom != null && listed.any { it.mediaKind != MediaKind.AUDIO }
    // The playlist as what's played from it says it: which of the two ways it's watched.
    val sitting = pl.copy(id = run)
    // Watched in a group: its marks say what's watched and what's next; else the playlist's own record.
    val group = dev.raven.tv.ui.partners.groupWatching(id).takeIf { video }
    val viewing = dev.raven.tv.ui.partners.LocalViewing.current
    val marked = (entries ?: listed).let { if (group != null) dev.raven.core.partners.GroupMarks.playlistAsGroupSees(group, it) else it }
    val reader = dev.raven.android.playlists.followPauses(playlists, fresh = true, group = group)
    // On its broadcast schedule (the user's, or the group's): in the order titles come round, its dates saying
    // what's next. Put in order as the playlist itself is.
    val pace = reader.pace(run, marked.takeIf { video && entries != null }, group)
    val all = pace?.entries ?: marked
    val list = pace?.entries?.takeIf { !editing } ?: listed
    // Spoilers by everything the user has seen (their own marks too); then ticked by the playlist's own record.
    val shownList = dev.raven.tv.ui.partners.spoilerSafe(list).let { safe -> if (video && entries != null) PlaylistPlaces.asListed(safe, all) else safe }
    val next = if (video) PlaylistPlaces.nextUp(all) else null
    // The playlist's own entry holding what's next (a whole show or season stands for its episodes).
    val nextEntry = next?.let { n -> list.indexOfFirst { it.id == n.id || it.id == n.seriesId || it.id == n.seasonId } }?.takeIf { it >= 0 }
    // What's watched is one line, so what's next comes first (never while editing: moving needs every entry), each keeping its number.
    val fold = if (video && entries != null && !editing) PlaylistPlaces.fold(shownList, nextEntry) else null
    val asked = focusOn?.let { PlaylistPlaces.pageIndexOf(list, all, it) } ?: -1
    // Opened by its line, or as the page was opened at one of them.
    var unfolded by androidx.compose.runtime.saveable.rememberSaveable(run) { mutableStateOf<Boolean?>(null) }
    val open = unfolded ?: (fold != null && fold.watched.any { it.index == asked })
    val shownEntries = when {
        video && playlists != null && entries == null && !read -> emptyList()
        fold != null && !open -> fold.left
        else -> shownList.withIndex().toList()
    }
    val foldLine = fold != null && fold.watched.isNotEmpty()
    // Opened at a title (a "Continue your playlists" card): its entry, once the playlist's run is known
    // (an episode of a show put in whole is found through it).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val target = asked.takeIf { at -> shownEntries.any { it.index == at } } ?: -1
    val targetFocus = remember { FocusRequester() }
    var placed by remember { mutableStateOf(false) }
    // In a look, the header is the list's first item, and the watched line comes before the entries: their places are that much further on.
    val lookShift = (if (foldLine) 1 else 0) + if (dev.raven.core.details.LookPages.draws(dev.raven.tv.ui.components.LocalDisplayPrefs.current.detailsStyle, dev.raven.core.details.LookPage.PLAYLIST)) 1 else 0
    LaunchedEffect(target, entries != null, shownEntries.isEmpty()) {
        if (placed) return@LaunchedEffect
        when {
            focusOn == null -> { runCatching { playFocus.requestFocus() }; placed = true }
            // Read, but its entries aren't in the list yet: looked for once they are, not given up on.
            list.isNotEmpty() && shownEntries.isEmpty() -> Unit
            target >= 0 -> {
                // Once the list holds its entries: they come together with where to go.
                androidx.compose.runtime.withFrameNanos { }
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
    LaunchedEffect(entryInFocus == null) { onTop(entryInFocus == null) }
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
    // The watched line opened: to the last one watched, the earlier ones above it.
    var jump by remember { mutableStateOf<Int?>(null) }
    val jumpFocus = remember { FocusRequester() }
    LaunchedEffect(jump) {
        val at = shownEntries.indexOfFirst { it.index == jump }.takeIf { it >= 0 } ?: return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        listState.scrollToItem((at + lookShift - 1).coerceAtLeast(0))
        for (frame in 0 until 20) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { jumpFocus.requestFocus() }.getOrDefault(false)) break
        }
        jump = null
    }
    val entryFocus: (Int) -> Modifier = { index ->
        Modifier.onFocusChanged { if (it.hasFocus) entryInFocus = index }
            .then(if (index == jump) Modifier.focusRequester(jumpFocus) else Modifier)
            .then(if (index == target) Modifier.focusRequester(targetFocus) else Modifier)
            .then(if (index == keepAt) Modifier.focusRequester(keepFocus) else Modifier)
    }
    // Only once something is watched: before, there is no progress to show.
    val status = if (video) PlaylistPlaces.progress(all).takeIf { it.watched > 0 } else null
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
    // Recommended and the breaks the Watch Order Playlists plugin puts in (core `PlaylistGuide`); one counting down stands in Continue's place.
    val pauses = reader.of(run, all.takeIf { video && entries != null }, group)
    val recommended = reader.recommended(id)
    val missing = reader.missing(id)
    // One the plugin keeps is watched in its order: playing from the start and Shuffle are in More.
    val tucked = video && reader.kept(id)
    // Made by following a watch order: stopped in More, and the others found there.
    val ofOrder = reader.kept(id) && !dev.raven.tv.ui.components.LocalDisplayPrefs.current.easyMode
    val orders = dev.raven.android.playlists.rememberWatchOrders(repository, playlists, on = ofOrder)
    val order = orders.orders?.firstOrNull { it.following && it.playlistId == dev.raven.core.playlists.PlaylistRuns.playlist(id) }
    val tvContainer = dev.raven.tv.ui.pages.LocalTvContainer.current
    val schedules = tvContainer?.companion?.collectAsState()?.value?.features?.contains(dev.raven.core.playlists.BroadcastSchedule.FEATURE) == true
    // Changing it is its maker's; one the Watch Order Playlists plugin keeps, an admin's.
    val mayEdit by androidx.compose.runtime.produceState(tvContainer == null, id) { value = tvContainer?.mayEditPlaylist(id) != false }
    var comingShown by remember { mutableStateOf(false) }
    var scheduling by remember { mutableStateOf(false) }
    val suits by androidx.compose.runtime.produceState(false, id, schedules && video) { value = schedules && video && playlists?.suited(listOf(id))?.isNotEmpty() == true }
    // Whose watching the page shows, in one pill: a watchlist it is on, Individual (while its broadcast schedule is followed, at one's own
    // pace or on that) or one of the user's groups. Beside it, that way's schedule: the user's own only where the playlist has one to follow.
    val setSchedule: (() -> Unit)? = if (video && schedules && (suits || playlists?.followedFrom(id) != null)) ({ scheduling = true }) else null
    // In a look, Schedule stands with the page's other buttons instead (a group's own is on its page).
    val inLook = dev.raven.core.details.LookPages.draws(dev.raven.tv.ui.components.LocalDisplayPrefs.current.detailsStyle, dev.raven.core.details.LookPage.PLAYLIST)
    val viewingPill: @Composable () -> Unit = {
        dev.raven.tv.ui.partners.ViewingPill(
            pl, onSchedule = if (video && playlists?.followedFrom(id) != null) PlaylistRuns.isBroadcast(run) else null,
            onScheduled = { chosenRun = if (it) PlaylistRuns.broadcast(id) else id },
            onSetSchedule = setSchedule.takeIf { !inLook },
        )
    }
    // Nothing due: when the next one is, in Continue's place, opening the coming weeks.
    val waits = pace != null && !pace.isDue
    val paceLine = pace?.line?.text()
    var breakShown by remember { mutableStateOf<dev.raven.core.playlists.PlaylistBreak?>(null) }
    val breakRow: @Composable (Int) -> Unit = { index ->
        pauses.guide?.breaks?.firstOrNull { b -> list.indexOfLast { it.id == b.afterId } == index }?.let { b ->
            BreakRow(b, pauses.line(b).text(), isNow = pauses.now?.pause?.id == b.id) { breakShown = b }
        }
    }
    val placeAt = if (video) PlaylistPlaces.lastPlayed(all) else null
    // Continue from where it was left (or the first one under way), when that isn't the very start.
    val canContinue = video && next != null && (pace != null || placeAt != null || next.id != all.firstOrNull()?.id)
    val fromStart: () -> Unit = { if (list.isNotEmpty()) { if (video) onPlayFrom!!(sitting, list.first()) else onPlayQueue(list) } }
    // From the playlist, so what's ahead of the user in it is asked about first (a group goes by its own place).
    val inGroup = dev.raven.tv.ui.LocalOpenGroup.current != null
    val shuffle: () -> Unit = { if (list.isNotEmpty()) onPlayQueue(list.shuffled().let { l -> if (video && !inGroup) l.map { it.copy(playlistId = sitting.id) } else l }) }
    // What's watched as one line, opened and closed by a press; the break just before what's next stays under it.
    val watchedLine: @Composable (Modifier) -> Unit = { modifier ->
        if (fold != null) Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ListItem(
                selected = false,
                onClick = { unfolded = !open; jump = if (open) null else fold.openAt(nextEntry) },
                modifier = Modifier.onFocusChanged { if (it.hasFocus) { entryInFocus = null; focused = null } },
                headlineContent = { Text(pluralStringResource(R.plurals.playlist_screen_watched_line, fold.watched.size, fold.watched.size)) },
                trailingContent = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (open) R.string.playlist_screen_watched_hide else R.string.playlist_screen_watched_show))
                        androidx.tv.material3.Icon(if (open) androidx.compose.material.icons.Icons.Filled.KeyboardArrowUp else androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, null)
                    }
                },
            )
            if (!open) pauses.guide?.breaks?.forEach { b ->
                if (fold.showsBreak(list.indexOfLast { it.id == b.afterId }, nextEntry, now = pauses.now?.pause?.id == b.id)) BreakRow(b, pauses.line(b).text(), isNow = pauses.now?.pause?.id == b.id) { breakShown = b }
            }
        }
    }
    val prefsNow = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    val inOrder = pl.id in prefsNow.recapPlaylists

    val shown = dev.raven.tv.ui.partners.spoilerSafe(focused ?: pl)
    // A look other than Classic draws the page as a title's is drawn (core `LookPages`).
    val look = prefsNow.detailsStyle.takeIf { dev.raven.core.details.LookPages.draws(it, dev.raven.core.details.LookPage.PLAYLIST) }?.let(dev.raven.core.details.LookPages::forList)
    if (look != null) {
        val storyNext = list.firstOrNull { !it.user.played }
        val storyContinue = !video && inOrder && storyNext != null && storyNext != list.first() && onContinue != null
        val runtime = all.sumOf { it.runtimeMs ?: 0L }
        PlaylistLook(
            look, pl, art = dev.raven.core.details.LookPages.listArt(franchise?.takeIf { repository.backdropUrl(it) != null } ?: pl, list, next) { repository.backdropUrl(it) != null },
            poster = dev.raven.core.details.LookPages.listPoster(pl, list, next),
            repository = repository, listState = listState, header = header,
            facts = listOfNotNull(pluralStringResource(R.plurals.playlist_screen_items, all.size, all.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString("  ·  "),
            status = status,
            recommended = recommended,
            missing = missing,
            onBreak = pauses.now != null || waits,
            viewingPill = viewingPill,
            onSchedule = setSchedule.takeIf { group == null },
            line = paceLine?.takeIf { !waits }?.let { it to { comingShown = true } },
            restToo = pace == null && !tucked,
            main = when {
                waits -> paceLine!! to { comingShown = true }
                pauses.now != null -> pauses.nowLine!!.text() to { breakShown = pauses.now!!.pause }
                canContinue -> stringResource(R.string.playlist_screen_continue, dev.raven.core.recap.CatchUps.label(next!!).text()) to { onPlayFrom!!(sitting, next) }
                storyContinue -> stringResource(R.string.playlist_screen_continue, dev.raven.core.recap.CatchUps.label(storyNext!!).text()) to { onContinue!!(sitting, storyNext, list.dropWhile { it.id != storyNext.id }) }
                else -> null
            },
            playAll = (if (video) stringResource(R.string.playlist_screen_play_from_start) else stringResource(R.string.playlist_screen_play_all)) to fromStart,
            onShuffle = shuffle,
            onMore = { more = true },
            editing = editing, onDoneEditing = { editing = false },
            playFocus = playFocus,
            onHeaderFocus = { entryInFocus = null },
        ) {
            if (foldLine) item(key = "watched") { watchedLine(Modifier.padding(horizontal = PagePadding)) }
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
        Backdrop(franchise?.takeIf { shown.id == pl.id }?.let(repository::backdropUrl) ?: repository.backdropUrl(shown) ?: list.firstNotNullOfOrNull(repository::backdropUrl), Modifier.fillMaxSize())
        // Title theme: the cutout of the entry in focus, else of what's NEXT, standing beside the header.
        val themed = (focused ?: next)?.takeIf { it.kind in dev.raven.core.themes.TitleThemes.WITH_ART && dev.raven.core.themes.TitleThemes.on(prefsNow, dev.raven.core.pages.PageKeys.PLAYLISTS) }
        if (themed != null) androidx.compose.runtime.key(dev.raven.core.themes.themeOwnerId(themed)) {
            val owner = dev.raven.core.themes.themeOwnerId(themed)
            repository.clearArtUrl(themed)?.let { cutout ->
                val treatment = dev.raven.showviews.look.rememberTitleTreatment(dev.raven.tv.ui.pages.LocalTvContainer.current?.titleThemes, owner, owner)
                dev.raven.showviews.look.TitleCutout(
                    cutout, dev.raven.tv.ui.effects.rememberArtColor(repository.backdropUrl(shown)),
                    Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = PagePadding).fillMaxWidth(0.38f).height(300.dp),
                    treatment = treatment, still = dev.raven.core.themes.TitleThemes.still(prefsNow),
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
                viewingPill()
                if (shown.id == pl.id) {
                    GuidePills(recommended, missing)
                    val runtime = all.sumOf { it.runtimeMs ?: 0L }
                    Text(
                        listOfNotNull(pluralStringResource(R.plurals.playlist_screen_items, all.size, all.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    status?.takeIf { it.total > 0 }?.let { dev.raven.tv.ui.details.WatchedBar(it.share, it.line.text()) }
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
                // More (the schedule, Catch up, where it appears, editing, resetting), the focused one's name under the row.
                // Story order (not a video playlist played as itself): carry on from the first unwatched, with a recap after a break.
                val storyNext = list.firstOrNull { !it.user.played }
                val storyContinue = !video && inOrder && storyNext != null && storyNext != list.first() && onContinue != null
                if (waits) {
                    Button(onClick = { comingShown = true }, modifier = Modifier.focusRequester(playFocus)) { Text(paceLine!!) }
                } else if (pauses.now != null) {
                    Button(onClick = { breakShown = pauses.now!!.pause }, modifier = Modifier.focusRequester(playFocus)) { Text(pauses.nowLine!!.text()) }
                } else if (canContinue) {
                    Button(onClick = { onPlayFrom!!(sitting, next!!) }, modifier = Modifier.focusRequester(playFocus)) { Text(stringResource(R.string.playlist_screen_continue, dev.raven.core.recap.CatchUps.label(next!!).text())) }
                } else if (storyContinue) {
                    Button(onClick = { onContinue!!(sitting, storyNext!!, list.dropWhile { it.id != storyNext.id }) }, modifier = Modifier.focusRequester(playFocus)) {
                        Text(stringResource(R.string.playlist_screen_continue, dev.raven.core.recap.CatchUps.label(storyNext!!).text()))
                    }
                }
                val playAllLabel = if (video) stringResource(R.string.playlist_screen_play_from_start) else stringResource(R.string.playlist_screen_play_all)
                if (pace != null) {
                    if (!waits && paceLine != null) OutlinedButton(onClick = { comingShown = true }, modifier = if (canContinue) Modifier else Modifier.focusRequester(playFocus)) { Text(paceLine) }
                } else if (canContinue || storyContinue) { if (!tucked) OutlinedButton(onClick = fromStart, enabled = list.isNotEmpty()) { Text(playAllLabel) } }
                else Button(onClick = fromStart, enabled = list.isNotEmpty(), modifier = Modifier.focusRequester(playFocus)) { Text(playAllLabel) }
                if (pace == null && !tucked) dev.raven.tv.ui.components.RoundAction(dev.raven.tv.ui.components.ShuffleIcon, stringResource(R.string.playlist_screen_shuffle), onHint = { hint = it }, onClick = shuffle)
                dev.raven.tv.ui.components.RoundAction(androidx.compose.material.icons.Icons.Filled.MoreVert, stringResource(R.string.playlist_screen_more), onHint = { hint = it }) { more = true }
                if (editing) OutlinedButton(onClick = { editing = false }) { Text(stringResource(R.string.playlist_screen_done_editing)) }
            }
            Box(Modifier.padding(start = PagePadding)) { dev.raven.tv.ui.components.ActionHint(hint) }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (foldLine) item(key = "watched") { watchedLine(Modifier) }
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

    val viewed = dev.raven.tv.ui.partners.LocalViewing.current
    val listShown = dev.raven.core.playlists.Watchlists.shownOn(pl, viewed?.rewatch?.playlistId, viewed?.groupId != null)
    listing?.let { a -> listShown?.let { dev.raven.tv.ui.watchlists.WatchlistActionDialog(it, a) { listing = null } } }
    if (more) {
        val first = remember { FocusRequester() }
        // Few and each its own job: watching first, then the playlist itself (what's in it and where it appears one step in).
        val openOrders = LocalOpenWatchOrders.current
        val choices = buildList<Pair<String, () -> Unit>> {
            // Pictures from what was last watched here, before carrying on.
            if (onCatchUp != null && next != null && dev.raven.core.recap.CatchUps.lastWatched(all, next) != null) add(stringResource(R.string.catch_up) to { onCatchUp(sitting, next) })
            if (tucked && pace == null && list.isNotEmpty()) {
                if (canContinue) add(stringResource(R.string.playlist_screen_play_from_start) to fromStart)
                add(stringResource(R.string.playlist_screen_shuffle) to shuffle)
            }
            if (video) listShown?.let { s -> s.actions.forEach { a -> add(s.label(a).text() to { listing = a }) } }
            if (ofOrder && openOrders != null) add(stringResource(R.string.orders_title) to openOrders)
            if (pinning != null) add(stringResource(R.string.playlist_screen_appears) to { placing = true })
            if (mayEdit) add(stringResource(R.string.playlist_screen_edit_playlist) to { changing = true })
            // From the beginning again: only once something in it was watched, by the record the page shows.
            if (video && playlists != null && entries != null && PlaylistPlaces.started(all)) add(stringResource(R.string.playlist_screen_reset) to { resetting = true })
        }
        dev.raven.tv.ui.lists.TvDialog({ more = false }) {
            Text(pl.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
            choices.forEachIndexed { i, (label, act) ->
                ListItem(selected = false, onClick = { more = false; act() }, headlineContent = { Text(label) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier)
            }
            order?.let { o ->
                ListItem(
                    selected = false, onClick = { more = false; orders.follow(o, false) { onDeleted() } },
                    headlineContent = { Text(stringResource(R.string.orders_stop)) }, supportingContent = { Text(stringResource(R.string.orders_stop_note)) },
                )
            }
            // Music: carries on from the first track not played yet, not the top.
            if (onStoryOrder != null && !video) Switchable(stringResource(R.string.playlist_screen_carry_on), inOrder) { onStoryOrder(pl.id, !inOrder) }
            TakeFocus(first)
        }
    }
    if (placing) {
        val first = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ placing = false }) {
            Text(stringResource(R.string.playlist_screen_appears), style = MaterialTheme.typography.headlineSmall)
            pinning?.let { pin ->
                Switchable(stringResource(R.string.playlist_screen_pin_home), pin.onHome, Modifier.focusRequester(first)) { pin.setHome(pl.id, pl.name.orEmpty(), !pin.onHome) }
                Switchable(stringResource(R.string.playlist_screen_add_menu), pin.inMenu) { pin.setMenu(pl.id, pl.name.orEmpty(), !pin.inMenu) }
            }
            TakeFocus(first)
        }
    }
    if (changing) {
        val first = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ changing = false }) {
            Text(stringResource(R.string.playlist_screen_edit_playlist), style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = false, onClick = { changing = false; editing = !editing }, modifier = Modifier.focusRequester(first),
                headlineContent = { Text(if (editing) stringResource(R.string.playlist_screen_done_editing) else stringResource(R.string.playlist_screen_edit)) })
            ListItem(selected = false, onClick = { changing = false; renaming = true }, headlineContent = { Text(stringResource(R.string.playlist_screen_rename)) })
            ListItem(selected = false, onClick = { changing = false; deleting = true }, headlineContent = { Text(stringResource(R.string.playlist_screen_delete_playlist)) }, supportingContent = { Text(stringResource(R.string.playlist_screen_delete_playlist_detail)) })
            TakeFocus(first)
        }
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
    // A group's is the group's to agree.
    if (scheduling && tvContainer != null && group != null) dev.raven.tv.ui.partners.ScheduleChangeDialog(tvContainer, group) { scheduling = false }
    else if (scheduling && tvContainer != null) PlaylistScheduleDialog(tvContainer, pl, onChanged = { following -> chosenRun = if (following) PlaylistRuns.broadcast(id) else id }) { scheduling = false }
    entryActions?.let { index ->
        val item = list.getOrNull(index)
        val entry = item?.playlistEntryId
        if (item == null || entry == null) {
            entryActions = null
        } else {
            dev.raven.tv.ui.lists.PlaylistEntryDialog(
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
        dev.raven.tv.ui.lists.TvDialog({ renaming = false }) {
            Text(stringResource(R.string.playlist_screen_rename_title), style = MaterialTheme.typography.headlineSmall)
            dev.raven.tv.ui.components.TvTextField(name, { name = it }, placeholder = stringResource(R.string.playlist_screen_name))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(enabled = name.isNotBlank(), onClick = { renaming = false; change { repository.renamePlaylist(id, name.trim()) } }) { Text(stringResource(R.string.playlist_screen_save)) }
                OutlinedButton(onClick = { renaming = false }) { Text(stringResource(R.string.playlist_screen_cancel)) }
            }
        }
    }
    if (resetting && playlists != null) {
        val confirm = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ resetting = false }) {
            Text(stringResource(R.string.playlist_screen_reset_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (group != null) stringResource(R.string.playlist_screen_reset_note_group, pl.name, dev.raven.core.partners.GroupMarks.caption(group).text())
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
        dev.raven.tv.ui.lists.TvDialog({ deleting = false }) {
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

/** A line of a panel that is on or off, the whole line its switch. */
@Composable
private fun Switchable(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = ListItem(
    selected = false, onClick = onClick, modifier = modifier, headlineContent = { Text(label) },
    trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
)

/** Holding OK on a video playlist's entry. */
@Composable
private fun EntryMenu(item: MediaItem, onPlay: () -> Unit, onOpen: () -> Unit, onMark: ((Boolean) -> Unit)?, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog(onDismiss, width = 520) {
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
                listOfNotNull(airs?.let { dev.raven.core.words.Words("", listOf(dev.raven.core.words.DayDate(it, short = true))).text() }, item.episodeLabel ?: item.productionYear?.toString()).joinToString(" · "),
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
                val group = dev.raven.tv.ui.partners.groupMarkFor(item)
                if (group != null) androidx.tv.material3.Icon(
                    dev.raven.tv.ui.partners.GroupIcon, dev.raven.core.partners.GroupMarks.label(group, item).text(),
                    tint = if (dev.raven.core.partners.GroupMarks.watched(group, item)) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.5f),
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
 * Shuffle, Schedule and More), then its entries ([entries]). In the same frame as a collection's page
 * ([dev.raven.tv.ui.details.ListFrame]), as one opens the other (Watch orders). The list's first item is the header, so an entry's place
 * in [listState] is one further on.
 */
@Composable
private fun PlaylistLook(
    look: dev.raven.core.details.DetailsStyle,
    playlist: MediaItem,
    art: MediaItem,
    poster: MediaItem,
    repository: MediaServer,
    listState: androidx.compose.foundation.lazy.LazyListState,
    header: (@Composable () -> Unit)?,
    facts: String,
    /** Whose watching the page shows: Individual, its broadcast schedule or a group. */
    viewingPill: @Composable () -> Unit,
    /** Sets its broadcast schedule; null: it has none to follow. */
    onSchedule: (() -> Unit)?,
    status: dev.raven.core.playlists.PlaylistStatus?,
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
    val steady = look.top == dev.raven.core.details.DetailsTop.STEADY
    val tint = dev.raven.tv.ui.effects.rememberArtColor(repository.backdropUrl(art))
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.details.LocalTint provides tint, dev.raven.tv.ui.lists.LocalDialogTint provides tint) {
        Box(Modifier.fillMaxSize()) {
            dev.raven.tv.ui.details.LookBackdrop(look, art, repository, tint)
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "header") {
                    Column(Modifier.onFocusChanged { if (it.hasFocus) onHeaderFocus() }) {
                        header?.invoke()
                        dev.raven.tv.ui.details.ListFrame(
                            look, poster = poster, letterbox = art, repository = repository,
                            title = { dev.raven.tv.ui.details.LookTitle(playlist, playlist.name, look.title, null, null, null) },
                            words = { inBand ->
                                if (steady) dev.raven.tv.ui.components.SteadyKicker(stringResource(R.string.playlist_screen_kind))
                                if (!inBand) dev.raven.tv.ui.details.LookTitle(playlist, playlist.name, look.title, null, null, null)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        facts, style = if (steady) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                                        color = if (steady) dev.raven.tv.ui.components.steadyQuiet else Color.White.copy(alpha = 0.78f),
                                    )
                                    GuidePills(recommended, missing)
                                }
                                status?.takeIf { it.total > 0 }?.let { dev.raven.tv.ui.details.WatchedBar(it.share, it.line.text(), short = steady) }
                                line?.let { Text(it.first, style = MaterialTheme.typography.titleSmall, color = Color.White) }
                                playlist.overview?.takeIf { it.isNotBlank() }?.let { Box { dev.raven.tv.ui.details.Description(it, playlist.name) } }
                            },
                            actions = {
                                viewingPill()
                                dev.raven.showviews.look.LookButtonBar(dev.raven.tv.ui.components.LocalCentred.current, choices = {}) {
                                    dev.raven.showviews.look.LookWrapping(gap = dev.raven.tv.ui.details.ButtonGap) {
                                        if (editing) dev.raven.tv.ui.details.BrightButton(stringResource(R.string.playlist_screen_done_editing), null, focus = playFocus, onClick = onDoneEditing)
                                        else if (main != null) dev.raven.tv.ui.details.BrightButton(main.first, null, focus = playFocus, icon = if (onBreak) androidx.compose.material.icons.Icons.Filled.DateRange else androidx.compose.material.icons.Icons.Filled.PlayArrow, onClick = main.second)
                                        else dev.raven.tv.ui.details.BrightButton(playAll.first, null, focus = playFocus, onClick = playAll.second)
                                        line?.let { dev.raven.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.DateRange, it.first, onClick = it.second) }
                                        if (!editing && main != null && restToo) dev.raven.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.Refresh, playAll.first, onClick = playAll.second)
                                        if (!editing && restToo) dev.raven.tv.ui.details.RoundAction(dev.raven.tv.ui.components.ShuffleIcon, stringResource(R.string.playlist_screen_shuffle), onClick = onShuffle)
                                        if (!editing && onSchedule != null) dev.raven.tv.ui.details.PillAction(androidx.compose.material.icons.Icons.Filled.DateRange, dev.raven.core.playlists.BroadcastWords.title.text(), onClick = onSchedule)
                                        dev.raven.tv.ui.details.RoundAction(androidx.compose.material.icons.Icons.Filled.MoreVert, stringResource(R.string.playlist_screen_more), onClick = onMore)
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
