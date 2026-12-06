package dev.nitrate.mobile.ui

import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.CardTitles
import dev.nitrate.core.pages.AccentMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.core.episodes.EpisodeOrder.Scope
import dev.nitrate.core.episodes.PreviousEpisodePlugin
import dev.nitrate.core.episodes.PreviousEpisodeSettings
import dev.nitrate.core.playback.CapabilityRules
import dev.nitrate.core.playback.EffectiveCapability
import dev.nitrate.core.playback.MaxResolution
import dev.nitrate.core.playback.Override
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.capabilityLabel
import dev.nitrate.core.playback.formatBitrate
import dev.nitrate.core.playback.SoundMode
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import dev.nitrate.core.playback.soundMode
import dev.nitrate.core.playback.withSoundMode
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import dev.nitrate.core.plugins.settings
import dev.nitrate.core.plugins.update
import dev.nitrate.core.writing.WritingPlugin
import dev.nitrate.core.writing.WritingSettings
import kotlinx.coroutines.launch

/** One settings page, with a back arrow. */
@Composable
fun SettingsPageScreen(actions: AppActions, page: SettingsPage) {
    val c = actions.container
    val scope = rememberCoroutineScope()
    val playback by c.playbackSettings.settings.collectAsState(PlaybackSettings())
    val updatePlayback: ((PlaybackSettings) -> PlaybackSettings) -> Unit = { f -> scope.launch { c.playbackSettings.update(f) } }
    val prefs = LocalDisplayPrefs.current
    val updatePrefs: ((DisplayPrefs) -> DisplayPrefs) -> Unit = { change -> actions.server.userId?.let { u -> scope.launch { c.displaySettings.savePrefs(u, change(prefs)) } } }
    val user = actions.server.userId
    val profile by remember(user) { user?.let { c.displaySettings.activeProfileName(it) } ?: kotlinx.coroutines.flow.flowOf(null) }.collectAsState(null)
    val caps = c.capabilities
    val pane = LocalSettingsPane.current

    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                // Beside the list (two-pane Settings) there's nothing to go back to.
                if (!LocalInSettingsPane.current) androidx.compose.material3.IconButton(onClick = { actions.nav.popBackStack() }) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Back")
                } else androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp))
                Text(page.title, style = MaterialTheme.typography.headlineSmall)
            }
        }
        when (page) {
            SettingsPage.SOUND -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                // On a computer that reads the display's HDMI report: Your setup's verdicts first.
                item { YourSetupSection(c, playback, updatePlayback) }
                // Suggestions first, only when there are some: what real plays showed (PlayTrouble), a fix
                // offered, never applied by itself.
                val troubles = dev.nitrate.core.playback.PlayTrouble.suggestions(playback, caps.nitrateDecodes)
                if (troubles.isNotEmpty()) heading("Suggestions")
                troubles.forEach { t ->
                    item {
                        ListItem(
                            headlineContent = { Text("Warning: ${t.headline}") },
                            supportingContent = if (t.key.startsWith(dev.nitrate.core.playback.PlayTrouble.PICTURE)) null else { { Text(t.tally.label.substringBefore(" · ")) } },
                            trailingContent = {
                                androidx.compose.foundation.layout.Row {
                                    androidx.compose.material3.TextButton(onClick = { updatePlayback { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }) { Text(if (t.fix != null) "Not now" else "Count again") }
                                    t.fix?.let { fix ->
                                        androidx.compose.material3.TextButton(onClick = {
                                            updatePlayback { dev.nitrate.core.playback.PlayTrouble.dismissed(fix.apply(it), t.key) }
                                        }) { Text(t.fixLabel ?: "Change it") }
                                    }
                                }
                            },
                        )
                    }
                }
                // Then what other household devices on the same receiver chose, and the HDMI report's
                // starting points (ReceiverFixes), under the same heading.
                item {
                    val output = rememberOutputOrHdmi(c)
                    val receiver = output?.name.orEmpty()
                    val offers by androidx.compose.runtime.produceState(emptyList<dev.nitrate.core.playback.ReceiverOffer>(), receiver, playback.decodeHere, playback.dtsCoreOnly, playback.measuredSync, playback.speakerLayouts) {
                        value = c.receiverOffers(receiver)
                    }
                    Column {
                        if (offers.isNotEmpty() && dev.nitrate.core.playback.PlayTrouble.suggestions(playback, caps.nitrateDecodes).isEmpty()) {
                            Text("Suggestions", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
                        }
                        offers.forEach { o ->
                            ListItem(
                                headlineContent = { Text(o.headline) },
                                trailingContent = { androidx.compose.material3.TextButton(onClick = { updatePlayback { dev.nitrate.core.playback.ReceiverFixes.take(it, o) } }) { Text(o.action) } },
                            )
                        }
                    }
                }
                heading("Audio")
                item {
                    ListItem(
                        headlineContent = { Text("Sound") },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SoundMode.entries.forEach { m -> FilterChip(selected = playback.soundMode == m, onClick = { updatePlayback { it.withSoundMode(m) } }, label = { Text(m.label) }) }
                                }
                                if (playback.soundMode != SoundMode.NORMAL) Text("No Atmos while on")
                            }
                        },
                    )
                }
                item {
                    // A computer knows its output only through the HDMI report (its receiver or TV).
                    SpeakersSettings(playback, rememberOutputOrHdmi(c), updatePlayback)
                }
                // The receiver or soundbar's model, on outputs that can carry surround (HDMI, USB…).
                item {
                    val output = rememberOutputOrHdmi(c)
                    output?.takeIf { !it.kind.stereoOnly }?.let { ReceiverModelLine(playback, it, updatePlayback, found = { c.receivers.devices() }) }
                }
                item {
                    // Music: songs evened out in loudness, from Jellyfin's own measurement of each.
                    ListItem(
                        headlineContent = { Text("Music loudness") },
                        supportingContent = {
                            Column {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    dev.nitrate.core.music.Levelling.entries.forEach { l ->
                                        FilterChip(playback.levelling == l, { updatePlayback { it.copy(levelling = l) } }, label = { Text(l.label) })
                                    }
                                }
                            }
                        },
                    )
                }
                heading("Sync")
                item {
                    ListItem(
                        headlineContent = { Text("Audio sync") },
                        supportingContent = {
                            Column {
                                Text(dev.nitrate.core.playback.AudioSync.label(playback.audioDelayMs))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    dev.nitrate.core.playback.AudioSync.STEPS.forEach { d ->
                                        OutlinedButton(onClick = { updatePlayback { it.copy(audioDelayMs = dev.nitrate.core.playback.AudioSync.clamp(it.audioDelayMs + d)) } }) {
                                            Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms")
                                        }
                                    }
                                    if (playback.audioDelayMs != 0) androidx.compose.material3.TextButton(onClick = { updatePlayback { it.copy(audioDelayMs = 0) } }) { Text("Reset") }
                                }
                            }
                        },
                    )
                }
                item { Toggle("Keep sound in sync", null, playback.autoResync) { v -> updatePlayback { it.copy(autoResync = v) } } }
                // What the HDMI device or display says of itself, where this device can read its EDID (computers; some boxes).
                item {
                    val platform = c.platform
                    val report by androidx.compose.runtime.produceState<Pair<dev.nitrate.core.playback.EdidFacts, List<String>>?>(null) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            runCatching { platform.hdmiReport()?.let { it to it.disagreements(platform.soundOutput()) + it.hdrNotes(c.capabilities.hdr) } }.getOrNull()
                        }
                    }
                    report?.let { (r, notes) ->
                        ListItem(
                            headlineContent = { Text("HDMI device report") },
                            supportingContent = { Column { Text(r.describe()); notes.forEach { Text("Warning: $it", color = accentColor()) } } },
                        )
                    }
                }
                // DTS to a receiver (only where this device passes DTS through): the whole DTS-HD
                // stream, its DTS core only, or decoded here.
                if (caps.audio["dts"]?.passthrough == true || playback.dtsOutput != dev.nitrate.core.playback.DtsOutput.PASS_THROUGH) item {
                    val all = dev.nitrate.core.playback.DtsOutput.entries
                    val o = playback.dtsOutput
                    Choice("DTS", o.label) { updatePlayback { it.withDtsOutput(all[(o.ordinal + 1) % all.size]) } }
                }
                (playback.decodeHere - "dts").sorted().forEach { codec ->
                    item {
                        ListItem(
                            headlineContent = { Text("${dev.nitrate.core.playback.codecLabel(codec)} decoded here") },
                            supportingContent = { Text("Drifted when passed through") },
                            trailingContent = { androidx.compose.material3.TextButton(onClick = { updatePlayback { it.copy(decodeHere = it.decodeHere - codec) } }) { Text("Pass through again") } },
                        )
                    }
                }
                heading("Player")
                item { Toggle("Keep playing in the background", null, playback.backgroundAudio) { v -> updatePlayback { it.copy(backgroundAudio = v) } } }
                item { Toggle("Picture-in-picture", null, playback.pictureInPicture) { v -> updatePlayback { it.copy(pictureInPicture = v) } } }
                item { Toggle("Swipe for brightness and volume", "Left: brightness · Right: volume", playback.swipeControls) { v -> updatePlayback { it.copy(swipeControls = v) } } }
                heading("Streaming")
                item {
                    Choice("Quality at home", formatBitrate(playback.maxBitrate)) {
                        val list = PlaybackSettings.BITRATES
                        updatePlayback { it.copy(maxBitrate = list[(list.indexOf(it.maxBitrate) + 1).mod(list.size)]) }
                    }
                }
                item {
                    Choice("Quality away from home", formatBitrate(playback.awayMaxBitrate), "A VPN counts as away") {
                        val list = PlaybackSettings.AWAY_BITRATES
                        updatePlayback { it.copy(awayMaxBitrate = list[(list.indexOf(it.awayMaxBitrate) + 1).mod(list.size)]) }
                    }
                }
                if (dev.nitrate.mobile.platform.hasMobileData) item {
                    Choice("Quality on mobile data", formatBitrate(playback.mobileMaxBitrate)) {
                        val list = PlaybackSettings.MOBILE_BITRATES
                        updatePlayback { it.copy(mobileMaxBitrate = list[(list.indexOf(it.mobileMaxBitrate) + 1).mod(list.size)]) }
                    }
                }
                item { Toggle("Lower the quality automatically", null, playback.autoLowerQuality) { v -> updatePlayback { it.copy(autoLowerQuality = v) } } }
                item { Link("Advanced", "Dolby Vision 7, 3D, formats") { pane?.invoke(SettingsPage.ADVANCED) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.ADVANCED.name)) } }
            }
            SettingsPage.ADVANCED -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                heading("Picture")
                item {
                    Toggle("Dolby Vision profile 7 as 8.1", null, playback.convertProfile7) { v ->
                        updatePlayback { it.copy(convertProfile7 = v) }
                    }
                }
                item {
                    val t = playback.threeD
                    Choice("3D films", t.label) {
                        val all = dev.nitrate.core.playback.ThreeDMode.entries
                        updatePlayback { it.copy(threeD = all[(t.ordinal + 1) % all.size]) }
                    }
                }
                item {
                    Choice("Maximum resolution", playback.maxResolution.label) {
                        updatePlayback { it.copy(maxResolution = MaxResolution.entries[(it.maxResolution.ordinal + 1) % MaxResolution.entries.size]) }
                    }
                }
                heading("Troubleshooting")
                item { Toggle("Allow direct play", null, playback.allowDirectPlay) { v -> updatePlayback { it.copy(allowDirectPlay = v) } } }
                item { Toggle("Allow direct stream", null, playback.allowDirectStream) { v -> updatePlayback { it.copy(allowDirectStream = v) } } }
                item { Toggle("Server deinterlaces", "For screens that show 1080i combed", playback.deinterlaceOnServer) { v -> updatePlayback { it.copy(deinterlaceOnServer = v) } } }
                item {
                    Choice("Server converts at", playback.convertSize.label) {
                        val all = dev.nitrate.core.playback.ConvertSize.entries
                        updatePlayback { it.copy(convertSize = all[(it.convertSize.ordinal + 1) % all.size]) }
                    }
                }
                heading("Formats")
                items(CapabilityRules.videoCodecs(caps, playback) + CapabilityRules.hdrFormats(caps, playback) + listOfNotNull(dev.nitrate.core.playback.ToneMapping.capability(caps, playback)) + CapabilityRules.audioCodecs(caps, playback), key = { it.id }) { cap ->
                    Capability(cap, playback, updatePlayback, dev.nitrate.core.playback.Decoders.decodedBy(caps, cap.id), caps)
                }
            }
            SettingsPage.SUBTITLES -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                item { SubtitleStyleEditor(playback.subtitleStyle) { st -> updatePlayback { it.copy(subtitleStyle = st) } } }
                // A kind this device doesn't draw: the server draws it into the picture (the TV's playback test offers it).
                heading("Server burns it in")
                items(dev.nitrate.core.playback.SubtitleKind.entries, key = { "burn-${it.id}" }) { kind ->
                    Toggle(kind.label, null, kind.id in playback.burnInSubtitles) { on ->
                        updatePlayback { it.copy(burnInSubtitles = if (on) it.burnInSubtitles + kind.id else it.burnInSubtitles - kind.id) }
                    }
                }
            }
            SettingsPage.DISPLAY -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profile) }
                item { DisplayProfileRow(actions) }
                displayLook(prefs, updatePrefs)
                item { Link("What's shown", null) { pane?.invoke(SettingsPage.SHOWN) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.SHOWN.name)) } }
                item { Link("Details pages", dev.nitrate.core.details.DetailsPreset.matching(prefs.detailsOff)?.label ?: "Your own") { pane?.invoke(SettingsPage.DETAILS) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.DETAILS.name)) } }
                heading("Your server account", dev.nitrate.core.settings.SettingScope.EVERYWHERE)
                item { MissingEpisodesToggle(actions) }
            }
            SettingsPage.SHOWN -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profile) }
                shownSettings(prefs, updatePrefs)
            }
            SettingsPage.DETAILS -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.PROFILE, profile) }
                detailsSettings(prefs, updatePrefs)
            }
            SettingsPage.WATCHING -> {
                // Each heading names where its settings apply, so no tag repeating it underneath.
                heading(dev.nitrate.core.settings.SettingScope.PROFILE.label("phone", profile))
                watchingSettings(prefs, updatePrefs)
                heading("All your devices")
                item { Toggle("Hide spoilers", null, prefs.hideSpoilers) { v -> updatePrefs { it.copy(hideSpoilers = v) } } }
                heading("This device only")
                item { Toggle("Ask \"Still watching?\"", "After 2 episodes untouched", playback.askStillWatching) { v -> updatePlayback { it.copy(askStillWatching = v) } } }
            }
            SettingsPage.NOTIFICATIONS -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                item { NewEpisodesToggle(actions) }
                item { NewSeasonsToggle(actions) }
                item { InvitesToggle(actions) }
                item { PartnerRequestsToggle(actions) }
                item { PartyRemindersToggle(actions) }
            }
            SettingsPage.BACKUP -> {
                item { DeviceBackupSection(c.backups) }
            }
            SettingsPage.FAMILY -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                item { dev.nitrate.mobile.ui.family.FamilySection(c, onLeave = { actions.nav.popBackStack() }) }
            }
            SettingsPage.REMOTE -> item { RemoteTargets(actions) }
            SettingsPage.UPDATES -> {
                item { UpdatesSection(c.updater, desktop = c.platform.appKind == "desktop") }
                item { CompanionUpdatesSection(c) }
            }
            SettingsPage.PLUGINS -> {
                pluginSettings(actions)
            }
        }
    }
}

