package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.android.backup.RestorePreview
import dev.nitrate.core.backup.BackupSummary
import dev.nitrate.core.model.SavedAccount
import dev.nitrate.core.playback.SoundOutput
import dev.nitrate.core.playback.SpeakerLayout
import dev.nitrate.core.playback.Speakers
import dev.nitrate.core.setup.FirstRunSetup
import dev.nitrate.core.setup.SetupFacts
import dev.nitrate.core.setup.SetupLook
import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.StyleSuggestion
import dev.nitrate.core.pages.Styles
import dev.nitrate.mobile.ui.res.first_run_setup_done_look
import dev.nitrate.mobile.ui.res.first_run_setup_done_look_where
import dev.nitrate.mobile.ui.res.first_run_setup_look_keep
import dev.nitrate.mobile.ui.res.first_run_setup_look_later
import dev.nitrate.mobile.ui.res.first_run_setup_look_more
import dev.nitrate.mobile.ui.res.first_run_setup_spoilers_hide
import dev.nitrate.mobile.ui.res.first_run_setup_spoilers_hide_detail
import dev.nitrate.mobile.ui.res.first_run_setup_spoilers_later
import dev.nitrate.mobile.ui.res.first_run_setup_spoilers_show
import dev.nitrate.mobile.ui.res.first_run_setup_spoilers_show_detail
import dev.nitrate.mobile.ui.res.first_run_setup_subtitles_later
import dev.nitrate.mobile.ui.res.settings_pages_easy_mode
import dev.nitrate.mobile.ui.res.settings_pages_easy_mode_detail
import dev.nitrate.core.setup.SetupStep
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.first_run_setup_back
import dev.nitrate.mobile.ui.res.first_run_setup_backup_line
import dev.nitrate.mobile.ui.res.first_run_setup_backup_read_failed
import dev.nitrate.mobile.ui.res.first_run_setup_change_later
import dev.nitrate.mobile.ui.res.first_run_setup_connected_to
import dev.nitrate.mobile.ui.res.first_run_setup_continue_as
import dev.nitrate.mobile.ui.res.first_run_setup_done_checks
import dev.nitrate.mobile.ui.res.first_run_setup_done_checks_where
import dev.nitrate.mobile.ui.res.first_run_setup_done_copy
import dev.nitrate.mobile.ui.res.first_run_setup_done_copy_where
import dev.nitrate.mobile.ui.res.first_run_setup_done_setup
import dev.nitrate.mobile.ui.res.first_run_setup_done_setup_where
import dev.nitrate.mobile.ui.res.first_run_setup_done_speakers
import dev.nitrate.mobile.ui.res.first_run_setup_done_speakers_where
import dev.nitrate.mobile.ui.res.first_run_setup_getting_ready
import dev.nitrate.mobile.ui.res.first_run_setup_me
import dev.nitrate.mobile.ui.res.first_run_setup_next
import dev.nitrate.mobile.ui.res.first_run_setup_no_audio
import dev.nitrate.mobile.ui.res.first_run_setup_open
import dev.nitrate.mobile.ui.res.first_run_setup_open_failed
import dev.nitrate.mobile.ui.res.first_run_setup_pin_title
import dev.nitrate.mobile.ui.res.first_run_setup_pin_wrong
import dev.nitrate.mobile.ui.res.first_run_setup_signed_in_as
import dev.nitrate.mobile.ui.res.first_run_setup_skip
import dev.nitrate.mobile.ui.res.first_run_setup_skip_rest
import dev.nitrate.mobile.ui.res.first_run_setup_start_fresh
import dev.nitrate.mobile.ui.res.first_run_setup_start_watching
import dev.nitrate.mobile.ui.res.first_run_setup_you
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

/** What the setup needs, read once as it starts. */
data class PhoneSetupData(
    val steps: List<SetupStep>,
    val accounts: List<SavedAccount>,
    val backups: List<BackupSummary>,
    val output: SoundOutput?,
)

/**
 * The first-run setup (core `setup/FirstRunSetup`) on a phone or tablet: full-screen pages, one step
 * at a time, each skippable, Back to the one before; shown when `AppContainer.setup` says it's due
 * (the first sign-in here, or Settings → Set up this device again). The backup offer, speakers
 * question and update offers wait while it shows.
 */
