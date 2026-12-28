package dev.nitrate.tv.ui.details

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import dev.nitrate.android.words.saidText
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Info
import dev.nitrate.android.words.text
import kotlinx.coroutines.launch
import androidx.tv.material3.ListItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import kotlinx.coroutines.launch
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.subtitleChoices
import androidx.compose.runtime.rememberCoroutineScope
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.android.viewmodel.DetailsState
import dev.nitrate.android.viewmodel.DetailsViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.focusable
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.tv.ui.player.PlaybackInfoPanel
import dev.nitrate.core.model.MediaKind
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Card
import coil3.compose.AsyncImage
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.tv.ui.components.Backdrop
import dev.nitrate.tv.ui.components.GenreLine
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.MediaCard
import dev.nitrate.tv.ui.components.TitleOrLogo
import dev.nitrate.tv.ui.components.RoundAction
import dev.nitrate.tv.ui.components.Crumb
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.ImageKind
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Everything the action row leaves out: how it plays, moments, chat, lists, more like it, managing. */
@Composable
internal fun MorePanel(
    item: MediaItem,
    repository: MediaServer,
    playTarget: MediaItem?,
    canCollect: Boolean,
    onManage: ((String) -> Unit)?,
    onBrowse: (String, String?, Int?) -> Unit,
    checkPlayback: (suspend (MediaItem) -> dev.nitrate.core.playback.PlaybackDiagnosis)?,
    applyPlaybackFix: suspend (MediaItem, dev.nitrate.core.playback.PlaybackFix) -> Unit,
    onPlayFrom: (MediaItem, Long) -> Unit,
    onPlay: (MediaItem) -> Unit = {},
    onOpenShow: (String) -> Unit = {},
    /** Where it belongs ("Go to show", "Go to season": the page's name and how to open it), first in the list. */
    places: List<Triple<String, String, () -> Unit>> = emptyList(),
    /** Plays the title's trailer (null: it has none). */
    onTrailer: (() -> Unit)? = null,
    /** Watching the show again (core `Rewatches.choices`), and what does it. */
    rewatches: List<dev.nitrate.core.playlists.RewatchChoice> = emptyList(),
    onRewatch: (dev.nitrate.core.playlists.RewatchChoice) -> Unit = {},
    /** The More button it opened from (its bounds in the window): the list opens beside it, else in the side panel. */
    anchor: androidx.compose.ui.geometry.Rect? = null,
    onDismiss: () -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }
    val features = rememberCompanionFeatures(repository)
    // In one of the user's watch groups: the same choices as holding OK on its Watching together card.
    val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current
    val standings = container?.groupStandings?.collectAsState()?.value.orEmpty()
    val together = container != null && dev.nitrate.core.partners.TogetherRow.titleOf(item, standings) in standings
    val video = item.isPlayable && item.mediaKind != MediaKind.AUDIO
    val studio = item.studios.firstOrNull()
    val year = item.productionYear
    val easyMode = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode
    val makeTrackLabel = androidx.compose.ui.res.stringResource(dev.nitrate.tv.R.string.make_track_entry)
    val makeTracksLabel = androidx.compose.ui.res.stringResource(if (item.kind == ItemKind.SEASON) dev.nitrate.tv.R.string.make_tracks_entry_season else dev.nitrate.tv.R.string.make_tracks_entry_show)
    val fromYear = year?.let { stringResource(R.string.details_more_from_year, it.toString()) }
    // The show's own title theme (its ClearArt drawn one way, or a different way each visit), where the page has one.
    val prefs = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current
    val themeOwner = dev.nitrate.core.themes.themeOwnerId(item)
    val themeChoices = container?.titleThemes?.takeIf { !easyMode && dev.nitrate.core.themes.TitleThemes.on(prefs, dev.nitrate.core.pages.PageKeys.DETAILS) && item.kind in dev.nitrate.core.themes.TitleThemes.WITH_ART && repository.clearArtUrl(item) != null }
    val themeChoice = themeChoices?.let { remember(it, themeOwner) { it.choice(themeOwner) }.collectAsState(dev.nitrate.core.themes.TitleThemeChoice()).value }
    val themeChoiceLabel = themeChoice?.label?.text()
    val openSettings = dev.nitrate.tv.ui.pages.LocalOpenSettings.current
    val pageLookLabel = stringResource(R.string.details_more_page_look)
    val pageLookNow = dev.nitrate.core.details.DetailsLook.matching(prefs.detailsStyle)?.label?.text() ?: stringResource(R.string.pages_your_own)
    if (open == null) {
        val first = remember { FocusRequester() }
        // Beside More when it's known (the details looks), else the side panel. What each entry opens is a
        // page of its own and stays in the side panel.
        val panel: @Composable (@Composable () -> Unit) -> Unit = { body ->
            if (anchor != null) dev.nitrate.tv.ui.lists.AnchoredPanel(anchor, onDismiss, width = 420) {
                val scroll = androidx.compose.foundation.rememberScrollState()
                androidx.compose.foundation.layout.Column(Modifier.verticalScroll(scroll), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) { body() }
            } else dev.nitrate.tv.ui.lists.TvDialog(onDismiss) { body() }
        }
        panel {
            Text(if (item.kind == ItemKind.EPISODE) item.name.orEmpty() else item.displayTitle, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val entries = buildList<MoreChoice> {
                places.forEach { (label, name, go) -> add(MoreChoice(dev.nitrate.core.details.MoreEntry.PLACE, Icons.AutoMirrored.Filled.ArrowForward, label, name, { onDismiss(); go() })) }
                // Pictures from what was last watched, before carrying on (the show's, the episode's or a film left partway).
                (playTarget ?: item).takeIf { container?.canCatchUp(it) == true && dev.nitrate.tv.ui.player.LocalOpenCatchUp.current != null }?.let { next ->
                    val openCatchUp = dev.nitrate.tv.ui.player.LocalOpenCatchUp.current
                    add(MoreChoice(dev.nitrate.core.details.MoreEntry.CATCH_UP, Icons.Filled.PlayArrow, stringResource(R.string.catch_up), null, { onDismiss(); openCatchUp?.invoke(next) }))
                }
                rewatches.forEach { r -> add(MoreChoice(dev.nitrate.core.details.MoreEntry.REWATCH, Icons.Filled.Refresh, r.label.text(), null, { onDismiss(); onRewatch(r) })) }
                if (item.isPlayable) add(MoreChoice(dev.nitrate.core.details.MoreEntry.HOW_IT_PLAYS, Icons.Filled.Info, stringResource(R.string.details_more_how_it_plays), null, { open = "plays" }))
                if (video && ("notes" in features || "moments" in features)) add(MoreChoice(dev.nitrate.core.details.MoreEntry.GROUP_NOTES, Icons.Filled.Create, stringResource(R.string.details_more_group_notes), null, { open = "moments" }))
                if (together) add(MoreChoice(dev.nitrate.core.details.MoreEntry.WATCH_GROUP, dev.nitrate.tv.ui.partners.GroupIcon, stringResource(R.string.details_more_watch_group), null, { open = "together" }))
                if (item.isPlayable || item.kind == ItemKind.SERIES) add(MoreChoice(dev.nitrate.core.details.MoreEntry.ADD_TO_LIST, Icons.Filled.Add, stringResource(R.string.details_more_add_to_list), null, { open = "add" }))
                if (themeChoiceLabel != null) add(MoreChoice(dev.nitrate.core.details.MoreEntry.TITLE_THEME, Icons.Filled.Star, stringResource(R.string.details_more_title_theme), themeChoiceLabel, { open = "ttheme" }))
                // How film, show and episode pages look (every one of them), said with the look in use.
                if (openSettings != null && !easyMode && item.kind in dev.nitrate.core.details.DetailsStyle.KINDS) {
                    add(MoreChoice(dev.nitrate.core.details.MoreEntry.PAGE_LOOK, Icons.Filled.Settings, pageLookLabel, pageLookNow, { onDismiss(); openSettings(dev.nitrate.core.settings.SettingsPlace.DISPLAY_DETAILS) }))
                }
                onTrailer?.let { play -> add(MoreChoice(dev.nitrate.core.details.MoreEntry.TRAILER, TrailerIcon, stringResource(R.string.details_more_trailer), null, { onDismiss(); play() })) }
                studio?.let { add(MoreChoice(dev.nitrate.core.details.MoreEntry.MORE_FROM_STUDIO, Icons.Filled.Search, stringResource(R.string.details_more_more_from, it), null, { onDismiss(); onBrowse(it, it, null) })) }
                year?.let { add(MoreChoice(dev.nitrate.core.details.MoreEntry.MORE_FROM_YEAR, Icons.Filled.DateRange, stringResource(R.string.details_more_more_from, it.toString()), null, { onDismiss(); onBrowse(fromYear.orEmpty(), null, it) })) }
                if (onManage != null) add(MoreChoice(dev.nitrate.core.details.MoreEntry.MANAGE, Icons.Filled.Settings, stringResource(R.string.details_more_manage), null, { onDismiss(); onManage(item.id) }))
                // Comic details (the Companion's ComicInfo editing) stays with admins; metadata editors get Manage only.
                if (onManage != null && item.kind == ItemKind.BOOK && container?.account?.value?.isAdmin == true) add(MoreChoice(dev.nitrate.core.details.MoreEntry.COMIC_DETAILS, Icons.Filled.Edit, stringResource(R.string.details_more_comic_details), null, { open = "comic" }))
                // Admins with the Companion's track fixes: a signs and songs or foreign-language lines track from a full one.
                if (video && item.kind != ItemKind.SERIES && container?.account?.value?.isAdmin == true && dev.nitrate.core.diagnostics.TrackFixes.FEATURE in features && !easyMode) {
                    add(MoreChoice(dev.nitrate.core.details.MoreEntry.MAKE_TRACKS, Icons.Filled.Build, makeTrackLabel, null, { open = "maketrack" }))
                }
                if ((item.kind == ItemKind.MOVIE || item.kind == ItemKind.EPISODE || item.kind == ItemKind.SEASON) && container?.account?.value?.isAdmin == true && dev.nitrate.core.admin.TrackDryRun.FEATURE in features && !easyMode) {
                    add(MoreChoice(dev.nitrate.core.details.MoreEntry.UNWANTED_TRACKS, Icons.Filled.Search, stringResource(R.string.unwanted_preview_entry), null, { open = "unwanted" }))
                }
                // The same for every episode of a show or season, made on the server.
                if (makesTracksFor(item) && container?.account?.value?.isAdmin == true && dev.nitrate.core.diagnostics.TrackFixes.BATCH_FEATURE in features && !easyMode) {
                    add(MoreChoice(dev.nitrate.core.details.MoreEntry.MAKE_TRACKS, Icons.Filled.Build, makeTracksLabel, null, { open = "maketracks" }))
                }
            }
            // Under More's headings, in every app's order (core `MoreMenu`).
            var index = 0
            dev.nitrate.core.details.MoreMenu.grouped(entries) { it.entry }.forEach { (group, choices) ->
                Text(
                    group.label.text().uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp).semantics { heading() },
                )
                choices.forEach { choice ->
                    val i = index++
                    ListItem(
                        selected = false,
                        onClick = choice.onClick,
                        leadingContent = { androidx.tv.material3.Icon(choice.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        headlineContent = { Text(choice.label) },
                        supportingContent = choice.note?.let { { Text(it) } },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
        TakeFocus(first)
    }
    when (open) {
        "maketrack" -> if (container != null) MakeTrackPanel(container, item, onDismiss)
        "maketracks" -> if (container != null) MakeTracksPanel(container, item, onDismiss)
        "unwanted" -> if (container != null) dev.nitrate.tv.ui.settings.UnwantedTracksPreview(container, item, onDismiss)
        "plays" -> if (checkPlayback != null) CheckPlaybackDialog(item, checkPlayback, applyPlaybackFix, onDismiss) else PlaybackDecisionDialog(repository, item, onDismiss)
        "moments" -> GroupNotesDialog(repository, item, { at -> onPlayFrom(item, at) }, onDismiss)
        "add" -> dev.nitrate.tv.ui.lists.AddToListDialog(repository, item, canCollect, onDismiss)
        "ttheme" -> if (themeChoices != null && themeChoice != null) TitleThemeDialog(themeChoice, { themeChoices.save(themeOwner, it) }, onDismiss)
        "comic" -> dev.nitrate.tv.ui.comics.ComicInfoDialog(repository, item, onDismiss)
        "together" -> if (container != null) {
            val info by container.partners.collectAsState()
            dev.nitrate.tv.ui.partners.TogetherChoicesDialog(container, item, info, onPlay = onPlay, onOpenShow = { id, _ -> onOpenShow(id) }, onStart = {}, onCustomize = null, onOpenGroup = dev.nitrate.tv.ui.partners.LocalViewing.current?.openGroup, onDismiss = onDismiss)
        }
    }
}

/** Plays [item]'s trailer: the server's own file, else the first one on the web; null when it has none. */
@Composable
internal fun trailerOf(item: MediaItem, state: DetailsState, onPlay: (MediaItem, Boolean) -> Unit): (() -> Unit)? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val file = state.extras.firstOrNull { it.extraType == "Trailer" }
    val web = item.remoteTrailers.firstOrNull()
    return when {
        file != null -> { { onPlay(file, true) } }
        web != null -> { { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(web.url))) } } }
        else -> null
    }
}

/** One of More's choices: the kind it is (for its group), its mark, name and value, and what it does. */
private class MoreChoice(val entry: dev.nitrate.core.details.MoreEntry, val icon: androidx.compose.ui.graphics.vector.ImageVector, val label: String, val note: String?, val onClick: () -> Unit)

/** What the server would do if this item were played now, and why, without starting playback. */
@Composable
internal fun PlaybackDecisionDialog(repository: MediaServer, item: MediaItem, onDismiss: () -> Unit) {
    val plan by produceState<Result<PlaybackPlan>?>(null, item.id) {
        value = runCatching { repository.resolvePlayback(item.id, item.mediaKind == MediaKind.AUDIO, startMs = 0) }
    }
    Dialog(onDismissRequest = onDismiss) {
        val p = plan
        when {
            p == null -> Text(stringResource(R.string.details_more_contacting))
            p.isFailure -> Text(p.exceptionOrNull()?.saidText() ?: stringResource(R.string.details_more_failed), color = MaterialTheme.colorScheme.error)
            else -> PlaybackInfoPanel(p.getOrThrow(), videoDecoder = null, audioDecoder = null, modifier = Modifier.focusable())
        }
    }
}

/** How the item would play on this TV, why, and fixes that can be made before playing. */
@Composable
internal fun CheckPlaybackDialog(
    item: MediaItem,
    check: suspend (MediaItem) -> dev.nitrate.core.playback.PlaybackDiagnosis,
    apply: suspend (MediaItem, dev.nitrate.core.playback.PlaybackFix) -> Unit,
    onDismiss: () -> Unit,
) {
    // Asked again after each fix, so the dialog shows what the fix changed.
    var round by remember { mutableStateOf(0) }
    val result by produceState<Result<dev.nitrate.core.playback.PlaybackDiagnosis>?>(null, item.id, round) {
        value = null
        value = runCatching { check(item) }
    }
    val scope = rememberCoroutineScope()
    dev.nitrate.tv.ui.player.PlaybackFixDialog(
        diagnosis = result?.getOrNull(),
        error = result?.exceptionOrNull()?.let { it.saidText() ?: it::class.simpleName },
        onFix = { fix -> scope.launch { apply(item, fix); round++ } },
        onDismiss = onDismiss,
        canApply = { it is dev.nitrate.core.playback.PlaybackFix.Change || it is dev.nitrate.core.playback.PlaybackFix.UseVersion },
        report = dev.nitrate.tv.ui.pages.LocalTvContainer.current,
    )
}

/** A show's own title theme: changing each visit, or one treatment always. */
@Composable
private fun TitleThemeDialog(current: dev.nitrate.core.themes.TitleThemeChoice, save: suspend (dev.nitrate.core.themes.TitleThemeChoice) -> Unit, onDismiss: () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val first = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss) {
        Text(stringResource(R.string.details_more_title_theme), style = MaterialTheme.typography.headlineSmall)
        dev.nitrate.core.themes.TitleThemeChoice.offered.forEach { choice ->
            ListItem(
                selected = choice == current,
                onClick = { scope.launch { save(choice); onDismiss() } },
                headlineContent = { Text(choice.label.text()) },
                supportingContent = if (choice == current) { { Text(dev.nitrate.core.words.words("ttheme_in_use").text()) } } else null,
                modifier = if (choice == current) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
    TakeFocus(first)
}