/** Each plugin with its own settings beneath it (shown while it's on). */
internal fun LazyListScope.pluginSettings(actions: AppActions) {
    val c = actions.container
    items(c.plugins.all, key = { it.id }) { plugin ->
        val scope = rememberCoroutineScope()
        val enabled by c.plugins.enabledIds.collectAsState(emptySet())
        val store = c.plugins.host.store
        val previous by store.settings(PreviousEpisodePlugin.id, PreviousEpisodeSettings()).collectAsState(PreviousEpisodeSettings())
        val writing by store.settings(WritingPlugin.id, WritingSettings()).collectAsState(WritingSettings())
                val on = plugin.id in enabled
                PluginBlock(plugin.name, plugin.description, on, { v -> scope.launch { c.plugins.setEnabled(plugin.id, v) } }) {
                    when (plugin.id) {
                        PreviousEpisodePlugin.id -> {
                            Choice(
                                "Unwatched episode check",
                                when (previous.scope) {
                                    Scope.PREVIOUS -> "The one before"
                                    Scope.SEASON -> "Whole season"
                                    Scope.SERIES -> "Whole series"
                                },
                            ) { scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(scope = Scope.entries[(it.scope.ordinal + 1) % Scope.entries.size]) } } }
                            Toggle("Include specials", null, previous.includeSpecials) { v ->
                                scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(includeSpecials = v) } }
                            }
                            Toggle("Spot missing episodes", null, previous.detectGaps) { v ->
                                scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(detectGaps = v) } }
                            }
                        }
                        WritingPlugin.id -> {
                            Toggle("Back up screenplays to the server", null, writing.backupToServer) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(backupToServer = v) } }
                            }
                            ScriptSyncSettings(actions)
                        }
                        dev.nitrate.core.partners.WatchPartnersPlugin.ID -> if (partnersAvailable(actions)) PluginLink("Watch groups", null) {
                            actions.nav.navigate(WatchPartnersRoute)
                        } else PluginNote("Requires the Nitrate Companion on your server")
                        dev.nitrate.core.channels.ChannelsPlugin.id -> {
                            val companion by c.companion.collectAsState()
                            if (companion?.features?.contains(dev.nitrate.core.channels.ChannelsPlugin.FEATURE) == true) PluginLink("Open Channels", null) {
                                actions.nav.navigate(ChannelsRoute)
                            } else PluginNote("Requires the Nitrate Companion on your server")
                        }
                        else -> Unit
                    }
                }
            }
}

