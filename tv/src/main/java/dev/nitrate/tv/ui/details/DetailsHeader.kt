package dev.nitrate.tv.ui.details

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ListItem
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.R
import kotlinx.coroutines.launch
import dev.nitrate.core.playback.audioChoices
import dev.nitrate.core.playback.subtitleChoices
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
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
import dev.nitrate.tv.ui.components.PlaceButton
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.ImageKind

@Composable
internal fun Header(
    item: MediaItem,
    repository: MediaServer,
    state: DetailsState,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (MediaItem, Boolean) -> Unit,
    onManage: ((String) -> Unit)?,
    canCollect: Boolean,
    onPlayQueue: (List<MediaItem>) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onBrowse: (String, String?, Int?) -> Unit,
    checkPlayback: (suspend (MediaItem) -> dev.nitrate.core.playback.PlaybackDiagnosis)?,
    applyPlaybackFix: suspend (MediaItem, dev.nitrate.core.playback.PlaybackFix) -> Unit,
    trackSetup: (suspend (MediaItem) -> dev.nitrate.core.playback.TrackSetup)? = null,
    pickTrack: suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.model.StreamKind, Int) -> dev.nitrate.core.playback.TrackSetup = { _, s, _, _ -> s },
    onPlayFrom: (MediaItem, Long) -> Unit = { i, _ -> onPlay(i, false) },
    /** The season this show's page was opened at (a season's page): the heading names it. */
    season: MediaItem? = null,
    chat: dev.nitrate.android.playback.DetailsChat? = null,
    removeMadeTrack: (suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.playback.TrackChoice) -> dev.nitrate.core.playback.TrackSetup)? = null,
    /** How much of the width the title's column takes (null: the usual); a show page's layout sets it when something sits beside it. */
    fraction: Float? = null,
    /** Room at the column's left (less when a poster sits there). */
    start: androidx.compose.ui.unit.Dp = PagePadding,
) {
    // Music pages have more buttons in a row.
    val wideHeader = item.kind == ItemKind.MUSIC_ALBUM || item.kind == ItemKind.MUSIC_ARTIST
    // Customize's layout: the title at the left (standard), centred, or with a panel of the file's facts beside it.
    val layout = LocalDisplayPrefs.current.detailsLayout
    val centred = layout == dev.nitrate.core.pages.DetailsLayout.CENTRED && !wideHeader
    val factsPanel = layout == dev.nitrate.core.pages.DetailsLayout.CATALOGUE && !wideHeader && item.isPlayable
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
    androidx.compose.runtime.CompositionLocalProvider(dev.nitrate.tv.ui.components.LocalCentred provides centred) {
    Column(
        if (centred) Modifier.padding(start = PagePadding + 96.dp, end = PagePadding + 96.dp, top = 48.dp).fillMaxWidth()
        else Modifier.padding(start = start, end = PagePadding, top = 48.dp).fillMaxWidth(fraction ?: if (wideHeader) 0.95f else 0.6f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // A season's page keeps its header short, so its episodes start on the first screen.
        if (season == null) Spacer(Modifier.height(24.dp))
        if (item.kind == ItemKind.EPISODE) {
            WhereItBelongs(item, state, onOpen)
            // An episode not seen yet goes by "Episode 5" here too.
            val safe = dev.nitrate.tv.ui.partners.spoilerSafe(item)
            Text(
                if (safe.spoiler) safe.name else listOfNotNull(item.indexNumber?.let { "$it." }, item.name).joinToString(" "),
                style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null,
            )
            EpisodeNeighbours(item, state, onOpen)
        } else if (season != null) {
            // A season's page: the show (opening its own page), the season, and how far through it the user is.
            // The show above the season's name (the name itself is the heading just under it, not repeated).
            PlaceButton(item.name) { onOpen(item) }
            Text(season.name.ifBlank { stringResource(R.string.details_header_season_number, "${season.indexNumber}") }, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SeasonFactsLine(state.episodes)
        } else {
            TitleOrLogo(item, repository.logoUrl(item))
            item.episodeLabel?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
        }
        val music = item.kind == ItemKind.MUSIC_ALBUM || item.kind == ItemKind.MUSIC_ARTIST
        if (item.kind == ItemKind.MUSIC_ALBUM) item.albumArtist?.let { Text(stringResource(R.string.details_header_by_artist, it), style = MaterialTheme.typography.titleLarge) }
        if (season == null) {
            ItemMetaLine(item)
            GenreLine(item)
            // A show's airing, network and how far through it; a film's or episode's credits and history.
            if (item.kind == ItemKind.SERIES) ShowFacts(item, state)
            else if (item.isPlayable) {
                CreditsLine(item)
                HistoryLine(item, state.watches)
            }
        }
        val prefs = LocalDisplayPrefs.current
        item.tagline?.takeIf { prefs.tagline && season == null }?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary, textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null)
        }
        // A season's own description when it has one, else the show's. Spoiler hiding goes by what the
        // page is about (the season on a season's page): until it's seen, the description waits.
        (season?.overview?.takeIf { it.isNotBlank() } ?: item.overview)?.takeIf { prefs.overview }?.let { overview ->
            var revealed by remember(item.id, season?.id) { mutableStateOf(false) }
            if (!dev.nitrate.tv.ui.partners.descriptionHidden(season ?: item) || revealed) Description(overview, title = (season ?: item).name)
            else HiddenDescription { revealed = true }
        }
        Spacer(Modifier.height(4.dp))
        if (music) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val scope = rememberCoroutineScope()
            val tracks = state.tracks
            if (tracks.isNotEmpty()) {
                Button(onClick = { onPlayQueue(tracks) }, modifier = Modifier.focusRequester(playFocus)) { Text(stringResource(R.string.details_header_play)) }
                OutlinedButton(onClick = { onPlayQueue(tracks.shuffled()) }) { Text(stringResource(R.string.details_header_shuffle)) }
            }
            OutlinedButton(
                onClick = { scope.launch { vm.instantMix().takeIf { it.isNotEmpty() }?.let(onPlayQueue) } },
                modifier = if (tracks.isEmpty()) Modifier.focusRequester(playFocus) else Modifier,
            ) { Text(stringResource(R.string.details_header_instant_mix)) }
            item.albumArtistId?.takeIf { item.kind == ItemKind.MUSIC_ALBUM }?.let { artistId ->
                OutlinedButton(onClick = { onOpen(MediaItem(artistId, item.albumArtist.orEmpty(), ItemKind.MUSIC_ARTIST)) }) { Text(stringResource(R.string.details_header_artist)) }
            }
            OutlinedButton(onClick = vm::toggleFavorite) { Text(if (item.user.isFavorite) stringResource(R.string.details_header_favourite) else stringResource(R.string.details_header_add_favourite)) }
            if (item.kind == ItemKind.MUSIC_ALBUM) {
                var adding by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.details_header_add_to)) }
                if (adding) dev.nitrate.tv.ui.lists.AddToListDialog(repository, item, canCollect) { adding = false }
            }
        } else {
            // What "Play" means depends on the type: resume a movie, or the next episode of a series.
            // A season's page plays that season: its next unwatched episode, else its first.
            val seasonEpisodes = state.episodes.filter { !it.isMissing }
            val playTarget: MediaItem? = when {
                season != null -> seasonEpisodes.firstOrNull { !it.user.played } ?: seasonEpisodes.firstOrNull()
                item.kind == ItemKind.SERIES -> state.nextUp ?: state.episodes.firstOrNull()
                else -> item
            }
            val resumeMs = playTarget?.user?.positionMs ?: 0L
            val playLabel = when {
                // A comic: Read (or where it was left), opened in the reader.
                item.kind == ItemKind.BOOK -> dev.nitrate.core.comics.ComicProgress.readLabel(item).text()
                playTarget == null -> stringResource(R.string.details_header_play)
                // A show or season: "Play S2:E4", or "Continue S2:E4" part-way through it.
                item.kind == ItemKind.SERIES -> dev.nitrate.core.details.ShowPages.playLabel(playTarget)
                resumeMs > 0 -> stringResource(R.string.details_header_resume_from, formatClock(resumeMs))
                else -> stringResource(R.string.details_header_play)
            }
            val trailer = state.extras.firstOrNull { it.extraType == "Trailer" }
            val context = androidx.compose.ui.platform.LocalContext.current
            var moreOpen by remember { mutableStateOf(false) }
            var hint by remember { mutableStateOf<String?>(null) }
            // Group or Individual: the page's pill, for a title in one of the user's groups (one OK to switch).
            dev.nitrate.tv.ui.partners.ViewingPill(item)
            val marks = dev.nitrate.tv.ui.partners.LocalGroupMarks.current
            // One short row: play, start over, the trailer, then watched, favourite and everything else under More.
            // At its own width, past the header's text column when it needs to be: never squeezed, so More
            // and the round buttons always show whole.
            Row(
                Modifier.wrapContentWidth(if (centred) Alignment.CenterHorizontally else Alignment.Start, unbounded = true),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { playTarget?.let { onPlay(it, false) } },
                    enabled = playTarget != null && (item.kind == ItemKind.SERIES || item.kind == ItemKind.BOOK || item.isPlayable),
                    modifier = Modifier.focusRequester(playFocus),
                ) { Text(playLabel) }
                if (resumeMs > 0 && playTarget != null) RoundAction(Icons.Filled.Refresh, stringResource(R.string.details_header_from_start), active = false, onHint = { hint = it }, onClick = { onPlay(playTarget, true) })
                if (trailer != null || item.remoteTrailers.isNotEmpty()) OutlinedButton(onClick = {
                    if (trailer != null) onPlay(trailer, true)
                    else runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(item.remoteTrailers.first().url))) }
                }) { Text(stringResource(R.string.details_header_trailer)) }
                // Individual: the check (the user's own Watched); Group: the people mark (the group's), never both.
                if (marks == null) RoundAction(
                    Icons.Filled.Check,
                    if (item.user.played) stringResource(R.string.details_header_watched) else stringResource(R.string.details_header_mark_watched),
                    active = item.user.played, onHint = { hint = it }, onClick = vm::togglePlayed,
                )
                dev.nitrate.tv.ui.partners.groupMarkFor(item)?.let { g ->
                    RoundAction(
                        dev.nitrate.tv.ui.partners.GroupIcon, dev.nitrate.core.partners.GroupMarks.label(g, item).text(),
                        active = dev.nitrate.core.partners.GroupMarks.watched(g, item), onHint = { hint = it }, onClick = { marks?.toggle(g, item) },
                    )
                }
                RoundAction(
                    if (item.user.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (item.user.isFavorite) stringResource(R.string.details_header_favourite) else stringResource(R.string.details_header_add_favourite),
                    active = item.user.isFavorite, onHint = { hint = it }, onClick = vm::toggleFavorite,
                )
                RoundAction(Icons.Filled.MoreVert, stringResource(R.string.details_header_more), active = false, onHint = { hint = it }, onClick = { moreOpen = true })
                // A show or season: when what Play starts would end, after the buttons so they stay together
                // (a film's or episode's is in its meta line).
                if (item.kind == ItemKind.SERIES) Box(Modifier.padding(start = 8.dp)) { FinishTime(playTarget) }
            }
            // The focused round button's name, in room kept for it so nothing moves.
            dev.nitrate.tv.ui.components.ActionHint(hint)
            // A change the server refused, and why (the marks stay as the server has them).
            val actionError = vm.state.collectAsState().value.actionError
            actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            // What Play starts with: sound, subtitles and which version, in one quiet line.
            StartsWithLine(item, playTarget, trackSetup, pickTrack, chat, removeMadeTrack)
            if (item.isPlayable && !factsPanel) TechnicalLines(item)
            if (moreOpen) MorePanel(item, repository, playTarget, canCollect, onManage, onBrowse, checkPlayback, applyPlaybackFix, onPlayFrom, onPlay = { onPlay(it, false) }, onOpenShow = { id -> onOpen(MediaItem(id, "", ItemKind.SERIES)) },
                places = placesOf(item, season, state, onOpen)) { moreOpen = false }
        }
        val partners = dev.nitrate.tv.ui.partners.LocalPartnerProgress.current
        val notStarted = stringResource(R.string.details_header_not_started)
        partners.groupBy { it.groupId }.values.forEach { group ->
            Text(
                stringResource(R.string.details_header_watching_with, group.joinToString(", ") { "${it.userName} (${it.last ?: notStarted})" }),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    }
    // Catalogue: the file's facts in a panel of their own beside the title.
    if (factsPanel) TechnicalPanel(item, Modifier.weight(1f).padding(top = 96.dp, end = PagePadding))
    }
}

