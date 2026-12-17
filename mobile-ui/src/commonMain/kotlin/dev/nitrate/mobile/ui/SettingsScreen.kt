package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.settings_screen_companion_update_waiting
import dev.nitrate.mobile.ui.res.settings_screen_copy_log
import dev.nitrate.mobile.ui.res.settings_screen_copy_log_detail
import dev.nitrate.mobile.ui.res.settings_screen_could_not_open
import dev.nitrate.mobile.ui.res.settings_screen_group_about
import dev.nitrate.mobile.ui.res.settings_screen_group_account
import dev.nitrate.mobile.ui.res.settings_screen_group_tools
import dev.nitrate.mobile.ui.res.settings_screen_group_watching
import dev.nitrate.mobile.ui.res.settings_screen_no_match
import dev.nitrate.mobile.ui.res.settings_screen_open_log_folder
import dev.nitrate.mobile.ui.res.settings_screen_reports
import dev.nitrate.mobile.ui.res.settings_screen_reports_detail
import dev.nitrate.mobile.ui.res.settings_screen_reports_new
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.settings_screen_advanced
import dev.nitrate.mobile.ui.res.settings_screen_advanced_detail
import dev.nitrate.mobile.ui.res.settings_screen_checkup
import dev.nitrate.mobile.ui.res.settings_screen_checkup_detail
import dev.nitrate.mobile.ui.res.settings_screen_clear_search
import dev.nitrate.mobile.ui.res.settings_screen_control_device
import dev.nitrate.mobile.ui.res.settings_screen_device_backup
import dev.nitrate.mobile.ui.res.settings_screen_device_plays
import dev.nitrate.mobile.ui.res.settings_screen_device_plays_detail
import dev.nitrate.mobile.ui.res.settings_screen_diary
import dev.nitrate.mobile.ui.res.settings_screen_display
import dev.nitrate.mobile.ui.res.settings_screen_display_detail
import dev.nitrate.mobile.ui.res.settings_screen_family
import dev.nitrate.mobile.ui.res.settings_screen_family_detail
import dev.nitrate.mobile.ui.res.settings_screen_guide
import dev.nitrate.mobile.ui.res.settings_screen_keyboard_shortcuts
import dev.nitrate.mobile.ui.res.settings_screen_household_devices
import dev.nitrate.mobile.ui.res.settings_screen_images_overview
import dev.nitrate.mobile.ui.res.settings_screen_library_health
import dev.nitrate.mobile.ui.res.settings_screen_library_health_detail
import dev.nitrate.mobile.ui.res.settings_screen_licences
import dev.nitrate.mobile.ui.res.settings_screen_manage_server
import dev.nitrate.mobile.ui.res.settings_screen_manage_server_detail
import dev.nitrate.mobile.ui.res.settings_screen_not_signed_in
import dev.nitrate.mobile.ui.res.settings_screen_notifications
import dev.nitrate.mobile.ui.res.settings_screen_overview
import dev.nitrate.mobile.ui.res.settings_screen_phone_check_detail
import dev.nitrate.mobile.ui.res.settings_screen_picture_sound
import dev.nitrate.mobile.ui.res.settings_screen_picture_sound_detail
import dev.nitrate.mobile.ui.res.settings_screen_plugins
import dev.nitrate.mobile.ui.res.settings_screen_query_analyzer
import dev.nitrate.mobile.ui.res.settings_screen_query_analyzer_detail
import dev.nitrate.mobile.ui.res.settings_screen_search
import dev.nitrate.mobile.ui.res.settings_screen_server
import dev.nitrate.mobile.ui.res.settings_screen_servers
import dev.nitrate.mobile.ui.res.settings_screen_set_up_again
import dev.nitrate.mobile.ui.res.settings_screen_sign_out
import dev.nitrate.mobile.ui.res.settings_screen_sign_out_text
import dev.nitrate.mobile.ui.res.settings_screen_sign_out_title
import dev.nitrate.mobile.ui.res.settings_screen_skip_marks
import dev.nitrate.mobile.ui.res.settings_screen_skip_marks_detail
import dev.nitrate.mobile.ui.res.settings_screen_subtitles
import dev.nitrate.mobile.ui.res.settings_screen_switch_account
import dev.nitrate.mobile.ui.res.settings_screen_title
import dev.nitrate.mobile.ui.res.settings_screen_trip
import dev.nitrate.mobile.ui.res.settings_screen_updates
import dev.nitrate.mobile.ui.res.settings_screen_watch_groups
import dev.nitrate.mobile.ui.res.settings_screen_while_watching
import dev.nitrate.mobile.ui.res.settings_screen_while_watching_detail
import dev.nitrate.mobile.ui.res.settings_screen_your_year
import dev.nitrate.mobile.ui.res.settings_page_title_sound
import dev.nitrate.mobile.ui.res.settings_page_title_advanced
import dev.nitrate.mobile.ui.res.settings_page_title_subtitles
import dev.nitrate.mobile.ui.res.settings_page_title_display
import dev.nitrate.mobile.ui.res.settings_page_title_shown
import dev.nitrate.mobile.ui.res.settings_page_title_details
import dev.nitrate.mobile.ui.res.settings_page_title_watching
import dev.nitrate.mobile.ui.res.settings_pages_clips
import dev.nitrate.mobile.ui.res.settings_page_title_notifications
import dev.nitrate.mobile.ui.res.settings_page_title_backup
import dev.nitrate.mobile.ui.res.settings_page_title_family
import dev.nitrate.mobile.ui.res.settings_page_title_remote
import dev.nitrate.mobile.ui.res.settings_page_title_updates
import dev.nitrate.mobile.ui.res.settings_page_title_plugins

