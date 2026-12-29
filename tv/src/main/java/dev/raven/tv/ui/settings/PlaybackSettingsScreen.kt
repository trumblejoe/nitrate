package dev.raven.tv.ui.settings

import androidx.compose.ui.graphics.Color
import dev.raven.tv.ui.theme.errorText
import dev.raven.android.words.text
import dev.raven.core.words.code
import dev.raven.core.words.isBlank
import dev.raven.core.playback.capabilityLabel
import dev.raven.core.playback.formatBitrate
import dev.raven.core.playback.SoundMode
import dev.raven.core.playback.soundMode
import dev.raven.core.playback.withSoundMode
import androidx.compose.foundation.background

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.raven.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.CapabilityRules
import dev.raven.core.playback.EffectiveCapability
import dev.raven.core.playback.MaxResolution
import dev.raven.core.playback.Override
import dev.raven.core.playback.PlaybackSettings
import dev.raven.android.storage.PlaybackSettingsStore
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.raven.tv.R

private val PagePadding = 58.dp

/** The TV's playback settings pages: Settings → Picture & Sound, its Your equipment and Advanced pages, and Subtitles. */
enum class PlaybackPage { MAIN, EQUIPMENT, ADVANCED, SUBTITLES }

@Composable
fun PlaybackSettingsScreen(
    store: PlaybackSettingsStore,
    capabilities: DeviceCapabilities,
    page: PlaybackPage = PlaybackPage.MAIN,
    onAdvanced: () -> Unit = {},
    onEquipment: () -> Unit = {},
    /** Fixes to offer: other household devices' on the same receiver, the HDMI report's ([dev.raven.android.AppContainer.receiverOffers]). */
    receiverOffers: suspend (String) -> List<dev.raven.core.playback.ReceiverOffer> = { emptyList() },
    /** The HDMI report, where the box lets apps read it ([dev.raven.android.AppPlatform.hdmiReport]). */
    hdmiReport: () -> dev.raven.core.playback.EdidFacts? = { null },
    /** Sends a log to the server and answers the file's name (null: not offered). */
    sendLog: (suspend (String) -> String)? = null,
    /** Opens Your setup (null: not offered). */
    /** Receivers on the home network (null: not offered). */
    receivers: dev.raven.core.receiver.ReceiverReader? = null,
    /** Works out how the box is wired ([dev.raven.android.AppContainer.detectWiring]), as the page opens and the HDMI setup changes. */
    detectWiring: suspend () -> Unit = {},
) {
    val settings by store.settings.collectAsState(PlaybackSettings())
    val soundOutput = dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState().value
    val receiver = soundOutput?.name.orEmpty()
    // The HDMI setup changing (a receiver switching inputs, the TV turning on) asks again.
    val hdmiChanges by dev.raven.android.playback.EdidReader.changes(androidx.compose.ui.platform.LocalContext.current).collectAsState(0)
    androidx.compose.runtime.LaunchedEffect(hdmiChanges, page) { if (page == PlaybackPage.MAIN || page == PlaybackPage.EQUIPMENT) runCatching { detectWiring() } }
    val offers by androidx.compose.runtime.produceState(emptyList<dev.raven.core.playback.ReceiverOffer>(), receiver, hdmiChanges, settings.decodeHere, settings.dtsCoreOnly, settings.measuredSync, settings.speakerLayouts) {
        value = if (page == PlaybackPage.MAIN) receiverOffers(receiver) else emptyList()
    }
    val scope = rememberCoroutineScope()
    val update: ((PlaybackSettings) -> PlaybackSettings) -> Unit = { f -> scope.launch { store.update(f) } }
    val first = remember { FocusRequester() }
    // A film's rate kept for the menus goes as soon as it's no longer wanted.
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(settings.frameRateMatch, settings.refreshHold) {
        if (settings.frameRateMatch != dev.raven.core.playback.FrameRateMatch.ALWAYS || settings.refreshHold == dev.raven.core.playback.RefreshHold.NEVER) {
            (context as? android.app.Activity ?: (context as? android.content.ContextWrapper)?.baseContext as? android.app.Activity)
                ?.let { dev.raven.tv.ui.player.resetRefreshRate(it) }
        }
    }
    // The page's first line takes focus (the main page's: the first suggestion, else Sound), again when the settings arrive with a suggestion at the top
    // (receiver offers come later and never take it). The line can still be being placed on the frame
    // of the request, so it's asked again on the next frames until it takes focus.
    val troubled = dev.raven.core.playback.PlayTrouble.suggestions(settings, capabilities.ravenDecodes).isNotEmpty()
    LaunchedEffect(troubled) {
        repeat(30) {
            if (runCatching { first.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // Formats: every format, or only those changed from Automatic.
    val changedOnly = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    // Subtitles: the sample stays in view beside the settings as they scroll and change.
    val sample = page == PlaybackPage.SUBTITLES
    Row(Modifier.fillMaxSize()) {
    LazyColumn(
        contentPadding = if (sample) PaddingValues(start = PagePadding, end = 28.dp, top = 36.dp, bottom = 36.dp) else PaddingValues(horizontal = PagePadding, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.weight(1f).fillMaxHeight(),
    ) {
        // Keyed, like the main page's lines: the list stays at its top and the focused line keeps
        // focus when suggestions arrive above it.
        item(key = "heading") {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (page) {
                        PlaybackPage.MAIN -> stringResource(R.string.playback_settings_title)
                        PlaybackPage.EQUIPMENT -> stringResource(R.string.playback_settings_title_equipment)
                        PlaybackPage.ADVANCED -> stringResource(R.string.playback_settings_title_advanced)
                        PlaybackPage.SUBTITLES -> stringResource(R.string.playback_settings_title_subtitles)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (page == PlaybackPage.EQUIPMENT) Text(
                    stringResource(R.string.playback_settings_device_line, capabilities.model, capabilities.displayWidth, capabilities.displayHeight),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScopeTag(dev.raven.core.settings.SettingScope.DEVICE)
            }
        }
        when (page) {
            PlaybackPage.MAIN -> mainPage(settings, update, onAdvanced, onEquipment, first, offers, capabilities.ravenDecodes)
            PlaybackPage.EQUIPMENT -> equipmentPage(settings, update, first, receivers, capabilities.hdr, hdmiReport, sendLog, capabilities.audio["ac3"]?.passthrough == true)
            PlaybackPage.ADVANCED -> advancedPage(settings, capabilities, update, store, scope, first, changedOnly)
            PlaybackPage.SUBTITLES -> subtitlesPage(settings, update, first)
        }
    }
    if (sample) SubtitleSampleCard(settings.subtitleStyle, Modifier.padding(top = 96.dp, end = PagePadding).width(400.dp))
    }
}

private fun LazyListScope.mainPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    onAdvanced: () -> Unit,
    onEquipment: () -> Unit,
    first: FocusRequester,
    offers: List<dev.raven.core.playback.ReceiverOffer> = emptyList(),
    ravenDecodes: Set<String> = emptySet(),
) {
    val suggestions = dev.raven.core.playback.PlayTrouble.suggestions(settings, ravenDecodes)
    val hasSuggestions = suggestions.isNotEmpty()
    // Suggestions first, only when there are some: what real plays showed (PlayTrouble), what other
    // household devices on the same receiver chose and the HDMI report's starting points (ReceiverFixes).
    // Offered, never applied by themselves.
    val suggesting = offers.isNotEmpty() || suggestions.isNotEmpty()
    if (suggesting) section(R.string.playback_settings_suggestions)
    suggestions.forEachIndexed { i, t ->
        item(key = "trouble-${t.key}") {
            val device = t.tally.label.text().substringBefore(" · ")
            val fix = t.fix
            // A picture's way is the same whatever the sound output: no device under it.
            val under = device.takeUnless { t.key.startsWith(dev.raven.core.playback.PlayTrouble.PICTURE) }
            val focusFirst = if (i == 0) Modifier.focusRequester(first) else Modifier
            if (fix != null) {
                ChoiceRow(stringResource(R.string.playback_settings_warning, t.headline.text()), t.fixLabel?.text() ?: stringResource(R.string.playback_settings_change_it), under, focusFirst) {
                    update { dev.raven.core.playback.PlayTrouble.dismissed(fix.apply(it), t.key) }
                }
            } else {
                ChoiceRow(stringResource(R.string.playback_settings_warning, t.headline.text()), stringResource(R.string.playback_settings_count_again), under, focusFirst) { update { dev.raven.core.playback.PlayTrouble.dismissed(it, t.key) } }
            }
        }
        if (t.fix != null) item(key = "trouble-keep-${t.key}") {
            ChoiceRow(stringResource(R.string.playback_settings_keep_as_is), stringResource(R.string.playback_settings_not_now), null) { update { dev.raven.core.playback.PlayTrouble.dismissed(it, t.key) } }
        }
    }
    offers.forEachIndexed { i, o ->
        item(key = "offer-$i") {
            ChoiceRow(o.headline.text(), o.action.text(), null) { update { dev.raven.core.playback.ReceiverFixes.take(it, o) } }
        }
    }
    section(R.string.playback_settings_audio)
    item(key = "sound") {
        val mode = settings.soundMode
        ListItem(
            selected = false,
            modifier = if (hasSuggestions) Modifier else Modifier.focusRequester(first),
            onClick = { update { it.withSoundMode(SoundMode.entries[(mode.ordinal + 1) % SoundMode.entries.size]) } },
            headlineContent = { Text(stringResource(R.string.playback_settings_sound)) },
            supportingContent = if (mode == SoundMode.NORMAL) null else { { Text(stringResource(R.string.playback_settings_sound_decoded)) } },
            trailingContent = { Text("${mode.label.text()}  ›", color = dev.raven.tv.ui.theme.accentText()) },
        )
    }
    item(key = "audio-sync") {
        // Coarse steps here; the player's menu fine-tunes while you listen.
        val steps = listOf(-300, -200, -100, -50, 0, 50, 100, 200, 300)
        ChoiceRow(stringResource(R.string.playback_settings_audio_sync), dev.raven.core.playback.AudioSync.label(settings.audioDelayMs).text(), null) {
            update { it.copy(audioDelayMs = steps.firstOrNull { s -> s > it.audioDelayMs } ?: steps.first()) }
        }
    }
    item(key = "keep-in-sync") {
        ToggleRow(
            stringResource(R.string.playback_settings_keep_in_sync), settings.autoResync, null,
        ) { v -> update { it.copy(autoResync = v) } }
    }
    item(key = "music-loudness") {
        // Music: songs evened out in loudness, from Jellyfin's own measurement of each.
        val levelling = dev.raven.core.music.Levelling.entries
        ChoiceRow(stringResource(R.string.playback_settings_music_loudness), settings.levelling.label.text(), null) {
            update { it.copy(levelling = levelling[(it.levelling.ordinal + 1) % levelling.size]) }
        }
    }
    section(R.string.playback_settings_streaming)
    item(key = "quality-home") {
        ChoiceRow(stringResource(R.string.playback_settings_quality_home), formatBitrate(settings.maxBitrate).text(), null) {
            val list = PlaybackSettings.BITRATES
            update { it.copy(maxBitrate = list[(list.indexOf(it.maxBitrate) + 1).mod(list.size)]) }
        }
    }
    item(key = "quality-away") {
        ChoiceRow(stringResource(R.string.playback_settings_quality_away), formatBitrate(settings.awayMaxBitrate).text(), stringResource(R.string.playback_settings_quality_away_detail)) {
            val list = PlaybackSettings.AWAY_BITRATES
            update { it.copy(awayMaxBitrate = list[(list.indexOf(it.awayMaxBitrate) + 1).mod(list.size)]) }
        }
    }
    item(key = "auto-lower") {
        ToggleRow(stringResource(R.string.playback_settings_auto_lower), settings.autoLowerQuality, null) { v ->
            update { it.copy(autoLowerQuality = v) }
        }
    }
    section(R.string.playback_settings_picture)
    item(key = "frame-rate") {
        val m = settings.frameRateMatch
        ChoiceRow(stringResource(R.string.playback_settings_match_frame_rate), m.label.text(), null) {
            val all = dev.raven.core.playback.FrameRateMatch.entries
            update { it.copy(frameRateMatch = all[(m.ordinal + 1) % all.size]) }
        }
    }
    if (settings.frameRateMatch == dev.raven.core.playback.FrameRateMatch.ALWAYS) item(key = "refresh-hold") {
        val h = settings.refreshHold
        ChoiceRow(stringResource(R.string.playback_settings_stay_film_rate), h.label.text(), null) {
            val all = dev.raven.core.playback.RefreshHold.entries
            update { it.copy(refreshHold = all[(h.ordinal + 1) % all.size]) }
        }
    }
    item(key = "refresh-rate-info") {
        var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        ListItem(
            selected = false,
            onClick = { open = true },
            headlineContent = { Text(stringResource(R.string.playback_settings_refresh_info)) },
            trailingContent = { Text("ⓘ", color = dev.raven.tv.ui.theme.accentText()) },
        )
        if (open) RefreshRateInfo { open = false }
    }
    section(R.string.playback_settings_more)
    item(key = "equipment") {
        ListItem(
            selected = false,
            onClick = onEquipment,
            headlineContent = { Text(stringResource(R.string.playback_settings_title_equipment)) },
            supportingContent = { Text(stringResource(R.string.playback_settings_equipment_detail)) },
            trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
        )
    }
    item(key = "advanced") {
        ListItem(
            selected = false,
            onClick = onAdvanced,
            headlineContent = { Text(stringResource(R.string.playback_settings_advanced)) },
            supportingContent = { Text(stringResource(R.string.playback_settings_advanced_detail)) },
            trailingContent = { Text("›", color = dev.raven.tv.ui.theme.accentText()) },
        )
    }
}

/** Your equipment: what this device plays through (how it's connected, the TV, the speakers and receiver), set once and then left. */
private fun LazyListScope.equipmentPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    first: FocusRequester,
    receivers: dev.raven.core.receiver.ReceiverReader?,
    displayHdr: Set<String>,
    hdmiReport: () -> dev.raven.core.playback.EdidFacts?,
    sendLog: (suspend (String) -> String)?,
    takesDolby: Boolean,
) {
    section(R.string.playback_settings_connection)
    item(key = "wiring") { WiringRow(settings, update, Modifier.focusRequester(first)) }
    if (settings.wiringNow != null) item(key = "wiring-guide") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        WiringGuideRow(settings, output?.name)
    }
    item(key = "screen-sheet") { ScreenSheetRow(hdmiReport, settings, update, sendLog) }
    // The TV this device shows on: the wiring guide names its maker, the household summary carries it.
    item(key = "tv-model") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        TvModelRow(settings, output?.name.orEmpty(), update, found = { receivers?.devices().orEmpty() })
    }
    section(R.string.playback_settings_speakers_receiver)
    item(key = "speakers") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        dev.raven.tv.ui.player.SpeakersSettings(settings, output, update)
    }
    // The receiver or soundbar's model, on outputs that can carry surround (HDMI, USB…).
    item(key = "receiver-model") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        output?.takeIf { !it.kind.stereoOnly }?.let { ReceiverModelRow(settings, it, update, found = { receivers?.devices().orEmpty() }) }
    }
    if (receivers != null) item(key = "receiver") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        ReceiverRow(settings, update, receivers, output)
    }
    // What the HDMI device says of itself (name, lip-sync latencies, sound formats), only on boxes that let Raven read it.
    item(key = "hdmi-report") {
        val output by dev.raven.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        val changes by dev.raven.android.playback.EdidReader.changes(androidx.compose.ui.platform.LocalContext.current).collectAsState(0)
        val report by androidx.compose.runtime.produceState<dev.raven.core.playback.EdidFacts?>(null, output, changes) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.raven.android.playback.EdidReader.read() }
        }
        report?.let { r ->
            Column {
                ChoiceRow(stringResource(R.string.playback_settings_hdmi_report), "", r.describe().text()) {}
                // Where it and this box disagree about what goes untouched.
                (r.disagreements(output) + r.hdrNotes(displayHdr)).forEach { note -> ChoiceRow(stringResource(R.string.playback_settings_warning, note.text()), "", null) {} }
            }
        }
    }
    item(key = "dts-output") {
        // DTS to a receiver: the whole DTS-HD stream, its DTS core only (keeps time on devices
        // that pass DTS-HD unreliably), or decoded here.
        val all = dev.raven.core.playback.DtsOutput.entries
        val o = settings.dtsOutput
        ChoiceRow(stringResource(R.string.playback_settings_dts), o.label.text(), null) { update { it.withDtsOutput(all[(o.ordinal + 1) % all.size]) } }
    }
    // Processed sound sent as Dolby Digital, where this device passes Dolby Digital to the TV or receiver.
    if (takesDolby) item(key = "processed-as-dolby") {
        ToggleRow(
            stringResource(R.string.playback_settings_processed_as_dolby), settings.processedAsDolby, stringResource(R.string.playback_settings_processed_as_dolby_note),
        ) { v -> update { it.copy(processedAsDolby = v) } }
    }
    // Audio sync measured by the phone's check, per way the sound goes out; cleared in one go.
    // One line per sound output measured (tunneled playback apart), each cleared on its own.
    settings.measuredSync.entries.sortedBy { it.value.label.code() }.forEach { (device, m) ->
        item(key = "measured-sync-$device") {
            val from = if (m.base != 0) R.string.playback_settings_sync_from_hdmi else R.string.playback_settings_sync_from_phone
            val values = listOfNotNull(m.base.takeIf { it != 0 }?.let { stringResource(R.string.playback_settings_sync_all, dev.raven.core.playback.AvSync.signed(it)) }, dev.raven.core.playback.AvSync.summary(m.sound, m.picture)?.text())
            ChoiceRow(stringResource(from, if (m.label.isBlank) device else m.label.text()), stringResource(R.string.playback_settings_clear), values.joinToString(" · ")) {
                update { it.copy(measuredSync = it.measuredSync - device) }
            }
        }
    }
}

