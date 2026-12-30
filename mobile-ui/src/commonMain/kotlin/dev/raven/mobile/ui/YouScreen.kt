package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.you_back
import dev.raven.mobile.ui.res.you_coming_up
import dev.raven.mobile.ui.res.you_coming_up_detail
import dev.raven.mobile.ui.res.you_diary
import dev.raven.mobile.ui.res.you_diary_detail
import dev.raven.mobile.ui.res.you_downloads
import dev.raven.mobile.ui.res.you_downloads_count
import dev.raven.mobile.ui.res.you_downloads_none
import dev.raven.mobile.ui.res.you_title
import dev.raven.mobile.ui.res.you_trips
import dev.raven.mobile.ui.res.you_trips_detail
import dev.raven.mobile.ui.res.you_watch_groups
import dev.raven.mobile.ui.res.you_watch_groups_count
import dev.raven.mobile.ui.res.you_watch_groups_none
import dev.raven.mobile.ui.res.you_your_year
import dev.raven.mobile.ui.res.you_your_year_detail
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Home's avatar: the signed-in user's initial, opening [YouScreen]. */
@Composable
fun YouButton(actions: AppActions) {
    val account by actions.container.account.collectAsState()
    val you = stringResource(Res.string.you_title)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = you) { actions.nav.navigate(YouRoute) }
            .semantics(mergeDescendants = true) { contentDescription = you },
        contentAlignment = Alignment.Center,
    ) { Avatar(account?.name.orEmpty().ifBlank { you }, 30.dp) }
}

/**
 * You (Home's avatar): the user's own things to look at rather than settings: Your year, the watch
 * diary, packing for a trip, their watchlists, watch groups and downloads, under their name. Settings keeps only the
 * settings; the Downloads tab and the Watch groups heading on Home stay as they are.
 */
@Composable
fun YouScreen(actions: AppActions) {
    val c = actions.container
    val account by c.account.collectAsState()
    val companion by c.companion.collectAsState()
    val partners by c.partners.collectAsState()
    val downloads by c.downloads.downloads.collectAsState(emptyList())
    val easy = LocalDisplayPrefs.current.easyMode
    val groupsOn = partnersAvailable(actions)
    LazyColumn(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(vertical = ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item("who") {
            Row(Modifier.padding(start = 4.dp, end = ScreenPadding, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BackButton(stringResource(Res.string.you_back), onBack = { actions.nav.popBackStack() })
                Avatar(account?.name.orEmpty().ifBlank { stringResource(Res.string.you_title) }, 48.dp)
                Column {
                    Text(stringResource(Res.string.you_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                    account?.name?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        item("coming") { Link(stringResource(Res.string.you_coming_up), stringResource(Res.string.you_coming_up_detail)) { actions.nav.navigate(ComingUpRoute) } }
        item("year") { Link(stringResource(Res.string.you_your_year), stringResource(Res.string.you_your_year_detail)) { actions.nav.navigate(StatsRoute) } }
        if (companion?.features?.contains(dev.raven.core.diary.Diary.FEATURE) == true) item("diary") {
            Link(stringResource(Res.string.you_diary), stringResource(Res.string.you_diary_detail)) { actions.nav.navigate(DiaryRoute) }
        }
        item("trips") { Link(stringResource(Res.string.you_trips), stringResource(Res.string.you_trips_detail)) { actions.nav.navigate(TripsRoute) } }
        item("watchlists") { Link(dev.raven.core.playlists.WatchlistWords.watchlists.text(), dev.raven.core.playlists.WatchlistWords.short.text()) { actions.nav.navigate(WatchlistsRoute) } }
        if (groupsOn) item("groups") {
            val n = partners?.whole.orEmpty().size
            Link(
                stringResource(Res.string.you_watch_groups),
                if (n == 0) stringResource(Res.string.you_watch_groups_none) else pluralStringResource(Res.plurals.you_watch_groups_count, n, n),
            ) { openWatchGroups(actions) }
        }
        // The Downloads tab (easy mode has it only once there are some).
        if (!easy || downloads.isNotEmpty()) item("downloads") {
            Link(
                stringResource(Res.string.you_downloads),
                if (downloads.isEmpty()) stringResource(Res.string.you_downloads_none) else pluralStringResource(Res.plurals.you_downloads_count, downloads.size, downloads.size),
            ) {
                actions.nav.popBackStack()
                RemoteTabs.ask.value = RemoteTabs.Ask(search = false, downloads = true)
            }
        }
    }
}
