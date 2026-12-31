package dev.raven.tv.ui

import dev.raven.android.words.said
import dev.raven.android.words.text
import androidx.compose.foundation.layout.fillMaxWidth
import dev.raven.android.playbackReport
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.rememberCoroutineScope
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.admin.ServerAdminScreen
import dev.raven.tv.ui.admin.ManageItemScreen
import dev.raven.tv.ui.pages.rememberCustomPages
import dev.raven.tv.ui.pages.PagesScreen
import dev.raven.tv.ui.pages.DisplaySettingsScreen
import dev.raven.tv.ui.pages.CustomPageScreen
import dev.raven.tv.ui.theme.RavenTheme
import dev.raven.tv.ui.components.ProvideDisplayPrefs
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.AppContainer
import dev.raven.core.model.SessionState
import dev.raven.tv.ui.home.OfflineScreen
import dev.raven.tv.ui.connect.ConnectScreen
import dev.raven.tv.ui.details.DetailsScreen
import androidx.navigation.NavController
import dev.raven.core.model.MediaItem
import dev.raven.core.model.ItemKind
import dev.raven.tv.ui.home.HomeScreen
import dev.raven.tv.ui.settings.AudioChannelTestScreen
import dev.raven.tv.ui.settings.PluginsScreen
import dev.raven.tv.plugins.core.PlaybackGateDialog
import dev.raven.tv.plugins.core.PluginContext
import dev.raven.tv.plugins.writing.TV_PLUGIN_UI
import dev.raven.tv.plugins.core.PlayerPanel
import dev.raven.tv.plugins.core.ScreenPlugin
import dev.raven.tv.plugins.core.rememberPlaybackGate
import androidx.compose.runtime.collectAsState
import dev.raven.tv.ui.settings.PlaybackSettingsScreen
import dev.raven.tv.ui.settings.PlaybackTestScreen
import dev.raven.tv.ui.library.LibraryScreen
import dev.raven.tv.ui.playlist.PlaylistScreen
import dev.raven.tv.ui.login.LoginScreen
import dev.raven.tv.ui.player.PlayerScreen
import kotlinx.serialization.Serializable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.R

