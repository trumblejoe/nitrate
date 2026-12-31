package dev.raven.mobile.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.raven.android.AppContainer
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.details.DetailsPageKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.rows.MediaRow
import dev.raven.mobile.platform.PlatformBackHandler
import dev.raven.mobile.platform.windowSizeDp
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.customize_page_picture
import dev.raven.mobile.ui.res.customize_you_changed
import dev.raven.mobile.ui.res.customize_you_chose
import dev.raven.mobile.ui.res.style_undo
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.stringResource

/** Each page of the Customize sheet; [under] is where Back goes. */
enum class CustomizePlace {
    MAIN, STYLE, COLORS, LAYOUT, ROWS, ROWS_FINE, INFORMATION, INFORMATION_FINE, ATMOSPHERE, CHANGES,
    /** This page alone: how Home opens, its rows and one of them, a full list's own view, or what's written about its titles. */
    HOME_OPENS, PAGE_ROWS, ROW, LIST, PAGE_INFORMATION, PAGE_INFORMATION_FINE,
    /** On a film's, show's, season's or episode's page. */
    TITLE, TITLE_FINE,
    /** Help me choose: the questions one at a time over everything, then the look they make. */
    GUIDE;

    val under: CustomizePlace? get() = when (this) {
        MAIN, TITLE -> null
        TITLE_FINE -> TITLE
        ROW -> PAGE_ROWS
        ROWS_FINE -> ROWS
        INFORMATION_FINE -> INFORMATION
        PAGE_INFORMATION_FINE -> PAGE_INFORMATION
        else -> MAIN
    }
}

/** What Customize was opened on: a page of rows ([panel], maybe one [row] of it), a library's full list ([list]) or a title's page ([titlePage]), at [start]. */
class CustomizeRequest(val row: MediaRow?, val panel: PagePanel?, val list: ListPanel?, val titlePage: DetailsPageKind?, val start: CustomizePlace, val onClosed: () -> Unit) {
    val title: String get() = list?.title ?: panel?.title.orEmpty()

    /** The page what's set for it alone is kept under; null on a title's page. */
    val owner: String? get() = list?.let { dev.raven.core.pages.PageKeys.library(it.libraryId) } ?: panel?.let { dev.raven.core.pages.PageLooks.ownerOf(it.vm.pageKey) }
}

/** One change made in Customize: what it was called ([picked]: one of several, rather than something switched or moved), where it was made, and what was stored before and after, for Undo. */
class CustomizeStep(val place: CustomizePlace, val name: String, val detail: String?, val picked: Boolean, val before: Map<String, String>, val after: Map<String, String>)

/**
 * Customize, open over any page: which of its pages is showing, and each change made since it opened. A change is
 * saved at once ([choose]); Undo takes back the last one, then the one before it.
 */
class CustomizeState(private val container: AppContainer) {
    var request by mutableStateOf<CustomizeRequest?>(null)
        private set
    /** The pages gone through, the last one showing. */
    var path by mutableStateOf(listOf(CustomizePlace.MAIN))
        private set
    /** The row being looked at, outlined on the page. */
    var row by mutableStateOf<MediaRow?>(null)
    /** Help me choose, while it's open. */
    var guide by mutableStateOf<LookGuide?>(null)
        private set
    /** Settings the page is shown with, not saved: Help me choose's result. */
    var trying by mutableStateOf<DisplayPrefs?>(null)
    /** The result is saved: [trying] goes once the page has it. */
    var settling by mutableStateOf(false)
    val steps = mutableStateListOf<CustomizeStep>()
    private val saving = Mutex()

    val place: CustomizePlace get() = path.last()

    fun open(r: CustomizeRequest) {
        steps.clear()
        row = r.row
        path = generateSequence(r.start) { it.under }.toList().reversed()
        guide = if (r.start == CustomizePlace.GUIDE) LookGuide() else null
        trying = null
        request = r
    }

