package dev.nitrate.tv.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.pages.PageSection

/** One section under a stop in the menu (a library's Recommended, All…; Home's pinned pages). */
data class NavSection(
    val id: String,
    val label: String,
    val selected: Boolean = false,
    /** A short count when one is known without asking the server ("14 rows"), for the pop-up's tiles. */
    val detail: String? = null,
    /** A few titles from inside it, from what was last loaded (the overlay's preview row); empty when none are known. */
    val preview: List<dev.nitrate.core.model.MediaItem> = emptyList(),
    val onClick: () -> Unit,
)

/**
 * The open page's sections, told to the menu around it ([MainMenu]) by the page through
 * [ReportSections]: which there are, which one shows, and how to switch in place.
 */
@Stable
class SectionHost {
    var sections by mutableStateOf<List<PageSection>>(emptyList())
    var current by mutableStateOf<String?>(null)
    var onSelect: (String) -> Unit = {}
}

val LocalSectionHost = staticCompositionLocalOf<SectionHost?> { null }

/** Tells the menu around the page its [sections], the one showing ([current]) and how to switch ([onSelect]). */
@Composable
fun ReportSections(sections: List<PageSection>, current: String?, onSelect: (String) -> Unit) {
    val host = LocalSectionHost.current ?: return
    SideEffect { host.sections = sections; host.current = current; host.onSelect = onSelect }
    DisposableEffect(host) { onDispose { host.sections = emptyList(); host.current = null; host.onSelect = {} } }
}

/**
 * A section chosen in the menu for a page that isn't open: the page opens on it. Held by the nav
 * host; the page takes it once ([take]) as it opens, and again whenever [version] changes (Home
 * stays in the back stack, so it's already open when one of its sections is chosen from elsewhere).
 */
class StartSection {
    private var stop: String? = null
    private var id: String? = null
    var version by mutableIntStateOf(0)
        private set

    fun set(stopId: String, sectionId: String) { stop = stopId; id = sectionId; version++ }

    /** The section waiting for [stopId], once; null when none is. */
    fun take(stopId: String): String? = if (stop == stopId) id.also { stop = null; id = null } else null
}

val LocalStartSection = staticCompositionLocalOf { StartSection() }

/**
 * Where you are, quietly, at the page's top left: the page's name in small capitals, the section
 * after it ("FILMS  /  RECOMMENDED"), a short readout under them when there is one. Never focusable:
 * sections are changed from the menu (or the Channel keys), not here.
 */
@Composable
fun SectionLabel(name: String, section: String?, modifier: Modifier = Modifier, readout: String? = null, tint: Color? = null) {
    val accent = tint ?: MaterialTheme.colorScheme.secondary
    Column(
        modifier.clearAndSetSemantics { contentDescription = listOfNotNull(name, section).joinToString(", ") },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(3.dp).height(18.dp).background(accent, RoundedCornerShape(2.dp)))
            Text(name.uppercase(), style = LabelStyle(), color = Color.White)
            if (section != null) Text("/  " + section.uppercase(), style = LabelStyle(), color = Color.White.copy(alpha = 0.62f))
        }
        if (readout != null) Text(
            readout, modifier = Modifier.padding(start = 13.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = Color.White.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun LabelStyle() = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)

/**
 * The section's name shown large for a moment after it changes (the Channel keys, the menu), then
 * gone, leaving the small [SectionLabel]: about the three seconds a glance takes. Not when the page
 * first opens on it.
 */
@Composable
fun SectionFlash(sectionId: String?, label: String?, index: Int, count: Int, modifier: Modifier = Modifier) {
    var seen by remember { mutableStateOf(sectionId) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(sectionId) {
        if (sectionId == seen) return@LaunchedEffect
        seen = sectionId; showing = true
        kotlinx.coroutines.delay(1_400); showing = false
    }
    AnimatedVisibility(showing && label != null && count > 1, modifier, enter = fadeIn() + slideInVertically { -it / 4 }, exit = fadeOut()) {
        Column(
            Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).padding(horizontal = 26.dp, vertical = 16.dp)
                .clearAndSetSemantics { },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label.orEmpty(), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White)
            Text(
                "section ${index + 1} of $count", style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = Color.White.copy(alpha = 0.62f),
            )
        }
    }
}

/**
 * The sections the rail, the top bar and the dial show under [entry]: the open page's always (when
 * it has more than one), every page's only with "Show every library's sections" (core
 * `PageSections.shownInMenu`).
 */
fun menuSections(entry: NavEntry, prefs: dev.nitrate.core.pages.DisplayPrefs): List<NavSection> =
    entry.sections.takeIf { dev.nitrate.core.pages.PageSections.shownInMenu(prefs, entry.selected, it.size) }.orEmpty()

/** The current page's entry among [stops] (a group's member when it's in a group), with its sections showing, if any. */
fun currentWithSections(stops: List<NavEntry>, prefs: dev.nitrate.core.pages.DisplayPrefs): NavEntry? =
    stops.firstNotNullOfOrNull { e -> (if (e.children.isNotEmpty()) e.children.firstOrNull { it.selected } else e.takeIf { it.selected }) }
        ?.takeIf { menuSections(it, prefs).isNotEmpty() }