/** Settings → the hub: the settings in groups, the search box, and signing out (easy mode asks first). */
@Composable
internal fun TvSettingsHub(container: AppContainer, nav: androidx.navigation.NavHostController, scope: kotlinx.coroutines.CoroutineScope) {
    val account by container.account.collectAsState()
    val companion by container.companion.collectAsState()
    // Admins: a Companion update waiting for a server restart shows at the very top.
    val companionUpdates by container.companionUpdates.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { container.askWhatIsUnknown() }
    androidx.compose.runtime.LaunchedEffect(account?.isAdmin, companion) { container.refreshCompanionUpdates() }
    val enabledIds by container.plugins.enabledIds.collectAsState(emptySet())
    val enabledPlugins = TV_PLUGIN_UI.filter { it.pluginId in enabledIds }
    // Watch partners: the server's Companion plugin has them and the plugin is on.
    val partnersOn = companion?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) == true &&
        dev.raven.core.partners.WatchPartnersPlugin.ID in enabledIds
        val easy = dev.raven.tv.ui.components.LocalDisplayPrefs.current.easyMode
        val openSettings = dev.raven.tv.ui.pages.LocalOpenSettings.current
        var askSignOut by remember { mutableStateOf(false) }
        // On a child's profile, the parent PIN first.
        val signOut: () -> Unit = { container.childTime.leave {
            scope.launch {
                container.signOut()
                val next: Any = if (container.server.savedAccounts().isNotEmpty()) ProfilesRoute else ConnectRoute
                nav.navigate(next) { popUpTo(0) { inclusive = true } }
            }
        } }
        // The Checkup's count, from what's kept here (no server question for it).
        val checkupDue by androidx.compose.runtime.produceState<Int?>(null) {
            value = runCatching { dev.raven.core.setup.Checkup.dueCount(dev.raven.core.setup.Checkup.items(container.checkupFacts(tv = true, askClips = false))) }.getOrNull()
        }
        // Only after Raven closed on an error: what went wrong (kept on this TV), to save in the server's logs.
        var crashKept by remember { mutableStateOf(container.lastCrash() != null) }
        // Send a report: the panel gathers it, says what's sent and gives the number.
        var reporting by remember { mutableStateOf(false) }
        var reportingCrash by remember { mutableStateOf(false) }
        if (reporting) dev.raven.tv.ui.settings.SendReportPanel(container, crash = reportingCrash, onDismiss = { reporting = false; crashKept = container.lastCrash() != null })
        dev.raven.tv.ui.settings.SettingsHubScreen(
            listOfNotNull(
                companionUpdates?.takeIf { it.restartNeeded }?.let { u ->
                    dev.raven.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_server_update_waiting), listOf(
                        dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_companion_waiting, u.waiting.toString()), u.summary.text()) { nav.navigate(UpdatesRoute) },
                    ))
                },
                dev.raven.tv.ui.settings.SettingsSection(null, listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_picture_sound), stringResource(R.string.settings_hub_picture_sound_detail)) { nav.navigate(SettingsRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_subtitles), stringResource(R.string.settings_hub_subtitles_detail)) { nav.navigate(SubtitleSettingsRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_display), stringResource(R.string.settings_hub_display_detail)) { nav.navigate(DisplaySettingsRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_while_watching), stringResource(R.string.settings_hub_while_watching_detail)) { nav.navigate(WhileWatchingRoute) },
                )),
                dev.raven.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_account_servers), listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_switch_user), stringResource(R.string.settings_hub_switch_user_detail)) { nav.navigate(ProfilesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_family), stringResource(R.string.settings_hub_family_detail)) { nav.navigate(FamilyRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_servers), stringResource(R.string.settings_hub_servers_detail)) { nav.navigate(ServerAddressesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_server_settings), stringResource(R.string.settings_hub_server_settings_detail)) { nav.navigate(ServerSettingsRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_display_profile)) { nav.navigate(DisplayProfilesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_device_backup)) { nav.navigate(DeviceBackupRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_setup_again)) { container.setup.rerun() },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_sign_out), container.server.serverUrl) { if (easy) askSignOut = true else signOut() },
                )),
                dev.raven.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_your_watching), listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_comic_catalogs), "OPDS · CLU") { nav.navigate(CatalogsRoute) },
                ) + (if (partnersOn) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_watch_groups)) { nav.navigate(WatchPartnersRoute) },
                ) else emptyList()) +
                    enabledPlugins.filterIsInstance<ScreenPlugin>().map { p -> dev.raven.tv.ui.settings.SettingsLink(stringResource(p.screenLabel)) { nav.navigate(PluginScreenRoute(p.pluginId)) } }),
                dev.raven.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_tools), listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_checkup), checkupDue?.let { if (it == 0) stringResource(R.string.settings_hub_checkup_up_to_date) else stringResource(R.string.settings_hub_checkup_to_run, it) } ?: stringResource(R.string.settings_hub_checkup_detail)) { nav.navigate(CheckupRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_speed_check), stringResource(R.string.settings_hub_speed_check_detail)) { nav.navigate(SpeedCheckRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_query_analyzer)) { nav.navigate(QueryAnalyzerRoute) },
                    // Every report goes through one panel, which says what it sends (a crash line opens it too).
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.send_report_open), stringResource(R.string.settings_hub_report_detail)) { reporting = true; reportingCrash = false },
                ) + (if (companion?.features?.contains(dev.raven.core.diagnostics.MarksCopies.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.marks_title), stringResource(R.string.marks_detail)) { nav.navigate(RestoreMarksRoute) },
                ) else emptyList()) + (if (crashKept) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_crash), stringResource(R.string.settings_hub_crash_detail)) { reporting = true; reportingCrash = true },
                ) else emptyList()) + (if (account?.isAdmin == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_household)) { nav.navigate(HouseholdDevicesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_library_health), stringResource(R.string.settings_hub_library_health_detail)) { nav.navigate(LibraryHealthRoute) },
                ) + (if (companion?.features?.contains(dev.raven.core.playlists.WatchOrderAdmin.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.orders_title), stringResource(R.string.orders_settings_detail)) { nav.navigate(WatchOrderSettingsRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.raven.core.admin.ImageGuide.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_images_overview)) { nav.navigate(ImagesOverviewRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.raven.core.stats.ServerStats.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_server_stats), stringResource(R.string.settings_hub_server_stats_detail)) { nav.navigate(ServerStatsRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.raven.core.admin.SpaceOverview.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_free_space), stringResource(R.string.settings_hub_free_space_detail)) { nav.navigate(FreeSpaceRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.raven.core.companion.SkipMarks.FEATURE) == true) listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_skip_marks), stringResource(R.string.settings_hub_skip_marks_detail)) { nav.navigate(SkipMarksRoute) },
                ) else emptyList()) + listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.tasks_title), stringResource(R.string.settings_hub_tasks_detail)) { nav.navigate(ScheduledTasksRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_manage_server), stringResource(R.string.settings_hub_manage_server_detail)) { nav.navigate(ServerAdminRoute) },
                ) else emptyList())),
                dev.raven.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_about), listOf(
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_updates), "Raven ${container.updater.versionName}") { nav.navigate(UpdatesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_plugins)) { nav.navigate(PluginsRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_licences)) { nav.navigate(LicensesRoute) },
                    dev.raven.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_privacy)) { nav.navigate(PrivacyRoute) },
                )),
            ),
            admin = account?.isAdmin == true,
            onFound = { place -> openSettings?.invoke(place) },
        )
        // Easy mode asks first.
        if (askSignOut) androidx.compose.ui.window.Dialog(onDismissRequest = { askSignOut = false }) {
            val yes = remember { androidx.compose.ui.focus.FocusRequester() }
            Column(
                Modifier.width(520.dp).background(MaterialTheme.colorScheme.surface, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(28.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.settings_hub_sign_out_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.settings_hub_sign_out_body), style = MaterialTheme.typography.bodyLarge)
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    dev.raven.tv.ui.theme.Button(onClick = { askSignOut = false }, modifier = Modifier.focusRequester(yes)) { Text(stringResource(R.string.cancel)) }
                    dev.raven.tv.ui.theme.OutlinedButton(onClick = { askSignOut = false; signOut() }) { Text(stringResource(R.string.settings_hub_sign_out)) }
                }
            }
            TakeFocus(yes)
        }
}