    fun close(r: CustomizeRequest? = request) {
        if (r == null || request !== r) return
        if (guide != null) untry()
        guide = null
        request = null
        row = null
        r.onClosed()
    }

    fun go(place: CustomizePlace) {
        if (place == CustomizePlace.GUIDE) guide = LookGuide()
        path = path + place
    }

    /** The page as it's saved. */
    fun untry() {
        trying = null
        request?.panel?.vm?.tryEveryRow(null)
    }

    /** Out of Help me choose, to the first page; [saved]: its look was, so the page keeps showing it until it's read back. */
    fun leaveGuide(saved: Boolean = false) {
        if (saved) { settling = true; request?.panel?.vm?.settleTried() } else untry()
        guide = null
        path = listOf(CustomizePlace.MAIN)
    }

    fun back() {
        guide?.let { if (!it.back()) leaveGuide(); return }
        if (path.size < 2) return close()
        if (place == CustomizePlace.ROW) row = null
        path = path.dropLast(1)
    }

    /** Saves [change] at once, called [name] beside the page's picture, with what's needed to undo it. */
    fun choose(name: String, detail: String? = null, picked: Boolean = true, change: suspend DisplaySettingsStore.(userId: String) -> Unit) {
        val user = container.server.userId ?: return
        val at = place
        container.saveScope.launch {
            saving.withLock {
                val store = container.displaySettings
                val before = store.export(user)
                store.change(user)
                val after = store.export(user)
                if (after != before) steps += CustomizeStep(at, name, detail, picked, before, after)
            }
        }
    }

    fun undo() {
        val user = container.server.userId ?: return
        container.saveScope.launch {
            saving.withLock {
                val last = steps.removeLastOrNull() ?: return@withLock
                container.displaySettings.putBack(user, last.before, last.after)
            }
        }
    }
}

/** Customize for the page showing; null where nothing can be customized (outside [CustomizeStage]). */
val LocalCustomize = staticCompositionLocalOf<CustomizeState?> { null }

/** Asked for from elsewhere (Settings, its search): Home opens Customize at this place once it's showing. */
object CustomizeAsk {
    val place = kotlinx.coroutines.flow.MutableStateFlow<CustomizePlace?>(null)

    fun open(actions: AppActions, at: CustomizePlace) {
        place.value = at
        RemoteTabs.ask.value = RemoteTabs.Ask(search = false)
        actions.nav.popBackStack(MainRoute, inclusive = false)
    }

    /** A title's page about to open, by its id, and where Customize opens on it. */
    val title = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, CustomizePlace>?>(null)

    /** Opens a film's (else a show's) page with Customize over it, at [at]; without a title to show, over Home. */
    fun openTitle(actions: AppActions, at: CustomizePlace) {
        actions.container.saveScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val item = kotlinx.coroutines.withTimeoutOrNull(4_000) { dev.raven.android.titleToCustomize(actions.container) } ?: return@launch open(actions, at)
            title.value = item.id to at
            actions.nav.openDetails(DetailsRoute(item.id))
        }
    }
}

/** Where the page's picture, the words about it and the sheet go, in a window of [window]. */
private class StagePlaces(window: DpSize, statusBar: Dp) {
    /** A wide window has the sheet down its right side, the words under the picture. */
    val side = window.width >= 600.dp
    val panel = minOf(380.dp, window.width * 0.46f)
    private val room = if (side) window.width - panel - EDGE * 2 else window.width
    val top = statusBar + (if (side) EDGE else 10.dp)
    val scale: Float = if (side) minOf(room / window.width, (window.height - top - 170.dp) / window.height).coerceAtLeast(0.2f)
    else ((window.height * 0.455f - top) / window.height).coerceAtLeast(0.2f)
    val picture = DpSize(window.width * scale, window.height * scale)
    val left = if (side) EDGE + (room - picture.width) / 2 else 20.dp
    val sheetTop = if (side) 0.dp else top + picture.height + 22.dp

    companion object { val EDGE = 24.dp }
}