private fun LazyListScope.advancedPage(
    settings: PlaybackSettings,
    capabilities: DeviceCapabilities,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    store: PlaybackSettingsStore,
    scope: kotlinx.coroutines.CoroutineScope,
    first: FocusRequester,
    changedOnly: androidx.compose.runtime.MutableState<Boolean>,
) {
    section(R.string.playback_settings_picture)
    item {
        ToggleRow(
            stringResource(R.string.playback_settings_tunneling), settings.tunneling,
            stringResource(R.string.playback_settings_next_play),
            Modifier.focusRequester(first),
        ) { v -> update { it.copy(tunneling = v) } }
    }
    item {
        ToggleRow(
            stringResource(R.string.playback_settings_deinterlace), settings.deinterlaceOnServer,
            stringResource(R.string.playback_settings_deinterlace_detail),
        ) { v -> update { it.copy(deinterlaceOnServer = v) } }
    }
    item {
        ChoiceRow(stringResource(R.string.playback_settings_convert_size), settings.convertSize.label.text(), stringResource(R.string.playback_settings_convert_size_detail)) {
            update { it.copy(convertSize = dev.raven.core.playback.ConvertSize.entries[(it.convertSize.ordinal + 1) % dev.raven.core.playback.ConvertSize.entries.size]) }
        }
    }
    item {
        val how = CapabilityRules.profile7(capabilities, settings)
        ToggleRow(
            stringResource(R.string.playback_settings_profile7), settings.convertProfile7,
            stringResource(R.string.playback_settings_now, how.label.text()),
        ) { v -> update { it.copy(convertProfile7 = v) } }
    }
    item {
        val t = settings.threeD
        ChoiceRow(stringResource(R.string.playback_settings_three_d), t.label.text(), stringResource(R.string.playback_settings_next_play)) {
            val all = dev.raven.core.playback.ThreeDMode.entries
            update { it.copy(threeD = all[(t.ordinal + 1) % all.size]) }
        }
    }
    item {
        ChoiceRow(stringResource(R.string.playback_settings_max_resolution), settings.maxResolution.label.text(), null) {
            update { it.copy(maxResolution = MaxResolution.entries[(it.maxResolution.ordinal + 1) % MaxResolution.entries.size]) }
        }
    }
    section(R.string.playback_settings_troubleshooting)
    item { ToggleRow(stringResource(R.string.playback_settings_direct_play), settings.allowDirectPlay, null) { v -> update { it.copy(allowDirectPlay = v) } } }
    item { ToggleRow(stringResource(R.string.playback_settings_direct_stream), settings.allowDirectStream, null) { v -> update { it.copy(allowDirectStream = v) } } }

        // Formats at a glance: what goes where, how many are changed, and the way back to Automatic.
        val videoCaps = CapabilityRules.videoCodecs(capabilities, settings)
        val audioCaps = CapabilityRules.audioCodecs(capabilities, settings)
        val hdrCaps = CapabilityRules.hdrFormats(capabilities, settings)
        val allIds = (videoCaps + audioCaps + hdrCaps).map { it.id } + listOfNotNull(CapabilityRules.h264Profiles(capabilities, settings)?.id)
        fun shown(id: String) = !changedOnly.value || !dev.raven.core.playback.FormatChoices.isAutomatic(settings, id)
        burnInSettings(settings, update)
        section(R.string.playback_settings_formats_summary)
        item(key = "formats-summary") {
            ListItem(
                selected = false, onClick = {},
                headlineContent = { Text(dev.raven.core.playback.FormatChoices.summaryWords(dev.raven.core.playback.FormatChoices.summary(capabilities, settings, audioCaps.map { it.id }, allIds)).text(), style = MaterialTheme.typography.bodyMedium) },
            )
        }
        item(key = "formats-changed-only") {
            ToggleRow(stringResource(R.string.playback_settings_formats_changed_only), changedOnly.value, null) { v -> changedOnly.value = v }
        }
        val changedIds = allIds.filter { !dev.raven.core.playback.FormatChoices.isAutomatic(settings, it) }
        if (changedIds.isNotEmpty()) item(key = "formats-all-automatic") {
            // Two presses: the first says what the second will do.
            var armed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            ChoiceRow(
                stringResource(R.string.playback_settings_formats_all_automatic),
                stringResource(if (armed) R.string.playback_settings_formats_all_automatic_confirm else R.string.playback_settings_formats_all_automatic_go),
                pluralStringResource(R.plurals.playback_settings_formats_all_automatic_detail, changedIds.size, changedIds.size),
            ) {
                if (armed) { update { dev.raven.core.playback.FormatChoices.allAutomatic(it, changedIds) }; armed = false } else armed = true
            }
        }

        section(R.string.playback_settings_formats_video, R.string.playback_settings_formats_video_detail)
        items(videoCaps.filter { shown(it.id) }, key = { it.id }) { cap ->
            val c = capabilities.video[cap.id]
            val reported = c?.let {
                stringResource(
                    if (it.tenBit) (if (it.softwareTenBit) R.string.playback_settings_video_10bit_ffmpeg else R.string.playback_settings_video_10bit)
                    else (if (it.softwareTenBit) R.string.playback_settings_video_8bit_ffmpeg else R.string.playback_settings_video_8bit),
                    it.maxWidth, it.maxHeight, dev.raven.core.playback.Decoders.describe(it.decoderName).text(),
                )
            }
            val limits = listOfNotNull(
                settings.codecMaxHeight[cap.id]?.let { stringResource(R.string.playback_settings_limit_height, it) },
                settings.codecMaxLevel[cap.id]?.let { stringResource(R.string.playback_settings_limit_level, dev.raven.core.playback.CodecLevels.label(cap.id, it)) },
                settings.codecMaxRefs[cap.id]?.let { stringResource(R.string.playback_settings_limit_refs, it) },
                stringResource(R.string.playback_settings_limit_8bit).takeIf { cap.id in settings.eightBitOnly },
                stringResource(R.string.playback_settings_limit_10bit).takeIf { cap.id in settings.tenBitAllowed },
                stringResource(R.string.playback_settings_limit_software).takeIf { c != null && !c.hardware && settings.overrides[cap.id] != dev.raven.core.playback.Override.ALWAYS },
            )
            CapabilityRow(cap, reported, limits, settings, update, measured = dev.raven.core.playback.PlaybackTest.measured(settings.deviceCheck, cap.id)?.text(), ravenDecodes = capabilities.ravenDecodes)
        }
        // H.264 4:2:2 and 4:4:4 that the device's decoders lack: Raven's software decoder (Automatic) or the server.
        CapabilityRules.h264Profiles(capabilities, settings)?.takeIf { shown(it.id) }?.let { cap ->
            item(key = cap.id) {
                CapabilityRow(
                    cap, stringResource(R.string.playback_settings_h264_profiles), emptyList(), settings, update, prefix = "",
                    measured = dev.raven.core.playback.DecodeGroups.libraryNote(settings, dev.raven.core.playback.DecodeGroups.H264_422)?.text(),
                )
            }
        }

        section(R.string.playback_settings_hdr_formats, R.string.playback_settings_hdr_formats_detail)
        items(hdrCaps.filter { shown(it.id) }, key = { it.id }) { cap ->
            CapabilityRow(cap, if (cap.claimed) stringResource(R.string.playback_settings_display_supports) else null, emptyList(), settings, update)
        }
        // HDR on this screen without HDR: tone-mapped by the decoder here rather than the server, once proven.
        dev.raven.core.playback.ToneMapping.capability(capabilities, settings)?.takeIf { shown(it.id) }?.let { cap ->
            item(key = cap.id) {
                CapabilityRow(
                    cap, dev.raven.core.playback.ToneMapping.found(settings.deviceCheck)?.text() ?: stringResource(R.string.playback_settings_not_run_yet),
                    listOfNotNull(dev.raven.core.playback.ToneMapping.leftAsHdr(capabilities, settings)?.text()), settings, update, prefix = stringResource(R.string.playback_settings_prefix_test),
                )
            }
        }

        section(R.string.playback_settings_formats_audio)
        items(audioCaps.filter { shown(it.id) }, key = { it.id }) { cap ->
            AudioFormatRow(cap.id, capabilities, settings, update)
        }
        item(key = "passthrough-extras") {
            // What the receiver takes as it is beyond the basic formats (sent automatically when it can).
            val context = androidx.compose.ui.platform.LocalContext.current
            val extras = dev.raven.core.playback.DeviceCapabilities.PASSTHROUGH_EXTRAS.joinToString("  ·  ") { e ->
                if (e in capabilities.passthroughExtras) context.getString(R.string.playback_settings_extra_passed, e) else context.getString(R.string.playback_settings_extra_no, e)
            }
            ListItem(selected = false, onClick = {}, headlineContent = { Text(stringResource(R.string.playback_settings_lossless)) },
                supportingContent = { Text(extras) })
        }

}

