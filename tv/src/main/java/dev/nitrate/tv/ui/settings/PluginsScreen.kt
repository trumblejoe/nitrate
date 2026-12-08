package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.core.plugins.PluginRegistry
import dev.nitrate.tv.plugins.core.PluginContext
import dev.nitrate.tv.plugins.core.TvPluginUi
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Switch plugins on and off; an enabled plugin's own settings appear beneath it. */
@Composable
fun PluginsScreen(registry: PluginRegistry, ui: List<TvPluginUi>, context: PluginContext) {
    val enabled by registry.enabledIds.collectAsState(emptySet())
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp)) {
                Text(stringResource(R.string.plugins_title), style = MaterialTheme.typography.headlineMedium)
                ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE)
            }
        }
        items(registry.all, key = { it.id }) { plugin ->
            val on = plugin.id in enabled
            Column {
                ListItem(
                    selected = false,
                    onClick = { scope.launch { registry.setEnabled(plugin.id, !on) } },
                    headlineContent = { Text(plugin.name.text()) },
                    supportingContent = { Text(plugin.description.text()) },
                    trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
                    modifier = if (plugin == registry.all.first()) Modifier.focusRequester(first) else Modifier,
                )
                val settings = ui.firstOrNull { it.pluginId == plugin.id }?.settings
                if (on && settings != null) {
                    Column(Modifier.padding(start = 32.dp, bottom = 16.dp)) { settings(context) }
                }
            }
        }
    }
}
