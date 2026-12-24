package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.BreakPlace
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
internal fun BreakSheet(pause: PlaylistBreak, pauses: PlaylistPauses, onWatched: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val marked = pauses.markedWatched(pause)
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(pause.name.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(pauses.line(pause).text(), style = MaterialTheme.typography.titleMedium)
            pauses.now?.takeIf { it.pause.id == pause.id }?.let { Text(PlaylistGuideWords.next(CatchUps.label(it.next)).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (pauses.place(pause) != BreakPlace.Past) pauses.markNote?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Over by itself: nothing left to pass.
            if (pauses.place(pause) != BreakPlace.Past || marked) PillButton(
                (if (marked) PlaylistGuideWords.markUnwatched else PlaylistGuideWords.markWatched).text(), Icons.Default.Check, primary = !marked,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = { onDismiss(); onWatched(!marked) },
            )
        }
    }
}