/** A plugin: its switch, and its own settings indented beneath it while it's on. */
@Composable
internal fun PluginBlock(name: String, description: String, on: Boolean, onToggle: (Boolean) -> Unit, settings: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Toggle(name, description, on, onToggle)
        if (on) Column(Modifier.padding(start = 24.dp)) { settings() }
    }
}

@Composable
internal fun PluginLink(title: String, detail: String?, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
    )
}

@Composable
internal fun PluginNote(text: String) = ListItem(headlineContent = { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) })

/** How things look: easy mode, accent, black level, card titles. */
internal fun LazyListScope.displayLook(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    item(key = "easy") {
        Toggle(
            "Easy mode", "Bigger text, fewer buttons",
            prefs.easyMode,
        ) { v -> update { it.withEasyMode(v) } }
    }
    item(key = "accent") {
        ListItem(
            headlineContent = { Text("Accent colour") },
            supportingContent = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    AccentMode.entries.forEach { m ->
                        FilterChip(
                            selected = prefs.accent == m,
                            onClick = { update { it.copy(accent = m) } },
                            label = { Text(m.label) },
                            leadingIcon = m.argb?.let { c -> { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c))) } },
                        )
                    }
                }
            },
        )
    }
    item(key = "black") { Toggle("True black", null, prefs.trueBlack) { v -> update { it.copy(trueBlack = v) } } }
    item(key = "titles") {
        Choice("Titles under cards", prefs.cardTitles.label) { update { it.copy(cardTitles = CardTitles.entries[(it.cardTitles.ordinal + 1) % CardTitles.entries.size]) } }
    }
    // A Home layout choice (it was in What's shown).
    item(key = "combine") { Toggle("Continue and Next Up together", "One row on Home", prefs.combineContinueNextUp) { v -> update { it.copy(combineContinueNextUp = v) } } }
}

