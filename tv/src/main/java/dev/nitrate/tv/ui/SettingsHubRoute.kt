package dev.nitrate.tv.ui

import androidx.compose.foundation.layout.fillMaxWidth
import dev.nitrate.android.sendPlaybackReport
import dev.nitrate.android.playbackReport
import kotlinx.coroutines.flow.map
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.rememberCoroutineScope
import dev.nitrate.tv.ui.admin.ServerAdminScreen
import dev.nitrate.tv.ui.admin.ManageItemScreen
import dev.nitrate.tv.ui.pages.rememberCustomPages
import dev.nitrate.tv.ui.pages.PagesScreen
import dev.nitrate.tv.ui.pages.DisplaySettingsScreen
import dev.nitrate.tv.ui.pages.CustomPageScreen
import dev.nitrate.tv.ui.theme.NitrateTheme
import dev.nitrate.tv.ui.components.ProvideDisplayPrefs
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.nitrate.android.AppContainer
import dev.nitrate.core.model.SessionState
import dev.nitrate.tv.ui.home.OfflineScreen
import dev.nitrate.tv.ui.connect.ConnectScreen
import dev.nitrate.tv.ui.details.DetailsScreen
import androidx.navigation.NavController
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.ItemKind
import dev.nitrate.tv.ui.home.HomeScreen
import dev.nitrate.tv.ui.settings.AudioChannelTestScreen
import dev.nitrate.tv.ui.settings.PluginsScreen
import dev.nitrate.tv.plugins.core.PlaybackGateDialog
import dev.nitrate.tv.plugins.core.PluginContext
import dev.nitrate.tv.plugins.writing.TV_PLUGIN_UI
import dev.nitrate.tv.plugins.core.PlayerPanel
import dev.nitrate.tv.plugins.core.ScreenPlugin
import dev.nitrate.tv.plugins.core.rememberPlaybackGate
import androidx.compose.runtime.collectAsState
import dev.nitrate.tv.ui.settings.PlaybackSettingsScreen
import dev.nitrate.tv.ui.settings.PlaybackTestScreen
import dev.nitrate.tv.ui.library.LibraryScreen
import dev.nitrate.tv.ui.playlist.PlaylistScreen
import dev.nitrate.tv.ui.login.LoginScreen
import dev.nitrate.tv.ui.player.PlayerScreen
import kotlinx.serialization.Serializable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.tv.R

