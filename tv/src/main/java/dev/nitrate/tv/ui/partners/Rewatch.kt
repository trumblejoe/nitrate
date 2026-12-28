package dev.nitrate.tv.ui.partners

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.PlaylistRuns
import dev.nitrate.core.playlists.RewatchChoice
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

/** Starts, moves and stops a show's rewatch from its page (core `Rewatches`), asking first where its progress would go. */
internal class RewatchControl(private val underWay: () -> Boolean, private val act: (RewatchChoice) -> Unit) {
    internal var asking by mutableStateOf<RewatchChoice?>(null)

    fun choose(choice: RewatchChoice) {
        if (choice.asks(underWay()) != null) asking = choice else act(choice)
    }

    internal fun confirmed(choice: RewatchChoice) {
        asking = null
        act(choice)
    }
}

/**
 * One for show [showId]'s page, with its question ([fromId]: the episode or season "Rewatch from here" begins
 * with; [underWay]: there is a rewatch now). The page ([viewing]) then shows the rewatch, or the user's own
 * marks once it's stopped. Cancel has focus first: OK pressed twice never clears anything.
 */
@Composable
internal fun rememberRewatchControl(viewing: TvViewing?, showId: String?, fromId: String?, underWay: Boolean): RewatchControl {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val page by rememberUpdatedState(viewing)
    val there by rememberUpdatedState(underWay)
    val control = remember(showId, fromId) {
        var busy = false
        RewatchControl({ there }) { choice ->
            val container = page?.container
            if (showId != null && container != null && !busy) {
                busy = true
                scope.launch {
                    val failed = try { container.rewatchSaid(choice, showId, fromId) } finally { busy = false }
                    if (failed != null) Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
                    else page?.switch?.invoke(PlaylistRuns.rewatch(showId).takeIf { choice != RewatchChoice.STOP })
                }
            }
        }
    }
    control.asking?.let { choice ->
        val (title, text) = choice.asks(underWay) ?: return@let
        val first = remember(choice) { FocusRequester() }
        TvDialog({ control.asking = null }, width = 640) {
            Text(title.text(), style = MaterialTheme.typography.headlineSmall)
            Text(text.text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { control.asking = null }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.rewatch_cancel)) }
                OutlinedButton(onClick = { control.confirmed(choice) }) { Text(choice.label.text()) }
            }
            TakeFocus(first)
        }
    }
    return control
}

/** More's rewatch choices for a details page, and what does them (none on a group's page, or one shown alone). */
@Composable
internal fun rewatchChoices(item: dev.nitrate.core.model.MediaItem, season: dev.nitrate.core.model.MediaItem?, state: dev.nitrate.android.viewmodel.DetailsState): Pair<List<RewatchChoice>, (RewatchChoice) -> Unit> {
    val viewing = LocalViewing.current?.takeIf { it.switch != null && it.groupId == null } ?: return emptyList<RewatchChoice>() to {}
    val show = if (item.kind == dev.nitrate.core.model.ItemKind.SERIES) item.id else item.seriesId
    val records by viewing.container.playlists.recordsNow.collectAsState()
    val underWay = viewing.container.playlists.rewatchIn(records, show) != null
    val control = rememberRewatchControl(viewing, show, (season ?: item).id, underWay)
    val episodes = if (season != null) state.episodes.filter { it.seasonId == null || it.seasonId == season.id } else state.allEpisodes
    return dev.nitrate.core.playlists.Rewatches.choices(item, season, episodes, underWay, dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode) to control::choose
}

/** The page's Watched check: the rewatch's while the page shows it, else the user's own (a [season]'s page marks that season). */
@Composable
internal fun watchedCheck(vm: dev.nitrate.android.viewmodel.DetailsViewModel, item: dev.nitrate.core.model.MediaItem, season: dev.nitrate.core.model.MediaItem?): () -> Unit {
    val viewing = LocalViewing.current
    val show = if (item.kind == dev.nitrate.core.model.ItemKind.SERIES) item.id else item.seriesId
    val played = (season ?: item).user.played
    return {
        if (viewing?.rewatch == null || show == null) vm.togglePlayed()
        else vm.toggleInRewatch(played) { it, watched -> viewing.container.playlists.markInRewatch(show, it, watched) }
    }
}