/** What Nitrate does around what you play (display profile settings). */
internal fun LazyListScope.watchingSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    // The group's conversation in the player (it was in What's shown).
    item(key = "group_chat") { Toggle("Group chat", "A watch group's conversation in the player", prefs.chatOn) { v -> update { it.copy(chatOn = v) } } }
    item(key = "credit_scenes") {
        Toggle(
            "Skip to scenes in the credits", null,
            prefs.creditScenes,
        ) { v -> update { it.copy(creditScenes = v) } }
    }
    item(key = "recap") {
        // Cycles Never → 3 days → 1 week → 2 weeks → 1 month.
        val choices = dev.nitrate.core.recap.RECAP_CHOICES
        val i = choices.indexOfFirst { it.first == prefs.recapAfterDays }.coerceAtLeast(0)
        Choice("\"Last time\" recap for shows", choices[i].second, "After a break this long") { update { it.copy(recapAfterDays = choices[(i + 1) % choices.size].first) } }
    }
    item(key = "recap-playlists") {
        val choices = dev.nitrate.core.recap.RECAP_CHOICES
        val i = choices.indexOfFirst { it.first == prefs.playlistRecapAfterDays }.coerceAtLeast(0)
        Choice("Recap for playlists in story order", choices[i].second, "After a break this long") { update { it.copy(playlistRecapAfterDays = choices[(i + 1) % choices.size].first) } }
    }
    item(key = "described") {
        Toggle(
            "Audio description", null,
            prefs.describedAudio,
        ) { v -> update { it.copy(describedAudio = v) } }
    }
    item(key = "theme") { Toggle("Theme music", "On details pages", prefs.themeMusic ?: false) { v -> update { it.copy(themeMusic = v) } } }
}

