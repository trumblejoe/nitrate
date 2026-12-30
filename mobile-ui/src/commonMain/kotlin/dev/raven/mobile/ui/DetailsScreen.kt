package dev.raven.mobile.ui

import androidx.compose.material.icons.automirrored.filled.List
import dev.raven.android.words.text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import dev.raven.mobile.ui.res.catch_up_screen_name
import dev.raven.mobile.ui.res.cancel
import dev.raven.mobile.ui.res.library_screens_customize
import dev.raven.mobile.ui.res.style_your_own
import dev.raven.mobile.ui.res.make_track_entry
import dev.raven.mobile.ui.res.unwanted_preview_entry
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.launch
import dev.raven.core.pages.facts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.raven.android.viewmodel.DetailsViewModel
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatClock
import dev.raven.core.model.formatOneDecimal
import dev.raven.core.model.formatRuntime
import dev.raven.mobile.platform.rememberArtworkColor
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.details_parts_chapters
import androidx.compose.foundation.layout.navigationBars
import dev.raven.android.viewmodel.DetailsState
import dev.raven.android.viewmodel.inRewatch
import dev.raven.mobile.ui.res.make_tracks_entry_season
import dev.raven.mobile.ui.res.make_tracks_entry_show
import dev.raven.mobile.ui.res.details_screen_add_to_list
import dev.raven.mobile.ui.res.details_screen_title_theme
import dev.raven.mobile.ui.res.details_screen_albums
import dev.raven.mobile.ui.res.details_screen_back
import dev.raven.mobile.ui.res.details_screen_by_artist
import dev.raven.mobile.ui.res.details_screen_cast_and_crew
import dev.raven.mobile.ui.res.details_screen_cast_so_far
import dev.raven.mobile.ui.res.details_screen_done
import dev.raven.mobile.ui.res.details_screen_download_more
import dev.raven.mobile.ui.res.details_screen_download_season
import dev.raven.mobile.ui.res.details_screen_downloaded
import dev.raven.mobile.ui.res.details_screen_edit
import dev.raven.mobile.ui.res.details_screen_episodes
import dev.raven.mobile.ui.res.details_screen_extras
import dev.raven.mobile.ui.res.details_screen_favourite
import dev.raven.mobile.ui.res.details_screen_from_year
import dev.raven.mobile.ui.res.details_screen_go_to_season
import dev.raven.mobile.ui.res.details_screen_go_to_show
import dev.raven.mobile.ui.res.details_screen_group_notes
import dev.raven.mobile.ui.res.details_screen_how_it_plays
import dev.raven.mobile.ui.res.details_screen_in_this_collection
import dev.raven.mobile.ui.res.details_screen_in_this_episode
import dev.raven.mobile.ui.res.details_screen_in_this_season
import dev.raven.mobile.ui.res.details_screen_in_this_series
import dev.raven.mobile.ui.res.details_screen_instant_mix
import dev.raven.mobile.ui.res.details_screen_manage
import dev.raven.mobile.ui.res.details_screen_more
import dev.raven.mobile.ui.res.details_screen_more_from
import dev.raven.mobile.ui.res.details_screen_more_like_this
import dev.raven.mobile.ui.res.details_screen_not_started
import dev.raven.mobile.ui.res.details_screen_not_watched_in_group
import dev.raven.mobile.ui.res.details_screen_play
import dev.raven.mobile.ui.res.details_screen_play_on
import dev.raven.mobile.ui.res.details_screen_plot_hidden
import dev.raven.mobile.ui.res.details_screen_episode_number
import dev.raven.mobile.ui.res.details_screen_read
import dev.raven.mobile.ui.res.details_screen_reading
import dev.raven.mobile.ui.res.details_screen_remove
import dev.raven.mobile.ui.res.details_screen_from_start
import dev.raven.mobile.ui.res.details_looks_previous_episode
import dev.raven.mobile.ui.res.details_looks_next_episode
import dev.raven.mobile.ui.res.details_screen_resume_from
import dev.raven.mobile.ui.res.details_screen_season_number
import dev.raven.mobile.ui.res.details_screen_seasons
import dev.raven.mobile.ui.res.details_screen_shuffle
import dev.raven.mobile.ui.res.details_screen_special
import dev.raven.mobile.ui.res.details_screen_the_collection
import dev.raven.mobile.ui.res.details_screen_the_show
import dev.raven.mobile.ui.res.details_screen_this_one
import dev.raven.mobile.ui.res.details_screen_tracks
import dev.raven.mobile.ui.res.details_screen_trailer
import dev.raven.mobile.ui.res.details_screen_version
import dev.raven.mobile.ui.res.details_screen_version_auto
import dev.raven.mobile.ui.res.details_screen_version_auto_best
import dev.raven.mobile.ui.res.details_screen_watch_group
import dev.raven.mobile.ui.res.details_screen_watched
import dev.raven.mobile.ui.res.details_screen_watched_in_group
import dev.raven.mobile.ui.res.details_screen_watching_with
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DetailsScreen(actions: AppActions, itemId: String, seasonId: String?, artKey: String? = null, group: String? = null, playlist: String? = null, collection: String? = null, onShown: (show: String, seasonId: String?) -> Unit = { _, _ -> },
    /** A show's page: the season last looked at from it, brought into sight coming back. */
    lastSeason: String? = null) {
    // Group (entered from a watch group, or picked in the page's pill) or Individual: the page's marks and plays follow it.
    // A show being watched again: its rewatch ([dev.raven.core.playlists.Rewatches]); from a watchlist: its place there; else the user's own marks.
    val playlists = actions.container.playlists
    var viewing by androidx.compose.runtime.saveable.rememberSaveable(itemId) { mutableStateOf(playlists.viewingOf(itemId, group, playlist)) }
    val records by playlists.recordsNow.collectAsState()
    val rewatch = playlists.shownApart(records, viewing)
    val inGroup = viewing?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
    val from = rewatch?.playlistId ?: playlist?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isApart)
    val here = remember(actions, inGroup, from, collection) { actions.fromGroup(inGroup).fromPlaylist(from).fromCollection(collection) }
    androidx.compose.runtime.CompositionLocalProvider(LocalViewing provides Viewing(inGroup, { viewing = it }, rewatch)) {
        // Over the title's artwork: dark in a light system too, so its words stay readable.
        AlwaysDark { DetailsPage(here, itemId, seasonId, artKey, onShown, lastSeason) }
    }
}