/**
 * The app, with Customize over it: while that's open the page itself is drawn small, whole, and shows each change as
 * it's made (nothing on it can be pressed); beside it what was chosen, with Undo; under it the sheet of choices
 * ([CustomizePages]), or down the right side of a wide window.
 */
@Composable
fun CustomizeStage(actions: AppActions, content: @Composable () -> Unit) {
    val state = remember(actions.container) { CustomizeState(actions.container) }
    val request = state.request
    // Kept while the sheet goes away.
    var last by remember { mutableStateOf<CustomizeRequest?>(null) }
    LaunchedEffect(request) { if (request != null) last = request }
    val open by animateFloatAsState(if (request != null) 1f else 0f, tween(300), label = "customize")
    val showing = request ?: last?.takeIf { open > 0f }
    val window = windowSizeDp()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val places = remember(window, statusBar) { StagePlaces(window, statusBar) }
    // The sheet is always dark: whether the pages are is said before it.
    val lightPages = MaterialTheme.colorScheme.background.luminance() >= 0.5f
    val picture = stringResource(Res.string.customize_page_picture)
    val saved = LocalDisplayPrefs.current
    LaunchedEffect(saved, state.settling) {
        if (!state.settling) return@LaunchedEffect
        if (saved != state.trying) kotlinx.coroutines.delay(2_000)
        state.trying = null
        state.settling = false
    }
    val asking = state.guide?.at != null
    CompositionLocalProvider(LocalCustomize provides state) {
        Box(Modifier.fillMaxSize().then(if (showing != null) Modifier.background(BEHIND) else Modifier)) {
            Box(
                Modifier.fillMaxSize().then(
                    if (showing == null) Modifier else Modifier
                        .graphicsLayer {
                            val s = 1f + (places.scale - 1f) * open
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = places.left.toPx() * open
                            translationY = places.top.toPx() * open
                            shape = RoundedCornerShape(CORNER / places.scale * open)
                            clip = true
                        }
                        // A picture of the page: nothing on it to press, focus or read out.
                        .clearAndSetSemantics { contentDescription = picture }
                        .focusProperties { onEnter = { cancelFocusChange() } }.focusGroup(),
                ),
            ) { Tried(state.trying, saved, content) }
            if (showing != null) {
                PlatformBackHandler(enabled = request != null) { state.back() }
                // Over everything but the sheet: a tap on the page does nothing.
                Box(Modifier.fillMaxSize().pointerInput(Unit) {})
                Box(
                    Modifier.offset(places.left, places.top).size(places.picture).graphicsLayer { alpha = open }
                        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(CORNER)),
                )
                if (!asking) AlwaysDark {
                    Words(
                        state, showing,
                        if (places.side) Modifier.offset(places.left, places.top + places.picture.height + 16.dp).width(places.picture.width)
                        else Modifier.offset(places.left + places.picture.width + 18.dp, places.top).width(window.width - places.left - places.picture.width - 36.dp).height(places.picture.height),
                        places.side, open,
                    )
                }
                // Down from (or beside) the picture; what fills it is the page's own.
                val shape = if (places.side) RoundedCornerShape(topStart = glassCorner(), bottomStart = glassCorner()) else RoundedCornerShape(topStart = glassCorner(), topEnd = glassCorner())
                if (!asking) Box(
                    (if (places.side) Modifier.align(Alignment.TopEnd).width(places.panel).height(window.height) else Modifier.align(Alignment.TopStart).padding(top = sheetTop(state, places, statusBar)))
                        .graphicsLayer { if (places.side) translationX = size.width * (1f - open) else translationY = size.height * (1f - open) }
                        .then(if (places.side) Modifier else Modifier.fillMaxSize())
                        .darkGlass(shape, solid = true),
                ) { OnGlass { CompositionLocalProvider(LocalContentColor provides GlassTitle) { CustomizePages(state, showing, actions, lightPages, covers = !places.side && state.place in COVERING, if (places.side) statusBar else 0.dp) } } }
                if (asking) state.guide?.let { guide -> Box(Modifier.fillMaxSize().graphicsLayer { alpha = open }.background(BEHIND)) { AlwaysDark { GuideQuestion(guide, rememberHomeSample(actions, showing.panel?.vm), actions, saved) { state.back() } } } }
            }
        }
    }
}