/** Display → Details pages: three ready-made sets, then each part on its own, grouped by page. */
internal fun LazyListScope.detailsSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    item(key = "details-presets") {
        val matching = dev.nitrate.core.details.DetailsPreset.matching(prefs.detailsOff)
        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.details.DetailsPreset.entries.forEach { preset ->
                androidx.compose.material3.FilterChip(
                    selected = matching == preset,
                    onClick = { update { it.copy(detailsOff = preset.off) } },
                    label = { Text(preset.label) },
                )
            }
        }
    }
    dev.nitrate.core.details.DetailsPageKind.entries.forEach { kind ->
        heading(kind.label)
        dev.nitrate.core.details.DetailsPart.entries.filter { it.page == kind }.forEach { part ->
            item(key = "part-${part.name}") {
                Toggle(part.label, part.detail, prefs.shows(part)) { on ->
                    update { p -> p.copy(detailsOff = if (on) p.detailsOff - part else p.detailsOff + part) }
                }
            }
        }
    }
}

/** What's shown about titles on cards and pages. */
internal fun LazyListScope.shownSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val toggles: List<Triple<String, String?, Pair<(DisplayPrefs) -> Boolean, (DisplayPrefs, Boolean) -> DisplayPrefs>>> = listOf(
        Triple("Community rating", "★ 7.8", Pair({ p -> p.communityRating }, { p, v -> p.copy(communityRating = v) })),
        Triple("Critic rating", "92% critics", Pair({ p -> p.criticRating }, { p, v -> p.copy(criticRating = v) })),
        Triple("Age rating", "PG-13, TV-14", Pair({ p -> p.officialRating }, { p, v -> p.copy(officialRating = v) })),
        Triple("Year", null, Pair({ p -> p.year }, { p, v -> p.copy(year = v) })),
        Triple("Runtime", "1h 56m", Pair({ p -> p.runtime }, { p, v -> p.copy(runtime = v) })),
        Triple("End time", "Ends at 9:55 PM", Pair({ p -> p.endTime }, { p, v -> p.copy(endTime = v) })),
        Triple("Genres", "Drama • Mystery", Pair({ p -> p.genres }, { p, v -> p.copy(genres = v) })),
        Triple("Plot overviews", "Wherever a title's story is shown", Pair({ p -> p.overview }, { p, v -> p.copy(overview = v) })),
        Triple("Taglines", "On details pages", Pair({ p -> p.tagline }, { p, v -> p.copy(tagline = v) })),
        Triple("Quality labels", "4K, HDR, Dolby Vision, Atmos, 5.1", Pair({ p -> p.qualityBadges }, { p, v -> p.copy(qualityBadges = v) })),
        Triple("Watched ticks", "On cards and episodes", Pair({ p -> p.watchedMarks }, { p, v -> p.copy(watchedMarks = v) })),
        Triple("Unwatched counts", "On shows", Pair({ p -> p.unwatchedCounts }, { p, v -> p.copy(unwatchedCounts = v) })),
        Triple("Logos", "Title art instead of text", Pair({ p -> p.logos }, { p, v -> p.copy(logos = v) })),
        Triple("Cast & crew", "On details pages", Pair({ p -> p.cast }, { p, v -> p.copy(cast = v) })),
        Triple("More like this", "On details pages", Pair({ p -> p.similar }, { p, v -> p.copy(similar = v) })),
    )
    toggles.forEach { (label, detail, get) ->
        item(key = "pref-$label") { Toggle(label, detail, get.first(prefs)) { v -> update { get.second(it, v) } } }
    }
    item(key = "pref-progress") {
        // A bar along the card, a small circle in its corner, or nothing: three choices, so a choice, not a switch.
        Choice("Progress on cards", prefs.progress.label) {
            update { it.withProgress(dev.nitrate.core.pages.ProgressStyle.entries[(it.progress.ordinal + 1) % dev.nitrate.core.pages.ProgressStyle.entries.size]) }
        }
    }
    item(key = "pref-episode-pictures") {
        // An episode's card: its show's poster (its own picture where the show has none), or its own picture.
        Choice("Episode pictures", prefs.episodePictures.label, detail = "On cards in rows") {
            update { it.copy(episodePictures = dev.nitrate.core.pages.EpisodePictures.entries[(it.episodePictures.ordinal + 1) % dev.nitrate.core.pages.EpisodePictures.entries.size]) }
        }
    }
}

@Composable
internal fun Choice(label: String, value: String, detail: String? = null, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Text(value, color = MaterialTheme.colorScheme.primary) },
    )
}

