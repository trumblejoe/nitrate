package dev.raven.android.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.MediaServer
import dev.raven.core.collections.CollectionChoice
import dev.raven.core.collections.CollectionChoices
import dev.raven.core.collections.CollectionDetail
import dev.raven.core.collections.CollectionPick
import dev.raven.core.collections.CollectionsView
import dev.raven.core.details.CollectionPageView
import dev.raven.core.details.CollectionPages
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.playback.PlayTargets
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** A collection's page as the user has it, the same in both apps. */
class CollectionPageState(
    val view: CollectionPageView,
    val choices: List<CollectionChoice>,
    val pick: (CollectionPick) -> Unit,
    /** What Continue starts: the film, or the show's next episode (the show itself until that's known). */
    val continues: MediaItem?,
)

@Composable
fun rememberCollectionPage(server: MediaServer, settings: DisplaySettingsStore?, collectionId: String, contents: List<MediaItem>, detail: CollectionDetail?,
    /** The watchlist the page shows it on (its place there), and what reads it; null: the user's own marks. */
    onList: dev.raven.core.playlists.PlaylistRecord? = null, playlists: dev.raven.android.playlists.PlaylistPlaying? = null): CollectionPageState {
    val entries by produceState(emptyList<MediaItem>(), onList, playlists) { value = onList?.let { r -> runCatching { playlists?.entries(r.playlistId) }.getOrNull() }.orEmpty() }
    @Suppress("NAME_SHADOWING") val contents = remember(contents, entries, onList) { if (onList == null) contents else dev.raven.core.playlists.PlaylistPlaces.asListed(contents, entries) }
    val user = server.userId.orEmpty()
    val kept by remember(user, settings) { settings?.view(user, CollectionsView.KEY, CollectionsView()) ?: flowOf(CollectionsView()) }.collectAsState(CollectionsView())
    val scope = rememberCoroutineScope()
    var part by rememberSaveable(collectionId) { mutableStateOf<String?>(null) }
    var kindName by rememberSaveable(collectionId) { mutableStateOf<String?>(null) }
    val kind = kindName?.let(ItemKind::valueOf)
    val view = remember(contents, detail, kept, part, kind) { CollectionPages.view(collectionId, contents, detail, kept, part, kind) }
    val next = view.status.next
    val continues by produceState(next, next, entries) {
        value = next
        if (onList != null) { dev.raven.core.playlists.Watchlists.next(onList, entries)?.let { value = it } }
        else if (next?.kind == ItemKind.SERIES) runCatching { PlayTargets.nextOf(server, next.id) }.getOrNull()?.let { value = it }
    }
    return CollectionPageState(
        view, remember(view, kept, part, kind) { CollectionChoices.of(view, kept, part, kind) },
        pick = { p ->
            fun keep(change: (CollectionsView) -> CollectionsView) { scope.launch { settings?.updateView(user, CollectionsView.KEY, CollectionsView(), change) } }
            when (p) {
                is CollectionPick.Order -> keep { it.ordered(collectionId, p.name) }
                is CollectionPick.Missing -> keep { it.copy(showMissing = p.shown) }
                is CollectionPick.Kind -> kindName = p.kind?.name
                is CollectionPick.Part -> part = p.name
            }
        },
        continues,
    )
}
