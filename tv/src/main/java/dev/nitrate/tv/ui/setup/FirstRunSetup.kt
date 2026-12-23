package dev.nitrate.tv.ui.setup

import dev.nitrate.android.words.text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.backup.RestorePreview
import dev.nitrate.core.backup.BackupSummary
import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.GroupSuggestion
import dev.nitrate.core.pages.MenuGroups
import dev.nitrate.core.pages.MenuLayout
import dev.nitrate.core.pages.MenuStops
import dev.nitrate.core.pages.StyleSuggestion
import dev.nitrate.core.pages.Styles
import dev.nitrate.core.playback.SoundOutput
import dev.nitrate.core.playback.SpeakerLayout
import dev.nitrate.core.playback.Speakers
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.setup.FirstRunSetup
import dev.nitrate.core.setup.SetupFacts
import dev.nitrate.core.setup.SetupLook
import dev.nitrate.core.setup.SetupStep
import dev.nitrate.tv.ui.home.MenuCatalog
import dev.nitrate.tv.ui.pages.changePrefs
import dev.nitrate.tv.ui.pages.libraries
import dev.nitrate.tv.ui.pages.styleName
import dev.nitrate.tv.ui.pages.useLibraryView
import dev.nitrate.tv.ui.pages.rememberStoredPrefs
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** What the setup needs, read once as it starts. */
internal data class SetupData(
    val steps: List<SetupStep>,
    val accounts: List<dev.nitrate.core.model.SavedAccount>,
    val backups: List<BackupSummary>,
    val output: SoundOutput?,
    val suggestions: List<GroupSuggestion>,
    /** Surround formats passed through here that the sound timing check would time. */
    val timing: List<String> = emptyList(),
)

/**
 * The first-run setup (core `setup/FirstRunSetup`), full screen over everything once signed in, when
 * `AppContainer.setup` says it's due (the first sign-in on this TV, or Settings → Set up this device
 * again). One step at a time, each skippable, Back to the one before; the backup offer, the speakers
 * question and update offers wait while it shows.
 */
@Composable
fun FirstRunSetupHost(
    container: AppContainer,
    catalog: MenuCatalog?,
    /** "Check now" on the sound timing step: the setup closes and the check starts. */
    onSoundTiming: () -> Unit = {},
    /** "Run the checks now" on the last page: the setup closes and the Checkup's Run what's due starts. */
    onRunChecks: () -> Unit = {},
    onSignInAgain: (dev.nitrate.core.model.SavedAccount) -> Unit,
) {
    val active by container.setup.active.collectAsState()
    if (!active) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val output by dev.nitrate.android.playback.SoundOutputs.current(context).collectAsState()
    val prefs = rememberStoredPrefs(container)
    val data by produceState<SetupData?>(null) {
        value = gather(container, catalog, prefs) { output }
    }
    val d = data
    SetupFrame {
        if (d == null) {
            Text(stringResource(R.string.first_run_getting_ready), style = MaterialTheme.typography.headlineMedium)
            return@SetupFrame
        }
        SetupSteps(container, d, catalog, onSignInAgain, onSoundTiming = onSoundTiming, onRunChecks = onRunChecks)
    }
}

