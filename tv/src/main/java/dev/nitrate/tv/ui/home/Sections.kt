package dev.nitrate.tv.ui.home

import dev.nitrate.tv.ui.library.enterPage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.nitrate.android.words.text
import kotlinx.coroutines.launch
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
import androidx.compose.ui.graphics.graphicsLayer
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
    val preview: dev.nitrate.core.pages.MenuPreview.Pool = dev.nitrate.core.pages.MenuPreview.Pool(),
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

    /**
     * The Top bar's own stop for the page says its section and changes it (OK lists them), so the page
     * draws no switcher: nothing under a bar in view, the quiet [SectionLabel] where the bar fades in
     * ([barHides]) and is away.
     */
    internal var inBar by mutableStateOf(false)
    internal var barHides by mutableStateOf(false)
    /** Whether the bar is on screen now (Fade in: only while it's in use). */
    internal var barShown by mutableStateOf(true)
    /** The bar is always there and names the page, so the page keeps no line of its own for it. */
    internal val namedByBar: Boolean get() = inBar && !barHides

    /** Whether the page shows its [SectionSwitcher] (more than one section). */
    internal var hasSwitcher = false
    /** Whether the switcher has focus now. */
    internal var switcherFocused = false
    /** The switcher takes focus only when sent there (▲ off the page's top), never as the page is entered. */
    internal var armed by mutableStateOf(false)
    /** Asks for the switcher's focus: [wanted] counts the asks, [served] those a switcher has taken. */
    internal var wanted by mutableIntStateOf(0)
    internal var served = 0
    /** The page's own focus (its content), for ▼ from the switcher where nothing below takes it by itself (full art). */
    internal var pageFocus: androidx.compose.ui.focus.FocusRequester? = null

    /**
     * ▲ off the page's top: to the switcher first, when there is one and it hasn't focus already
     * (from it, ▲ goes on to the menu or the account corner). Says whether it went.
     */
    fun toSwitcher(): Boolean {
        if (!hasSwitcher || switcherFocused || passing) return false
        armed = true
        wanted++
        return true
    }

    /** Set while [pastSwitcher] asks for the menu. */
    private var passing = false

    /**
     * ▲ from what sits beside the switcher (a library's Sort & filter): straight on to the menu (or
     * the account corner) through [reachMenu] ([LocalMenuEdge]); the switcher is ◀ from there.
     */
    fun pastSwitcher(reachMenu: (androidx.compose.ui.input.key.Key) -> Boolean): Boolean {
        passing = true
        return try { reachMenu(androidx.compose.ui.input.key.Key.DirectionUp) } finally { passing = false }
    }
}

val LocalSectionHost = staticCompositionLocalOf<SectionHost?> { null }