@Composable
private fun DetailsPage(actions: AppActions, itemId: String, seasonId: String?, artKey: String?, onShown: (show: String, seasonId: String?) -> Unit, lastSeason: String?) {
    // "More like this" off: the server isn't asked for similar titles at all.
    val similarOn = LocalDisplayPrefs.current.similar
    // What the page's parts need is asked for only when they show (Customize this page → Fine-tune).
    val shownParts = androidx.compose.runtime.rememberUpdatedState(LocalDisplayPrefs.current)
    val rewatch = LocalViewing.current?.rewatch
    val shownRewatch = androidx.compose.runtime.rememberUpdatedState(rewatch)
    val vm = viewModel(key = "details-$itemId") {
        DetailsViewModel(actions.server, itemId, seasonId, actions.container.dataCache, wantsSimilar = { similarOn }, wants = { shownParts.value.shows(it) }, spoilersHidden = { shownParts.value.hideSpoilers },
            opensOn = { episodes -> shownRewatch.value?.let { dev.raven.core.playlists.Rewatches.next(it, episodes) } })
    }
    // A part turned on (or spoilers hidden) after the page opened: what it needs is asked for then.
    androidx.compose.runtime.LaunchedEffect(shownParts.value.detailsOff, shownParts.value.hideSpoilers) { vm.partsChanged() }
    val own by vm.state.collectAsStateWithLifecycle()
    // Watched as the show's rewatch: its marks, resume points and next episode in place of the user's own.
    val state = remember(own, rewatch) { rewatch?.let(own::inRewatch) ?: own }
    // Entered from a watch group: its own marks beside the user's (GroupMarks), one question at most.
    val marker = rememberGroupMarker(actions)
    GroupMarkQuestion(marker)
    // Saved with the screen, so coming back (from the player) counts as coming back.
    var first by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (!first) vm.refresh()
        first = false
        onPauseOrDispose { }
    }

    val item = state.item
    if (item == null) {
        if (state.error != null) ErrorMessage(state.error!!, vm::load) else DetailsPlaceholder()
        return
    }
    // A collection has a page of its own, shaped like a playlist's.
    if (item.kind == ItemKind.BOX_SET) {
        // Opened and played from this collection: what's ahead of the user in it is asked about first.
        CollectionPage(remember(actions, item.id) { actions.fromCollection(item.id) }, item, state.contents, state.inCollection, vm)
        return
    }
    // Customize over this page: from its More, or asked for from Settings. Held here, above what a look rearranges.
    var customizing by remember { mutableStateOf<CustomizePlace?>(null) }
    val asked by CustomizeAsk.title.collectAsState()
    LaunchedEffect(asked) { asked?.takeIf { it.first == item.id }?.let { customizing = it.second; CustomizeAsk.title.value = null } }
    customizing?.let {
        val kind = when {
            item.kind == ItemKind.SERIES -> if (seasonId != null) dev.raven.core.details.DetailsPageKind.SEASON else dev.raven.core.details.DetailsPageKind.SHOW
            else -> dev.raven.core.details.DetailsPageKind.EPISODE
        }
        CustomizeSheet(null, null, onDismiss = { customizing = null }, start = it, titlePage = kind)
    }
    val server = actions.server
    val backdrop = server.backdropUrl(item) ?: server.imageUrl(item, maxHeight = 1080)
    val headerStill = server.backdropUrl(item) == null && spoilerStill(item)
    val tint by rememberArtworkColor(backdrop)
    // The same colour gives the show its own subtitle look (smart styling).
    LaunchedEffect(tint, item.id) { tint?.let { actions.container.noteShowAccent(item, it.toArgb()) } }
    val records by actions.container.downloads.downloads.collectAsState(emptyList())
    val downloaded = remember(records) { records.map { it.itemId }.toSet() }
    val list = rememberLazyListState()
    val bg = MaterialTheme.colorScheme.background
    val prefs = LocalDisplayPrefs.current
    val account by actions.container.account.collectAsState()
    // Watch partners on this show: spoiler hiding goes by whoever is furthest behind.
    val showId = if (item.kind == ItemKind.SERIES) item.id else item.seriesId
    val partnerProgress = rememberPartnerProgress(actions, showId)
    // A season's page (a show's page opened at one of its seasons): named and played as that season,
    // and following the season chips as they change.
    val season = if (item.kind == ItemKind.SERIES && seasonId != null) state.seasons.getOrNull(state.selectedSeason) else null
    // For Back: whose page this is, and the season looked at (its show's page opens there again).
    val seasonShown = if (item.kind == ItemKind.EPISODE) item.seasonId else season?.id
    LaunchedEffect(showId, seasonShown) { if (showId != null) onShown(showId, seasonShown) }
    val seasonEpisodes = state.episodes.filter { season == null || it.seasonId == null || it.seasonId == season.id }
    val playTarget = if (season != null) seasonEpisodes.firstOrNull { !it.user.played && !it.isMissing } ?: seasonEpisodes.firstOrNull()
        else state.nextUp ?: state.episodes.firstOrNull()

    // Drench takes the title's colour while its page is open.
    dev.raven.showviews.look.DrenchFrom(tint)
    // Its dialogs and sheets take the title's colour.
    androidx.compose.runtime.CompositionLocalProvider(LocalPartnerProgress provides partnerProgress, LocalDialogTint provides tint) {
    // Customize this page → Look: films, episodes, shows and seasons in a look (core `DetailsLooks`, as on
    // the TV); Classic keeps the layouts below.
    val look = prefs.detailsStyle.takeIf { it.appliesTo(item) }?.let { dev.raven.core.details.LookPages.forPage(it, item, season != null) }
    // Artwork first: the page resting on its artwork until touched (only looks that fill the screen with it).
    val idle = rememberLookIdle(look?.fades == true) { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 48 }
    val page: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        // The page's parts: the picture and title, the facts and actions, and the rows below. A wide
        // window (a tablet, a phone on its side at 840 dp and up) puts the first two in a column on the
        // left that stays put, with the rows scrolling beside it; narrower, they're one list.
        // Customize this page → Fine-tune, Page arrangement (any theme): centred, or the file's facts in a panel of their own.
        val centred = prefs.detailsLayout == dev.raven.core.pages.DetailsLayout.CENTRED && item.kind != ItemKind.MUSIC_ALBUM && item.kind != ItemKind.MUSIC_ARTIST
        val factsPanel = prefs.detailsLayout == dev.raven.core.pages.DetailsLayout.CATALOGUE
        val align = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null
        // Customize this page → Fine-tune, Show pages and Season pages: how a show's and a season's pages are arranged.
        val showLayout = if (item.kind == ItemKind.SERIES && season == null) prefs.showLayout else dev.raven.core.pages.ShowLayout.CLASSIC
        val seasonLayout = if (season != null) dev.raven.core.details.LookPages.seasonLayout(look, prefs.seasonLayout) else dev.raven.core.pages.SeasonLayout.CLASSIC
        val cinematic = showLayout == dev.raven.core.pages.ShowLayout.CINEMATIC
        // The title: a season's name, an episode's, the show's logo or its name.
        val heroTitle: @Composable () -> Unit = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
                        ) {
                            var logoFailed by remember(item.id) { mutableStateOf(false) }
                            val logo = server.logoUrl(item)?.takeIf { prefs.logos && item.kind != ItemKind.EPISODE && !logoFailed }
                            if (season != null) {
                                ShowCrumb(actions, item)
                                Text(season.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = align)
                            } else if (item.kind == ItemKind.EPISODE) {
                                // Its place in one quiet line above, its own name as the title ("Episode 5" while
                                // it's a spoiler), never a second heading (docs/design.md).
                                EpisodePlace(actions, item, state.seasons.firstOrNull { it.id == item.seasonId }?.name, state)
                                Text(
                                    spoilerSafe(item).name,
                                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                    textAlign = align,
                                )
                            } else if (logo != null) {
                                AsyncImage(logo, item.displayTitle, contentScale = ContentScale.Fit, alignment = if (centred) Alignment.BottomCenter else Alignment.BottomStart,
                                    onSuccess = { if (unreadableLogo(it)) logoFailed = true }, onError = { logoFailed = true },
                                    modifier = Modifier.widthIn(max = if (cinematic) 340.dp else 280.dp).heightIn(max = if (cinematic) 130.dp else 100.dp))
                            } else {
                                Text(item.displayTitle, style = if (cinematic) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = align)
                            }
                            if (item.kind != ItemKind.EPISODE) item.episodeLabel?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White) }
                            // A film's or show's tagline, quietly under its title.
                            if (season == null && item.kind != ItemKind.EPISODE) item.tagline?.takeIf { prefs.tagline }?.let {
                                Text(it, style = MaterialTheme.typography.titleMedium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = Color.White.copy(alpha = 0.85f), textAlign = align)
                            }
                        }
        }
        // A season's own description when it has one, else the show's. Spoiler hiding goes by what
        // the page is about (the season on a season's page): until it's seen, the description waits.
        val about: @Composable () -> Unit = {
            (season?.overview?.takeIf { it.isNotBlank() } ?: item.overview)?.takeIf { prefs.overview }?.let { overview ->
                var revealed by remember(item.id, season?.id) { mutableStateOf(false) }
                if (!descriptionHidden(season ?: item) || revealed) ExpandableText(overview, LocalLookAlign.current ?: align)
                else QuietLink(stringResource(Res.string.details_screen_plot_hidden), RavenIcons.Hidden) { revealed = true }
            }
        }
        // Everything to do beside Play, in the fixed order (docs/design.md): Watched or the group's mark,
        // Favourite, Download, Play on, then More.
        val otherButtons: @Composable () -> Unit = {
            // What everyone knows by its mark is a round icon (its name spoken), on every look (docs/design.md).
            val music = item.kind == ItemKind.MUSIC_ALBUM || item.kind == ItemKind.MUSIC_ARTIST
            val trailer = state.extras.firstOrNull { it.extraType == "Trailer" }
            val uri = androidx.compose.ui.platform.LocalUriHandler.current
            // The trailer (the server's own file, else the first on the web), under More.
            val onTrailer: (() -> Unit)? = if (trailer == null && item.remoteTrailers.isEmpty()) null else {
                { if (trailer != null) actions.play(trailer, true) else runCatching { uri.openUri(item.remoteTrailers.first().url) } }
            }
            // Individual: the check (the user's own Watched); Group: the people mark (the group's), never both.
            // In a rewatch or a watchlist the check is that one's; a season's page marks that season.
            val marked = season ?: item
            if (!music && LocalViewing.current?.groupId == null) RoundAction(
                Icons.Default.Check, stringResource(Res.string.details_screen_watched), active = marked.user.played, iconOnly = true,
                onClick = {
                    if (rewatch == null) vm.togglePlayed()
                    else vm.toggleInRewatch(marked.user.played) { it, watched -> actions.container.playlists.markIn(rewatch.playlistId, it, watched) }
                },
            )
            if (!music) GroupMarkAction(actions, item, marker)
            RoundAction(if (item.user.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, stringResource(Res.string.details_screen_favourite), onClick = vm::toggleFavorite, active = item.user.isFavorite, iconOnly = true)
            if (item.isPlayable) DownloadAction(actions, item, iconOnly = true)
            // Send it to the TV (or another of your devices) and control it from here.
            var playingOn by remember { mutableStateOf(false) }
            val sendable = if (item.kind == ItemKind.SERIES) playTarget else item.takeIf { it.isPlayable }
            if (sendable != null) RoundAction(RavenIcons.Tv, stringResource(Res.string.details_screen_play_on), iconOnly = true, onClick = { playingOn = true })
            if (playingOn && sendable != null) PlayOnDialog(actions, sendable, sendable.user.positionMs, onDismiss = { playingOn = false })
            var more by remember { mutableStateOf(false) }
            // Watching the show again, on the user's own page (never a group's).
            val underWay = actions.container.playlists.rewatchIn(actions.container.playlists.recordsNow.collectAsState().value, showId) != null
            val rewatches = if (LocalViewing.current?.groupId != null || dev.raven.core.playlists.PlaylistRuns.isListed(rewatch?.playlistId)) emptyList()
                else dev.raven.core.playlists.Rewatches.choices(item, season, if (season != null) seasonEpisodes else state.allEpisodes, underWay, prefs.easyMode)
            val rewatchControl = rememberRewatchControl(actions, showId, (season ?: item).id, underWay)
            RoundAction(Icons.Default.MoreVert, stringResource(Res.string.details_screen_more), iconOnly = true, onClick = { more = true })
            // Manage: admins, and metadata editors for titles in their libraries (the Companion says).
            val canManage by produceState(account?.isAdmin == true, item.id, account) { value = actions.container.canManageMetadata(item.id) }
            if (more) DetailsMoreSheet(actions, item, canManage = canManage, music = music, places = placesOf(actions, item, season, state.seasons), playTarget = playTarget, onTrailer = onTrailer, rewatches = rewatches, onRewatch = rewatchControl::choose, onCustomize = { customizing = CustomizePlace.TITLE }.takeIf { !music && !prefs.easyMode }) { more = false }
        }
        // A page in a look: the words, Play and everything to do in the look's arrangement.
        val lookHeader: @Composable (dev.raven.core.details.DetailsStyle, Boolean) -> Unit = { style, wide ->
            val target = if (item.kind == ItemKind.SERIES) playTarget else item.takeIf { it.isPlayable }
            val letterbox = style.top == dev.raven.core.details.DetailsTop.LETTERBOX
            val name = when {
                season != null -> season.name.ifBlank { stringResource(Res.string.details_screen_season_number, season.indexNumber.toString()) }
                item.kind == ItemKind.EPISODE -> spoilerSafe(item).name
                else -> item.displayTitle
            }
            val own = item.kind != ItemKind.EPISODE && season == null
            val title: @Composable () -> Unit = {
                if (item.kind != ItemKind.EPISODE) LookTitle(item, name, style.title, server.logoUrl(item).takeIf { own && prefs.logos }, item.studios.firstOrNull(), item.tagline?.takeIf { prefs.tagline && own }, centred = letterbox)
                else {
                    // An episode: the ones either side as a pair of arrows after its name, so moving through a season
                    // turns pages and the name starts on the edge every other line does (no episode is drawn in the
                    // letterbox's centred band, `LookPages.forPage`).
                    val (before, after) = if (prefs.shows(dev.raven.core.details.DetailsPart.NEIGHBOURS)) dev.raven.core.details.DetailsFacts.neighbours(item, state.allEpisodes) else null to null
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f, fill = false)) { LookTitle(item, name, style.title, null, item.studios.firstOrNull(), null, centred = letterbox) }
                        if (before != null || after != null) Spacer(Modifier.width(4.dp))
                        before?.let { b -> RoundAction(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(Res.string.details_looks_previous_episode, dev.raven.core.details.DetailsFacts.label(b).text()), iconOnly = true, onClick = { actions.open(b) }) }
                        after?.let { a -> RoundAction(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(Res.string.details_looks_next_episode, dev.raven.core.details.DetailsFacts.label(a).text()), iconOnly = true, onClick = { actions.open(a) }) }
                    }
                }
            }
            LookFrame(
                style, poster = season?.takeIf { it.images.primary != null } ?: item, art = item, server = server, wide = wide, title = title,
                faded = { idle.amount.value },
                words = { inBand ->
                    // Where it belongs above the title: an episode's show and season, a season's show.
                    if (item.kind == ItemKind.EPISODE) EpisodePlace(actions, item, state.seasons.firstOrNull { it.id == item.seasonId }?.name, state, neighbours = false)
                    if (season != null) ShowCrumb(actions, item)
                    if (!inBand) title()
                    val lineAlign = if (inBand) androidx.compose.ui.text.style.TextAlign.Center else null
                    if (season != null) SeasonFactsLine(seasonEpisodes) else FactsLine(item, lineAlign, ratings = !dev.raven.core.details.LookPages.rings(style))
                    LookRings(style, item)
                    LookBillingBlock(style, item, centred = inBand)
                    about()
                    if (season == null && item.kind == ItemKind.SERIES) ShowFacts(item, state, inBand)
                    // Credits and history sit close together, a step apart from the story.
                    if (item.isPlayable) Column(verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = if (inBand) Alignment.CenterHorizontally else Alignment.Start) {
                        if (!style.has(dev.raven.core.details.DetailsTouch.BILLING_BLOCK)) CreditsLine(item)
                        HistoryLine(item, state.watches)
                    }
                },
                actions = {
                    // Group or Individual, and where the others are.
                    ViewingPill(actions, item, finished = dev.raven.core.playlists.Rewatches.finished(item, state.allEpisodes))
                    val enteredGroup = LocalViewing.current?.groupId
                    val notStarted = stringResource(Res.string.details_screen_not_started)
                    partnerProgress.filter { enteredGroup == null || it.groupId == enteredGroup }.groupBy { it.groupId }.values.forEach { group ->
                        Text(stringResource(Res.string.details_screen_watching_with, group.joinToString(", ") { "${it.userName} (${it.last ?: notStarted})" }), style = MaterialTheme.typography.labelLarge, color = accentTextColor())
                    }
                    PlayKey(actions, target)
                    LookPlay(style, item, target, server) { target?.let { actions.playFromDetails(it, false) } }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, if (letterbox) Alignment.CenterHorizontally else Alignment.Start),
                        verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(),
                    ) {
                        if ((target?.user?.positionMs ?: 0L) > 0 && target != null) RoundAction(Icons.Default.Refresh, stringResource(Res.string.details_screen_from_start), iconOnly = true, onClick = { actions.playFromDetails(target, true) })
                        otherButtons()
                    }
                    if (item.versions.size > 1) VersionChooser(item)
                    // What Play starts with, and a way to change it.
                    target?.let { TrackLine(actions, it, chat = actions.container.detailsChat(LocalViewing.current?.groupId), quiet = true) }
                },
            )
        }
        val hero: @Composable (wide: Boolean) -> Unit = { wide ->
            if (look != null) lookHeader(look, wide) else when (showLayout) {
                dev.raven.core.pages.ShowLayout.POSTER -> Box(Modifier.fillMaxWidth()) {
                    // The artwork faint behind the poster and its facts.
                    AsyncImage(backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().graphicsLayer { alpha = 0.3f }.fadeBottom(0.4f))
                    PosterHeader(item, state, server, wide, heroTitle)
                }
                dev.raven.core.pages.ShowLayout.MAGAZINE -> MagazineHeader(item, state, backdrop, heroTitle)
                else -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val heroHeight = when {
                        // Cinematic: the artwork fills most of the screen, the title large over it.
                        cinematic && wide -> (maxWidth * 0.9f).coerceIn(320.dp, 620.dp)
                        cinematic -> (maxWidth * 1.5f).coerceIn(460.dp, 760.dp)
                        wide -> (maxWidth * 0.62f).coerceIn(240.dp, 420.dp)
                        else -> (maxWidth * 1.05f).coerceIn(340.dp, 560.dp)
                    }
                    Box(Modifier.fillMaxWidth().height(heroHeight)) {
                        AsyncImage(
                            backdrop,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            // An episode's own still (no backdrop to show instead) blurs while it would give something away.
                            modifier = Modifier.fillMaxSize().sharedArtwork(artKey).then(if (headerStill) Modifier.blur(dev.raven.core.partners.Spoilers.BLUR_DP.dp) else Modifier).fadeBottom(0.55f).graphicsLayer {
                                if (wide) return@graphicsLayer
                                // Parallax: the picture scrolls at half speed and fades as it leaves.
                                val scrolled = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else size.height
                                translationY = scrolled * 0.5f
                                alpha = 1f - (scrolled / size.height).coerceIn(0f, 1f) * 0.6f
                            },
                        )
                        // Theme video: the title's own (or its show's), silent and looping, fading in over the artwork (off unless chosen).
                        ThemeVideoLayer(actions, item, MaterialTheme.colorScheme.background, Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to scrim(0.53f), 0.25f to Color.Transparent, 1f to Color.Transparent)))
                        if (cinematic) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to scrim(0.8f))))
                        // Title theme: the title's own ClearArt standing beside the title, lit in its colour.
                        if (dev.raven.core.themes.TitleThemes.detailsWanted(prefs, showLayout, item)) server.clearArtUrl(item)?.let { cutout ->
                            // A different treatment each visit (kept while the page is in the back stack, so coming back from the player is the same visit).
                            val treatment = dev.raven.showviews.look.rememberTitleTreatment(actions.container.titleThemes, dev.raven.core.themes.themeOwnerId(item), item.id)
                            dev.raven.showviews.look.TitleCutout(cutout, tint, Modifier.align(Alignment.BottomEnd).fillMaxHeight(0.82f).fillMaxWidth(0.62f).padding(end = 8.dp, bottom = 8.dp), rim = 4.dp,
                                treatment = treatment, still = dev.raven.core.themes.TitleThemes.still(prefs))
                        }
                        Box(Modifier.align(if (centred) Alignment.BottomCenter else Alignment.BottomStart).padding(horizontal = ScreenPadding)) { heroTitle() }
                    }
                }
            }
        }
        val wide = wideDetails()
        val facts: @Composable () -> Unit = {
            if (look != null) Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp).graphicsLayer { alpha = 1f - idle.amount.value }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Under the buttons: the file's details and how the dialogue sits (the rest is in the look's header).
                if (item.isPlayable) { if (factsPanel) TechnicalPanel(item) else TechnicalLines(item) }
                if (item.isPlayable) MixPanel(server, item)
                state.actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            } else
                Column(
                    Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    // What it is, the facts on one line, the story, then who made it (docs/design.md).
                    val ownHeader = showLayout == dev.raven.core.pages.ShowLayout.POSTER || showLayout == dev.raven.core.pages.ShowLayout.MAGAZINE
                    // A season: its own facts line in place of the show's facts.
                    if (season != null) SeasonFactsLine(seasonEpisodes)
                    // Poster and tabs and Magazine give the show's year, rating and numbers in their own headers.
                    else if (!ownHeader) FactsLine(item, align)
                    else if (item.genres.isNotEmpty() && prefs.genres) Text(item.genres.take(4).joinToString(", "), color = Color.White.copy(alpha = 0.72f), style = MaterialTheme.typography.titleSmall, textAlign = align)
                    // Narrow, the description follows the facts; wide, it heads the column beside them.
                    if (!wide) about()
                    // The parts each user can turn off: a show's airing, network and progress; a film's or
                    // episode's credits and history.
                    if (item.kind == ItemKind.SERIES && season == null) ShowFacts(item, state, centred)
                    if (item.isPlayable) { CreditsLine(item); HistoryLine(item, state.watches) }
                    val music = item.kind == ItemKind.MUSIC_ALBUM || item.kind == ItemKind.MUSIC_ARTIST
                    if (item.kind == ItemKind.MUSIC_ALBUM) item.albumArtist?.let { artist ->
                        val artistId = item.albumArtistId
                        Text(
                            stringResource(Res.string.details_screen_by_artist, artist),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = if (artistId != null) Modifier.pressable({ actions.nav.openDetails(DetailsRoute(artistId)) }) else Modifier,
                        )
                    }
                    // Group or Individual: the page's pill (a title in one of the user's groups), and where the others are.
                    ViewingPill(actions, item, finished = dev.raven.core.playlists.Rewatches.finished(item, state.allEpisodes))
                    val enteredGroup = LocalViewing.current?.groupId
                    val notStarted = stringResource(Res.string.details_screen_not_started)
                    partnerProgress.filter { enteredGroup == null || it.groupId == enteredGroup }.groupBy { it.groupId }.values.forEach { group ->
                        Text(
                            stringResource(Res.string.details_screen_watching_with, group.joinToString(", ") { "${it.userName} (${it.last ?: notStarted})" }),
                            style = MaterialTheme.typography.labelLarge, color = accentTextColor(),
                        )
                    }
                    if (!music) PlaySection(actions, item, playTarget)
                    // A show: when what Play starts would end (a film's or episode's end time is in its facts line).
                    if (!music && item.kind == ItemKind.SERIES) FinishTime(playTarget)
                    // Everything else to do, in the fixed order, names inside the buttons; the rest under More.
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, if (centred) Alignment.CenterHorizontally else Alignment.Start), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        otherButtons()
                    }
                    if (item.versions.size > 1) VersionChooser(item)
                    // The tracks Play starts with, and a way to change them (a show's page: its next episode).
                    if (!music) (if (item.isPlayable) item else playTarget)?.let { TrackLine(actions, it, chat = actions.container.detailsChat(LocalViewing.current?.groupId), quiet = true) }
                    if (item.isPlayable && !music) { if (factsPanel) TechnicalPanel(item) else TechnicalLines(item) }
                    // How the dialogue sits in the mix, once the Companion has measured it.
                    if (item.isPlayable && !music) MixPanel(server, item)
                    // A change the server refused, and why (the marks stay as the server has them).
                    state.actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        // An episode's people are its credits (none while it's a spoiler); a show's, with spoilers
        // hidden, only those met so far ("Cast so far").
        val episodeHidden = item.kind == ItemKind.EPISODE && (!prefs.shows(dev.raven.core.details.DetailsPart.CREDITS) || spoilerSafe(item).spoiler)
        val safeAll = spoilerSafe(state.allEpisodes)
        val castSoFar = if (item.kind == ItemKind.SERIES && season == null && prefs.shows(dev.raven.core.details.DetailsPart.CAST_SO_FAR) && safeAll.any { it.spoiler })
            dev.raven.core.details.DetailsFacts.castSoFar(item, state.allEpisodes, state.episodePeople) { e -> safeAll.firstOrNull { it.id == e.id }?.spoiler == false } else null
        // Poster and tabs: the show's rows one at a time, under tabs.
        val tabbed = showLayout == dev.raven.core.pages.ShowLayout.POSTER
        var shownTab by androidx.compose.runtime.saveable.rememberSaveable(item.id) { mutableStateOf(0) }
        // List with preview and Timeline: the episode shown large (Play's until one is tapped).
        var chosenId by androidx.compose.runtime.saveable.rememberSaveable(season?.id) { mutableStateOf<String?>(null) }
        fun androidx.compose.foundation.lazy.LazyListScope.rows() {
            val people = (castSoFar ?: item.people).filter { it.imageTag != null || it.role != null }.take(20).takeIf { prefs.cast && !episodeHidden }.orEmpty()
            val tabs = if (!tabbed) emptyList() else listOfNotNull(
                ShowTab.SEASONS.takeIf { state.seasons.isNotEmpty() },
                ShowTab.CAST.takeIf { people.isNotEmpty() },
                ShowTab.EXTRAS.takeIf { state.extras.isNotEmpty() },
                ShowTab.SIMILAR.takeIf { state.similar.isNotEmpty() && prefs.similar },
            )
            val tab = tabs.firstOrNull { it.ordinal == shownTab } ?: tabs.firstOrNull()
            fun shows(t: ShowTab) = !tabbed || tab == t
            fun castRow() {
                if (people.isEmpty() || !shows(ShowTab.CAST)) return
                // Faces: the leading cast as round pictures (a look's touch).
                if (look?.has(dev.raven.core.details.DetailsTouch.FACES) == true) item(key = "cast") {
                    LookFaces(actions, people, if (castSoFar != null) stringResource(Res.string.details_screen_cast_so_far) else if (item.kind == ItemKind.EPISODE) stringResource(Res.string.details_screen_in_this_episode) else stringResource(Res.string.details_screen_cast_and_crew))
                } else item(key = "cast") {
                    Column(Modifier.padding(top = if (tabbed) 12.dp else 28.dp)) {
                        if (!tabbed) SectionHeader(if (castSoFar != null) stringResource(Res.string.details_screen_cast_so_far) else if (item.kind == ItemKind.EPISODE) stringResource(Res.string.details_screen_in_this_episode) else stringResource(Res.string.details_screen_cast_and_crew))
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(people, key = { i, it -> "$i:${it.id}" }) { _, person ->
                                PersonBubble(person, actions) { actions.nav.navigate(PersonRoute(person.id, person.name)) }
                            }
                        }
                    }
                }
            }
            val filmCastFirst = item.kind == ItemKind.MOVIE
            if (tabs.isNotEmpty()) item(key = "tabs") {
                val labels = tabs.map {
                    when (it) {
                        ShowTab.SEASONS -> stringResource(Res.string.details_screen_seasons)
                        ShowTab.CAST -> if (castSoFar != null) stringResource(Res.string.details_screen_cast_so_far) else stringResource(Res.string.details_screen_cast_and_crew)
                        ShowTab.EXTRAS -> stringResource(Res.string.details_screen_extras)
                        ShowTab.SIMILAR -> stringResource(Res.string.details_screen_more_like_this)
                    }
                }
                PillTabs(labels, tabs.indexOf(tab), onSelect = { shownTab = tabs[it].ordinal }, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            // A show's page: its seasons, as cards, each with how far through it the user is.
            if (item.kind == ItemKind.SERIES && season == null && state.seasons.isNotEmpty() && shows(ShowTab.SEASONS)) {
                item(key = "season-cards") {
                    Column(Modifier.padding(top = 12.dp)) {
                        if (!tabbed) SectionHeader(stringResource(Res.string.details_screen_seasons))
                        val seasonsRow = rememberLazyListState()
                        LaunchedEffect(lastSeason) {
                            val at = state.seasons.indexOfFirst { it.id == lastSeason }
                            if (at >= 0 && seasonsRow.layoutInfo.visibleItemsInfo.none { it.index == at }) seasonsRow.scrollToItem(at)
                        }
                        LazyRow(state = seasonsRow, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            // How far through each season goes with "Watched so far" (off: just its size).
                            val progress = prefs.shows(dev.raven.core.details.DetailsPart.PROGRESS)
                            items(state.seasons, key = { it.id }) { s ->
                                val seasonNumbered = stringResource(Res.string.details_screen_season_number, s.indexNumber.toString())
                                MediaCard(
                                    dev.raven.core.details.ShowPages.seasonCard(s, withProgress = progress), server.cardImage(s, CardShape.POSTER) ?: server.cardImage(item, CardShape.POSTER), CardShape.POSTER,
                                    onClick = { actions.nav.openDetails(DetailsRoute(item.id, seasonId = s.id, group = actions.groupOf(item), playlist = actions.rewatchOf(item))) }, width = 116.dp,
                                    title = s.name.ifBlank { seasonNumbered },
                                    subtitle = (if (progress) dev.raven.core.details.ShowPages.seasonLine(s) else dev.raven.core.details.ShowPages.seasonSize(s)).text().ifEmpty { null },
                                    onPlay = actions.cardPlay(s),
                                )
                            }
                        }
                        DownloadAsYouWatch(actions, item.id, item.name, Modifier.padding(start = ScreenPadding, top = 10.dp))
                    }
                }
            }
            // A season's page: its episodes, one under another; an episode's page: the rest of its season (and the show's other seasons).
            if ((season != null || item.kind == ItemKind.EPISODE) && state.seasons.isNotEmpty()) {
                val timeline = seasonLayout == dev.raven.core.pages.SeasonLayout.TIMELINE
                // Download the season (or the rest of it): a link of its own, or on Timeline a round mark after the
                // seasons' numbers.
                val downloadSeason: @Composable (Boolean) -> Unit = { round ->
                    val missing = state.episodes.filter { it.id !in downloaded }
                    var picking by remember { mutableStateOf(false) }
                    if (missing.isNotEmpty()) {
                        val words = if (missing.size == state.episodes.size) stringResource(Res.string.details_screen_download_season) else pluralStringResource(Res.plurals.details_screen_download_more, missing.size, missing.size)
                        if (round) RoundAction(RavenIcons.Download, words, iconOnly = true, onClick = { picking = true })
                        else Row(
                            Modifier.padding(start = ScreenPadding, top = 10.dp).clip(pillShape()).pressable({ picking = true }).padding(vertical = 6.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(RavenIcons.Download, null, tint = accentColor(), modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(words, color = accentTextColor(), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    if (picking) {
                        val season = state.seasons.getOrNull(state.selectedSeason)?.name.orEmpty()
                        DownloadDialog(actions, missing, "${item.name} · $season") { picking = false }
                    }
                }
                item(key = "seasons") {
                    Column(Modifier.padding(top = 12.dp)) {
                        // A season's own page on Timeline needs no heading: the season's numbers say where it is.
                        if (item.kind == ItemKind.EPISODE) SectionHeader(stringResource(Res.string.details_screen_in_this_season))
                        else if (!timeline) SectionHeader(stringResource(Res.string.details_screen_episodes))
                        if (timeline) SeasonBar(state.seasons, state.selectedSeason, vm::selectSeason) { downloadSeason(true) }
                        else LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.seasons.size) { i ->
                                val selected = i == state.selectedSeason
                                val accent = accentColor()
                                Text(
                                    state.seasons[i].name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) contentOn(accent) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.clip(pillShape())
                                        .background(if (selected) accent else MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .pressable({ vm.selectSeason(i) }).padding(horizontal = 16.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }
                if (!timeline) item(key = "download-season") { downloadSeason(false) }
                // The show's own rule: keep its next episodes here as they're watched.
                if (showId != null) item(key = "download-as-you-watch") {
                    DownloadAsYouWatch(actions, showId, if (item.kind == ItemKind.SERIES) item.name else item.seriesName ?: item.name, Modifier.padding(start = ScreenPadding, top = 4.dp))
                }
                // A season's page: the specials that aired in it among its episodes, where they aired (when wanted).
                val listed = if (season != null && prefs.shows(dev.raven.core.details.DetailsPart.SPECIALS)) dev.raven.core.details.DetailsFacts.seasonWithSpecials(season, state.episodes, state.allEpisodes) else state.episodes
                val upNextId = playTarget?.id
                when (seasonLayout) {
                    // List with preview: the chosen episode large, then every episode as one short line.
                    dev.raven.core.pages.SeasonLayout.LIST -> {
                        item(key = "episode-preview") {
                            val safe = spoilerSafe(listed)
                            (safe.firstOrNull { it.id == chosenId } ?: safe.firstOrNull { it.id == upNextId } ?: safe.firstOrNull())?.let {
                                EpisodePreview(actions, it, it.id == upNextId, withPicture = true, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp))
                            }
                        }
                        items(listed, key = { "line-${it.id}" }) { episode ->
                            val shown = chosenId ?: upNextId ?: listed.firstOrNull()?.id
                            EpisodeLine(actions, spoilerSafe(episode), upNext = episode.id == upNextId, chosen = episode.id == shown, onClick = { chosenId = episode.id })
                        }
                    }
                    // Timeline: large pictures in a row, the chosen one described under its own picture.
                    dev.raven.core.pages.SeasonLayout.TIMELINE -> item(key = "episode-strip") {
                        val safe = spoilerSafe(listed)
                        val chosen = safe.firstOrNull { it.id == chosenId } ?: safe.firstOrNull { it.id == upNextId } ?: safe.firstOrNull()
                        Column(Modifier.padding(top = 14.dp)) {
                            EpisodeStrip(actions, safe, safe.firstOrNull { it.id == upNextId }, chosen, onChoose = { chosenId = it.id }, tileWidth = if (wide) 300.dp else 260.dp)
                        }
                    }
                    // Poster and grid: the season's poster and progress, then its episodes in a grid.
                    dev.raven.core.pages.SeasonLayout.GRID -> {
                        if (season != null) item(key = "season-poster") { SeasonPosterLine(actions, item, season, seasonEpisodes) }
                        val columns = if (wide) 3 else 2
                        items(listed.chunked(columns), key = { row -> "grid-${row.first().id}" }) { row ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding - 4.dp, vertical = 4.dp)) {
                                spoilerSafe(row).forEach { episode ->
                                    EpisodeTile(actions, episode, upNext = episode.id == upNextId, onClick = { actions.open(episode, "ep-${episode.id}") }, modifier = Modifier.weight(1f))
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    else -> items(listed, key = { "ep-${it.id}" }) { episode -> EpisodeCard(actions, episode, episode.id in downloaded, thisOne = episode.id == item.id, marker = marker) }
                }
            }
            // A film's cast comes first under its buttons (who's in it is what people look for first); a show's
            // comes after its seasons, an episode's after the season.
            if (filmCastFirst) castRow()
            // A film's collection (its saga), in release order, this one marked.
            if (state.collection.isNotEmpty()) {
                item(key = "collection") {
                    Column(Modifier.padding(top = 28.dp)) {
                        SectionHeader(stringResource(Res.string.details_screen_the_collection))
                        val start = state.collection.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                        LazyRow(
                            state = rememberLazyListState((start - 1).coerceAtLeast(0)),
                            contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.collection, key = { it.id }) { f ->
                                val key = "collection-${item.id}-${f.id}"
                                MediaCard(
                                    f, server.cardImage(f, CardShape.POSTER), CardShape.POSTER, onClick = { if (f.id != item.id) actions.open(f, key) }, width = 116.dp, sharedKey = key,
                                    title = f.name, subtitle = if (f.id == item.id) stringResource(Res.string.details_screen_this_one) else f.productionYear?.toString(),
                                    onPlay = actions.cardPlay(f),
                                )
                            }
                        }
                    }
                }
            }
            // A film's or episode's chapters (Customize this page → Fine-tune, Chapters).
            if (item.isPlayable && item.chapters.size > 1 && prefs.shows(dev.raven.core.details.DetailsPart.CHAPTERS)) {
                item(key = "chapters") {
                    // Filmstrip: the chapters on a strip of film.
                    if (look?.has(dev.raven.core.details.DetailsTouch.FILMSTRIP) == true) LookFilmstrip(actions, item, stringResource(Res.string.details_parts_chapters))
                    else ChaptersRow(actions, item)
                }
            }
            if (!filmCastFirst) castRow()
            if (item.kind == ItemKind.MUSIC_ALBUM || item.kind == ItemKind.MUSIC_ARTIST) {
                item(key = "music-actions") {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    val tracks = state.tracks
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tracks.isNotEmpty()) {
                            PillButton(stringResource(Res.string.details_screen_play), Icons.Default.PlayArrow, primary = true, onClick = { actions.playItems(tracks) })
                            PillButton(stringResource(Res.string.details_screen_shuffle), null, primary = false, onClick = { actions.playItems(tracks, shuffle = true) })
                        }
                        PillButton(stringResource(Res.string.details_screen_instant_mix), null, primary = tracks.isEmpty(), onClick = {
                            scope.launch { vm.instantMix().takeIf { it.isNotEmpty() }?.let { mix -> actions.playItems(mix) } }
                        })
                        // The album's songs as they are, to play with no connection.
                        if (tracks.isNotEmpty()) MusicDownloadButton(actions, tracks, playlist = false)
                    }
                }
            }
            if (state.tracks.isNotEmpty()) {
                item(key = "tracks-header") { Column(Modifier.padding(top = 20.dp)) { SectionHeader(pluralStringResource(Res.plurals.details_screen_tracks, state.tracks.size, state.tracks.size)) } }
                items(state.tracks.size, key = { "track-" + state.tracks[it].id }) { i ->
                    val t = state.tracks[i]
                    Row(
                        Modifier.fillMaxWidth().pressable({ actions.playItems(state.tracks, start = i) }).padding(horizontal = ScreenPadding, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("${t.indexNumber ?: i + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val by = t.artists.joinToString().takeIf { it.isNotBlank() && it != item.albumArtist }
                            if (by != null) Text(by, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        t.runtimeMs?.takeIf { prefs.runtime }?.let { Text(dev.raven.core.model.formatClock(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (state.albums.isNotEmpty()) {
                item(key = "albums") {
                    Column(Modifier.padding(top = 28.dp)) {
                        SectionHeader(stringResource(Res.string.details_screen_albums))
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.albums, key = { it.id }) { a ->
                                val key = "albums-${item.id}-${a.id}"
                                MediaCard(a, server.cardImage(a, CardShape.SQUARE), CardShape.SQUARE, title = a.name, subtitle = a.productionYear?.toString(), onClick = { actions.open(a, key) }, width = 140.dp, sharedKey = key)
                            }
                        }
                    }
                }
            }
            if (state.issues.isNotEmpty()) {
                item(key = "issues") {
                    Column(Modifier.padding(top = 28.dp)) {
                        SectionHeader(stringResource(Res.string.details_screen_in_this_series))
                        val start = state.issues.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                        LazyRow(
                            state = androidx.compose.foundation.lazy.rememberLazyListState((start - 1).coerceAtLeast(0)),
                            contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.issues, key = { it.id }) { b ->
                                val key = "issues-${item.id}-${b.id}"
                                MediaCard(
                                    b, server.cardImage(b, CardShape.POSTER), CardShape.POSTER, onClick = { if (b.id != item.id) actions.open(b, key) }, width = 110.dp, sharedKey = key,
                                    title = dev.raven.core.comics.ComicSeries.label(b),
                                    subtitle = when { b.id == item.id -> stringResource(Res.string.details_screen_this_one); b.user.played -> stringResource(Res.string.details_screen_read); dev.raven.core.comics.ComicSeries.inProgress(b) -> stringResource(Res.string.details_screen_reading); else -> null },
                                )
                            }
                        }
                    }
                }
            }
            if (state.contents.isNotEmpty()) {
                item(key = "contents") {
                    var removing by remember { mutableStateOf(false) }
                    Column(Modifier.padding(top = 28.dp)) {
                        SectionHeader(stringResource(Res.string.details_screen_in_this_collection)) {
                            if (account?.canManageCollections == true) androidx.compose.material3.TextButton(onClick = { removing = !removing }) { Text(if (removing) stringResource(Res.string.details_screen_done) else stringResource(Res.string.details_screen_edit)) }
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.contents, key = { it.id }) { m ->
                                val key = "contents-${item.id}-${m.id}"
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    MediaCard(m, server.cardImage(m, CardShape.POSTER), CardShape.POSTER, onClick = { actions.open(m, key) }, width = 116.dp, sharedKey = key, onPlay = actions.cardPlay(m))
                                    if (removing) androidx.compose.material3.TextButton(onClick = { vm.removeFromCollection(m) }) { Text(stringResource(Res.string.details_screen_remove), color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
            if (state.extras.isNotEmpty() && shows(ShowTab.EXTRAS)) {
                item(key = "extras") {
                    Column(Modifier.padding(top = if (tabbed) 12.dp else 28.dp)) {
                        if (!tabbed) SectionHeader(stringResource(Res.string.details_screen_extras))
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.extras, key = { it.id }) { x ->
                                MediaCard(
                                    x, server.cardImage(x, CardShape.WIDE), CardShape.WIDE,
                                    onClick = { actions.play(x, true) },
                                    width = 220.dp, title = x.name, subtitle = listOfNotNull(x.extraType, x.runtimeMs?.let { dev.raven.core.model.formatRuntime(it).text() }).joinToString(" · "),
                                )
                            }
                        }
                    }
                }
            }
            if (state.similar.isNotEmpty() && prefs.similar && shows(ShowTab.SIMILAR)) {
                item(key = "similar") {
                    Column(Modifier.padding(top = if (tabbed) 12.dp else 28.dp)) {
                        if (!tabbed) SectionHeader(stringResource(Res.string.details_screen_more_like_this))
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(state.similar, key = { it.id }) { s ->
                                val key = "similar-${item.id}-${s.id}"
                                MediaCard(s, server.cardImage(s, CardShape.POSTER), CardShape.POSTER, onClick = { actions.open(s, key) }, width = 116.dp, sharedKey = key, onPlay = actions.cardPlay(s))
                            }
                        }
                    }
                }
            }
        }
        if (!wide) {
            LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomInset(40.dp))) {
                item(key = "hero") { hero(false) }
                item(key = "facts") { facts() }
                rows()
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.42f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = bottomInset(40.dp))) {
                    hero(true)
                    facts()
                }
                LazyColumn(
                    state = list,
                    modifier = Modifier.weight(0.58f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = 24.dp, bottom = bottomInset(40.dp)),
                ) {
                    if (look == null) item(key = "about") { Box(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp)) { about() } }
                    rows()
                }
            }
        }
        BackButton(
            stringResource(Res.string.details_screen_back), onBack = { actions.nav.popBackStack() },
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 8.dp, top = 4.dp),
            tint = Color.White, container = scrim(0.40f),
        )
    }
    if (look != null) LookTint(tint) {
        LookBackdrop(look, item, server, tint, Modifier.lookIdle(idle), faded = { idle.amount.value }) {
            page()
            LookIdleTitle(season?.name ?: spoilerSafe(item).name, idle, Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.navigationBars))
        }
    } else TintedBackdrop(tint, strength = 0.32f) { page() }
}
}


/** The big Play (or Resume) button, with progress and "From start" when part-watched. */
@Composable
private fun PlaySection(actions: AppActions, item: MediaItem, seriesTarget: MediaItem?) {
    // A comic: Read (or Continue at the page left off), in the reader.
    if (item.kind == ItemKind.BOOK) {
        PillButton(
            dev.raven.core.comics.ComicProgress.readLabel(item).text(), Icons.Default.PlayArrow, primary = true,
            onClick = { actions.nav.navigate(ComicRoute(item.id)) }, modifier = Modifier.fillMaxWidth(),
        )
        ComicInfoButton(actions, item)
        return
    }
    val target = if (item.kind == ItemKind.SERIES) seriesTarget else item.takeIf { it.isPlayable }
    val resumeMs = target?.user?.positionMs ?: 0L
    val label = when {
        target == null -> stringResource(Res.string.details_screen_play)
        // A show or season: "Play S2:E4", or "Continue S2:E4" part-way through it.
        item.kind == ItemKind.SERIES -> dev.raven.core.details.ShowPages.playLabel(target)
        resumeMs > 0 -> stringResource(Res.string.details_screen_resume_from, formatClock(resumeMs))
        else -> stringResource(Res.string.details_screen_play)
    }
    PlayKey(actions, target)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton(label, Icons.Default.PlayArrow, primary = true, onClick = { target?.let { actions.playFromDetails(it, false) } }, modifier = Modifier.weight(1f))
            if (resumeMs > 0 && target != null) RoundAction(Icons.Default.Refresh, stringResource(Res.string.details_screen_from_start), iconOnly = true, onClick = { actions.playFromDetails(target, true) })
        }
        val pct = target?.user?.playedPercentage?.toFloat()?.div(100f)
        if (pct != null && pct > 0f && !target.user.played) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(pct).height(4.dp).background(accentColor()))
                }
                timeLeft(target)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp)) }
            }
        }
    }
}

