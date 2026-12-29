package dev.raven.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.tv.R
import dev.raven.tv.ui.lists.TakeFocus

/** The policy's parts, each heading with its words: the same as docs/privacy.md, which the Appstore links to. */
internal val PRIVACY_PARTS = listOf(
    R.string.privacy_own_server_title to R.string.privacy_own_server,
    R.string.privacy_developer_title to R.string.privacy_developer,
    R.string.privacy_device_title to R.string.privacy_device,
    R.string.privacy_network_title to R.string.privacy_network,
    R.string.privacy_others_title to R.string.privacy_others,
    R.string.privacy_updates_title to R.string.privacy_updates,
    R.string.privacy_children_title to R.string.privacy_children,
    R.string.privacy_contact_title to R.string.privacy_contact,
)

/** Settings → About → Privacy policy: what Raven sends and where. Each part is a stop, so the D-pad scrolls through it. */
@Composable
fun PrivacyScreen() {
    val first = remember { FocusRequester() }
    LazyColumn(contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
        item { Text(stringResource(R.string.settings_hub_privacy), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 12.dp)) }
        itemsIndexed(PRIVACY_PARTS) { i, (title, words) ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text(stringResource(title)) },
                supportingContent = { Text(stringResource(words), style = MaterialTheme.typography.bodyMedium, maxLines = Int.MAX_VALUE) },
                modifier = Modifier.widthIn(max = 760.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
            )
        }
    }
    TakeFocus(first)
}
