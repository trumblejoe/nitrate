package dev.raven.tv.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.raven.android.viewmodel.DetailsViewModel
import dev.raven.android.words.text
import dev.raven.core.MediaServer
import dev.raven.core.details.CollectionPages
import dev.raven.core.model.ImageKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.formatRuntime
import dev.raven.core.pages.PageKeys
import dev.raven.core.themes.TitleThemes
import dev.raven.core.themes.themeOwnerId
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.R
import dev.raven.tv.ui.components.Backdrop
import dev.raven.tv.ui.components.ItemMetaLine
import dev.raven.tv.ui.components.LocalDisplayPrefs
import dev.raven.tv.ui.components.TitleOrLogo
import dev.raven.tv.ui.components.onPlayKey
import dev.raven.tv.ui.partners.spoilerBlur
import dev.raven.tv.ui.rows.ignoreHeldSelect
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton


/**
 * A collection's page: how many films and shows and how many are watched, Continue with what's next (a
 * show's next episode), Play in order, Shuffle and More, what there is to choose (order, films or shows,
 * a franchise's missing titles, one of its film series: core `CollectionChoices`), then its titles as one
 * row of posters ([CollectionRow]). OK opens a title, Play plays it, holding OK offers both (and removing
 * it, for those who may change collections).
 */
@Composable
internal fun CollectionPage(
    collection: MediaItem,
    contents: List<MediaItem>,
    detail: dev.raven.core.collections.CollectionDetail?,
    repository: MediaServer,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (item: MediaItem, fromStart: Boolean) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlayQueue: (List<MediaItem>) -> Unit,
    onManage: ((String) -> Unit)?,
    canCollect: Boolean,
) {
    // Opened and played from this collection: what's ahead of the user in it is asked about first.
    fun here(item: MediaItem) = item.copy(collectionId = collection.id)
    val playHere: (MediaItem, Boolean) -> Unit = { item, fromStart -> onPlay(here(item), fromStart) }
    val openHere: (MediaItem) -> Unit = { onOpen(here(it)) }
    val queueHere: (List<MediaItem>) -> Unit = { onPlayQueue(it.map(::here)) }
    CollectionPageHere(collection, contents, detail, repository, vm, playFocus, playHere, openHere, queueHere, onManage, canCollect)
}

