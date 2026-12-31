package dev.raven.tv.ui.pages

import dev.raven.android.words.text
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.viewmodel.RowsViewModel
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageInformation
import dev.raven.core.pages.PageLooks
import dev.raven.core.pages.PageArrangement
import dev.raven.core.rows.MediaRow
import dev.raven.core.settings.SettingsPlace
import dev.raven.tv.ui.rows.ignoreHeldSelect
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.R

/** The app's container, for screens deep in a page that save settings (the Customize panel). */
val LocalTvContainer = staticCompositionLocalOf<AppContainer?> { null }

/** Opens a page of Settings from wherever something points to it (Customize, a details page's More); null where there is nowhere to go. */
val LocalOpenSettings = staticCompositionLocalOf<((dev.raven.core.settings.SettingsPlace) -> Unit)?> { null }

/** The rows of the page (or tab) showing, provided by whoever owns them, for the Customize panel. */
val LocalPageRows = compositionLocalOf<RowsViewModel?> { null }

/** The top-level page a page frame shows (its theme, background and layout go by it). */
val LocalLayoutPage = staticCompositionLocalOf<String?> { null }

/** Where the Customize panel opens from: the page frame ([dev.raven.tv.ui.home.ThemedPage]) holds it. */
val LocalCustomizeHost = staticCompositionLocalOf<CustomizeHost?> { null }

/** What Customize asks, one line each: the style, which sets them all, then each part of the look on its own. [shared]: the same on every page, title pages too. */
enum class CustomizeQuestion(val label: Int, val about: Int, val shared: Boolean = false) {
    STYLE(R.string.customize_style, R.string.customize_style_about, shared = true),
    COLORS(R.string.customize_colors, R.string.customize_colors_about, shared = true),
    LAYOUT(R.string.customize_layout, R.string.customize_layout_about),
    ROWS(R.string.customize_rows, R.string.customize_rows_about),
    INFORMATION(R.string.customize_information, R.string.customize_information_about),
    ATMOSPHERE(R.string.customize_atmosphere, R.string.customize_atmosphere_about),
}

/**
 * Where the panel is: the questions ([question] null), one of them, or its [fine] choices; or Help me choose ([guide]).
 * [page]: asked for the page showing alone, not for every page.
 */
data class CustomizePlace(val question: CustomizeQuestion? = null, val fine: Boolean = false, val guide: Boolean = false, val page: Boolean = false) {
    /** The question's line on the first page: every page's and this page's own are two. */
    val line: String get() = (if (page) "page/" else "") + question?.name
}

/**
 * The view of the tab showing (a library's All, Unwatched, Collections, Genres, Studios, Decades or
 * own tab, or a page pinned to Home), told by the tab while it shows ([ReportTabView]) so the panel's
 * View acts on it, saving where the tab keeps it. [rows] is whether it shows as its rows now (null: a
 * list tab, with no Rows choice); [columns] is the count shown now.
 */
class TabViewChoice(
    val tab: String,
    val rows: Boolean?,
    val view: dev.raven.core.pages.BrowseView,
    /** The user's count; null for Automatic (posters: decided by the room there is). */
    val columns: Int?,
    val onRows: () -> Unit,
    val onView: (dev.raven.core.pages.BrowseView) -> Unit,
    /** A count, or null for Automatic. */
    val onColumns: (Int?) -> Unit,
    /** This tab's Composition pattern and Collage lines (offered under the view when it's chosen). */
    val composition: dev.raven.core.pages.Composition = dev.raven.core.pages.Composition.HIERARCHICAL,
    val lines: dev.raven.core.pages.CollageLines = dev.raven.core.pages.CollageLines.GENRE,
    val onComposition: (dev.raven.core.pages.Composition) -> Unit = {},
    val onLines: (dev.raven.core.pages.CollageLines) -> Unit = {},
    /** This list laid out with details and artwork, not posters first (null: the Default Layout's); [onGridDetails] null where it has no grid of its own. */
    val gridDetails: Boolean? = null,
    val onGridDetails: ((Boolean?) -> Unit)? = null,
    /** A library's own list (All), whose view every library can take (`DisplayPrefs.libraryView`). */
    val wholeLibrary: Boolean = false,
)

/**
 * Tells the page's Customize panel the view of the tab showing (while it shows). Changing the view
 * from the panel rebuilds the tab behind it; once the panel closes, focus goes to [refocus] (the
 * bar's first button, else the chosen tab) so it's never left on nothing.
 */