/** More's "Go to show" and "Go to season": an episode's show and season, a season's show. */
@Composable
internal fun placesOf(item: MediaItem, season: MediaItem?, state: DetailsState, onOpen: (MediaItem) -> Unit): List<Triple<String, String, () -> Unit>> = when {
    season != null -> listOf(Triple(stringResource(R.string.details_header_go_to_show), item.name.orEmpty(), { onOpen(item) }))
    item.kind == ItemKind.EPISODE && item.seriesId != null -> {
        val seriesId = item.seriesId!!
        val seasonName = state.seasons.firstOrNull { it.id == item.seasonId }?.name ?: item.seasonNumber?.let { stringResource(R.string.details_header_season_number, "$it") }
        listOfNotNull(
            Triple(stringResource(R.string.details_header_go_to_show), item.seriesName.orEmpty(), { onOpen(MediaItem(seriesId, item.seriesName.orEmpty(), ItemKind.SERIES)) }),
            seasonName?.let { Triple(stringResource(R.string.details_header_go_to_season), it, { onOpen(MediaItem(item.seasonId ?: seriesId, it, ItemKind.SEASON, seriesId = seriesId)) }) },
        )
    }
    else -> emptyList()
}

/** "The Night Reel  ›  Season 1": an episode's show and season, each opening its page. */
@Composable
internal fun WhereItBelongs(item: MediaItem, state: DetailsState, onOpen: (MediaItem) -> Unit) {
    val seriesId = item.seriesId ?: return
    val season = state.seasons.firstOrNull { it.id == item.seasonId }
    Row(verticalAlignment = Alignment.CenterVertically) {
        PlaceButton(item.seriesName ?: stringResource(R.string.details_header_the_show)) { onOpen(MediaItem(seriesId, item.seriesName.orEmpty(), ItemKind.SERIES)) }
        val seasonName = season?.name ?: item.seasonNumber?.let { stringResource(R.string.details_header_season_number, "$it") }
        if (seasonName != null) {
            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            PlaceButton(seasonName) { onOpen(MediaItem(item.seasonId ?: seriesId, seasonName, ItemKind.SEASON, seriesId = seriesId)) }
        }
    }
}