/** Reads which steps apply: profiles, the backup offer (waiting a few seconds for it), the speakers, the menu. */
internal suspend fun gather(container: AppContainer, catalog: MenuCatalog?, prefs: DisplayPrefs, output: () -> SoundOutput?): SetupData {
    val accounts = runCatching { container.server.savedAccounts() }.getOrDefault(emptyList())
    val locked = runCatching { container.profiles.locked.first() }.getOrDefault(emptySet())
    // The backup offer comes after a look at the server: a few seconds at most.
    kotlinx.coroutines.withTimeoutOrNull(5_000) {
        combine(container.backups.offer, container.backups.settled) { o, s -> o != null || s }.first { it }
    }
    val backups = container.setupBackups()
    // The sound output is known a moment after start.
    kotlinx.coroutines.delay(300)
    val settings = container.playbackSettings.settings.first()
    val o = output()
    val askSound = settings.upmixStereo && Speakers.shouldAsk(o, settings.speakerLayouts, emptyMap(), System.currentTimeMillis())
    val libraries = catalog?.entries?.filterKeys { it.startsWith("library:") }?.mapValues { it.value.label }.orEmpty()
    val suggestions = MenuGroups.suggest(libraries, prefs.tvMenuGroups, prefs.tvGroupSuggestionsDismissed)
    // Surround passed through here, and the Companion to name a file of each (checked when the step shows).
    val timing = dev.nitrate.core.playback.SoundTiming.toCheck(container.capabilities)
        .takeIf { it.isNotEmpty() && runCatching { container.server.companion() }.getOrNull()?.features?.contains("formats") == true }
        .orEmpty()
    // How it's wired, worked out before the step shows (the networked receiver answers within a few seconds).
    runCatching { container.detectWiring() }
    val questions = container.setupQuestions(tv = true)
    val facts = SetupFacts(
        askLook = SetupStep.LOOK in questions,
        askSubtitles = SetupStep.SUBTITLES in questions,
        askSpoilers = SetupStep.SPOILERS in questions,
        wiring = o == null || o.kind == dev.nitrate.core.playback.OutputKind.HDMI || o.kind == dev.nitrate.core.playback.OutputKind.HDMI_ARC || o.kind == dev.nitrate.core.playback.OutputKind.HDMI_EARC,
        tv = true,
        profilesToAsk = accounts.size > 1 || locked.isNotEmpty(),
        backupsOffered = backups.isNotEmpty(),
        askSound = askSound,
        menuSuggestions = suggestions.isNotEmpty(),
        soundTiming = timing.isNotEmpty(),
    )
    return SetupData(FirstRunSetup.steps(facts, container.setup.only.value), accounts, backups, o, suggestions, timing)
}

/** Full screen, dark, the step in a readable column. */
@Composable
internal fun SetupFrame(content: @Composable () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(horizontal = 72.dp, vertical = 48.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) { content() }
        }
    }
}

@Composable
internal fun SetupSteps(
    container: AppContainer,
    data: SetupData,
    catalog: MenuCatalog?,
    onSignInAgain: (dev.nitrate.core.model.SavedAccount) -> Unit,
    startAt: SetupStep? = null,
    onSoundTiming: () -> Unit = {},
    onRunChecks: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var index by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(startAt?.let { data.steps.indexOf(it).coerceAtLeast(0) } ?: 0) }
    val step = data.steps[index.coerceIn(data.steps.indices)]
    fun next() { if (index < data.steps.lastIndex) index++ }
    fun finish() = scope.launch { container.setup.finish() }
    BackHandler(enabled = index > 0) { index-- }
    val primary = remember(step) { FocusRequester() }
    // The look step's way on without choosing: takes focus when the look is the user's own.
    val keep = remember(step) { FocusRequester() }

    FirstRunSetup.progress(data.steps, step)?.let { Text(it.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Text(step.title.text(), style = MaterialTheme.typography.displaySmall)
    when (step) {
        SetupStep.PROFILE -> ProfileStep(container, data, primary, onSignInAgain) { next() }
        SetupStep.COPY_SETTINGS -> CopyStep(container, data, primary) { next() }
        SetupStep.LOOK -> LookStep(container, primary, keep) { next() }
        SetupStep.SUBTITLES -> SubtitlesStep(container)
        SetupStep.SPOILERS -> SpoilersStep(container, primary) { next() }
        SetupStep.WIRING -> WiringStep(container, primary) { next() }
        SetupStep.SOUND -> SoundStep(container, data.output, primary) { next() }
        SetupStep.SOUND_TIMING -> SoundTimingStep(data, primary, onCheck = { scope.launch { container.setup.finish(); onSoundTiming() } })
        SetupStep.MENU -> MenuStep(container, data, catalog, primary) { next() }
        SetupStep.DONE -> DoneStep(container, primary, onRunChecks = { scope.launch { container.setup.finish(); onRunChecks() } }) { finish() }
    }
    // The way out of every step: on to the next (or, at the start, out of the setup altogether).
    if (step != SetupStep.DONE) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
        if (index > 0) OutlinedButton(onClick = { index-- }) { Text(stringResource(R.string.first_run_back)) }
        // On Subtitles it's Next: what's chosen there is already saved.
        if (step == SetupStep.SUBTITLES) Button(onClick = { next() }, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.first_run_next)) }
        else OutlinedButton(onClick = {
            // Skipping the backup offer answers it as "Start fresh": nothing is pushed until it's answered.
            if (step == SetupStep.COPY_SETTINGS) scope.launch { container.backups.notNow() }
            if (step == SetupStep.SOUND) data.output?.let { o -> scope.launch { container.playbackSettings.update { it.copy(speakerAskLater = Speakers.askLater(it.speakerAskLater, o, System.currentTimeMillis())) } } }
            next()
        }, modifier = Modifier.focusRequester(keep)) { Text(stringResource(if (step == SetupStep.LOOK) R.string.first_run_look_keep else R.string.first_run_skip)) }
        OutlinedButton(onClick = { if (step == SetupStep.COPY_SETTINGS) scope.launch { container.backups.notNow() }; finish() }) { Text(stringResource(R.string.first_run_skip_rest)) }
    }
    LaunchedEffect(step) { kotlinx.coroutines.delay(80); runCatching { primary.requestFocus() } }
}