/** Where the settings on a page apply: this TV only, its display profile, or every device. */
@Composable
fun ScopeTag(scope: dev.raven.core.settings.SettingScope, profile: String? = null) {
    Text(
        scope.label(tv = true, profile).text(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), androidx.tv.material3.MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Settings → Updates: check now, and whether to check when Raven opens. */
@Composable
fun UpdatesScreen(updater: dev.raven.android.update.AppUpdater, container: dev.raven.android.AppContainer? = null) {
    val first = remember { FocusRequester() }
    TakeFocus(first)
    LazyColumn(contentPadding = PaddingValues(horizontal = PagePadding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.playback_settings_updates), style = MaterialTheme.typography.headlineMedium)
            }
        }
        item { if (updater.byStore) StoreUpdateRow(updater, Modifier.focusRequester(first)) else UpdateRows(updater, Modifier.focusRequester(first)) }
        // Admins: the server's Raven Companion plugin, checked now and finished with a restart.
        if (container != null) item { CompanionUpdateRows(container) }
    }
}

@Composable
private fun CompanionUpdateRows(container: dev.raven.android.AppContainer) {
    val u by container.companionUpdates.collectAsState()
    LaunchedEffect(Unit) { container.refreshCompanionUpdates() }
    val status = u ?: return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf(false) }
    val checkingLabel = stringResource(R.string.playback_settings_checking)
    val restartingNote = stringResource(R.string.playback_settings_restarting)
    Column(Modifier.padding(top = 24.dp)) {
        Text(stringResource(R.string.playback_settings_companion), style = MaterialTheme.typography.titleLarge)
        ChoiceRow(stringResource(R.string.playback_settings_check_now), busy ?: stringResource(R.string.playback_settings_version, status.running), note ?: status.summary.text()) {
            if (busy != null) return@ChoiceRow
            busy = checkingLabel
            scope.launch { note = container.checkCompanionUpdates(); busy = null }
        }
        if (status.restartNeeded) ChoiceRow(
            stringResource(R.string.playback_settings_restart_now),
            if (status.playing > 0) stringResource(R.string.playback_settings_something_playing) else stringResource(R.string.playback_settings_starts_version, status.waiting.toString()),
            if (status.playing > 0) stringResource(R.string.playback_settings_would_stop) else stringResource(R.string.playback_settings_back_soon),
        ) { if (status.canRestart) confirming = true else scope.launch { container.refreshCompanionUpdates() } }
    }
    if (confirming) dev.raven.tv.ui.lists.TvDialog({ confirming = false }, width = 520) {
        val focus = remember { FocusRequester() }
        Text(stringResource(R.string.playback_settings_restart_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.playback_settings_restart_note))
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.raven.tv.ui.theme.OutlinedButton(onClick = { confirming = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.playback_settings_not_now)) }
            dev.raven.tv.ui.theme.Button(onClick = { confirming = false; scope.launch { note = container.restartForCompanionUpdate() ?: restartingNote } }) { Text(stringResource(R.string.playback_settings_restart)) }
        }
        TakeFocus(focus)
    }
}