@Composable
fun ReportTabView(choice: TabViewChoice, refocus: FocusRequester?) {
    val host = LocalCustomizeHost.current ?: return
    val reported = remember { arrayOfNulls<TabViewChoice>(1) }
    androidx.compose.runtime.SideEffect { reported[0] = choice; host.view = choice }
    androidx.compose.runtime.DisposableEffect(host) {
        onDispose { if (host.view != null && host.view === reported[0]) host.view = null }
    }
    val latest by androidx.compose.runtime.rememberUpdatedState(choice)
    val open = host.request != null
    var atOpen by remember { mutableStateOf<Pair<Boolean?, dev.raven.core.pages.BrowseView>?>(null) }
    LaunchedEffect(open) {
        if (open) { atOpen = latest.rows to latest.view; return@LaunchedEffect }
        val before = atOpen ?: return@LaunchedEffect
        atOpen = null
        if (before == (latest.rows to latest.view) || refocus == null) return@LaunchedEffect
        repeat(30) {
            kotlinx.coroutines.delay(40)
            if (runCatching { refocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
}

/** What the panel was opened with: the row last used (and the rows it's in), and the [question] it opens on (null: all five). */
data class CustomizeRequest(val row: MediaRow?, val vm: RowsViewModel?, val question: CustomizeQuestion? = null)

/**
 * Held by the page frame, so the panel stays open, and where it was, while the page behind it changes (a row's
 * style, the page going from rows to full-screen artwork and back, or a style bringing another menu).
 */
class CustomizeHost {
    private var asked by mutableStateOf<CustomizeRequest?>(null)
    var request: CustomizeRequest?
        get() = asked
        set(value) { asked = value; if (value != null) nav = CustomizeNav(value) }

    /** Where the panel is, and how far its changes reach. */
    var nav = CustomizeNav(CustomizeRequest(null, null))
        private set

    /** The view of the tab showing, when it has one (for Layout). */
    var view by mutableStateOf<TabViewChoice?>(null)

    /** The choice in focus, tried on the page before it's made. */
    val preview = PrefsPreview()

    /** The row the page last had focus in (and the rows it's in), told by the page as focus moves. */
    var lastRow: MediaRow? = null
    var lastRows: RowsViewModel? = null

    /** On a film's, show's, season's or episode's page: which of them shows (its own parts come first in Information). */
    var titlePage by mutableStateOf<dev.raven.core.details.DetailsPageKind?>(null)

    /** Holding OK on a row: Rows for this page, on that row. */
    fun openRow(row: MediaRow, vm: RowsViewModel) { request = CustomizeRequest(row, vm, CustomizeQuestion.ROWS) }

    /** The menu's Customize: the questions, with the row last used for Rows. */
    fun openPage() { request = CustomizeRequest(lastRow, lastRows) }

    /** A title page's More: its own questions, on Layout, which is what looks different there. */
    fun openTitlePage() { request = CustomizeRequest(null, null); nav.from = CustomizeQuestion.LAYOUT.name }

    /** Asked for from elsewhere ([CustomizeDoor]): straight to [place], for every page and row. */
    fun openAt(place: CustomizePlace) { request = CustomizeRequest(lastRow, lastRows); if (place.guide) nav.guide = LookGuide() else nav.place = place }
}

/**
 * Customize asked for from somewhere that isn't a page with a look of its own (Settings, its search, another page's
 * panel): the page it opens on takes it once it shows. Held by the nav host, as a menu section waiting for its page is.
 */
class CustomizeDoor {
    private var page: String? = null
    private var place: CustomizePlace? = null
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun ask(page: String, place: CustomizePlace) { this.page = page; this.place = place; version++ }

    /** Where to open on [page], once; null when nothing waits for it. */
    fun take(page: String): CustomizePlace? = place.takeIf { this.page == page }?.also { place = null }

    companion object {
        /** The page and the place in Customize a setting's [place] is at; null: it isn't in Customize. */
        fun leadsTo(place: SettingsPlace): Pair<String, CustomizePlace>? = when (place) {
            SettingsPlace.CUSTOMIZE -> PageKeys.HOME to CustomizePlace()
            SettingsPlace.CUSTOMIZE_GUIDE -> PageKeys.HOME to CustomizePlace(guide = true)
            SettingsPlace.CUSTOMIZE_STYLE -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.STYLE)
            SettingsPlace.CUSTOMIZE_COLORS -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.COLORS)
            SettingsPlace.CUSTOMIZE_LAYOUT -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.LAYOUT)
            SettingsPlace.CUSTOMIZE_LAYOUT_FINE -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.LAYOUT, fine = true)
            SettingsPlace.CUSTOMIZE_ROWS -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.ROWS)
            SettingsPlace.CUSTOMIZE_ROWS_FINE -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.ROWS, fine = true)
            SettingsPlace.CUSTOMIZE_INFORMATION_FINE -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.INFORMATION, fine = true)
            SettingsPlace.CUSTOMIZE_ATMOSPHERE -> PageKeys.HOME to CustomizePlace(CustomizeQuestion.ATMOSPHERE)
            SettingsPlace.CUSTOMIZE_TITLES -> PageKeys.DETAILS to CustomizePlace(CustomizeQuestion.LAYOUT)
            SettingsPlace.CUSTOMIZE_TITLES_PARTS -> PageKeys.DETAILS to CustomizePlace(CustomizeQuestion.INFORMATION, fine = true)
            else -> null
        }
    }
}