/** A keyboard's P on this page (the PC): Play for [target], when no focused card takes it first. */
@Composable
internal fun PlayKey(actions: AppActions, target: MediaItem?) {
    val currentTarget by androidx.compose.runtime.rememberUpdatedState(target)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val play: () -> Unit = { currentTarget?.let { actions.playFromDetails(it, false) } }
        PageKeys.play = play
        onDispose { if (PageKeys.play === play) PageKeys.play = null }
    }
}

@Composable
private fun ExpandableText(text: String, align: androidx.compose.ui.text.style.TextAlign? = null) {
    var expanded by remember { mutableStateOf(false) }
    Text(
        text,
        style = LocalLookType.current?.story ?: MaterialTheme.typography.bodyMedium,
        color = if (LocalLookType.current != null) Color.White else Color.White.copy(alpha = 0.85f),
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
        // Tap: more or less; long-press: copy.
        modifier = Modifier.animateContentSize().copyOnLongPress(text) { expanded = !expanded },
    )
}

@Composable
private fun EpisodeCard(actions: AppActions, episode: MediaItem, downloaded: Boolean, thisOne: Boolean = false, marker: GroupMarker? = null) {
    // The episode whose page this is: marked, and tapping it plays it rather than opening it again.
    Column(
        Modifier.fillMaxWidth()
            .then(if (thisOne) Modifier.background(Color.White.copy(alpha = 0.06f)) else Modifier)
            .pressable({ if (thisOne) { if (episode.isPlayable) actions.playFromDetails(episode, false) } else actions.open(episode, "ep-${episode.id}") })
            .padding(horizontal = ScreenPadding, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(148.dp).aspectRatio(16f / 9f).sharedArtwork("ep-${episode.id}").clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp, Color.White.copy(alpha = 0.06f), MaterialTheme.shapes.medium),
            ) {
                val spoiler = spoilerStill(episode)
                actions.server.cardImage(episode, CardShape.WIDE, 240)?.let {
                    AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().then(if (spoiler) Modifier.blur(dev.raven.core.partners.Spoilers.BLUR_DP.dp) else Modifier))
                }
                // Play straight from the list (not an episode the library doesn't have).
                if (episode.isPlayable) Box(
                    Modifier.align(Alignment.Center).size(36.dp).clip(CircleShape).background(scrim(0.53f)).pressable({ actions.playFromDetails(episode, false) }),
                    Alignment.Center,
                ) { Icon(Icons.Default.PlayArrow, stringResource(Res.string.details_screen_play), tint = Color.White) }
                // Entered from a watch group: the tick and progress are the group's, not the user's own.
                val shown = groupMarkFor(actions, episode)?.let { dev.raven.core.partners.GroupMarks.asGroupSees(it, episode) } ?: episode
                val pct = shown.user.playedPercentage?.toFloat()?.div(100f)
                if (pct != null && pct > 0f && !shown.user.played && LocalDisplayPrefs.current.progressBars) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(scrim(0.60f))) {
                        Box(Modifier.fillMaxWidth(pct).height(3.dp).background(accentColor()))
                    }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (downloaded) Badge(RavenIcons.DownloadDone, stringResource(Res.string.details_screen_downloaded))
                    // Group: the people mark (lit when watched in the group); Individual: the check.
                    if (shown !== episode) Badge(RavenIcons.Group, if (shown.user.played) stringResource(Res.string.details_screen_watched_in_group) else stringResource(Res.string.details_screen_not_watched_in_group), lit = shown.user.played)
                    else if (episode.user.played && LocalDisplayPrefs.current.watchedMarks) Badge(Icons.Default.Check, stringResource(Res.string.details_screen_watched))
                }
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                // An episode not seen yet goes by "Episode 5" (core Spoilers).
                val safe = spoilerSafe(episode)
                val special = dev.raven.core.details.DetailsFacts.isSpecial(episode)
                Text(
                    when {
                        // A special placed in this season: marked, by its own number.
                        special -> listOfNotNull(stringResource(Res.string.details_screen_special), episode.name.takeIf { !safe.spoiler && !it.isNullOrBlank() }).joinToString(" · ")
                        safe.spoiler -> safe.name
                        else -> "${episode.indexNumber ?: "–"}. ${episode.name}"
                    },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val now = dev.raven.android.nowMs()
                val status = if (thisOne) stringResource(Res.string.details_screen_this_one) else dev.raven.core.model.AirDates.status(episode, now)?.text()
                if (status != null) Text(status, style = MaterialTheme.typography.labelMedium, color = accentTextColor(), modifier = Modifier.padding(top = 2.dp))
                else {
                    // Runtime, the air date and its own rating, each only when wanted; no rating on a spoiler.
                    val prefs = LocalDisplayPrefs.current
                    listOfNotNull(
                        episode.runtimeMs?.let { formatRuntime(it).text() },
                        dev.raven.core.details.DetailsFacts.airDate(episode, now)?.text().takeIf { prefs.shows(dev.raven.core.details.DetailsPart.AIR_DATES) },
                        dev.raven.core.details.DetailsFacts.rating(safe).takeIf { prefs.shows(dev.raven.core.details.DetailsPart.EPISODE_RATINGS) },
                    ).joinToString("  ·  ").ifBlank { null }?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            // The group's own mark for this episode (entered from a group), beside its title.
            if (marker != null && episode.isPlayable) GroupMarkToggle(actions, episode, marker, Modifier.padding(start = 8.dp))
        }
        plotOf(episode)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).copyOnLongPress(it) { actions.open(episode, "ep-${episode.id}") })
        }
    }
}

