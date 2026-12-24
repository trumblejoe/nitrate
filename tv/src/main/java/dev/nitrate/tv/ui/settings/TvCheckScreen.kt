package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.code
import dev.nitrate.android.words.text
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.Answer
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.DeviceCheck
import dev.nitrate.core.playback.PhoneSeen
import dev.nitrate.core.playback.PhoneWatch
import dev.nitrate.core.playback.SeenClip
import dev.nitrate.core.playback.TvCheck
import dev.nitrate.core.remote.RemoteSync
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Amber for "No", green for "Yes" (whatever the theme's own colours). */
private val Amber = Color(0xFFFFB74D)
private val Green = Color(0xFF81C784)

private val PCM = setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_8BIT)

/**
 * The user's phone watching this check ([PhoneWatch], [RemoteSync.Kind.WATCH]): its device, the run
 * it named (every message carries it), and its name for "Your phone is watching".
 */
data class WatchingPhone(val deviceId: String?, val run: String, val name: String? = null)

/**
 * Settings → Tools → TV & receiver check: the Companion plugin's clips (HDR10, Dolby Vision, HLG;
 * Dolby Digital, DD+, TrueHD, DTS, 7.1 PCM) played full screen one by one, each followed by "Did
 * you see it?", since only the person in front of the TV can see its badge or the receiver's
 * display. Answers are kept per device ([DeviceCheck.seen]), quoted by How it plays, and turned
 * into settings to change ([TvCheck.advice]).
 *
 * With the user's phone watching ([phone]), its camera and microphone answer what they can: each
 * question is played by the clip that answers it best ([PhoneWatch.withPhone]: HDR highlights for
 * HDR10 and HLG, black steps for the black level, film motion last at the film's rate), the phone
 * told to LOOK; after each, a confident answer is kept with the phone's words, and otherwise the
 * usual clip plays and the person is asked as before. A networked receiver still answers sound
 * first. The phone leaving (UNWATCH, or not heard for [PhoneWatch.FORGET_MS]) goes back to asking.
 */