/**
 * A description held back as a spoiler: one quiet button saying so ("Description hidden", with the
 * crossed-out eye); OK shows it on this page, as Play shows the rest.
 */
@Composable
internal fun HiddenDescription(onReveal: () -> Unit) {
    OutlinedButton(
        onClick = onReveal, contentPadding = PaddingValues(start = 14.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
        colors = androidx.tv.material3.OutlinedButtonDefaults.colors(containerColor = ButtonGlass, contentColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.82f)),
        border = dev.nitrate.tv.ui.theme.glassEdge(),
    ) {
        androidx.tv.material3.Icon(HiddenIcon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.details_header_plot_hidden), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * A quiet link: words (with an icon where one helps) that take the buttons' dark glass and a white edge only
 * when focused. For places (an episode's show, season and neighbours) and for revealing what's held back,
 * never for the page's actions, which are buttons (docs/design.md).
 */
@Composable
internal fun QuietLink(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    OutlinedButton(
        // Its own height, not a button's: the line sits as close to the title as any other words.
        onClick = onClick, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 12.dp),
        colors = androidx.tv.material3.OutlinedButtonDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.78f),
            focusedContainerColor = ButtonGlass, focusedContentColor = androidx.compose.ui.graphics.Color.White,
        ),
        border = androidx.tv.material3.OutlinedButtonDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, androidx.compose.ui.graphics.Color.White)),
        ),
    ) {
        icon?.let {
            androidx.tv.material3.Icon(it, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The crossed-out eye of something hidden (Material's "visibility off"; the core icon set has none). */
internal val HiddenIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("Hidden", 24.dp, 24.dp, 24f, 24f).addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2zM11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z",
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.White),
    ).build()
}

/** The height of one of what Play starts with: a line of words, lower than a button. */
private val ChoiceHeight = 36.dp

/** One of what Play starts with as a small button: what it is above what's chosen. */
@Composable
private fun ChoiceButton(label: String, value: String, modifier: Modifier = Modifier, wide: Boolean = false, onClick: () -> Unit) {
    // [wide] (the side panel): a whole line, the choice at its far end; its glass reaches past the words either side, so they line up with the page's.
    OutlinedButton(
        onClick = onClick, modifier = modifier.then(if (wide) Modifier.layout { measurable, limits ->
            val out = 12.dp.roundToPx()
            val placed = measurable.measure(limits.copy(minWidth = limits.maxWidth + 2 * out, maxWidth = limits.maxWidth + 2 * out))
            layout(limits.maxWidth, placed.height) { placed.place(-out, 0) }
        } else Modifier).height(if (wide) 32.dp else ChoiceHeight),
        scale = androidx.tv.material3.OutlinedButtonDefaults.scale(focusedScale = if (wide) 1f else 1.1f), contentPadding = PaddingValues(horizontal = 12.dp),
        // Quiet words in a line ("Audio English · 5.1"), taking the glass and a white edge only when focused:
        // what Play starts with is a detail, not one more button (docs/design.md).
        colors = androidx.tv.material3.OutlinedButtonDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent, contentColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.92f),
            focusedContainerColor = ButtonGlass, focusedContentColor = androidx.compose.ui.graphics.Color.White,
        ),
        border = androidx.tv.material3.OutlinedButtonDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, androidx.compose.ui.graphics.Color.White)),
        ),
    ) {
        Text(label, style = lookType.fact.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = androidx.tv.material3.LocalContentColor.current.copy(alpha = 0.72f), maxLines = 1)
        Spacer(Modifier.width(if (wide) 16.dp else 8.dp))
        Text(value, style = lookType.fact, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (wide) androidx.compose.ui.text.style.TextAlign.End else null,
            modifier = if (wide) Modifier.weight(1f) else Modifier.widthIn(max = 260.dp))
    }
}

