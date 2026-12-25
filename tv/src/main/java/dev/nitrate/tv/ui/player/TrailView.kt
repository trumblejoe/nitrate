package dev.nitrate.tv.ui.player

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.playback.PlaybackTrail
import dev.nitrate.core.playback.Trail
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Amber for steps that turned out other than predicted. */
private val Differs = Color(0xFFFFB74D)

/**
 * A playback trail: picture and sound side by side, then subtitles and the refresh rate; each step
 * numbered with who made it, why, and in amber what was predicted when it turned out otherwise.
 */
@Composable
fun TrailView(trail: PlaybackTrail, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TrailSummary(trail)
        trail.pairs().forEach { TrailPair(it) }
    }
}

/** What is shown side by side: the picture and the sound, then the subtitles and the refresh rate. */
internal fun PlaybackTrail.pairs(): List<List<Trail>> = trails.chunked(2)

/** Whether every step went as predicted, in a line. */
@Composable
internal fun TrailSummary(trail: PlaybackTrail) {
    val differences = trail.differences
    Text(
        if (differences.isEmpty()) stringResource(R.string.trail_view_all_as_predicted) else pluralStringResource(R.plurals.trail_view_steps_differ, differences.size, differences.size),
        style = MaterialTheme.typography.bodyMedium,
        color = if (differences.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Differs,
    )
}

/** Side by side only where each column still has room for its words; else one under another. */
@Composable
internal fun TrailPair(pair: List<Trail>) {
    androidx.compose.foundation.layout.BoxWithConstraints {
        if (maxWidth >= 840.dp) Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            pair.forEach { t -> TrailColumn(t, Modifier.weight(1f)) }
            if (pair.size < 2) Column(Modifier.weight(1f)) {}
        } else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            pair.forEach { t -> TrailColumn(t, Modifier) }
        }
    }
}

@Composable
private fun TrailColumn(t: Trail, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 2.dp))
        t.steps.forEachIndexed { i, s ->
            Row {
                Text("${i + 1}. ${s.step.text()}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.what.text(), style = MaterialTheme.typography.bodyMedium, color = if (s.differs != null) Differs else MaterialTheme.colorScheme.onSurface)
                    Text(listOfNotNull(s.who.label.text(), s.why?.text()).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    s.differs?.let { Text(it.text().replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.labelMedium, color = Differs) }
                }
            }
        }
    }
}
