package dev.raven.tv.ui.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.raven.android.words.text
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.GuidedLook
import dev.raven.core.pages.InformationLevel
import dev.raven.core.pages.LayoutPreset
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLooks
import dev.raven.core.pages.RowsAnswer
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.Styles
import dev.raven.core.setup.SetupLook
import dev.raven.tv.R
import dev.raven.tv.ui.rows.ignoreHeldSelect
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import dev.raven.tv.ui.theme.themeName

/**
 * Help me choose (`docs/features/tv-ui.md` "Help me choose"): Customize's questions asked one at a time (the colors come with the style), each
 * with pictures of Home to choose from, then the page itself with all the answers. Nothing is saved before that is accepted.
 */
internal class LookGuide(
    /** Whether the style is one of the questions; not where it was just chosen, though its line in the result asks it again. */
    private val asksStyle: Boolean = true,
) {
    /** The question showing; null: the result. */
    var at by mutableStateOf<CustomizeQuestion?>(if (asksStyle) CustomizeQuestion.STYLE else CustomizeQuestion.LAYOUT)
    var answers by mutableStateOf(GuidedLook())

    /** A question opened again from the result, which it goes back to. */
    var again by mutableStateOf(false)

    /** Accepted, and waiting to hear whether what was set up on its own takes the look too: the settings saved, and what that is. Here, as a style with another menu builds the page and this panel anew. */
    var asking by mutableStateOf<Pair<DisplayPrefs, List<StyleChange>>?>(null)

    /** The questions there are, with [prefs] as the answers have them so far. */
    fun questions(prefs: DisplayPrefs): List<CustomizeQuestion> = lines(prefs).filter { asksStyle || it != CustomizeQuestion.STYLE }

    /** What the result lists: the style too, asked here or not. */
    fun lines(prefs: DisplayPrefs): List<CustomizeQuestion> = CustomizeQuestion.entries.filter { it != CustomizeQuestion.COLORS && (it != CustomizeQuestion.ROWS || GuidedLook.asksRows(prefs)) }

    fun next(prefs: DisplayPrefs) {
        at = if (again) null else questions(prefs).let { q -> q.getOrNull(q.indexOf(at) + 1) }
        again = false
    }

    /** One question back; false on the first, where Back leaves. */
    fun back(prefs: DisplayPrefs): Boolean {
        val asked = questions(prefs)
        at = when {
            again -> null
            at == null -> asked.last()
            asked.indexOf(at) <= 0 -> return false
            else -> asked[asked.indexOf(at) - 1]
        }
        again = false
        return true
    }
}

/** Back while Help me choose is open: a question back, or out of it to the questions, with nothing changed. False: it isn't open. */
internal fun guideBack(scope: CustomizeScope): Boolean {
    val guide = scope.nav.guide ?: return false
    if (!guide.back(guide.answers.on(scope.prefs, scope.owner))) scope.leaveGuide()
    return true
}

/** To the questions, on the line that led here. */
private fun CustomizeScope.leaveGuide() { if (preview?.kept != true) untry(); nav.from = CustomizeNav.GUIDE; nav.place = CustomizePlace(); nav.guide = null }

/** The page beside as it's saved. */
private fun CustomizeScope.untry() { vm?.tryEveryRow(null); vm?.tryRowsAsTheyCome(false); tryOut(null) }

/** One picture to choose: what it's called, a line about it, and the answers with it chosen. */
internal class Pick(val name: String, val detail: String, val inUse: Boolean, val with: (GuidedLook) -> GuidedLook)

@Composable
internal fun BoxScope.GuidedLookScreen(scope: CustomizeScope, guide: LookGuide, rows: RowsNow) {
    val question = guide.at
    if (question == null) return GuideResult(scope, guide, rows)
    LaunchedEffect(question) { scope.untry() }
    GuidedQuestion(scope, guide, question, rememberSample(scope, rows))
}

