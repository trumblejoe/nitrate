package dev.raven.tv.ui.details

import dev.raven.core.details.LookPages
import dev.raven.android.words.text
import androidx.compose.ui.graphics.toArgb
import androidx.tv.material3.ListItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import kotlinx.coroutines.launch
import dev.raven.core.playback.audioChoices
import dev.raven.core.playback.subtitleChoices
import androidx.compose.runtime.rememberCoroutineScope
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.core.details.DetailsPageKind
import dev.raven.android.viewmodel.DetailsState
import dev.raven.android.viewmodel.DetailsViewModel
import dev.raven.android.viewmodel.inRewatch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.focusable
import dev.raven.core.model.PlaybackPlan
import dev.raven.tv.ui.player.PlaybackInfoPanel
import dev.raven.core.model.MediaKind
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.Card
import coil3.compose.AsyncImage
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.raven.core.MediaServer
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.components.GenreLine
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.tv.ui.components.MediaCard
import dev.raven.tv.ui.components.TitleOrLogo
import dev.raven.tv.ui.components.RoundAction
import dev.raven.tv.ui.components.Crumb
import dev.raven.core.model.formatClock
import dev.raven.core.model.formatRuntime
import dev.raven.core.model.MediaItem
import dev.raven.core.model.ItemKind
import dev.raven.core.model.Person
import dev.raven.core.model.ImageKind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.graphicsLayer
import dev.raven.tv.R

/** From the screen's edge to the page's words and rows; the side panel's right-hand column has its own ([SidePanelPage]). */
internal val PagePadding: androidx.compose.ui.unit.Dp @Composable get() = LocalPagePadding.current
internal val LocalPagePadding = androidx.compose.runtime.compositionLocalOf { 58.dp }

