package dev.raven.tv.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.android.NewProfile
import dev.raven.android.words.text
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.GuidedLook
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.StyleSuggestion
import dev.raven.core.pages.Styles
import dev.raven.core.setup.SetupLook
import dev.raven.core.setup.SetupStep
import dev.raven.showviews.look.StyleHome
import dev.raven.tv.R
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.pages.Edge
import dev.raven.tv.ui.pages.GuidedQuestion
import dev.raven.tv.ui.pages.HomePicture
import dev.raven.tv.ui.pages.LookEverywhere
import dev.raven.tv.ui.pages.LookGuide
import dev.raven.tv.ui.pages.LookPlace
import dev.raven.tv.ui.pages.Pick
import dev.raven.tv.ui.pages.PictureCard
import dev.raven.tv.ui.pages.Sample
import dev.raven.tv.ui.pages.StyleEverywhere
import dev.raven.tv.ui.pages.Way
import dev.raven.tv.ui.pages.backToStyle
import dev.raven.tv.ui.pages.followEveryPage
import dev.raven.tv.ui.pages.rememberHomeSample
import dev.raven.tv.ui.pages.rememberLibraryViews
import dev.raven.tv.ui.pages.rememberRowLooks
import dev.raven.tv.ui.pages.rememberStoredPrefs
import dev.raven.tv.ui.pages.styleName
import dev.raven.tv.ui.pages.valueOf
import dev.raven.tv.ui.theme.Button
import dev.raven.tv.ui.theme.OutlinedButton
import dev.raven.tv.ui.theme.accentText

/** Where choosing a look has got to: a style just [chosen] (null: the styles), and Help me choose's questions while they're open. */
internal class ChoosingLook(guide: LookGuide? = null) {
    var chosen by mutableStateOf<AppStyle?>(null)
    var guide by mutableStateOf(guide)
}

private class HomeLook(override val container: AppContainer, override val prefs: DisplayPrefs) : LookPlace {
    override val owner get() = PageKeys.HOME
}

/**
 * Choosing a look over the whole screen, from pictures of the user's own Home (`docs/features/settings.md` "Choosing a
 * look"): the styles, then the one chosen (already in use) with Looks good or the questions about the rest of it, and
 * what those came to. In the first-run setup and for a new display profile ([kicker]: which, over the title). [onBack]:
 * out of the first screen; null leaves Back to whatever holds this.
 */
@Composable
internal fun ChooseLook(container: AppContainer, kicker: String?, state: ChoosingLook, onDone: () -> Unit, onSkipRest: (() -> Unit)? = null, onBack: (() -> Unit)? = null) {
    val stored = rememberStoredPrefs(container)
    val place = HomeLook(container, stored)
    val sample = rememberHomeSample(container)
    val guide = state.guide
    val chosen = state.chosen
    BackHandler(enabled = guide != null || chosen != null || onBack != null) {
        when {
            guide != null -> if (!guide.back(guide.answers.on(stored, place.owner))) { state.guide = null; if (chosen == null) onBack?.invoke() }
            chosen != null -> state.chosen = null
            else -> onBack?.invoke()
        }
    }
    when {
        guide != null && guide.at != null -> GuidedQuestion(place, guide, guide.at!!, sample ?: Sample(emptyList()))
        guide != null -> Result(place, guide, sample, chosen, onDone) { if (chosen != null) onDone() else { state.guide = null; onBack?.invoke() } }
        chosen != null -> Chosen(place, chosen, sample, kicker, onDone, onRest = { state.guide = LookGuide(asksStyle = false) }, onAnother = { state.chosen = null })
        else -> StylesToChoose(place, sample, kicker, onPick = { state.chosen = it }, onDone, onSkipRest)
    }
}

/** Home with [prefs], or until there's something to draw it from, [style]'s plain drawing. */
@Composable
private fun Picture(place: LookPlace, prefs: DisplayPrefs, sample: Sample?, style: AppStyle?) {
    if (sample?.front != null || style == null) HomePicture(place, prefs, place.prefs, sample ?: Sample(emptyList()))
    else StyleHome(style, Modifier.fillMaxWidth(), own = place.prefs.appTheme)
}

@Composable
private fun Framed(modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.clip(shape).border(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f), shape)) { content() }
}

@Composable
private fun Kicker(text: String?) { if (text != null) Text(text, style = MaterialTheme.typography.titleMedium, color = accentText()) }