/** Settings subpages, opened from the Settings tab ([SettingsPageRoute.page]). */
enum class SettingsPage(val title: org.jetbrains.compose.resources.StringResource) {
    SOUND(Res.string.settings_page_title_sound),
    ADVANCED(Res.string.settings_page_title_advanced),
    SUBTITLES(Res.string.settings_page_title_subtitles),
    DISPLAY(Res.string.settings_page_title_display),
    SHOWN(Res.string.settings_page_title_shown),
    DETAILS(Res.string.settings_page_title_details),
    WATCHING(Res.string.settings_page_title_watching),
    CLIPS(Res.string.settings_pages_clips),
    NOTIFICATIONS(Res.string.settings_page_title_notifications),
    BACKUP(Res.string.settings_page_title_backup),
    FAMILY(Res.string.settings_page_title_family),
    REMOTE(Res.string.settings_page_title_remote),
    UPDATES(Res.string.settings_page_title_updates),
    PLUGINS(Res.string.settings_page_title_plugins),
}

/**
 * The Settings tab: the settings in groups (the settings themselves, account and servers, your
 * watching, tools, about), each opening its own page.
 */
@Composable
fun SettingsScreen(actions: AppActions, onSignedOut: () -> Unit, modifier: Modifier = Modifier, initialQuery: String = "") {
    val c = actions.container
    val scope = rememberCoroutineScope()
    val account by c.account.collectAsState()
    val companion by c.companion.collectAsState()
    val syncMeter = dev.nitrate.mobile.platform.rememberSyncMeter()
    val checkWatcher = dev.nitrate.mobile.platform.rememberCheckWatcher()
    // Admins: a Companion update waiting for a server restart shows at the very top.
    val companionUpdates by c.companionUpdates.collectAsState()
    LaunchedEffect(account?.isAdmin, companion) { c.refreshCompanionUpdates() }
    val easy = LocalDisplayPrefs.current.easyMode
    // Two-pane Settings (wide windows) shows the page beside the list instead.
    val pane = LocalSettingsPane.current
    fun open(page: SettingsPage) = pane?.invoke(page) ?: actions.nav.navigate(SettingsPageRoute(page.name))
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialQuery) }
    val groupAccount = stringResource(Res.string.settings_screen_group_account)
    val groupWatching = stringResource(Res.string.settings_screen_group_watching)
    val groupTools = stringResource(Res.string.settings_screen_group_tools)
    val groupAbout = stringResource(Res.string.settings_screen_group_about)

    val say = dev.nitrate.android.words.rememberWritten(dev.nitrate.core.settings.SettingsSearch.allWords)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item { Text(stringResource(Res.string.settings_screen_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        // Any setting by name or the words around it (core SettingsSearch); the groups below while nothing's typed.
        item {
            androidx.compose.material3.OutlinedTextField(
                query, { query = it },
                placeholder = { Text(stringResource(Res.string.settings_screen_search)) },
                singleLine = true,
                leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Search, null) },
                trailingIcon = if (query.isNotEmpty()) ({
                    androidx.compose.material3.IconButton(onClick = { query = "" }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Close, stringResource(Res.string.settings_screen_clear_search)) }
                }) else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (query.isNotBlank()) {
            val found = dev.nitrate.core.settings.SettingsSearch.find(query, tv = false, admin = account?.isAdmin == true, say = say)
            if (found.isEmpty()) item { Text(stringResource(Res.string.settings_screen_no_match, query), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
            found.forEach { e -> item(key = "found/${e.place}/${e.title.key}") { Link(e.title.text(), e.place.path.text()) { openPlace(actions, e.place, ::open) } } }
            return@LazyColumn
        }
        companionUpdates?.takeIf { it.restartNeeded }?.let { u ->
            item { Link(stringResource(Res.string.settings_screen_companion_update_waiting, u.waiting.toString()), u.summary.text()) { open(SettingsPage.UPDATES) } }
        }
        item { Link(stringResource(Res.string.settings_screen_picture_sound), stringResource(Res.string.settings_screen_picture_sound_detail)) { open(SettingsPage.SOUND) } }
        item { Link(stringResource(Res.string.settings_screen_subtitles), null) { open(SettingsPage.SUBTITLES) } }
        item { Link(stringResource(Res.string.settings_screen_display), stringResource(Res.string.settings_screen_display_detail)) { open(SettingsPage.DISPLAY) } }
        item { Link(stringResource(Res.string.settings_screen_while_watching), stringResource(Res.string.settings_screen_while_watching_detail)) { open(SettingsPage.WATCHING) } }
        item { Link(stringResource(Res.string.settings_screen_notifications), null) { open(SettingsPage.NOTIFICATIONS) } }

        group(groupAccount)
        item {
            ListItem(
                headlineContent = { Text(actions.server.serverUrl ?: stringResource(Res.string.settings_screen_not_signed_in)) },
                supportingContent = { Text(stringResource(Res.string.settings_screen_server)) },
                trailingContent = {
                    // Easy mode asks first.
                    var asking by remember { mutableStateOf(false) }
                    OutlinedButton(onClick = { if (easy) asking = true else c.childTime.leave { scope.launch { c.signOut(); onSignedOut() } } }) { Text(stringResource(Res.string.settings_screen_sign_out)) }
                    if (asking) NitrateDialog(
                        onDismissRequest = { asking = false },
                        title = { Text(stringResource(Res.string.settings_screen_sign_out_title)) },
                        text = { Text(stringResource(Res.string.settings_screen_sign_out_text)) },
                        confirmButton = { androidx.compose.material3.TextButton(onClick = { asking = false; c.childTime.leave { scope.launch { c.signOut(); onSignedOut() } } }) { Text(stringResource(Res.string.settings_screen_sign_out)) } },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = false }) { Text(stringResource(Res.string.cancel)) } },
                    )
                },
            )
        }
        item { Link(stringResource(Res.string.settings_screen_switch_account), null) { actions.nav.navigate(ProfilesRoute) } }
        item { Link(stringResource(Res.string.settings_screen_family), stringResource(Res.string.settings_screen_family_detail)) { open(SettingsPage.FAMILY) } }
        item { Link(stringResource(Res.string.settings_screen_servers), null) { actions.nav.navigate(ServerAddressesRoute) } }
        item { ServerSettingsRow(actions) }
        item { QuickConnectRow(actions) }
        item { Link(stringResource(Res.string.settings_screen_device_backup), null) { open(SettingsPage.BACKUP) } }
        item { Link(stringResource(Res.string.settings_screen_set_up_again), null) { c.setup.rerun() } }

        group(groupWatching)
        item { Link(stringResource(Res.string.settings_screen_your_year), null) { actions.nav.navigate(StatsRoute) } }
        item { Link(stringResource(Res.string.settings_screen_trip), null) { actions.nav.navigate(TripsRoute) } }
        if (companion?.features?.contains(dev.nitrate.core.diary.Diary.FEATURE) == true) item {
            Link(stringResource(Res.string.settings_screen_diary), null) { actions.nav.navigate(DiaryRoute) }
        }
        item { if (partnersAvailable(actions)) Link(stringResource(Res.string.settings_screen_watch_groups), null) { actions.nav.navigate(WatchPartnersRoute) } }
        item { Link(stringResource(Res.string.settings_screen_control_device), null) { open(SettingsPage.REMOTE) } }

        group(groupTools)
        item { Link(stringResource(Res.string.settings_screen_checkup), stringResource(Res.string.settings_screen_checkup_detail)) { actions.nav.navigate(CheckupRoute) } }
        item { Link(stringResource(Res.string.settings_screen_device_plays), stringResource(Res.string.settings_screen_device_plays_detail)) { actions.nav.navigate(DevicePlaysRoute) } }
        item { Link(stringResource(Res.string.settings_screen_guide), null) { actions.nav.navigate(GuideRoute) } }
        // The PC: every key the pages and the player answer (F1 or ? opens it too).
        if (c.platform.appKind == "desktop") item { Link(stringResource(Res.string.settings_screen_keyboard_shortcuts), null) { PageKeys.listShowing.value = true } }
        item { Link(stringResource(Res.string.settings_screen_advanced), stringResource(Res.string.settings_screen_advanced_detail)) { open(SettingsPage.ADVANCED) } }
        item { Link(stringResource(Res.string.settings_screen_overview), null) { actions.nav.navigate(PlaybackOverviewRoute) } }
        // Check with your phone: the TV & receiver check answered, and the TV's sound timed, by the phone's camera and microphone (Android phones and iPhones).
        if (syncMeter != null || checkWatcher != null) item { Link(dev.nitrate.core.setup.PhoneCheck.TITLE.text(), stringResource(Res.string.settings_screen_phone_check_detail)) { actions.nav.navigate(PhoneCheckRoute()) } }
        item { SpeedCheckRow(actions) }
        if (actions.container.canTimeWatched()) item { WatchTimingRow(actions) }
        item { Link(stringResource(Res.string.settings_screen_query_analyzer), stringResource(Res.string.settings_screen_query_analyzer_detail)) { actions.nav.navigate(QueryAnalyzerRoute) } }
        item { DeviceReportRow(actions) }
        item { LastCrashRow(actions) }
        if (account?.isAdmin == true) {
            item { Link(stringResource(Res.string.settings_screen_household_devices), null) { actions.nav.navigate(HouseholdDevicesRoute) } }
            if (companion?.features?.contains(dev.nitrate.core.diagnostics.ProblemReport.FEATURE) == true) item { ReportsLink(actions) }
            item { Link(stringResource(Res.string.settings_screen_library_health), stringResource(Res.string.settings_screen_library_health_detail)) { actions.nav.navigate(LibraryHealthRoute) } }
            if (companion?.features?.contains(dev.nitrate.core.admin.ImageGuide.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_images_overview), null) { actions.nav.navigate(ImagesOverviewRoute) }
            }
            if (companion?.features?.contains(dev.nitrate.core.companion.SkipMarks.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_skip_marks), stringResource(Res.string.settings_screen_skip_marks_detail)) { actions.nav.navigate(SkipMarksRoute) }
            }
            item { Link(stringResource(Res.string.settings_screen_manage_server), stringResource(Res.string.settings_screen_manage_server_detail)) { actions.nav.navigate(ServerAdminRoute) } }
        }

        group(groupAbout)
        item { Link(stringResource(Res.string.settings_screen_updates), "Nitrate ${c.updater.versionName}") { open(SettingsPage.UPDATES) } }
        item { Link(stringResource(Res.string.settings_screen_plugins), null) { open(SettingsPage.PLUGINS) } }
        item { Link(stringResource(Res.string.settings_screen_licences), null) { actions.nav.navigate(LicensesRoute) } }
        // Where the app keeps its own log (the desktop): for a bug report after a crash.
        item { SendReportRow(c) }
        c.platform.appLog()?.let { log -> item { AppLogRows(log) } }
    }
}