@Composable
fun FirstRunSetupHost(container: AppContainer) {
    val active by container.setup.active.collectAsState()
    if (!active) return
    val output by dev.nitrate.mobile.platform.rememberSoundOutput()
    val data by produceState<PhoneSetupData?>(null) {
        val accounts = runCatching { container.server.savedAccounts() }.getOrDefault(emptyList())
        val locked = runCatching { container.profiles.locked.first() }.getOrDefault(emptySet())
        // The backup offer comes after a look at the server: a few seconds at most.
        kotlinx.coroutines.withTimeoutOrNull(5_000) {
            combine(container.backups.offer, container.backups.settled) { o, s -> o != null || s }.first { it }
        }
        val backups = container.setupBackups()
        kotlinx.coroutines.delay(300)
        val settings = container.playbackSettings.settings.first()
        val o = output
        val questions = container.setupQuestions(tv = false)
        val facts = SetupFacts(
            tv = false,
            askLook = SetupStep.LOOK in questions,
            askSubtitles = SetupStep.SUBTITLES in questions,
            askSpoilers = SetupStep.SPOILERS in questions,
            profilesToAsk = accounts.size > 1 || locked.isNotEmpty(),
            backupsOffered = backups.isNotEmpty(),
            askSound = settings.upmixStereo && Speakers.shouldAsk(o, settings.speakerLayouts, emptyMap(), dev.nitrate.android.nowMs()),
            menuSuggestions = false,
        )
        value = PhoneSetupData(FirstRunSetup.steps(facts, container.setup.only.value), accounts, backups, o)
    }
    PhoneSetupFrame {
        val d = data
        if (d == null) Text(stringResource(Res.string.first_run_setup_getting_ready), Modifier.padding(24.dp), style = MaterialTheme.typography.headlineSmall)
        else PhoneSetupSteps(container, d)
    }
}

/** Full screen over everything, the step in a readable column. */
@Composable
fun PhoneSetupFrame(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) { content() }
        }
    }
}