/** The styles as pictures of Home, three at first and the rest under More styles; OK uses one. */
@Composable
private fun StylesToChoose(place: LookPlace, sample: Sample?, kicker: String?, onPick: (AppStyle) -> Unit, onKeep: () -> Unit, onSkipRest: (() -> Unit)?) {
    val prefs = place.prefs
    val container = place.container
    val current = SetupLook.current(prefs, tv = true)
    val all = remember { (GuidedLook.STYLES + AppStyle.RECOMMENDED + AppStyle.entries).distinct() }
    var everything by remember { mutableStateOf(false) }
    // One from under More that's in use is there from the start.
    val shown = if (everything || all.indexOf(current) >= GuidedLook.FEW) all else all.take(GuidedLook.FEW)
    var suggestEasy by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val keep = remember { FocusRequester() }
    val past = remember { FocusRequester() }
    var aim by remember(current) { mutableStateOf(all.indexOf(current).coerceAtLeast(0)) }
    fun pick(style: AppStyle) { container.changePrefs { Styles.pick(it, style) }; onPick(style) }
    Column(Modifier.fillMaxSize().padding(top = 40.dp, bottom = 34.dp)) {
        Column(Modifier.padding(horizontal = Edge)) {
            Kicker(kicker)
            Text(SetupStep.LOOK.title.text(), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))
            Text(stringResource(R.string.first_run_look_about), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp).focusRestorer(focus), state = list, contentPadding = PaddingValues(horizontal = Edge, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(shown) { i, s ->
                val look = remember(prefs, s) { Styles.pick(prefs, s) }
                PictureCard(Pick(styleName(s), s.detail.text(), s == current) { it }, if (i == aim) Modifier.focusRequester(focus) else Modifier, onClick = { pick(s) }) { Picture(place, look, sample, s) }
            }
        }
        Spacer(Modifier.weight(1f))
        // Down from any picture comes to the first of these, never to whichever is nearest.
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge).focusProperties { onEnter = { if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Down) runCatching { past.requestFocus() } } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val more = shown.size < all.size
            if (more) OutlinedButton(onClick = { aim = GuidedLook.FEW; everything = true }, modifier = Modifier.focusRequester(past)) { Text(stringResource(R.string.first_run_look_more)) }
            OutlinedButton(onClick = {
                if (StyleSuggestion.due(prefs, prefs.withEasyMode(!prefs.easyMode))) suggestEasy = true
                container.changePrefs { it.withEasyMode(!it.easyMode) }
            }, modifier = if (more) Modifier else Modifier.focusRequester(past)) { Text(stringResource(if (prefs.easyMode) R.string.first_run_look_easy_on else R.string.first_run_look_easy_off)) }
            OutlinedButton(onClick = onKeep, modifier = Modifier.focusRequester(keep)) { Text(stringResource(R.string.first_run_look_keep)) }
            if (onSkipRest != null) OutlinedButton(onClick = onSkipRest) { Text(stringResource(R.string.first_run_skip_rest)) }
        }
    }
    // A look of the user's own: the way on without choosing first, so one OK changes nothing.
    if (current == null && !everything) TakeFocus(keep) else LaunchedEffect(aim, everything) {
        if (aim >= GuidedLook.FEW) list.scrollToItem(aim)
        repeat(20) {
            kotlinx.coroutines.delay(50)
            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    if (suggestEasy) dev.raven.tv.ui.pages.EasyStyleSuggestion { take -> suggestEasy = false; container.changePrefs { StyleSuggestion.answer(it, take) } }
}

/** The style just chosen, in use already: Home in it, and whether that's all or the rest is to be chosen too. */
@Composable
private fun Chosen(place: LookPlace, style: AppStyle, sample: Sample?, kicker: String?, onDone: () -> Unit, onRest: () -> Unit, onAnother: () -> Unit) {
    val container = place.container
    // As it is once the choice is saved, a moment after.
    val look = remember(place.prefs, style) { if (place.prefs.style == style) place.prefs else Styles.pick(place.prefs, style) }
    val views = rememberLibraryViews(container)
    val rows = rememberRowLooks(container)
    // Pages, libraries and rows set up on their own don't follow: asked about once, as in Settings.
    val own = remember(look, views, rows) { Styles.state(look, tv = true, views, rows.map { it.key }).changes }
    var asked by remember(style) { mutableStateOf(false) }
    var ask by remember(style) { mutableStateOf<List<StyleChange>?>(null) }
    LaunchedEffect(own) { if (!asked && own.isNotEmpty()) { asked = true; ask = own } }
    val good = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(start = Edge, end = Edge, top = 40.dp, bottom = 34.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Framed(Modifier.weight(0.6f)) { Picture(place, look, sample, style) }
            Column(Modifier.weight(0.4f).verticalScroll(rememberScrollState()).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Kicker(kicker)
                Text(styleName(style), style = MaterialTheme.typography.displaySmall)
                Text(style.detail.text(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                Button(onClick = onDone, modifier = Modifier.focusRequester(good)) { Text(stringResource(R.string.first_run_look_good)) }
                // Nothing on the server to draw the questions' pictures from: they'd show nothing to choose by.
                if (sample == null || sample.front != null) OutlinedButton(onClick = onRest) { Text(stringResource(R.string.first_run_look_rest)) }
                OutlinedButton(onClick = onAnother) { Text(stringResource(R.string.first_run_look_another)) }
            }
        }
        Text(stringResource(R.string.first_run_look_later), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    TakeFocus(good, ask == null)
    ask?.let { changes ->
        StyleEverywhere(container, style, changes) { everywhere -> ask = null; if (everywhere) container.backToStyle(style, changes) }
    }
}

/** What the answers came to: Home with them all, and each on a line that asks it again. [onLeave]: without them. */
@Composable
private fun Result(place: LookPlace, guide: LookGuide, sample: Sample?, chosen: AppStyle?, onDone: () -> Unit, onLeave: () -> Unit) {
    val container = place.container
    val stored = place.prefs
    val draft = guide.answers.on(stored, place.owner)
    val views = rememberLibraryViews(container)
    val rows = rememberRowLooks(container)
    val use = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(start = Edge, end = Edge, top = 40.dp, bottom = 34.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            Column(Modifier.weight(0.56f).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Framed(Modifier.fillMaxWidth()) { Picture(place, draft, sample, draft.style) }
                Text(stringResource(R.string.first_run_look_result), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(0.44f).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.guide_result), style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(R.string.guide_result_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                guide.lines(draft).forEach { q -> Way(stringResource(q.label), value = valueOf(place, q, draft)) { guide.again = true; guide.at = q } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                val kept = GuidedLook.keptApart(stored, draft, views, rows.map { it.key })
                container.changePrefs { guide.answers.on(it, place.owner) }
                if (kept.isEmpty()) onDone() else guide.asking = draft to kept
            }, modifier = Modifier.focusRequester(use)) { Text(stringResource(R.string.guide_use)) }
            OutlinedButton(onClick = onLeave) { Text(if (chosen != null) stringResource(R.string.first_run_look_just, styleName(chosen)) else stringResource(R.string.guide_leave)) }
        }
    }
    TakeFocus(use)
    guide.asking?.let { (now, kept) ->
        LookEverywhere(container, stringResource(R.string.guide_own_title), stringResource(R.string.guide_own_detail), stringResource(R.string.guide_own_use), kept) { everywhere ->
            if (everywhere) container.followEveryPage(kept, now.libraryView)
            guide.asking = null
            onDone()
        }
    }
}

/** A display profile just made (`AppContainer.newProfile`), over everything: as it started, a style from pictures, or every question. */
@Composable
fun NewProfileHost(container: AppContainer) {
    val made by container.newProfile.collectAsState()
    val profile = made?.takeIf { it.userId == container.server.userId } ?: return
    SetupFrame { NewProfileLook(container, profile) { container.newProfile.value = null } }
}

@Composable
internal fun NewProfileLook(container: AppContainer, profile: NewProfile, onDone: () -> Unit) {
    var choosing by remember(profile) { mutableStateOf<ChoosingLook?>(null) }
    val kicker = stringResource(R.string.new_profile, profile.name)
    choosing?.let { return ChooseLook(container, kicker, it, onDone, onBack = { choosing = null }) }
    BackHandler(onBack = onDone)
    val prefs = rememberStoredPrefs(container)
    val sample = rememberHomeSample(container)
    val same = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().padding(start = Edge, end = Edge, top = 40.dp, bottom = 34.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.55f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Framed(Modifier.fillMaxWidth()) { Picture(HomeLook(container, prefs), prefs, sample, SetupLook.current(prefs, tv = true)) }
                Text(stringResource(R.string.new_profile_now), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(0.45f).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Kicker(kicker)
                Text(stringResource(R.string.new_profile_title, profile.name), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(bottom = 8.dp))
                @Composable fun way(name: String, detail: Int, modifier: Modifier = Modifier, onClick: () -> Unit) = ListItem(
                    selected = false, onClick = onClick, headlineContent = { Text(name, style = MaterialTheme.typography.titleLarge) }, supportingContent = { Text(stringResource(detail)) },
                    colors = androidx.tv.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f)),
                    modifier = modifier.widthIn(max = 480.dp),
                )
                way(stringResource(R.string.new_profile_same, profile.from), when (profile.start) {
                    NewProfile.Start.IN_USE -> R.string.new_profile_same_in_use
                    NewProfile.Start.OTHER -> R.string.new_profile_same_other
                    NewProfile.Start.DEFAULTS -> R.string.new_profile_same_defaults
                }, Modifier.focusRequester(same), onDone)
                way(stringResource(R.string.new_profile_style), R.string.new_profile_style_detail) { choosing = ChoosingLook() }
                if (sample == null || sample.front != null) way(stringResource(R.string.new_profile_help), R.string.new_profile_help_detail) { choosing = ChoosingLook(LookGuide()) }
            }
        }
        Text(stringResource(R.string.first_run_look_later), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    TakeFocus(same)
}