@Composable
private fun CollectionPageHere(
    collection: MediaItem,
    contents: List<MediaItem>,
    detail: dev.raven.core.collections.CollectionDetail?,
    repository: MediaServer,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (item: MediaItem, fromStart: Boolean) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlayQueue: (List<MediaItem>) -> Unit,
    onManage: ((String) -> Unit)?,
    canCollect: Boolean,
) {
    val prefs = LocalDisplayPrefs.current
    val page = dev.raven.android.viewmodel.rememberCollectionPage(repository, dev.raven.tv.ui.pages.LocalTvContainer.current?.displaySettings, collection.id, contents, detail,
        onList = dev.raven.tv.ui.partners.LocalViewing.current?.rewatch, playlists = dev.raven.tv.ui.pages.LocalTvContainer.current?.playlists)
    val ordered = page.view.titles
    val status = page.view.status
    val next = page.continues
    val canContinue = page.view.canContinue
    // Easy mode has fewer choices: the page as it is.
    val choices = if (prefs.easyMode) emptyList() else page.choices
    val choosing = remember { FocusRequester() }
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var entryMenu by remember { mutableStateOf<MediaItem?>(null) }
    var removing by remember { mutableStateOf<MediaItem?>(null) }
    var listing by remember { mutableStateOf<dev.raven.core.playlists.WatchlistAction?>(null) }
    val viewed = dev.raven.tv.ui.partners.LocalViewing.current
    val listShown = remember(collection.id) { dev.raven.core.playlists.Watchlists.shownOn(collection, viewed?.rewatch?.playlistId, viewed?.groupId != null) }
    listing?.let { a -> listShown?.let { dev.raven.tv.ui.watchlists.WatchlistActionDialog(it, a) { listing = null } } }
    val shown = dev.raven.tv.ui.partners.spoilerSafe(focused ?: collection)
    // A look other than Classic draws the page as a title's is drawn (core `LookPages`).
    val look = prefs.detailsStyle.takeIf { dev.raven.core.details.LookPages.draws(it, dev.raven.core.details.LookPage.COLLECTION) }?.let(dev.raven.core.details.LookPages::forList)

    if (look != null) CollectionLook(
        look, collection, page, choices, detail?.section, repository, vm, playFocus, onPlay, onOpen, onPlayQueue,
        onMore = { more = true }, onEntryMenu = { entryMenu = it },
    ) else Box(Modifier.fillMaxSize()) {
        Backdrop(repository.backdropUrl(shown) ?: repository.backdropUrl(collection) ?: ordered.firstNotNullOfOrNull(repository::backdropUrl), Modifier.fillMaxSize())
        // Title theme: the cutout of the title in focus, else of what's NEXT, standing beside the header.
        val themed = (focused ?: next ?: ordered.firstOrNull())?.takeIf { it.kind in TitleThemes.WITH_ART && TitleThemes.on(prefs, PageKeys.COLLECTIONS) }
        if (themed != null) key(themeOwnerId(themed)) {
            val owner = themeOwnerId(themed)
            val container = dev.raven.tv.ui.pages.LocalTvContainer.current
            repository.clearArtUrl(themed)?.let { cutout ->
                val treatment = dev.raven.showviews.look.rememberTitleTreatment(container?.titleThemes, owner, owner)
                dev.raven.showviews.look.TitleCutout(
                    cutout, dev.raven.tv.ui.effects.rememberArtColor(repository.backdropUrl(themed)),
                    Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = PagePadding).fillMaxWidth(0.38f).height(300.dp),
                    treatment = treatment, still = TitleThemes.still(prefs),
                )
            }
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Large header for whatever is focused: the collection itself until the list takes focus.
            Column(
                Modifier.padding(start = PagePadding, end = PagePadding, top = 40.dp).fillMaxWidth(0.55f).height(150.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                TitleOrLogo(shown, repository.logoUrl(shown))
                // Group or Individual: the collection's pill (in one of the user's groups), always there to switch.
                dev.raven.tv.ui.partners.ViewingPill(collection)
                if (shown.id == collection.id) {
                    page.view.facts?.let { facts -> Text(
                        facts.text(),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) }
                    if (status.total > 0) WatchedBar(status.share, status.line.text())
                    collection.overview?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    ItemMetaLine(shown)
                    shown.overview?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(
                Modifier.padding(start = PagePadding, end = PagePadding, top = 20.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // As on a playlist's page: one primary button, a second way to play, then round Shuffle and More.
                val first = ordered.firstOrNull { !it.isMissing }
                val going = next?.takeIf { canContinue }
                Button(
                    onClick = { if (going != null) onPlay(going, false) else first?.let { onPlay(it, true) } }, enabled = going != null || first != null, modifier = Modifier.focusRequester(playFocus),
                ) { Text(going?.let { stringResource(R.string.collection_page_continue, dev.raven.core.collections.CollectionFacts.next(it).text()) } ?: stringResource(R.string.collection_page_play_in_order)) }
                if (going != null) OutlinedButton(onClick = { first?.let { onPlay(it, true) } }, enabled = first != null) { Text(stringResource(R.string.collection_page_play_in_order)) }
                val shuffle = CollectionPages.shuffleable(ordered)
                if (shuffle.size > 1) dev.raven.tv.ui.components.RoundAction(dev.raven.tv.ui.components.ShuffleIcon, stringResource(R.string.collection_page_shuffle), onHint = { hint = it }) { onPlayQueue(shuffle.shuffled()) }
                dev.raven.tv.ui.playlist.WatchOrdersButton(collection.id, glass = false, onOpen)
                dev.raven.tv.ui.components.RoundAction(Icons.Filled.MoreVert, stringResource(R.string.collection_page_more), onHint = { hint = it }) { more = true }
            }
            Box(Modifier.padding(start = PagePadding)) { dev.raven.tv.ui.components.ActionHint(hint) }

            CollectionChoiceLine(choices, Modifier.focusRequester(choosing).padding(start = PagePadding - 12.dp, end = PagePadding), page.pick)
            CollectionRow(page.view, repository, PagePadding, onOpen, above = choosing.takeIf { choices.isNotEmpty() }, onPlay = { onPlay(it, false) }, onMenu = { entryMenu = it }, modifier = Modifier.padding(bottom = 24.dp), onFocused = { focused = it.takeIf { t -> !t.isMissing } })
        }
    }

    if (more) {
        val firstItem = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ more = false }) {
            Text(collection.name, style = MaterialTheme.typography.headlineSmall)
            // What it's about, for the looks whose first screen has no room for it.
            if (look != null && look.top.keepsTheScreen && choices.isNotEmpty()) collection.overview?.takeIf { it.isNotBlank() && prefs.overview }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis) }
            ListItem(
                selected = false, onClick = { more = false; vm.toggleFavorite() },
                headlineContent = { Text(if (collection.user.isFavorite) stringResource(R.string.collection_page_unfavorite) else stringResource(R.string.collection_page_favorite)) },
                modifier = Modifier.focusRequester(firstItem),
            )
            listShown?.let { s -> s.actions.forEach { a -> ListItem(selected = false, onClick = { more = false; listing = a }, headlineContent = { Text(s.label(a).text()) }) } }
            if (onManage != null) ListItem(selected = false, onClick = { more = false; onManage(collection.id) }, headlineContent = { Text(stringResource(R.string.collection_page_manage)) })
            TakeFocus(firstItem)
        }
    }
    entryMenu?.let { item ->
        val firstItem = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ entryMenu = null }, width = 520) {
            Text(item.displayTitle, style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = false, onClick = { entryMenu = null; onPlay(item, false) }, headlineContent = { Text(stringResource(R.string.collection_page_play)) },
                modifier = Modifier.focusRequester(firstItem).ignoreHeldSelect())
            ListItem(selected = false, onClick = { entryMenu = null; onOpen(item) }, headlineContent = { Text(stringResource(R.string.collection_page_open)) })
            if (canCollect) ListItem(selected = false, onClick = { entryMenu = null; removing = item }, headlineContent = { Text(stringResource(R.string.collection_page_remove)) })
            TakeFocus(firstItem)
        }
    }
    removing?.let { member ->
        val keep = remember { FocusRequester() }
        dev.raven.tv.ui.lists.TvDialog({ removing = null }, width = 520) {
            Text(stringResource(R.string.details_screen_remove_member, member.name), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { removing = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.details_screen_keep_it)) }
                Button(onClick = { vm.removeFromCollection(member); removing = null }) { Text(stringResource(R.string.details_screen_remove)) }
            }
            TakeFocus(keep)
        }
    }
}