/** Opens a place in Settings: where Settings search and the guide's cards lead. */
internal fun androidx.navigation.NavHostController.openSettingsPlace(place: dev.raven.core.settings.SettingsPlace, container: AppContainer) {
    val nav = this
    when (place) {
        dev.raven.core.settings.SettingsPlace.SOUND -> nav.navigate(SettingsRoute)
        dev.raven.core.settings.SettingsPlace.SOUND_EQUIPMENT -> nav.navigate(EquipmentRoute)
        dev.raven.core.settings.SettingsPlace.SOUND_ADVANCED -> nav.navigate(AdvancedPlaybackRoute)
        dev.raven.core.settings.SettingsPlace.SUBTITLES -> nav.navigate(SubtitleSettingsRoute)
        dev.raven.core.settings.SettingsPlace.DISPLAY -> nav.navigate(DisplaySettingsRoute)
        dev.raven.core.settings.SettingsPlace.DISPLAY_EFFECTS -> nav.navigate(EffectsSettingsRoute)
        dev.raven.core.settings.SettingsPlace.MENU_STOPS -> nav.navigate(MenuStopsRoute)
        dev.raven.core.settings.SettingsPlace.DISPLAY_PROFILE -> nav.navigate(DisplayProfilesRoute)
        dev.raven.core.settings.SettingsPlace.WATCHING -> nav.navigate(WhileWatchingRoute)
        dev.raven.core.settings.SettingsPlace.BEFORE_IT_PLAYS -> nav.navigate(PrerollSettingsRoute)
        dev.raven.core.settings.SettingsPlace.PROFILES -> nav.navigate(ProfilesRoute)
        dev.raven.core.settings.SettingsPlace.FAMILY -> nav.navigate(FamilyRoute)
        dev.raven.core.settings.SettingsPlace.SERVERS -> nav.navigate(ServerAddressesRoute)
        dev.raven.core.settings.SettingsPlace.SERVER_SETTINGS -> nav.navigate(ServerSettingsRoute)
        dev.raven.core.settings.SettingsPlace.BACKUP -> nav.navigate(DeviceBackupRoute)
        dev.raven.core.settings.SettingsPlace.SETUP -> container.setup.rerun()
        dev.raven.core.settings.SettingsPlace.CHECKUP -> nav.navigate(CheckupRoute)
        dev.raven.core.settings.SettingsPlace.DEVICE_PLAYS -> nav.navigate(DevicePlaysRoute)
        dev.raven.core.settings.SettingsPlace.STATS -> nav.navigate(StatsRoute)
        dev.raven.core.settings.SettingsPlace.TRIPS -> nav.navigate(TripsRoute)
        dev.raven.core.settings.SettingsPlace.WATCHLISTS -> nav.navigate(WatchlistsRoute)
        dev.raven.core.settings.SettingsPlace.DIARY -> nav.navigate(DiaryRoute)
        dev.raven.core.settings.SettingsPlace.PARTNERS -> nav.navigate(WatchPartnersRoute)
        dev.raven.core.settings.SettingsPlace.CATALOGS -> nav.navigate(CatalogsRoute)
        dev.raven.core.settings.SettingsPlace.GUIDE -> nav.navigate(GuideRoute)
        dev.raven.core.settings.SettingsPlace.PLAYBACK_TEST -> nav.navigate(PlaybackTestRoute)
        dev.raven.core.settings.SettingsPlace.AUDIO_TEST -> nav.navigate(AudioChannelTestRoute)
        dev.raven.core.settings.SettingsPlace.TV_CHECK -> nav.navigate(TvCheckRoute())
        dev.raven.core.settings.SettingsPlace.SOUND_TIMING -> nav.navigate(SoundTimingRoute())
        dev.raven.core.settings.SettingsPlace.OVERVIEW -> nav.navigate(PlaybackOverviewRoute)
        dev.raven.core.settings.SettingsPlace.SPEED_CHECK -> nav.navigate(SpeedCheckRoute)
        dev.raven.core.settings.SettingsPlace.MARKS -> nav.navigate(RestoreMarksRoute)
        dev.raven.core.settings.SettingsPlace.QUERY_ANALYZER -> nav.navigate(QueryAnalyzerRoute)
        dev.raven.core.settings.SettingsPlace.WATCH_ORDERS -> nav.navigate(WatchOrderSettingsRoute)
        dev.raven.core.settings.SettingsPlace.HOUSEHOLD -> nav.navigate(HouseholdDevicesRoute)
        dev.raven.core.settings.SettingsPlace.HEALTH -> nav.navigate(LibraryHealthRoute)
        dev.raven.core.settings.SettingsPlace.IMAGES -> nav.navigate(ImagesOverviewRoute)
        dev.raven.core.settings.SettingsPlace.SERVER_STATS -> nav.navigate(ServerStatsRoute)
        dev.raven.core.settings.SettingsPlace.SPACE -> nav.navigate(FreeSpaceRoute)
        dev.raven.core.settings.SettingsPlace.SCHEDULED_TASKS -> nav.navigate(ScheduledTasksRoute)
        dev.raven.core.settings.SettingsPlace.COMING_UP -> nav.navigate(ComingUpRoute)
        dev.raven.core.settings.SettingsPlace.SKIP_MARKS -> nav.navigate(SkipMarksRoute)
        dev.raven.core.settings.SettingsPlace.MANAGE_SERVER -> nav.navigate(ServerAdminRoute)
        dev.raven.core.settings.SettingsPlace.UPDATES -> nav.navigate(UpdatesRoute)
        dev.raven.core.settings.SettingsPlace.PLUGINS -> nav.navigate(PluginsRoute)
        dev.raven.core.settings.SettingsPlace.LICENCES -> nav.navigate(LicensesRoute)
        dev.raven.core.settings.SettingsPlace.PRIVACY -> nav.navigate(PrivacyRoute)
        // In Customize, which opens on its page (`CustomizeDoor`); the phone's own pages.
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_GUIDE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_STYLE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_STYLE_FINE,
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_LAYOUT, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_LAYOUT_FINE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_ROWS,
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_ROWS_FINE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_INFORMATION_FINE, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_ATMOSPHERE,
        dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES, dev.raven.core.settings.SettingsPlace.CUSTOMIZE_TITLES_PARTS -> Unit
        // Phone only.
        dev.raven.core.settings.SettingsPlace.NOTIFICATIONS, dev.raven.core.settings.SettingsPlace.REMOTE, dev.raven.core.settings.SettingsPlace.PHONE_CHECK, dev.raven.core.settings.SettingsPlace.OFFSITE -> Unit
    }
}
