package dev.nitrate.tv.ui.details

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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.LaunchedEffect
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
import dev.nitrate.android.viewmodel.DetailsViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.themes.TitleThemes
import dev.nitrate.core.themes.themeOwnerId
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.Backdrop
import dev.nitrate.tv.ui.components.ItemMetaLine
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.components.TitleOrLogo
import dev.nitrate.tv.ui.components.onPlayKey
import dev.nitrate.tv.ui.partners.spoilerBlur
import dev.nitrate.tv.ui.rows.ignoreHeldSelect
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton


/**
 * A collection's page, shaped like a playlist's: its titles in release order, how many are watched,
 * Continue with what's next (marked NEXT), Play in order, Shuffle and More; the header and artwork
 * follow the title in focus. OK opens a title, Play plays it, holding OK offers both (and removing it,
 * for those who may change collections).
 */
@Composable
internal fun CollectionPage(
    collection: MediaItem,
    contents: List<MediaItem>,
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
    val ordered = remember(contents) { CollectionPages.inOrder(contents) }
    val status = CollectionPages.status(ordered)
    val next = status.next
    val canContinue = CollectionPages.canContinue(ordered, status)
    var focused by remember { mutableStateOf<MediaItem?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var entryMenu by remember { mutableStateOf<MediaItem?>(null) }
    var removing by remember { mutableStateOf<MediaItem?>(null) }
    val shown = dev.nitrate.tv.ui.partners.spoilerSafe(focused ?: collection)
    // A look other than Classic draws the page as a title's is drawn (core `LookPages`).
    val look = prefs.detailsStyle.takeIf { dev.nitrate.core.details.LookPages.draws(it, dev.nitrate.core.details.LookPage.COLLECTION) }

    if (look != null) CollectionLook(
        look, collection, ordered, status, canContinue, repository, vm, playFocus, onPlay, onOpen, onPlayQueue,
        onMore = { more = true }, onEntryMenu = { entryMenu = it },
    ) else Box(Modifier.fillMaxSize()) {
        Backdrop(repository.backdropUrl(shown) ?: repository.backdropUrl(collection) ?: ordered.firstNotNullOfOrNull(repository::backdropUrl), Modifier.fillMaxSize())
        // Title theme: the cutout of the title in focus, else of what's NEXT, standing beside the header.
        val themed = (focused ?: next ?: ordered.firstOrNull())?.takeIf { it.kind in TitleThemes.WITH_ART && TitleThemes.on(prefs, PageKeys.COLLECTIONS) }
        if (themed != null) key(themeOwnerId(themed)) {
            val owner = themeOwnerId(themed)
            val container = dev.nitrate.tv.ui.pages.LocalTvContainer.current
            repository.clearArtUrl(themed)?.let { cutout ->
                val treatment = dev.nitrate.showviews.look.rememberTitleTreatment(container?.titleThemes, owner, owner)
                dev.nitrate.showviews.look.TitleCutout(
                    cutout, dev.nitrate.tv.ui.effects.rememberArtColor(repository.backdropUrl(themed)),
                    Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = PagePadding).fillMaxWidth(0.38f).height(300.dp),
                    treatment = treatment, still = TitleThemes.still(prefs),
                )
            }
        }

        Column(Modifier.fillMaxSize()) {
            // Large header for whatever is focused: the collection itself until the list takes focus.
            Column(
                Modifier.padding(start = PagePadding, end = PagePadding, top = 40.dp).fillMaxWidth(0.55f).height(230.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                TitleOrLogo(shown, repository.logoUrl(shown))
                // Group or Individual: the collection's pill (in one of the user's groups), always there to switch.
                dev.nitrate.tv.ui.partners.ViewingPill(collection)
                if (shown.id == collection.id) {
                    val runtime = ordered.sumOf { it.runtimeMs ?: 0L }
                    Text(
                        listOfNotNull(pluralStringResource(R.plurals.collection_page_titles, ordered.size, ordered.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                if (canContinue && next != null) {
                    Button(onClick = { onPlay(next, false) }, modifier = Modifier.focusRequester(playFocus)) {
                        Text(stringResource(R.string.collection_page_continue, dev.nitrate.core.recap.CatchUps.label(next).text()))
                    }
                    OutlinedButton(onClick = { first?.let { onPlay(it, true) } }, enabled = first != null) { Text(stringResource(R.string.collection_page_play_in_order)) }
                } else {
                    Button(onClick = { first?.let { onPlay(it, true) } }, enabled = first != null, modifier = Modifier.focusRequester(playFocus)) { Text(stringResource(R.string.collection_page_play_in_order)) }
                }
                val shuffle = CollectionPages.shuffleable(ordered)
                if (shuffle.size > 1) dev.nitrate.tv.ui.components.RoundAction(dev.nitrate.tv.ui.components.ShuffleIcon, stringResource(R.string.collection_page_shuffle), onHint = { hint = it }) { onPlayQueue(shuffle.shuffled()) }
                dev.nitrate.tv.ui.components.RoundAction(Icons.Filled.MoreVert, stringResource(R.string.collection_page_more), onHint = { hint = it }) { more = true }
            }
            Box(Modifier.padding(start = PagePadding)) { dev.nitrate.tv.ui.components.ActionHint(hint) }

            val shownList = dev.nitrate.tv.ui.partners.spoilerSafe(ordered)
            LazyColumn(
                contentPadding = PaddingValues(start = PagePadding, end = PagePadding, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(shownList, key = { _, it -> it.id }) { index, item ->
                    CollectionEntry(
                        index = index,
                        item = item,
                        isNext = canContinue && item.id == next?.id,
                        repository = repository,
                        onClick = { onOpen(item) },
                        onPlay = { onPlay(item, false) },
                        onLongClick = { entryMenu = item },
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) focused = item },
                    )
                }
            }
        }
    }

    if (more) {
        val firstItem = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ more = false }) {
            Text(collection.name, style = MaterialTheme.typography.headlineSmall)
            ListItem(
                selected = false, onClick = { more = false; vm.toggleFavorite() },
                headlineContent = { Text(if (collection.user.isFavorite) stringResource(R.string.collection_page_unfavorite) else stringResource(R.string.collection_page_favorite)) },
                modifier = Modifier.focusRequester(firstItem),
            )
            if (onManage != null) ListItem(selected = false, onClick = { more = false; onManage(collection.id) }, headlineContent = { Text(stringResource(R.string.collection_page_manage)) })
            LaunchedEffect(Unit) { runCatching { firstItem.requestFocus() } }
        }
    }
    entryMenu?.let { item ->
        val firstItem = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ entryMenu = null }, width = 520) {
            Text(item.displayTitle, style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = false, onClick = { entryMenu = null; onPlay(item, false) }, headlineContent = { Text(stringResource(R.string.collection_page_play)) },
                modifier = Modifier.focusRequester(firstItem).ignoreHeldSelect())
            ListItem(selected = false, onClick = { entryMenu = null; onOpen(item) }, headlineContent = { Text(stringResource(R.string.collection_page_open)) })
            if (canCollect) ListItem(selected = false, onClick = { entryMenu = null; removing = item }, headlineContent = { Text(stringResource(R.string.collection_page_remove)) })
            LaunchedEffect(Unit) { runCatching { firstItem.requestFocus() } }
        }
    }
    removing?.let { member ->
        val keep = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ removing = null }, width = 520) {
            Text(stringResource(R.string.details_screen_remove_member, member.name), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { removing = null }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.details_screen_keep_it)) }
                Button(onClick = { vm.removeFromCollection(member); removing = null }) { Text(stringResource(R.string.details_screen_remove)) }
            }
            LaunchedEffect(Unit) { runCatching { keep.requestFocus() } }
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

