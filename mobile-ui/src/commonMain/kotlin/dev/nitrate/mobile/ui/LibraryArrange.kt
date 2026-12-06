package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.LibraryOrder
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.library_arrange_move_down
import dev.nitrate.mobile.ui.res.library_arrange_move_up
import dev.nitrate.mobile.ui.res.library_arrange_show
import dev.nitrate.mobile.ui.res.library_arrange_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * The Library page's Arrange sheet: every library in the page's order, moved up or down and shown or
 * hidden. The phone's own order ([DisplayPrefs.mobileLibraryOrder]), never the TV menu's.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ArrangeLibrariesSheet(actions: AppActions, libraries: List<MediaItem>, prefs: DisplayPrefs, onDismiss: () -> Unit) {
    val user = actions.server.userId ?: return onDismiss()
    val scope = rememberCoroutineScope()
    fun save(change: (DisplayPrefs) -> DisplayPrefs) { scope.launch { actions.container.displaySettings.savePrefs(user, change(prefs)) } }
    val arranged = LibraryOrder.arranged(libraries, prefs.mobileLibraryOrder) { it.id }
    val ids = arranged.map { it.id }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(bottom = 24.dp)) {
            Text(stringResource(Res.string.library_arrange_title), style = glassTitleStyle(), modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            arranged.forEachIndexed { i, library ->
                val shown = library.id !in prefs.mobileHiddenLibraries
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(library.name, style = MaterialTheme.typography.titleMedium, color = if (shown) Color.White else Color.White.copy(alpha = 0.55f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { save { it.copy(mobileLibraryOrder = LibraryOrder.move(ids, library.id, -1)) } }, enabled = i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, stringResource(Res.string.library_arrange_move_up, library.name))
                    }
                    IconButton(onClick = { save { it.copy(mobileLibraryOrder = LibraryOrder.move(ids, library.id, 1)) } }, enabled = i < arranged.lastIndex) {
                        Icon(Icons.Default.KeyboardArrowDown, stringResource(Res.string.library_arrange_move_down, library.name))
                    }
                    Switch(
                        checked = shown,
                        onCheckedChange = { on -> save { it.copy(mobileHiddenLibraries = if (on) it.mobileHiddenLibraries - library.id else it.mobileHiddenLibraries + library.id) } },
                        modifier = Modifier.labelled(stringResource(Res.string.library_arrange_show, library.name)),
                    )
                }
            }
        }
    }
}