/** What waits to be opened in Customize; null where nothing can ask. */
val LocalCustomizeDoor = staticCompositionLocalOf<CustomizeDoor?> { null }

/** Opens the panel on this page when it was asked for from elsewhere, once the page is there to be seen. */
@Composable
private fun OpenWhenAsked(host: CustomizeHost, pageKey: String) {
    val door = LocalCustomizeDoor.current ?: return
    LaunchedEffect(door.version) {
        val place = door.take(pageKey) ?: return@LaunchedEffect
        // Its rows tell the panel about themselves as one takes focus: waited for, though not for ever (a page can have none).
        repeat(40) { if ((if (pageKey == PageKeys.DETAILS) host.titlePage else host.lastRows) == null) kotlinx.coroutines.delay(50) }
        host.openAt(place)
    }
}

/** Where an open panel is. */
class CustomizeNav(request: CustomizeRequest) {
    private val onRow = request.question == CustomizeQuestion.ROWS && request.row != null

    var place by mutableStateOf(CustomizePlace(request.question, page = onRow))

    /** The line to focus on arriving: the one just come back from ([CustomizePlace.line], or [FINE]); null: the page's choice in use. */
    var from by mutableStateOf<String?>(null)

    /** Help me choose, while it's under way. */
    internal var guide by mutableStateOf<LookGuide?>(null)

    /** This page's Rows: the row the panel was opened with, or all of them. */
    var thisRow by mutableStateOf(onRow)

    /** Rows' Fine-tune: the look every row is to take, waiting for a yes. */
    internal val asking = mutableStateOf<dev.raven.core.rows.RowDisplay?>(null)

    fun open(question: CustomizeQuestion, fine: Boolean = false, page: Boolean = place.page) { from = null; place = CustomizePlace(question, fine, page = page) }

    /** One step back; false at the questions, where Back closes the panel. */
    fun back(): Boolean {
        val at = place
        if (at.question == null) return false
        from = if (at.fine) FINE else at.line
        place = if (at.fine) at.copy(fine = false) else CustomizePlace()
        return true
    }

    companion object { const val FINE = "fine"; const val GUIDE = "guide" }
}

/** The stored display settings, as they change (not a page's own view of them). */
@Composable
internal fun rememberStoredPrefs(container: AppContainer): DisplayPrefs {
    val u = container.server.userId
    val flow = remember(u) { u?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(DisplayPrefs()) }
    return flow.collectAsState(dev.raven.tv.ui.components.LocalDisplayPrefs.current).value
}

/** The page frame's panel, when it's asked for. */
@Composable
fun CustomizeLayer(host: CustomizeHost, pageKey: String) {
    val container = LocalTvContainer.current ?: return
    OpenWhenAsked(host, pageKey)
    val request = host.request ?: return
    CustomizePanel(container, pageKey, request, view = host.view, preview = host.preview, nav = host.nav, titlePage = host.titlePage, onClose = {
        host.preview.show(null)
        request.vm?.let { it.tryEveryRow(null); it.tryRowsAsTheyCome(false) }
        host.request = null
    })
}

/** What a look's pictures and questions are drawn for: the page they're about ([owner]) and the settings as they're saved. */
internal interface LookPlace {
    val container: AppContainer
    val owner: String
    val prefs: DisplayPrefs
}

