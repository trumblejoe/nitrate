package dev.nitrate.tv.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.nitrate.android.words.text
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


/**
 * The facts line about [item] as What's shown has it (core `DisplayPrefs.facts`): every TV screen's,
 * the end time in the TV's clock format; [ratings] false leaves both ratings out (a row's look).
 */
@Composable
fun factsOf(item: MediaItem, ratings: Boolean = true): List<String> {
    val prefs = LocalDisplayPrefs.current
    val format = DateFormat.getTimeFormat(LocalContext.current)
    val now = System.currentTimeMillis()
    return prefs.facts(item, ratings) { left -> format.format(Date(now + left)) }.map { it.text() }
}

/** Year, runtime, when it would end, ratings and quality labels, as many whole facts as fit. */
@Composable
fun ItemMetaLine(item: MediaItem, modifier: Modifier = Modifier, showRatings: Boolean = true, withGenres: Boolean = false, lead: String? = null, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleSmall, separator: String = "   ·   ", lines: Int = 1) {
    // The user's display choices decide which facts appear (end time included); a row can also turn ratings off.
    // The details looks take the genres into the same line (docs/design.md: the facts on one line).
    val genres = item.genres.orEmpty().take(3).takeIf { withGenres && LocalDisplayPrefs.current.genres && it.isNotEmpty() }?.joinToString(", ")
    // The genres after the year, rating and length (before the end time and ratings, which give way first).
    val parts = listOfNotNull(lead) + factsOf(item, ratings = showRatings).let { f -> if (genres != null) f.take(3) + genres + f.drop(3) else f }
    if (parts.isEmpty()) return
    if (lines > 1) { PackedLines(parts, separator, style, color, lines, modifier); return }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // Whole facts only: those that don't fit are left off the end, never cut to "· …".
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown = (parts.size downTo 1).firstNotNullOfOrNull { n ->
            parts.take(n).joinToString(separator).takeIf { n == 1 || measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room }
        }.orEmpty()
        Text(
            shown,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * [parts] over up to [lines] lines of a narrow column: each line takes whole parts while they fit, with no separator
 * left hanging at its end; one that fits on none of them is left out (one wider than the column is cut short).
 */
@Composable
fun PackedLines(parts: List<String>, separator: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color, lines: Int, modifier: Modifier = Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val packed = mutableListOf<String>()
        parts.forEach { part ->
            val joined = packed.lastOrNull()?.let { it + separator + part }
            if (joined != null && measurer.measure(joined, style, maxLines = 1, softWrap = false).size.width <= room) packed[packed.lastIndex] = joined
            else if (packed.size < lines) packed += part
        }
        Text(packed.joinToString("\n"), style = style, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/** A details page laid out centred (`DetailsLayout.CENTRED`): its title and paragraphs centre their lines too. */
val LocalCentred = androidx.compose.runtime.compositionLocalOf { false }

/** Logo image when the server has a readable one (core `look/Logos`), otherwise the title in display type. */
@Composable
fun TitleOrLogo(item: MediaItem, logoUrl: String?, modifier: Modifier = Modifier) {
    var logoFailed by androidx.compose.runtime.remember(logoUrl) { androidx.compose.runtime.mutableStateOf(false) }
    if (logoUrl != null && LocalDisplayPrefs.current.logos && !logoFailed) {
        AsyncImage(
            model = logoUrl,
            contentDescription = item.displayTitle,
            onSuccess = { if (unreadableLogo(it)) logoFailed = true },
            onError = { logoFailed = true },
            contentScale = ContentScale.Fit,
            alignment = if (LocalCentred.current) Alignment.BottomCenter else Alignment.BottomStart,
            modifier = modifier.widthIn(max = 420.dp).heightIn(max = 130.dp),
        )
    } else {
        Text(
            item.displayTitle,
            style = MaterialTheme.typography.displaySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (LocalCentred.current) androidx.compose.ui.text.style.TextAlign.Center else null,
            modifier = modifier,
        )
    }
}

/** A loaded logo too small to read (core `look/Logos`): the title shows in words instead. */
fun unreadableLogo(state: coil3.compose.AsyncImagePainter.State.Success): Boolean =
    !dev.nitrate.core.look.Logos.readable(state.result.image.width, state.result.image.height)

@Composable
fun GenreLine(item: MediaItem, modifier: Modifier = Modifier) {
    if (!LocalDisplayPrefs.current.genres) return
    val genres = item.genres.orEmpty().take(4)
    if (genres.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(genres.joinToString("  /  "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