@Composable
internal fun Badge(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, lit: Boolean = false) {
    Icon(icon, label, tint = Color.White, modifier = Modifier.background(if (lit) accentColor() else scrim(0.67f), CircleShape).padding(3.dp).size(14.dp))
}


/** "Version: Auto ▾" — which copy of the title plays (4K, 1080p...), or the best for this device. */
@Composable
private fun VersionChooser(item: MediaItem) {
    var chosen by remember(item.id) { mutableStateOf(dev.raven.android.playback.VersionChoices[item.id]) }
    var open by remember { mutableStateOf(false) }
    val label = item.versions.firstOrNull { it.id == chosen }?.label?.text() ?: stringResource(Res.string.details_screen_version_auto)
    Box {
        Text(
            stringResource(Res.string.details_screen_version, label),
            style = MaterialTheme.typography.labelLarge,
            color = accentTextColor(),
            modifier = Modifier.clip(pillShape()).pressable({ open = true }).padding(horizontal = 4.dp, vertical = 6.dp),
        )
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (listOf<Pair<String?, String>>(null to stringResource(Res.string.details_screen_version_auto_best)) + item.versions.map { it.id to it.label.text() }).forEach { (id, name) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = if (id == chosen) ({ Icon(Icons.Default.Check, null) }) else null,
                    onClick = { chosen = id; dev.raven.android.playback.VersionChoices.set(item.id, id); open = false },
                )
            }
        }
    }
}