@OptIn(UnstableApi::class)
@Composable
fun TvCheckScreen(
    container: AppContainer,
    /** Start at once (the Checkup's Run what's due, a phone's WATCH); [onlyNew]: just the clips not answered yet. */
    start: Boolean = false,
    onlyNew: Boolean = false,
    phone: WatchingPhone? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clips by produceState<List<CheckClip>?>(null) {
        // Clips for the playback test ("Playback") and the phone's audio sync check ("Sync") aren't for looking at the TV or receiver.
        value = runCatching { container.server.checkClips().filter { it.isPicture || it.isDecode || it.isLook || it.kind.equals("Sound", ignoreCase = true) } }.getOrDefault(emptyList())
    }
    val catalog = clips.orEmpty()
    // What a person answers: never the phone-only clips, which only a watching phone plays.
    val questions = catalog.filterNot(PhoneWatch::isPhoneOnly)
    val settings by container.playbackSettings.settings.collectAsState(null)
    val seen = settings?.deviceCheck?.seen.orEmpty()
    // The clips still to play when checking them all, and the one playing or being asked about.
    var queue by remember { mutableStateOf(emptyList<CheckClip>()) }
    var playing by remember { mutableStateOf<CheckClip?>(null) }
    var asking by remember { mutableStateOf<CheckClip?>(null) }
    var encoding by remember { mutableStateOf<Int?>(null) }
    // What a receiver on the network said while a sound clip played (it answers for the user when it can tell).
    var receiverSaid by remember { mutableStateOf<dev.nitrate.core.receiver.ReceiverSignal?>(null) }
    var applied by remember { mutableStateOf(emptySet<String>()) }
    // A decode clip's decoder, frames and error, measured while it plays.
    var decoder by remember { mutableStateOf<String?>(null) }
    var dropped by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    // The phone watching, if one is: what it saw of each clip this run, the clip whose sighting is
    // awaited, why it couldn't tell (by question), and whether a run it watches is under way.
    // Kept while the check is under the phone's sync clips (its next part), so coming back here
    // neither starts the run again nor takes the phone that already left as watching.
    var phoneDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Why this TV ended the phone's watching (null: done), said again if that phone is still heard
    // asking (its UNWATCH lost), so it never waits on a check that has ended.
    var endedWhy by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var watcher by remember { mutableStateOf(phone.takeUnless { phoneDone }) }
    var phoneName by remember { mutableStateOf(phone?.name) }
    var quietMs by remember { mutableLongStateOf(0L) }
    var waiting by remember { mutableStateOf<CheckClip?>(null) }
    val sightings = remember { mutableStateMapOf<String, PhoneSeen>() }
    var phoneNotes by remember { mutableStateOf(emptyMap<String, dev.nitrate.core.words.Words>()) }
    var watchedRun by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    // A question only a phone answers, chosen with no phone watching: the household's phones asked
    // (the Checkup's waiting panel), focus back on its line when that closes.
    var askPhone by remember { mutableStateOf<CheckClip?>(null) }
    var askedFrom by remember { mutableStateOf<String?>(null) }
    val askedLine = remember { FocusRequester() }
    // What the screen and sound output already tell the box: clips whose answer this gives are
    // known, left out of Check them all, and still playable on their own.
    val soundOutput by dev.nitrate.android.playback.SoundOutputs.current(context).collectAsState()
    val baseline = dev.nitrate.core.playback.Baseline.of(container.capabilities, soundOutput)
    fun toRun(list: List<CheckClip>) = list.filter { baseline.known(it, seen) == null }
    // With the phone watching, each question played by the clip that answers it best, film motion last.
    fun runList(list: List<CheckClip>) = if (watcher != null) PhoneWatch.withPhone(list, toRun(catalog)) else list
    // New ones only: with the phone, its own questions (film motion) only where not measured yet.
    fun newList(list: List<CheckClip>) = if (watcher != null) PhoneWatch.withPhone(list, toRun(catalog), answered = seen.keys) else list
    // Picture & Sound as they are before this sitting, for the Checkup's Undo.
    LaunchedEffect(Unit) { container.beforeCheck(dev.nitrate.core.setup.CheckupPart.TV_CHECK.id) }
    // From the Checkup's Run what's due or a phone's WATCH: the first clip plays as soon as the list is here.
    var started by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    fun play(clip: CheckClip) {
        encoding = null
        receiverSaid = null
        decoder = null
        dropped = null
        failed = null
        sightings.remove(clip.id)
        playing = clip
    }

    fun next() {
        queue.firstOrNull()?.let { n -> queue = queue.drop(1); play(n) }
    }

    fun answer(clip: CheckClip, a: Answer, fromReceiver: String? = null, phoneWords: dev.nitrate.core.words.Words? = null, played: CheckClip = clip) {
        val record = SeenClip(
            answer = a, format = clip.format, title = clip.title, titleWords = clip.titleWords, atMs = System.currentTimeMillis(),
            passthrough = encoding?.let { it !in PCM }?.takeIf { !played.isPicture && !played.isDecode && !played.isLook },
            displayHdr = dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr?.takeIf { clip.isPicture },
            receiver = fromReceiver,
            phone = phoneWords,
            decoder = decoder.takeIf { played.isDecode || played.isLook },
            dropped = dropped.takeIf { played.isDecode },
            error = failed.takeIf { played.isDecode },
            // Film motion: measured under this refresh-rate matching (another one makes it say nothing).
            frameRateMatch = settings?.frameRateMatch?.takeIf { clip.format == TvCheck.CADENCE },
        )
        scope.launch {
            container.playbackSettings.update { s ->
                val check = s.deviceCheck ?: DeviceCheck(System.currentTimeMillis(), container.capabilities.model)
                s.copy(deviceCheck = check.copy(seen = check.seen + (clip.id to record)))
            }
            container.shareWithAdmin()
        }
        asking = null
        next()
    }

    // ---- The phone watching ----

    /** The phone couldn't tell (or left): the usual clip, then the person asked as before; film motion, never asked, skipped. */
    fun fallBack(clip: CheckClip) {
        val question = PhoneWatch.questionOf(clip, catalog)
        when {
            !PhoneWatch.isPhoneOnly(clip) -> asking = clip
            PhoneWatch.isOwnQuestion(clip) || question.id == clip.id -> next()
            else -> play(question)
        }
    }

    /** The phone is gone: the rest of the run goes back to the usual clips, asked of the person. */
    fun phoneLeft() {
        if (watcher != null) phoneDone = true
        watcher = null
        watchedRun = false
        queue = PhoneWatch.withoutPhone(queue, catalog)
        waiting?.let { c -> waiting = null; fallBack(c) }
    }

    /** This TV ends the watching, telling the phone why ([why] null: the check is done). */
    fun endWatching(why: String?) {
        val w = watcher ?: return
        endedWhy = why
        container.remote.answerSyncSoon(w.deviceId, RemoteSync(RemoteSync.Kind.UNWATCH, w.run, error = why))
        phoneLeft()
    }

    /** The person stopped the run (Back): the phone, if watching it, is told. */
    fun stopRun() {
        queue = emptyList()
        if (watchedRun) endWatching(PhoneWatch.STOPPED_ON_TV)
    }

    /** A clip that isn't decoded ended: wait for the phone's sighting where it watches, else ask. */
    fun ended(clip: CheckClip) {
        when {
            watcher != null && PhoneWatch.watchKind(clip) != null -> waiting = clip
            PhoneWatch.isPhoneOnly(clip) -> fallBack(clip)
            else -> asking = clip
        }
    }

    /** A clip started: the watching phone is told what to measure, and for how long. */
    fun lookAt(clip: CheckClip, durationMs: Long) {
        val w = watcher ?: return
        val kind = PhoneWatch.watchKind(clip) ?: return
        container.remote.answerSyncSoon(w.deviceId, RemoteSync.look(w.run, clip, kind, durationMs))
    }

    LaunchedEffect(watcher?.deviceId) {
        val w = watcher ?: return@LaunchedEffect
        if (phoneName == null) phoneName = container.remote.phoneName(w.deviceId)
    }
    // The phone's messages: still there (WATCH again), what it saw, or gone.
    LaunchedEffect(Unit) {
        container.remote.syncAsks.collect { m ->
            // A phone this check has finished with, still saying it watches: told again that it's over.
            if (watcher == null && phoneDone && m.kind == RemoteSync.Kind.WATCH && m.run == phone?.run) {
                container.remote.answerSyncSoon(phone?.deviceId, RemoteSync(RemoteSync.Kind.UNWATCH, m.run, error = endedWhy))
                return@collect
            }
            val w = watcher ?: return@collect
            if (m.run != w.run) return@collect
            when (m.kind) {
                RemoteSync.Kind.WATCH -> quietMs = 0
                RemoteSync.Kind.SEEN -> {
                    quietMs = 0
                    m.phoneSeen?.let { sightings[it.clipId] = it }
                }
                RemoteSync.Kind.UNWATCH -> phoneLeft()
                else -> Unit
            }
        }
    }
    // A phone not heard from in a while has gone.
    LaunchedEffect(watcher) {
        if (watcher == null) return@LaunchedEffect
        quietMs = 0
        while (true) {
            kotlinx.coroutines.delay(1_000)
            quietMs += 1_000
            // Told too, in case it's still there and only its messages went missing: it stops waiting.
            if (quietMs > PhoneWatch.FORGET_MS) { endWatching(PhoneWatch.WENT_QUIET); break }
        }
    }
    // After a watched clip: a networked receiver first (sound), then the phone's sighting, else ask.
    LaunchedEffect(waiting?.id) {
        val clip = waiting ?: return@LaunchedEffect
        receiverSaid?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook }?.let { said ->
            dev.nitrate.core.receiver.ReceiverSignals.matches(said, clip.format)?.let { shows ->
                waiting = null
                answer(clip, if (shows) Answer.YES else Answer.NO, fromReceiver = said.label)
                return@LaunchedEffect
            }
        }
        val sighting = kotlinx.coroutines.withTimeoutOrNull(PhoneWatch.SEEN_WAIT_MS) { snapshotFlow { sightings[clip.id] }.filterNotNull().first() }
        if (waiting?.id != clip.id) return@LaunchedEffect
        waiting = null
        val question = PhoneWatch.questionOf(clip, catalog)
        val said = sighting?.let { PhoneWatch.answer(clip, it) }
        val unsure = PhoneWatch.unsureKept(clip, sighting, answeredBefore = question.id in seen)
        if (said != null) answer(question, said.answer, phoneWords = said.words, played = clip)
        // Film motion the phone couldn't tell (a camera too slow for it): kept as Not sure, in its words,
        // so it isn't offered as new again and again; never over an earlier answer.
        else if (unsure != null) answer(question, Answer.UNSURE, phoneWords = unsure, played = clip)
        else {
            sighting?.note?.let { phoneNotes = phoneNotes + (question.id to it) }
            fallBack(clip)
        }
    }
    // A watched run done: the phone is told.
    LaunchedEffect(watchedRun, playing, asking, waiting, queue) {
        if (watchedRun && playing == null && asking == null && waiting == null && queue.isEmpty()) {
            watchedRun = false
            endWatching(null)
        }
    }
    // The check closing while a phone watches.
    DisposableEffect(Unit) {
        onDispose { watcher?.let { w -> container.remote.answerSyncSoon(w.deviceId, RemoteSync(RemoteSync.Kind.UNWATCH, w.run, error = context.getString(R.string.tv_check_closed))) } }
    }

    LaunchedEffect(clips, settings != null) {
        val all = clips ?: return@LaunchedEffect
        if (!start || started || settings == null) return@LaunchedEffect
        started = true
        val q = all.filterNot(PhoneWatch::isPhoneOnly)
        val fresh = onlyNew && seen.isNotEmpty()
        // A phone asking for New ones only gets just those (none: it goes on to its next part); the
        // Checkup's Run what's due, the whole check when the new ones are all known here already.
        val newOnes = dev.nitrate.core.setup.Checkup.newTvClips(seen.keys, q)
        val base = toRun(if (fresh) (if (watcher != null) newOnes else newOnes.ifEmpty { q }) else q)
        val list = if (fresh) newList(base) else runList(base)
        if (list.isEmpty()) {
            if (watcher != null) endWatching(
                when {
                    all.isEmpty() -> PhoneWatch.NEEDS_COMPANION
                    fresh -> dev.nitrate.core.setup.PhoneCheck.NOTHING_NEW
                    else -> dev.nitrate.core.setup.PhoneCheck.NOTHING_HERE
                },
            )
            return@LaunchedEffect
        }
        watchedRun = watcher != null
        queue = list.drop(1)
        play(list.first())
    }

    // The black-level advice says more when the TV's EDID says whether it follows the box's colour range.
    val rgbSelectable by produceState<Boolean?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.nitrate.android.playback.EdidReader.read()?.rgbRangeSelectable }
    }
    val pictureSwitchTitle = stringResource(R.string.tv_check_section_picture_switch)
    val pictureLookTitle = stringResource(R.string.tv_check_section_picture_look)
    val audioTitle = stringResource(R.string.tv_check_section_audio)
    val decodingTitle = stringResource(R.string.tv_check_section_decoding)
    val phoneTitle = stringResource(R.string.tv_check_section_phone)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.tv_check_title), style = MaterialTheme.typography.headlineMedium)
                when {
                    clips == null -> Text(stringResource(R.string.tv_check_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    clips!!.isEmpty() -> Text(stringResource(R.string.tv_check_requires_companion), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val all = runList(toRun(questions))
                        Button(onClick = { if (all.isNotEmpty()) { watchedRun = watcher != null; queue = all.drop(1); play(all.first()) } }, modifier = Modifier.focusRequester(first)) {
                            Text(stringResource(R.string.tv_check_check_all, all.size, (all.size * 30 + 59) / 60))
                        }
                        // An update brought clips this device hasn't answered: just those.
                        val new = if (seen.isEmpty()) emptyList() else newList(toRun(dev.nitrate.core.setup.Checkup.newTvClips(seen.keys, questions)))
                        if (new.isNotEmpty()) OutlinedButton(onClick = { watchedRun = watcher != null; queue = new.drop(1); play(new.first()) }) { Text(stringResource(R.string.tv_check_new_only, new.size)) }
                    }
                }
                watcher?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(listOfNotNull(stringResource(R.string.tv_check_phone_watching), phoneName).joinToString(" · "), style = MaterialTheme.typography.titleMedium, color = Green)
                        OutlinedButton(onClick = { endWatching(PhoneWatch.STOPPED_ON_TV) }) { Text(stringResource(R.string.tv_check_stop_watching)) }
                    }
                }
            }
        }
        // Film motion and the like: questions only a phone answers, shown while one watches or once answered.
        val phoneQuestions = catalog.filter { PhoneWatch.isPhoneOnly(it) && PhoneWatch.isOwnQuestion(it) && (watcher != null || it.id in seen) }
        listOf(
            pictureSwitchTitle to questions.filter { it.isPicture },
            pictureLookTitle to questions.filter { it.isLook },
            audioTitle to questions.filter { !it.isPicture && !it.isDecode && !it.isLook },
            decodingTitle to questions.filter { it.isDecode },
            phoneTitle to phoneQuestions,
        ).forEach { (title, group) ->
            if (group.isNotEmpty()) item { Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) }
            items(group, key = { it.id }) { clip ->
                val s = seen[clip.id]
                ListItem(
                    selected = false,
                    onClick = {
                        queue = emptyList()
                        watchedRun = false
                        // With the phone watching, a question it answers is played by its own clip; a phone-only one needs it.
                        if (watcher != null) play(PhoneWatch.standIn(clip, toRun(catalog)) ?: clip)
                        else if (!PhoneWatch.isPhoneOnly(clip)) play(clip)
                        else { askedFrom = clip.id; askPhone = clip }
                    },
                    modifier = if (askedFrom == clip.id) Modifier.focusRequester(askedLine) else Modifier,
                    headlineContent = { Text(clip.titleWords.text()) },
                    supportingContent = {
                        Text(listOfNotNull(clip.lookForWords.text(), if (watcher == null && PhoneWatch.isPhoneOnly(clip)) stringResource(R.string.tv_check_requires_phone) else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    },
                    trailingContent = {
                        s?.let {
                            if (clip.isDecode) Text(
                                listOfNotNull(
                                    when {
                                        it.error != null -> stringResource(R.string.tv_check_does_not_play)
                                        it.format == TvCheck.INTERLACED -> when (it.answer) { Answer.YES -> stringResource(R.string.tv_check_smooth); Answer.NO -> stringResource(R.string.tv_check_combed); Answer.UNSURE -> stringResource(R.string.tv_check_not_sure) }
                                        else -> when (it.answer) { Answer.YES -> stringResource(R.string.tv_check_plays); Answer.NO -> stringResource(R.string.tv_check_stutters); Answer.UNSURE -> stringResource(R.string.tv_check_not_sure) }
                                    },
                                    it.decoder?.let { d -> TvCheck.decoderKind(d) },
                                ).joinToString(" · "),
                                color = when (it.answer) { Answer.NO -> Amber; Answer.YES -> Green; Answer.UNSURE -> MaterialTheme.colorScheme.onSurfaceVariant },
                            ) else Text(
                                listOfNotNull(
                                    if (it.format == TvCheck.CADENCE) when (it.answer) { Answer.YES -> stringResource(R.string.tv_check_smooth); Answer.NO -> stringResource(R.string.tv_check_judders); Answer.UNSURE -> stringResource(R.string.tv_check_not_sure) }
                                    else if (clip.isLook) when (it.answer) { Answer.YES -> stringResource(R.string.tv_check_looks_right); Answer.NO -> stringResource(R.string.tv_check_looks_wrong); Answer.UNSURE -> stringResource(R.string.tv_check_not_sure) }
                                    else when (it.answer) { Answer.YES -> stringResource(R.string.tv_check_seen); Answer.NO -> stringResource(R.string.tv_check_not_seen); Answer.UNSURE -> stringResource(R.string.tv_check_not_sure) },
                                    it.passthrough?.let { p -> if (p) stringResource(R.string.tv_check_sent_untouched) else stringResource(R.string.tv_check_decoded_here) },
                                    it.receiver?.let { r -> stringResource(R.string.tv_check_receiver, r) },
                                    it.phone?.let { p -> stringResource(R.string.tv_check_phone, p.text()) },
                                ).joinToString(" · "),
                                color = when (it.answer) { Answer.NO -> Amber; Answer.YES -> Green; Answer.UNSURE -> MaterialTheme.colorScheme.onSurfaceVariant },
                            )
                        } ?: Text(
                            baseline.known(clip, seen)?.let { stringResource(R.string.tv_check_known, it.text()) } ?: phoneNotes[clip.id]?.let { stringResource(R.string.tv_check_phone, it.text()) } ?: stringResource(R.string.tv_check_not_checked),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        }
        val advice = settings?.let { TvCheck.advice(seen, container.capabilities, it, rgbSelectable) }.orEmpty()
        if (advice.isNotEmpty()) {
            item { Text(stringResource(R.string.tv_check_what_to_do), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
            items(advice, key = { it.text.code() }) { a ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(a.text.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    val change = a.change
                    if (change != null) {
                        val key = (a.changeLabel ?: a.text).code()
                        if (key in applied) Text(stringResource(R.string.tv_check_done), color = MaterialTheme.colorScheme.primary)
                        else OutlinedButton(onClick = { scope.launch { container.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.TV_CHECK, change::apply); applied = applied + key } }) { Text(a.changeLabel?.text() ?: stringResource(R.string.tv_check_change_it)) }
                    }
                }
            }
        }
    }
    LaunchedEffect(clips) { if (!clips.isNullOrEmpty()) runCatching { first.requestFocus() } }

    askPhone?.let { clip ->
        PhoneCheckWaiting(
            container, dev.nitrate.core.setup.PhoneCheckPlan(tvCheck = true, audioSync = false),
            // Only a phone measures it: no going on without one.
            onWithout = null,
            onClose = { askPhone = null; if (!runCatching { askedLine.requestFocus() }.getOrDefault(false)) runCatching { first.requestFocus() } },
            needs = clip.titleWords.text(),
        )
    }

    // A receiver on the network asked what it's playing every few seconds while a sound clip plays.
    val link = settings?.receiver
    LaunchedEffect(playing?.id, link) {
        val clip = playing ?: return@LaunchedEffect
        if (clip.isPicture || clip.isDecode || clip.isLook || link == null) return@LaunchedEffect
        kotlinx.coroutines.delay(2_500)
        while (true) {
            container.receivers.signal(link)?.let { receiverSaid = it }
            kotlinx.coroutines.delay(2_000)
        }
    }
    // When it can tell, the receiver answers for the user.
    LaunchedEffect(asking?.id) {
        val clip = asking ?: return@LaunchedEffect
        val said = receiverSaid?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook } ?: return@LaunchedEffect
        dev.nitrate.core.receiver.ReceiverSignals.matches(said, clip.format)?.let { shows ->
            answer(clip, if (shows) Answer.YES else Answer.NO, said.label)
        }
    }

    playing?.let { clip ->
        // Film motion plays at the film's rate where real playback would switch for it (Match frame rate: Always), as the audio sync check's clips do.
        val cadence = clip.format == TvCheck.CADENCE
        val activity = remember { dev.nitrate.tv.ui.player.findActivityOf(context) }
        Dialog(onDismissRequest = { playing = null; if (PhoneWatch.isPhoneOnly(clip)) stopRun() else asking = clip }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val player = remember(clip.id) {
                val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf("Authorization" to container.server.authorizationHeader()))
                // Decode and look clips play as real playback does here (Nitrate's own decoders included), so what plays here is what they prove.
                val built = if (clip.isDecode || clip.isLook) dev.nitrate.android.playback.ClipPlayers.create(context, container.server, settings ?: dev.nitrate.core.playback.PlaybackSettings(), container.capabilities)
                else ExoPlayer.Builder(context)
                    .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
                    .setMediaSourceFactory(DefaultMediaSourceFactory(http))
                    .build()
                built.apply {
                        addAnalyticsListener(object : AnalyticsListener {
                            override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                                encoding = config.encoding
                            }
                            override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                                decoder = name
                            }
                            override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, name: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                                // The MP2 clip is about its sound; the others about their picture.
                                if (clip.format == TvCheck.MP2) decoder = name
                            }
                        })
                        addListener(object : Player.Listener {
                            var looked = false
                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                // The phone measures from the clip's first moments, for as long as it plays.
                                if (!isPlaying || looked) return
                                looked = true
                                lookAt(clip, built.duration.takeIf { it > 0 } ?: 20_000L)
                            }
                            override fun onPlaybackStateChanged(state: Int) {
                                if (state != Player.STATE_ENDED) return
                                playing = null
                                if (clip.isDecode) {
                                    val counters = videoDecoderCounters?.also { it.ensureUpdated() }
                                    val rendered = counters?.renderedOutputBufferCount ?: 0
                                    dropped = counters?.droppedBufferCount ?: 0
                                    // Only the interlaced clip needs eyes: the others say themselves whether they played smoothly,
                                    // unless no frame was counted (tunneled playback, or nothing shown): then eyes decide.
                                    if (clip.format != TvCheck.INTERLACED && rendered > 0) answer(clip, TvCheck.decoded(rendered, dropped ?: 0)) else asking = clip
                                } else ended(clip)
                            }
                            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                if (!clip.isDecode) return
                                failed = error.errorCodeName
                                playing = null
                                answer(clip, Answer.NO)
                            }
                        })
                        container.server.checkClipUrl(clip.id)?.let { setMediaItem(MediaItem.fromUri(it)) }
                        if (!cadence) {
                            prepare()
                            playWhenReady = true
                        }
                    }
            }
            // Film motion: the TV switched to the clip's rate first (when matching is Always), and back after.
            if (cadence) LaunchedEffect(player) {
                if (activity != null && container.playbackSettings.current().frameRateMatch == dev.nitrate.core.playback.FrameRateMatch.ALWAYS) {
                    runCatching { dev.nitrate.tv.ui.player.switchForClip(activity, 23.976f) }
                }
                player.prepare()
                player.playWhenReady = true
            }
            DisposableEffect(player) {
                onDispose {
                    player.release()
                    if (cadence) activity?.let { dev.nitrate.tv.ui.player.releaseClipRate(it) }
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                // One window for the whole run: each clip's own player is put on it as that clip starts
                // (left to the first, the next clips played with nowhere to show and the first's last picture stayed).
                AndroidView(
                    factory = { ctx -> PlayerView(ctx).apply { useController = false } },
                    update = { view -> if (view.player !== player) view.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    listOfNotNull(clip.titleWords.text(), watcher?.takeIf { PhoneWatch.watchKind(clip) != null }?.let { stringResource(R.string.tv_check_named_phone_watching, phoneName ?: stringResource(R.string.tv_check_your_phone)) }, stringResource(R.string.tv_check_back_to_stop)).joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.TopEnd).padding(24.dp).background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    // Waiting for what the phone saw: a moment, or the person answers it themselves.
    waiting?.let { clip ->
        val question = PhoneWatch.questionOf(clip, catalog)
        dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { waiting = null; stopRun() }, width = 760) {
            Text(question.title, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.tv_check_measuring, phoneName ?: stringResource(R.string.tv_check_your_phone)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val mine = remember { FocusRequester() }
            OutlinedButton(onClick = { waiting = null; fallBack(clip) }, modifier = Modifier.focusRequester(mine)) {
                Text(if (PhoneWatch.isOwnQuestion(clip)) stringResource(R.string.tv_check_skip_it) else stringResource(R.string.tv_check_answer_myself))
            }
            if (queue.isNotEmpty()) Text(pluralStringResource(R.plurals.tv_check_more_to_go, queue.size, queue.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            TakeFocus(mine)
        }
    }

    asking?.let { clip ->
        dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { asking = null; stopRun() }, width = 760) {
            Text(clip.titleWords.text(), style = MaterialTheme.typography.headlineSmall)
            Text(clip.lookForWords.text(), style = MaterialTheme.typography.bodyMedium)
            receiverSaid?.takeIf { !clip.isPicture && !clip.isDecode && !clip.isLook }?.let { Text(stringResource(R.string.tv_check_receiver, it.label), style = MaterialTheme.typography.bodyMedium) }
            // Why the phone couldn't tell, when it watched.
            phoneNotes[clip.id]?.let { Text(stringResource(R.string.tv_check_phone, it.text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(
                when {
                    clip.format == TvCheck.INTERLACED -> stringResource(R.string.tv_check_ask_interlaced)
                    clip.format == TvCheck.BLACK_LEVEL -> stringResource(R.string.tv_check_ask_black_level)
                    clip.format == TvCheck.FILM_GRAIN -> stringResource(R.string.tv_check_ask_film_grain)
                    clip.isDecode -> stringResource(R.string.tv_check_ask_decode)
                    clip.isPicture -> stringResource(R.string.tv_check_ask_picture)
                    else -> stringResource(R.string.tv_check_ask_receiver)
                },
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp),
            )
            // Where to look: the TV's own word for it, never the clip's words or Nitrate's label in the corner.
            if (clip.isPicture) {
                val displayHdr = remember { dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr }
                Text(stringResource(R.string.tv_check_where_to_look), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // What the box itself knows, for a TV that shows no badge: what the screen said it takes.
                val wanted = when (clip.format) { "HDR10" -> "HDR10"; "HLG" -> "HLG"; "HDR10Plus" -> "HDR10+"; "DOVI" -> "Dolby Vision"; else -> null }
                when {
                    displayHdr == null || wanted == null -> {}
                    displayHdr.isEmpty() ->
                        Text(stringResource(if (dev.nitrate.tv.ui.player.isFireTv()) R.string.tv_check_box_no_hdr_fire_tv else R.string.tv_check_box_no_hdr), style = MaterialTheme.typography.bodyMedium, color = Amber)
                    wanted in displayHdr ->
                        Text(stringResource(R.string.tv_check_box_accepts, wanted), style = MaterialTheme.typography.bodyMedium, color = Green)
                    else ->
                        Text(stringResource(R.string.tv_check_box_accepts_other, displayHdr.sorted().joinToString(", "), wanted, if ("HDR10" in displayHdr) "HDR10" else stringResource(R.string.tv_check_ordinary_picture)), style = MaterialTheme.typography.bodyMedium, color = Amber)
                }
            }
            val firstAnswer = remember { FocusRequester() }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Answer.entries.forEachIndexed { i, a ->
                    FilterChip(false, { answer(clip, a) }, modifier = if (i == 0) Modifier.focusRequester(firstAnswer) else Modifier) { Text(a.label.text()) }
                }
                OutlinedButton(onClick = { asking = null; play(clip) }) { Text(stringResource(R.string.tv_check_play_again)) }
            }
            if (queue.isNotEmpty()) Text(pluralStringResource(R.plurals.tv_check_more_to_go, queue.size, queue.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            TakeFocus(firstAnswer)
        }
    }
}
