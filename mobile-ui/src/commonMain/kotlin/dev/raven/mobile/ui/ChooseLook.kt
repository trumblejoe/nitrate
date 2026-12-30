package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.raven.android.AppContainer
import dev.raven.android.NewProfile
import dev.raven.android.words.text
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PhoneGuide
import dev.raven.core.pages.PhoneQuestion
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.StyleSuggestion
import dev.raven.core.pages.Styles
import dev.raven.core.setup.SetupLook
import dev.raven.core.setup.SetupStep
import dev.raven.mobile.platform.PlatformBackHandler
import dev.raven.mobile.platform.windowSizeDp
import dev.raven.mobile.ui.res.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Where choosing a look has got to: a style just [chosen] (null: the styles), and Help me choose's questions while they're open. */
internal class ChoosingLook(guide: LookGuide? = null) {
    var chosen by mutableStateOf<AppStyle?>(null)
    var guide by mutableStateOf(guide)
}

@Composable
private fun storedPrefs(container: AppContainer): DisplayPrefs {
    val user = container.server.userId
    return remember(user) { user?.let { container.displaySettings.prefs(it) } ?: flowOf(DisplayPrefs()) }.collectAsState(LocalDisplayPrefs.current).value
}

/**
 * Choosing a look over the whole screen, from pictures of the user's own Home (`docs/features/settings.md` "Choosing a
 * look"): the styles, then the one chosen (already in use) with Looks good or the questions about the rest of it, and
 * what those came to. In the first-run setup and for a new display profile ([kicker]: which, over the title). [onBack]:
 * out of the first screen; null: there's nothing before it.
 */
@Composable
internal fun ChooseLook(actions: AppActions, kicker: String?, state: ChoosingLook, onDone: () -> Unit, onBack: (() -> Unit)?, onSkipRest: (() -> Unit)? = null) {
    val container = actions.container
    val stored = storedPrefs(container)
    val home = keptHome(actions)
    // Something to draw from; nothing yet, or an empty server, has plain drawings instead.
    val sample = home?.takeIf { it.rows.isNotEmpty() }
    val guide = state.guide
    val chosen = state.chosen
    fun back() {
        when {
            guide != null -> if (!guide.back()) { state.guide = null; if (chosen == null) onBack?.invoke() }
            chosen != null -> state.chosen = null
            else -> onBack?.invoke()
        }
    }
    PlatformBackHandler(enabled = guide != null || chosen != null || onBack != null) { back() }
    when {
        guide != null && guide.at != null -> GuideQuestion(guide, sample, actions, stored, onBack = ::back)
        guide != null -> Result(actions, guide, sample, stored, chosen, onDone) { if (chosen != null) onDone() else { state.guide = null; onBack?.invoke() } }
        chosen != null -> Chosen(actions, chosen, sample, stored, kicker, onDone, onRest = { state.guide = LookGuide(asksStyle = false) }.takeIf { home == null || sample != null }) { state.chosen = null }
        else -> StylesToChoose(actions, sample, stored, kicker, onPick = { state.chosen = it }, onKeep = onDone, onBack, onSkipRest)
    }
}

/** Home with [prefs], or until there's something to draw it from, [style]'s plain drawing. */
@Composable
private fun Picture(actions: AppActions, prefs: DisplayPrefs, sample: HomeSample?, style: AppStyle?) {
    if (sample != null) HomePicture(actions, prefs, sample) else HomeSketch(style ?: AppStyle.GLASS, prefs)
}

/** One picture as large as fits here, in the window's shape. */
@Composable
private fun Framed(modifier: Modifier, content: @Composable () -> Unit) = BoxWithConstraints(modifier, Alignment.Center) {
    val window = windowSizeDp()
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.width(minOf(maxWidth, maxHeight * (window.width / window.height))).clip(shape).border(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.28f), shape)) { content() }
}

@Composable
private fun Kicker(text: String?) { if (text != null) Text(text, style = MaterialTheme.typography.labelLarge, color = accentColor()) }

@Composable
private fun Title(text: String, small: Boolean = false) = Text(
    text, style = if (small) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() },
)