/**
 * "Audio: English · 5.1  ·  Subtitles: Off  ·  Version: 4K  ·  Chat: Off": what Play starts with, as
 * one quiet line. OK opens the choices; a track picked is remembered for the show (or title), as in
 * the player. Chat (a title in one of the user's watch groups): Off, New chat or an earlier chat to
 * replay, for the playback Play starts from this page only (`ChatChoices`).
 */
@Composable
internal fun StartsWithLine(
    item: MediaItem,
    playTarget: MediaItem?,
    trackSetup: (suspend (MediaItem) -> dev.nitrate.core.playback.TrackSetup)?,
    pickTrack: suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.model.StreamKind, Int) -> dev.nitrate.core.playback.TrackSetup,
    chat: dev.nitrate.android.playback.DetailsChat? = null,
    removeMadeTrack: (suspend (MediaItem, dev.nitrate.core.playback.TrackSetup, dev.nitrate.core.playback.TrackChoice) -> dev.nitrate.core.playback.TrackSetup)? = null,
    /** The details looks: one small button for each (what it is over what's chosen), each opening its own choices at once. */
    asButtons: Boolean = false,
    /** With [asButtons]: one under the other, each a line as wide as its column (the side panel). */
    stacked: Boolean = false,
) {
    var setup by remember(playTarget?.id) { mutableStateOf<dev.nitrate.core.playback.TrackSetup?>(null) }
    val chatFor = playTarget?.takeIf { it.isPlayable && chat?.choosable?.invoke(it) == true }
    val picks by dev.nitrate.android.playback.ChatChoices.picks.collectAsState()
    // Until picked here, the user's own setting (Settings, Group chat).
    val chatDefault = dev.nitrate.core.companion.ChatPick.default(chat?.chatOn?.invoke(dev.nitrate.tv.ui.components.LocalDisplayPrefs.current) ?: true)
    val chatPick = chatFor?.let { picks[it.id] } ?: chatDefault
    // The groups' threads, asked for when the Chat choice first opens (and for an older thread's name).
    // Read again when the page's pill flips (Group and Individual list different conversations).
    var threads by remember(chatFor?.id, chat?.viewing) { mutableStateOf<dev.nitrate.core.companion.ChatLists?>(null) }
    chatFor?.let { f -> LaunchedEffect(f.id, chat?.viewing) { dev.nitrate.android.playback.ChatChoices.viewing(f.id, chat?.viewing) } }
    val offsetAt = { ms: Long -> java.util.TimeZone.getDefault().getOffset(ms) / 60_000 }
    val chatName = dev.nitrate.core.companion.ChatPick.label(chatPick, threads?.groups.orEmpty(), threads?.solo.orEmpty(), offsetAt).text()
    LaunchedEffect(playTarget?.id) {
        setup = playTarget?.takeIf { it.isPlayable && trackSetup != null }?.let { runCatching { trackSetup!!(it) }.getOrNull() }
    }
    var version by remember(item.id) { mutableStateOf(dev.nitrate.android.playback.VersionChoices[item.id]) }
    val versions = item.versions.size > 1
    val s = setup?.takeIf { it.hasChoices }
    if (s == null && !versions && chatFor == null) return
    val versionName = item.versions.firstOrNull { it.id == version }?.label?.text() ?: stringResource(R.string.details_header_auto)
    val tracksShown = s != null
    val parts = listOfNotNull(
        s?.takeIf { tracksShown }?.let { stringResource(R.string.details_header_audio_line, it.audioName.text()) }, s?.takeIf { tracksShown }?.let { stringResource(R.string.details_header_subtitles_line, it.subtitleName.text()) }, if (versions) stringResource(R.string.details_header_version_line, versionName) else null,
        chatFor?.let { stringResource(R.string.details_header_chat_line, chatName) },
    )
    var open by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Free to run a little past the column (whose width the paragraphs keep), so a long line isn't cut short.
    val centred = dev.nitrate.tv.ui.components.LocalCentred.current
    // Where each button is, so its choices open beside it.
    val anchors = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
    fun at(key: String) = Modifier.onGloballyPositioned { anchors[key] = it.boundsInWindow() }
    val anchorFor = { key: String -> if (asButtons) anchors[key] else null }
    val buttons = @Composable {
        if (s != null && tracksShown) {
            ChoiceButton(stringResource(R.string.details_header_audio), s.audioName.text(), at("audio"), stacked) { picking = "audio" }
            ChoiceButton(stringResource(R.string.details_header_subtitles), s.subtitleName.text(), at("subtitles"), stacked) { picking = "subtitles" }
        }
        if (versions) ChoiceButton(stringResource(R.string.details_header_version), versionName, at("version"), stacked) { picking = "version" }
        if (chatFor != null) ChoiceButton(stringResource(R.string.details_header_chat), chatName, at("chat"), stacked) { picking = "chat" }
    }
    if (asButtons && stacked) Column { buttons() }
    else if (asButtons) androidx.compose.foundation.layout.Row(
        Modifier.wrapContentWidth(if (centred) Alignment.CenterHorizontally else Alignment.Start, unbounded = true),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) { buttons() } else Crumb(
        parts.joinToString("   ·   "),
        Modifier.wrapContentWidth(if (centred) Alignment.CenterHorizontally else Alignment.Start, unbounded = true)
            .widthIn(max = 880.dp).offset(x = if (centred) 0.dp else (-10).dp),
    ) { open = true }
    if (open) {
        val first = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ open = false }) {
            Text(stringResource(R.string.details_header_starts_with), style = MaterialTheme.typography.headlineSmall)
            if (s != null && tracksShown) {
                ListItem(selected = false, onClick = { open = false; picking = "audio" }, headlineContent = { Text(stringResource(R.string.details_header_audio)) }, supportingContent = { Text(s.audioName.text()) },
                    modifier = Modifier.focusRequester(first))
                ListItem(selected = false, onClick = { open = false; picking = "subtitles" }, headlineContent = { Text(stringResource(R.string.details_header_subtitles)) }, supportingContent = { Text(s.subtitleName.text()) })
            }
            val above = s != null && tracksShown
            if (versions) ListItem(selected = false, onClick = { open = false; picking = "version" }, headlineContent = { Text(stringResource(R.string.details_header_version)) }, supportingContent = { Text(versionName) },
                modifier = if (!above) Modifier.focusRequester(first) else Modifier)
            if (chatFor != null) ListItem(selected = false, onClick = { open = false; picking = "chat" }, headlineContent = { Text(stringResource(R.string.details_header_chat)) }, supportingContent = { Text(chatName) },
                modifier = if (!above && !versions) Modifier.focusRequester(first) else Modifier)
        }
        TakeFocus(first)
    }
    when (picking) {
        "audio", "subtitles" -> if (s != null && playTarget != null) {
            val audio = picking == "audio"
            val kind = if (audio) dev.nitrate.core.model.StreamKind.AUDIO else dev.nitrate.core.model.StreamKind.SUBTITLE
            dev.nitrate.tv.ui.player.TrackDialog(
                if (audio) stringResource(R.string.details_header_audio) else stringResource(R.string.details_header_subtitles),
                if (audio) s.audioChoices() else s.subtitleChoices(),
                if (audio) s.audioIndex else s.subtitleIndex,
                onSelect = { index -> picking = null; scope.launch { setup = pickTrack(playTarget, s, kind, index) } },
                onDismiss = { picking = null },
                onRemove = if (audio || removeMadeTrack == null) null else ({ choice ->
                    picking = null
                    scope.launch { setup = runCatching { removeMadeTrack(playTarget, s, choice) }.getOrNull() ?: s }
                }),
                anchor = anchorFor(picking!!),
            )
        }
        "chat" -> if (chatFor != null && chat != null) {
            var asking by remember { mutableStateOf<dev.nitrate.core.companion.ThreadGroup?>(null) }
            var askingSolo by remember { mutableStateOf(false) }
            // The user's own Individual thread whose choices are open (Share…, Stop sharing, Delete), and the page open on it.
            var choicesFor by remember { mutableStateOf<dev.nitrate.core.companion.ChatThread?>(null) }
            var threadPage by remember { mutableStateOf<String?>(null) }
            val easy = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode
            suspend fun reload() { threads = chat.threads(chatFor) }
            LaunchedEffect(chatFor.id) { if (threads == null) reload() }
            val first = remember { FocusRequester() }
            dev.nitrate.tv.ui.lists.ChoicesPanel(anchorFor("chat"), { picking = null }) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.details_header_chat), style = MaterialTheme.typography.headlineSmall)
                fun pick(p: dev.nitrate.core.companion.ChatPick) { dev.nitrate.android.playback.ChatChoices.choose(chatFor.id, p); picking = null }
                val off = dev.nitrate.core.companion.ChatPick.Off
                val on = dev.nitrate.core.companion.ChatPick.On
                val lists = threads
                val groups = lists?.groups
                // Focus on what's picked (on On while an older thread picked is still being looked for).
                val pickedListed = chatPick !is dev.nitrate.core.companion.ChatPick.Replay || lists?.all?.any { it.id == chatPick.threadId } == true
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        ListItem(selected = chatPick == off, onClick = { pick(off) }, headlineContent = { Text(stringResource(R.string.details_header_off)) },
                            modifier = if (chatPick == off) Modifier.focusRequester(first) else Modifier)
                    }
                    item {
                        ListItem(selected = chatPick == on, onClick = { pick(on) }, headlineContent = { Text(stringResource(R.string.details_header_on)) },
                            modifier = if (chatPick == on || !pickedListed) Modifier.focusRequester(first) else Modifier)
                    }
                    if (groups == null) item { Text(stringResource(R.string.details_header_loading), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    groups.orEmpty().forEach { g ->
                        if (g.older.isNotEmpty() || g.canStart) item(key = "h-${g.groupId}") {
                            ChatHeading(group = true, (if (groups.orEmpty().size > 1) listOf(dev.nitrate.core.partners.Viewing.GROUP, Words.plain(g.title)).joined() else dev.nitrate.core.partners.Viewing.GROUP).text())
                        }
                        items(g.older.size, key = { g.older[it].id }) { i ->
                            val t = g.older[i]
                            val p = dev.nitrate.core.companion.ChatPick.Replay(t.id)
                            // ▶ from the thread's line reaches its heart: a favourite is never deleted by the server's time rules.
                            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                ListItem(
                                    selected = chatPick == p, onClick = { pick(p) },
                                    headlineContent = { Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt).text()) },
                                    supportingContent = { Text(dev.nitrate.core.companion.Threads.detail(t).text()) },
                                    modifier = Modifier.weight(1f).then(if (chatPick == p) Modifier.focusRequester(first) else Modifier),
                                )
                                ThreadHeart(t.favourite) { scope.launch { runCatching { chat.favourite(chatFor, t.id, !t.favourite) }.onSuccess { reload() } } }
                            }
                        }
                        // Anyone in the group: a new thread (a rewatch), asked first.
                        if (g.canStart && g.current != null) item(key = "new-${g.groupId}") {
                            ListItem(selected = false, onClick = { asking = g }, headlineContent = { Text(stringResource(R.string.details_header_new_thread)) })
                        }
                    }
                    // The user's own Individual chats (the check): only they read them until they share one.
                    val mine = lists?.mine.orEmpty()
                    if (mine.isNotEmpty()) item(key = "h-mine") { ChatHeading(group = false, dev.nitrate.core.partners.Viewing.INDIVIDUAL.text()) }
                    items(mine.size, key = { "m-" + mine[it].id }) { i ->
                        val t = mine[i]
                        val p = dev.nitrate.core.companion.ChatPick.Replay(t.id)
                        val detail = dev.nitrate.core.companion.Threads.mineDetail(t).text()
                        // ▶ from the line reaches its choices (Share…, Stop sharing, Delete).
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                            ListItem(
                                selected = !t.current && chatPick == p,
                                // The current one is where Individual writing goes: OK opens its choices instead of replaying it.
                                onClick = { if (t.current) choicesFor = t else pick(p) },
                                headlineContent = { Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt).text()) },
                                supportingContent = { Text(detail) },
                                modifier = Modifier.weight(1f).then(if (!t.current && chatPick == p) Modifier.focusRequester(first) else Modifier),
                            )
                            androidx.tv.material3.IconButton(onClick = { choicesFor = t }) {
                                androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, contentDescription = stringResource(R.string.details_header_chat_choices))
                            }
                        }
                    }
                    if (mine.any { it.current }) item(key = "new-solo") {
                        ListItem(selected = false, onClick = { askingSolo = true }, headlineContent = { Text(stringResource(R.string.details_header_new_thread)) })
                    }
                    val shared = lists?.sharedWithMe.orEmpty()
                    if (shared.isNotEmpty()) item(key = "h-shared") { ChatHeading(group = false, dev.nitrate.core.companion.Threads.SHARED.text()) }
                    items(shared.size, key = { "s-" + shared[it].id }) { i ->
                        val t = shared[i]
                        val p = dev.nitrate.core.companion.ChatPick.Replay(t.id)
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                            ListItem(
                                selected = chatPick == p, onClick = { pick(p) },
                                headlineContent = { Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt).text()) },
                                supportingContent = { Text(dev.nitrate.core.companion.Threads.detail(t).text()) },
                                modifier = Modifier.weight(1f).then(if (chatPick == p) Modifier.focusRequester(first) else Modifier),
                            )
                            ThreadHeart(t.favourite) { scope.launch { runCatching { chat.favourite(chatFor, t.id, !t.favourite) }.onSuccess { reload() } } }
                        }
                    }
                }
            } }
            TakeFocus(first)
            asking?.let { g ->
                dev.nitrate.tv.ui.lists.TvDialog({ asking = null }) {
                    Text(stringResource(R.string.details_header_start_group_thread), style = MaterialTheme.typography.headlineSmall)
                    val yes = remember { FocusRequester() }
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                        dev.nitrate.tv.ui.theme.Button(onClick = { asking = null; scope.launch { runCatching { chat.startThread(chatFor, g.groupId) }.onSuccess { reload() } } }, modifier = Modifier.focusRequester(yes)) { Text(stringResource(R.string.details_header_start)) }
                        dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { asking = null }) { Text(stringResource(R.string.details_header_cancel)) }
                    }
                    TakeFocus(yes)
                }
            }
            if (askingSolo) dev.nitrate.tv.ui.lists.TvDialog({ askingSolo = false }) {
                Text(stringResource(R.string.details_header_start_individual_thread), style = MaterialTheme.typography.headlineSmall)
                val yes = remember { FocusRequester() }
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    dev.nitrate.tv.ui.theme.Button(onClick = { askingSolo = false; scope.launch { runCatching { chat.startSolo(chatFor) }.onSuccess { reload() } } }, modifier = Modifier.focusRequester(yes)) { Text(stringResource(R.string.details_header_start)) }
                    dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { askingSolo = false }) { Text(stringResource(R.string.details_header_cancel)) }
                }
                TakeFocus(yes)
            }
            choicesFor?.let { t ->
                IndividualChatChoices(
                    t, chat, easy, offsetAt, page = threadPage, onPage = { threadPage = it },
                    onDone = { changed -> choicesFor = null; threadPage = null; if (changed) scope.launch { runCatching { reload() } } },
                )
            }
        }
        "version" -> {
            val first = remember { FocusRequester() }
            dev.nitrate.tv.ui.lists.ChoicesPanel(anchorFor("version"), { picking = null }) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.details_header_which_version), style = MaterialTheme.typography.headlineSmall)
                val choices = listOf<Pair<String?, String>>(null to stringResource(R.string.details_header_auto_best)) + item.versions.map { it.id to it.label.text() }
                choices.forEachIndexed { i, (id, name) ->
                    ListItem(
                        selected = id == version,
                        onClick = { version = id; dev.nitrate.android.playback.VersionChoices.set(item.id, id); picking = null },
                        headlineContent = { Text(name) },
                        modifier = if (id == version || (i == 0 && version == null)) Modifier.focusRequester(first) else Modifier,
                    )
                }
            } }
            TakeFocus(first)
        }
    }
}

