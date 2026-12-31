package dev.raven.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import dev.raven.android.AppContainer
import dev.raven.android.words.text
import dev.raven.core.pages.DisplayPrefs
import kotlinx.coroutines.flow.flowOf

/** The signed-in user's display preferences (synced with their other devices). */
val LocalDisplayPrefs = compositionLocalOf { DisplayPrefs() }

/** Where the user stands in each show they watch with a group, by series id (empty without any). */
val LocalGroupStandings = compositionLocalOf { emptyMap<String, dev.raven.core.partners.KeepUp>() }

/** The user's watch groups and invites (null: none known, or no watch partners). */
/** Cards drawn in the Watching together row (its invites and start card say so on the card); false everywhere else. */
val LocalInTogetherRow = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Cards drawn in a row whose started titles say "In progress" (core `ContinueAndNext.marks`); false everywhere else. */
val LocalInProgressLabels = androidx.compose.runtime.staticCompositionLocalOf { false }

/** "In progress" on a started title, in a row that labels them ([LocalInProgressLabels]); else nothing. */
@Composable
fun InProgressLabel(item: dev.raven.core.model.MediaItem, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, style: androidx.compose.ui.text.TextStyle = androidx.tv.material3.MaterialTheme.typography.labelMedium) {
    if (!LocalInProgressLabels.current || !dev.raven.core.rows.ContinueAndNext.started(item)) return
    val scheme = androidx.tv.material3.MaterialTheme.colorScheme
    androidx.tv.material3.Text(
        dev.raven.core.rows.ContinueAndNext.IN_PROGRESS.text(), style = style, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = scheme.onPrimary, maxLines = 1, softWrap = false,
        modifier = modifier.background(scheme.primary, dev.raven.tv.ui.theme.pillShape()).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

val LocalPartnersInfo = compositionLocalOf<dev.raven.core.partners.PartnersInfo?> { null }

/** Where the user stands with the group (or an invite), only for a card of the Watching together row ([dev.raven.core.partners.TogetherRow.cardLine]); elsewhere nothing. [people] false: without where each of the group is, said beside their names. */
@Composable
fun groupStanding(item: dev.raven.core.model.MediaItem, inTogetherRow: Boolean = LocalInTogetherRow.current, people: Boolean = true): dev.raven.core.partners.Standing? =
    dev.raven.core.partners.TogetherRow.cardLine(item, LocalPartnersInfo.current, LocalGroupStandings.current, inTogetherRow, people)

@Composable
fun ProvideDisplayPrefs(container: AppContainer, userId: String?, content: @Composable () -> Unit) {
    val flow = remember(userId) { userId?.let { container.displaySettings.prefs(it) } ?: flowOf(DisplayPrefs()) }
    val prefs by flow.collectAsState(DisplayPrefs())
    // Text size: larger words (layouts keep their size; TV screens are laid out for a fixed width).
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaled = if (prefs.textShown.tvText != 1f) androidx.compose.ui.unit.Density(density.density, density.fontScale * prefs.textShown.tvText) else density
    val standings by container.groupStandings.collectAsState()
    val partners by container.partners.collectAsState()
    // Which keyboard: this device's choice, signed in or not.
    val playback by container.playbackSettings.settings.collectAsState(null)
    CompositionLocalProvider(dev.raven.tv.ui.keyboard.LocalSystemKeyboard provides (playback?.systemKeyboard == true), LocalDisplayPrefs provides prefs, LocalGroupStandings provides standings, LocalPartnersInfo provides partners, androidx.compose.ui.platform.LocalDensity provides scaled) { content() }
}