@Composable
private fun About(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The styles as pictures of Home, swiped through; a tap uses one. */
@Composable
private fun StylesToChoose(actions: AppActions, sample: HomeSample?, stored: DisplayPrefs, kicker: String?, onPick: (AppStyle) -> Unit, onKeep: () -> Unit, onBack: (() -> Unit)?, onSkipRest: (() -> Unit)?) {
    val container = actions.container
    val current = SetupLook.current(stored, tv = false)
    var suggestEasy by remember { mutableStateOf(false) }
    // A phone on its side: everything but the pictures in one line.
    val short = windowSizeDp().height < 520.dp
    fun easy(on: Boolean) {
        if (easyStyleDue(stored, on)) suggestEasy = true
        container.changePrefs { it.withEasyMode(on) }
    }
    val ways: @Composable () -> Unit = {
        if (onBack != null) TextButton(onClick = onBack) { Text(stringResource(Res.string.first_run_setup_back)) }
        TextButton(onClick = onKeep) { Text(stringResource(Res.string.first_run_setup_look_keep)) }
        if (onSkipRest != null) TextButton(onClick = onSkipRest) { Text(stringResource(Res.string.first_run_setup_skip_rest)) }
    }
    Column(Modifier.fillMaxSize().padding(vertical = if (short) 8.dp else 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = EDGE), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Kicker(kicker)
                Title(SetupStep.LOOK.title.text(), small = short)
                if (!short) About(stringResource(Res.string.guide_how))
            }
            if (short) {
                TextButton(onClick = { easy(!stored.easyMode) }) { Text(stringResource(if (stored.easyMode) Res.string.first_run_setup_look_easy_on else Res.string.first_run_setup_look_easy_off)) }
                ways()
            }
        }
        val picks = (AppStyle.RECOMMENDED + (AppStyle.entries - AppStyle.RECOMMENDED.toSet())).map { Pick(styleName(it), it.detail.text(), it == current, PhoneGuide(style = it)) }
        key(current) {
            Pictures(picks, short, Modifier.weight(1f).padding(top = 16.dp), ready = true, onPick = { p ->
                val style = p.with.style!!
                container.changePrefs { Styles.pick(it, style) }
                onPick(style)
            }) { p -> Picture(actions, remember(stored, p.with) { Styles.pick(stored, p.with.style!!) }, sample, p.with.style) }
        }
        if (!short) {
            Box(Modifier.widthIn(max = 640.dp).padding(horizontal = 4.dp)) {
                Toggle(stringResource(Res.string.settings_pages_easy_mode), stringResource(Res.string.first_run_setup_look_easy_detail), stored.easyMode, ::easy)
            }
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { ways() }
        }
    }
    if (suggestEasy) EasyStyleSuggestion { take -> suggestEasy = false; container.changePrefs { StyleSuggestion.answer(it, take) } }
}

/** A picture with words and buttons: over them on an upright window, beside them on a wide one. */
@Composable
private fun Beside(wide: Boolean, picture: @Composable (Modifier) -> Unit, words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        picture(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(0.8f).widthIn(max = 480.dp).verticalScroll(rememberScrollState())) { words(); buttons() }
    } else Column(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = 16.dp)) {
        words()
        picture(Modifier.weight(1f).fillMaxWidth().padding(vertical = 18.dp))
        buttons()
    }
}

/** The style just chosen, in use already: Home in it, and whether that's all or the rest is to be chosen too ([onRest]; null: nothing to show the questions with). */
@Composable
private fun Chosen(actions: AppActions, style: AppStyle, sample: HomeSample?, stored: DisplayPrefs, kicker: String?, onDone: () -> Unit, onRest: (() -> Unit)?, onAnother: () -> Unit) {
    val window = windowSizeDp()
    // As it is once the choice is saved, a moment after.
    val look = remember(stored, style) { if (stored.style == style) stored else Styles.pick(stored, style) }
    Beside(window.width > window.height, picture = { m -> Framed(m) { Picture(actions, look, sample, style) } }, words = {
        Kicker(kicker)
        Title(styleName(style))
        About(style.detail.text())
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val each = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            Button(onClick = onDone, each) { Text(stringResource(Res.string.first_run_setup_look_good)) }
            if (onRest != null) OutlinedButton(onClick = onRest, each) { Text(stringResource(Res.string.first_run_setup_look_rest)) }
            TextButton(onClick = onAnother, Modifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.first_run_setup_look_another)) }
        }
    }
}

/** A small picture with a few words beside it, over what there is to choose; on a wide window the choices are beside both. */
@Composable
private fun UnderPicture(picture: @Composable () -> Unit, words: @Composable ColumnScope.() -> Unit, foot: (@Composable () -> Unit)? = null, choices: @Composable ColumnScope.() -> Unit) {
    val window = windowSizeDp()
    val panel: @Composable (Modifier) -> Unit = { m ->
        val shape = RoundedCornerShape(24.dp)
        Column(m.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 14.dp)) { choices() }
            foot?.invoke()
        }
    }
    if (window.width > window.height) Row(Modifier.fillMaxSize().padding(horizontal = EDGE, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Framed(Modifier.weight(1f, fill = false).fillMaxWidth()) { picture() }
            Column(Modifier.padding(top = 10.dp)) { words() }
        }
        panel(Modifier.weight(1f))
    } else Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Framed(Modifier.weight(0.46f).fillMaxHeight()) { picture() }
            Column(Modifier.weight(0.54f), verticalArrangement = Arrangement.spacedBy(6.dp)) { words() }
        }
        // As tall as what there is to choose, the picture having the rest.
        Box(Modifier.heightIn(max = window.height * 0.62f).fillMaxWidth(), Alignment.BottomCenter) { panel(Modifier.widthIn(max = 640.dp).fillMaxWidth()) }
    }
}