/** "The Night Reel  ›  Season 1": an episode's show and season, each a button opening its page. */
/**
 * An episode's place, one quiet line above its title: its show and season (each opening its page), then
 * the episodes either side, all plain words that open what they name (`QuietLink`).
 */
@Composable
private fun EpisodePlace(actions: AppActions, item: MediaItem, seasonName: String?, state: DetailsState, neighbours: Boolean = true) {
    val seriesId = item.seriesId
    val season = seasonName ?: item.seasonNumber?.let { stringResource(Res.string.details_screen_season_number, it) }
    // Where the look puts them beside the title, not here.
    val (before, after) = if (neighbours && LocalDisplayPrefs.current.shows(dev.raven.core.details.DetailsPart.NEIGHBOURS)) dev.raven.core.details.DetailsFacts.neighbours(item, state.allEpisodes) else null to null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (seriesId != null) QuietLink(item.seriesName ?: stringResource(Res.string.details_screen_the_show)) { actions.nav.openDetails(DetailsRoute(seriesId, group = actions.groupOf(item))) }
        if (seriesId != null && season != null) {
            Text("·", style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.5f))
            QuietLink(season) { actions.nav.openDetails(DetailsRoute(seriesId, seasonId = item.seasonId, group = actions.groupOf(item))) }
        }
        if (before != null || after != null) Spacer(Modifier.width(8.dp))
        before?.let { b -> QuietLink("‹  " + dev.raven.core.details.DetailsFacts.label(b).text()) { actions.open(b) } }
        after?.let { a -> QuietLink(dev.raven.core.details.DetailsFacts.label(a).text() + "  ›") { actions.open(a) } }
    }
}

