package dev.nitrate.tv.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.BreakNow
import dev.nitrate.core.playlists.BreakPlace
import dev.nitrate.core.playlists.BreakUnit
import dev.nitrate.core.playlists.PlaylistBreak
import dev.nitrate.core.playlists.PlaylistGuideWords
import dev.nitrate.core.playlists.PlaylistPauses
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton

/** An admin's mark on the playlist to watch, for everyone. */
@Composable
internal fun RecommendedPill(modifier: Modifier = Modifier) {
    Text(
        PlaylistGuideWords.recommended.text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.Black, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.92f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** A break between two entries: how long, and where the user is with it; OK opens it. */
@Composable
internal fun BreakRow(pause: PlaylistBreak, line: String, isNow: Boolean, onOpen: () -> Unit) {
    ListItem(
        selected = isNow,
        onClick = onOpen,
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(24.dp))
                Box(Modifier.height(48.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.DateRange, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        headlineContent = { Text(pause.name.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

/** A break's details: how long is left, what follows, and marking it watched to go on without waiting. */
@Composable
internal fun BreakDialog(pause: PlaylistBreak, pauses: PlaylistPauses, onWatched: (Boolean) -> Unit, onChange: (() -> Unit)?, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val next: BreakNow? = pauses.now?.takeIf { it.pause.id == pause.id }
    val marked = pauses.markedWatched(pause)
    TvDialog(onDismiss, width = 520) {
        Text(pause.name.text(), style = MaterialTheme.typography.headlineSmall)
        Text(pauses.line(pause).text(), style = MaterialTheme.typography.titleLarge)
        next?.let { Text(PlaylistGuideWords.next(CatchUps.label(it.next)).text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Over by itself: nothing left to pass.
        val over = pauses.place(pause) == BreakPlace.Past && !marked
        if (!over) ListItem(
            selected = false, onClick = { onWatched(!marked) }, modifier = Modifier.focusRequester(first),
            headlineContent = { Text((if (marked) PlaylistGuideWords.markUnwatched else PlaylistGuideWords.markWatched).text()) },
        )
        if (onChange != null) ListItem(
            selected = false, onClick = onChange, modifier = if (over) Modifier.focusRequester(first) else Modifier,
            headlineContent = { Text(PlaylistGuideWords.change.text()) },
        )
        TakeFocus(first)
    }
}

/** An admin's break after [after]: how long, or no countdown; [had]: the one there already. */
@Composable
internal fun BreakEditor(after: MediaItem, had: PlaylistBreak?, onSave: (PlaylistBreak) -> Unit, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    var amount by remember { mutableIntStateOf(had?.amount?.takeIf { it > 0 } ?: 1) }
    var unit by remember { mutableStateOf(if (had == null) BreakUnit.WEEK else had.unit.takeIf { had.timed }) }
    val made = PlaylistBreak(had?.id ?: "", after.id, if (unit == null) 0 else amount, unit ?: BreakUnit.DAY)
    TvDialog(onDismiss, width = 620) {
        Text(PlaylistGuideWords.addAfter.text(), style = MaterialTheme.typography.headlineSmall)
        Text(after.displayTitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BreakUnit.entries.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, modifier = if (u == (unit ?: BreakUnit.DAY)) Modifier.focusRequester(first) else Modifier) { Text(PlaylistGuideWords.unit(u).text()) } }
            FilterChip(selected = unit == null, onClick = { unit = null }) { Text(PlaylistGuideWords.noCountdown.text()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val shorter = PlaylistGuideWords.shorter.text()
            val longer = PlaylistGuideWords.longer.text()
            if (unit != null) OutlinedButton(onClick = { if (amount > 1) amount-- }, modifier = Modifier.semantics { contentDescription = shorter }) { Text("−") }
            Text(made.name.text(), style = MaterialTheme.typography.titleLarge)
            if (unit != null) OutlinedButton(onClick = { if (amount < PlaylistBreak.MAX_AMOUNT) amount++ }, modifier = Modifier.semantics { contentDescription = longer }) { Text("+") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { onSave(if (had != null) made else made.copy(id = kotlin.uuid.Uuid.random().toString())) }) { Text(PlaylistGuideWords.save.text()) }
            if (onRemove != null) OutlinedButton(onClick = onRemove) { Text(PlaylistGuideWords.remove.text()) }
        }
        TakeFocus(first)
    }
}

/** A guide's change that didn't reach the server. */
internal suspend fun notSaved(context: android.content.Context) {
    android.widget.Toast.makeText(context, PlaylistGuideWords.notSaved.string(), android.widget.Toast.LENGTH_LONG).show()
}