/** [content] with [tried] settings where there are some, else as it is; always built the same way, so the page keeps its place. */
@Composable
private fun Tried(tried: DisplayPrefs?, saved: DisplayPrefs, content: @Composable () -> Unit) {
    val ink = LocalContentColor.current
    CompositionLocalProvider(LocalDisplayPrefs provides (tried ?: saved)) {
        RavenTheme {
            CompositionLocalProvider(LocalContentColor provides if (tried == null) ink else MaterialTheme.colorScheme.onBackground) {
                Box(if (tried == null) Modifier else Modifier.background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
    }
}

/** Lists, not looks: there the sheet covers the picture. */
private val COVERING = setOf(CustomizePlace.CHANGES, CustomizePlace.PAGE_ROWS)

private fun sheetTop(state: CustomizeState, places: StagePlaces, statusBar: Dp): Dp = if (state.place in COVERING) statusBar + 10.dp else places.sheetTop

/** Beside the picture: what was just chosen here, else what this page of Customize is about; Undo while there's something to undo. */
@Composable
private fun Words(state: CustomizeState, request: CustomizeRequest, modifier: Modifier, under: Boolean, open: Float) {
    // Help me choose saves nothing before its end: nothing of it to undo.
    val step = state.steps.lastOrNull()?.takeIf { state.guide == null }
    // On the first page, the last thing chosen anywhere; on the others, only what was chosen there.
    val said = step?.takeIf { state.path.size == 1 || it.place == state.place }
    val (kicker, title, about) = said?.let { Triple(stringResource(if (it.picked) Res.string.customize_you_chose else Res.string.customize_you_changed), it.name, it.detail) } ?: placeWords(state, request)
    Column(
        modifier.graphicsLayer { alpha = open }, verticalArrangement = if (under) Arrangement.Top else Arrangement.Center,
    ) {
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(kicker, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (about != null) Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (under) 2 else 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        // Covered by the sheet, it's in the sheet's own heading.
        if (step != null && (under || state.place !in COVERING)) OutlinedButton(onClick = { state.undo() }, Modifier.padding(top = 10.dp)) { Text(stringResource(Res.string.style_undo)) }
    }
}

/**
 * Opens Customize over the page while this is composed: on the page ([panel]), one [row] of it, a library's full
 * list ([list]), or a title's page ([titlePage]); [onDismiss] once it's closed.
 */
@Composable
fun CustomizeSheet(row: MediaRow?, panel: PagePanel?, onDismiss: () -> Unit, list: ListPanel? = null, start: CustomizePlace = if (row != null) CustomizePlace.ROW else if (list != null) CustomizePlace.LIST else CustomizePlace.MAIN, titlePage: DetailsPageKind? = null) {
    val state = LocalCustomize.current ?: return
    DisposableEffect(state) {
        val request = CustomizeRequest(row, panel, list, titlePage, start, onDismiss)
        state.open(request)
        onDispose { state.close(request) }
    }
}

/** What's behind the small page. */
private val BEHIND = Color(0xFF05070C)

private val CORNER = 18.dp

/** Brings the row being customized into the small picture: a page's [rows] are always the last items of its [list]. */
@Composable
internal fun FollowCustomizedRow(list: androidx.compose.foundation.lazy.LazyListState, rows: List<dev.raven.core.rows.MediaRow>) {
    val key = LocalCustomize.current?.row?.key ?: return
    // Clear of the page's own bar.
    val bar = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.roundToPx() }
    LaunchedEffect(key) {
        val at = rows.indexOfFirst { it.key == key }
        if (at >= 0) list.animateScrollToItem((list.layoutInfo.totalItemsCount - rows.size + at).coerceAtLeast(0), -bar)
    }
}
