package dev.nitrate.tv.ui.components

import dev.nitrate.core.pages.facts
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.formatRuntime
import java.util.Date


/** Year, runtime, ratings and the clock time it would finish if started now. */
@Composable
fun ItemMetaLine(item: MediaItem, modifier: Modifier = Modifier, showRatings: Boolean = true) {
    val context = LocalContext.current
    // The user's display choices decide which facts appear; a row can also turn ratings off.
    val prefs = LocalDisplayPrefs.current.let { if (showRatings) it else it.copy(communityRating = false, criticRating = false) }
    val parts = prefs.facts(item).toMutableList()
    // The finish time is its own switch (Display → Details pages → Finish time).
    if (prefs.runtime && prefs.shows(dev.nitrate.core.details.DetailsPart.FINISH)) item.runtimeMs?.takeIf { item.kind != ItemKind.SERIES }?.let { runtime ->
        val remainingMs = runtime - item.user.positionMs
        val endsAt = Date(System.currentTimeMillis() + remainingMs)
        val at = parts.indexOf(formatRuntime(runtime)) + 1
        parts.add(at.coerceAtLeast(0), "Ends at ${DateFormat.getTimeFormat(context).format(endsAt)}")
    }
    if (parts.isEmpty()) return
    val style = MaterialTheme.typography.titleSmall
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // Whole facts only: those that don't fit are left off the end, never cut to "· …".
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown = (parts.size downTo 1).firstNotNullOfOrNull { n ->
            parts.take(n).joinToString("   ·   ").takeIf { n == 1 || measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room }
        }.orEmpty()
        Text(
            shown,
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Logo image when the server has one, otherwise the title in display type. */
@Composable
fun TitleOrLogo(item: MediaItem, logoUrl: String?, modifier: Modifier = Modifier) {
    if (logoUrl != null && LocalDisplayPrefs.current.logos) {
        AsyncImage(
            model = logoUrl,
            contentDescription = item.displayTitle,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            modifier = modifier.widthIn(max = 420.dp).heightIn(max = 130.dp),
        )
    } else {
        Text(
            item.displayTitle,
            style = MaterialTheme.typography.displaySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

@Composable
fun GenreLine(item: MediaItem, modifier: Modifier = Modifier) {
    if (!LocalDisplayPrefs.current.genres) return
    val genres = item.genres.orEmpty().take(4)
    if (genres.isEmpty()) return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(genres.joinToString("  /  "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