@Composable
internal fun CollectionEntry(
    index: Int,
    item: MediaItem,
    isNext: Boolean,
    repository: MediaServer,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier,
) {
    val thumb = repository.imageUrl(item, ImageKind.THUMB, 160) ?: repository.backdropUrl(item) ?: repository.imageUrl(item, ImageKind.PRIMARY, 160)
    val prefs = LocalDisplayPrefs.current
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onPlayKey(onPlay),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 14.dp))
                Box(Modifier.height(48.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                }
            }
        },
        headlineContent = { Text(item.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(item.productionYear?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isNext) {
                    Text(
                        stringResource(R.string.collection_page_next_badge), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Color.Black,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (item.user.played && prefs.watchedMarks) Icon(Icons.Filled.Check, stringResource(R.string.collection_page_watched), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                item.runtimeMs?.takeIf { prefs.runtime }?.let { Text(formatRuntime(it).text(), style = MaterialTheme.typography.labelMedium) }
            }
        },
    )
}

/**
 * A collection's page in a look (core `DetailsStyle`): its artwork (else what's next's) behind, the header in
 * the look's arrangement, type and touches (how many titles, how long, how many watched, its description),
 * everything to do in the bar under the words (Continue or Play in order bright, then Play in order, Shuffle,
 * Favourite and More), then its titles in release order.
 */
@Composable
private fun CollectionLook(
    look: dev.nitrate.core.details.DetailsStyle,
    collection: MediaItem,
    ordered: List<MediaItem>,
    status: dev.nitrate.core.playlists.PlaylistStatus,
    canContinue: Boolean,
    repository: MediaServer,
    vm: DetailsViewModel,
    playFocus: FocusRequester,
    onPlay: (item: MediaItem, fromStart: Boolean) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onPlayQueue: (List<MediaItem>) -> Unit,
    onMore: () -> Unit,
    onEntryMenu: (MediaItem) -> Unit,
) {
    val next = status.next
    val steady = look.top == dev.nitrate.core.details.DetailsTop.STEADY
    val first = ordered.firstOrNull { !it.isMissing }
    val art = dev.nitrate.core.details.LookPages.listArt(collection, ordered.filter { !it.isMissing }, next) { repository.backdropUrl(it) != null }
    val tint = dev.nitrate.tv.ui.effects.rememberArtColor(repository.backdropUrl(art))
    androidx.compose.runtime.CompositionLocalProvider(LocalTint provides tint, dev.nitrate.tv.ui.lists.LocalDialogTint provides tint) {
        Box(Modifier.fillMaxSize()) {
            LookBackdrop(look, art, repository, tint)
            val shownList = dev.nitrate.tv.ui.partners.spoilerSafe(ordered)
            LazyColumn(contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "header") {
                    LookFrame(
                        look, poster = dev.nitrate.core.details.LookPages.listPoster(collection, ordered.filter { !it.isMissing }, next), letterbox = art, repository = repository,
                        title = { LookTitle(collection, collection.name, look.title, repository.logoUrl(collection), null, null) },
                        words = { inBand ->
                            if (steady) dev.nitrate.tv.ui.components.SteadyKicker(stringResource(R.string.collection_page_kind))
                            if (!inBand) LookTitle(collection, collection.name, look.title, repository.logoUrl(collection), null, null)
                            val runtime = ordered.sumOf { it.runtimeMs ?: 0L }
                            Text(
                                listOfNotNull(pluralStringResource(R.plurals.collection_page_titles, ordered.size, ordered.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString("  ·  "),
                                style = if (steady) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                                color = if (steady) dev.nitrate.tv.ui.components.steadyQuiet else Color.White.copy(alpha = 0.78f),
                            )
                            if (status.total > 0) WatchedBar(status.share, status.line.text(), short = steady)
                            collection.overview?.takeIf { it.isNotBlank() && LocalDisplayPrefs.current.overview }?.let { Box(Modifier.widthIn(max = 640.dp)) { Description(it, collection.name) } }
                        },
                        actions = {
                            // Group or Individual: the collection's pill (in one of the user's groups).
                            dev.nitrate.tv.ui.partners.ViewingPill(collection)
                            dev.nitrate.showviews.look.LookButtonBar(dev.nitrate.tv.ui.components.LocalCentred.current, choices = {}) {
                                dev.nitrate.showviews.look.LookWrapping(gap = 6.dp) {
                                    if (canContinue && next != null) BrightButton(
                                        stringResource(R.string.collection_page_continue, dev.nitrate.core.recap.CatchUps.label(next).text()),
                                        dev.nitrate.core.details.LookPages.left(next, next.user.positionMs)?.text(), focus = playFocus,
                                    ) { onPlay(next, false) }
                                    else BrightButton(stringResource(R.string.collection_page_play_in_order), null, enabled = first != null, focus = playFocus) { first?.let { onPlay(it, true) } }
                                    if (canContinue && first != null) RoundAction(Icons.Filled.Refresh, stringResource(R.string.collection_page_play_in_order)) { onPlay(first, true) }
                                    val shuffle = CollectionPages.shuffleable(ordered)
                                    if (shuffle.size > 1) RoundAction(dev.nitrate.tv.ui.components.ShuffleIcon, stringResource(R.string.collection_page_shuffle)) { onPlayQueue(shuffle.shuffled()) }
                                    RoundAction(
                                        if (collection.user.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        stringResource(R.string.details_header_favourite), active = collection.user.isFavorite, onClick = vm::toggleFavorite,
                                    )
                                    RoundAction(Icons.Filled.MoreVert, stringResource(R.string.collection_page_more), onClick = onMore)
                                }
                            }
                        },
                        below = {},
                    )
                }
                itemsIndexed(shownList, key = { _, it -> it.id }) { index, item ->
                    CollectionEntry(
                        index = index, item = item, isNext = canContinue && item.id == next?.id, repository = repository,
                        onClick = { onOpen(item) }, onPlay = { onPlay(item, false) }, onLongClick = { onEntryMenu(item) },
                        modifier = Modifier.padding(horizontal = PagePadding),
                    )
                }
            }
        }
    }
}