/** How far the page scrolls (px) before the artwork behind it is fully dimmed, and how dim that is. */
private const val ScrollDimPx = 360f
private const val ScrollDimAlpha = 0.74f

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DetailsScreen(
    repository: MediaServer,
    itemId: String,
    seasonId: String?,
    onPlay: (item: MediaItem, fromStart: Boolean) -> Unit,
    onOpen: (MediaItem) -> Unit,
    /** Admins: opens the item's management screen. */
    onManage: ((String) -> Unit)? = null,
    /** May add to collections (playlists are anyone's). */
    canCollect: Boolean = false,
    /** Plays a queue (album tracks, an instant mix). */
    onPlayQueue: (List<MediaItem>) -> Unit = {},
    /** Opens everything from a studio or a year: (title, studio, year). */
    onBrowse: (String, String?, Int?) -> Unit = { _, _, _ -> },
    /** How an item would play here and why (the fixer); null shows the server's raw decision. */
    checkPlayback: (suspend (MediaItem) -> dev.raven.core.playback.PlaybackDiagnosis)? = null,
    applyPlaybackFix: suspend (MediaItem, dev.raven.core.playback.PlaybackFix) -> Unit = { _, _ -> },
    /** The server has watch partners (Companion plugin): shows partners' progress. */
    watchPartners: Boolean = false,
    /** The tracks a title will start with, and picking others (remembered like a pick in the player). */
    trackSetup: (suspend (MediaItem) -> dev.raven.core.playback.TrackSetup)? = null,
    pickTrack: suspend (MediaItem, dev.raven.core.playback.TrackSetup, dev.raven.core.model.StreamKind, Int) -> dev.raven.core.playback.TrackSetup = { _, s, _, _ -> s },
    /** Admins (not in easy mode): removes a subtitle track Raven made (`AppContainer.removeMadeTrack`). */
    removeMadeTrack: (suspend (MediaItem, dev.raven.core.playback.TrackSetup, dev.raven.core.playback.TrackChoice) -> dev.raven.core.playback.TrackSetup)? = null,
    /** Notes the title's artwork colour (ARGB) for its show's smart subtitle look (`AppContainer.noteShowAccent`). */
    onArtColor: (MediaItem, Int) -> Unit = { _, _ -> },
    /** Plays from a point (a marked moment). */
    onPlayFrom: (MediaItem, Long) -> Unit = { i, _ -> onPlay(i, false) },
    /** The Chat choice in "What it starts with" (null: none, as before the Companion). */
    chat: dev.raven.android.playback.DetailsChat? = null,
    /** A show's page: the season last looked at from it, where coming back to it opens. */
    lastSeason: String? = null,
    /** For Back: whose page this turned out to be, and the season it shows. */
    onShown: (show: String, seasonId: String?) -> Unit = { _, _ -> },
) {
    // Playing from here hands the page's chat pick (Off unless chosen) to that one playback.
    @Suppress("NAME_SHADOWING") val onPlay: (MediaItem, Boolean) -> Unit = { i, fromStart -> dev.raven.android.playback.ChatChoices.arm(i.id); onPlay(i, fromStart) }
    @Suppress("NAME_SHADOWING") val onPlayFrom: (MediaItem, Long) -> Unit = { i, at -> dev.raven.android.playback.ChatChoices.arm(i.id); onPlayFrom(i, at) }
    val dataCache = dev.raven.tv.ui.lists.rememberDataCache()
    // "More like this" off: the server isn't asked for similar titles at all.
    val similarOn = dev.raven.tv.ui.components.LocalDisplayPrefs.current.similar
    // What the page's parts need is asked for only when they show (Customize → Information).
    val shownParts = androidx.compose.runtime.rememberUpdatedState(dev.raven.tv.ui.components.LocalDisplayPrefs.current)
    val rewatch = dev.raven.tv.ui.partners.LocalViewing.current?.rewatch
    val shownRewatch = androidx.compose.runtime.rememberUpdatedState(rewatch)
    val vm = viewModel(key = "details-$itemId") {
        DetailsViewModel(repository, itemId, seasonId, dataCache, wantsSimilar = { similarOn }, wants = { shownParts.value.shows(it) }, spoilersHidden = { shownParts.value.hideSpoilers },
            opensOn = { episodes -> shownRewatch.value?.let { dev.raven.core.playlists.Rewatches.next(it, episodes) } })
    }
    // A part turned on (or spoilers hidden) after the page opened: what it needs is asked for then.
    LaunchedEffect(shownParts.value.detailsOff, shownParts.value.hideSpoilers) { vm.partsChanged() }
    val own by vm.state.collectAsStateWithLifecycle()
    // Watched as the show's rewatch: its marks, resume points and next episode in place of the user's own.
    val state = remember(own, rewatch) { rewatch?.let(own::inRewatch) ?: own }
    val prefs = LocalDisplayPrefs.current

    // Saved with the screen, so coming back (from the player) counts as coming back.
    var firstResume by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (!firstResume) vm.refresh()
        firstResume = false
        onPauseOrDispose { }
    }

    val item = state.item
    if (item == null) {
        // On its way: the page in its own shape; a failure says so.
        if (state.error != null) Box(Modifier.fillMaxSize(), Alignment.Center) { Text(state.error!!, color = MaterialTheme.colorScheme.error) }
        else dev.raven.tv.ui.components.DetailsPlaceholder()
        return
    }

    var focusedEpisode by remember { mutableStateOf<MediaItem?>(null) }
    val playFocus = remember { FocusRequester() }
    // Play takes focus as the page opens: the header is laid out a frame or two after this runs (it's the
    // list's first row), so ask again each frame until it's there.
    // Again when the user's own look replaces the one drawn before their settings were read: its button is a new one.
    LaunchedEffect(item.id, state.tracks.isEmpty(), LocalDisplayPrefs.current.detailsStyle?.top) {
        repeat(30) {
            if (runCatching { playFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // A rewatch started, or stopped: the button pressed is gone, and Play says what comes next.
    val playlists = dev.raven.tv.ui.partners.LocalViewing.current?.container?.playlists
    if (playlists != null) {
        val underWay = playlists.rewatchIn(playlists.recordsNow.collectAsStateWithLifecycle().value, if (item.kind == ItemKind.SERIES) item.id else item.seriesId) != null
        var was by remember { mutableStateOf(underWay) }
        LaunchedEffect(underWay) {
            if (was == underWay) return@LaunchedEffect
            was = underWay
            repeat(30) {
                if (runCatching { playFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                androidx.compose.runtime.withFrameNanos { }
            }
        }
    }
    // A collection has a page of its own, shaped like a playlist's.
    if (item.kind == ItemKind.BOX_SET) {
        CollectionPage(item, state.contents, state.inCollection, repository, vm, playFocus, onPlay, onOpen, onPlayQueue, onManage, canCollect)
        return
    }

    // Watch partners on this show: spoiler hiding goes by whoever is furthest behind.
    val showId = if (item.kind == ItemKind.SERIES) item.id else item.seriesId
    val partnerProgress by androidx.compose.runtime.produceState(emptyList<dev.raven.core.partners.PartnerProgress>(), showId, watchPartners, state.episodes) {
        value = if (watchPartners && showId != null) runCatching { repository.partnerProgress(showId) }.getOrDefault(emptyList()) else emptyList()
    }

    val seasonShown = when {
        item.kind == ItemKind.EPISODE -> item.seasonId
        item.kind == ItemKind.SERIES && seasonId != null -> state.seasons.getOrNull(state.selectedSeason)?.id
        else -> null
    }
    LaunchedEffect(showId, seasonShown) { if (showId != null) onShown(showId, seasonShown) }
    // Back on the show's page: at the season last looked at (its episodes in a tab too).
    if (item.kind == ItemKind.SERIES && seasonId == null && lastSeason != null) LaunchedEffect(lastSeason, state.seasons.size) {
        state.seasons.indexOfFirst { it.id == lastSeason }.takeIf { it >= 0 }?.let(vm::selectSeason)
    }

    // Customize (More → Customize this page): told which kind of page this is. A look tried or chosen there replaces the
    // page's buttons, More among them: once it closes, focus goes to Play if nothing here has it.
    val customize = dev.raven.tv.ui.pages.LocalCustomizeHost.current
    val kind = when { item.kind == ItemKind.SERIES && seasonId != null -> DetailsPageKind.SEASON; item.kind == ItemKind.SERIES -> DetailsPageKind.SHOW; else -> DetailsPageKind.EPISODE }
    androidx.compose.runtime.SideEffect { customize?.titlePage = kind.takeIf { item.kind in dev.raven.core.details.DetailsStyle.KINDS } }
    val pageFocused = remember { booleanArrayOf(false) }
    val customizing = customize?.request != null
    val customized = remember { booleanArrayOf(false) }
    LaunchedEffect(customizing) {
        if (customizing) { customized[0] = true; return@LaunchedEffect }
        if (!customized[0]) return@LaunchedEffect
        customized[0] = false
        repeat(30) {
            kotlinx.coroutines.delay(50)
            if (pageFocused[0]) return@LaunchedEffect
            runCatching { playFocus.requestFocus() }
        }
    }

    // Its dialogs take the title's colour.
    val tint = dev.raven.tv.ui.effects.rememberArtColor(repository.backdropUrl(item) ?: repository.imageUrl(item, ImageKind.PRIMARY, 360))
    // The same colour gives the show its own subtitle look (smart styling).
    androidx.compose.runtime.LaunchedEffect(tint, item.id) { tint?.let { onArtColor(item, it.toArgb()) } }
    // Drench takes the title's colour while its page is open.
    dev.raven.showviews.look.DrenchFrom(tint)
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.partners.LocalPartnerProgress provides partnerProgress, dev.raven.tv.ui.lists.LocalDialogTint provides tint) {
    // Customize's arrangements for a show's page and a season's page (others keep the classic one).
    val showPage = item.kind == ItemKind.SERIES && seasonId == null
    val seasonPage = item.kind == ItemKind.SERIES && seasonId != null
    // A look other than Classic draws films, episodes and shows its own way (core `details/DetailsLooks`); Classic keeps the layouts.
    // A season's page in a look is its show's artwork, its episodes first; an episode's leads with its own still
    // (core `LookPages.forPage`/`seasonLayout`).
    val look = prefs.detailsStyle.takeIf { it.appliesTo(item) }?.let { LookPages.forPage(it, item, seasonPage) }
    val showLayout = if (showPage && look == null) prefs.showLayout else dev.raven.core.pages.ShowLayout.CLASSIC
    val seasonLayout = if (seasonPage) LookPages.seasonLayout(look, prefs.seasonLayout) else dev.raven.core.pages.SeasonLayout.CLASSIC
    val tabbed = showLayout == dev.raven.core.pages.ShowLayout.CINEMATIC || showLayout == dev.raven.core.pages.ShowLayout.POSTER
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val idle = rememberIdleFade(look?.fades == true, list)
    Box(Modifier.fillMaxSize().onFocusChanged { pageFocused[0] = it.hasFocus }.onPreviewKeyEvent(idle::key)) {
        if (look != null) LookBackdrop(look, item, repository, tint, faded = { idle.amount.value }) else {
        // Cinematic lets the artwork show more; Magazine frames it beside the title, so behind the page
        // it's only a faint wash; Poster and tabs quietens it so the poster stands out.
        Backdrop(repository.backdropUrl(item), Modifier.fillMaxSize(), strength = if (showLayout == dev.raven.core.pages.ShowLayout.CINEMATIC) 0.8f else 1f, centred = prefs.detailsLayout == dev.raven.core.pages.DetailsLayout.CENTRED)
        // Theme video: the title's own (or its show's), silent and looping, fading in over the artwork (off unless chosen).
        dev.raven.tv.ui.effects.ThemeVideoLayer(item, strength = if (showLayout == dev.raven.core.pages.ShowLayout.CINEMATIC) 0.8f else 1f, centred = prefs.detailsLayout == dev.raven.core.pages.DetailsLayout.CENTRED)
        // Title theme: the title's own ClearArt standing beside the title, lit in its colour.
        if (dev.raven.core.themes.TitleThemes.detailsWanted(prefs, showLayout, item)) repository.clearArtUrl(item)?.let { cutout ->
            // A different treatment each visit (kept while the page is in the back stack, so coming back from the player is the same visit).
            val treatment = dev.raven.showviews.look.rememberTitleTreatment(dev.raven.tv.ui.pages.LocalTvContainer.current?.titleThemes, dev.raven.core.themes.themeOwnerId(item), item.id)
            dev.raven.showviews.look.TitleCutout(cutout, tint, Modifier.align(Alignment.BottomEnd).fillMaxHeight(0.9f).fillMaxWidth(0.46f).padding(end = 48.dp, bottom = 24.dp),
                treatment = treatment, still = dev.raven.core.themes.TitleThemes.still(prefs))
        }
        val wash = when (showLayout) { dev.raven.core.pages.ShowLayout.MAGAZINE -> 0.86f; dev.raven.core.pages.ShowLayout.POSTER -> 0.5f; else -> 0f }
        if (wash > 0f) { val ground = MaterialTheme.colorScheme.background; Box(Modifier.fillMaxSize().drawBehind { drawRect(ground.copy(alpha = wash)) }) }
        }
        // Below the header the page is rows and lines of words (seasons, episodes, cast): the artwork
        // dims as the header scrolls away, so they never sit on a bright picture. Read only in drawing,
        // so scrolling redraws the shade without rebuilding the page.
        val dim = remember(list) {
            androidx.compose.runtime.derivedStateOf {
                if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / ScrollDimPx).coerceIn(0f, 1f)
            }
        }
        val ground = if (look != null) lookGround(look, tint) else MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxSize().drawBehind { drawRect(ground.copy(alpha = ScrollDimAlpha * dim.value)) })
        // Left alone (Artwork alone when idle): only the artwork, the title small in its corner.
        if (idle.faded) IdleTitle(item, Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = idle.amount.value })

        // An episode's people are its credits (none while it's a spoiler); a show's, with spoilers
        // hidden, only those met so far ("Cast so far").
        val episodeHidden = item.kind == dev.raven.core.model.ItemKind.EPISODE &&
            (!prefs.shows(dev.raven.core.details.DetailsPart.CREDITS) || dev.raven.tv.ui.partners.spoilerSafe(item).spoiler)
        val safeAll = dev.raven.tv.ui.partners.spoilerSafe(state.allEpisodes)
        val soFar = if (item.kind == dev.raven.core.model.ItemKind.SERIES && prefs.shows(dev.raven.core.details.DetailsPart.CAST_SO_FAR) && safeAll.any { it.spoiler })
            dev.raven.core.details.DetailsFacts.castSoFar(item, state.allEpisodes, state.episodePeople) { e -> safeAll.firstOrNull { it.id == e.id }?.spoiler == false } else null
        // While focus is in the header (Play and the buttons by it, as the page opens or coming back up
        // from the rows), the page sits at its top: the logo and facts whole, never part scrolled away.
        var headerFocused by remember { mutableStateOf(false) }
        LaunchedEffect(headerFocused) { if (headerFocused) runCatching { list.animateScrollToItem(0) } }
        // List with preview and Timeline: while focus is among the episodes, they sit at the page's top, whole.
        var areaFocused by remember { mutableStateOf(false) }
        LaunchedEffect(areaFocused) {
            if (areaFocused) list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "episode-area" }?.index?.let { runCatching { list.animateScrollToItem(it) } }
        }
        val filmCastFirst = item.kind == dev.raven.core.model.ItemKind.MOVIE
        val people = (soFar ?: item.people).filter { it.imageTag != null || it.role != null }.take(20).takeIf { prefs.cast && !episodeHidden }.orEmpty()
        val peopleTitle = if (soFar != null) stringResource(R.string.details_screen_cast_so_far) else if (item.kind == dev.raven.core.model.ItemKind.EPISODE) stringResource(R.string.details_screen_in_this_episode) else stringResource(R.string.details_screen_cast_crew)
        val seasonPlayable = state.episodes.filter { !it.isMissing }
        // The Mix panel's measurement (Companion feature `mix`): films and episodes only, asked once per page.
        val mixWanted = item.isPlayable && (item.kind == dev.raven.core.model.ItemKind.MOVIE || item.kind == dev.raven.core.model.ItemKind.EPISODE) &&
            prefs.shows(dev.raven.core.details.DetailsPart.MIX)
        val mix = androidx.compose.runtime.produceState<dev.raven.core.playback.MixReport?>(null, item.id, mixWanted) {
            value = if (mixWanted) runCatching { repository.mixReport(item.id) }.getOrNull() else null
        }.value
        val steadyBelow = look?.top == dev.raven.core.details.DetailsTop.STEADY && !seasonPage &&
            when (item.kind) { ItemKind.SERIES -> true; ItemKind.EPISODE -> item.seriesId != null; else -> people.isNotEmpty() }
        val steadyHas = steadyBelow && hasSteadyDetails(item, state)
        val currentSeason = lastSeason?.takeIf { l -> state.seasons.any { it.id == l } } ?: state.nextUp?.seasonId ?: (seasonPlayable.firstOrNull { !it.user.played } ?: seasonPlayable.firstOrNull())?.seasonId
        // The page moves by whole sections (SectionScroll), never to the TV's fixed "pivot", which left the
        // buttons half off the top and a panel cut off at the bottom; while focus is among List with preview's
        // or Timeline's episodes (brought whole to the top as focus arrives), the page holds still.
        val pageScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        val sectionTop = with(androidx.compose.ui.platform.LocalDensity.current) { SectionTop.toPx() }
        val holdStill = remember(pageScroll, list, sectionTop) { SectionScroll(pageScroll, list, sectionTop) }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides holdStill) {
        // Side panel: the words and buttons keep to a panel of their own, the page's rows scroll beside it under the
        // whole artwork; what belongs with the title (the season, the cast) sits right under the picture, and while
        // focus is there the column rests at its top (as far down as shows all of it, with bigger text).
        val side = look?.top == dev.raven.core.details.DetailsTop.SIDE_PANEL
        val sideHas = side && !seasonPage && hasSteadyDetails(item, state)
        val stripFocus = remember { FocusRequester() }
        var stripFocused by remember { mutableStateOf(false) }
        LaunchedEffect(stripFocused) {
            if (stripFocused) runCatching {
                val over = list.layoutInfo.let { l -> (l.visibleItemsInfo.firstOrNull { it.index == 0 }?.size ?: 0) - l.viewportSize.height }.coerceAtLeast(0)
                list.animateScrollToItem(0, over)
            }
        }
        val lookHeader = @Composable {
            if (look != null) androidx.compose.runtime.CompositionLocalProvider(LocalTint provides tint) {
                LookHeader(look, item, repository, state, vm, playFocus, onPlay, onManage, canCollect, onOpen, onBrowse, checkPlayback, applyPlaybackFix, trackSetup, pickTrack, onPlayFrom, chat, removeMadeTrack, people,
                    season = if (seasonPage) state.seasons.getOrNull(state.selectedSeason) else null, detailsBelow = steadyBelow)
            }
        }
        // The specials that aired in this season among its episodes, where they aired (when wanted).
        val pageSeason = state.seasons.getOrNull(state.selectedSeason)
        val listed = if (seasonPage && pageSeason != null && prefs.shows(dev.raven.core.details.DetailsPart.SPECIALS)) dev.raven.core.details.DetailsFacts.seasonWithSpecials(pageSeason, state.episodes, state.allEpisodes) else state.episodes
        val strip: (@Composable () -> Unit)? = when {
            !side -> null
            (seasonPage || item.kind == ItemKind.EPISODE) && state.seasons.isNotEmpty() -> ({
                EpisodeStrip(state, listed, here = if (seasonPage) seasonPlayable.firstOrNull { !it.user.played } else item, thisId = item.id.takeIf { !seasonPage }, marksNext = seasonPage && seasonPlayable.any { it.user.played || it.user.positionMs > 0 },
                    focus = stripFocus, repository = repository, onSelectSeason = vm::selectSeason, onOpen = onOpen, onPlay = onPlay)
            })
            showPage && state.seasons.isNotEmpty() -> ({ Box(Modifier.focusRequester(stripFocus).focusGroup()) { SeasonsRow(item, state.seasons, repository, onOpen, current = currentSeason, lastSeason = lastSeason, titled = false, cardWidth = 90.dp) } })
            filmCastFirst && people.isNotEmpty() -> ({
                Box(Modifier.focusRequester(stripFocus).focusGroup()) {
                    if (look?.has(dev.raven.core.details.DetailsTouch.FACES) == true) Faces(people, repository, padded = true, title = peopleTitle) else CastRow(people, repository, peopleTitle)
                }
            })
            else -> null
        }
        val rows = @Composable { LazyColumn(
            modifier = Modifier.graphicsLayer { alpha = 1f - idle.amount.value },
            state = list,
            contentPadding = PaddingValues(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // Steady keeps its first screen to one line under the buttons: the rest goes under the page's first row
            // (a film's cast, a show's seasons, an episode's season); a title with no such row keeps it by the buttons.
            fun steadyDetails() {
                if (steadyBelow && steadyHas) section("steady-details", pageScroll) { SteadyDetails(item, state, Modifier.padding(horizontal = PagePadding)) }
                if (sideHas) section("side-details", pageScroll) { SideDetails(item, state, Modifier.padding(horizontal = PagePadding)) }
            }
            fun castSection() {
                if (people.isEmpty() || tabbed) return
                // Cast as faces: a row of faces in the cast's place, under the bar (docs/design.md: read above, act below).
                if (look?.has(dev.raven.core.details.DetailsTouch.FACES) == true) section("cast", pageScroll) { Faces(people, repository, padded = true, title = peopleTitle) }
                else section("cast", pageScroll) { CastRow(people, repository, peopleTitle) }
            }
            if (side && look != null) section("header", pageScroll) {
                SideTop(look, item, repository, onStripFocused = { stripFocused = it; holdStill.holding = it }, strip = strip)
            } else section("header", pageScroll) {
                Box(Modifier.onFocusChanged { headerFocused = it.hasFocus }) {
                    val header: @Composable (Float?, androidx.compose.ui.unit.Dp) -> Unit = { fraction, start ->
                        Header(item, repository, state, vm, playFocus, onPlay, onManage, canCollect, onPlayQueue, onOpen, onBrowse, checkPlayback, applyPlaybackFix, trackSetup, pickTrack, onPlayFrom, chat = chat, removeMadeTrack = removeMadeTrack,
                            season = if (seasonPage) state.seasons.getOrNull(state.selectedSeason) else null, fraction = fraction, start = start)
                    }
                    if (look != null) lookHeader() else when (showLayout) {
                        // Cinematic: the artwork has the screen's top to itself; the title sits low on it.
                        dev.raven.core.pages.ShowLayout.CINEMATIC -> Column { Spacer(Modifier.height(36.dp)); header(0.55f, PagePadding) }
                        // Poster and tabs: the poster and a few facts beside the title.
                        dev.raven.core.pages.ShowLayout.POSTER -> Row {
                            PosterSide(item, state, repository)
                            Box(Modifier.weight(1f)) { header(0.92f, 40.dp) }
                        }
                        // Magazine: the title, then the show's numbers, with the artwork framed beside them.
                        dev.raven.core.pages.ShowLayout.MAGAZINE -> Row {
                            Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                header(1f, PagePadding)
                                ShowStats(item, state)
                            }
                            FramedArt(repository.backdropUrl(item), Modifier.weight(0.42f))
                        }
                        else -> header(null, PagePadding)
                    }
                }
            }

            // A show's page: its seasons, as cards (or, in Cinematic and Poster and tabs, its parts under tabs).
            if (showPage && tabbed) {
                section("tabs", pageScroll) {
                    ShowTabs(
                        item, state, repository, people, peopleTitle,
                        first = if (showLayout == dev.raven.core.pages.ShowLayout.POSTER) ShowTab.SEASONS else ShowTab.EPISODES,
                        current = currentSeason, lastSeason = lastSeason, onOpen = onOpen, onPlay = onPlay,
                    )
                }
            } else if (showPage && !side && state.seasons.isNotEmpty()) {
                section("seasons", pageScroll) { SeasonsRow(item, state.seasons, repository, onOpen, current = currentSeason, lastSeason = lastSeason) }
            }
            // (Side panel has the season under the artwork, whatever Season pages is set to.)
            if (seasonPage && !side) {
                val season = pageSeason
                // The episode Play starts (the next unwatched, else the first), marked once the season
                // is under way; coming down into the episodes lands on it, not on episode 1.
                val target = seasonPlayable.firstOrNull { !it.user.played } ?: seasonPlayable.firstOrNull()
                val upNext = target?.takeIf { t -> seasonPlayable.any { it.user.played } || t.user.positionMs > 0 }
                // Timeline has its own bar of seasons; the others the chips.
                if (state.seasons.size > 1 && seasonLayout != dev.raven.core.pages.SeasonLayout.TIMELINE) section("seasons", pageScroll) { SeasonSelector(state.seasons, state.selectedSeason, vm::selectSeason) }
                when (seasonLayout) {
                    dev.raven.core.pages.SeasonLayout.LIST -> section("episode-area", pageScroll) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pageScroll) {
                            SeasonListPreview(listed, upNext ?: target, repository, onOpen, onPlay,
                                Modifier.height(470.dp).padding(top = 24.dp, bottom = 12.dp).onFocusChanged { areaFocused = it.hasFocus; holdStill.holding = it.hasFocus })
                        }
                    }
                    dev.raven.core.pages.SeasonLayout.TIMELINE -> section("episode-area", pageScroll) {
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pageScroll) {
                            Box(Modifier.padding(top = 24.dp).onFocusChanged { areaFocused = it.hasFocus; holdStill.holding = it.hasFocus }) {
                                SeasonTimeline(state, listed, upNext ?: target, repository, vm::selectSeason, onOpen, onPlay)
                            }
                        }
                    }
                    dev.raven.core.pages.SeasonLayout.GRID -> section("episode-grid", pageScroll) {
                        SeasonGrid(item, season, listed, upNext, repository, onOpen, onPlay,
                            scrolledPast = { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "episode-grid" }?.offset?.let { -it } ?: 0 })
                    }
                    else -> section("episode-list", pageScroll) {
                    val upNextFocus = remember { FocusRequester() }
                    Column(
                        Modifier.focusProperties {
                            enter = { if (upNext != null && it == androidx.compose.ui.focus.FocusDirection.Down) upNextFocus else FocusRequester.Default }
                        }.focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listed.forEach { episode ->
                            androidx.compose.runtime.key(episode.id) {
                                val isNext = episode.id == upNext?.id
                                EpisodeLine(
                                    dev.raven.tv.ui.partners.spoilerSafe(episode), repository.imageUrl(episode, ImageKind.PRIMARY, 360),
                                    onOpen = { onOpen(episode) },
                                    onPlay = { onPlay(episode, false) }.takeIf { episode.isPlayable },
                                    upNext = isNext,
                                    modifier = if (isNext) Modifier.focusRequester(upNextFocus) else Modifier,
                                )
                            }
                        }
                    }
                    }
                }
            }
            // A film's cast comes straight under its buttons, before chapters, Mix and the collection: who's in
            // it is what people look for first (a show's comes after its seasons, an episode's after the season).
            if (filmCastFirst && !side) castSection()
            if (item.kind != ItemKind.EPISODE) steadyDetails()
            // A film's or episode's chapters (Customize → Information → Chapters).
            if (item.isPlayable && item.chapters.size > 1 && prefs.shows(dev.raven.core.details.DetailsPart.CHAPTERS)) {
                section("chapters", pageScroll) { if (look?.has(dev.raven.core.details.DetailsTouch.FILMSTRIP) == true) Filmstrip(item, repository, onPlayFrom) else ChaptersRow(item, repository, onPlayFrom) }
            }
            // How the dialogue sits in the mix (Customize → Information → Mix), once the Companion has measured it.
            if (mix != null && prefs.shows(dev.raven.core.details.DetailsPart.MIX)) {
                section("mix", pageScroll) { MixPanel(mix, Modifier.padding(horizontal = PagePadding, vertical = 12.dp)) }
            }
            // An episode's page: the rest of its season (and the show's other seasons).
            if (item.kind == ItemKind.EPISODE && !side && state.seasons.isNotEmpty()) {
                section("seasons", pageScroll) {
                    // One season: its name heads the row (a single chip to choose from chose nothing).
                    if (state.seasons.size > 1) SeasonSelector(state.seasons, state.selectedSeason, vm::selectSeason)
                    else state.seasons.first().let { only -> RowTitle(only.name.ifBlank { stringResource(R.string.details_rows_season_number, only.indexNumber.toString()) }) }
                }
                section("episodes", pageScroll) {
                    Column {
                        // Coming down into the row lands on this episode (then the one last focused there).
                        val here = remember { FocusRequester() }
                        val start = state.episodes.indexOfFirst { it.id == item.id }
                        val safeEpisodes = dev.raven.tv.ui.partners.spoilerSafe(state.episodes)
                        LazyRow(
                            state = androidx.compose.foundation.lazy.rememberLazyListState((start - 1).coerceAtLeast(0)),
                            contentPadding = PaddingValues(horizontal = PagePadding),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = if (start >= 0) Modifier.focusRestorer(here) else Modifier,
                        ) {
                            // Spoiler-safe: an episode not seen yet is "Episode 5", blurred, with no description.
                            items(safeEpisodes, key = { it.id }) { episode ->
                                val thisOne = episode.id == item.id
                                MediaCard(
                                    item = episode,
                                    imageUrl = repository.imageUrl(episode, ImageKind.PRIMARY, 300),
                                    width = 280.dp,
                                    aspectRatio = 16f / 9f,
                                    title = if (episode.spoiler) episode.name else "${episode.indexNumber ?: "–"}. ${episode.name.orEmpty()}",
                                    subtitle = listOfNotNull(
                                        if (thisOne) stringResource(R.string.details_screen_this_one) else (dev.raven.core.model.AirDates.status(episode, System.currentTimeMillis()) ?: episode.runtimeMs?.let(::formatRuntime))?.text(),
                                    ).joinToString(" · ").ifEmpty { null },
                                    onFocus = { focusedEpisode = episode },
                                    onClick = { if (thisOne) { if (episode.isPlayable) onPlay(episode, false) } else onOpen(episode) },
                                    onPlay = { if (episode.isPlayable) onPlay(episode, false) },
                                    modifier = if (thisOne) Modifier.focusRequester(here) else Modifier,
                                )
                            }
                        }
                        // Overview of the focused episode, so the row stays compact.
                        val ep = focusedEpisode?.takeIf { f -> state.episodes.any { it.id == f.id } }
                        val prefs = LocalDisplayPrefs.current
                        Text(
                            ep?.let { dev.raven.tv.ui.partners.plotOf(it) }.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = PagePadding).padding(top = 12.dp).fillMaxWidth(0.6f).height(44.dp),
                        )
                    }
                }
            }

            if (item.kind == ItemKind.EPISODE) steadyDetails()

            // A film's collection (its saga), in release order, this one marked.
            if (state.collection.isNotEmpty()) {
                section("collection", pageScroll) {
                    Column {
                        RowTitle(stringResource(R.string.details_screen_the_collection))
                        val here = remember { FocusRequester() }
                        val start = state.collection.indexOfFirst { it.id == item.id }
                        LazyRow(
                            state = androidx.compose.foundation.lazy.rememberLazyListState((start - 1).coerceAtLeast(0)),
                            contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = if (start >= 0) Modifier.focusRestorer(here) else Modifier,
                        ) {
                            items(state.collection, key = { it.id }) { film ->
                                val thisOne = film.id == item.id
                                MediaCard(
                                    item = film,
                                    imageUrl = repository.imageUrl(film, ImageKind.PRIMARY, 360),
                                    width = 140.dp,
                                    aspectRatio = 2f / 3f,
                                    title = film.name,
                                    subtitle = if (thisOne) stringResource(R.string.details_screen_this_one) else film.productionYear?.toString(),
                                    onClick = { if (!thisOne) onOpen(film) },
                                    modifier = if (thisOne) Modifier.focusRequester(here) else Modifier,
                                )
                            }
                        }
                    }
                }
            }
            if (!filmCastFirst) castSection()

            if (state.tracks.isNotEmpty()) {
                items(state.tracks.size, key = { "track-" + state.tracks[it].id }) { i ->
                    val t = state.tracks[i]
                    ListItem(
                        selected = false,
                        onClick = { onPlayQueue(state.tracks.drop(i)) },
                        modifier = Modifier.padding(horizontal = PagePadding),
                        leadingContent = { Text("${t.indexNumber ?: i + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        headlineContent = { Text(t.name) },
                        supportingContent = t.artists.joinToString().takeIf { it.isNotBlank() && it != item.albumArtist }?.let { by -> { Text(by) } },
                        trailingContent = t.runtimeMs?.takeIf { prefs.runtime }?.let { ms -> { Text(dev.raven.core.model.formatClock(ms)) } },
                    )
                }
            }
            if (state.albums.isNotEmpty()) {
                section("albums", pageScroll) {
                    Column {
                        RowTitle(stringResource(R.string.details_screen_albums))
                        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(state.albums, key = { it.id }) { album ->
                                MediaCard(item = album, imageUrl = repository.imageUrl(album, ImageKind.PRIMARY, 360), width = 180.dp, aspectRatio = 1f, title = album.name, subtitle = album.productionYear?.toString(), onClick = { onOpen(album) })
                            }
                        }
                    }
                }
            }
            if (state.issues.isNotEmpty()) {
                section("issues", pageScroll) {
                    Column {
                        RowTitle(stringResource(R.string.details_screen_in_this_series))
                        val start = state.issues.indexOfFirst { it.id == state.item?.id }.coerceAtLeast(0)
                        LazyRow(
                            state = androidx.compose.foundation.lazy.rememberLazyListState((start - 1).coerceAtLeast(0)),
                            contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(state.issues, key = { it.id }) { book ->
                                MediaCard(
                                    item = book,
                                    imageUrl = repository.imageUrl(book, ImageKind.PRIMARY, 360),
                                    width = 140.dp,
                                    aspectRatio = 2f / 3f,
                                    title = dev.raven.core.comics.ComicSeries.label(book),
                                    subtitle = when { book.id == state.item?.id -> stringResource(R.string.details_screen_this_one); book.user.played -> stringResource(R.string.details_screen_read); dev.raven.core.comics.ComicSeries.inProgress(book) -> stringResource(R.string.details_screen_reading); else -> null },
                                    onClick = { if (book.id != state.item?.id) onOpen(book) },
                                )
                            }
                        }
                    }
                }
            }
            if (state.contents.isNotEmpty()) {
                section("contents", pageScroll) {
                    var removing by remember { mutableStateOf<MediaItem?>(null) }
                    Column {
                        RowTitle(if (canCollect) stringResource(R.string.details_screen_in_collection_removable) else stringResource(R.string.details_screen_in_collection))
                        LazyRow(contentPadding = PaddingValues(horizontal = PagePadding), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(state.contents, key = { it.id }) { member ->
                                MediaCard(
                                    item = member,
                                    imageUrl = repository.imageUrl(member, ImageKind.PRIMARY, 360),
                                    width = 140.dp,
                                    aspectRatio = 2f / 3f,
                                    onClick = { onOpen(member) },
                                    onLongClick = if (canCollect) ({ removing = member }) else null,
                                )
                            }
                        }
                    }
                    removing?.let { member ->
                        val keep = remember { androidx.compose.ui.focus.FocusRequester() }
                        dev.raven.tv.ui.lists.TvDialog({ removing = null }, width = 520) {
                            Text(stringResource(R.string.details_screen_remove_member, member.name.toString()), style = MaterialTheme.typography.headlineSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = { removing = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.details_screen_keep_it)) }
                                Button(onClick = { vm.removeFromCollection(member); removing = null }) { Text(stringResource(R.string.details_screen_remove)) }
                            }
                            TakeFocus(keep)
                        }
                    }
                }
            }
            if (state.extras.isNotEmpty() && !tabbed) {
                section("extras", pageScroll) { ExtrasRow(state.extras, repository, onPlay, stringResource(R.string.details_screen_extras)) }
            }
            if (state.similar.isNotEmpty() && prefs.similar && !tabbed) {
                section("similar", pageScroll) { SimilarRow(state.similar, repository, onOpen, stringResource(R.string.details_screen_more_like_this)) }
            }
        } }
        if (side && look != null) SidePanelPage(
            look, tint, playFocus, stripFocus, stripReady = { strip != null && list.firstVisibleItemIndex == 0 },
            onPanelFocused = { headerFocused = it }, panel = lookHeader, rows = rows,
        ) else rows()
        }
    }
}
}