@Composable
internal fun Toggle(label: String, detail: String?, checked: Boolean, onToggle: (Boolean) -> Unit) {
    // The whole line is the switch: one thing to tap, read out with its words.
    ListItem(
        modifier = Modifier.toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onToggle),
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
internal fun Capability(
    cap: EffectiveCapability, settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit, decodedBy: String? = null,
    caps: dev.nitrate.core.playback.DeviceCapabilities? = null,
) {
    ListItem(
        modifier = Modifier.clickable {
            // Automatic -> This device -> Nitrate's decoder (where it takes the format) -> Server converts -> Automatic
            update { s -> dev.nitrate.core.playback.NitrateDecoder.next(s, cap.id, caps?.nitrateDecodes?.contains(cap.id) == true) }
        },
        headlineContent = { Text(capabilityLabel(cap.id)) },
        supportingContent = {
            Text(
                (if (cap.id == dev.nitrate.core.playback.ToneMapping.ID) "HDR on this screen without HDR" + (caps?.let { c -> dev.nitrate.core.playback.ToneMapping.leftAsHdr(c, settings) }?.let { " · $it" } ?: "") else if (cap.claimed) "Device supports it" else "Device does not report it") +
                    (decodedBy?.let { " · decoded by $it" } ?: "") +
                    (dev.nitrate.core.playback.PlaybackTest.measured(settings.deviceCheck, cap.id)?.let { " · $it" } ?: ""),
            )
        },
        trailingContent = {
            Text(
                dev.nitrate.core.playback.NitrateDecoder.label(settings, cap.id) + " · " + if (cap.allowed) dev.nitrate.core.playback.Decoders.playsHere(cap.id).removeSuffix(" play") else dev.nitrate.core.playback.Decoders.serverConverts(cap.id),
                color = if (cap.allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/** Other devices that can be remote-controlled. */
/**
 * A notification switch. Turned on, it asks for the system's permission (Android 13+). On while the
 * system doesn't let Nitrate notify, it says so ("Blocked") and a tap opens the system's settings
 * for Nitrate (a refused permission can only be turned back on there); looked at again on return.
 */
@Composable
internal fun NotifyToggle(label: String, detail: String?, on: Boolean, set: suspend (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val allowedNow = dev.nitrate.mobile.platform.rememberNotificationsAllowed()
    var allowed by remember { mutableStateOf(allowedNow()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allowed = allowedNow(); onPauseOrDispose { } }
    val openSettings = dev.nitrate.mobile.platform.rememberOpenNotificationSettings()
    val askPermission = dev.nitrate.mobile.platform.rememberNotificationPermission { allowed = true; scope.launch { set(true) } }
    val blocked = on && !allowed
    Toggle(label, if (blocked) "Blocked by the phone · tap to allow" else detail, on && allowed) { want ->
        when {
            blocked -> openSettings()
            want -> askPermission { scope.launch { set(true) } }
            else -> scope.launch { set(false) }
        }
    }
}

/** New episodes of followed shows. */
@Composable
internal fun NewEpisodesToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.enabled.collectAsState(false)
    NotifyToggle("New episodes", "Shows you follow", on) { notifier.setEnabled(it) }
}

/** New seasons of shows followed or watched before. */
@Composable
internal fun NewSeasonsToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.seasonsEnabled.collectAsState(false)
    NotifyToggle("New seasons", "Shows you follow or have watched", on) { notifier.setSeasonsEnabled(it) }
}

/** Watch-together invites from older apps (on until switched off). */
@Composable
internal fun InvitesToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.invitesEnabled.collectAsState(false)
    NotifyToggle("Invites to watch", "From older Nitrate versions", on) { notifier.setInvitesEnabled(it) }
}

/** Watch group requests: invites into a group and schedule changes to answer (on until switched off). */
@Composable
internal fun PartnerRequestsToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.partnerRequestsEnabled.collectAsState(false)
    NotifyToggle("Watch group requests", "Invites and schedule changes", on) { notifier.setPartnerRequestsEnabled(it) }
}

/** Watch party reminders, 15 minutes before each group's party (on until switched off). */
@Composable
internal fun PartyRemindersToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.partyRemindersEnabled.collectAsState(false)
    NotifyToggle("Group Watch Session reminders", "15 minutes before", on) { want ->
        notifier.setPartyRemindersEnabled(want)
        if (want) actions.container.refreshPartners()
    }
}

@Composable
internal fun RemoteTargets(actions: AppActions) {
    val list = rememberRemoteDevices(actions)?.let { it.getOrNull() ?: emptyList() }
    Column {
        when {
            list == null -> ListItem(headlineContent = { Text("Searching for devices…") })
            list.isEmpty() -> ListItem(headlineContent = { Text("No devices to control") }, supportingContent = { Text("Open Nitrate or Jellyfin on your TV") })
            else -> list.forEach { t ->
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(RemoteRoute(t.id)) },
                    headlineContent = { Text(t.deviceName ?: t.client ?: "Device") },
                    supportingContent = { Text(listOfNotNull(t.userName, t.nowPlaying?.let { "Playing ${it.episodeLabel ?: it.name}" } ?: t.client).joinToString(" · ")) },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
                )
            }
        }
    }
}

/** Size, colour, background, edges and position of subtitles, with a preview. */
@Composable
internal fun SubtitleStyleEditor(style: dev.nitrate.core.playback.SubtitleStyle, onChange: (dev.nitrate.core.playback.SubtitleStyle) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(90.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(Color(0xFF2B3240)), Alignment.BottomCenter) {
            val bg = when (style.background) {
                dev.nitrate.core.playback.SubtitleBackground.NONE -> Color.Transparent
                dev.nitrate.core.playback.SubtitleBackground.SHADED -> Color(0x99000000)
                dev.nitrate.core.playback.SubtitleBackground.SOLID -> Color.Black
            }
            Text(
                "This is how subtitles will look.",
                color = Color(style.textColor),
                fontSize = (16 * style.scale).sp,
                style = MaterialTheme.typography.bodyLarge.copy(
                    shadow = if (style.edge != dev.nitrate.core.playback.SubtitleEdge.NONE) androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 2f), if (style.edge == dev.nitrate.core.playback.SubtitleEdge.OUTLINE) 2f else 6f) else null,
                ),
                modifier = Modifier.padding(bottom = (style.bottomMargin * 90).dp).background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Text("Size", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleStyle.SCALES.forEach { sc -> FilterChip(selected = style.scale == sc, onClick = { onChange(style.copy(scale = sc)) }, label = { Text("${(sc * 100).toInt()}%") }) }
        }
        Text("Colour", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleStyle.COLORS.forEach { (c, name) ->
                FilterChip(selected = style.textColor == c, onClick = { onChange(style.copy(textColor = c)) }, label = { Text(name) },
                    leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c))) })
            }
        }
        Text("Background", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleBackground.entries.forEach { b -> FilterChip(selected = style.background == b, onClick = { onChange(style.copy(background = b)) }, label = { Text(b.label) }) }
        }
        Text("Edges", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleEdge.entries.forEach { e -> FilterChip(selected = style.edge == e, onClick = { onChange(style.copy(edge = e)) }, label = { Text(e.label) }) }
        }
        Text("Height from bottom", style = MaterialTheme.typography.titleSmall)
        androidx.compose.material3.Slider(value = style.bottomMargin, onValueChange = { onChange(style.copy(bottomMargin = it)) }, valueRange = 0f..0.3f)
        Text("Styled subtitles (ASS/SSA)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.StyledSubtitles.entries.forEach { s -> FilterChip(selected = style.styled == s, onClick = { onChange(style.copy(styled = s)) }, label = { Text(s.label) }) }
        }
    }
}

