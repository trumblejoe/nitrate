package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.BreakPlace
import dev.nitrate.core.playlists.BreakUnit
import dev.nitrate.core.playlists.PlaylistBreak
import dev.nitrate.core.playlists.PlaylistGuideWords
import dev.nitrate.core.playlists.PlaylistPauses
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.mobile.ui.res.*

/** A break between two entries: how long, and where the user is with it; a tap opens it. */
@Composable
internal fun BreakLine(pause: PlaylistBreak, line: String, isNow: Boolean, onOpen: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = if (isNow) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.Transparent),
        modifier = Modifier.pressable(onOpen),
        leadingContent = {
            Box(Modifier.height(48.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.DateRange, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        headlineContent = { Text(pause.name.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(line, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** A break's details: how long is left, what follows, and marking it watched to go on without waiting. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun BreakSheet(pause: PlaylistBreak, pauses: PlaylistPauses, onWatched: (Boolean) -> Unit, onChange: (() -> Unit)?, onDismiss: () -> Unit) {
    val marked = pauses.markedWatched(pause)
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(pause.name.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(pauses.line(pause).text(), style = MaterialTheme.typography.titleMedium)
            pauses.now?.takeIf { it.pause.id == pause.id }?.let { Text(PlaylistGuideWords.next(CatchUps.label(it.next)).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Over by itself: nothing left to pass.
            if (pauses.place(pause) != BreakPlace.Past || marked) PillButton(
                (if (marked) PlaylistGuideWords.markUnwatched else PlaylistGuideWords.markWatched).text(), Icons.Default.Check, primary = !marked,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { onDismiss(); onWatched(!marked) },
            )
            if (onChange != null) TextButton(onClick = { onDismiss(); onChange() }, modifier = Modifier.fillMaxWidth()) { Text(PlaylistGuideWords.change.text()) }
        }
    }
}

/** An admin's break after [after]: how long, or no countdown; [had]: the one there already. */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun BreakEditor(after: MediaItem, had: PlaylistBreak?, onSave: (PlaylistBreak) -> Unit, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    var amount by remember { mutableIntStateOf(had?.amount?.takeIf { it > 0 } ?: 1) }
    var unit by remember { mutableStateOf(if (had == null) BreakUnit.WEEK else had.unit.takeIf { had.timed }) }
    val made = PlaylistBreak(had?.id ?: "", after.id, if (unit == null) 0 else amount, unit ?: BreakUnit.DAY)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(PlaylistGuideWords.addAfter.text()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(after.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BreakUnit.entries.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(PlaylistGuideWords.unit(u).text()) }) }
                    FilterChip(selected = unit == null, onClick = { unit = null }, label = { Text(PlaylistGuideWords.noCountdown.text()) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shorter = PlaylistGuideWords.shorter.text()
                    val longer = PlaylistGuideWords.longer.text()
                    if (unit != null) OutlinedButton(onClick = { amount-- }, enabled = amount > 1, modifier = Modifier.semantics { contentDescription = shorter }) { Text("−") }
                    Text(made.name.text(), style = MaterialTheme.typography.titleMedium)
                    if (unit != null) OutlinedButton(onClick = { amount++ }, enabled = amount < PlaylistBreak.MAX_AMOUNT, modifier = Modifier.semantics { contentDescription = longer }) { Text("+") }
                }
                if (onRemove != null) TextButton(onClick = onRemove) { Text(PlaylistGuideWords.remove.text(), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(if (had != null) made else made.copy(id = kotlin.uuid.Uuid.random().toString())) }) { Text(PlaylistGuideWords.save.text()) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(org.jetbrains.compose.resources.stringResource(Res.string.cancel)) } },
    )
}
