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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.BreakNow
import dev.nitrate.core.playlists.BreakPlace
import dev.nitrate.core.playlists.PlaylistBreak
import dev.nitrate.core.playlists.PlaylistGuideWords
import dev.nitrate.core.playlists.PlaylistPauses
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** The playlist to watch, as the Watch Order Playlists plugin is set to say. */
@Composable
internal fun RecommendedPill(modifier: Modifier = Modifier) {
    Text(
        PlaylistGuideWords.recommended.text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.Black, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.92f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** For admins: how many of the playlist's titles aren't in the library. */
@Composable
internal fun MissingPill(count: Int, modifier: Modifier = Modifier) {
    Text(
        PlaylistGuideWords.missing(count).text(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.Black, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(MissingAmber).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

private val MissingAmber = Color(0xFFFFB74D)

/** What the Watch Order Playlists plugin says of a playlist, as pills side by side; nothing when it says nothing. */
@Composable
internal fun GuidePills(recommended: Boolean, missing: Int, modifier: Modifier = Modifier) {
    if (!recommended && missing <= 0) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (recommended) RecommendedPill()
        if (missing > 0) MissingPill(missing)
    }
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
internal fun BreakDialog(pause: PlaylistBreak, pauses: PlaylistPauses, onWatched: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val next: BreakNow? = pauses.now?.takeIf { it.pause.id == pause.id }
    val marked = pauses.markedWatched(pause)
    TvDialog(onDismiss, width = 520) {
        Text(pause.name.text(), style = MaterialTheme.typography.headlineSmall)
        Text(pauses.line(pause).text(), style = MaterialTheme.typography.titleLarge)
        next?.let { Text(PlaylistGuideWords.next(CatchUps.label(it.next)).text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Over by itself: nothing left to pass.
        val over = pauses.place(pause) == BreakPlace.Past && !marked
        if (!over && !marked) pauses.markNote?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ListItem(
            selected = false, onClick = { if (over) onDismiss() else onWatched(!marked) }, modifier = Modifier.focusRequester(first),
            headlineContent = { Text(if (over) stringResource(R.string.close) else (if (marked) PlaylistGuideWords.markUnwatched else PlaylistGuideWords.markWatched).text()) },
        )
        TakeFocus(first)
    }
}