@Composable
internal fun UpdatesSection(updater: dev.nitrate.android.update.AppUpdater, desktop: Boolean = false) {
    val state by updater.state.collectAsState()
    val auto by updater.autoCheck.collectAsState()
    val channel by updater.channel.collectAsState()
    Column {
        ListItem(
            headlineContent = { Text("Nitrate ${updater.versionName}") },
            supportingContent = {
                Text(
                    when (val s = state) {
                        dev.nitrate.android.update.UpdateState.Checking -> "Checking…"
                        dev.nitrate.android.update.UpdateState.UpToDate -> "Nitrate is up to date"
                        is dev.nitrate.android.update.UpdateState.Available -> "${s.release.title} is available"
                        is dev.nitrate.android.update.UpdateState.Downloading -> "Downloading ${(s.progress * 100).toInt()}%"
                        is dev.nitrate.android.update.UpdateState.Installing -> "Installing…"
                        else -> if (channel == dev.nitrate.core.update.UpdateChannel.NONE) "Local build; does not update" else if (channel == dev.nitrate.core.update.UpdateChannel.BETA) "Stable and beta updates" else "Stable updates"
                    },
                )
            },
            trailingContent = {
                OutlinedButton(onClick = { updater.check() }, enabled = state !is dev.nitrate.android.update.UpdateState.Checking) { Text("Check now") }
            },
        )
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE) {
            Toggle("Get beta updates", betaNote(updater.builtFor), channel == dev.nitrate.core.update.UpdateChannel.BETA) { on ->
                updater.setChannel(if (on) dev.nitrate.core.update.UpdateChannel.BETA else dev.nitrate.core.update.UpdateChannel.STABLE)
            }
        }
        Toggle("Check automatically", null, auto, updater::setAutoCheck)
        val autoInstall by updater.autoInstall.collectAsState()
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE && auto) {
            Toggle("Install updates automatically", installNote(updater.canInstallQuietly, desktop), autoInstall, updater::setAutoInstall)
        }
    }
}

/** Under "Install updates automatically": when it happens here, or why this device still asks. */
internal fun installNote(quietly: Boolean, desktop: Boolean): String = when {
    !quietly && desktop -> "Only the installed copy updates itself; this one opens the download page"
    !quietly -> "This device asks once: after Nitrate has updated itself one time (Android 12 and later), later updates need no approval"
    desktop -> "Downloaded quietly, installed as you close Nitrate"
    else -> "Downloaded quietly, installed when you leave Nitrate and nothing is playing"
}

/** Under "Get beta updates": what it means, and that turning it off on a beta build waits for the next stable one. */
internal fun betaNote(builtFor: dev.nitrate.core.update.UpdateChannel): String =
    "Fixes to try before everyone gets them" + if (builtFor == dev.nitrate.core.update.UpdateChannel.BETA) ". Off: the next stable release newer than this beta" else ""

/** Admins: the server's Nitrate Companion plugin, checked now and finished with a server restart. */
@Composable
internal fun CompanionUpdatesSection(c: dev.nitrate.android.AppContainer) {
    val u by c.companionUpdates.collectAsState()
    LaunchedEffect(Unit) { c.refreshCompanionUpdates() }
    val status = u ?: return
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 16.dp)) {
        Text("Nitrate Companion on your server", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        ListItem(
            headlineContent = { Text("Version ${status.running}") },
            supportingContent = { Text(if (checking) "Checking…" else note ?: status.summary) },
            trailingContent = {
                OutlinedButton(onClick = { checking = true; scope.launch { note = c.checkCompanionUpdates(); checking = false } }, enabled = !checking) { Text("Check now") }
            },
        )
        if (status.restartNeeded) ListItem(
            headlineContent = { Text("Restart the server") },
            supportingContent = {
                Text(if (status.playing > 0) "Something is playing · restart when it ends" else "Starts version ${status.waiting}")
            },
            trailingContent = { androidx.compose.material3.Button(onClick = { confirming = true }, enabled = status.canRestart) { Text("Restart now") } },
        )
    }
    if (confirming) NitrateDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Restart the server now?") },
        text = { Text("Everyone on the server is disconnected for a minute or two.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { confirming = false; scope.launch { note = c.restartForCompanionUpdate() ?: "Restarting the server…" } }) { Text("Restart") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirming = false }) { Text("Not now") } },
    )
}

/** Season lists include episodes you don't have (marked Missing, or with their air date): your server account's setting. */
@Composable
internal fun MissingEpisodesToggle(actions: AppActions) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { on = runCatching { actions.server.showsMissingEpisodes() }.getOrNull() }
    Toggle("Show missing episodes", null, on == true) { next ->
        if (on == null) return@Toggle
        on = next
        scope.launch { if (runCatching { actions.server.setShowMissingEpisodes(next) }.isFailure) on = !next }
    }
}

