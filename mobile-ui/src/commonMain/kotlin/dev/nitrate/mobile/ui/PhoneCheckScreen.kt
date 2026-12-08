package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.words.code
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.remote.RemoteDevices
import dev.nitrate.core.remote.RemotePrompt
import dev.nitrate.core.setup.PhoneCheck
import dev.nitrate.core.setup.PhoneCheckPlan
import dev.nitrate.core.setup.PhonePart
import dev.nitrate.mobile.platform.CheckWatcher
import dev.nitrate.mobile.platform.KeepScreenOn
import dev.nitrate.mobile.platform.SyncMeter
import dev.nitrate.mobile.platform.rememberCameraAndMicPermission
import dev.nitrate.mobile.platform.rememberOpenAppSettings
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.phone_check_ask_again
import dev.nitrate.mobile.ui.res.phone_check_audio_sync_how
import dev.nitrate.mobile.ui.res.phone_check_copy_measurements
import dev.nitrate.mobile.ui.res.phone_check_new_only
import dev.nitrate.mobile.ui.res.phone_check_next_part
import dev.nitrate.mobile.ui.res.phone_check_not_allowed
import dev.nitrate.mobile.ui.res.phone_check_not_allowed_settings
import dev.nitrate.mobile.ui.res.phone_check_not_available
import dev.nitrate.mobile.ui.res.phone_check_offer_not_now
import dev.nitrate.mobile.ui.res.phone_check_offer_open
import dev.nitrate.mobile.ui.res.phone_check_on
import dev.nitrate.mobile.ui.res.phone_check_open_on_phone
import dev.nitrate.mobile.ui.res.phone_check_open_on_tv
import dev.nitrate.mobile.ui.res.phone_check_open_settings
import dev.nitrate.mobile.ui.res.phone_check_point_camera
import dev.nitrate.mobile.ui.res.phone_check_private
import dev.nitrate.mobile.ui.res.phone_check_run_again
import dev.nitrate.mobile.ui.res.phone_check_run_again_on
import dev.nitrate.mobile.ui.res.phone_check_search_again
import dev.nitrate.mobile.ui.res.phone_check_searching
import dev.nitrate.mobile.ui.res.phone_check_server_unreachable
import dev.nitrate.mobile.ui.res.phone_check_start
import dev.nitrate.mobile.ui.res.phone_check_start_on
import dev.nitrate.mobile.ui.res.phone_check_step_new_only
import dev.nitrate.mobile.ui.res.phone_check_stop
import dev.nitrate.mobile.ui.res.phone_check_summary
import dev.nitrate.mobile.ui.res.phone_check_sync_not_run
import dev.nitrate.mobile.ui.res.phone_check_sync_nothing_timed
import dev.nitrate.mobile.ui.res.phone_check_sync_stopped
import dev.nitrate.mobile.ui.res.phone_check_the_tv
import dev.nitrate.mobile.ui.res.phone_check_tv_check_how
import dev.nitrate.mobile.ui.res.phone_check_warning_short
import dev.nitrate.mobile.ui.res.phone_check_warning_text
import dev.nitrate.mobile.ui.res.phone_check_warning_title
import dev.nitrate.mobile.ui.res.phone_check_which_audio_sync
import dev.nitrate.mobile.ui.res.phone_check_which_both
import dev.nitrate.mobile.ui.res.phone_check_which_tv_check
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** A sitting as the screenshot tests show it: its plan, the part running (null: done), and what each part found. */
data class PhoneCheckShown(
    val sitting: PhoneCheckPlan,
    val at: PhonePart? = null,
    val seen: List<WatchedClip> = emptyList(),
    val now: LookingAt? = null,
    val live: dev.nitrate.mobile.platform.WatchReading? = null,
    val ended: String? = null,
    val results: List<AvSync.Result>? = null,
    val untimed: List<String> = emptyList(),
    val device: String? = null,
    /** The camera and microphone refused: true while the system will ask again, false when only its settings can allow them. */
    val refused: Boolean? = null,
)