/** The step, scrolling where it's taller than the screen, above its buttons, which stay in view at the foot. */
@Composable
fun PhoneSetupSteps(container: AppContainer, data: PhoneSetupData, startAt: SetupStep? = null) {
    val scope = rememberCoroutineScope()
    var index by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(startAt?.let { data.steps.indexOf(it).coerceAtLeast(0) } ?: 0) }
    val step = data.steps[index.coerceIn(data.steps.indices)]
    fun next() { if (index < data.steps.lastIndex) index++ }
    fun finish() = scope.launch { container.setup.finish() }
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = index > 0) { index-- }

    Column(Modifier.fillMaxSize()) {
        // Each step opens at its top.
        androidx.compose.runtime.key(step) {
            Column(Modifier.weight(1f).fillMaxWidth().fadingScroll().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Spacer(Modifier.height(24.dp))
                FirstRunSetup.progress(data.steps, step)?.let { Text(it.text(), style = MaterialTheme.typography.labelLarge, color = accentColor()) }
                Text(step.title.text(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                when (step) {
                    SetupStep.PROFILE -> PhoneProfileStep(container, data) { next() }
                    SetupStep.COPY_SETTINGS -> PhoneCopyStep(container, data) { next() }
                    SetupStep.LOOK -> PhoneLookStep(container) { next() }
                    SetupStep.SUBTITLES -> PhoneSubtitlesStep(container)
                    SetupStep.SPOILERS -> PhoneSpoilersStep(container) { next() }
                    SetupStep.SOUND -> PhoneSoundStep(container, data.output) { next() }
                    SetupStep.MENU, SetupStep.SOUND_TIMING, SetupStep.WIRING -> next()
                    SetupStep.DONE -> PhoneDoneStep()
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp)) {
            // Where the step's choices don't lead on by themselves, the button that does.
            if (step == SetupStep.SUBTITLES) PillButton(stringResource(Res.string.first_run_setup_next), null, primary = true, onClick = ::next, modifier = Modifier.fillMaxWidth())
            if (step == SetupStep.DONE) PillButton(stringResource(Res.string.first_run_setup_start_watching), null, primary = true, onClick = { finish() }, modifier = Modifier.fillMaxWidth())
            if (step != SetupStep.DONE) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (index > 0) TextButton(onClick = { index-- }) { Text(stringResource(Res.string.first_run_setup_back)) }
                // Subtitles has its own Next: what's chosen there is already saved.
                if (step != SetupStep.SUBTITLES) TextButton(onClick = {
                    // Skipping the backup offer answers it as "Start fresh": nothing is pushed until it's answered.
                    if (step == SetupStep.COPY_SETTINGS) scope.launch { container.backups.notNow() }
                    if (step == SetupStep.SOUND) data.output?.let { o -> scope.launch { container.playbackSettings.update { it.copy(speakerAskLater = Speakers.askLater(it.speakerAskLater, o, dev.nitrate.android.nowMs())) } } }
                    next()
                }) { Text(stringResource(if (step == SetupStep.LOOK) Res.string.first_run_setup_look_keep else Res.string.first_run_setup_skip)) }
                TextButton(onClick = { if (step == SetupStep.COPY_SETTINGS) scope.launch { container.backups.notNow() }; finish() }) { Text(stringResource(Res.string.first_run_setup_skip_rest)) }
            }
        }
    }
}

@Composable
private fun SetupIntro(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** How Nitrate looks: Easy mode, then a few styles as pictures (a tap uses one and goes on), the rest under More styles. */
@Composable
private fun PhoneLookStep(container: AppContainer, onNext: () -> Unit) {
    val user = container.server.userId
    val prefs by remember(user) { user?.let { container.displaySettings.prefs(it) } ?: kotlinx.coroutines.flow.flowOf(DisplayPrefs()) }.collectAsState(LocalDisplayPrefs.current)
    val current = SetupLook.current(prefs, tv = false)
    var more by remember { mutableStateOf(false) }
    var suggestEasy by remember { mutableStateOf(false) }
    fun pick(style: AppStyle) { container.changePrefs { Styles.pick(it, style) }; onNext() }
    SetupIntro(stringResource(Res.string.first_run_setup_look_later))
    Toggle(stringResource(Res.string.settings_pages_easy_mode), stringResource(Res.string.settings_pages_easy_mode_detail), prefs.easyMode) { on ->
        if (easyStyleDue(prefs, on)) suggestEasy = true
        container.changePrefs { it.withEasyMode(on) }
    }
    SetupLook.styles(prefs, tv = false).forEach { StyleCard(it, inUse = it == current, theme = prefs.appTheme) { pick(it) } }
    PillButton(stringResource(Res.string.first_run_setup_look_more), null, primary = false, onClick = { more = true }, modifier = Modifier.fillMaxWidth())
    if (more) StyleSheet(current, prefs.appTheme, onPick = { more = false; pick(it) }, onDismiss = { more = false })
    if (suggestEasy) EasyStyleSuggestion { take -> suggestEasy = false; container.changePrefs { StyleSuggestion.answer(it, take) } }
}

/** Subtitles' look, size and colour, each change shown on the sample at once; everything else is in Settings → Subtitles. */
@Composable
private fun PhoneSubtitlesStep(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val style = settings?.subtitleStyle ?: return
    SubtitleBasics(style) { f -> scope.launch { container.playbackSettings.update { it.copy(subtitleStyle = f(it.subtitleStyle)) } } }
    Text(stringResource(Res.string.first_run_setup_subtitles_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Whether to hide what gives unwatched titles away, each answer with what it means and the one in use marked. */
@Composable
private fun PhoneSpoilersStep(container: AppContainer, onNext: () -> Unit) {
    val now = LocalDisplayPrefs.current.hideSpoilers
    listOf(
        Triple(true, Res.string.first_run_setup_spoilers_hide, Res.string.first_run_setup_spoilers_hide_detail),
        Triple(false, Res.string.first_run_setup_spoilers_show, Res.string.first_run_setup_spoilers_show_detail),
    ).forEach { (hide, label, detail) ->
        ListItem(
            headlineContent = { Text(stringResource(label), style = MaterialTheme.typography.titleMedium) },
            supportingContent = { Text(stringResource(detail)) },
            trailingContent = if (hide == now) ({ Text("✓", color = accentColor()) }) else null,
            modifier = Modifier.pressable({
                container.changePrefs { it.copy(hideSpoilers = hide, spoilersAsked = true) }
                onNext()
            }),
        )
    }
    Text(stringResource(Res.string.first_run_setup_spoilers_later), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PhoneProfileStep(container: AppContainer, data: PhoneSetupData, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    val me = data.accounts.firstOrNull { it.key == container.server.currentAccountKey }
    var unlocking by remember { mutableStateOf<SavedAccount?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    SetupIntro(stringResource(Res.string.first_run_setup_signed_in_as, me?.userName ?: stringResource(Res.string.first_run_setup_you)))
    PillButton(stringResource(Res.string.first_run_setup_continue_as, me?.userName ?: stringResource(Res.string.first_run_setup_me)), null, primary = true, onClick = onNext, modifier = Modifier.fillMaxWidth())
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    data.accounts.filter { it.key != me?.key }.forEach { a ->
        ListItem(
            headlineContent = { Text(a.userName) },
            supportingContent = { Text(a.serverName) },
            modifier = Modifier.pressable({
                scope.launch {
                    if (container.profiles.hasPin(a.key)) unlocking = a
                    else if (container.switchAccount(a.key) == dev.nitrate.core.model.SessionState.VALID) onNext() else message = getString(Res.string.first_run_setup_open_failed, a.userName)
                }
            }),
        )
    }
    unlocking?.let { a ->
        var pin by remember { mutableStateOf("") }
        NitrateDialog(
            onDismissRequest = { unlocking = null },
            title = { Text(stringResource(Res.string.first_run_setup_pin_title, a.userName)) },
            text = { OutlinedTextField(pin, { pin = it.filter(Char::isDigit) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (!container.profiles.check(a.key, pin)) { message = getString(Res.string.first_run_setup_pin_wrong); unlocking = null; return@launch }
                        unlocking = null
                        if (container.switchAccount(a.key) == dev.nitrate.core.model.SessionState.VALID) onNext() else message = getString(Res.string.first_run_setup_open_failed, a.userName)
                    }
                }) { Text(stringResource(Res.string.first_run_setup_open)) }
            },
            dismissButton = { TextButton(onClick = { unlocking = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

@Composable
private fun PhoneCopyStep(container: AppContainer, data: PhoneSetupData, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    data.backups.forEach { b ->
        ListItem(
            headlineContent = { Text(backupTitle(b, container.backups.deviceId), style = MaterialTheme.typography.titleMedium) },
            supportingContent = { Text(stringResource(Res.string.first_run_setup_backup_line, b.appLabel.text(), b.model, backupAge(b.savedAtMs))) },
            modifier = Modifier.pressable({ message = null; scope.launch { preview = runCatching { container.backups.preview(b) }.getOrNull() ?: run { message = getString(Res.string.first_run_setup_backup_read_failed); null } } }),
        )
    }
    PillButton(stringResource(Res.string.first_run_setup_start_fresh), null, primary = false, onClick = { scope.launch { container.backups.notNow(); onNext() } }, modifier = Modifier.fillMaxWidth())
    preview?.let { p -> DifferencesDialog(p, onApply = { scope.launch { container.backups.apply(p); preview = null; onNext() } }, onBack = { preview = null }) }
}

@Composable
private fun PhoneSoundStep(container: AppContainer, output: SoundOutput?, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    if (output == null) { SetupIntro(stringResource(Res.string.first_run_setup_no_audio)); PillButton(stringResource(Res.string.first_run_setup_next), null, primary = true, onClick = onNext); return }
    SetupIntro(stringResource(Res.string.first_run_setup_connected_to, output.label.text()))
    SpeakerLayout.entries.forEach { l ->
        ListItem(
            headlineContent = { Text(l.label.text(), style = MaterialTheme.typography.titleMedium) },
            supportingContent = { Text(l.detail.text()) },
            modifier = Modifier.pressable({ scope.launch { container.playbackSettings.update { it.copy(speakerLayouts = it.speakerLayouts + (output.key to l)) }; onNext() } }),
        )
    }
}

@Composable
private fun PhoneDoneStep() {
    SetupIntro(stringResource(Res.string.first_run_setup_change_later))
    listOf(
        stringResource(Res.string.first_run_setup_done_look) to stringResource(Res.string.first_run_setup_done_look_where),
        stringResource(Res.string.first_run_setup_done_copy) to stringResource(Res.string.first_run_setup_done_copy_where),
        stringResource(Res.string.first_run_setup_done_speakers) to stringResource(Res.string.first_run_setup_done_speakers_where),
        stringResource(Res.string.first_run_setup_done_checks) to stringResource(Res.string.first_run_setup_done_checks_where),
        stringResource(Res.string.first_run_setup_done_setup) to stringResource(Res.string.first_run_setup_done_setup_where),
    ).forEach { (what, where) ->
        Column {
            Text(what, style = MaterialTheme.typography.titleMedium)
            Text(where, style = MaterialTheme.typography.bodyLarge, color = accentColor())
        }
    }
}
