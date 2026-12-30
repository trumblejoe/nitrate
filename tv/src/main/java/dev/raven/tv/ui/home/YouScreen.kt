package dev.raven.tv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.words.text
import dev.raven.tv.R

/** Where each line of the You page goes (null: not offered here). */
class YouActions(
    val onYear: () -> Unit,
    val onComingUp: () -> Unit,
    val onTrips: () -> Unit,
    val onWatchlists: () -> Unit,
    /** The watch diary: only with the Companion's diary. */
    val onDiary: (() -> Unit)?,
    /** Watch groups (one group opens its page, more the list): only with the Companion's watch groups. */
    val onWatchGroups: (() -> Unit)?,
)

/**
 * You (the profile corner's account panel → You): the user's own things to look at rather than
 * settings: Coming up, Your year, the watch diary, packing for a trip, their watchlists and watch groups, under their name and
 * picture. The menu's Watch groups stop stays as well; Settings keeps only the settings.
 */
@Composable
fun YouScreen(container: AppContainer, actions: YouActions) {
    val account = rememberCornerAccount()
    val partners by container.partners.collectAsState()
    val first = remember { FocusRequester() }
    val groups = partners?.whole.orEmpty().size
    val lines = buildList {
        add(Triple(stringResource(R.string.you_coming_up), stringResource(R.string.you_coming_up_detail), actions.onComingUp))
        add(Triple(stringResource(R.string.you_your_year), stringResource(R.string.you_your_year_detail), actions.onYear))
        actions.onDiary?.let { add(Triple(stringResource(R.string.you_diary), stringResource(R.string.you_diary_detail), it)) }
        add(Triple(stringResource(R.string.you_trips), stringResource(R.string.you_trips_detail), actions.onTrips))
        add(Triple(dev.raven.core.playlists.WatchlistWords.watchlists.text(), dev.raven.core.playlists.WatchlistWords.short.text(), actions.onWatchlists))
        actions.onWatchGroups?.let {
            add(Triple(stringResource(R.string.you_watch_groups), if (groups == 0) stringResource(R.string.you_watch_groups_none) else pluralStringResource(R.plurals.you_watch_groups_count, groups, groups), it))
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "who") {
            Row(Modifier.padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(account, 72.dp)
                Column {
                    Text(stringResource(R.string.you_title), style = MaterialTheme.typography.headlineMedium)
                    if (account.name.isNotBlank()) Text(account.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        itemsIndexed(lines, key = { _, l -> l.first }) { i, (label, detail, go) ->
            ListItem(
                selected = false,
                onClick = go,
                headlineContent = { Text(label) },
                supportingContent = { Text(detail) },
                trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
                modifier = Modifier.widthIn(max = 720.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
            )
        }
    }
    // Onto the first line as the page opens (the list places it a frame or two later: asked until it's there).
    LaunchedEffect(Unit) {
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}