/**
 * Which accounts' scripts sync with their server (Nitrate Companion plugin). On this device only;
 * by default just the Primary server's. A new server never gets scripts until it's switched on.
 */
@Composable
internal fun ScriptSyncSettings(actions: AppActions) {
    val shared = actions.container.sharedWriting
    var refresh by remember { mutableStateOf(0) }
    val options by androidx.compose.runtime.produceState(emptyList<dev.nitrate.android.writing.SharedWriting.SyncOption>(), refresh) {
        value = runCatching { shared.syncOptions() }.getOrDefault(emptyList())
    }
    val available by shared.available.collectAsState(false)
    val syncScope = rememberCoroutineScope()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("Sync scripts with", style = MaterialTheme.typography.titleSmall)
        if (!available) Text(
            "Requires the Nitrate Companion on your server",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    options.forEach { o ->
        Toggle("${o.account.serverName} · ${o.account.userName}", if (o.primary) "Primary server" else "Another server", o.on) { v ->
            shared.setSync(o.account.key, v)
            refresh++
            syncScope.launch { runCatching { shared.autoSync() } }
        }
    }
}

/**
 * Sound → Receiver model: the receiver or soundbar on this sound output, chosen from Nitrate's
 * built-in list ([dev.nitrate.core.playback.ModelCatalog], the brands its HDMI name names first) or
 * typed, kept per output ([dev.nitrate.core.playback.ReceiverModels]).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ReceiverModelLine(
    playback: PlaybackSettings,
    output: dev.nitrate.core.playback.SoundOutput,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    models: (String) -> List<dev.nitrate.core.playback.ModelBrand> = { dev.nitrate.core.playback.ModelCatalog.brands(it) },
    found: suspend () -> List<dev.nitrate.core.receiver.NetworkDevice> = { emptyList() },
) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val chosen = playback.receiverModels[output.key]
    Choice("Receiver model", chosen ?: "Not set", output.label) { open = true }
    if (open) NitrateSheet(onDismissRequest = { open = false }) {
        val brands = androidx.compose.runtime.remember(output.name) { models(output.name) }
        // Receivers and soundbars announced on the home network, with their full model numbers.
        val nearby by androidx.compose.runtime.produceState<List<dev.nitrate.core.receiver.NetworkDevice>?>(null) {
            value = found().filter { it.kind != dev.nitrate.core.receiver.DeviceKind.TV }
        }
        var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
        fun choose(model: String) {
            update { dev.nitrate.core.playback.ReceiverModels.withModel(it, output.key, model) }
            open = false
        }
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Receiver model", style = MaterialTheme.typography.titleLarge)
            androidx.compose.material3.OutlinedTextField(
                query, { query = it }, singleLine = true,
                label = { Text("Search or type the model") },
                modifier = Modifier.fillMaxWidth(),
            )
            val choices = dev.nitrate.core.playback.ReceiverModels.choices(brands, query)
            val typed = dev.nitrate.core.playback.ReceiverModels.tidy(query)
            if (typed.isNotEmpty() && !dev.nitrate.core.playback.ReceiverModels.listed(choices, typed)) {
                ListItem(headlineContent = { Text("Use \u201c$typed\u201d") }, modifier = Modifier.clickable { choose(typed) })
            }
            if (typed.isEmpty()) {
                if (nearby == null) Text("Searching your network…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                nearby.orEmpty().forEach { d ->
                    val series = dev.nitrate.core.playback.ReceiverModels.seriesOf(d.model, brands, d.brand)
                    val value = series?.model ?: d.model
                    ListItem(
                        headlineContent = { Text(d.label) },
                        supportingContent = { Text("On your network · ${d.name}") },
                        trailingContent = if (dev.nitrate.core.playback.ReceiverModels.key(value) == chosen?.let(dev.nitrate.core.playback.ReceiverModels::key)) { { Text("✓") } } else null,
                        modifier = Modifier.clickable { choose(value) },
                    )
                }
            }
            choices.forEach { ch ->
                ListItem(
                    headlineContent = { Text(ch.model) },
                    supportingContent = { Text(ch.brand) },
                    trailingContent = if (dev.nitrate.core.playback.ReceiverModels.key(ch.model) == chosen?.let(dev.nitrate.core.playback.ReceiverModels::key)) { { Text("✓") } } else null,
                    modifier = Modifier.clickable { choose(ch.model) },
                )
            }
            if (chosen != null) ListItem(headlineContent = { Text("None") }, modifier = Modifier.clickable { choose("") })
        }
    }
}


/**
 * This device's sound output, or on a computer (which knows none) the receiver, soundbar or TV it
 * reads over HDMI ([dev.nitrate.android.AppContainer.soundOutputOrHdmi]).
 */
@Composable
internal fun rememberOutputOrHdmi(c: dev.nitrate.android.AppContainer): dev.nitrate.core.playback.SoundOutput? {
    val own by dev.nitrate.mobile.platform.rememberSoundOutput()
    val hdmi by androidx.compose.runtime.produceState<dev.nitrate.core.playback.SoundOutput?>(null, own) {
        if (own == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { c.soundOutputOrHdmi() }.getOrNull() }
    }
    return own ?: hdmi
}