/** Everything the panel's pages work with. */
internal class CustomizeScope(
    override val container: AppContainer,
    /** The page (its settings go by it) and its name. */
    override val owner: String, val name: String,
    /** The stored settings. */
    override val prefs: DisplayPrefs,
    val request: CustomizeRequest, val view: TabViewChoice?,
    val preview: PrefsPreview?,
    val nav: CustomizeNav,
    /** On a film's, show's, season's or episode's page: which. */
    val titlePage: dev.raven.core.details.DetailsPageKind?,
    val onClose: () -> Unit,
) : LookPlace {
    /** A film's, show's, season's or episode's page: its questions are its own, and always for every title. */
    val onTitle get() = owner == PageKeys.DETAILS

    /** What's asked here: a title's page has no rows to lay out. */
    val questions get() = CustomizeQuestion.entries.filter { !onTitle || it != CustomizeQuestion.ROWS }

    val vm get() = request.vm
    val fullArt get() = dev.raven.core.pages.RowLooks.noCards(prefs, owner)

    /** Shows [change] on the page beside without saving it; null: back as it was. */
    fun tryOut(change: ((DisplayPrefs) -> DisplayPrefs)?) { preview?.show(change) }

    fun save(change: (DisplayPrefs) -> DisplayPrefs) { container.changePrefs(change); preview?.keep() }

    /** Whether a change made here reaches every page, not just the one showing. */
    val everyPage: Boolean get() = !nav.place.page

    /** Whether what's on this page (its rows, its sections) can be arranged. More from… pages are one row. */
    val arranges get() = (vm != null && owner != PageKeys.MORE_FROM) || hasSections
    val hasSections get() = owner == PageKeys.HOME || owner.startsWith("library/")
}

/**
 * Customize: a panel down the right with the page whole beside it, made smaller, so every change shows at once. It
 * goes from widest to narrowest: the style, then its parts for every page (colors, layout, rows, information,
 * atmosphere), then all but the colors for this page alone. Each is a short list with everything finer under
 * Fine-tune. Back goes a step back, then closes.
 */
@Composable
fun CustomizePanel(
    container: AppContainer, pageKey: String, request: CustomizeRequest, view: TabViewChoice? = null,
    /** Shows a choice in focus on the page beside; null where no page frame holds the panel. */
    preview: PrefsPreview? = null,
    nav: CustomizeNav = remember(request) { CustomizeNav(request) },
    titlePage: dev.raven.core.details.DetailsPageKind? = null,
    onClose: () -> Unit,
) {
    val owner = PageLooks.ownerOf(pageKey)
    val place = nav.place
    val context = LocalContext.current
    val name by produceState(pageName(context, owner, null), owner) {
        val id = owner.removePrefix("library/").takeIf { owner.startsWith("library/") }
        if (id != null) value = pageName(context, owner, runCatching { container.server.getItem(id).name }.getOrNull())
    }
    val ownPages = rememberCustomPages(container)
    val called = ownPages.firstOrNull { PageKeys.custom(it.id) == owner }?.title ?: name
    val stored = rememberStoredPrefs(container)
    val scope = CustomizeScope(container, owner, called, stored, request, view, preview, nav, titlePage, onClose)
    val first = remember(place) { FocusRequester() }
    val said = remember { mutableStateOf<ChoiceNote?>(null) }
    val list = remember(place) { androidx.compose.foundation.lazy.LazyListState() }
    var listFocused by remember { mutableStateOf(false) }
    var panelFocused by remember { mutableStateOf(true) }
    val rows = rememberRowsNow(scope)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The page stays in full view beside the panel: no dimming.
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        // Back is taken as a key, as the player's panels do: the dialog's own Back handling isn't always reached.
        Box(Modifier.fillMaxSize().onKeyEvent { e ->
            if (e.key == androidx.compose.ui.input.key.Key.Back) { if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && !guideBack(scope) && !nav.back()) onClose(); true } else false
        }) {
            val guide = nav.guide
            if (guide != null) {
                GuidedLookScreen(scope, guide, rows)
                return@Box
            }
            // Under the page: what the choice in focus is, and the keys.
            if (preview != null) ChoiceSaid(
                said.value,
                stringResource(if (place.question == null) R.string.customize_panel_hint else if (said.value != null) R.string.customize_panel_hint_choice else R.string.customize_panel_hint_back),
                Modifier.align(Alignment.TopStart).padding(start = CustomizePageMargin, end = CustomizePanelWidth + 40.dp, top = 344.dp),
            )
            // The line that had focus gone (a reset, once pressed): to the choice in use. Nothing in focus, Back wouldn't close the panel.
            LaunchedEffect(panelFocused, place) {
                if (panelFocused) return@LaunchedEffect
                kotlinx.coroutines.delay(150)
                if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                list.scrollToItem(0)
                androidx.compose.runtime.withFrameNanos { }
                runCatching { first.requestFocus() }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalChoiceNote provides said.takeIf { preview != null }) { Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CustomizePanelWidth).onFocusChanged { panelFocused = it.hasFocus }.ignoreHeldSelect()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val title = stringResource(place.question?.label ?: R.string.customize_panel_title)
                Text(if (place.fine) stringResource(R.string.customize_fine_title, title) else title, style = MaterialTheme.typography.headlineSmall)
                Text(whereabouts(scope), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.weight(1f).onFocusChanged { listFocused = it.hasFocus }, state = list) {
                    if (scope.onTitle && place.question?.shared == false) titleQuestion(scope, place, first)
                    else when (place.question) {
                        null -> questions(scope, rows, first)
                        CustomizeQuestion.STYLE -> styleQuestion(scope, rows, first)
                        CustomizeQuestion.COLORS -> colorsQuestion(scope, first)
                        CustomizeQuestion.LAYOUT -> if (place.fine) layoutFine(scope, first) else layoutQuestion(scope, first)
                        CustomizeQuestion.ROWS -> if (place.fine) rowsFine(scope, rows, first) else rowsQuestion(scope, rows, first)
                        CustomizeQuestion.INFORMATION -> if (place.fine) informationFine(scope, first) else informationQuestion(scope, first)
                        CustomizeQuestion.ATMOSPHERE -> atmosphereQuestion(scope, first)
                    }
                }
            } }
        }
    }
    // Onto the choice in use, or the line just come back from, whenever the panel's page changes (the dialog places its
    // own first focus a moment after opening, and lists load: asked until it has it).
    LaunchedEffect(place, nav.thisRow, nav.guide == null) {
        if (nav.guide != null) return@LaunchedEffect
        said.value = null
        repeat(20) {
            kotlinx.coroutines.delay(50)
            val asked = runCatching { first.requestFocus() }.getOrDefault(false)
            kotlinx.coroutines.delay(20)
            if (asked && listFocused) return@LaunchedEffect
        }
    }
}

