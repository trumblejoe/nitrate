package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.nitrate.mobile.ui.res.close
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A sheet of choices from the bottom: what a page's More (or a long press) offers, the same way on
 * every page. Each choice is a label with an optional line under it; choosing closes the sheet first
 * (unless [onChoose] says otherwise).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceSheet(
    title: String,
    onDismiss: () -> Unit,
    /** What choosing does to the sheet before the choice runs: closes it, unless the choice replaces it (a dialog of its own). */
    onChoose: () -> Unit = onDismiss,
    content: @Composable (choice: @Composable (label: String, note: String?, onClick: () -> Unit) -> Unit) -> Unit,
) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(bottom = 24.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            content { label, note, onClick ->
                Column(Modifier.fillMaxWidth().pressable({ onChoose(); onClick() }).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One of a [GroupedSheet]'s choices: its mark, its name, what it's set to now (if anything), and what it does. */
class SheetChoice(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val value: String? = null,
    val onClick: () -> Unit,
)

/**
 * A page's More as a sheet of grouped choices (docs/design.md): a header saying what it's about (a picture,
 * the name and one line of facts, with Close), then each group under its heading, its choices together on one
 * rounded panel, each with a tinted mark, its name, its value and a chevron. Choosing closes the sheet first
 * (unless [onChoose] says otherwise).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupedSheet(
    title: String,
    onDismiss: () -> Unit,
    groups: List<Pair<String, List<SheetChoice>>>,
    picture: String? = null,
    facts: String? = null,
    onChoose: () -> Unit = onDismiss,
) {
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fadingScroll().padding(bottom = 24.dp)) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                if (picture != null) coil3.compose.AsyncImage(
                    picture, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(width = 44.dp, height = 66.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)),
                )
                Column(Modifier.weight(1f).padding(start = if (picture != null) 14.dp else 0.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    facts?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                androidx.compose.material3.IconButton(onClick = onDismiss) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Close, org.jetbrains.compose.resources.stringResource(dev.nitrate.mobile.ui.res.Res.string.close))
                }
            }
            groups.forEach { (heading, choices) ->
                Text(
                    heading.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, end = 20.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
                )
                Column(
                    Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f)),
                ) {
                    choices.forEachIndexed { i, choice ->
                        if (i > 0) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 62.dp), color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.06f))
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().pressable({ onChoose(); choice.onClick() }).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.size(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(accentColor().copy(alpha = 0.18f)),
                                androidx.compose.ui.Alignment.Center,
                            ) { androidx.compose.material3.Icon(choice.icon, null, tint = accentTextColor(), modifier = Modifier.size(20.dp)) }
                            Text(choice.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 14.dp))
                            choice.value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = 160.dp)) }
                            androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp).size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
