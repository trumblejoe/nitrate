package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.nitrate.android.viewmodel.DetailsViewModel
import dev.nitrate.android.words.text
import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatRuntime
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.themes.TitleThemes
import dev.nitrate.core.themes.themeOwnerId
import dev.nitrate.mobile.platform.rememberArtworkColor
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.collection_page_continue
import dev.nitrate.mobile.ui.res.collection_page_done
import dev.nitrate.mobile.ui.res.collection_page_edit
import dev.nitrate.mobile.ui.res.collection_page_favourite
import dev.nitrate.mobile.ui.res.collection_page_from_start
import dev.nitrate.mobile.ui.res.collection_page_more
import dev.nitrate.mobile.ui.res.collection_page_next_badge
import dev.nitrate.mobile.ui.res.collection_page_play_in_order
import dev.nitrate.mobile.ui.res.collection_page_play_title
import dev.nitrate.mobile.ui.res.collection_page_remove_title
import dev.nitrate.mobile.ui.res.collection_page_shuffle
import dev.nitrate.mobile.ui.res.collection_page_titles
import dev.nitrate.mobile.ui.res.collection_page_watched
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A collection's page, shaped like a playlist's: the artwork with the cutout of what's NEXT (title
 * themes), how many are watched, Continue, Play in order, Shuffle and More, then its titles in release
 * order (a tap opens one, its play button plays it; Edit removes, for those who may change collections).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionPage(actions: AppActions, collection: MediaItem, contents: List<MediaItem>, vm: DetailsViewModel) {
    val server = actions.server
    val prefs = LocalDisplayPrefs.current
    val account by actions.container.account.collectAsState()
    val ordered = remember(contents) { CollectionPages.inOrder(contents) }
    val status = CollectionPages.status(ordered)
    val next = status.next
    val canContinue = CollectionPages.canContinue(ordered, status)
    val first = ordered.firstOrNull { !it.isMissing }
    var editing by remember { mutableStateOf(false) }
    // Display → Details pages → Look: the collection drawn as its titles are (core `LookPages`), Classic as before.
    prefs.detailsStyle.takeIf { dev.nitrate.core.details.LookPages.draws(it, dev.nitrate.core.details.LookPage.COLLECTION) }?.let { look ->
        CollectionLook(actions, look, collection, ordered, status, canContinue, editing, { editing = it }, vm)
        return
    }
    BackScaffold(
        collection.name,
        onBack = { actions.nav.popBackStack() },
        topActions = {
            if (account?.canManageCollections == true) TextButton(onClick = { editing = !editing }) {
                Text(if (editing) stringResource(Res.string.collection_page_done) else stringResource(Res.string.collection_page_edit))
            }
        },
    ) { padding ->
        val safeList = spoilerSafe(ordered)
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "hero") {
                val themed = (next ?: first)?.takeIf { it.kind in TitleThemes.WITH_ART && TitleThemes.on(prefs, PageKeys.COLLECTIONS) }
                val backdrop = server.backdropUrl(collection) ?: (next ?: first)?.let(server::backdropUrl)
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    if (backdrop != null) AsyncImage(backdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to MaterialTheme.colorScheme.background)))
                    // Title theme: the cutout of what's NEXT standing in the collection's artwork.
                    if (themed != null) key(themeOwnerId(themed)) {
                        val owner = themeOwnerId(themed)
                        server.clearArtUrl(themed)?.let { cutout ->
                            val tint by rememberArtworkColor(server.backdropUrl(themed, 320))
                            val treatment = dev.nitrate.showviews.look.rememberTitleTreatment(actions.container.titleThemes, owner, owner)
                            dev.nitrate.showviews.look.TitleCutout(cutout, tint, Modifier.align(Alignment.BottomEnd).fillMaxHeight(0.95f).fillMaxWidth(0.55f).padding(end = 8.dp),
                                treatment = treatment, alignment = Alignment.BottomEnd, rim = 4.dp, still = TitleThemes.still(prefs))
                        }
                    }
                }
            }
            item(key = "header") {
                Column(Modifier.padding(ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(collection.name, style = MaterialTheme.typography.headlineSmall)
                    val runtime = ordered.sumOf { it.runtimeMs ?: 0L }
                    Text(
                        listOfNotNull(pluralStringResource(Res.plurals.collection_page_titles, ordered.size, ordered.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Group or Individual: the collection's pill (in one of the user's groups).
                    ViewingPill(actions, collection)
                    if (status.total > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { status.share }, modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)),
                            drawStopIndicator = {},
                        )
                        Text(status.line.text(), style = MaterialTheme.typography.labelLarge)
                    }
                    if (canContinue && next != null) {
                        PillButton(stringResource(Res.string.collection_page_continue, dev.nitrate.core.recap.CatchUps.label(next).text()), Icons.Default.PlayArrow, primary = true,
                            onClick = { actions.play(next, false) }, modifier = Modifier.fillMaxWidth())
                    } else if (first != null) {
                        PillButton(stringResource(Res.string.collection_page_play_in_order), Icons.Default.PlayArrow, primary = true, onClick = { actions.play(first, true) }, modifier = Modifier.fillMaxWidth())
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canContinue && first != null) RoundAction(Icons.Default.Refresh, stringResource(Res.string.collection_page_from_start), iconOnly = true, onClick = { actions.play(first, true) })
                        val shuffle = CollectionPages.shuffleable(ordered)
                        if (shuffle.size > 1) RoundAction(NitrateIcons.Shuffle, stringResource(Res.string.collection_page_shuffle), iconOnly = true, onClick = { actions.playItems(shuffle, shuffle = true) })
                        RoundAction(if (collection.user.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, stringResource(Res.string.collection_page_favourite), iconOnly = true, onClick = vm::toggleFavorite, active = collection.user.isFavorite)
                        var more by remember { mutableStateOf(false) }
                        RoundAction(Icons.Default.MoreVert, stringResource(Res.string.collection_page_more), iconOnly = true, onClick = { more = true })
                        val canManage by produceState(account?.isAdmin == true, collection.id, account) { value = actions.container.canManageMetadata(collection.id) }
                        if (more) DetailsMoreSheet(actions, collection, canManage = canManage, music = false) { more = false }
                    }
                    collection.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            itemsIndexed(safeList, key = { _, it -> it.id }) { _, item -> CollectionEntry(actions, collection, item, editing, canContinue && item.id == next?.id, vm) }
        }
    }
}