/** What the answers came to: Home with them all, and each on a line that asks it again. [onLeave]: without them. */
@Composable
private fun Result(actions: AppActions, guide: LookGuide, sample: HomeSample?, stored: DisplayPrefs, chosen: AppStyle?, onDone: () -> Unit, onLeave: () -> Unit) {
    val container = actions.container
    val store = container.displaySettings
    val user = container.server.userId ?: return
    val light = !(LocalForcedDark.current ?: isSystemInDarkTheme())
    SideEffect { guide.stored = stored; guide.lightMode = light }
    val draft = guide.answers.on(stored)
    val views by remember(user) { store.libraryViews(user) }.collectAsState(emptyMap())
    val rows by remember(user) { store.rowLooks(user) }.collectAsState(emptyList())
    var asking by remember { mutableStateOf<List<StyleChange>?>(null) }
    fun use(everywhere: List<StyleChange>) {
        val answers = guide.answers
        container.saveScope.launch { store.useAnswers(user, answers, everywhere, draft.libraryView) }
        onDone()
    }
    UnderPicture(picture = { Picture(actions, draft, sample, draft.style) }, words = {
        Title(stringResource(Res.string.first_run_setup_look_result))
        About(stringResource(Res.string.first_run_setup_look_result_about))
    }, foot = {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val each = Modifier.weight(1f).heightIn(min = 48.dp)
            OutlinedButton(onClick = onLeave, each) { Text(if (chosen != null) stringResource(Res.string.first_run_setup_look_just, styleName(chosen)) else stringResource(Res.string.guide_leave), textAlign = TextAlign.Center) }
            Button(onClick = {
                val kept = PhoneGuide.keptApart(stored, draft, views, rows.map { it.key })
                if (kept.isEmpty()) use(emptyList()) else asking = kept
            }, each) { Text(stringResource(Res.string.guide_use), textAlign = TextAlign.Center) }
        }
    }) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
            Title(stringResource(Res.string.guide_result), small = true)
            Text(stringResource(Res.string.guide_result_detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PhoneQuestion.asked(draft, light).forEach { q -> Way(stringResource(q.label), answerCalled(q, draft)) { guide.again(q) } }
    }
    asking?.let { kept -> LookEverywhere(kept) { everywhere -> asking = null; if (everywhere != null) use(if (everywhere) kept else emptyList()) } }
}

/** A display profile just made (`AppContainer.newProfile`), over everything: as it started, a style from pictures, or every question. */
@Composable
fun NewProfileHost(actions: AppActions) {
    val made by actions.container.newProfile.collectAsState()
    val profile = made?.takeIf { it.userId == actions.server.userId } ?: return
    PhoneSetupFrame { NewProfileLook(actions, profile) { actions.container.newProfile.value = null } }
}

@Composable
private fun NewProfileLook(actions: AppActions, profile: NewProfile, onDone: () -> Unit) {
    var choosing by remember(profile) { mutableStateOf<ChoosingLook?>(null) }
    choosing?.let { return ChooseLook(actions, profile.name, it, onDone, onBack = { choosing = null }) }
    PlatformBackHandler(enabled = true, onBack = onDone)
    val prefs = storedPrefs(actions.container)
    val home = keptHome(actions)
    val sample = home?.takeIf { it.rows.isNotEmpty() }
    UnderPicture(picture = { Picture(actions, prefs, sample, SetupLook.current(prefs, tv = false)) }, words = {
        Kicker(stringResource(Res.string.new_profile))
        Title(profile.name)
        About(stringResource(Res.string.new_profile_about))
    }) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Title(stringResource(Res.string.new_profile_title, profile.name), small = true)
            NewLook(stringResource(Res.string.new_profile_same, profile.from), stringResource(when (profile.start) {
                NewProfile.Start.IN_USE -> Res.string.new_profile_same_in_use
                NewProfile.Start.OTHER -> Res.string.new_profile_same_other
                NewProfile.Start.DEFAULTS -> Res.string.new_profile_same_defaults
            }), first = true, onDone)
            NewLook(stringResource(Res.string.new_profile_style), stringResource(Res.string.new_profile_style_detail)) { choosing = ChoosingLook() }
            if (home == null || sample != null) NewLook(stringResource(Res.string.new_profile_help), stringResource(Res.string.new_profile_help_detail)) { choosing = ChoosingLook(LookGuide()) }
        }
    }
}

@Composable
private fun NewLook(name: String, detail: String, first: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f)).then(if (first) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Chevron()
    }
}