@Composable
private fun Intro(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ProfileStep(container: AppContainer, data: SetupData, primary: FocusRequester, onSignInAgain: (dev.nitrate.core.model.SavedAccount) -> Unit, onNext: () -> Unit) {
    val current = container.server.currentAccountKey
    val me = data.accounts.firstOrNull { it.key == current }
    var switching by remember { mutableStateOf(false) }
    Intro(stringResource(R.string.first_run_signed_in_as, me?.userName ?: stringResource(R.string.first_run_you)))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onClick = onNext, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.first_run_continue_as, me?.userName ?: stringResource(R.string.first_run_me))) }
        if (data.accounts.size > 1) OutlinedButton(onClick = { switching = true }) { Text(stringResource(R.string.first_run_someone_else)) }
    }
    if (switching) dev.nitrate.tv.ui.profiles.QuickSwitchDialog(container, onOpened = onNext, onSignInAgain = onSignInAgain, onDismiss = { switching = false })
}

@Composable
private fun CopyStep(container: AppContainer, data: SetupData, primary: FocusRequester, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val unreadable = stringResource(R.string.first_run_backup_unreadable)
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    data.backups.forEachIndexed { i, b ->
        ListItem(
            selected = false,
            onClick = { message = null; scope.launch { preview = runCatching { container.backups.preview(b) }.getOrNull() ?: run { message = unreadable; null } } },
            headlineContent = { Text(dev.nitrate.tv.ui.settings.title(b, container.backups.deviceId), style = MaterialTheme.typography.titleLarge) },
            supportingContent = { Text(stringResource(R.string.first_run_backup_line, b.appLabel.text(), b.model, dev.nitrate.tv.ui.settings.age(b.savedAtMs))) },
            modifier = Modifier.widthIn(max = 900.dp).then(if (i == 0) Modifier.focusRequester(primary) else Modifier),
        )
    }
    Button(onClick = { scope.launch { container.backups.notNow(); onNext() } }) { Text(stringResource(R.string.first_run_start_fresh)) }
    preview?.let { p ->
        dev.nitrate.tv.ui.settings.DifferencesDialog(p, onApply = { scope.launch { container.backups.apply(p); preview = null; onNext() } }, onBack = { preview = null })
    }
}

/**
 * How Nitrate looks: a few styles down the left, the focused one drawn on the right; OK uses it and goes on. More
 * styles opens the full picker, and Easy mode is offered under them.
 */