/**
 * One of the page's sections. The page's own scrolling ([SectionScroll]) is for the page alone: inside a
 * section (a row of cast, chapters) the TV's usual scrolling ([usual]) applies again.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.section(
    key: String,
    usual: androidx.compose.foundation.gestures.BringIntoViewSpec,
    content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit,
) = item(key = key) {
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides usual) { content() }
}

/** Where a section the page scrolls to sits: the gap between sections, so nothing of the one above shows. */
private val SectionTop = 32.dp

/**
 * How the page follows focus: by whole sections. Focus in the header (Play and the buttons beside it, moving
 * along them included) keeps the page at its top; focus in a section below brings that section's top to
 * [sectionTop] px from the screen's top, the whole of it in view where it fits. Where the focused part
 * wouldn't be in view that way (deep in a section taller than the screen), the TV's usual scrolling
 * ([usual]). While [holding] (focus among List with preview's or Timeline's episodes, set the moment focus
 * arrives or leaves, before anything asks to be brought into sight) the page holds still: the episodes
 * scroll only within their own list.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class SectionScroll(
    private val usual: androidx.compose.foundation.gestures.BringIntoViewSpec,
    private val list: androidx.compose.foundation.lazy.LazyListState,
    private val sectionTop: Float,
) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    var holding = false
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (holding) return 0f
        // The section the focused part is in (by its middle: a focused button grows a little past its section).
        val middle = offset + size / 2f
        val section = list.layoutInfo.visibleItemsInfo.firstOrNull { middle >= it.offset && middle < it.offset + it.size }
            ?: return usual.calculateScrollDistance(offset, size, containerSize)
        val distance = if (section.index == 0) section.offset.toFloat() else section.offset - sectionTop
        val top = offset - distance
        return if (top >= 0f && top + size <= containerSize) distance else usual.calculateScrollDistance(offset, size, containerSize)
    }
}

/** How long the words and buttons of a page that rests on its artwork (Artwork first) stay with nothing pressed. */
internal const val IdleFadeMs = 10_000L