/** Which parts the person chose to run. */
private enum class Which(val label: StringResource) {
    BOTH(Res.string.phone_check_which_both),
    TV_CHECK(Res.string.phone_check_which_tv_check),
    AUDIO_SYNC(Res.string.phone_check_which_audio_sync),
}

/**
 * Settings → Tools → Check with your phone (Android phones and iPhones; core [PhoneCheck]): one
 * sitting for a Nitrate TV of the user's, chosen once, with the camera and microphone asked for once:
 * part 1, the TV & receiver check watched by the phone ([WatchPart]), then part 2, the audio sync
 * check ([SyncPart]), with no second start; the page says where it is ("1 of 2 · TV & receiver
 * check") and what to point at. Either part can run alone, and the TV & receiver check's new clips
 * alone where the TV's Checkup says only they are due ([ask], from its question). What both found
 * stays below, as one summary at the end, with Save for audio sync. Stop, or leaving, ends the part
 * running on the TV too (UNWATCH, STOP). Opened from a TV's Checkup ([tvDevice]), that TV is chosen.
 * Without a camera and microphone (Windows) the page says it isn't here.
 */
@Composable
fun PhoneCheckScreen(
    actions: AppActions,
    watcher: CheckWatcher?,
    meter: SyncMeter?,
    tvDevice: String? = null,
    ask: PhoneCheckPlan? = null,
    shown: PhoneCheckShown? = null,
) {
    val container = actions.container
    val server = actions.server
    val scope = rememberCoroutineScope()
    // The user's Nitrate TVs (read again with Look again: the TV may have been opened after this page).
    var looked by remember { mutableStateOf(0) }
    var lookError by remember { mutableStateOf<String?>(null) }
    val tvs by produceState<List<ServerSession>?>(null, looked) {
        value = null
        lookError = null
        value = runCatching { AvSync.tvCandidates(server.controllableSessions(), server.deviceId, server.userId) }
            .onFailure { lookError = it.said() ?: getString(Res.string.phone_check_server_unreachable) }
            .getOrDefault(emptyList())
    }
    // The Companion's clips (none: no Companion), the sync clips by format, and which lossless and
    // Atmos formats the library holds (by the Companion's sound files; null: not known).
    val clips by produceState<List<CheckClip>?>(null) { value = runCatching { server.checkClips() }.getOrDefault(emptyList()) }
    val syncClips = clips.orEmpty().filter { it.kind.equals("Sync", ignoreCase = true) }.associate { it.format to it.id }
    val library by produceState<List<dev.nitrate.core.playback.SoundFile>?>(null) {
        value = runCatching { server.soundFiles(listOf("dts", "eac3")) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    var tv by remember { mutableStateOf<ServerSession?>(null) }
    val chosen = tv ?: tvs?.let { list -> list.firstOrNull { tvDevice != null && it.deviceId == tvDevice } ?: list.firstOrNull() }
    val name = chosen?.let { RemoteDevices.name(it) } ?: stringResource(Res.string.phone_check_the_tv)

    val watch = remember { WatchPart(container, shown?.seen.orEmpty(), shown?.now, shown?.live, shown?.ended) }
    val sync = remember(meter) { meter?.let { SyncPart(container, it, shown?.results, shown?.untimed.orEmpty(), shown?.device) } }

    // What the TV's Checkup asks for now (its question, while it waits), else what opened the page.
    val prompts by container.remote.prompts.collectAsState()
    val asked = prompts[chosen?.deviceId]?.first?.takeIf { it.kind == RemotePrompt.Kind.CHECK_WITH_PHONE }?.check ?: ask?.takeIf { tvDevice == null || chosen?.deviceId == tvDevice }
    var picked by remember { mutableStateOf<Which?>(null) }
    var newOnly by remember { mutableStateOf<Boolean?>(null) }
    val which = when {
        watcher == null -> Which.AUDIO_SYNC
        meter == null -> Which.TV_CHECK
        else -> picked ?: when {
            asked == null || asked.tvCheck && asked.audioSync -> Which.BOTH
            asked.tvCheck -> Which.TV_CHECK
            else -> Which.AUDIO_SYNC
        }
    }
    val offerNew = asked?.onlyNew == true && which != Which.AUDIO_SYNC
    val plan = PhoneCheckPlan(
        tvCheck = which != Which.AUDIO_SYNC,
        onlyNew = which != Which.AUDIO_SYNC && (newOnly ?: offerNew),
        audioSync = which != Which.TV_CHECK && syncClips.isNotEmpty(),
    )

    // The sitting: its plan, the part running, the parts it has reached (their results shown), Stop.
    var sitting by remember { mutableStateOf(shown?.sitting) }
    var at by remember { mutableStateOf(shown?.at) }
    // Shown with nothing found and nothing running: not started yet (the refused camera, say).
    var ran by remember {
        mutableStateOf(
            shown?.takeUnless { it.at == null && it.seen.isEmpty() && it.ended == null && it.results == null }
                ?.let { s -> s.sitting.parts.takeWhile { it != s.at } + listOfNotNull(s.at) }.orEmpty(),
        )
    }
    var running by remember { mutableStateOf(shown?.at != null) }
    var job by remember { mutableStateOf<Job?>(null) }
    // The camera and microphone refused (true: the system will ask again; false: only its settings can allow them).
    var refused by remember { mutableStateOf(shown?.refused) }

    fun start(target: ServerSession, p: PhoneCheckPlan) {
        job?.cancel()
        job = scope.launch {
            refused = null
            sitting = p
            ran = emptyList()
            running = true
            // The TV's question is answered: the phone has it in hand.
            container.remote.promptFrom(target.deviceId, dev.nitrate.android.nowMs())?.takeIf { it.kind == RemotePrompt.Kind.CHECK_WITH_PHONE }?.let {
                runCatching { container.remote.answer(target.id, it, PhoneCheck.CHOICE_OPEN) }
            }
            try {
                if (p.tvCheck && watcher != null) {
                    at = PhonePart.TV_CHECK
                    ran = ran + PhonePart.TV_CHECK
                    watch.run(watcher, target, p.onlyNew)
                }
                // Straight on to audio sync, once the TV has finished its check (not after a Stop there).
                if (p.audioSync && sync != null && (!p.tvCheck || watch.finished)) {
                    at = PhonePart.AUDIO_SYNC
                    ran = ran + PhonePart.AUDIO_SYNC
                    sync.run(target, syncClips, library)
                }
            } finally {
                at = null
                running = false
            }
        }
    }

    val askFirst = rememberCameraAndMicPermission(onGranted = { chosen?.let { start(it, plan) } }, onRefused = { refused = it })
    val openSettings = rememberOpenAppSettings()
    // The phone locking mid-clip stops the camera: the screen stays on while the sitting runs.
    KeepScreenOn(running)
    // Audio sync flashes white and beeps for minutes: said before every start that includes it, and asked.
    var warning by remember { mutableStateOf(false) }
    if (warning) NitrateDialog(
        onDismissRequest = { warning = false },
        title = { Text(stringResource(Res.string.phone_check_warning_title)) },
        text = { Text(stringResource(Res.string.phone_check_warning_text)) },
        confirmButton = { TextButton(onClick = { warning = false; askFirst { chosen?.let { start(it, plan) } } }) { Text(stringResource(Res.string.phone_check_start)) } },
        dismissButton = { TextButton(onClick = { warning = false }) { Text(stringResource(Res.string.cancel)) } },
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(PhoneCheck.TITLE.text(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val list = tvs
        when {
            watcher == null && meter == null -> {
                Text(stringResource(Res.string.phone_check_not_available), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.phone_check_open_on_phone), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list == null || clips == null -> Text(stringResource(Res.string.phone_check_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
            clips!!.isEmpty() -> Text(stringResource(Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> {
                Text(lookError ?: stringResource(Res.string.phone_check_open_on_tv), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { looked++ }) { Text(stringResource(Res.string.phone_check_search_again)) }
            }
            else -> {
                val s = sitting
                val part = at

                /** What each part found: the summary once the sitting is done, and part 1's answers while part 2 runs. */
                @Composable
                fun Results(s: PhoneCheckPlan) {
                    if (PhonePart.TV_CHECK in ran && (watch.results.isNotEmpty() || watch.ended != null)) {
                        Text(PhonePart.TV_CHECK.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        WatchResults(watch)
                    }
                    if (PhonePart.AUDIO_SYNC in ran && sync != null && !sync.results.isNullOrEmpty()) {
                        Text(PhonePart.AUDIO_SYNC.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        SyncResults(sync, chosen, library, container, scope)
                    } else if (!running && PhonePart.AUDIO_SYNC in ran && sync?.results != null) {
                        // Stopped part way (or nothing timed): said, as part 1 says how it ended.
                        Text(PhonePart.AUDIO_SYNC.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(if (sync.stopped) stringResource(Res.string.phone_check_sync_stopped) else stringResource(Res.string.phone_check_sync_nothing_timed), style = MaterialTheme.typography.titleSmall)
                    } else if (!running && s.audioSync && PhonePart.AUDIO_SYNC !in ran) {
                        Text(PhonePart.AUDIO_SYNC.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(stringResource(Res.string.phone_check_sync_not_run), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (running && s != null && part != null) {
                    // Where the sitting is, what to point at, and the part's own progress.
                    Text(stringResource(Res.string.phone_check_on, name), style = MaterialTheme.typography.titleMedium)
                    Text(PhoneCheck.step(s, part).text(), style = MaterialTheme.typography.labelLarge, color = accentTextColor())
                    when (part) {
                        PhonePart.TV_CHECK -> WatchRunning(watch, name)
                        PhonePart.AUDIO_SYNC -> {
                            Text(stringResource(Res.string.phone_check_point_camera, name), style = MaterialTheme.typography.titleMedium)
                            sync?.let { SyncRunning(it) }
                        }
                    }
                    if (s.parts.lastOrNull() != part) Text(stringResource(Res.string.phone_check_next_part, s.parts.last().title.text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { job?.cancel() }) { Text(stringResource(Res.string.phone_check_stop)) }
                    Results(s)
                } else {
                    // The sitting done: its summary first, then the way to run it again.
                    if (s != null && ran.isNotEmpty()) {
                        Text(stringResource(Res.string.phone_check_summary), style = MaterialTheme.typography.titleLarge)
                        Results(s)
                        // The numbers behind the answers (no pictures or sound), to send for tuning the check.
                        val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
                        OutlinedButton(onClick = {
                            val text = dev.nitrate.core.playback.PhoneWatch.measurementsText(
                                phone = container.platform.identity.deviceName,
                                tv = chosen?.let { RemoteDevices.name(it) },
                                seen = watch.results.map { it.clip.title to it.seen },
                                syncLines = sync?.results.orEmpty().map { r ->
                                    "${r.format}" + (r.output?.let { " ($it)" } ?: "") + ": " +
                                        (r.measure?.let { m -> "audio ${m.soundLateMs} ms late, ${m.pairs} pairs, spread ${m.spreadMs} ms" } ?: r.why?.code() ?: "not measured")
                                },
                            )
                            platformActions.copy(text, "Measurements")
                        }) { Text(stringResource(Res.string.phone_check_copy_measurements)) }
                        Text(stringResource(Res.string.phone_check_run_again), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                    }
                    if (list.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.forEach { t -> FilterChip(chosen?.id == t.id, { tv = t }, label = { Text(RemoteDevices.name(t)) }) }
                    }
                    TextButton(onClick = { looked++ }) { Text(stringResource(Res.string.phone_check_search_again)) }
                    Text(stringResource(Res.string.phone_check_on, name), style = MaterialTheme.typography.titleMedium)
                    // Both parts, or one alone (where this phone can do both).
                    if (watcher != null && meter != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Which.entries.forEach { w -> FilterChip(which == w, { picked = w }, label = { Text(stringResource(w.label)) }) }
                    }
                    if (offerNew || newOnly == true) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(plan.onlyNew, { newOnly = !plan.onlyNew }, label = { Text(stringResource(Res.string.phone_check_new_only)) })
                    }
                    plan.parts.forEach { p ->
                        Column {
                            Text(if (p == PhonePart.TV_CHECK && plan.onlyNew) stringResource(Res.string.phone_check_step_new_only, PhoneCheck.step(plan, p).text()) else PhoneCheck.step(plan, p).text(), style = MaterialTheme.typography.titleSmall)
                            Text(
                                when (p) {
                                    PhonePart.TV_CHECK -> stringResource(Res.string.phone_check_tv_check_how)
                                    PhonePart.AUDIO_SYNC -> stringResource(Res.string.phone_check_audio_sync_how, syncClips.size * 40 / 60 + 1)
                                },
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (plan.audioSync) Text(stringResource(Res.string.phone_check_warning_short), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    Text(stringResource(Res.string.phone_check_private), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Start refused the camera or microphone: said, with the way to allow them.
                    refused?.let { askAgain ->
                        Text(
                            if (askAgain) stringResource(Res.string.phone_check_not_allowed) else stringResource(Res.string.phone_check_not_allowed_settings),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error,
                        )
                        if (askAgain) OutlinedButton(onClick = { askFirst { chosen?.let { start(it, plan) } } }) { Text(stringResource(Res.string.phone_check_ask_again)) }
                        else openSettings?.let { open -> OutlinedButton(onClick = open) { Text(stringResource(Res.string.phone_check_open_settings)) } }
                    }
                    if (!plan.isEmpty) Button(onClick = { if (plan.audioSync) warning = true else askFirst { chosen?.let { start(it, plan) } } }) {
                        Text(if (ran.isEmpty()) stringResource(Res.string.phone_check_start_on, name) else stringResource(Res.string.phone_check_run_again_on, name))
                    }
                }
            }
        }
    }
}

/**
 * A TV's Checkup asking the household's phones (core [PhoneCheck.prompt], heard as a
 * [RemotePrompt.Kind.CHECK_WITH_PHONE] question): over any page of this phone (not the check itself
 * or a player, [hidden]), "Check with your phone" for that TV, Open it (the page, with that TV chosen
 * and what's due there) or Not now; either answers the TV. Only where this phone can do the checks.
 */
@Composable
fun PhoneCheckPrompt(actions: AppActions, hidden: Boolean, shown: RemotePrompt? = null) {
    val able = dev.nitrate.mobile.platform.rememberCheckWatcher() != null || dev.nitrate.mobile.platform.rememberSyncMeter() != null
    val prompts by actions.container.remote.prompts.collectAsState()
    var answered by remember { mutableStateOf(setOf<String>()) }
    if ((!able && shown == null) || hidden) return
    val now = dev.nitrate.android.nowMs()
    val p = shown ?: prompts.values.firstOrNull { (q, at) ->
        q.kind == RemotePrompt.Kind.CHECK_WITH_PHONE && q.id !in answered && now - at < RemotePrompt.FORGET_MS
    }?.first ?: return
    fun answer(choice: String) {
        answered = answered + p.id
        actions.scope.launch {
            runCatching {
                actions.server.controllableSessions().firstOrNull { it.deviceId == p.deviceId }?.let { actions.container.remote.answer(it.id, p, choice) }
            }
        }
    }
    NitrateDialog(
        onDismissRequest = { answered = answered + p.id },
        title = { Text(PhoneCheck.TITLE.text()) },
        text = { Text(dev.nitrate.core.words.words("phone_check_prompt_detail", p.title, PhoneCheck.words(p.check ?: PhoneCheckPlan())).text()) },
        confirmButton = {
            TextButton(onClick = {
                answer(PhoneCheck.CHOICE_OPEN)
                val plan = p.check ?: PhoneCheckPlan()
                actions.nav.navigate(PhoneCheckRoute(tv = p.deviceId, asked = true, tvCheck = plan.tvCheck, onlyNew = plan.onlyNew, audioSync = plan.audioSync))
            }) { Text(stringResource(Res.string.phone_check_offer_open)) }
        },
        dismissButton = {
            TextButton(onClick = { answer(PhoneCheck.CHOICE_LATER) }) { Text(stringResource(Res.string.phone_check_offer_not_now)) }
        },
    )
}