@Composable
private fun picks(scope: LookPlace, question: CustomizeQuestion, draft: DisplayPrefs): List<Pick> = when (question) {
    CustomizeQuestion.STYLE -> (GuidedLook.STYLES + (AppStyle.RECOMMENDED + AppStyle.entries - GuidedLook.STYLES.toSet()).distinct())
        .map { s -> Pick(styleName(s), s.detail.text(), SetupLook.current(draft, tv = true) == s) { it.copy(style = s) } }
    // Not asked: they come with the style.
    CustomizeQuestion.COLORS -> emptyList()
    CustomizeQuestion.LAYOUT -> (GuidedLook.LAYOUTS + (LayoutPreset.entries - GuidedLook.LAYOUTS.toSet()))
        .map { l -> Pick(l.label.text(), l.detail.text(), LayoutPreset.matching(PageLooks.defaults(draft, PageKeys.HOME)) == l) { it.copy(layout = l.look) } }
    CustomizeQuestion.ROWS -> GuidedLook.ROWS.map { r ->
        val inUse = if (r.pick == null) draft.rowLook == null else draft.rowLook?.let { dev.raven.core.rows.RowPick.matching(it) } == r.pick
        Pick(
            r.pick?.label?.text() ?: stringResource(R.string.customize_rows_as_they_come),
            r.pick?.detail?.text() ?: stringResource(R.string.customize_rows_as_they_come_detail), inUse,
        ) { it.copy(rows = r) }
    }
    CustomizeQuestion.INFORMATION -> InformationLevel.entries.map { l -> Pick(l.label.text(), l.detail.text(), InformationLevel.matching(draft) == l) { it.copy(information = l) } }
    CustomizeQuestion.ATMOSPHERE -> GuidedLook.AMBIENCES.map { a -> Pick(a.label.text(), a.detail.text(), GuidedLook.ambience(draft, scope.owner) == a) { it.copy(ambience = a) } }
}

/** The answers without the one to [question]: what "Keep" goes back to. */
private fun GuidedLook.without(question: CustomizeQuestion): GuidedLook = when (question) {
    CustomizeQuestion.STYLE -> copy(style = null)
    CustomizeQuestion.COLORS -> this
    CustomizeQuestion.LAYOUT -> copy(layout = null)
    CustomizeQuestion.ROWS -> copy(rows = null)
    CustomizeQuestion.INFORMATION -> copy(information = null)
    CustomizeQuestion.ATMOSPHERE -> copy(ambience = null)
}

/** "Keep Glass's own": what there is without an answer. */
@Composable
private fun keepWords(scope: LookPlace, question: CustomizeQuestion, base: DisplayPrefs): String {
    val own = when (question) {
        CustomizeQuestion.STYLE -> SetupLook.current(base, tv = true) == null
        CustomizeQuestion.INFORMATION -> InformationLevel.matching(base) == null
        CustomizeQuestion.LAYOUT -> layoutUnnamed(scope, base)
        else -> false
    }
    return when {
        own -> stringResource(R.string.guide_keep_own)
        question == CustomizeQuestion.ROWS && base.rowLook == null -> stringResource(R.string.guide_keep_rows)
        else -> stringResource(R.string.guide_keep, valueOf(scope, question, base))
    }
}

/** A layout that is neither a style's, one of the built-in ones nor one saved by name. */
@Composable
private fun layoutUnnamed(scope: LookPlace, prefs: DisplayPrefs): Boolean {
    val look = PageLooks.defaults(prefs, PageKeys.HOME)
    return prefs.style?.let { styleLook(it).shape } != look.shape && LayoutPreset.matching(look) == null && rememberSavedLayouts(scope.container).none { it.look == look }
}

/** What [question] is set to in [prefs], for every page. */
@Composable
internal fun valueOf(scope: LookPlace, question: CustomizeQuestion, prefs: DisplayPrefs): String = when (question) {
    CustomizeQuestion.STYLE -> styleCalled(SetupLook.current(prefs, tv = true))
    CustomizeQuestion.COLORS -> stringResource(themeName(prefs.appTheme))
    CustomizeQuestion.LAYOUT -> pageLayoutName(rememberSavedLayouts(scope.container), prefs.style, PageLooks.defaults(prefs, PageKeys.HOME))
    CustomizeQuestion.ROWS -> rowsLook(prefs)
    CustomizeQuestion.INFORMATION -> informationCalled(prefs)
    CustomizeQuestion.ATMOSPHERE -> GuidedLook.ambience(prefs, scope.owner).label.text()
}

