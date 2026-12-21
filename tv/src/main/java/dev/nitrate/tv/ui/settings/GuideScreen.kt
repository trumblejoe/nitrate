package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.nitrate.core.help.GuideSection
import dev.nitrate.core.help.PlaybackGuide
import dev.nitrate.tv.R

/**
 * Settings → Tools → Checking how things play: the guide to Nitrate's playback tools
 * ([PlaybackGuide]), one part per card so ▲▼ moves through it a part at a time.
 */
@Composable
fun GuideScreen(admin: Boolean, onOpen: (dev.nitrate.core.settings.SettingsPlace) -> Unit = {}) {
    val first = remember { FocusRequester() }
    val sections = remember(admin) { PlaybackGuide.sectionsFor(tv = true, admin = admin) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                Text(stringResource(R.string.guide_screen_title), style = MaterialTheme.typography.headlineMedium)
            }
        }
        items(sections, key = { it.id }) { s ->
            GuideCard(s, if (s == sections.first()) Modifier.focusRequester(first) else Modifier, onOpen)
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun GuideCard(s: GuideSection, modifier: Modifier, onOpen: (dev.nitrate.core.settings.SettingsPlace) -> Unit) {
    // A part about a check or setting opens it; the parts about the player and a title's page only read.
    val opens = s.opens?.takeIf { it != dev.nitrate.core.settings.SettingsPlace.PHONE_CHECK } // the phone's own check
    Surface(
        onClick = { opens?.let(onOpen) },
        modifier = modifier.fillMaxWidth(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(s.title.text(), style = MaterialTheme.typography.titleLarge)
            Text(s.intro.text(), style = MaterialTheme.typography.bodyLarge)
            s.steps.forEachIndexed { i, step ->
                Row {
                    Text("${i + 1}.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(32.dp))
                    Text(step.text(), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
            }
            s.tips.forEach { tip -> Text(tip.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            opens?.let { Text(stringResource(R.string.guide_screen_opens, it.path.text()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