/** One of a collection's titles: its picture, name and year, NEXT, Watched, its length and Play (Edit: remove it). */
@Composable
private fun CollectionEntry(actions: AppActions, collection: MediaItem, item: MediaItem, editing: Boolean, isNext: Boolean, vm: DetailsViewModel) {
    val server = actions.server
    val prefs = LocalDisplayPrefs.current
        val thumb = server.cardImage(item, CardShape.WIDE, 160)
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(enabled = !editing) { actions.open(item, "collection-${collection.id}-${item.id}") },
            leadingContent = {
                Box(Modifier.height(48.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small)) {
                    if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().spoilerBlur(item))
                }
            },
            headlineContent = { Text(item.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(item.productionYear?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (editing) {
                        IconButton(onClick = { vm.removeFromCollection(item) }) { Icon(Icons.Default.Close, stringResource(Res.string.collection_page_remove_title, item.spokenTitle)) }
                    } else {
                        if (isNext) Text(
                            stringResource(Res.string.collection_page_next_badge), style = MaterialTheme.typography.labelSmall, color = Color.Black,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        if (item.user.played && prefs.watchedMarks) Icon(Icons.Default.Check, stringResource(Res.string.collection_page_watched), tint = MaterialTheme.colorScheme.primary)
                        item.runtimeMs?.takeIf { prefs.runtime }?.let { Text(formatRuntime(it).text(), style = MaterialTheme.typography.labelMedium) }
                        if (item.isPlayable || item.kind == dev.nitrate.core.model.ItemKind.SERIES) IconButton(onClick = { actions.play(item, false) }) {
                            Icon(Icons.Default.PlayArrow, stringResource(Res.string.collection_page_play_title, item.spokenTitle))
                        }
                    }
                }
            },
        )
}

