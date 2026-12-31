package dev.raven.mobile.ui

import dev.raven.android.words.text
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
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.CardTitles
import dev.raven.core.pages.AccentMode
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
import dev.raven.core.episodes.EpisodeOrder.Scope
import dev.raven.core.episodes.PreviousEpisodePlugin
import dev.raven.core.episodes.PreviousEpisodeSettings
import dev.raven.core.playback.CapabilityRules
import dev.raven.core.playback.EffectiveCapability
import dev.raven.core.playback.MaxResolution
import dev.raven.core.playback.Override
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.capabilityLabel
import dev.raven.core.playback.formatBitrate
import dev.raven.core.playback.SoundMode
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import dev.raven.core.playback.soundMode
import dev.raven.core.playback.withSoundMode
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import dev.raven.core.plugins.settings
import dev.raven.core.plugins.update
import dev.raven.core.writing.WritingPlugin
import dev.raven.core.writing.WritingSettings
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.offsite_title
import dev.raven.mobile.ui.res.orders_settings_detail
import dev.raven.mobile.ui.res.orders_title
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.settings_screen_companion_update_waiting
import dev.raven.mobile.ui.res.settings_screen_copy_log
import dev.raven.mobile.ui.res.settings_screen_copy_log_detail
import dev.raven.mobile.ui.res.settings_screen_could_not_open
import dev.raven.mobile.ui.res.settings_screen_group_about
import dev.raven.mobile.ui.res.settings_screen_group_account
import dev.raven.mobile.ui.res.settings_screen_group_tools
import dev.raven.mobile.ui.res.settings_screen_group_watching
import dev.raven.mobile.ui.res.settings_screen_no_match
import dev.raven.mobile.ui.res.settings_screen_open_log_folder
import dev.raven.mobile.ui.res.settings_screen_reports
import dev.raven.mobile.ui.res.settings_screen_reports_detail
import dev.raven.mobile.ui.res.settings_screen_reports_new
import org.jetbrains.compose.resources.stringResource
import dev.raven.mobile.ui.res.cancel
import dev.raven.mobile.ui.res.settings_screen_checkup
import dev.raven.mobile.ui.res.settings_screen_checkup_detail
import dev.raven.mobile.ui.res.settings_screen_clear_search
import dev.raven.mobile.ui.res.settings_screen_device_backup
import dev.raven.mobile.ui.res.catalogs_title
import dev.raven.mobile.ui.res.settings_screen_display
import dev.raven.mobile.ui.res.settings_screen_display_detail
import dev.raven.mobile.ui.res.settings_screen_family
import dev.raven.mobile.ui.res.settings_screen_family_detail
import dev.raven.mobile.ui.res.settings_screen_keyboard_shortcuts
import dev.raven.mobile.ui.res.settings_screen_household_devices
import dev.raven.mobile.ui.res.settings_screen_server_stats
import dev.raven.mobile.ui.res.settings_screen_server_stats_detail
import dev.raven.mobile.ui.res.settings_screen_free_space
import dev.raven.mobile.ui.res.settings_screen_free_space_detail
import dev.raven.mobile.ui.res.settings_screen_tasks_detail
import dev.raven.mobile.ui.res.tasks_title
import dev.raven.mobile.ui.res.settings_screen_images_overview
import dev.raven.mobile.ui.res.settings_screen_library_health
import dev.raven.mobile.ui.res.settings_screen_library_health_detail
import dev.raven.mobile.ui.res.settings_screen_licences
import dev.raven.mobile.ui.res.settings_screen_manage_server
import dev.raven.mobile.ui.res.settings_screen_manage_server_detail
import dev.raven.mobile.ui.res.settings_screen_not_signed_in
import dev.raven.mobile.ui.res.settings_screen_notifications
import dev.raven.mobile.ui.res.settings_screen_picture_sound
import dev.raven.mobile.ui.res.settings_screen_picture_sound_detail
import dev.raven.mobile.ui.res.settings_screen_plugins
import dev.raven.mobile.ui.res.settings_screen_query_analyzer
import dev.raven.mobile.ui.res.settings_screen_query_analyzer_detail
import dev.raven.mobile.ui.res.settings_screen_search
import dev.raven.mobile.ui.res.settings_screen_server
import dev.raven.mobile.ui.res.settings_screen_servers
import dev.raven.mobile.ui.res.settings_screen_set_up_again
import dev.raven.mobile.ui.res.settings_screen_sign_out
import dev.raven.mobile.ui.res.settings_screen_sign_out_text
import dev.raven.mobile.ui.res.settings_screen_sign_out_title
import dev.raven.mobile.ui.res.settings_screen_skip_marks
import dev.raven.mobile.ui.res.settings_screen_skip_marks_detail
import dev.raven.mobile.ui.res.settings_screen_subtitles
import dev.raven.mobile.ui.res.settings_screen_switch_account
import dev.raven.mobile.ui.res.settings_screen_title
import dev.raven.mobile.ui.res.settings_screen_updates
import dev.raven.mobile.ui.res.settings_screen_watch_groups
import dev.raven.mobile.ui.res.settings_screen_while_watching
import dev.raven.mobile.ui.res.settings_screen_while_watching_detail
import dev.raven.mobile.ui.res.settings_page_title_sound
import dev.raven.mobile.ui.res.settings_page_title_advanced
import dev.raven.mobile.ui.res.settings_page_title_equipment
import dev.raven.mobile.ui.res.settings_page_title_subtitles
import dev.raven.mobile.ui.res.settings_page_title_display
import dev.raven.mobile.ui.res.settings_page_title_watching
import dev.raven.mobile.ui.res.settings_page_title_notifications
import dev.raven.mobile.ui.res.settings_page_title_backup
import dev.raven.mobile.ui.res.settings_page_title_family
import dev.raven.mobile.ui.res.settings_page_title_remote
import dev.raven.mobile.ui.res.settings_page_title_updates
import dev.raven.mobile.ui.res.settings_page_title_plugins

