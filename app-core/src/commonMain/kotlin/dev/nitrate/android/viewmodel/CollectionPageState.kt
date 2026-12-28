package dev.nitrate.android.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionChoice
import dev.nitrate.core.collections.CollectionChoices
import dev.nitrate.core.collections.CollectionDetail
import dev.nitrate.core.collections.CollectionPick
import dev.nitrate.core.collections.CollectionsView
import dev.nitrate.core.details.CollectionPageView
import dev.nitrate.core.details.CollectionPages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.PlayTargets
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
fun rememberCollectionPage(server: MediaServer, settings: DisplaySettingsStore?, collectionId: String, contents: List<MediaItem>, detail: CollectionDetail?): CollectionPageState {
    val user = server.userId.orEmpty()
    val kept by remember(user, settings) { settings?.view(user, CollectionsView.KEY, CollectionsView()) ?: flowOf(CollectionsView()) }.collectAsState(CollectionsView())
    val scope = rememberCoroutineScope()
    var part by rememberSaveable(collectionId) { mutableStateOf<String?>(null) }
    var kindName by rememberSaveable(collectionId) { mutableStateOf<String?>(null) }
    val kind = kindName?.let(ItemKind::valueOf)
    val view = remember(contents, detail, kept, part, kind) { CollectionPages.view(collectionId, contents, detail, kept, part, kind) }
    val next = view.status.next
    val continues by produceState(next, next) {
        value = next
        if (next?.kind == ItemKind.SERIES) runCatching { PlayTargets.nextOf(server, next.id) }.getOrNull()?.let { value = it }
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