/** Under the title: the page, the section showing (a list with a view of its own), or the row. */
@Composable
private fun whereabouts(scope: CustomizeScope): String {
    val place = scope.nav.place
    val question = place.question
    val sectionHost = dev.raven.tv.ui.home.LocalSectionHost.current
    val section = sectionHost?.let { h -> h.sections.firstOrNull { it.id == h.current }?.label?.text() } ?: scope.view?.tab
    return when {
        scope.onTitle && question?.shared != true -> stringResource(R.string.customize_titles_where)
        question == null -> scope.name
        !place.page -> listOfNotNull(stringResource(R.string.customize_applies_every), keptApart(scope, question)).joinToString(" ")
        question == CustomizeQuestion.ROWS && scope.nav.thisRow -> scope.request.row?.title?.text().orEmpty()
        question == CustomizeQuestion.LAYOUT && scope.view != null -> listOfNotNull(scope.name, section).joinToString(" · ")
        else -> stringResource(R.string.customize_page_only, scope.name)
    }
}

/** What a change for every page won't reach: this page first, since it then stays as it is beside the panel, then the others by name. */
@Composable
private fun keptApart(scope: CustomizeScope, question: CustomizeQuestion): String? {
    // Rows' look reaches every page, but this one shows no cards to see it on.
    if (question == CustomizeQuestion.ROWS) return if (scope.fullArt && !scope.noCards(RowsReach.EVERY)) stringResource(R.string.customize_no_cards_here, scope.name) else null
    val has: (String) -> Boolean = when (question) {
        CustomizeQuestion.LAYOUT -> { key -> PageLooks.hasOwn(scope.prefs, key) }
        CustomizeQuestion.ATMOSPHERE -> { key -> dev.raven.core.pages.Atmosphere.hasOwn(scope.prefs, key) }
        CustomizeQuestion.INFORMATION -> { key -> PageInformation.hasOwn(scope.prefs, key) }
        else -> return null
    }
    val stays = when (question) {
        CustomizeQuestion.LAYOUT -> R.string.customize_own_layout_stays
        CustomizeQuestion.INFORMATION -> R.string.customize_own_information_stays
        else -> R.string.customize_own_atmosphere_stays
    }
    val others = rememberLayoutPages(scope.container).filter { (key, _) -> key != scope.owner && has(key) }.map { it.second }
    val here = if (scope.owner == PageKeys.MORE_FROM) stringResource(R.string.customize_panel_this_page) else scope.name
    return listOfNotNull(
        if (has(scope.owner)) stringResource(stays, here) else null,
        if (others.isEmpty()) null else stringResource(R.string.customize_applies_own, others.joinToString(", ")),
    ).joinToString(" ").ifEmpty { null }
}

