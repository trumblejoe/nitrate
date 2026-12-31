package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import dev.raven.android.AppContainer
import dev.raven.core.pages.AccentMode
import dev.raven.core.pages.facts
import dev.raven.core.pages.DisplayPrefs
import kotlinx.coroutines.flow.flowOf

/** The signed-in user's display preferences; every screen reads what to show from here. */
val LocalDisplayPrefs = compositionLocalOf { DisplayPrefs() }

/** Provides [LocalDisplayPrefs] for [userId] (re-read when the user changes). */
@Composable
fun ProvideDisplayPrefs(container: AppContainer, userId: String?, content: @Composable () -> Unit) {
    val flow = remember(userId) { userId?.let { container.displaySettings.prefs(it) } ?: flowOf(DisplayPrefs()) }
    val prefs by flow.collectAsState(DisplayPrefs())
    // Easy mode: everything a little bigger (touch targets too), text more so.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaled = if (prefs.easyMode) androidx.compose.ui.unit.Density(density.density * EASY_SCALE, density.fontScale * EASY_TEXT) else density
    // Watch groups and where the user stands: what a group's schedule locks is shown spoiler-free.
    val standings by container.groupStandings.collectAsState()
    val partners by container.partners.collectAsState()
    CompositionLocalProvider(
        LocalDisplayPrefs provides prefs, LocalGroupStandings provides standings, LocalPartnersInfo provides partners,
        androidx.compose.ui.platform.LocalDensity provides scaled,
    ) { content() }
}

/** [content] as [pageKey]'s page shows it: with the page's own information about its titles, where it has some (core `PageInformation`). */
@Composable
fun PageFacts(pageKey: String, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDisplayPrefs provides dev.raven.core.pages.PageInformation.forPage(LocalDisplayPrefs.current, pageKey)) { content() }

/** The fixed accent the user picked, or null to take it from artwork. */
val DisplayPrefs.fixedAccent: Color? get() = accent.argb?.let { Color(it) }

/** True when [AccentMode] follows artwork. */
val DisplayPrefs.tintFromArtwork: Boolean get() = accent == AccentMode.ARTWORK

/** Easy mode's sizes: everything ×1.1, text ×1.15 on top. */
private const val EASY_SCALE = 1.1f
private const val EASY_TEXT = 1.15f

/**
 * The facts line about [item] as What's shown has it (core `DisplayPrefs.facts`): every screen's, the
 * end time in this device's clock format; [ratings] false leaves both ratings out (a row's look).
 */
@Composable
internal fun factsOf(item: dev.raven.core.model.MediaItem, ratings: Boolean = true): List<String> {
    val prefs = LocalDisplayPrefs.current
    val now = dev.raven.android.nowMs()
    return prefs.facts(item, ratings) { left -> dev.raven.mobile.platform.formatTime(now + left) }.map { it.text() }
}