/**
 * Artwork first: the page opens on its artwork alone, the title small in its corner. Any press fades the words
 * and buttons in and does nothing else (its release is swallowed too); after [IdleFadeMs] with nothing pressed,
 * while the page is at its top and has the screen (no list or dialog open over it), they fade out again.
 * Never while a screen reader is on: what it reads must stay.
 */
internal class IdleFade(val on: Boolean) {
    var faded by mutableStateOf(on)
    var nudges by androidx.compose.runtime.mutableIntStateOf(0)
    /** 0 (all shown) to 1 (the artwork alone), read only where drawn so fading never rebuilds the page. */
    lateinit var amount: androidx.compose.runtime.State<Float>
    private var swallowUp = false

    fun key(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (!on) return false
        val down = event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
        return when {
            faded && down -> { faded = false; swallowUp = true; nudges++; true }
            swallowUp && !down -> { swallowUp = false; true }
            else -> { if (down) nudges++; false }
        }
    }
}

@Composable
private fun rememberIdleFade(wanted: Boolean, list: androidx.compose.foundation.lazy.LazyListState): IdleFade {
    val context = androidx.compose.ui.platform.LocalContext.current
    val reader = remember { (context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    val idle = remember(wanted, reader) { IdleFade(wanted && !reader) }
    idle.amount = androidx.compose.animation.core.animateFloatAsState(
        if (idle.faded) 1f else 0f, androidx.compose.animation.core.tween(if (idle.faded) 1200 else 320), label = "idle",
    )
    val atTop by remember(list) { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 48 } }
    val shown = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(idle, idle.nudges, atTop, shown) {
        // Scrolled down, or something open over the page: everything shows. Otherwise, once shown, it rests
        // again after a while with nothing pressed (and as the page opens it's already resting).
        if (!idle.on || !atTop || !shown) { idle.faded = false; return@LaunchedEffect }
        if (!idle.faded) { kotlinx.coroutines.delay(IdleFadeMs); idle.faded = true }
    }
    return idle
}

/** The title small over the artwork while the page rests, and how to bring the rest in. */
@Composable
private fun IdleTitle(item: MediaItem, modifier: Modifier) {
    Row(modifier.padding(start = PagePadding, bottom = 36.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            item.displayTitle,
            style = MaterialTheme.typography.headlineLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, shadow = androidx.compose.ui.graphics.Shadow(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.7f), blurRadius = 16f)),
            maxLines = 1,
        )
        Text(
            dev.raven.core.details.LookWords.idlePress.text(),
            style = MaterialTheme.typography.bodyMedium.copy(shadow = androidx.compose.ui.graphics.Shadow(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.7f), blurRadius = 10f)),
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f), modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}