internal fun pageName(context: android.content.Context, owner: String, name: String?): String = when {
    owner == PageKeys.HOME -> context.getString(R.string.customize_panel_page_home)
    owner == PageKeys.DETAILS -> context.getString(R.string.customize_titles)
    owner == PageKeys.MORE_FROM -> context.getString(R.string.customize_panel_page_more_from)
    else -> name ?: context.getString(R.string.customize_panel_this_page)
}

/**
 * The tab's view, as its View button used to offer it: Rows (a tab of rows), the plain grids and the
 * show views, then how many across for a grid. Saved for that tab, shown behind the panel at once.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun LazyListScope.viewItems(choice: TabViewChoice, first: FocusRequester) {
    item { Heading(stringResource(R.string.customize_panel_view), choice.tab) }
    item {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (choice.rows != null) FilterChip(selected = choice.rows, onClick = choice.onRows, modifier = if (choice.rows) Modifier.focusRequester(first) else Modifier) { Text(stringResource(R.string.customize_panel_rows)) }
            dev.raven.tv.ui.library.ViewChoices(choice.view.takeIf { choice.rows != true }, first, choice.onView)
        }
    }
    // Composition's pattern and Collage's lines: this tab's own, as its columns.
    if (choice.rows != true && choice.view == dev.raven.core.pages.BrowseView.COMPOSITION) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_pattern), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.raven.core.pages.Composition.entries.forEach { c -> FilterChip(selected = choice.composition == c, onClick = { choice.onComposition(c) }) { Text(c.label.text()) } }
            }
            Text(choice.composition.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (choice.rows != true && choice.view == dev.raven.core.pages.BrowseView.COLLAGE) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_lines_join), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.raven.core.pages.CollageLines.entries.forEach { l -> FilterChip(selected = choice.lines == l, onClick = { choice.onLines(l) }) { Text(l.label.text()) } }
            }
            Text(choice.lines.note.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // The plain grids: posters first, or details and artwork (this section's own, else the Default Layout's).
    val details = choice.onGridDetails
    if (choice.rows != true && !choice.view.isShow && choice.view != dev.raven.core.pages.BrowseView.STEADY && details != null) item {
        val default = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvGridDetails
        val on = choice.gridDetails ?: default
        val chosen = if (on) stringResource(R.string.customize_panel_layout_details) else stringResource(R.string.customize_panel_layout_posters)
        ListItem(
            selected = false,
            onClick = { details(!on) },
            headlineContent = { Text(stringResource(R.string.customize_panel_grid_details)) },
            supportingContent = { Text((if (on) stringResource(R.string.customize_panel_grid_details_on) else stringResource(R.string.customize_panel_grid_details_off)).let { if (choice.gridDetails == null) stringResource(R.string.customize_panel_default_layouts, it) else it }) },
            trailingContent = { Text("$chosen  ›", color = dev.raven.tv.ui.theme.accentText()) },
            modifier = Modifier.semantics { stateDescription = chosen },
        )
    }
    // The plain grids: how many titles across (kept per view).
    if (choice.rows != true && !choice.view.columnChoices.isEmpty()) item {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.customize_panel_columns), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Posters can leave it to the room there is (two big rows, posters first).
                if (choice.view == dev.raven.core.pages.BrowseView.GRID) FilterChip(selected = choice.columns == null, onClick = { choice.onColumns(null) }) { Text(stringResource(R.string.customize_panel_automatic)) }
                choice.view.columnChoices.forEach { n -> FilterChip(selected = n == choice.columns, onClick = { choice.onColumns(n) }) { Text("$n") } }
            }
        }
    }
}

/** A group's heading in the panel, with an optional note beside it. */
@Composable
internal fun Heading(text: String, note: String? = null) {
    Row(Modifier.padding(top = 14.dp, bottom = 4.dp, start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