/** Settings → the hub: the settings in groups, the search box, and signing out (easy mode asks first). */
@Composable
internal fun TvSettingsHub(container: AppContainer, nav: androidx.navigation.NavHostController, scope: kotlinx.coroutines.CoroutineScope) {
    val account by container.account.collectAsState()
    val companion by container.companion.collectAsState()
    // Admins: a Companion update waiting for a server restart shows at the very top.
    val companionUpdates by container.companionUpdates.collectAsState()
    androidx.compose.runtime.LaunchedEffect(account?.isAdmin, companion) { container.refreshCompanionUpdates() }
    val enabledIds by container.plugins.enabledIds.collectAsState(emptySet())
    val enabledPlugins = TV_PLUGIN_UI.filter { it.pluginId in enabledIds }
    // Watch partners: the server's Companion plugin has them and the plugin is on.
    val partnersOn = companion?.features?.contains(dev.nitrate.core.partners.WatchPartners.FEATURE) == true &&
        dev.nitrate.core.partners.WatchPartnersPlugin.ID in enabledIds
        val easy = dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode
        var askSignOut by remember { mutableStateOf(false) }
        // On a child's profile, the parent PIN first.
        val signOut: () -> Unit = { container.childTime.leave {
            scope.launch {
                container.signOut()
                val next: Any = if (container.server.savedAccounts().isNotEmpty()) ProfilesRoute else ConnectRoute
                nav.navigate(next) { popUpTo(0) { inclusive = true } }
            }
        } }
        var reportMessage by remember { mutableStateOf<String?>(null) }
        val context = LocalContext.current
        // The Checkup's count, from what's kept here (no server question for it).
        val checkupDue by androidx.compose.runtime.produceState<Int?>(null) {
            value = runCatching { dev.nitrate.core.setup.Checkup.dueCount(dev.nitrate.core.setup.Checkup.items(container.checkupFacts(tv = true, askClips = false))) }.getOrNull()
        }
        // Only after Nitrate closed on an error: what went wrong (kept on this TV), to save in the server's logs.
        var crashKept by remember { mutableStateOf(container.lastCrash() != null) }
        // Send a report: the panel gathers it, says what's sent and gives the number.
        var reporting by remember { mutableStateOf(false) }
        var reportingCrash by remember { mutableStateOf(false) }
        if (reporting) dev.nitrate.tv.ui.settings.SendReportPanel(container, crash = reportingCrash, onDismiss = { reporting = false; crashKept = container.lastCrash() != null })
        dev.nitrate.tv.ui.settings.SettingsHubScreen(
            listOfNotNull(
                companionUpdates?.takeIf { it.restartNeeded }?.let { u ->
                    dev.nitrate.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_server_update_waiting), listOf(
                        dev.nitrate.tv.ui.settings.SettingsLink("Nitrate Companion ${u.waiting}", u.summary) { nav.navigate(UpdatesRoute) },
                    ))
                },
                dev.nitrate.tv.ui.settings.SettingsSection(null, listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_picture_sound), stringResource(R.string.settings_hub_picture_sound_detail)) { nav.navigate(SettingsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_subtitles), stringResource(R.string.settings_hub_subtitles_detail)) { nav.navigate(SubtitleSettingsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_display), stringResource(R.string.settings_hub_display_detail)) { nav.navigate(DisplaySettingsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_while_watching), stringResource(R.string.settings_hub_while_watching_detail)) { nav.navigate(WhileWatchingRoute) },
                )),
                dev.nitrate.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_account_servers), listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_switch_user), stringResource(R.string.settings_hub_switch_user_detail)) { nav.navigate(ProfilesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_family), stringResource(R.string.settings_hub_family_detail)) { nav.navigate(FamilyRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_servers), stringResource(R.string.settings_hub_servers_detail)) { nav.navigate(ServerAddressesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_server_settings), stringResource(R.string.settings_hub_server_settings_detail)) { nav.navigate(ServerSettingsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_display_profile)) { nav.navigate(DisplayProfilesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_device_backup)) { nav.navigate(DeviceBackupRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_setup_again)) { container.setup.rerun() },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_sign_out), container.server.serverUrl) { if (easy) askSignOut = true else signOut() },
                )),
                dev.nitrate.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_your_watching), listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_comic_catalogs), "OPDS · CLU") { nav.navigate(CatalogsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_your_year)) { nav.navigate(StatsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_trips)) { nav.navigate(TripsRoute) },
                ) + (if (companion?.features?.contains(dev.nitrate.core.diary.Diary.FEATURE) == true) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_diary)) { nav.navigate(DiaryRoute) },
                ) else emptyList()) + (if (partnersOn) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_watch_groups)) { nav.navigate(WatchPartnersRoute) },
                ) else emptyList()) +
                    enabledPlugins.filterIsInstance<ScreenPlugin>().map { p -> dev.nitrate.tv.ui.settings.SettingsLink(p.screenLabel) { nav.navigate(PluginScreenRoute(p.pluginId)) } }),
                dev.nitrate.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_tools), listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_checkup), checkupDue?.let { if (it == 0) stringResource(R.string.settings_hub_checkup_up_to_date) else stringResource(R.string.settings_hub_checkup_to_run, it) } ?: stringResource(R.string.settings_hub_checkup_detail)) { nav.navigate(CheckupRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_device_plays), stringResource(R.string.settings_hub_device_plays_detail)) { nav.navigate(DevicePlaysRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_guide), stringResource(R.string.settings_hub_guide_detail)) { nav.navigate(GuideRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_advanced_playback), stringResource(R.string.settings_hub_advanced_playback_detail)) { nav.navigate(AdvancedPlaybackRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_playback_test)) { nav.navigate(PlaybackTestRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_audio_test)) { nav.navigate(AudioChannelTestRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_tv_check), stringResource(R.string.settings_hub_tv_check_detail)) { nav.navigate(TvCheckRoute()) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_sound_timing), stringResource(R.string.settings_hub_sound_timing_detail)) { nav.navigate(SoundTimingRoute()) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_playback_overview)) { nav.navigate(PlaybackOverviewRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_speed_check), stringResource(R.string.settings_hub_speed_check_detail)) { nav.navigate(SpeedCheckRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_query_analyzer)) { nav.navigate(QueryAnalyzerRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_device_report), stringResource(R.string.settings_hub_device_report_detail)) {
                        reportMessage = context.getString(R.string.settings_hub_sending)
                        scope.launch {
                            reportMessage = container.sendPlaybackReport().fold(
                                { name -> context.getString(R.string.settings_hub_report_saved, name) },
                                { e -> context.getString(R.string.settings_hub_report_failed, (e.message ?: e::class.simpleName).toString()) },
                            )
                        }
                    },
                ) + (if (crashKept) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_crash), stringResource(R.string.settings_hub_crash_detail)) { reporting = true; reportingCrash = true },
                ) else emptyList()) + (if (account?.isAdmin == true) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_household)) { nav.navigate(HouseholdDevicesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_library_health), stringResource(R.string.settings_hub_library_health_detail)) { nav.navigate(LibraryHealthRoute) },
                ) + (if (companion?.features?.contains(dev.nitrate.core.admin.ImageGuide.FEATURE) == true) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_images_overview)) { nav.navigate(ImagesOverviewRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.nitrate.core.companion.SkipMarks.FEATURE) == true) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_skip_marks), stringResource(R.string.settings_hub_skip_marks_detail)) { nav.navigate(SkipMarksRoute) },
                ) else emptyList()) + (if (companion?.features?.contains(dev.nitrate.core.playback.HouseholdLines.FEATURE) == true) listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_ways), stringResource(R.string.settings_hub_ways_detail)) { nav.navigate(WaysOfWatchingRoute) },
                ) else emptyList()) + listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_manage_server), stringResource(R.string.settings_hub_manage_server_detail)) { nav.navigate(ServerAdminRoute) },
                ) else emptyList())),
                dev.nitrate.tv.ui.settings.SettingsSection(stringResource(R.string.settings_hub_about), listOf(
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_updates), "Nitrate ${container.updater.versionName}") { nav.navigate(UpdatesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_plugins)) { nav.navigate(PluginsRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_licences)) { nav.navigate(LicensesRoute) },
                    dev.nitrate.tv.ui.settings.SettingsLink(stringResource(R.string.settings_hub_crash_detail), stringResource(R.string.settings_hub_report_detail)) { reporting = true; reportingCrash = false },
                )),
            ),
            message = reportMessage,
            admin = account?.isAdmin == true,
            onFound = { place ->
                when (place) {
                    dev.nitrate.core.settings.SettingsPlace.SOUND -> nav.navigate(SettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.SOUND_ADVANCED -> nav.navigate(AdvancedPlaybackRoute)
                    dev.nitrate.core.settings.SettingsPlace.SUBTITLES -> nav.navigate(SubtitleSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY, dev.nitrate.core.settings.SettingsPlace.DISPLAY_LAYOUT -> nav.navigate(DisplaySettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY_SHOWN -> nav.navigate(ShownSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY_DETAILS -> nav.navigate(DetailsSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY_EFFECTS -> nav.navigate(EffectsSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY_PAGES -> nav.navigate(PageSetupRoute)
                    dev.nitrate.core.settings.SettingsPlace.MENU_STOPS -> nav.navigate(MenuStopsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DISPLAY_PROFILE -> nav.navigate(DisplayProfilesRoute)
                    dev.nitrate.core.settings.SettingsPlace.WATCHING -> nav.navigate(WhileWatchingRoute)
                    dev.nitrate.core.settings.SettingsPlace.BEFORE_IT_PLAYS -> nav.navigate(PrerollSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.PROFILES -> nav.navigate(ProfilesRoute)
                    dev.nitrate.core.settings.SettingsPlace.FAMILY -> nav.navigate(FamilyRoute)
                    dev.nitrate.core.settings.SettingsPlace.SERVERS -> nav.navigate(ServerAddressesRoute)
                    dev.nitrate.core.settings.SettingsPlace.SERVER_SETTINGS -> nav.navigate(ServerSettingsRoute)
                    dev.nitrate.core.settings.SettingsPlace.BACKUP -> nav.navigate(DeviceBackupRoute)
                    dev.nitrate.core.settings.SettingsPlace.SETUP -> container.setup.rerun()
                    dev.nitrate.core.settings.SettingsPlace.CHECKUP -> nav.navigate(CheckupRoute)
                    dev.nitrate.core.settings.SettingsPlace.DEVICE_PLAYS -> nav.navigate(DevicePlaysRoute)
                    dev.nitrate.core.settings.SettingsPlace.STATS -> nav.navigate(StatsRoute)
                    dev.nitrate.core.settings.SettingsPlace.TRIPS -> nav.navigate(TripsRoute)
                    dev.nitrate.core.settings.SettingsPlace.DIARY -> nav.navigate(DiaryRoute)
                    dev.nitrate.core.settings.SettingsPlace.PARTNERS -> nav.navigate(WatchPartnersRoute)
                    dev.nitrate.core.settings.SettingsPlace.CATALOGS -> nav.navigate(CatalogsRoute)
                    dev.nitrate.core.settings.SettingsPlace.GUIDE -> nav.navigate(GuideRoute)
                    dev.nitrate.core.settings.SettingsPlace.PLAYBACK_TEST -> nav.navigate(PlaybackTestRoute)
                    dev.nitrate.core.settings.SettingsPlace.AUDIO_TEST -> nav.navigate(AudioChannelTestRoute)
                    dev.nitrate.core.settings.SettingsPlace.TV_CHECK -> nav.navigate(TvCheckRoute())
                    dev.nitrate.core.settings.SettingsPlace.SOUND_TIMING -> nav.navigate(SoundTimingRoute())
                    dev.nitrate.core.settings.SettingsPlace.OVERVIEW -> nav.navigate(PlaybackOverviewRoute)
                    dev.nitrate.core.settings.SettingsPlace.SPEED_CHECK -> nav.navigate(SpeedCheckRoute)
                    dev.nitrate.core.settings.SettingsPlace.QUERY_ANALYZER -> nav.navigate(QueryAnalyzerRoute)
                    dev.nitrate.core.settings.SettingsPlace.HOUSEHOLD -> nav.navigate(HouseholdDevicesRoute)
                    dev.nitrate.core.settings.SettingsPlace.HEALTH -> nav.navigate(LibraryHealthRoute)
                    dev.nitrate.core.settings.SettingsPlace.IMAGES -> nav.navigate(ImagesOverviewRoute)
                    dev.nitrate.core.settings.SettingsPlace.SKIP_MARKS -> nav.navigate(SkipMarksRoute)
                    dev.nitrate.core.settings.SettingsPlace.WAYS -> nav.navigate(WaysOfWatchingRoute)
                    dev.nitrate.core.settings.SettingsPlace.MANAGE_SERVER -> nav.navigate(ServerAdminRoute)
                    dev.nitrate.core.settings.SettingsPlace.UPDATES -> nav.navigate(UpdatesRoute)
                    dev.nitrate.core.settings.SettingsPlace.PLUGINS -> nav.navigate(PluginsRoute)
                    dev.nitrate.core.settings.SettingsPlace.LICENCES -> nav.navigate(LicensesRoute)
                    // Phone only.
                    dev.nitrate.core.settings.SettingsPlace.NOTIFICATIONS, dev.nitrate.core.settings.SettingsPlace.REMOTE, dev.nitrate.core.settings.SettingsPlace.PHONE_CHECK -> Unit
                }
            },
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
                    androidx.tv.material3.Button(onClick = { askSignOut = false }, modifier = Modifier.focusRequester(yes)) { Text(stringResource(R.string.cancel)) }
                    androidx.tv.material3.OutlinedButton(onClick = { askSignOut = false; signOut() }) { Text(stringResource(R.string.settings_hub_sign_out)) }
                }
            }
            LaunchedEffect(Unit) { runCatching { yes.requestFocus() } }
        }
}
