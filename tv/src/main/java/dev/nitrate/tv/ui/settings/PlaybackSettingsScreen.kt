package dev.nitrate.tv.ui.settings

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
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
    // The page's first line takes focus, again when the settings arrive with a suggestion at the top
    // (receiver offers come later and never take it).
    val troubled = dev.nitrate.core.playback.PlayTrouble.suggestions(settings, capabilities.nitrateDecodes).isNotEmpty()
    LaunchedEffect(troubled) { runCatching { first.requestFocus() } }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = PagePadding, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (page) {
                        PlaybackPage.MAIN -> "Picture & Sound"
                        PlaybackPage.ADVANCED -> "Picture & Sound: Advanced"
                        PlaybackPage.SUBTITLES -> "Subtitles"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (page == PlaybackPage.MAIN) Text(
                    "${capabilities.model} · display ${capabilities.displayWidth}×${capabilities.displayHeight}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE)
            }
        }
        when (page) {
            PlaybackPage.MAIN -> mainPage(settings, update, onAdvanced, first, offers, receivers, capabilities.hdr, hdmiReport, sendLog, onYourSetup, capabilities.nitrateDecodes)
            PlaybackPage.ADVANCED -> advancedPage(settings, capabilities, update, store, scope, first)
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
) {
    // Your setup first: picture, HDR and sound in plain verdicts, the details behind it.
    if (onYourSetup != null) item {
        ListItem(
            selected = false,
            onClick = onYourSetup,
            headlineContent = { Text("Your setup") },
            supportingContent = { Text("Picture, HDR and audio: what you get, and anything to fix") },
            trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
    }
    // Suggestions first, only when there are some: what real plays showed (PlayTrouble), what other
    // household devices on the same receiver chose and the HDMI report's starting points (ReceiverFixes).
    // Offered, never applied by themselves.
    val suggestions = dev.nitrate.core.playback.PlayTrouble.suggestions(settings, nitrateDecodes)
    val suggesting = offers.isNotEmpty() || suggestions.isNotEmpty()
    if (suggesting) section("Suggestions")
    suggestions.forEachIndexed { i, t ->
        val device = t.tally.label.substringBefore(" · ")
        item {
            val fix = t.fix
            // A picture's way is the same whatever the sound output: no device under it.
            val under = device.takeUnless { t.key.startsWith(dev.nitrate.core.playback.PlayTrouble.PICTURE) }
            val focusFirst = if (i == 0) Modifier.focusRequester(first) else Modifier
            if (fix != null) {
                ChoiceRow("Warning: ${t.headline}", t.fixLabel ?: "Change it", under, focusFirst) {
                    update { dev.nitrate.core.playback.PlayTrouble.dismissed(fix.apply(it), t.key) }
                }
            } else {
                ChoiceRow("Warning: ${t.headline}", "Count again", under, focusFirst) { update { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }
            }
        }
        if (t.fix != null) item {
            ChoiceRow("Keep it as it is", "Not now", null) { update { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }
        }
    }
    offers.forEachIndexed { i, o ->
        item {
            ChoiceRow(o.headline, o.action, null) { update { dev.nitrate.core.playback.ReceiverFixes.take(it, o) } }
        }
    }
    section("Connection")
    item { WiringRow(settings, update) }
    if (settings.wiringNow != null) item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        WiringGuideRow(settings, output?.name)
    }
    item { ScreenSheetRow(hdmiReport, settings, update, sendLog) }
    section("Audio")
    item {
        val mode = settings.soundMode
        ListItem(
            selected = false,
            onClick = { update { it.withSoundMode(SoundMode.entries[(mode.ordinal + 1) % SoundMode.entries.size]) } },
            headlineContent = { Text("Sound") },
            supportingContent = if (mode == SoundMode.NORMAL) null else { { Text("Decoded here · no Atmos") } },
            trailingContent = { Text("${mode.label}  ›", color = dev.nitrate.tv.ui.theme.accentText()) },
            modifier = if (suggestions.isNotEmpty()) Modifier else Modifier.focusRequester(first),
        )
    }
    item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        dev.nitrate.tv.ui.player.SpeakersSettings(settings, output, update)
    }
    // The receiver or soundbar's model, on outputs that can carry surround (HDMI, USB…).
    item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        output?.takeIf { !it.kind.stereoOnly }?.let { ReceiverModelRow(settings, it, update, found = { receivers?.devices().orEmpty() }) }
    }
    if (receivers != null) item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        ReceiverRow(settings, update, receivers, output)
    }
    // What the HDMI device says of itself (name, lip-sync latencies, sound formats), only on boxes that let Nitrate read it.
    item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        val changes by dev.nitrate.android.playback.EdidReader.changes(androidx.compose.ui.platform.LocalContext.current).collectAsState(0)
        val report by androidx.compose.runtime.produceState<dev.nitrate.core.playback.EdidFacts?>(null, output, changes) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.nitrate.android.playback.EdidReader.read() }
        }
        report?.let { r ->
            Column {
                ChoiceRow("HDMI device report", "", r.describe()) {}
                // Where it and this box disagree about what goes untouched.
                (r.disagreements(output) + r.hdrNotes(displayHdr)).forEach { note -> ChoiceRow("Warning: $note", "", null) {} }
            }
        }
    }
    item {
        // Music: songs evened out in loudness, from Jellyfin's own measurement of each.
        val levelling = dev.nitrate.core.music.Levelling.entries
        ChoiceRow("Music loudness", settings.levelling.label, null) {
            update { it.copy(levelling = levelling[(it.levelling.ordinal + 1) % levelling.size]) }
        }
    }
    section("Sync")
    item {
        // Coarse steps here; the player's menu fine-tunes while you listen.
        val steps = listOf(-300, -200, -100, -50, 0, 50, 100, 200, 300)
        ChoiceRow("Audio sync", dev.nitrate.core.playback.AudioSync.label(settings.audioDelayMs), null) {
            update { it.copy(audioDelayMs = steps.firstOrNull { s -> s > it.audioDelayMs } ?: steps.first()) }
        }
    }
    item {
        ToggleRow(
            "Keep audio in sync", settings.autoResync, null,
        ) { v -> update { it.copy(autoResync = v) } }
    }
    item {
        // DTS to a receiver: the whole DTS-HD stream, its DTS core only (keeps time on devices
        // that pass DTS-HD unreliably), or decoded here.
        val all = dev.nitrate.core.playback.DtsOutput.entries
        val o = settings.dtsOutput
        ChoiceRow("DTS", o.label, null) { update { it.withDtsOutput(all[(o.ordinal + 1) % all.size]) } }
    }
    // Audio sync measured by the phone's check, per way the sound goes out; cleared in one go.
    // One line per sound output measured (tunneled playback apart), each cleared on its own.
    settings.measuredSync.entries.sortedBy { it.value.label }.forEach { (device, m) ->
        item {
            val from = if (m.base != 0) "HDMI report · " else "Measured by your phone · "
            val values = listOfNotNull(m.base.takeIf { it != 0 }?.let { "All ${dev.nitrate.core.playback.AvSync.signed(it)}" }, dev.nitrate.core.playback.AvSync.summary(m.sound, m.picture).ifEmpty { null })
            ChoiceRow(from + m.label.ifBlank { device }, "Clear", values.joinToString(" · ")) {
                update { it.copy(measuredSync = it.measuredSync - device) }
            }
        }
    }
    // Other formats chosen to be decoded here because they kept drifting: each can go back to the receiver.
    (settings.decodeHere - "dts").sorted().forEach { codec ->
        item {
            ChoiceRow(
                "${dev.nitrate.core.playback.codecLabel(codec)} decoded here", "Pass through again", null,
            ) { update { it.copy(decodeHere = it.decodeHere - codec) } }
        }
    }
    section("Picture")
    // The TV this device shows on: the wiring guide names its maker, the household summary carries it.
    item {
        val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        TvModelRow(settings, output?.name.orEmpty(), update, found = { receivers?.devices().orEmpty() })
    }
    item {
        val m = settings.frameRateMatch
        ChoiceRow("Match frame rate", m.label, null) {
            val all = dev.nitrate.core.playback.FrameRateMatch.entries
            update { it.copy(frameRateMatch = all[(m.ordinal + 1) % all.size]) }
        }
    }
    if (settings.frameRateMatch == dev.nitrate.core.playback.FrameRateMatch.ALWAYS) item {
        val h = settings.refreshHold
        ChoiceRow("Stay at the film's rate", h.label, null) {
            val all = dev.nitrate.core.playback.RefreshHold.entries
            update { it.copy(refreshHold = all[(h.ordinal + 1) % all.size]) }
        }
    }
    item {
        var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        ListItem(
            selected = false,
            onClick = { open = true },
            headlineContent = { Text("How refresh rate works") },
            trailingContent = { Text("ⓘ", color = dev.nitrate.tv.ui.theme.accentText()) },
        )
        if (open) RefreshRateInfo { open = false }
    }
    item {
        ChoiceRow("Quality at home", formatBitrate(settings.maxBitrate), null) {
            val list = PlaybackSettings.BITRATES
            update { it.copy(maxBitrate = list[(list.indexOf(it.maxBitrate) + 1).mod(list.size)]) }
        }
    }
    item {
        ChoiceRow("Quality away from home", formatBitrate(settings.awayMaxBitrate), "A VPN counts as away") {
            val list = PlaybackSettings.AWAY_BITRATES
            update { it.copy(awayMaxBitrate = list[(list.indexOf(it.awayMaxBitrate) + 1).mod(list.size)]) }
        }
    }
    item {
        ToggleRow("Lower the quality automatically", settings.autoLowerQuality, null) { v ->
            update { it.copy(autoLowerQuality = v) }
        }
    }
    item(key = "advanced") {
        ListItem(
            selected = false,
            onClick = onAdvanced,
            headlineContent = { Text("Advanced") },
            supportingContent = { Text("Tunneling · Dolby Vision 7 · 3D · formats") },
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
) {
    section("Picture")
    item {
        ToggleRow(
            "Tunneled playback", settings.tunneling,
            "From the next play",
            Modifier.focusRequester(first),
        ) { v -> update { it.copy(tunneling = v) } }
    }
    item {
        ToggleRow(
            "Server deinterlaces", settings.deinterlaceOnServer,
            "For TVs that show combing on 1080i",
        ) { v -> update { it.copy(deinterlaceOnServer = v) } }
    }
    item {
        ChoiceRow("Server converts at", settings.convertSize.label, "When it has to re-encode the picture") {
            update { it.copy(convertSize = dev.nitrate.core.playback.ConvertSize.entries[(it.convertSize.ordinal + 1) % dev.nitrate.core.playback.ConvertSize.entries.size]) }
        }
    }
    item {
        val how = CapabilityRules.profile7(capabilities, settings)
        ToggleRow(
            "Dolby Vision profile 7 as 8.1", settings.convertProfile7,
            "Now: ${how.label}",
        ) { v -> update { it.copy(convertProfile7 = v) } }
    }
    item {
        val t = settings.threeD
        ChoiceRow("3D films", t.label, "From the next play") {
            val all = dev.nitrate.core.playback.ThreeDMode.entries
            update { it.copy(threeD = all[(t.ordinal + 1) % all.size]) }
        }
    }
    item {
        ChoiceRow("Maximum resolution", settings.maxResolution.label, null) {
            update { it.copy(maxResolution = MaxResolution.entries[(it.maxResolution.ordinal + 1) % MaxResolution.entries.size]) }
        }
    }
    section("Troubleshooting")
    item { ToggleRow("Allow direct play", settings.allowDirectPlay, null) { v -> update { it.copy(allowDirectPlay = v) } } }
    item { ToggleRow("Allow direct stream", settings.allowDirectStream, null) { v -> update { it.copy(allowDirectStream = v) } } }

        section("Formats: video", "Automatic → This device → Nitrate's decoder → Server converts · hold OK: clear limits")
        items(CapabilityRules.videoCodecs(capabilities, settings), key = { it.id }) { cap ->
            val c = capabilities.video[cap.id]
            val reported = c?.let {
                "${it.maxWidth}×${it.maxHeight}" + (if (it.tenBit) ", 10-bit" else ", 8-bit") + "; decoded by " + dev.nitrate.core.playback.Decoders.describe(it.decoderName) +
                    (if (it.softwareTenBit) "; 10-bit by Nitrate's FFmpeg up to 1080p" else "")
            }
            val limits = listOfNotNull(
                settings.codecMaxHeight[cap.id]?.let { "limited to ${it}p" },
                settings.codecMaxLevel[cap.id]?.let { "up to level ${dev.nitrate.core.playback.CodecLevels.label(cap.id, it)}" },
                settings.codecMaxRefs[cap.id]?.let { "up to $it reference frames" },
                "8-bit only".takeIf { cap.id in settings.eightBitOnly },
                "10-bit allowed (passed the test)".takeIf { cap.id in settings.tenBitAllowed },
                "software decoder: up to 1080p unless set to This device".takeIf { c != null && !c.hardware && settings.overrides[cap.id] != dev.nitrate.core.playback.Override.ALWAYS },
            )
            CapabilityRow(cap, reported, limits, settings, update, measured = dev.nitrate.core.playback.PlaybackTest.measured(settings.deviceCheck, cap.id), nitrateDecodes = capabilities.nitrateDecodes)
        }

        section("HDR formats", "Off: tone-mapped by the server, or here with HDR to SDR")
        items(CapabilityRules.hdrFormats(capabilities, settings), key = { it.id }) { cap ->
            CapabilityRow(cap, if (cap.claimed) "display supports it" else null, emptyList(), settings, update)
        }
        // HDR on this screen without HDR: tone-mapped by the decoder here rather than the server, once proven.
        dev.nitrate.core.playback.ToneMapping.capability(capabilities, settings)?.let { cap ->
            item(key = cap.id) {
                CapabilityRow(
                    cap, dev.nitrate.core.playback.ToneMapping.found(settings.deviceCheck) ?: "not run yet",
                    listOfNotNull(dev.nitrate.core.playback.ToneMapping.leftAsHdr(capabilities, settings)), settings, update, prefix = "Playback test: ",
                )
            }
        }

        section("Formats: audio")
        items(CapabilityRules.audioCodecs(capabilities, settings), key = { it.id }) { cap ->
            val a = capabilities.audio[cap.id]
            val reported = a?.let { dev.nitrate.core.playback.Decoders.decodedBy(capabilities, cap.id)?.let { d -> "decoded by $d" } }
            CapabilityRow(cap, reported, emptyList(), settings, update, nitrateDecodes = capabilities.nitrateDecodes)
        }
        item(key = "passthrough-extras") {
            // What the receiver takes as it is beyond the basic formats (sent automatically when it can).
            val extras = dev.nitrate.core.playback.DeviceCapabilities.PASSTHROUGH_EXTRAS.joinToString("  ·  ") { e ->
                "$e: " + if (e in capabilities.passthroughExtras) "passed through" else "no"
            }
            ListItem(selected = false, onClick = {}, headlineContent = { Text("Lossless and object audio") },
                supportingContent = { Text(extras) })
        }

}

private fun LazyListScope.subtitlesPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    first: FocusRequester,
) {
        item {
            val st = settings.subtitleStyle
            ChoiceRow("Size", "${(st.scale * 100).toInt()}%", null, Modifier.focusRequester(first)) {
                val list = SubtitleStyle.SCALES
                update { it.copy(subtitleStyle = st.copy(scale = list[(list.indexOf(st.scale) + 1).mod(list.size)])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow("Colour", SubtitleStyle.COLORS.firstOrNull { it.first == st.textColor }?.second ?: "Custom", null) {
                val list = SubtitleStyle.COLORS.map { it.first }
                update { it.copy(subtitleStyle = st.copy(textColor = list[(list.indexOf(st.textColor) + 1).mod(list.size)])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow("Background", st.background.label, null) {
                update { it.copy(subtitleStyle = st.copy(background = SubtitleBackground.entries[(st.background.ordinal + 1) % SubtitleBackground.entries.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            ChoiceRow("Edges", st.edge.label, null) {
                update { it.copy(subtitleStyle = st.copy(edge = SubtitleEdge.entries[(st.edge.ordinal + 1) % SubtitleEdge.entries.size])) }
            }
        }
        item {
            val st = settings.subtitleStyle
            val heights = listOf(0.02f, 0.05f, 0.08f, 0.12f, 0.18f)
            ChoiceRow("Height from bottom", "${(st.bottomMargin * 100).toInt()}%", null) {
                update { it.copy(subtitleStyle = st.copy(bottomMargin = heights.firstOrNull { h -> h > st.bottomMargin + 0.001f } ?: heights.first())) }
            }
        }
        item {
            val styled = settings.subtitleStyle.styled
            ChoiceRow("Styled subtitles (ASS/SSA)", styled.label, styled.detail) {
                val all = dev.nitrate.core.playback.StyledSubtitles.entries
                update { it.copy(subtitleStyle = it.subtitleStyle.copy(styled = all[(styled.ordinal + 1) % all.size])) }
            }
        }
        // A kind this TV doesn't draw (the playback test says, and offers it): the server draws it into the picture.
        section("Server burns it in", "For a kind this TV does not draw · the playback test checks each")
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
        scope.label("TV", profile),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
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
                Text("Updates", style = MaterialTheme.typography.headlineMedium)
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
    Column(Modifier.padding(top = 24.dp)) {
        Text("Nitrate Companion on your server", style = MaterialTheme.typography.titleLarge)
        ChoiceRow("Check for updates now", busy ?: "Version ${status.running}", note ?: status.summary) {
            if (busy != null) return@ChoiceRow
            busy = "Checking…"
            scope.launch { note = container.checkCompanionUpdates(); busy = null }
        }
        if (status.restartNeeded) ChoiceRow(
            "Restart the server now",
            if (status.playing > 0) "Something is playing" else "Starts version ${status.waiting}",
            if (status.playing > 0) "It would stop for everyone" else "Back in a minute or two",
        ) { if (status.canRestart) confirming = true else scope.launch { container.refreshCompanionUpdates() } }
    }
    if (confirming) dev.nitrate.tv.ui.lists.TvDialog({ confirming = false }, width = 520) {
        val focus = remember { FocusRequester() }
        Text("Restart the server now?", style = MaterialTheme.typography.headlineSmall)
        Text("Everyone using the server is cut off for a minute or two.")
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.tv.material3.OutlinedButton(onClick = { confirming = false }, modifier = Modifier.focusRequester(focus)) { Text("Not now") }
            androidx.tv.material3.Button(onClick = { confirming = false; scope.launch { note = container.restartForCompanionUpdate() ?: "Restarting the server…" } }) { Text("Restart") }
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
            "Check for updates",
            "Nitrate ${updater.versionName}",
            when (val s = state) {
                dev.nitrate.android.update.UpdateState.Checking -> "Checking…"
                dev.nitrate.android.update.UpdateState.UpToDate -> "Nitrate is up to date"
                is dev.nitrate.android.update.UpdateState.Available -> "${s.release.title} is available"
                is dev.nitrate.android.update.UpdateState.Downloading -> "Downloading ${(s.progress * 100).toInt()}%"
                else -> null
            },
            modifier,
        ) { updater.check() }
        val channel by updater.channel.collectAsState()
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE) {
            ToggleRow(
                "Get beta updates", channel == dev.nitrate.core.update.UpdateChannel.BETA,
                "Fixes to try before everyone gets them" + if (updater.builtFor == dev.nitrate.core.update.UpdateChannel.BETA) ". Off: the next stable release newer than this beta" else "",
                onToggle = { on -> updater.setChannel(if (on) dev.nitrate.core.update.UpdateChannel.BETA else dev.nitrate.core.update.UpdateChannel.STABLE) },
            )
        }
        ToggleRow("Check automatically", auto, "When Nitrate opens", onToggle = updater::setAutoCheck)
        val autoInstall by updater.autoInstall.collectAsState()
        if (auto && updater.channel.collectAsState().value != dev.nitrate.core.update.UpdateChannel.NONE) {
            ToggleRow(
                "Install updates automatically", autoInstall,
                if (updater.canInstallQuietly) "Downloaded quietly, installed when you leave Nitrate and nothing is playing"
                else "This TV asks once: after Nitrate has updated itself one time (Android 12 and later), later updates need no confirmation",
                onToggle = updater::setAutoInstall,
            )
        }
    }
}

private fun LazyListScope.section(title: String, subtitle: String? = null) {
    item(key = "section-$title") {
        Column(Modifier.padding(top = 24.dp, bottom = 6.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
    prefix: String = "TV reports: ",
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
                Text(prefix + (reported ?: "not supported"), style = MaterialTheme.typography.bodySmall)
                if (limits.isNotEmpty()) Text(limits.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                measured?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                Text(dev.nitrate.core.playback.NitrateDecoder.label(settings, cap.id), color = MaterialTheme.colorScheme.primary)
                Text(
                    if (cap.allowed) dev.nitrate.core.playback.Decoders.playsHere(cap.id) else dev.nitrate.core.playback.Decoders.serverConverts(cap.id),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cap.allowed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        },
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
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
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
            Text("How refresh rate works", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            androidx.tv.material3.Button(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text("Close") }
        }
        // Each part takes focus in turn, so ▲▼ read through it (the dialog scrolls to the focused part).
        @Composable fun Part(title: String, body: String) {
            var focused by remember { mutableStateOf(false) }
            Column(
                Modifier.fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .focusable()
                    .background(if (focused) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Part(
            "Why films can stutter",
            "Most films and many shows are made at 23.976 frames a second; TVs usually run at 59.94 or 60 times a second. " +
                "59.94 ÷ 23.976 = 2.5, so frames cannot be shown for equal times: one stays for 3 refreshes, the next for 2 (\"3:2\"). " +
                "Each frame lasts 50 or 33 ms in turn, which shows as a slight shudder on slow camera pans, called judder.",
        )
        Part(
            "What matching does",
            "With Match frame rate on Always, the player switches the TV to a rate the video divides into evenly: 23.976 Hz for a film " +
                "(else 47.952 or 119.88 Hz), 50 Hz for 25 fps, 59.94 Hz for 29.97 fps. Every frame is then shown for the same time and motion is smooth. " +
                "The screen goes black for a second or two while the TV changes mode, with playback held; leaving the player gives the TV its own rate back.",
        )
        Part(
            "When the TV has no exact rate",
            "Some TVs offer 24 Hz but not 23.976 Hz. Nitrate then uses 24 Hz: it is 0.1% fast, so one frame repeats about every 42 seconds, " +
                "far less noticeable than 3:2 judder all the time. A TV already at a near rate is not switched.",
        )
        Part(
            "The three choices",
            "Off: the TV keeps its own rate. Only when seamless: the player asks for a match, but only where the TV can change without a blank screen " +
                "(many TVs cannot, so nothing changes). Always: switches for each video, with the short blank screen.",
        )
        Part(
            "For one film, and checking",
            "More → Settings in the player changes this for what is playing (DEFAULT marks this setting) and says how the current video looks at the TV's rate. " +
                "The player's Info shows the TV's mode and warns about judder.",
        )
        Part(
            "Fire TV and other boxes",
            "Fire TV has its own Match Original Frame Rate switch (Settings → Display & Sounds → Display). If Always does not change anything, turn that on too. " +
                "Some other boxes have a similar \"auto frame rate\" setting.",
        )
    }
    LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
}