@Composable
private fun LookStep(container: AppContainer, primary: FocusRequester, keep: FocusRequester, onNext: () -> Unit) {
    val prefs = rememberStoredPrefs(container)
    val current = SetupLook.current(prefs, tv = true)
    val styles = SetupLook.styles(prefs, tv = true)
    var shown by remember { mutableStateOf(current ?: AppStyle.GLASS) }
    var more by remember { mutableStateOf(false) }
    var suggestEasy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Pair<AppStyle, List<dev.nitrate.core.pages.StyleChange>>?>(null) }
    val user = container.server.userId
    val views by remember(user) { user?.let { container.displaySettings.libraryViews(it) } ?: kotlinx.coroutines.flow.flowOf(emptyMap()) }.collectAsState(emptyMap())
    fun pick(style: AppStyle) {
        container.changePrefs { Styles.pick(it, style) }
        // Pages and libraries set up on their own don't follow: asked about, as in Settings.
        val own = Styles.state(Styles.pick(prefs, style), tv = true, views).changes
        if (own.isEmpty()) onNext() else ask = style to own
    }
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(0.38f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            styles.forEach { s ->
                androidx.tv.material3.DenseListItem(
                    selected = s == current,
                    onClick = { pick(s) },
                    modifier = Modifier.then(if (s == current) Modifier.focusRequester(primary) else Modifier).onFocusChanged { if (it.isFocused) shown = s },
                    leadingContent = { dev.nitrate.tv.ui.theme.ThemeSwatch(s.theme ?: prefs.appTheme) },
                    headlineContent = { Text(styleName(s)) },
                    trailingContent = if (s == current) ({ Text(stringResource(R.string.style_in_use), style = MaterialTheme.typography.labelMedium) }) else null,
                )
            }
            androidx.tv.material3.DenseListItem(selected = false, onClick = { more = true }, headlineContent = { Text(stringResource(R.string.first_run_look_more)) }, trailingContent = { Text("›") })
            ListItem(
                selected = false,
                onClick = {
                    if (StyleSuggestion.due(prefs, prefs.withEasyMode(!prefs.easyMode))) suggestEasy = true
                    container.changePrefs { it.withEasyMode(!it.easyMode) }
                },
                headlineContent = { Text(stringResource(R.string.pages_easy_mode)) },
                supportingContent = { Text(stringResource(R.string.pages_easy_mode_detail)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = prefs.easyMode, onCheckedChange = null) },
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Column(Modifier.weight(0.62f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            dev.nitrate.showviews.look.StylePreview(shown, Modifier.fillMaxWidth(), own = prefs.appTheme)
            Text(styleName(shown), style = MaterialTheme.typography.titleLarge)
            Text(shown.detail.text(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.first_run_look_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (current == null) LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { keep.requestFocus() } }
    if (more) Dialog(onDismissRequest = { more = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        dev.nitrate.tv.ui.pages.StylePicker(current, prefs.appTheme, onPick = { pick(it) }, onClose = { more = false })
    }
    if (suggestEasy) dev.nitrate.tv.ui.pages.EasyStyleSuggestion { take -> suggestEasy = false; container.changePrefs { StyleSuggestion.answer(it, take) } }
    ask?.let { (style, own) ->
        dev.nitrate.tv.ui.pages.StyleEverywhere(container, style, own) { everywhere ->
            ask = null
            if (everywhere) { container.changePrefs { Styles.reset(it) }; container.useLibraryView(own.libraries(), style) }
            onNext()
        }
    }
}

/** Subtitles' look, size and colour, each change shown on the sample at once; everything else is in Settings → Subtitles. */
@Composable
private fun SubtitlesStep(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val st = settings?.subtitleStyle ?: return
    fun change(f: (SubtitleStyle) -> SubtitleStyle) { scope.launch { container.playbackSettings.update { it.copy(subtitleStyle = f(it.subtitleStyle)) } } }
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(0.45f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            dev.nitrate.tv.ui.settings.SubtitleLookRow(st, null, change = ::change)
            dev.nitrate.tv.ui.settings.SubtitleSizeRow(st, ::change)
            dev.nitrate.tv.ui.settings.SubtitleColourRow(st, ::change)
            Text(stringResource(R.string.first_run_subtitles_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
        }
        dev.nitrate.tv.ui.settings.SubtitleSampleCard(st, Modifier.weight(0.55f))
    }
}

/** Whether to hide what gives unwatched titles away, each answer with what it means; the one in use marked and focused. */
@Composable
private fun SpoilersStep(container: AppContainer, primary: FocusRequester, onNext: () -> Unit) {
    val prefs = rememberStoredPrefs(container)
    // As it stood when the step opened, so the mark doesn't jump on the way out.
    val now = remember { prefs.hideSpoilers }
    listOf(
        Triple(true, R.string.first_run_spoilers_hide, R.string.first_run_spoilers_hide_detail),
        Triple(false, R.string.first_run_spoilers_show, R.string.first_run_spoilers_show_detail),
    ).forEach { (hide, label, detail) ->
        ListItem(
            selected = hide == now,
            onClick = { container.changePrefs { it.copy(hideSpoilers = hide, spoilersAsked = true) }; onNext() },
            headlineContent = { Text(stringResource(label), style = MaterialTheme.typography.titleLarge) },
            supportingContent = { Text(stringResource(detail)) },
            trailingContent = if (hide == now) ({ Text("✓") }) else null,
            modifier = Modifier.widthIn(max = 900.dp).then(if (hide == now) Modifier.focusRequester(primary) else Modifier),
        )
    }
    Text(stringResource(R.string.first_run_spoilers_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SoundStep(container: AppContainer, output: SoundOutput?, primary: FocusRequester, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    val o = output ?: return run { Intro(stringResource(R.string.first_run_no_output)); Button(onClick = onNext, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.first_run_next)) } }
    Intro(stringResource(R.string.first_run_what_connected, o.label.text()))
    SpeakerLayout.entries.chunked(3).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { l ->
                ListItem(
                    selected = false,
                    onClick = { scope.launch { container.playbackSettings.update { it.copy(speakerLayouts = it.speakerLayouts + (o.key to l)) }; onNext() } },
                    headlineContent = { Text(l.label.text(), style = MaterialTheme.typography.titleLarge) },
                    supportingContent = { Text(l.detail.text(), maxLines = 3) },
                    modifier = Modifier.weight(1f).then(if (l == SpeakerLayout.FIVE_ONE) Modifier.focusRequester(primary) else Modifier),
                )
            }
        }
    }
}

/** How the box is wired: what was found marked and focused; choosing the one found keeps following what's found. */
@Composable
private fun WiringStep(container: AppContainer, primary: FocusRequester, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
    // The top line: whether HDR reaches the TV, live, where the box can tell (the found wiring is marked
    // on its choice below); else what was found, or the question.
    val hdr = dev.nitrate.tv.ui.settings.rememberDisplayHdr()
    when {
        hdr == null -> Intro(settings.wiringFound?.let { stringResource(R.string.first_run_wiring_found, it.source.label.text(), it.label.text()) } ?: stringResource(R.string.first_run_wiring_choose))
        hdr.isEmpty() -> Text(stringResource(R.string.first_run_no_hdr_warning), style = MaterialTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color(0xFFFFB74D))
        else -> Text(stringResource(R.string.first_run_hdr_reaches, hdr.sorted().joinToString(", ")), style = MaterialTheme.typography.titleMedium, color = androidx.compose.ui.graphics.Color(0xFF81C784))
    }
    dev.nitrate.tv.ui.settings.WiringChoices(settings.wiringFound, settings.wiring, primary) { w ->
        scope.launch {
            container.playbackSettings.update { it.copy(wiring = w.takeIf { c -> c != it.wiringFound?.wiring }) }
            onNext()
        }
    }
}

/** The sound timing check, now (the setup ends and it starts), or Skip for later (Settings → Tools). */
@Composable
private fun SoundTimingStep(data: SetupData, primary: FocusRequester, onCheck: () -> Unit) {
    val names = data.timing.map { dev.nitrate.core.playback.codecLabel(it) }
    Intro(stringResource(R.string.first_run_timing_intro))
    Text(
        stringResource(R.string.first_run_timing_detail, names.joinToString(" · "), dev.nitrate.core.playback.SoundTiming.minutes(names.size)),
        style = MaterialTheme.typography.titleMedium,
    )
    Button(onClick = onCheck, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.first_run_check_now)) }
}

@Composable
private fun MenuStep(container: AppContainer, data: SetupData, catalog: MenuCatalog?, primary: FocusRequester, onNext: () -> Unit) {
    val prefs = rememberStoredPrefs(container)
    var chosen by remember { mutableStateOf(data.suggestions.map { it.key }.toSet()) }
    val c = catalog
    data.suggestions.forEachIndexed { i, s ->
        val on = s.key in chosen
        ListItem(
            selected = false,
            onClick = { chosen = if (on) chosen - s.key else chosen + s.key },
            headlineContent = { Text(stringResource(R.string.first_run_create_group, s.name), style = MaterialTheme.typography.titleLarge) },
            supportingContent = { Text(s.stops.mapNotNull { c?.entries?.get(it)?.label }.joinToString(", ")) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
            modifier = Modifier.widthIn(max = 900.dp).then(if (i == 0) Modifier.focusRequester(primary) else Modifier),
        )
    }
    if (c != null) {
        val after = tidied(prefs, c, data.suggestions.filter { it.key in chosen })
        val available = c.available(after)
        val arranged = MenuStops.linear(MenuStops.arrange(after.tvMenuStops, available, c.defaults))
        val more = MenuLayout.more(after.tvMoreStops, c.moreDefaults, available, after.tvMenuGroups)
        val main = MenuLayout.main(arranged, after.tvMenuGroups, more)
        Text(stringResource(R.string.first_run_your_menu, main.mapNotNull { c.entry(it, after)?.label }.joinToString("  ·  ")), style = MaterialTheme.typography.titleMedium)
        if (more.isNotEmpty()) Text(stringResource(R.string.first_run_in_more, more.mapNotNull { c.entry(it, after)?.label }.joinToString(", ")), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onClick = {
            if (c != null) container.changePrefs { p -> tidied(p, c, data.suggestions.filter { it.key in chosen }) }
            onNext()
        }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.first_run_tidy_up)) }
        OutlinedButton(onClick = onNext) { Text(stringResource(R.string.first_run_keep_as_is)) }
    }
}

/** [prefs] with the [chosen] suggestions made into groups, where their first library was in the menu. */
private fun tidied(prefs: DisplayPrefs, catalog: MenuCatalog, chosen: List<GroupSuggestion>): DisplayPrefs = chosen.fold(prefs) { p, s ->
    val arranged = MenuStops.linear(MenuStops.arrange(p.tvMenuStops, catalog.available(p), catalog.defaults))
    MenuGroups.make(p, s.name, s.stops, arranged)
}

@Composable
private fun DoneStep(container: AppContainer, primary: FocusRequester, onRunChecks: () -> Unit, onFinish: () -> Unit) {
    // The checks this TV would run now (from what's kept here, no server question), and roughly how long.
    val due by produceState<List<dev.nitrate.core.setup.CheckupItem>?>(null) {
        value = runCatching { dev.nitrate.core.setup.Checkup.runOrder(dev.nitrate.core.setup.Checkup.items(container.checkupFacts(tv = true, askClips = false))) }.getOrDefault(emptyList())
    }
    // What you get, as Your setup sees it now; the checks below confirm it.
    Intro(stringResource(R.string.first_run_your_setup))
    val settings by container.playbackSettings.settings.collectAsState(null)
    val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
    val display = dev.nitrate.tv.ui.settings.rememberDisplaySeen()
    settings?.let { s ->
        dev.nitrate.core.playback.YourSetup.verdicts(display, output, s).forEach { v ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    v.mark, style = MaterialTheme.typography.titleMedium,
                    color = when (v.state) {
                        dev.nitrate.core.playback.YourSetup.State.GOOD -> androidx.compose.ui.graphics.Color(0xFF81C784)
                        dev.nitrate.core.playback.YourSetup.State.FIX -> androidx.compose.ui.graphics.Color(0xFFFFB74D)
                        dev.nitrate.core.playback.YourSetup.State.NOT_SURE -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.width(28.dp),
                )
                Text(v.area.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(160.dp))
                // Where it came from beside it ("read from the TV", "measured by your phone"…).
                Text(v.brief.text(), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    Text(
        stringResource(R.string.first_run_change_later),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
    )
    val checks = due.orEmpty()
    // The parts a phone can do: said beside the offer (the Checkup's Check with your phone asks it).
    if (checks.any { it.part in dev.nitrate.core.setup.PhoneCheck.PARTS }) Text(
        stringResource(R.string.first_run_with_phone, dev.nitrate.core.setup.PhoneCheck.TITLE.text()),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 12.dp)) {
        if (checks.isNotEmpty()) {
            Button(onClick = onRunChecks, modifier = Modifier.focusRequester(primary)) {
                Text(stringResource(R.string.first_run_run_checks, checks.size, dev.nitrate.core.setup.Checkup.minutes(checks)))
            }
            OutlinedButton(onClick = onFinish) { Text(stringResource(R.string.first_run_later)) }
        } else {
            Button(onClick = onFinish, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.first_run_start_watching)) }
        }
    }
    // Focus once the button it lands on is known.
    LaunchedEffect(due != null) { if (due != null) { kotlinx.coroutines.delay(60); runCatching { primary.requestFocus() } } }
}