/** The Appstore's copy: which version this is, and Raven's page in the Appstore, where its updates come from. */
@Composable
private fun StoreUpdateRow(updater: dev.raven.android.update.AppUpdater, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    ChoiceRow(
        stringResource(R.string.playback_settings_store),
        stringResource(R.string.playback_settings_app_version, updater.versionName),
        stringResource(R.string.playback_settings_store_detail),
        modifier,
    ) {
        // Amazon's own address for an app's page; nothing happens on a device without the Appstore.
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("amzn://apps/android?p=${context.packageName}"))) }
    }
}

@Composable
private fun UpdateRows(updater: dev.raven.android.update.AppUpdater, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    val auto by updater.autoCheck.collectAsState()
    Column {
        ChoiceRow(
            stringResource(R.string.playback_settings_check_updates),
            stringResource(R.string.playback_settings_app_version, updater.versionName),
            when (val s = state) {
                dev.raven.android.update.UpdateState.Checking -> stringResource(R.string.playback_settings_checking)
                dev.raven.android.update.UpdateState.UpToDate -> stringResource(R.string.playback_settings_up_to_date)
                is dev.raven.android.update.UpdateState.Available -> stringResource(R.string.playback_settings_available, s.release.title)
                is dev.raven.android.update.UpdateState.Downloading -> stringResource(R.string.playback_settings_downloading, (s.progress * 100).toInt())
                else -> null
            },
            modifier,
        ) { updater.check() }
        val channel by updater.channel.collectAsState()
        if (channel != dev.raven.core.update.UpdateChannel.NONE) {
            ToggleRow(
                stringResource(R.string.playback_settings_beta), channel == dev.raven.core.update.UpdateChannel.BETA,
                if (updater.builtFor == dev.raven.core.update.UpdateChannel.BETA) stringResource(R.string.playback_settings_beta_detail_on_beta) else stringResource(R.string.playback_settings_beta_detail),
                onToggle = { on -> updater.setChannel(if (on) dev.raven.core.update.UpdateChannel.BETA else dev.raven.core.update.UpdateChannel.STABLE) },
            )
        }
        ToggleRow(stringResource(R.string.playback_settings_auto_check), auto, stringResource(R.string.playback_settings_auto_check_detail), onToggle = updater::setAutoCheck)
        val autoInstall by updater.autoInstall.collectAsState()
        if (auto && updater.channel.collectAsState().value != dev.raven.core.update.UpdateChannel.NONE) {
            ToggleRow(
                stringResource(R.string.playback_settings_auto_install), autoInstall,
                if (updater.canInstallQuietly) stringResource(R.string.playback_settings_auto_install_quiet)
                else stringResource(R.string.playback_settings_auto_install_ask),
                onToggle = updater::setAutoInstall,
            )
        }
    }
}