/** Settings → Tools → Reports (admins): the household's problem reports, with how many are new. */
@Composable
private fun ReportsLink(actions: AppActions) {
    val fresh by androidx.compose.runtime.produceState<Int?>(null) {
        value = runCatching { actions.server.problemReports().count { !it.read } }.getOrNull()
    }
    Link(stringResource(Res.string.settings_screen_reports), fresh?.let { if (it == 0) stringResource(Res.string.settings_screen_reports_detail) else stringResource(Res.string.settings_screen_reports_new, it) }) { actions.nav.navigate(ReportsRoute) }
}

/** The app's log (the desktop's): its folder opened in the file browser, or its recent text copied for a bug report. */
@Composable
private fun AppLogRows(log: dev.nitrate.android.AppLog) {
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    val couldNotOpen = stringResource(Res.string.settings_screen_could_not_open, log.folder)
    androidx.compose.foundation.layout.Column {
        Link(stringResource(Res.string.settings_screen_open_log_folder), log.folder) { if (!log.openFolder()) platform.toast(couldNotOpen) }
        Link(stringResource(Res.string.settings_screen_copy_log), stringResource(Res.string.settings_screen_copy_log_detail)) { platform.copy(log.text(), "Nitrate log") }
    }
}

/** Opens the page a found setting lives on. */
internal fun openPlace(actions: AppActions, place: dev.nitrate.core.settings.SettingsPlace, page: (SettingsPage) -> Unit) {
    when (place) {
        dev.nitrate.core.settings.SettingsPlace.SOUND -> page(SettingsPage.SOUND)
        dev.nitrate.core.settings.SettingsPlace.SOUND_ADVANCED -> page(SettingsPage.ADVANCED)
        dev.nitrate.core.settings.SettingsPlace.SUBTITLES -> page(SettingsPage.SUBTITLES)
        dev.nitrate.core.settings.SettingsPlace.DISPLAY_SHOWN -> page(SettingsPage.SHOWN)
        dev.nitrate.core.settings.SettingsPlace.DISPLAY_DETAILS -> page(SettingsPage.DETAILS)
        dev.nitrate.core.settings.SettingsPlace.WATCHING, dev.nitrate.core.settings.SettingsPlace.BEFORE_IT_PLAYS -> page(SettingsPage.WATCHING)
        dev.nitrate.core.settings.SettingsPlace.CLIPS -> page(SettingsPage.CLIPS)
        dev.nitrate.core.settings.SettingsPlace.NOTIFICATIONS -> page(SettingsPage.NOTIFICATIONS)
        dev.nitrate.core.settings.SettingsPlace.BACKUP -> page(SettingsPage.BACKUP)
        dev.nitrate.core.settings.SettingsPlace.SETUP -> actions.container.setup.rerun()
        dev.nitrate.core.settings.SettingsPlace.CHECKUP -> actions.nav.navigate(CheckupRoute)
        dev.nitrate.core.settings.SettingsPlace.DEVICE_PLAYS -> actions.nav.navigate(DevicePlaysRoute)
        dev.nitrate.core.settings.SettingsPlace.REMOTE -> page(SettingsPage.REMOTE)
        dev.nitrate.core.settings.SettingsPlace.UPDATES -> page(SettingsPage.UPDATES)
        dev.nitrate.core.settings.SettingsPlace.PLUGINS -> page(SettingsPage.PLUGINS)
        dev.nitrate.core.settings.SettingsPlace.PROFILES -> actions.nav.navigate(ProfilesRoute)
        dev.nitrate.core.settings.SettingsPlace.FAMILY -> page(SettingsPage.FAMILY)
        dev.nitrate.core.settings.SettingsPlace.SERVERS -> actions.nav.navigate(ServerAddressesRoute)
        dev.nitrate.core.settings.SettingsPlace.STATS -> actions.nav.navigate(StatsRoute)
        dev.nitrate.core.settings.SettingsPlace.TRIPS -> actions.nav.navigate(TripsRoute)
        dev.nitrate.core.settings.SettingsPlace.DIARY -> actions.nav.navigate(DiaryRoute)
        dev.nitrate.core.settings.SettingsPlace.PARTNERS -> actions.nav.navigate(WatchPartnersRoute)
        dev.nitrate.core.settings.SettingsPlace.CATALOGS -> actions.nav.navigate(CatalogsRoute)
        dev.nitrate.core.settings.SettingsPlace.GUIDE -> actions.nav.navigate(GuideRoute)
        dev.nitrate.core.settings.SettingsPlace.OVERVIEW -> actions.nav.navigate(PlaybackOverviewRoute)
        dev.nitrate.core.settings.SettingsPlace.PHONE_CHECK -> actions.nav.navigate(PhoneCheckRoute())
        dev.nitrate.core.settings.SettingsPlace.QUERY_ANALYZER -> actions.nav.navigate(QueryAnalyzerRoute)
        dev.nitrate.core.settings.SettingsPlace.HOUSEHOLD -> actions.nav.navigate(HouseholdDevicesRoute)
        dev.nitrate.core.settings.SettingsPlace.HEALTH -> actions.nav.navigate(LibraryHealthRoute)
        dev.nitrate.core.settings.SettingsPlace.IMAGES -> actions.nav.navigate(ImagesOverviewRoute)
        dev.nitrate.core.settings.SettingsPlace.SKIP_MARKS -> actions.nav.navigate(SkipMarksRoute)
        dev.nitrate.core.settings.SettingsPlace.MANAGE_SERVER -> actions.nav.navigate(ServerAdminRoute)
        dev.nitrate.core.settings.SettingsPlace.LICENCES -> actions.nav.navigate(LicensesRoute)
        // The phone's Display page holds what the TV splits into several.
        else -> page(SettingsPage.DISPLAY)
    }
}