/**
 * A quiet link: words (with an icon where one helps) that open what they name, for places and for
 * revealing what's held back, never for the page's actions (docs/design.md).
 */
@Composable
internal fun QuietLink(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Row(Modifier.pressable(onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Icon(it, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(20.dp).padding(end = 0.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = LocalLookType.current?.fact ?: MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = LocalLookType.current?.quiet ?: Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The facts on one line (wrapping only between facts on a narrow screen): an episode named in its title
 * leads with its number, and the genres sit after the year, rating and length (docs/design.md).
 */
@Composable
internal fun FactsLine(item: MediaItem, align: androidx.compose.ui.text.style.TextAlign?, ratings: Boolean = true) {
    val prefs = LocalDisplayPrefs.current
    val safe = if (item.kind == ItemKind.EPISODE) spoilerSafe(item) else null
    val lead = safe?.takeIf { !it.spoiler }?.indexNumber?.let { stringResource(Res.string.details_screen_episode_number, it) }
    val genres = item.genres.take(3).takeIf { prefs.genres && it.isNotEmpty() }?.joinToString(", ")
    val parts = listOfNotNull(lead) + factsOf(item, ratings).let { f -> if (genres != null) f.take(3) + genres + f.drop(3) else f }
    if (parts.isEmpty()) return
    Text(
        parts.joinToString("  ·  ") { it.replace(' ', '\u00A0') },
        style = LocalLookType.current?.fact ?: MaterialTheme.typography.titleSmall, color = LocalLookType.current?.quiet ?: Color.White.copy(alpha = 0.72f), textAlign = align,
    )
}

/** More's "Go to show" and "Go to season": an episode's show and season, a season's show. */
@Composable
private fun placesOf(actions: AppActions, item: MediaItem, season: MediaItem?, seasons: List<MediaItem>): List<Triple<String, String, () -> Unit>> {
    val group = actions.groupOf(item)
    if (season != null) return listOf(Triple(stringResource(Res.string.details_screen_go_to_show), item.displayTitle, { actions.nav.openDetails(DetailsRoute(item.id, group = group, playlist = actions.rewatchOf(item))) }))
    val seriesId = item.seriesId?.takeIf { item.kind == ItemKind.EPISODE } ?: return emptyList()
    val seasonName = seasons.firstOrNull { it.id == item.seasonId }?.name ?: item.seasonNumber?.let { stringResource(Res.string.details_screen_season_number, it) }
    return listOfNotNull(
        Triple(stringResource(Res.string.details_screen_go_to_show), item.seriesName.orEmpty(), { actions.nav.openDetails(DetailsRoute(seriesId, group = group, playlist = actions.rewatchOf(item))) }),
        seasonName?.let { Triple(stringResource(Res.string.details_screen_go_to_season), it, { actions.nav.openDetails(DetailsRoute(seriesId, seasonId = item.seasonId, group = group, playlist = actions.rewatchOf(item))) }) },
    )
}

/** Everything the action row leaves out: how it plays, moments, chat, lists, more like it, managing. */
@Composable
internal fun DetailsMoreSheet(actions: AppActions, item: MediaItem, canManage: Boolean, music: Boolean, places: List<Triple<String, String, () -> Unit>> = emptyList(), playTarget: MediaItem? = null, onTrailer: (() -> Unit)? = null, rewatches: List<dev.raven.core.playlists.RewatchChoice> = emptyList(), onRewatch: (dev.raven.core.playlists.RewatchChoice) -> Unit = {}, onCustomize: (() -> Unit)? = null, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val container = actions.container
    val video = item.isPlayable && !music
    val studio = item.studios.firstOrNull()
    val year = item.productionYear
    val standings by container.groupStandings.collectAsState()
    val together = dev.raven.core.partners.TogetherRow.titleOf(item, standings) in standings
    val viewed = LocalViewing.current
    val listShown = remember(item.id) { dev.raven.core.playlists.Watchlists.shownOn(item, viewed?.rewatch?.playlistId, viewed?.groupId != null) }
    // The show's own title theme (its ClearArt drawn one way, or a different way each visit), where the page has one.
    val prefs = LocalDisplayPrefs.current
    val themeOwner = dev.raven.core.themes.themeOwnerId(item)
    val themeOn = !prefs.easyMode && dev.raven.core.themes.TitleThemes.on(prefs, dev.raven.core.pages.PageKeys.DETAILS) && item.kind in dev.raven.core.themes.TitleThemes.WITH_ART && actions.server.clearArtUrl(item) != null
    val themeChoice by remember(themeOwner) { container.titleThemes.choice(themeOwner) }.collectAsState(dev.raven.core.themes.TitleThemeChoice())
    val themeChoiceLabel = themeChoice.label.text()
    val inUse = dev.raven.core.words.words("ttheme_in_use").text()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A choice opening a dialog replaces the sheet with it; one going elsewhere closes it.
    if (open == null) {
        // Each choice with the kind it is, so they fall under More's headings in every app's order (core `MoreMenu`).
        val choices = buildList<Pair<dev.raven.core.details.MoreEntry, SheetChoice>> {
            // Where it belongs: "Go to show", "Go to season".
            places.forEach { (label, name, go) -> add(dev.raven.core.details.MoreEntry.PLACE to SheetChoice(Icons.AutoMirrored.Filled.ArrowForward, label, name) { onDismiss(); go() }) }
            // Pictures from what was last watched, before carrying on (the show's, the episode's or a film left partway).
            (playTarget ?: item).takeIf { container.canCatchUp(it) }?.let { next ->
                add(dev.raven.core.details.MoreEntry.CATCH_UP to SheetChoice(Icons.Default.PlayArrow, stringResource(Res.string.catch_up_screen_name)) {
                    onDismiss()
                    val asHere = actions.asPlayed(next)
                    container.openingCatchUp(asHere, asHere.playlistId)
                    actions.nav.navigate(CatchUpRoute)
                })
            }
            rewatches.forEach { r -> add(dev.raven.core.details.MoreEntry.REWATCH to SheetChoice(Icons.Default.Refresh, r.label.text()) { onDismiss(); onRewatch(r) }) }
            if (video) add(dev.raven.core.details.MoreEntry.HOW_IT_PLAYS to SheetChoice(Icons.Default.Info, stringResource(Res.string.details_screen_how_it_plays)) { open = "plays" })
            if (video && (container.companionOffers("notes") || container.companionOffers("moments"))) add(dev.raven.core.details.MoreEntry.GROUP_NOTES to SheetChoice(Icons.Default.Create, stringResource(Res.string.details_screen_group_notes)) { open = "moments" })
            // In one of the user's watch groups: the same choices as a long press on its Watching together card.
            if (together) add(dev.raven.core.details.MoreEntry.WATCH_GROUP to SheetChoice(RavenIcons.Group, stringResource(Res.string.details_screen_watch_group)) { open = "together" })
            if (item.isPlayable || item.kind == ItemKind.SERIES || item.kind == ItemKind.MUSIC_ALBUM) add(dev.raven.core.details.MoreEntry.ADD_TO_LIST to SheetChoice(Icons.Default.Add, stringResource(Res.string.details_screen_add_to_list)) { open = "add" })
            listShown?.let { s -> s.actions.forEach { a -> add(dev.raven.core.details.MoreEntry.WATCHLIST to SheetChoice(Icons.AutoMirrored.Filled.List, s.label(a).text()) { open = a.name }) } }
            if (themeOn) add(dev.raven.core.details.MoreEntry.TITLE_THEME to SheetChoice(Icons.Default.Star, stringResource(Res.string.details_screen_title_theme), themeChoiceLabel) { open = "ttheme" })
            onCustomize?.let { customize -> add(dev.raven.core.details.MoreEntry.PAGE_LOOK to SheetChoice(RavenIcons.Tune, stringResource(Res.string.library_screens_customize), dev.raven.core.details.DetailsLook.matching(prefs.detailsStyle)?.label?.text() ?: stringResource(Res.string.style_your_own)) { onDismiss(); customize() }) }
            onTrailer?.let { play -> add(dev.raven.core.details.MoreEntry.TRAILER to SheetChoice(Icons.Default.PlayArrow, stringResource(Res.string.details_screen_trailer)) { onDismiss(); play() }) }
            studio?.let { add(dev.raven.core.details.MoreEntry.MORE_FROM_STUDIO to SheetChoice(Icons.Default.Search, stringResource(Res.string.details_screen_more_from, it)) { onDismiss(); actions.nav.navigate(PersonRoute("", it, studio = it)) }) }
            year?.let { val fromYear = stringResource(Res.string.details_screen_from_year, it); add(dev.raven.core.details.MoreEntry.MORE_FROM_YEAR to SheetChoice(Icons.Default.DateRange, stringResource(Res.string.details_screen_more_from, it)) { onDismiss(); actions.nav.navigate(PersonRoute("", fromYear, year = it)) }) }
            if (canManage) add(dev.raven.core.details.MoreEntry.MANAGE to SheetChoice(Icons.Default.Settings, stringResource(Res.string.details_screen_manage)) { onDismiss(); actions.nav.navigate(ManageItemRoute(item.id)) })
            // Admins with the Companion's track fixes: a signs and songs or foreign-language lines track from a full one.
            if (video && item.kind != ItemKind.SERIES && container.account.value?.isAdmin == true && container.companionOffers(dev.raven.core.diagnostics.TrackFixes.FEATURE) && !prefs.easyMode) {
                add(dev.raven.core.details.MoreEntry.MAKE_TRACKS to SheetChoice(Icons.Default.Build, stringResource(Res.string.make_track_entry)) { open = "maketrack" })
            }
            if ((item.kind == ItemKind.MOVIE || item.kind == ItemKind.EPISODE || item.kind == ItemKind.SEASON) && container.account.value?.isAdmin == true && container.companionOffers(dev.raven.core.admin.TrackDryRun.FEATURE) && !prefs.easyMode) {
                add(dev.raven.core.details.MoreEntry.UNWANTED_TRACKS to SheetChoice(Icons.Default.Search, stringResource(Res.string.unwanted_preview_entry)) { open = "unwanted" })
            }
            // The same for every episode of a show or season, made on the server.
            if ((item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON) && container.account.value?.isAdmin == true &&
                container.companionOffers(dev.raven.core.diagnostics.TrackFixes.BATCH_FEATURE) && !prefs.easyMode) {
                add(dev.raven.core.details.MoreEntry.MAKE_TRACKS to SheetChoice(Icons.Default.Build, stringResource(if (item.kind == ItemKind.SEASON) Res.string.make_tracks_entry_season else Res.string.make_tracks_entry_show)) { open = "maketracks" })
            }
        }
        val groups = dev.raven.core.details.MoreMenu.grouped(choices) { it.first }.map { (group, list) -> group.label.text() to list.map { it.second } }
        GroupedSheet(
            if (item.kind == ItemKind.EPISODE) spoilerSafe(item).name else item.displayTitle, onDismiss, groups,
            picture = actions.server.cardImage(item, CardShape.POSTER, 200), facts = factsOf(item).take(3).joinToString("  ·  "),
            onChoose = {},
        )
    }
    when (open) {
        "plays" -> CheckPlaybackDialog(actions, item, onDismiss)
        "moments" -> GroupNotesDialog(actions, item, { at -> dev.raven.android.playback.ChatChoices.arm(item.id); actions.playFrom(item, at) }, onDismiss)
        in dev.raven.core.playlists.WatchlistAction.entries.map { it.name } -> listShown?.let { WatchlistActionSheet(actions, it, dev.raven.core.playlists.WatchlistAction.valueOf(open!!), onDismiss) }
        "add" -> AddToListDialog(actions, item, onDismiss)
        "together" -> TogetherChoicesSheet(actions, item, onStart = {}, groupPages = true, onDismiss = onDismiss)
        "maketrack" -> MakeTrackDialog(actions, item, onDismiss)
        "maketracks" -> MakeTracksDialog(actions, item, onDismiss)
        "unwanted" -> UnwantedTracksPreview(actions, item, onDismiss)
        "ttheme" -> ChoiceSheet(stringResource(Res.string.details_screen_title_theme), onDismiss) { entry ->
            dev.raven.core.themes.TitleThemeChoice.offered.forEach { choice ->
                entry(choice.label.text(), inUse.takeIf { choice == themeChoice }) { scope.launch { container.titleThemes.save(themeOwner, choice) } }
            }
        }
    }
}

/** Width from which a details page sits in two columns (tablets, wide windows). */
val WIDE_DETAILS = 840.dp

/** Whether this window is wide enough for two-column pages (details, settings). */
@Composable
fun wideDetails(): Boolean = dev.raven.mobile.platform.windowSizeDp().width >= WIDE_DETAILS

/** "The Night Reel": a season page's show, a quiet link above the season's name opening the show's own page. */
@Composable
private fun ShowCrumb(actions: AppActions, show: MediaItem) {
    QuietLink(show.displayTitle) { actions.nav.openDetails(DetailsRoute(show.id, group = actions.groupOf(show), playlist = actions.rewatchOf(show))) }
}

/** Play from a details page: the page's chat pick (Off unless chosen) goes to that one playback. */
internal fun AppActions.playFromDetails(item: MediaItem, fromStart: Boolean) {
    dev.raven.android.playback.ChatChoices.arm(item.id)
    play(item, fromStart)
}