internal fun LazyListScope.section(title: Int, subtitle: Int? = null) {
    item(key = "section-$title") {
        Column(Modifier.padding(top = 24.dp, bottom = 6.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun CapabilityRow(
    cap: EffectiveCapability,
    reported: String?,
    limits: List<String>,
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    /** What the device check measured for this format (software decoding), in words. */
    measured: String? = null,
    prefix: String = stringResource(R.string.playback_settings_prefix_tv),
    /** Formats Raven's own decoder takes here ([dev.raven.core.playback.DeviceCapabilities.ravenDecodes]): offered as a choice. */
    ravenDecodes: Set<String> = emptySet(),
) {
    ListItem(
        selected = false,
        onClick = {
            // Automatic -> This device -> Raven's decoder (where it takes the format) -> Server converts -> Automatic
            update { s -> dev.raven.core.playback.RavenDecoder.next(s, cap.id, cap.id in ravenDecodes) }
        },
        onLongClick = {
            update { s ->
                s.copy(
                    codecMaxHeight = s.codecMaxHeight - cap.id,
                    codecMaxLevel = s.codecMaxLevel - cap.id,
                    codecMaxRefs = s.codecMaxRefs - cap.id,
                    eightBitOnly = s.eightBitOnly - cap.id,
                    tenBitAllowed = s.tenBitAllowed - cap.id,
                )
            }
        },
        headlineContent = { Text(capabilityLabel(cap.id)) },
        supportingContent = {
            Column {
                Text(prefix + (reported ?: stringResource(R.string.playback_settings_not_supported)), style = MaterialTheme.typography.bodySmall)
                if (limits.isNotEmpty()) Text(limits.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                measured?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
                dev.raven.core.playback.FormatChoices.setByWords(settings, cap.id)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                Text(dev.raven.core.playback.RavenDecoder.label(settings, cap.id).text(), color = MaterialTheme.colorScheme.primary)
                Text(
                    if (cap.allowed) dev.raven.core.playback.Decoders.playsHere(cap.id).text() else dev.raven.core.playback.Decoders.serverConverts(cap.id).text(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cap.allowed) Color.Unspecified else errorText(),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * A sound format in Formats: its choice (Automatic, Raven's decoder, Decoded to PCM, Decoded to
 * PCM by Raven's decoder, Server converts; core `FormatChoices`), what will happen to it here on
 * Normal and with a Sound choice, and who set it.
 */
@Composable
private fun AudioFormatRow(
    id: String,
    capabilities: DeviceCapabilities,
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
) {
    ListItem(
        selected = false,
        onClick = { update { s -> dev.raven.core.playback.FormatChoices.nextAudio(s, id, id in capabilities.ravenDecodes) } },
        headlineContent = { Text(capabilityLabel(id)) },
        supportingContent = {
            Column {
                Text(dev.raven.core.playback.FormatChoices.audioPath(capabilities, settings, id).text(), style = MaterialTheme.typography.bodySmall)
                dev.raven.core.playback.FormatChoices.setByWords(settings, id)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        trailingContent = { Text(dev.raven.core.playback.FormatChoices.audioChoice(settings, id).label.text(), color = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun ChoiceRow(label: String, value: String, subtitle: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier,
        headlineContent = { Text(label) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Text("$value  ›", color = dev.raven.tv.ui.theme.accentText()) },
    )
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, subtitle: String?, modifier: Modifier = Modifier, onToggle: (Boolean) -> Unit) {
    ListItem(
        selected = false,
        onClick = { onToggle(!checked) },
        modifier = modifier,
        headlineContent = { Text(label) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = checked, onCheckedChange = null) },
    )
}

/**
 * What refresh rate does to films, in plain words: why 23.976 fps stutters at 59.94 Hz, what
 * each "Match frame rate" choice does, the near match Raven falls back to, and where else to look.
 */
@Composable
internal fun RefreshRateInfo(onDismiss: () -> Unit) {
    val close = remember { androidx.compose.ui.focus.FocusRequester() }
    dev.raven.tv.ui.lists.TvDialog(onDismiss, width = 760) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.playback_settings_refresh_info), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            dev.raven.tv.ui.theme.Button(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.playback_settings_close)) }
        }
        // Each part takes focus in turn, so ▲▼ read through it (the dialog scrolls to the focused part).
        @Composable fun Part(title: String, body: String) {
            var focused by remember { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .background(if (focused) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent, androidx.tv.material3.MaterialTheme.shapes.small)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Part(
            stringResource(R.string.playback_settings_refresh_stutter_title),
            stringResource(R.string.playback_settings_refresh_stutter_body),
        )
        Part(
            stringResource(R.string.playback_settings_refresh_matching_title),
            stringResource(R.string.playback_settings_refresh_matching_body),
        )
        Part(
            stringResource(R.string.playback_settings_refresh_near_title),
            stringResource(R.string.playback_settings_refresh_near_body),
        )
        Part(
            stringResource(R.string.playback_settings_refresh_choices_title),
            stringResource(R.string.playback_settings_refresh_choices_body),
        )
        Part(
            stringResource(R.string.playback_settings_refresh_one_film_title),
            stringResource(R.string.playback_settings_refresh_one_film_body),
        )
        Part(
            stringResource(R.string.playback_settings_refresh_fire_tv_title),
            stringResource(R.string.playback_settings_refresh_fire_tv_body),
        )
    }
    TakeFocus(close)
}