private fun words(question: CustomizeQuestion): Triple<Int, Int, Int> = when (question) {
    CustomizeQuestion.STYLE -> Triple(R.string.guide_style, R.string.guide_style_detail, R.string.customize_more_styles)
    CustomizeQuestion.COLORS -> Triple(R.string.customize_colors, R.string.customize_colors_about, R.string.customize_more_styles)
    CustomizeQuestion.LAYOUT -> Triple(R.string.guide_layout, R.string.guide_layout_detail, R.string.guide_more_layouts)
    CustomizeQuestion.ROWS -> Triple(R.string.guide_rows, R.string.guide_rows_detail, R.string.guide_more_rows)
    CustomizeQuestion.INFORMATION -> Triple(R.string.guide_information, R.string.guide_information_detail, R.string.guide_more_rows)
    CustomizeQuestion.ATMOSPHERE -> Triple(R.string.guide_atmosphere, R.string.guide_atmosphere_detail, R.string.guide_more_atmosphere)
}

internal val Edge = 54.dp
private val CardWidth = 272.dp

/** One question over the whole screen: three pictures, the rest under More, and ways past it. */
@Composable
internal fun GuidedQuestion(scope: LookPlace, guide: LookGuide, question: CustomizeQuestion, sample: Sample) {
    val stored = scope.prefs
    val draft = guide.answers.on(stored, scope.owner)
    val all = picks(scope, question, draft)
    // An answer given from under More is there when it's come back to.
    var everything by remember(question) { mutableStateOf(all.size <= GuidedLook.FEW || (guide.answers != guide.answers.without(question) && all.indexOfFirst { it.inUse } >= GuidedLook.FEW)) }
    val shown = if (everything) all else all.take(GuidedLook.FEW)
    val without = guide.answers.without(question)
    val base = without.on(stored, scope.owner)
    // Already one of the pictures: nothing else to keep.
    val keep = picks(scope, question, base).take(shown.size).none { it.inUse }
    val asked = guide.questions(draft)
    val step = asked.indexOf(question)
    val list = remember(question) { LazyListState() }
    // The card to put focus on as the question opens, or the first one More added.
    var aim by remember(question) { mutableStateOf(shown.indexOfFirst { it.inUse }.coerceAtLeast(0)) }
    var landed by remember(question) { mutableStateOf(false) }
    val focus = remember(question) { FocusRequester() }
    val past = remember(question) { FocusRequester() }
    val (title, about, more) = words(question)
    fun answer(with: GuidedLook) { guide.answers = with; guide.next(with.on(stored, scope.owner)) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).ignoreHeldSelect()) {
        Column(Modifier.fillMaxSize().padding(top = 40.dp, bottom = 34.dp)) {
            // The style asked again from the result, where it isn't one of the steps, has no place among them.
            if (step >= 0) Row(Modifier.padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                asked.forEachIndexed { i, _ ->
                    Box(Modifier.size(width = if (i == step) 34.dp else 11.dp, height = 6.dp).background(if (i <= step) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f), CircleShape))
                }
            }
            Text(stringResource(title), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = Edge, end = Edge, top = 14.dp))
            Text(stringResource(about), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = Edge, end = Edge, top = 4.dp))
            LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp).focusRestorer(focus), state = list, contentPadding = PaddingValues(horizontal = Edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                itemsIndexed(shown) { i, p ->
                    // Drawn with this answer among the others; a choice is seen where it can be: words where they're longest, cards where there are some.
                    val prefs = remember(stored, guide.answers, question, i) { p.with(guide.answers).on(stored, scope.owner) }
                    PictureCard(p, if (i == aim) Modifier.focusRequester(focus) else Modifier, onClick = { answer(p.with(guide.answers)) }) { HomePicture(scope, prefs, stored, sample) }
                }
            }
            Spacer(Modifier.weight(1f))
            // Down from any picture comes to the first of these, never to whichever is nearest.
            Row(Modifier.fillMaxWidth().padding(horizontal = Edge).focusProperties { onEnter = { runCatching { past.requestFocus() } } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (keep) OutlinedButton(onClick = { answer(without) }, modifier = Modifier.focusRequester(past)) { Text(keepWords(scope, question, base)) }
                if (!everything) OutlinedButton(onClick = { aim = GuidedLook.FEW; landed = false; everything = true }, modifier = if (keep) Modifier else Modifier.focusRequester(past)) { Text(stringResource(more)) }
                OutlinedButton(onClick = { guide.again = false; guide.at = null }, modifier = if (keep || !everything) Modifier else Modifier.focusRequester(past)) { Text(stringResource(R.string.guide_finish)) }
                Spacer(Modifier.weight(1f))
                if (step >= 0) Text(stringResource(R.string.guide_step, step + 1, asked.size), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    LaunchedEffect(question, aim, everything) {
        if (landed) return@LaunchedEffect
        if (aim >= GuidedLook.FEW) list.scrollToItem(aim)
        repeat(20) {
            kotlinx.coroutines.delay(50)
            if (runCatching { focus.requestFocus() }.getOrDefault(false)) { landed = true; return@LaunchedEffect }
        }
    }
}

@Composable
internal fun PictureCard(pick: Pick, modifier: Modifier, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val ink = MaterialTheme.colorScheme.onBackground
    val inUse = stringResource(R.string.guide_in_use)
    Column(Modifier.width(CardWidth)) {
        Surface(
            onClick = onClick,
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.background, focusedContainerColor = MaterialTheme.colorScheme.background, contentColor = ink, focusedContentColor = ink),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, ink.copy(alpha = 0.2f)), shape = shape),
                focusedBorder = Border(BorderStroke(4.dp, ink), shape = shape),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            modifier = modifier.fillMaxWidth().semantics {
                contentDescription = "${pick.name}. ${pick.detail}"
                if (pick.inUse) stateDescription = inUse
            },
        ) { picture() }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pick.name, style = MaterialTheme.typography.titleLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (pick.inUse) Text(inUse, style = MaterialTheme.typography.labelLarge, color = dev.raven.tv.ui.theme.accentText())
        }
        Text(pick.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The result: the page itself beside, with every answer, and what each came to; a line opens its question again. */
@Composable
private fun BoxScope.GuideResult(scope: CustomizeScope, guide: LookGuide, rows: RowsNow) {
    val stored = scope.prefs
    val answers = guide.answers
    val draft = answers.on(stored, scope.owner)
    val views = rememberLibraryViews(scope.container)
    val use = remember { FocusRequester() }
    val vm = scope.vm
    // On the page beside, unsaved; rows with a look of their own keep it, as they would.
    LaunchedEffect(Unit) {
        if (guide.asking != null) return@LaunchedEffect
        scope.tryOut { answers.on(it, scope.owner) }
        val look = draft.rowLook?.normalized()
        when {
            look == stored.rowLook?.normalized() -> {}
            look != null -> vm?.tryEveryRow { rows.saved[it.key]?.normalized() ?: look }
            else -> vm?.tryRowsAsTheyCome(true)
        }
    }
    if (scope.preview != null) ChoiceSaid(
        ChoiceNote(stringResource(R.string.guide_result), stringResource(R.string.guide_result_about)), stringResource(R.string.guide_result_later),
        Modifier.align(Alignment.TopStart).padding(start = CustomizePageMargin, end = CustomizePanelWidth + 40.dp, top = 344.dp),
    )
    Column(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(CustomizePanelWidth).ignoreHeldSelect()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.guide_result), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.guide_result_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            guide.lines(draft).forEach { q -> Way(stringResource(q.label), value = valueOf(scope, q, draft)) { guide.again = true; guide.at = q } }
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                val kept = GuidedLook.keptApart(stored, draft, views, rows.looks.map { it.key })
                scope.save { answers.on(it, scope.owner) }
                vm?.settleTried()
                if (kept.isEmpty()) scope.leaveGuide() else guide.asking = draft to kept
            }, modifier = Modifier.padding(start = 12.dp).focusRequester(use)) { Text(stringResource(R.string.guide_use)) }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { scope.leaveGuide() }, modifier = Modifier.padding(start = 12.dp)) { Text(stringResource(R.string.guide_leave)) }
        }
    }
    guide.asking?.let { (now, kept) ->
        LookEverywhere(scope.container, stringResource(R.string.guide_own_title), stringResource(R.string.guide_own_detail), stringResource(R.string.guide_own_use), kept) { everywhere ->
            if (everywhere) scope.container.followEveryPage(kept, now.libraryView)
            guide.asking = null
            scope.leaveGuide()
        }
    }
    LaunchedEffect(Unit) {
        repeat(20) {
            kotlinx.coroutines.delay(50)
            if (runCatching { use.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
}