/** A thread's heart: filled for a favourite; says "Favourite" or "Not a favourite". */
@Composable
private fun ThreadHeart(favourite: Boolean, onClick: () -> Unit) {
    androidx.tv.material3.IconButton(onClick = onClick) {
        androidx.tv.material3.Icon(
            if (favourite) androidx.compose.material.icons.Icons.Filled.Favorite else androidx.compose.material.icons.Icons.Filled.FavoriteBorder,
            contentDescription = (if (favourite) dev.nitrate.core.companion.Threads.FAVOURITE else dev.nitrate.core.companion.Threads.NOT_FAVOURITE).text(),
        )
    }
}

/** A list heading with its mark: the people mark for a group's threads, the check for Individual ones. */
@Composable
private fun ChatHeading(group: Boolean, text: String) {
    androidx.compose.foundation.layout.Row(
        Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        androidx.tv.material3.Icon(
            if (group) dev.nitrate.tv.ui.partners.GroupIcon else androidx.compose.material.icons.Icons.Filled.Check,
            contentDescription = if (group) stringResource(R.string.details_header_group) else stringResource(R.string.details_header_individual), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * The user's own Individual chat's choices: Share… (not in easy mode), Stop sharing (when shared),
 * Delete (asked first). Share… lists their groups on the title and the people they can see (never
 * private accounts) as switches, and a typed name; the answer always reads "Shared". A live link:
 * what they write in it later shows too. [page]: "share", "unshare", "delete" or null (the
 * choices). [onDone] says whether anything changed.
 */
@Composable
private fun IndividualChatChoices(
    t: dev.nitrate.core.companion.ChatThread,
    chat: dev.nitrate.android.playback.DetailsChat,
    easy: Boolean,
    offsetAt: (Long) -> Int,
    page: String?,
    onPage: (String?) -> Unit,
    onDone: (changed: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog({ if (page == null) onDone(false) else onPage(null) }) {
        when (page) {
            null -> {
                Text(dev.nitrate.core.companion.Threads.listed(t, offsetAt).text(), style = MaterialTheme.typography.headlineSmall)
                var firstUsed = false
                fun firstOne(): Modifier = if (firstUsed) Modifier else Modifier.focusRequester(first).also { firstUsed = true }
                if (!easy) ListItem(selected = false, onClick = { onPage("share") }, headlineContent = { Text(stringResource(R.string.details_header_share_more)) }, modifier = firstOne())
                if (t.sharedWith.isNotEmpty()) ListItem(selected = false, onClick = { onPage("unshare") }, headlineContent = { Text(stringResource(R.string.details_header_stop_sharing)) }, supportingContent = { Text(dev.nitrate.core.companion.Threads.sharing(t).text()) }, modifier = firstOne())
                ListItem(selected = false, onClick = { onPage("delete") }, headlineContent = { Text(stringResource(R.string.details_header_delete)) }, modifier = firstOne())
            }
            "share" -> {
                Text(stringResource(R.string.details_header_share), style = MaterialTheme.typography.headlineSmall)
                var choices by remember(t.id) { mutableStateOf<dev.nitrate.core.companion.ShareChoices?>(null) }
                LaunchedEffect(t.id) { choices = runCatching { chat.shareChoices(t.id) }.getOrNull() ?: dev.nitrate.core.companion.ShareChoices(emptyList(), emptyList()) }
                var groups by remember { mutableStateOf(emptySet<String>()) }
                var people by remember { mutableStateOf(emptySet<String>()) }
                var typed by remember { mutableStateOf("") }
                val already = t.sharedWith.mapNotNull { it.groupId ?: it.userId }.toSet()
                val c = choices
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (c == null) item { Text(stringResource(R.string.details_header_loading), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    val rows = c?.groups.orEmpty().map { Triple(it.id, it.title, true) } + c?.people.orEmpty().map { Triple(it.id, it.name, false) }
                    items(rows.size, key = { rows[it].first }) { i ->
                        val (id, name, group) = rows[i]
                        val on = id in already || id in groups || id in people
                        ListItem(
                            selected = false,
                            enabled = id !in already,
                            onClick = { if (group) groups = if (id in groups) groups - id else groups + id else people = if (id in people) people - id else people + id },
                            leadingContent = if (group) ({ androidx.tv.material3.Icon(dev.nitrate.tv.ui.partners.GroupIcon, contentDescription = stringResource(R.string.details_header_group)) }) else null,
                            headlineContent = { Text(name) },
                            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                    item {
                        dev.nitrate.tv.ui.components.TvTextField(typed, { typed = it }, stringResource(R.string.details_header_user_name), Modifier.padding(top = 8.dp).then(if (rows.isEmpty()) Modifier.focusRequester(first) else Modifier))
                    }
                }
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    dev.nitrate.tv.ui.theme.Button(
                        enabled = groups.isNotEmpty() || people.isNotEmpty() || typed.isNotBlank(),
                        onClick = {
                            scope.launch {
                                // Whatever the answer, it reads "Shared": nothing says whether a typed name is an account.
                                runCatching { chat.share(t.id, groups.toList(), people.toList(), listOfNotNull(typed.trim().ifEmpty { null })) }
                                onDone(true)
                            }
                        },
                    ) { Text(stringResource(R.string.details_header_share)) }
                    dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { onPage(null) }) { Text(stringResource(R.string.details_header_back)) }
                }
            }
            "unshare" -> {
                Text(stringResource(R.string.details_header_stop_sharing), style = MaterialTheme.typography.headlineSmall)
                t.sharedWith.forEachIndexed { i, share ->
                    ListItem(
                        selected = false,
                        onClick = { scope.launch { runCatching { chat.unshare(t.id, listOfNotNull(share.groupId), listOfNotNull(share.userId)) }; onDone(true) } },
                        headlineContent = { Text(share.name) },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    )
                }
                if (t.sharedWith.size > 1) ListItem(selected = false, onClick = { scope.launch { runCatching { chat.unshare(t.id, null, null) }; onDone(true) } }, headlineContent = { Text(stringResource(R.string.details_header_everyone)) })
            }
            "delete" -> {
                Text(stringResource(R.string.details_header_delete_thread), style = MaterialTheme.typography.headlineSmall)
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    // Cancel first: deleting is never one stray OK away.
                    dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { onPage(null) }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.details_header_cancel)) }
                    dev.nitrate.tv.ui.theme.Button(onClick = { scope.launch { runCatching { chat.delete(t.id) }; onDone(true) } }) { Text(stringResource(R.string.details_header_delete)) }
                }
            }
        }
    }
    TakeFocus(first, page)
}

/**
 * A description on a details page: two lines, so the page's rows stay in view. Cut short, it can be
 * focused, and OK opens the whole of it in a dialog.
 */
@Composable
internal fun Description(text: String, title: String) {
    var cut by remember(text) { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val body: @Composable () -> Unit = {
        Text(
            text, style = lookType.story, maxLines = lookType.storyLines, overflow = TextOverflow.Ellipsis,
            textAlign = if (dev.nitrate.tv.ui.components.LocalCentred.current) androidx.compose.ui.text.style.TextAlign.Center else null,
            onTextLayout = { if (it.hasVisualOverflow) cut = true },
            modifier = Modifier.padding(vertical = 2.dp),
        )
    }
    // All of it fits: plain words at full strength (a switched-off button drew them faded); only a
    // cut-off description is a button that opens the rest.
    if (!cut) body() else androidx.tv.material3.Surface(
        onClick = { open = true },
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f),
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
            disabledContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, androidx.compose.ui.graphics.Color.White)),
        ),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) { body() }
    if (open) {
        val close = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ open = false }, width = 640) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { open = false }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.details_header_close)) }
        }
        TakeFocus(close)
    }
}