/** Settings subpages, opened from the Settings tab ([SettingsPageRoute.page]). */
enum class SettingsPage(val title: org.jetbrains.compose.resources.StringResource) {
    SOUND(Res.string.settings_page_title_sound),
    EQUIPMENT(Res.string.settings_page_title_equipment),
    ADVANCED(Res.string.settings_page_title_advanced),
    SUBTITLES(Res.string.settings_page_title_subtitles),
    DISPLAY(Res.string.settings_page_title_display),
    WATCHING(Res.string.settings_page_title_watching),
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
    // Admins: a Companion update waiting for a server restart shows at the very top.
    val companionUpdates by c.companionUpdates.collectAsState()
    LaunchedEffect(Unit) { c.askWhatIsUnknown() }
    LaunchedEffect(account?.isAdmin, companion) { c.refreshCompanionUpdates() }
    val easy = LocalDisplayPrefs.current.easyMode
    // Two-pane Settings (wide windows) shows the page beside the list instead.
    val pane = LocalSettingsPane.current
    var restoringMarks by remember { mutableStateOf(false) }
    if (restoringMarks) RestoreMarksDialog(c) { restoringMarks = false }
    fun open(page: SettingsPage) = pane?.invoke(page) ?: actions.nav.navigate(SettingsPageRoute(page.name))
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialQuery) }
    val groupAccount = stringResource(Res.string.settings_screen_group_account)
    val groupWatching = stringResource(Res.string.settings_screen_group_watching)
    val groupTools = stringResource(Res.string.settings_screen_group_tools)
    val groupAbout = stringResource(Res.string.settings_screen_group_about)

    val say = dev.raven.android.words.rememberWritten(dev.raven.core.settings.SettingsSearch.allWords)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
        item { Text(stringResource(Res.string.settings_screen_title), style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        // Any setting by name or the words around it (core SettingsSearch); the groups below while nothing's typed.
        item {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SearchField(query, { query = it }, focus, loading = false, onSubmit = {}, placeholder = stringResource(Res.string.settings_screen_search), clearLabel = stringResource(Res.string.settings_screen_clear_search))
            }
        }
        if (query.isNotBlank()) {
            val found = dev.raven.core.settings.SettingsSearch.find(query, tv = false, admin = account?.isAdmin == true, say = say)
                .filter { it.place != dev.raven.core.settings.SettingsPlace.MARKS || companion?.features?.contains(dev.raven.core.diagnostics.MarksCopies.FEATURE) == true }
            if (found.isEmpty()) item { Text(stringResource(Res.string.settings_screen_no_match, query), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
            found.forEach { e -> item(key = "found/${e.place}/${e.title.key}") { Link(e.title.text(), e.place.path.text()) { if (e.place == dev.raven.core.settings.SettingsPlace.MARKS) restoringMarks = true else openPlace(actions, e.place, ::open) } } }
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
                colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                headlineContent = { Text(actions.server.serverUrl ?: stringResource(Res.string.settings_screen_not_signed_in)) },
                supportingContent = { Text(stringResource(Res.string.settings_screen_server)) },
                trailingContent = {
                    // Easy mode asks first.
                    var asking by remember { mutableStateOf(false) }
                    PillButton(stringResource(Res.string.settings_screen_sign_out), null, primary = false, onClick = { if (easy) asking = true else c.childTime.leave { scope.launch { c.signOut(); onSignedOut() } } })
                    if (asking) RavenDialog(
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
        item { Link(stringResource(Res.string.catalogs_title), "OPDS · CLU") { actions.nav.navigate(CatalogsRoute) } }
        item { if (partnersAvailable(actions)) Link(stringResource(Res.string.settings_screen_watch_groups), null) { actions.nav.navigate(WatchPartnersRoute) } }

        group(groupTools)
        item { Link(stringResource(Res.string.settings_screen_checkup), stringResource(Res.string.settings_screen_checkup_detail)) { actions.nav.navigate(CheckupRoute) } }
        // The PC: every key the pages and the player answer (F1 or ? opens it too).
        if (c.platform.appKind == "desktop") item { Link(stringResource(Res.string.settings_screen_keyboard_shortcuts), null) { PageKeys.listShowing.value = true } }
        item { SpeedCheckRow(actions) }
        if (actions.container.canTimeWatched()) item { WatchTimingRow(actions) }
        item { Link(stringResource(Res.string.settings_screen_query_analyzer), stringResource(Res.string.settings_screen_query_analyzer_detail)) { actions.nav.navigate(QueryAnalyzerRoute) } }
        item { SendReportRow(c) }
        if (companion?.features?.contains(dev.raven.core.diagnostics.WatchLog.FEATURE) == true) item { WatchLogRow(c) }
        if (companion?.features?.contains(dev.raven.core.diagnostics.MarksCopies.FEATURE) == true) item { RestoreMarksRow(c) }
        item { LastCrashRow(actions) }
        if (account?.isAdmin == true) {
            item { Link(stringResource(Res.string.settings_screen_household_devices), null) { actions.nav.navigate(HouseholdDevicesRoute) } }
            if (companion?.features?.contains(dev.raven.core.diagnostics.ProblemReport.FEATURE) == true) item { ReportsLink(actions) }
            if (companion?.features?.contains(dev.raven.core.playlists.WatchOrderAdmin.FEATURE) == true) item {
                Link(stringResource(Res.string.orders_title), stringResource(Res.string.orders_settings_detail)) { actions.nav.navigate(WatchOrderSettingsRoute) }
            }
            item { Link(stringResource(Res.string.settings_screen_library_health), stringResource(Res.string.settings_screen_library_health_detail)) { actions.nav.navigate(LibraryHealthRoute) } }
            if (companion?.features?.contains(dev.raven.core.admin.ImageGuide.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_images_overview), null) { actions.nav.navigate(ImagesOverviewRoute) }
            }
            if (companion?.features?.contains(dev.raven.core.stats.ServerStats.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_server_stats), stringResource(Res.string.settings_screen_server_stats_detail)) { actions.nav.navigate(ServerStatsRoute) }
            }
            if (companion?.features?.contains(dev.raven.core.admin.OffsiteStatus.FEATURE) == true) item {
                Link(stringResource(Res.string.offsite_title), offsiteDetail(actions)) { actions.nav.navigate(OffsiteRoute) }
            }
            if (companion?.features?.contains(dev.raven.core.admin.SpaceOverview.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_free_space), stringResource(Res.string.settings_screen_free_space_detail)) { actions.nav.navigate(FreeSpaceRoute) }
            }
            if (companion?.features?.contains(dev.raven.core.companion.SkipMarks.FEATURE) == true) item {
                Link(stringResource(Res.string.settings_screen_skip_marks), stringResource(Res.string.settings_screen_skip_marks_detail)) { actions.nav.navigate(SkipMarksRoute) }
            }
            item { Link(stringResource(Res.string.tasks_title), stringResource(Res.string.settings_screen_tasks_detail)) { actions.nav.navigate(ScheduledTasksRoute) } }
            item { Link(stringResource(Res.string.settings_screen_manage_server), stringResource(Res.string.settings_screen_manage_server_detail)) { actions.nav.navigate(ServerAdminRoute) } }
        }

        group(groupAbout)
        item { Link(stringResource(Res.string.settings_screen_updates), "Raven ${c.updater.versionName}") { open(SettingsPage.UPDATES) } }
        item { Link(stringResource(Res.string.settings_screen_plugins), null) { open(SettingsPage.PLUGINS) } }
        item { Link(stringResource(Res.string.settings_screen_licences), null) { actions.nav.navigate(LicensesRoute) } }
        // Where the app keeps its own log (the desktop): for a bug report after a crash.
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
private fun AppLogRows(log: dev.raven.android.AppLog) {
    val platform = dev.raven.mobile.platform.rememberPlatformActions()
    val couldNotOpen = stringResource(Res.string.settings_screen_could_not_open, log.folder)
    androidx.compose.foundation.layout.Column {
        Link(stringResource(Res.string.settings_screen_open_log_folder), log.folder) { if (!log.openFolder()) platform.toast(couldNotOpen) }
        Link(stringResource(Res.string.settings_screen_copy_log), stringResource(Res.string.settings_screen_copy_log_detail)) { platform.copy(log.text(), "Raven log") }
    }
}

/** Opens the page a found setting lives on. */
internal fun openPlace(actions: AppActions, place: dev.raven.core.settings.SettingsPlace, page: (SettingsPage) -> Unit) {
    when (place) {
        dev.raven.core.settings.SettingsPlace.SOUND -> page(SettingsPage.SOUND)
        dev.raven.core.settings.SettingsPlace.SOUND_EQUIPMENT -> page(SettingsPage.EQUIPMENT)
        dev.raven.core.settings.SettingsPlace.SOUND_ADVANCED -> page(SettingsPage.ADVANCED)
        dev.raven.core.settings.SettingsPlace.SUBTITLES -> page(SettingsPage.SUBTITLES)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE -> CustomizeAsk.open(actions, CustomizePlace.MAIN)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_STYLE -> CustomizeAsk.open(actions, CustomizePlace.STYLE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_COLORS -> CustomizeAsk.open(actions, CustomizePlace.COLORS)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_GUIDE -> CustomizeAsk.open(actions, CustomizePlace.GUIDE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_ROWS_FINE -> CustomizeAsk.open(actions, CustomizePlace.ROWS_FINE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_INFORMATION_FINE -> CustomizeAsk.open(actions, CustomizePlace.INFORMATION_FINE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_ATMOSPHERE -> CustomizeAsk.open(actions, CustomizePlace.ATMOSPHERE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES -> CustomizeAsk.openTitle(actions, CustomizePlace.TITLE)
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES_PARTS -> CustomizeAsk.openTitle(actions, CustomizePlace.TITLE_FINE)
        dev.raven.core.settings.SettingsPlace.WATCHING, dev.raven.core.settings.SettingsPlace.BEFORE_IT_PLAYS -> page(SettingsPage.WATCHING)
        dev.raven.core.settings.SettingsPlace.NOTIFICATIONS -> page(SettingsPage.NOTIFICATIONS)
        dev.raven.core.settings.SettingsPlace.BACKUP -> page(SettingsPage.BACKUP)
        dev.raven.core.settings.SettingsPlace.SETUP -> actions.container.setup.rerun()
        dev.raven.core.settings.SettingsPlace.CHECKUP -> actions.nav.navigate(CheckupRoute)
        dev.raven.core.settings.SettingsPlace.DEVICE_PLAYS -> actions.nav.navigate(DevicePlaysRoute)
        dev.raven.core.settings.SettingsPlace.REMOTE -> page(SettingsPage.REMOTE)
        dev.raven.core.settings.SettingsPlace.UPDATES -> page(SettingsPage.UPDATES)
        dev.raven.core.settings.SettingsPlace.PLUGINS -> page(SettingsPage.PLUGINS)
        dev.raven.core.settings.SettingsPlace.PROFILES -> actions.nav.navigate(ProfilesRoute)
        dev.raven.core.settings.SettingsPlace.FAMILY -> page(SettingsPage.FAMILY)
        dev.raven.core.settings.SettingsPlace.SERVERS -> actions.nav.navigate(ServerAddressesRoute)
        dev.raven.core.settings.SettingsPlace.STATS -> actions.nav.navigate(StatsRoute)
        dev.raven.core.settings.SettingsPlace.TRIPS -> actions.nav.navigate(TripsRoute)
        dev.raven.core.settings.SettingsPlace.WATCHLISTS -> actions.nav.navigate(WatchlistsRoute)
        dev.raven.core.settings.SettingsPlace.DIARY -> actions.nav.navigate(DiaryRoute)
        dev.raven.core.settings.SettingsPlace.PARTNERS -> actions.nav.navigate(WatchPartnersRoute)
        dev.raven.core.settings.SettingsPlace.CATALOGS -> actions.nav.navigate(CatalogsRoute)
        dev.raven.core.settings.SettingsPlace.GUIDE -> actions.nav.navigate(GuideRoute)
        dev.raven.core.settings.SettingsPlace.OVERVIEW -> actions.nav.navigate(PlaybackOverviewRoute)
        dev.raven.core.settings.SettingsPlace.PHONE_CHECK -> actions.nav.navigate(PhoneCheckRoute())
        dev.raven.core.settings.SettingsPlace.QUERY_ANALYZER -> actions.nav.navigate(QueryAnalyzerRoute)
        dev.raven.core.settings.SettingsPlace.HOUSEHOLD -> actions.nav.navigate(HouseholdDevicesRoute)
        dev.raven.core.settings.SettingsPlace.WATCH_ORDERS -> actions.nav.navigate(WatchOrderSettingsRoute)
        dev.raven.core.settings.SettingsPlace.HEALTH -> actions.nav.navigate(LibraryHealthRoute)
        dev.raven.core.settings.SettingsPlace.IMAGES -> actions.nav.navigate(ImagesOverviewRoute)
        dev.raven.core.settings.SettingsPlace.SERVER_STATS -> actions.nav.navigate(ServerStatsRoute)
        dev.raven.core.settings.SettingsPlace.OFFSITE -> actions.nav.navigate(OffsiteRoute)
        dev.raven.core.settings.SettingsPlace.SPACE -> actions.nav.navigate(FreeSpaceRoute)
        dev.raven.core.settings.SettingsPlace.SCHEDULED_TASKS -> actions.nav.navigate(ScheduledTasksRoute)
        dev.raven.core.settings.SettingsPlace.COMING_UP -> actions.nav.navigate(ComingUpRoute)
        dev.raven.core.settings.SettingsPlace.SKIP_MARKS -> actions.nav.navigate(SkipMarksRoute)
        dev.raven.core.settings.SettingsPlace.MANAGE_SERVER -> actions.nav.navigate(ServerAdminRoute)
        dev.raven.core.settings.SettingsPlace.LICENCES -> actions.nav.navigate(LicensesRoute)
        // A dialog, which the Settings page itself opens.
        dev.raven.core.settings.SettingsPlace.MARKS -> Unit
        // The phone's Display page holds what the TV splits into several.
        else -> page(SettingsPage.DISPLAY)
    }
}