/**
 * A collection's page in a look: its poster or artwork as the top of the page has it, its name in the look's
 * type, how many and how long, how far through, its description, then Continue (or Play in order) as the one
 * bright button with Play from the start, Shuffle, Favourite, Edit and More beside it, then its titles.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollectionLook(
    actions: AppActions,
    look: dev.nitrate.core.details.DetailsStyle,
    collection: MediaItem,
    ordered: List<MediaItem>,
    status: dev.nitrate.core.playlists.PlaylistStatus,
    canContinue: Boolean,
    editing: Boolean,
    onEditing: (Boolean) -> Unit,
    vm: DetailsViewModel,
) {
    val server = actions.server
    val account by actions.container.account.collectAsState()
    val next = status.next
    val present = ordered.filter { !it.isMissing }
    val first = present.firstOrNull()
    val art = dev.nitrate.core.details.LookPages.listArt(collection, present, next) { server.backdropUrl(it) != null }
    val poster = dev.nitrate.core.details.LookPages.listPoster(collection, present, next)
    val tint by rememberArtworkColor(server.backdropUrl(art))
    dev.nitrate.showviews.look.DrenchFrom(tint)
    val letterbox = look.top == dev.nitrate.core.details.DetailsTop.LETTERBOX
    AlwaysDark {
        LookTint(tint) {
            LookBackdrop(look, art, server, tint) {
                val safeList = spoilerSafe(ordered)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomInset(24.dp))) {
                    item(key = "header") {
                        val title: @Composable () -> Unit = { LookTitle(collection, collection.name, look.title, server.logoUrl(collection).takeIf { LocalDisplayPrefs.current.logos }, null, null, centred = letterbox) }
                        LookFrame(
                            look, poster = poster, art = art, server = server, wide = wideDetails(), title = title,
                            words = { inBand ->
                                if (!inBand) title()
                                val runtime = ordered.sumOf { it.runtimeMs ?: 0L }
                                Text(
                                    listOfNotNull(pluralStringResource(Res.plurals.collection_page_titles, ordered.size, ordered.size), runtime.takeIf { it > 0 }?.let { formatRuntime(it).text() }).joinToString("  ·  "),
                                    style = LocalLookType.current?.fact ?: MaterialTheme.typography.titleSmall, color = LocalLookType.current?.quiet ?: Color.White.copy(alpha = 0.72f),
                                )
                                if (status.total > 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.18f))) {
                                        Box(Modifier.fillMaxWidth(status.share).height(4.dp).background(dev.nitrate.showviews.look.LookColours.Progress))
                                    }
                                    Text(status.line.text(), style = MaterialTheme.typography.labelLarge, color = Color.White)
                                }
                                collection.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = LocalLookType.current?.story ?: MaterialTheme.typography.bodyMedium, color = Color.White, textAlign = LocalLookAlign.current, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                            },
                            actions = {
                                // Group or Individual: the collection's pill (in one of the user's groups).
                                ViewingPill(actions, collection)
                                if (canContinue && next != null) LookPlayButton(
                                    stringResource(Res.string.collection_page_continue, dev.nitrate.core.recap.CatchUps.label(next).text()),
                                    dev.nitrate.core.details.LookPages.left(next, next.user.positionMs)?.text(), dev.nitrate.core.details.LookPages.progress(next),
                                ) { actions.play(next, false) }
                                else LookPlayButton(stringResource(Res.string.collection_page_play_in_order), null, null, enabled = first != null) { first?.let { actions.play(it, true) } }
                                FlowRow(
                                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, if (letterbox) Alignment.CenterHorizontally else Alignment.Start),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (canContinue && first != null) RoundAction(Icons.Default.Refresh, stringResource(Res.string.collection_page_from_start), iconOnly = true, onClick = { actions.play(first, true) })
                                    val shuffle = CollectionPages.shuffleable(ordered)
                                    if (shuffle.size > 1) RoundAction(NitrateIcons.Shuffle, stringResource(Res.string.collection_page_shuffle), iconOnly = true, onClick = { actions.playItems(shuffle, shuffle = true) })
                                    RoundAction(if (collection.user.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, stringResource(Res.string.collection_page_favourite), iconOnly = true, onClick = vm::toggleFavorite, active = collection.user.isFavorite)
                                    // Edit: remove titles (those who may change collections).
                                    if (account?.canManageCollections == true) RoundAction(
                                        if (editing) Icons.Default.Check else Icons.Default.Close,
                                        if (editing) stringResource(Res.string.collection_page_done) else stringResource(Res.string.collection_page_edit),
                                        onClick = { onEditing(!editing) }, active = editing,
                                    )
                                    var more by remember { mutableStateOf(false) }
                                    RoundAction(Icons.Default.MoreVert, stringResource(Res.string.collection_page_more), iconOnly = true, onClick = { more = true })
                                    val canManage by produceState(account?.isAdmin == true, collection.id, account) { value = actions.container.canManageMetadata(collection.id) }
                                    if (more) DetailsMoreSheet(actions, collection, canManage = canManage, music = false) { more = false }
                                }
                            },
                        )
                    }
                    item(key = "gap") { Spacer(Modifier.height(12.dp)) }
                    itemsIndexed(safeList, key = { _, it -> it.id }) { _, item -> CollectionEntry(actions, collection, item, editing, canContinue && item.id == next?.id, vm) }
                }
                LookBack(actions)
            }
        }
    }
}