/** Tells the menu around the page its [sections], the one showing ([current]) and how to switch ([onSelect]). */
@Composable
fun ReportSections(sections: List<PageSection>, current: String?, onSelect: (String) -> Unit, pageFocus: androidx.compose.ui.focus.FocusRequester? = null) {
    val host = LocalSectionHost.current ?: return
    SideEffect { host.sections = sections; host.current = current; host.onSelect = onSelect; host.pageFocus = pageFocus }
    DisposableEffect(host) { onDispose { host.sections = emptyList(); host.current = null; host.onSelect = {}; host.pageFocus = null } }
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
 * a page with more than one section shows [SectionSwitcher] instead.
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

/**
 * Where you are, and the way to another section, at the page's top left: as [SectionLabel] ("FILMS
 * /  RECOMMENDED"), with a mark that it opens. Reached with ▲ from the page's top (the menu around the
 * page sends focus here first, [SectionHost.toSwitcher]); ◀▶ step through the sections, focus staying
 * here; OK opens the list beside it; ▲ goes on to the menu. Never takes focus as the page opens. With
 * one section it's the plain label. [onStep] switches keeping focus here; [onSelect] (from the list)
 * switches and sends focus into the page.
 */
@Composable
fun SectionSwitcher(
    name: String,
    sections: List<PageSection>,
    current: PageSection,
    onStep: (String) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** The section's name when it's the page's own (Home itself: none shown). */
    sectionName: String? = current.label.text(),
) {
    val host = LocalSectionHost.current
    if (host?.inBar == true) {
        // The bar has it. One that fades in leaves the page's name here while it's away (kept in place, so nothing moves).
        if (host.barHides) SectionLabel(name, sectionName, modifier.graphicsLayer { alpha = if (host.barShown) 0f else 1f })
        // Only a little room under a bar that stays, so what follows doesn't touch it.
        else androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
        return
    }
    if (sections.size < 2) { SectionLabel(name, null, modifier); return }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var listOpen by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Drawn again with focus on it (a section stepped to, a page going from loading to its rows): the
    // next one drawn takes focus on (removing a focused node gives up its focus just before).
    val lostJustNow = remember { booleanArrayOf(false) }
    // A section chosen from the list: focus goes into the page instead (the list's window leaves this one focused meanwhile).
    val choseFromList = remember { booleanArrayOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    DisposableEffect(host) {
        host?.hasSwitcher = true
        onDispose {
            host?.hasSwitcher = false
            host?.switcherFocused = false
            if (host != null && !choseFromList[0] && (focused || lostJustNow[0])) { host.armed = true; host.wanted++ }
        }
    }
    // Sent here (▲ off the page's top, or a step to the next section drawing this again): take focus.
    val wanted = host?.wanted ?: 0
    LaunchedEffect(wanted) {
        if (host == null || wanted <= host.served) return@LaunchedEffect
        host.served = wanted
        repeat(20) {
            host.armed = true
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            kotlinx.coroutines.delay(32)
        }
    }
    val index = sections.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
    fun step(by: Int): Boolean {
        val next = sections.getOrNull(index + by) ?: return false
        host?.let { it.armed = true; it.wanted++ }
        onStep(next.id)
        return true
    }
    val reachMenu = LocalMenuEdge.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // ▼ where nothing below takes focus by itself (full art): the switcher steps aside and the page takes it.
    // Also where focus lands here without being sent (handed back as the list closes after a choice).
    fun intoPage() {
        val page = host?.pageFocus ?: return
        host.armed = false
        scope.launch {
            androidx.compose.runtime.withFrameNanos { }
            if (host.switcherFocused) focusManager.clearFocus(force = true)
            repeat(20) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { page.enterPage() }.getOrDefault(false) && !host.switcherFocused) return@launch
            }
        }
    }
    val accent = MaterialTheme.colorScheme.secondary
    val scheme = MaterialTheme.colorScheme
    val pill = dev.nitrate.tv.ui.theme.pillShape()
    val outlined = dev.nitrate.showviews.look.cardMark(dev.nitrate.tv.ui.theme.LocalThemeTokens.current).restFrameWidth > 0.dp
    val changeLabel = androidx.compose.ui.res.stringResource(dev.nitrate.tv.R.string.section_switcher_change)
    val spoken = listOfNotNull(name, sectionName).joinToString(", ")
    androidx.tv.material3.Surface(
        onClick = { listOpen = true },
        // The words line up with a plain label's: the pill's own padding sits outside them.
        modifier = modifier.offset(x = (-10).dp, y = (-5).dp)
            .onGloballyPositionedBounds { anchor = it }
            .focusRequester(focus)
            .focusProperties { canFocus = host == null || host.armed }
            .onFocusChanged { f ->
                val had = focused
                focused = f.isFocused
                host?.switcherFocused = f.isFocused
                if (f.isFocused && !had && host != null && !host.armed) intoPage()
                // Focus moved on: no longer reachable except by ▲ again. Decided a frame later, since a
                // switcher being removed (and drawn again) loses focus first.
                if (had && !f.isFocused && host != null) {
                    lostJustNow[0] = true
                    scope.launch {
                        androidx.compose.runtime.withFrameNanos { }
                        lostJustNow[0] = false
                        if (!host.switcherFocused && host.wanted <= host.served) host.armed = false
                    }
                }
            }
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    // ▲ goes on to the menu (or the account corner), never sideways to the bar's buttons, which sit a little higher.
                    androidx.compose.ui.input.key.Key.DirectionUp -> { reachMenu(e.key); true }
                    androidx.compose.ui.input.key.Key.DirectionLeft -> step(-1)
                    androidx.compose.ui.input.key.Key.DirectionRight -> step(1)
                    androidx.compose.ui.input.key.Key.DirectionDown -> {
                        if (!focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)) { host?.armed = false; intoPage() }
                        true
                    }
                    else -> false
                }
            }
            .semantics {
                contentDescription = spoken
                onClick(changeLabel) { listOpen = true; true }
            },
        // The theme's pill, and focused as the theme's buttons are: its ink, or its focus colour where its
        // mark fills (Signal, Drench, Poster board). Words at rest stay white (they sit over artwork);
        // themes whose buttons are always outlined (Poster board) keep their line.
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(pill),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, contentColor = Color.White,
            focusedContainerColor = scheme.inverseSurface, focusedContentColor = scheme.inverseOnSurface,
            pressedContainerColor = scheme.inverseSurface.copy(alpha = 0.8f), pressedContentColor = scheme.inverseOnSurface,
        ),
        border = if (outlined) androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, scheme.border), shape = pill),
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, scheme.onSurface), shape = pill),
        ) else androidx.tv.material3.ClickableSurfaceDefaults.border(),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            Modifier.clearAndSetSemantics { }.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val ink = androidx.tv.material3.LocalContentColor.current
            Box(Modifier.width(3.dp).height(18.dp).background(if (focused) ink else accent, RoundedCornerShape(2.dp)))
            Text(name.uppercase(), style = LabelStyle(), color = ink)
            if (sectionName != null) Text("/  " + sectionName.uppercase(), style = LabelStyle(), color = ink.copy(alpha = if (focused) 0.75f else 0.62f))
            androidx.tv.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = null,
                tint = ink.copy(alpha = 0.8f), modifier = Modifier.size(18.dp),
            )
        }
    }
    if (listOpen) SectionList(
        name, sections.map { it.id to it.label.text() }, current.id, anchor, onDismiss = { listOpen = false },
        // Chosen here, focus goes into the page (not back to the switcher as the list closes).
        onChoose = { id -> listOpen = false; if (id != current.id) { choseFromList[0] = true; host?.armed = false; onSelect(id) } },
    )
}

