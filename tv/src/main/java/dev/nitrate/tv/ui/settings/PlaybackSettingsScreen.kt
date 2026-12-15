package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import dev.nitrate.core.words.code
import dev.nitrate.core.words.isBlank
import dev.nitrate.core.playback.SubtitleEdge
import dev.nitrate.core.playback.SubtitleBackground
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.capabilityLabel
import dev.nitrate.core.playback.formatBitrate
import dev.nitrate.core.playback.SoundMode
import dev.nitrate.core.playback.soundMode
import dev.nitrate.core.playback.withSoundMode
import androidx.compose.foundation.background

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.CapabilityRules
import dev.nitrate.core.playback.EffectiveCapability
import dev.nitrate.core.playback.MaxResolution
import dev.nitrate.core.playback.Override
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.android.storage.PlaybackSettingsStore
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

private val PagePadding = 58.dp

/** The TV's playback settings pages: Settings → Picture & Sound, its Advanced page, and Subtitles. */
enum class PlaybackPage { MAIN, ADVANCED, SUBTITLES }

@Composable
fun PlaybackSettingsScreen(
    store: PlaybackSettingsStore,
    capabilities: DeviceCapabilities,
    page: PlaybackPage = PlaybackPage.MAIN,
    onAdvanced: () -> Unit = {},
    /** Fixes to offer: other household devices' on the same receiver, the HDMI report's ([dev.nitrate.android.AppContainer.receiverOffers]). */
    receiverOffers: suspend (String) -> List<dev.nitrate.core.playback.ReceiverOffer> = { emptyList() },
    /** The HDMI report, where the box lets apps read it ([dev.nitrate.android.AppPlatform.hdmiReport]). */
    hdmiReport: () -> dev.nitrate.core.playback.EdidFacts? = { null },
    /** Sends a log to the server and answers the file's name (null: not offered). */
    sendLog: (suspend (String) -> String)? = null,
    /** Opens Your setup (null: not offered). */
    onYourSetup: (() -> Unit)? = null,
    /** Receivers on the home network (null: not offered). */
    receivers: dev.nitrate.core.receiver.ReceiverReader? = null,
    /** Works out how the box is wired ([dev.nitrate.android.AppContainer.detectWiring]), as the page opens and the HDMI setup changes. */
    detectWiring: suspend () -> Unit = {},
) {
    val settings by store.settings.collectAsState(PlaybackSettings())
    val soundOutput = dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState().value
    val receiver = soundOutput?.name.orEmpty()
    // The HDMI setup changing (a receiver switching inputs, the TV turning on) asks again.
    val hdmiChanges by dev.nitrate.android.playback.EdidReader.changes(androidx.compose.ui.platform.LocalContext.current).collectAsState(0)
    androidx.compose.runtime.LaunchedEffect(hdmiChanges, page) { if (page == PlaybackPage.MAIN) runCatching { detectWiring() } }
    val offers by androidx.compose.runtime.produceState(emptyList<dev.nitrate.core.playback.ReceiverOffer>(), receiver, hdmiChanges, settings.decodeHere, settings.dtsCoreOnly, settings.measuredSync, settings.speakerLayouts) {
        value = if (page == PlaybackPage.MAIN) receiverOffers(receiver) else emptyList()
    }
    val scope = rememberCoroutineScope()
    val update: ((PlaybackSettings) -> PlaybackSettings) -> Unit = { f -> scope.launch { store.update(f) } }
    val first = remember { FocusRequester() }
    // A film's rate kept for the menus goes as soon as it's no longer wanted.
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(settings.frameRateMatch, settings.refreshHold) {
        if (settings.frameRateMatch != dev.nitrate.core.playback.FrameRateMatch.ALWAYS || settings.refreshHold == dev.nitrate.core.playback.RefreshHold.NEVER) {
            (context as? android.app.Activity ?: (context as? android.content.ContextWrapper)?.baseContext as? android.app.Activity)
                ?.let { dev.nitrate.tv.ui.player.resetRefreshRate(it) }
        }
    }
    // The page's first line takes focus (the main page's: the first suggestion, else Your setup or the
    // connection), again when the settings arrive with a suggestion at the top
    // (receiver offers come later and never take it). The line can still be being placed on the frame
    // of the request, so it's asked again on the next frames until it takes focus.
    val troubled = dev.nitrate.core.playback.PlayTrouble.suggestions(settings, capabilities.nitrateDecodes).isNotEmpty()
    LaunchedEffect(troubled) {
        repeat(30) {
            if (runCatching { first.requestFocus(androidx.compose.ui.focus.FocusDirection.Enter) }.getOrDefault(false)) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    // Formats: every format, or only those changed from Automatic.
    val changedOnly = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = PagePadding, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Keyed, like the main page's lines: the list stays at its top and the focused line keeps
        // focus when suggestions arrive above it.
        item(key = "heading") {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (page) {
                        PlaybackPage.MAIN -> stringResource(R.string.playback_settings_title)
                        PlaybackPage.ADVANCED -> stringResource(R.string.playback_settings_title_advanced)
                        PlaybackPage.SUBTITLES -> stringResource(R.string.playback_settings_title_subtitles)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (page == PlaybackPage.MAIN) Text(
                    stringResource(R.string.playback_settings_device_line, capabilities.model, capabilities.displayWidth, capabilities.displayHeight),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE)
            }
        }
        when (page) {
            PlaybackPage.MAIN -> mainPage(settings, update, onAdvanced, first, offers, receivers, capabilities.hdr, hdmiReport, sendLog, onYourSetup, capabilities.nitrateDecodes, capabilities.audio["ac3"]?.passthrough == true)
            PlaybackPage.ADVANCED -> advancedPage(settings, capabilities, update, store, scope, first, changedOnly)
            PlaybackPage.SUBTITLES -> subtitlesPage(settings, update, first)
        }
    }
}

private fun LazyListScope.mainPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    onAdvanced: () -> Unit,
    first: FocusRequester,
    offers: List<dev.nitrate.core.playback.ReceiverOffer> = emptyList(),
    receivers: dev.nitrate.core.receiver.ReceiverReader? = null,
    displayHdr: Set<String> = emptySet(),
    hdmiReport: () -> dev.nitrate.core.playback.EdidFacts? = { null },
    sendLog: (suspend (String) -> String)? = null,
    onYourSetup: (() -> Unit)? = null,
    nitrateDecodes: Set<String> = emptySet(),
    takesDolby: Boolean = false,
) {
    val suggestions = dev.nitrate.core.playback.PlayTrouble.suggestions(settings, nitrateDecodes)
    val hasSuggestions = suggestions.isNotEmpty()
    // Your setup first: picture, HDR and sound in plain verdicts, the details behind it.
    if (onYourSetup != null) item(key = "your-setup") {
        ListItem(
            selected = false,
            onClick = onYourSetup,
            // The page's first line takes focus when nothing is suggested.
            modifier = if (hasSuggestions) Modifier else Modifier.focusRequester(first),
            headlineContent = { Text(stringResource(R.string.playback_settings_your_setup)) },
            supportingContent = { Text(stringResource(R.string.playback_settings_your_setup_detail)) },
            trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
    }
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
            val under = device.takeUnless { t.key.startsWith(dev.nitrate.core.playback.PlayTrouble.PICTURE) }
            val focusFirst = if (i == 0) Modifier.focusRequester(first) else Modifier
            if (fix != null) {
                ChoiceRow(stringResource(R.string.playback_settings_warning, t.headline.text()), t.fixLabel?.text() ?: stringResource(R.string.playback_settings_change_it), under, focusFirst) {
                    update { dev.nitrate.core.playback.PlayTrouble.dismissed(fix.apply(it), t.key) }
                }
            } else {
                ChoiceRow(stringResource(R.string.playback_settings_warning, t.headline.text()), stringResource(R.string.playback_settings_count_again), under, focusFirst) { update { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }
            }
        }
        if (t.fix != null) item(key = "trouble-keep-${t.key}") {
            ChoiceRow(stringResource(R.string.playback_settings_keep_as_is), stringResource(R.string.playback_settings_not_now), null) { update { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }
        }
    }
    offers.forEachIndexed { i, o ->
        item(key = "offer-$i") {
            ChoiceRow(o.headline.text(), o.action.text(), null) { update { dev.nitrate.core.playback.ReceiverFixes.take(it, o) } }
        }
    }
    section(R.string.playback_settings_connection)
    // Without Your setup, the connection is the first line.
    item(key = "wiring") { WiringRow(settings, update, if (hasSuggestions || onYourSetup != null) Modifier else Modifier.focusRequester(first)) }
    if (settings.wiringNow != null) item(key = "wiring-guide") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        WiringGuideRow(settings, output?.name)
    }
    item(key = "screen-sheet") { ScreenSheetRow(hdmiReport, settings, update, sendLog) }
    section(R.string.playback_settings_audio)
    item(key = "sound") {
        val mode = settings.soundMode
        ListItem(
            selected = false,
            onClick = { update { it.withSoundMode(SoundMode.entries[(mode.ordinal + 1) % SoundMode.entries.size]) } },
            headlineContent = { Text(stringResource(R.string.playback_settings_sound)) },
            supportingContent = if (mode == SoundMode.NORMAL) null else { { Text(stringResource(R.string.playback_settings_sound_decoded)) } },
            trailingContent = { Text("${mode.label.text()}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
    }
    // Processed sound sent as Dolby Digital, where this device passes Dolby Digital to the TV or receiver.
    if (takesDolby) item(key = "processed-as-dolby") {
        ToggleRow(
            stringResource(R.string.playback_settings_processed_as_dolby), settings.processedAsDolby, stringResource(R.string.playback_settings_processed_as_dolby_note),
        ) { v -> update { it.copy(processedAsDolby = v) } }
    }
    item(key = "speakers") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        dev.nitrate.tv.ui.player.SpeakersSettings(settings, output, update)
    }
    // The receiver or soundbar's model, on outputs that can carry surround (HDMI, USB…).
    item(key = "receiver-model") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        output?.takeIf { !it.kind.stereoOnly }?.let { ReceiverModelRow(settings, it, update, found = { receivers?.devices().orEmpty() }) }
    }
    if (receivers != null) item(key = "receiver") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        ReceiverRow(settings, update, receivers, output)
    }
    // What the HDMI device says of itself (name, lip-sync latencies, sound formats), only on boxes that let Nitrate read it.
    item(key = "hdmi-report") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        val changes by dev.nitrate.android.playback.EdidReader.changes(androidx.compose.ui.platform.LocalContext.current).collectAsState(0)
        val report by androidx.compose.runtime.produceState<dev.nitrate.core.playback.EdidFacts?>(null, output, changes) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.nitrate.android.playback.EdidReader.read() }
        }
        report?.let { r ->
            Column {
                ChoiceRow(stringResource(R.string.playback_settings_hdmi_report), "", r.describe().text()) {}
                // Where it and this box disagree about what goes untouched.
                (r.disagreements(output) + r.hdrNotes(displayHdr)).forEach { note -> ChoiceRow(stringResource(R.string.playback_settings_warning, note.text()), "", null) {} }
            }
        }
    }
    item(key = "music-loudness") {
        // Music: songs evened out in loudness, from Jellyfin's own measurement of each.
        val levelling = dev.nitrate.core.music.Levelling.entries
        ChoiceRow(stringResource(R.string.playback_settings_music_loudness), settings.levelling.label.text(), null) {
            update { it.copy(levelling = levelling[(it.levelling.ordinal + 1) % levelling.size]) }
        }
    }
    section(R.string.playback_settings_sync)
    item(key = "audio-sync") {
        // Coarse steps here; the player's menu fine-tunes while you listen.
        val steps = listOf(-300, -200, -100, -50, 0, 50, 100, 200, 300)
        ChoiceRow(stringResource(R.string.playback_settings_audio_sync), dev.nitrate.core.playback.AudioSync.label(settings.audioDelayMs).text(), null) {
            update { it.copy(audioDelayMs = steps.firstOrNull { s -> s > it.audioDelayMs } ?: steps.first()) }
        }
    }
    item(key = "keep-in-sync") {
        ToggleRow(
            stringResource(R.string.playback_settings_keep_in_sync), settings.autoResync, null,
        ) { v -> update { it.copy(autoResync = v) } }
    }
    item(key = "dts-output") {
        // DTS to a receiver: the whole DTS-HD stream, its DTS core only (keeps time on devices
        // that pass DTS-HD unreliably), or decoded here.
        val all = dev.nitrate.core.playback.DtsOutput.entries
        val o = settings.dtsOutput
        ChoiceRow(stringResource(R.string.playback_settings_dts), o.label.text(), null) { update { it.withDtsOutput(all[(o.ordinal + 1) % all.size]) } }
    }
    // Audio sync measured by the phone's check, per way the sound goes out; cleared in one go.
    // One line per sound output measured (tunneled playback apart), each cleared on its own.
    settings.measuredSync.entries.sortedBy { it.value.label.code() }.forEach { (device, m) ->
        item(key = "measured-sync-$device") {
            val from = if (m.base != 0) R.string.playback_settings_sync_from_hdmi else R.string.playback_settings_sync_from_phone
            val values = listOfNotNull(m.base.takeIf { it != 0 }?.let { stringResource(R.string.playback_settings_sync_all, dev.nitrate.core.playback.AvSync.signed(it)) }, dev.nitrate.core.playback.AvSync.summary(m.sound, m.picture)?.text())
            ChoiceRow(stringResource(from, if (m.label.isBlank) device else m.label.text()), stringResource(R.string.playback_settings_clear), values.joinToString(" · ")) {
                update { it.copy(measuredSync = it.measuredSync - device) }
            }
        }
    }
    section(R.string.playback_settings_picture)
    // The TV this device shows on: the wiring guide names its maker, the household summary carries it.
    item(key = "tv-model") {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        TvModelRow(settings, output?.name.orEmpty(), update, found = { receivers?.devices().orEmpty() })
    }
    item(key = "frame-rate") {
        val m = settings.frameRateMatch
        ChoiceRow(stringResource(R.string.playback_settings_match_frame_rate), m.label.text(), null) {
            val all = dev.nitrate.core.playback.FrameRateMatch.entries
            update { it.copy(frameRateMatch = all[(m.ordinal + 1) % all.size]) }
        }
    }
    if (settings.frameRateMatch == dev.nitrate.core.playback.FrameRateMatch.ALWAYS) item(key = "refresh-hold") {
        val h = settings.refreshHold
        ChoiceRow(stringResource(R.string.playback_settings_stay_film_rate), h.label.text(), null) {
            val all = dev.nitrate.core.playback.RefreshHold.entries
            update { it.copy(refreshHold = all[(h.ordinal + 1) % all.size]) }
        }
    }
    item(key = "refresh-rate-info") {
        var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        ListItem(
            selected = false,
            onClick = { open = true },
            headlineContent = { Text(stringResource(R.string.playback_settings_refresh_info)) },
            trailingContent = { Text("ⓘ", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
        if (open) RefreshRateInfo { open = false }
    }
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
    item(key = "advanced") {
        ListItem(
            selected = false,
            onClick = onAdvanced,
            headlineContent = { Text(stringResource(R.string.playback_settings_advanced)) },
            supportingContent = { Text(stringResource(R.string.playback_settings_advanced_detail)) },
            trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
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
            update { it.copy(convertSize = dev.nitrate.core.playback.ConvertSize.entries[(it.convertSize.ordinal + 1) % dev.nitrate.core.playback.ConvertSize.entries.size]) }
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
            val all = dev.nitrate.core.playback.ThreeDMode.entries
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
        fun shown(id: String) = !changedOnly.value || !dev.nitrate.core.playback.FormatChoices.isAutomatic(settings, id)
        section(R.string.playback_settings_formats_summary)
        item(key = "formats-summary") {
            ListItem(
                selected = false, onClick = {},
                headlineContent = { Text(dev.nitrate.core.playback.FormatChoices.summaryWords(dev.nitrate.core.playback.FormatChoices.summary(capabilities, settings, audioCaps.map { it.id }, allIds)).text(), style = MaterialTheme.typography.bodyMedium) },
            )
        }
        item(key = "formats-changed-only") {
            ToggleRow(stringResource(R.string.playback_settings_formats_changed_only), changedOnly.value, null) { v -> changedOnly.value = v }
        }
        val changedIds = allIds.filter { !dev.nitrate.core.playback.FormatChoices.isAutomatic(settings, it) }
        if (changedIds.isNotEmpty()) item(key = "formats-all-automatic") {
            // Two presses: the first says what the second will do.
            var armed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            ChoiceRow(
                stringResource(R.string.playback_settings_formats_all_automatic),
                stringResource(if (armed) R.string.playback_settings_formats_all_automatic_confirm else R.string.playback_settings_formats_all_automatic_go),
                pluralStringResource(R.plurals.playback_settings_formats_all_automatic_detail, changedIds.size, changedIds.size),
            ) {
                if (armed) { update { dev.nitrate.core.playback.FormatChoices.allAutomatic(it, changedIds) }; armed = false } else armed = true
            }
        }

        section(R.string.playback_settings_formats_video, R.string.playback_settings_formats_video_detail)
        items(videoCaps.filter { shown(it.id) }, key = { it.id }) { cap ->
            val c = capabilities.video[cap.id]
            val reported = c?.let {
                stringResource(
                    if (it.tenBit) (if (it.softwareTenBit) R.string.playback_settings_video_10bit_ffmpeg else R.string.playback_settings_video_10bit)
                    else (if (it.softwareTenBit) R.string.playback_settings_video_8bit_ffmpeg else R.string.playback_settings_video_8bit),
                    it.maxWidth, it.maxHeight, dev.nitrate.core.playback.Decoders.describe(it.decoderName),
                )
            }
            val limits = listOfNotNull(
                settings.codecMaxHeight[cap.id]?.let { stringResource(R.string.playback_settings_limit_height, it) },
                settings.codecMaxLevel[cap.id]?.let { stringResource(R.string.playback_settings_limit_level, dev.nitrate.core.playback.CodecLevels.label(cap.id, it)) },
                settings.codecMaxRefs[cap.id]?.let { stringResource(R.string.playback_settings_limit_refs, it) },
                stringResource(R.string.playback_settings_limit_8bit).takeIf { cap.id in settings.eightBitOnly },
                stringResource(R.string.playback_settings_limit_10bit).takeIf { cap.id in settings.tenBitAllowed },
                stringResource(R.string.playback_settings_limit_software).takeIf { c != null && !c.hardware && settings.overrides[cap.id] != dev.nitrate.core.playback.Override.ALWAYS },
            )
            CapabilityRow(cap, reported, limits, settings, update, measured = dev.nitrate.core.playback.PlaybackTest.measured(settings.deviceCheck, cap.id)?.text(), nitrateDecodes = capabilities.nitrateDecodes)
        }
        // H.264 4:2:2 and 4:4:4 that the device's decoders lack: Nitrate's software decoder (Automatic) or the server.
        CapabilityRules.h264Profiles(capabilities, settings)?.takeIf { shown(it.id) }?.let { cap ->
            item(key = cap.id) {
                CapabilityRow(
                    cap, stringResource(R.string.playback_settings_h264_profiles), emptyList(), settings, update, prefix = "",
                    measured = dev.nitrate.core.playback.DecodeGroups.libraryNote(settings, dev.nitrate.core.playback.DecodeGroups.H264_422)?.text(),
                )
            }
        }

        section(R.string.playback_settings_hdr_formats, R.string.playback_settings_hdr_formats_detail)
        items(hdrCaps.filter { shown(it.id) }, key = { it.id }) { cap ->
            CapabilityRow(cap, if (cap.claimed) stringResource(R.string.playback_settings_display_supports) else null, emptyList(), settings, update)
        }
        // HDR on this screen without HDR: tone-mapped by the decoder here rather than the server, once proven.
        dev.nitrate.core.playback.ToneMapping.capability(capabilities, settings)?.takeIf { shown(it.id) }?.let { cap ->
            item(key = cap.id) {
                CapabilityRow(
                    cap, dev.nitrate.core.playback.ToneMapping.found(settings.deviceCheck)?.text() ?: stringResource(R.string.playback_settings_not_run_yet),
                    listOfNotNull(dev.nitrate.core.playback.ToneMapping.leftAsHdr(capabilities, settings)?.text()), settings, update, prefix = stringResource(R.string.playback_settings_prefix_test),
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
            val extras = dev.nitrate.core.playback.DeviceCapabilities.PASSTHROUGH_EXTRAS.joinToString("  ·  ") { e ->
                if (e in capabilities.passthroughExtras) context.getString(R.string.playback_settings_extra_passed, e) else context.getString(R.string.playback_settings_extra_no, e)
            }
            ListItem(selected = false, onClick = {}, headlineContent = { Text(stringResource(R.string.playback_settings_lossless)) },
                supportingContent = { Text(extras) })
        }

}

/** A subtitle typeface's name on screen. */
private fun fontName(font: dev.nitrate.core.playback.SubtitleFont): Int = when (font) {
    dev.nitrate.core.playback.SubtitleFont.AUTO -> R.string.subtitle_font_auto
    dev.nitrate.core.playback.SubtitleFont.SANS -> R.string.subtitle_font_sans
    dev.nitrate.core.playback.SubtitleFont.SERIF -> R.string.subtitle_font_serif
    dev.nitrate.core.playback.SubtitleFont.PERIOD -> R.string.subtitle_font_period
    dev.nitrate.core.playback.SubtitleFont.TECHNICAL -> R.string.subtitle_font_technical
    dev.nitrate.core.playback.SubtitleFont.ROUNDED -> R.string.subtitle_font_rounded
    dev.nitrate.core.playback.SubtitleFont.CONDENSED -> R.string.subtitle_font_condensed
    dev.nitrate.core.playback.SubtitleFont.TYPEWRITER -> R.string.subtitle_font_typewriter
}

private fun LazyListScope.subtitlesPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    first: FocusRequester,
) {
        item {
            val st = settings.subtitleStyle
            ChoiceRow(stringResource(R.string.playback_settings_sub_size), "${(st.scale * 100).toInt()}%", null, Modifier.focusRequester(first)) {
                val list = SubtitleStyle.SCALES
                update { it.copy(subtitleStyle = st.copy(scale = list[(list.indexOf(st.scale) + 1).mod(list.size)])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow(stringResource(R.string.playback_settings_sub_colour), SubtitleStyle.COLORS.firstOrNull { it.first == st.textColor }?.second?.text() ?: stringResource(R.string.playback_settings_sub_custom), null) {
                val list = SubtitleStyle.COLORS.map { it.first }
                update { it.copy(subtitleStyle = st.copy(textColor = list[(list.indexOf(st.textColor) + 1).mod(list.size)])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow(stringResource(R.string.playback_settings_sub_background), st.background.label.text(), null) {
                update { it.copy(subtitleStyle = st.copy(background = SubtitleBackground.entries[(st.background.ordinal + 1) % SubtitleBackground.entries.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow(stringResource(R.string.playback_settings_sub_edges), st.edge.label.text(), null) {
                update { it.copy(subtitleStyle = st.copy(edge = SubtitleEdge.entries[(st.edge.ordinal + 1) % SubtitleEdge.entries.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            val heights = listOf(0.02f, 0.05f, 0.08f, 0.12f, 0.18f)
            ChoiceRow(stringResource(R.string.playback_settings_sub_height), "${(st.bottomMargin * 100).toInt()}%", null) {
                update { it.copy(subtitleStyle = st.copy(bottomMargin = heights.firstOrNull { h -> h > st.bottomMargin + 0.001f } ?: heights.first())) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ToggleRow(stringResource(R.string.playback_settings_sub_in_bars), st.inBars, stringResource(R.string.playback_settings_sub_in_bars_note)) { v ->
                update { it.copy(subtitleStyle = st.copy(inBars = v)) }
            }
        }
        // Smart styling: the device's default look, then what the smart looks do.
        item {
            val st = settings.subtitleStyle
            val looks = dev.nitrate.core.playback.SubtitleLook.entries
            val names = mapOf(
                dev.nitrate.core.playback.SubtitleLook.SMART to R.string.subtitle_look_smart,
                dev.nitrate.core.playback.SubtitleLook.FILE to R.string.subtitle_look_file,
                dev.nitrate.core.playback.SubtitleLook.MINE to R.string.subtitle_look_mine,
                dev.nitrate.core.playback.SubtitleLook.SMART_MINE to R.string.subtitle_look_smart_mine,
            )
            ChoiceRow(stringResource(R.string.subtitle_settings_look), stringResource(names.getValue(st.look)), stringResource(R.string.subtitle_settings_look_note)) {
                update { it.copy(subtitleStyle = st.copy(look = looks[(st.look.ordinal + 1) % looks.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            val all = dev.nitrate.core.playback.SubtitleFont.entries
            ChoiceRow(stringResource(R.string.subtitle_settings_font), stringResource(fontName(st.font)), null) {
                update { it.copy(subtitleStyle = st.copy(font = all[(st.font.ordinal + 1) % all.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            val all = dev.nitrate.core.playback.SoundDescriptions.entries
            val name = when (st.sounds) {
                dev.nitrate.core.playback.SoundDescriptions.AUTO -> R.string.subtitle_sounds_auto
                dev.nitrate.core.playback.SoundDescriptions.SHOW -> R.string.subtitle_sounds_show
                dev.nitrate.core.playback.SoundDescriptions.DIM -> R.string.subtitle_sounds_dim
                dev.nitrate.core.playback.SoundDescriptions.HIDE -> R.string.subtitle_sounds_hide
            }
            ChoiceRow(stringResource(R.string.subtitle_settings_sounds), stringResource(name), null) {
                update { it.copy(subtitleStyle = st.copy(sounds = all[(st.sounds.ordinal + 1) % all.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            val hidden = st.speakers == dev.nitrate.core.playback.SpeakerNames.HIDE
            ChoiceRow(stringResource(R.string.subtitle_settings_speakers), stringResource(if (hidden) R.string.subtitle_speakers_hide else R.string.subtitle_speakers_show), stringResource(R.string.subtitle_settings_smart_note)) {
                update { it.copy(subtitleStyle = st.copy(speakers = if (hidden) dev.nitrate.core.playback.SpeakerNames.SHOW else dev.nitrate.core.playback.SpeakerNames.HIDE)) }
            }
        }
        item {
            val styled = settings.subtitleStyle.styled
            ChoiceRow(stringResource(R.string.playback_settings_sub_styled), styled.label.text(), styled.detail.text()) {
                val all = dev.nitrate.core.playback.StyledSubtitles.entries
                update { it.copy(subtitleStyle = it.subtitleStyle.copy(styled = all[(styled.ordinal + 1) % all.size])) }
            }
        }
        // A kind this TV doesn't draw (the playback test says, and offers it): the server draws it into the picture.
        section(R.string.playback_settings_burn_in, R.string.playback_settings_burn_in_detail)
        items(dev.nitrate.core.playback.SubtitleKind.entries, key = { "burn-${it.id}" }) { kind ->
            ToggleRow(kind.label, kind.id in settings.burnInSubtitles, null) { on ->
                update { it.copy(burnInSubtitles = if (on) it.burnInSubtitles + kind.id else it.burnInSubtitles - kind.id) }
            }
        }
}

/** Where the settings on a page apply: this TV only, its display profile, or every device. */
@Composable
fun ScopeTag(scope: dev.nitrate.core.settings.SettingScope, profile: String? = null) {
    Text(
        scope.label(tv = true, profile).text(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), androidx.tv.material3.MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** Settings → Updates: check now, and whether to check when Nitrate opens. */
@Composable
fun UpdatesScreen(updater: dev.nitrate.android.update.AppUpdater, container: dev.nitrate.android.AppContainer? = null) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    LazyColumn(contentPadding = PaddingValues(horizontal = PagePadding, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.playback_settings_updates), style = MaterialTheme.typography.headlineMedium)
            }
        }
        item { UpdateRows(updater, Modifier.focusRequester(first)) }
        // Admins: the server's Nitrate Companion plugin, checked now and finished with a restart.
        if (container != null) item { CompanionUpdateRows(container) }
    }
}

@Composable
private fun CompanionUpdateRows(container: dev.nitrate.android.AppContainer) {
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
    if (confirming) dev.nitrate.tv.ui.lists.TvDialog({ confirming = false }, width = 520) {
        val focus = remember { FocusRequester() }
        Text(stringResource(R.string.playback_settings_restart_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.playback_settings_restart_note))
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            dev.nitrate.tv.ui.theme.OutlinedButton(onClick = { confirming = false }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.playback_settings_not_now)) }
            dev.nitrate.tv.ui.theme.Button(onClick = { confirming = false; scope.launch { note = container.restartForCompanionUpdate() ?: restartingNote } }) { Text(stringResource(R.string.playback_settings_restart)) }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
private fun UpdateRows(updater: dev.nitrate.android.update.AppUpdater, modifier: Modifier = Modifier) {
    val state by updater.state.collectAsState()
    val auto by updater.autoCheck.collectAsState()
    Column {
        ChoiceRow(
            stringResource(R.string.playback_settings_check_updates),
            stringResource(R.string.playback_settings_app_version, updater.versionName),
            when (val s = state) {
                dev.nitrate.android.update.UpdateState.Checking -> stringResource(R.string.playback_settings_checking)
                dev.nitrate.android.update.UpdateState.UpToDate -> stringResource(R.string.playback_settings_up_to_date)
                is dev.nitrate.android.update.UpdateState.Available -> stringResource(R.string.playback_settings_available, s.release.title)
                is dev.nitrate.android.update.UpdateState.Downloading -> stringResource(R.string.playback_settings_downloading, (s.progress * 100).toInt())
                else -> null
            },
            modifier,
        ) { updater.check() }
        val channel by updater.channel.collectAsState()
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE) {
            ToggleRow(
                stringResource(R.string.playback_settings_beta), channel == dev.nitrate.core.update.UpdateChannel.BETA,
                if (updater.builtFor == dev.nitrate.core.update.UpdateChannel.BETA) stringResource(R.string.playback_settings_beta_detail_on_beta) else stringResource(R.string.playback_settings_beta_detail),
                onToggle = { on -> updater.setChannel(if (on) dev.nitrate.core.update.UpdateChannel.BETA else dev.nitrate.core.update.UpdateChannel.STABLE) },
            )
        }
        ToggleRow(stringResource(R.string.playback_settings_auto_check), auto, stringResource(R.string.playback_settings_auto_check_detail), onToggle = updater::setAutoCheck)
        val autoInstall by updater.autoInstall.collectAsState()
        if (auto && updater.channel.collectAsState().value != dev.nitrate.core.update.UpdateChannel.NONE) {
            ToggleRow(
                stringResource(R.string.playback_settings_auto_install), autoInstall,
                if (updater.canInstallQuietly) stringResource(R.string.playback_settings_auto_install_quiet)
                else stringResource(R.string.playback_settings_auto_install_ask),
                onToggle = updater::setAutoInstall,
            )
        }
    }
}

private fun LazyListScope.section(title: Int, subtitle: Int? = null) {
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
    /** Formats Nitrate's own decoder takes here ([dev.nitrate.core.playback.DeviceCapabilities.nitrateDecodes]): offered as a choice. */
    nitrateDecodes: Set<String> = emptySet(),
) {
    ListItem(
        selected = false,
        onClick = {
            // Automatic -> This device -> Nitrate's decoder (where it takes the format) -> Server converts -> Automatic
            update { s -> dev.nitrate.core.playback.NitrateDecoder.next(s, cap.id, cap.id in nitrateDecodes) }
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
                dev.nitrate.core.playback.FormatChoices.setByWords(settings, cap.id)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                Text(dev.nitrate.core.playback.NitrateDecoder.label(settings, cap.id).text(), color = MaterialTheme.colorScheme.primary)
                Text(
                    if (cap.allowed) dev.nitrate.core.playback.Decoders.playsHere(cap.id).text() else dev.nitrate.core.playback.Decoders.serverConverts(cap.id).text(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cap.allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * A sound format in Formats: its choice (Automatic, Nitrate's decoder, Decoded to PCM, Decoded to
 * PCM by Nitrate's decoder, Server converts; core `FormatChoices`), what will happen to it here on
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
        onClick = { update { s -> dev.nitrate.core.playback.FormatChoices.nextAudio(s, id, id in capabilities.nitrateDecodes) } },
        headlineContent = { Text(capabilityLabel(id)) },
        supportingContent = {
            Column {
                Text(dev.nitrate.core.playback.FormatChoices.audioPath(capabilities, settings, id).text(), style = MaterialTheme.typography.bodySmall)
                dev.nitrate.core.playback.FormatChoices.setByWords(settings, id)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        trailingContent = { Text(dev.nitrate.core.playback.FormatChoices.audioChoice(settings, id).label.text(), color = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChoiceRow(label: String, value: String, subtitle: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier,
        headlineContent = { Text(label) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { Text("$value  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, subtitle: String?, modifier: Modifier = Modifier, onToggle: (Boolean) -> Unit) {
    ListItem(
        selected = false,
        onClick = { onToggle(!checked) },
        modifier = modifier,
        headlineContent = { Text(label) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = checked, onCheckedChange = null) },
    )
}

/**
 * What refresh rate does to films, in plain words: why 23.976 fps stutters at 59.94 Hz, what
 * each "Match frame rate" choice does, the near match Nitrate falls back to, and where else to look.
 */
@Composable
internal fun RefreshRateInfo(onDismiss: () -> Unit) {
    val close = remember { androidx.compose.ui.focus.FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 760) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.playback_settings_refresh_info), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            dev.nitrate.tv.ui.theme.Button(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.playback_settings_close)) }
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
    LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
}