/** How much of the collection is watched: a slim bar and "3 of 8 watched". */
@Composable
internal fun WatchedBar(share: Float, line: String, short: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(if (short) 200.dp else 320.dp).height(if (short) 4.dp else 6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(MaterialTheme.colorScheme.primary))
        }
        Text(line, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/**
 * A collection's page in a look (core `DetailsStyle`): its artwork (else what's next's) behind, the header in
 * the look's arrangement, type and touches (how many titles, how long, how many watched, its description),
 * everything to do in the bar under the words (Continue or Play in order bright, then Play in order, Shuffle,
 * Favourite and More), then what there is to choose and its titles in a row. The looks that give the first screen to
 * the artwork or a large poster ([DetailsTop.STEADY], [DetailsTop.FULL_FRAME], [DetailsTop.POSTER]) keep their picture, with the words higher so the row is in sight.
 */
@Composable
private fun CollectionLook(
    look: dev.raven.core.details.DetailsStyle,
    collection: MediaItem,
    page: dev.raven.android.viewmodel.CollectionPageState,
    choices: List<dev.raven.core.collections.CollectionChoice>,
    section: dev.raven.core.collections.CollectionSection?,
    repository: MediaServer,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (item: MediaItem, fromStart: Boolean) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlayQueue: (List<MediaItem>) -> Unit,
    onMore: () -> Unit,
    onEntryMenu: (MediaItem) -> Unit,
) {
    val choosing = remember { FocusRequester() }
    val ordered = page.view.titles
    val status = page.view.status
    val canContinue = page.view.canContinue
    val next = page.continues
    val steady = look.top == dev.raven.core.details.DetailsTop.STEADY
    val first = ordered.firstOrNull { !it.isMissing }
    val art = dev.raven.core.details.LookPages.listArt(collection, ordered.filter { !it.isMissing }, status.next) { repository.backdropUrl(it) != null }
    val tint = dev.raven.tv.ui.effects.rememberArtColor(repository.backdropUrl(art))
    androidx.compose.runtime.CompositionLocalProvider(LocalTint provides tint, dev.raven.tv.ui.lists.LocalDialogTint provides tint) {
        Box(Modifier.fillMaxSize()) {
            LookBackdrop(look, art, repository, tint)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    ListFrame(
                        look, poster = dev.raven.core.details.LookPages.listPoster(collection, ordered.filter { !it.isMissing }, status.next), letterbox = art, repository = repository,
                        title = { LookTitle(collection, collection.name, look.title, repository.logoUrl(collection), null, null) },
                        words = { inBand ->
                            if (steady) dev.raven.tv.ui.components.SteadyKicker(section?.one?.text() ?: stringResource(R.string.collection_page_kind))
                            if (!inBand) LookTitle(collection, collection.name, look.title, repository.logoUrl(collection), null, null)
                            page.view.facts?.let { Text(
                                it.text(), style = if (steady) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                                color = if (steady) dev.raven.tv.ui.components.steadyQuiet else Color.White.copy(alpha = 0.78f),
                            ) }
                            if (status.total > 0) WatchedBar(status.share, status.line.text(), short = steady)
                            collection.overview?.takeIf { it.isNotBlank() && LocalDisplayPrefs.current.overview && (!look.top.keepsTheScreen || choices.isEmpty()) }?.let { Box(Modifier.widthIn(max = 640.dp)) { Description(it, collection.name) } }
                        },
                        actions = {
                            // Group or Individual: the collection's pill (in one of the user's groups).
                            dev.raven.tv.ui.partners.ViewingPill(collection)
                            dev.raven.showviews.look.LookButtonBar(dev.raven.tv.ui.components.LocalCentred.current, choices = {}) {
                                dev.raven.showviews.look.LookWrapping(gap = ButtonGap) {
                                    // One button whichever it says, so it keeps focus as the titles arrive.
                                    val going = next?.takeIf { canContinue }
                                    BrightButton(
                                        going?.let { stringResource(R.string.collection_page_continue, dev.raven.core.collections.CollectionFacts.next(it).text()) } ?: stringResource(R.string.collection_page_play_in_order),
                                        going?.let { dev.raven.core.details.LookPages.left(it, it.user.positionMs)?.text() }, enabled = going != null || first != null, focus = playFocus,
                                    ) { if (going != null) onPlay(going, false) else first?.let { onPlay(it, true) } }
                                    if (canContinue && first != null) RoundAction(Icons.Filled.Refresh, stringResource(R.string.collection_page_play_in_order)) { onPlay(first, true) }
                                    val shuffle = CollectionPages.shuffleable(ordered)
                                    if (shuffle.size > 1) RoundAction(dev.raven.tv.ui.components.ShuffleIcon, stringResource(R.string.collection_page_shuffle)) { onPlayQueue(shuffle.shuffled()) }
                                    RoundAction(
                                        if (collection.user.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        stringResource(R.string.details_header_favourite), active = collection.user.isFavorite, onClick = vm::toggleFavorite,
                                    )
                                    dev.raven.tv.ui.playlist.WatchOrdersButton(collection.id, glass = true, onOpen)
                                    RoundAction(Icons.Filled.MoreVert, stringResource(R.string.collection_page_more), onClick = onMore)
                                }
                            }
                        },
                        below = {},
                    )
                    CollectionChoiceLine(choices, Modifier.focusRequester(choosing).padding(start = PagePadding - 12.dp, end = PagePadding, top = 18.dp), page.pick)
                    CollectionRow(page.view, repository, PagePadding, onOpen, above = choosing.takeIf { choices.isNotEmpty() }, onPlay = { onPlay(it, false) }, onMenu = onEntryMenu, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Whether the look's own frame leaves no room on the first screen for the row of titles whole. */
private val dev.raven.core.details.DetailsTop.keepsTheScreen: Boolean get() =
    this == dev.raven.core.details.DetailsTop.STEADY || this == dev.raven.core.details.DetailsTop.FULL_FRAME || this == dev.raven.core.details.DetailsTop.POSTER

/** A collection's or playlist's page in a look: the look's frame ([LookFrame]), or for a look that would fill the first screen, its words at the top. */
@Composable
internal fun ListFrame(
    look: dev.raven.core.details.DetailsStyle, poster: MediaItem, letterbox: MediaItem, repository: MediaServer,
    title: @Composable () -> Unit, words: @Composable (inBand: Boolean) -> Unit, actions: @Composable () -> Unit, below: @Composable () -> Unit,
) {
    if (!look.top.keepsTheScreen) LookFrame(look, poster, letterbox, repository, title, words, actions, below)
    else Column(Modifier.fillMaxWidth().padding(start = PagePadding, end = PagePadding, top = 40.dp)) {
        Column(Modifier.fillMaxWidth(0.6f), verticalArrangement = Arrangement.spacedBy(6.dp)) { words(false) }
        Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
    }
}
