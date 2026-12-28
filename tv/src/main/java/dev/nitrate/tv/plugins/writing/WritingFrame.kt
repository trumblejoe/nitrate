package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.tv.R
import dev.nitrate.tv.plugins.core.PanelPicture
import dev.nitrate.tv.ui.lists.AnchoredPanel
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.player.formatTime
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.pillShape
import kotlinx.coroutines.delay

/** One thing Tools offers; [on] for one that's switched on. */
internal class ScriptTool(val label: String, val on: Boolean = false, val run: () -> Unit)

/** Tools, beside its button: what there is to do with the script, its story and its document. */
@Composable
internal fun ToolsPanel(anchor: Rect, groups: List<Pair<String, List<ScriptTool>>>, onDismiss: () -> Unit, columns: Int = 3, onPick: (ScriptTool) -> Unit) {
    AnchoredPanel(anchor, onDismiss, width = if (columns == 1) 400 else 560) {
        val first = remember { FocusRequester() }
        TakeFocus(first)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            groups.forEachIndexed { g, (heading, tools) ->
                Text(heading, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = if (g == 0) 0.dp else 10.dp, bottom = 4.dp))
                tools.chunked(columns).forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEachIndexed { i, tool ->
                            DenseListItem(
                                selected = tool.on, onClick = { onPick(tool) }, headlineContent = { Text(tool.label, maxLines = 1) },
                                modifier = Modifier.weight(1f).then(if (g == 0 && r == 0 && i == 0) Modifier.focusRequester(first) else Modifier),
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/**
 * Under the player's small picture: what's playing and how far in, Save this moment, and the
 * script's scenes with the one being written lit (OK goes to one). The picture's own place at the
 * top is left clear for the player to draw in.
 */
@Composable
internal fun BesidePicture(playback: PlaybackControls, scenes: List<Scene>, cursor: Int, onSaveMoment: (MediaItem) -> Unit, onScene: (Scene) -> Unit) {
    val picture = dev.nitrate.tv.plugins.core.LocalPanelPicture.current
    Column(Modifier.width(PanelPicture.WIDTH).fillMaxHeight().padding(top = PanelPicture.HEIGHT + 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayingLine(playback)
        playback.item?.let { playing -> OutlinedButton(onClick = { onSaveMoment(playing) }, modifier = if (picture == null) Modifier else Modifier.focusRequester(picture.below).focusProperties { up = picture.picture }) { Text(stringResource(R.string.writing_editor_save_moment)) } }
        if (scenes.isNotEmpty()) {
            val current = scenes.indexOfLast { it.start <= cursor }
            val list = rememberLazyListState()
            // The scene being written stays in view, with the one before it.
            LaunchedEffect(current) { list.scrollToItem((current - 1).coerceAtLeast(0)) }
            Text(stringResource(R.string.writing_editor_scenes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f), state = list) {
                itemsIndexed(scenes) { i, scene ->
                    DenseListItem(
                        selected = i == current, onClick = { onScene(scene) },
                        headlineContent = { Text(stringResource(R.string.writing_editor_scene_line, scene.index + 1, scene.heading), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
    }
}

/** The title playing and how far in it is; the clock redraws only this. */
@Composable
private fun PlayingLine(playback: PlaybackControls) {
    val item = playback.item ?: return
    var at by remember { mutableLongStateOf(playback.positionMs) }
    LaunchedEffect(playback) { while (true) { at = playback.positionMs; delay(1_000) } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val total = item.runtimeMs?.takeIf { it > 0 }
        val time = if (total != null) stringResource(R.string.player_controls_position_state, formatTime(at), formatTime(total)) else formatTime(at)
        Text(
            listOfNotNull(item.episodeLabel?.substringBefore(" · "), time).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        if (total != null) Box(Modifier.fillMaxWidth().height(3.dp).background(MaterialTheme.colorScheme.surfaceVariant, pillShape())) {
            Box(Modifier.fillMaxWidth((at.toFloat() / total).coerceIn(0f, 1f)).height(3.dp).background(MaterialTheme.colorScheme.onSurface, pillShape()))
        }
    }
}
