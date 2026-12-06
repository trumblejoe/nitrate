package dev.nitrate.mobile.ui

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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A sitting as the screenshot tests show it: its plan, the part running (null: done), and what each part found. */
data class PhoneCheckShown(
    val sitting: PhoneCheckPlan,
    val at: PhonePart? = null,
    val seen: List<WatchedClip> = emptyList(),
    val now: LookingAt? = null,
    val live: String? = null,
    val ended: String? = null,
    val results: List<AvSync.Result>? = null,
    val untimed: List<String> = emptyList(),
    val device: String? = null,
    /** The camera and microphone refused: true while the system will ask again, false when only its settings can allow them. */
    val refused: Boolean? = null,
)

/** Which parts the person chose to run. */
private enum class Which(val label: String) {
    BOTH("Both"),
    TV_CHECK("Only the TV & receiver check"),
    AUDIO_SYNC("Only audio sync"),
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
            .onFailure { lookError = it.message ?: "Could not reach the server" }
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
    val name = chosen?.let { RemoteDevices.name(it) } ?: "the TV"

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
        title = { Text("Flashing light and loud beeps") },
        text = { Text("For audio sync the TV flashes bright white and beeps about every 2 seconds for several minutes. If anyone watching has photosensitive epilepsy, or is sensitive to flashing light or loud sound, do not run it with them in the room.") },
        confirmButton = { TextButton(onClick = { warning = false; askFirst { chosen?.let { start(it, plan) } } }) { Text("Start") } },
        dismissButton = { TextButton(onClick = { warning = false }) { Text("Cancel") } },
    )

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(PhoneCheck.TITLE, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val list = tvs
        when {
            watcher == null && meter == null -> {
                Text("Not available on this device: it requires a phone's camera and microphone", style = MaterialTheme.typography.titleMedium)
                Text("Open it in Nitrate on your phone · Settings › Tools", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            list == null || clips == null -> Text("Searching for your TVs…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            clips!!.isEmpty() -> Text("Requires the Nitrate Companion on your server", color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.isEmpty() -> {
                Text(lookError ?: "Open Nitrate on your TV, signed in as you", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { looked++ }) { Text("Search again") }
            }
            else -> {
                val s = sitting
                val part = at

                /** What each part found: the summary once the sitting is done, and part 1's answers while part 2 runs. */
                @Composable
                fun Results(s: PhoneCheckPlan) {
                    if (PhonePart.TV_CHECK in ran && (watch.results.isNotEmpty() || watch.ended != null)) {
                        Text(PhonePart.TV_CHECK.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        WatchResults(watch)
                    }
                    if (PhonePart.AUDIO_SYNC in ran && sync != null && !sync.results.isNullOrEmpty()) {
                        Text(PhonePart.AUDIO_SYNC.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        SyncResults(sync, chosen, library, container, scope)
                    } else if (!running && PhonePart.AUDIO_SYNC in ran && sync?.results != null) {
                        // Stopped part way (or nothing timed): said, as part 1 says how it ended.
                        Text(PhonePart.AUDIO_SYNC.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(if (sync.stopped) "Stopped · nothing timed or saved" else "Nothing timed", style = MaterialTheme.typography.titleSmall)
                    } else if (!running && s.audioSync && PhonePart.AUDIO_SYNC !in ran) {
                        Text(PhonePart.AUDIO_SYNC.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text("Not run: the TV & receiver check did not finish", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (running && s != null && part != null) {
                    // Where the sitting is, what to point at, and the part's own progress.
                    Text("On $name", style = MaterialTheme.typography.titleMedium)
                    Text(PhoneCheck.step(s, part), style = MaterialTheme.typography.labelLarge, color = accentTextColor())
                    when (part) {
                        PhonePart.TV_CHECK -> WatchRunning(watch, name)
                        PhonePart.AUDIO_SYNC -> {
                            Text("Point the camera at $name from where you sit", style = MaterialTheme.typography.titleMedium)
                            sync?.let { SyncRunning(it) }
                        }
                    }
                    if (s.parts.lastOrNull() != part) Text("Next: ${s.parts.last().title} · it starts by itself", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { job?.cancel() }) { Text("Stop") }
                    Results(s)
                } else {
                    // The sitting done: its summary first, then the way to run it again.
                    if (s != null && ran.isNotEmpty()) {
                        Text("Summary", style = MaterialTheme.typography.titleLarge)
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
                                        (r.measure?.let { m -> "audio ${m.soundLateMs} ms late, ${m.pairs} pairs, spread ${m.spreadMs} ms" } ?: r.why ?: "not measured")
                                },
                            )
                            platformActions.copy(text, "Measurements")
                        }) { Text("Copy measurements") }
                        Text("Run again", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                    }
                    if (list.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        list.forEach { t -> FilterChip(chosen?.id == t.id, { tv = t }, label = { Text(RemoteDevices.name(t)) }) }
                    }
                    TextButton(onClick = { looked++ }) { Text("Search again") }
                    Text("On $name", style = MaterialTheme.typography.titleMedium)
                    // Both parts, or one alone (where this phone can do both).
                    if (watcher != null && meter != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Which.entries.forEach { w -> FilterChip(which == w, { picked = w }, label = { Text(w.label) }) }
                    }
                    if (offerNew || newOnly == true) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(plan.onlyNew, { newOnly = !plan.onlyNew }, label = { Text("New ones only") })
                    }
                    plan.parts.forEach { p ->
                        Column {
                            Text(PhoneCheck.step(plan, p) + if (p == PhonePart.TV_CHECK && plan.onlyNew) " · new ones only" else "", style = MaterialTheme.typography.titleSmall)
                            Text(
                                when (p) {
                                    PhonePart.TV_CHECK -> "The phone at the TV, or near the speakers for sound · answer the rest on the TV"
                                    PhonePart.AUDIO_SYNC -> "The camera at the TV from where you sit · about ${syncClips.size * 40 / 60 + 1} min"
                                },
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (plan.audioSync) Text("Warning: flashing light and loud beeps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    Text("Nothing seen or heard leaves the phone", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Start refused the camera or microphone: said, with the way to allow them.
                    refused?.let { askAgain ->
                        Text(
                            "Warning: camera and microphone not allowed" + if (askAgain) "" else " · allow them in the phone's settings for Nitrate",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error,
                        )
                        if (askAgain) OutlinedButton(onClick = { askFirst { chosen?.let { start(it, plan) } } }) { Text("Ask again") }
                        else openSettings?.let { open -> OutlinedButton(onClick = open) { Text("Open settings") } }
                    }
                    if (!plan.isEmpty) Button(onClick = { if (plan.audioSync) warning = true else askFirst { chosen?.let { start(it, plan) } } }) {
                        Text((if (ran.isEmpty()) "Start on " else "Run again on ") + name)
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
        title = { Text(p.title) },
        text = { p.detail?.let { Text(it) } },
        confirmButton = {
            TextButton(onClick = {
                answer(PhoneCheck.CHOICE_OPEN)
                val plan = p.check ?: PhoneCheckPlan()
                actions.nav.navigate(PhoneCheckRoute(tv = p.deviceId, asked = true, tvCheck = plan.tvCheck, onlyNew = plan.onlyNew, audioSync = plan.audioSync))
            }) { Text(p.choices.firstOrNull { it.id == PhoneCheck.CHOICE_OPEN }?.label ?: "Open") }
        },
        dismissButton = {
            TextButton(onClick = { answer(PhoneCheck.CHOICE_LATER) }) { Text(p.choices.firstOrNull { it.id == PhoneCheck.CHOICE_LATER }?.label ?: "Not now") }
        },
    )
}