/** A page's sections (id to name) listed beside where they were asked for ([anchor]): the one showing ticked and focused. */
@Composable
internal fun SectionList(
    name: String, sections: List<Pair<String, String>>, current: String?, anchor: androidx.compose.ui.geometry.Rect?,
    onDismiss: () -> Unit, onChoose: (String) -> Unit,
) = dev.nitrate.tv.ui.lists.ChoicesPanel(anchor, onDismiss = onDismiss, width = 380) {
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    val index = sections.indexOfFirst { it.first == current }.coerceAtLeast(0)
    Column(
        Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, bottom = 6.dp))
        sections.forEachIndexed { i, (id, label) ->
            val on = id == current
            androidx.tv.material3.ListItem(
                selected = on,
                onClick = { onChoose(id) },
                headlineContent = { Text(label) },
                trailingContent = if (on) ({ androidx.tv.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }) else null,
                modifier = if (i == index) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
    LaunchedEffect(Unit) { repeat(20) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
}

internal fun Modifier.onGloballyPositionedBounds(onBounds: (androidx.compose.ui.geometry.Rect) -> Unit): Modifier =
    this.then(Modifier.onGloballyPositioned { onBounds(it.boundsInWindow()) })

@Composable
private fun LabelStyle() = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)

/**
 * The sections the rail and the dial show under [entry]: the open page's always (when
 * it has more than one), every page's only with "Show every library's sections" (core
 * `PageSections.shownInMenu`).
 */
fun menuSections(entry: NavEntry, prefs: dev.nitrate.core.pages.DisplayPrefs): List<NavSection> =
    entry.sections.takeIf { dev.nitrate.core.pages.PageSections.shownInMenu(prefs, entry.selected, it.size) }.orEmpty()
