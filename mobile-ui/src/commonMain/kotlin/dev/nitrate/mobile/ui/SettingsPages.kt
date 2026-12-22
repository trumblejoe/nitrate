package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_paper
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_paper_a4
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_paper_letter
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_scene_numbers
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_scene_numbers_note
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_continueds
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_pdf_continueds_note
import dev.nitrate.mobile.ui.res.settings_pages_details_layout
import dev.nitrate.mobile.ui.res.settings_pages_look
import dev.nitrate.mobile.ui.res.settings_pages_details_shown
import dev.nitrate.mobile.ui.res.settings_pages_look_your_own
import dev.nitrate.mobile.ui.res.settings_pages_look_top
import dev.nitrate.mobile.ui.res.settings_pages_look_title
import dev.nitrate.mobile.ui.res.settings_pages_look_play
import dev.nitrate.mobile.ui.res.settings_pages_row_titles
import dev.nitrate.mobile.ui.res.settings_pages_row_titles_detail
import dev.nitrate.mobile.ui.res.settings_pages_show_layout
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_in_bars
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_in_bars_note
import dev.nitrate.mobile.ui.res.settings_pages_home_opens
import dev.nitrate.mobile.ui.res.settings_pages_season_layout
import dev.nitrate.mobile.ui.res.settings_pages_theme
import dev.nitrate.mobile.ui.res.settings_pages_theme_detail
import dev.nitrate.mobile.ui.res.settings_theme_glass
import dev.nitrate.mobile.ui.res.settings_theme_marquee
import dev.nitrate.mobile.ui.res.settings_theme_archive
import dev.nitrate.mobile.ui.res.settings_theme_soft
import dev.nitrate.mobile.ui.res.settings_theme_editorial
import dev.nitrate.mobile.ui.res.settings_theme_paper
import dev.nitrate.mobile.ui.res.settings_theme_signal
import dev.nitrate.mobile.ui.res.settings_theme_drench
import dev.nitrate.mobile.ui.res.settings_theme_velvet
import dev.nitrate.mobile.ui.res.settings_theme_poster_board
import dev.nitrate.mobile.ui.res.subtitle_settings_smart_note
import dev.nitrate.mobile.ui.res.subtitle_speakers_hide
import dev.nitrate.mobile.ui.res.subtitle_speakers_show
import dev.nitrate.mobile.ui.res.subtitle_settings_speakers
import dev.nitrate.mobile.ui.res.subtitle_sounds_hide
import dev.nitrate.mobile.ui.res.subtitle_sounds_dim
import dev.nitrate.mobile.ui.res.subtitle_sounds_auto
import dev.nitrate.mobile.ui.res.subtitle_sounds_show
import dev.nitrate.mobile.ui.res.subtitle_settings_sounds
import dev.nitrate.mobile.ui.res.subtitle_font_typewriter
import dev.nitrate.mobile.ui.res.subtitle_font_condensed
import dev.nitrate.mobile.ui.res.subtitle_font_rounded
import dev.nitrate.mobile.ui.res.subtitle_font_technical
import dev.nitrate.mobile.ui.res.subtitle_font_period
import dev.nitrate.mobile.ui.res.subtitle_font_serif
import dev.nitrate.mobile.ui.res.subtitle_font_sans
import dev.nitrate.mobile.ui.res.subtitle_font_auto
import dev.nitrate.mobile.ui.res.subtitle_settings_font
import dev.nitrate.mobile.ui.res.subtitle_settings_look_note
import dev.nitrate.mobile.ui.res.subtitle_look_smart_mine
import dev.nitrate.mobile.ui.res.subtitle_look_mine
import dev.nitrate.mobile.ui.res.subtitle_look_file
import dev.nitrate.mobile.ui.res.subtitle_look_smart
import dev.nitrate.mobile.ui.res.subtitle_settings_look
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
import androidx.compose.foundation.border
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
import org.jetbrains.compose.resources.StringResource
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.settings_pages_accent_colour
import dev.nitrate.mobile.ui.res.settings_pages_advanced
import dev.nitrate.mobile.ui.res.settings_pages_advanced_detail
import dev.nitrate.mobile.ui.res.settings_pages_allow_direct_play
import dev.nitrate.mobile.ui.res.settings_pages_allow_direct_stream
import dev.nitrate.mobile.ui.res.settings_pages_another_server
import dev.nitrate.mobile.ui.res.settings_pages_audio_description
import dev.nitrate.mobile.ui.res.settings_pages_audio_sync
import dev.nitrate.mobile.ui.res.settings_pages_audio_sync_reset
import dev.nitrate.mobile.ui.res.settings_pages_auto_lower_quality
import dev.nitrate.mobile.ui.res.settings_pages_back
import dev.nitrate.mobile.ui.res.settings_pages_background_audio
import dev.nitrate.mobile.ui.res.settings_pages_backup_screenplays
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_typing_help
import dev.nitrate.mobile.ui.res.settings_pages_screenplay_typing_help_note
import dev.nitrate.mobile.ui.res.settings_pages_beta_note
import dev.nitrate.mobile.ui.res.settings_pages_beta_note_on_beta
import dev.nitrate.mobile.ui.res.settings_pages_beta_updates
import dev.nitrate.mobile.ui.res.settings_pages_card_titles
import dev.nitrate.mobile.ui.res.settings_pages_change_it
import dev.nitrate.mobile.ui.res.settings_pages_check_automatically
import dev.nitrate.mobile.ui.res.settings_pages_check_now
import dev.nitrate.mobile.ui.res.settings_pages_checking
import dev.nitrate.mobile.ui.res.settings_pages_combine_continue
import dev.nitrate.mobile.ui.res.settings_pages_combine_continue_detail
import dev.nitrate.mobile.ui.res.settings_pages_companion_title
import dev.nitrate.mobile.ui.res.settings_pages_companion_version
import dev.nitrate.mobile.ui.res.settings_pages_convert_profile7
import dev.nitrate.mobile.ui.res.settings_pages_convert_size
import dev.nitrate.mobile.ui.res.settings_pages_count_again
import dev.nitrate.mobile.ui.res.settings_pages_credit_scenes
import dev.nitrate.mobile.ui.res.settings_pages_deinterlace
import dev.nitrate.mobile.ui.res.settings_pages_formats_changed_only
import dev.nitrate.mobile.ui.res.settings_pages_formats_all_automatic
import dev.nitrate.mobile.ui.res.settings_pages_formats_all_automatic_go
import dev.nitrate.mobile.ui.res.settings_pages_formats_all_automatic_confirm
import dev.nitrate.mobile.ui.res.settings_pages_formats_all_automatic_detail
import dev.nitrate.mobile.ui.res.settings_pages_deinterlace_detail
import dev.nitrate.mobile.ui.res.settings_pages_details_pages
import dev.nitrate.mobile.ui.res.settings_pages_details_pages_own
import dev.nitrate.mobile.ui.res.settings_pages_device_does_not_report
import dev.nitrate.mobile.ui.res.settings_pages_device_supports
import dev.nitrate.mobile.ui.res.settings_pages_easy_mode
import dev.nitrate.mobile.ui.res.settings_pages_easy_mode_detail
import dev.nitrate.mobile.ui.res.settings_pages_episode_pictures
import dev.nitrate.mobile.ui.res.settings_pages_episode_pictures_detail
import dev.nitrate.mobile.ui.res.settings_pages_group_chat
import dev.nitrate.mobile.ui.res.settings_pages_group_chat_detail
import dev.nitrate.mobile.ui.res.settings_pages_hdmi_report
import dev.nitrate.mobile.ui.res.settings_pages_heading_all_devices
import dev.nitrate.mobile.ui.res.settings_pages_heading_audio
import dev.nitrate.mobile.ui.res.settings_pages_heading_burn_in
import dev.nitrate.mobile.ui.res.settings_pages_heading_formats
import dev.nitrate.mobile.ui.res.settings_pages_heading_picture
import dev.nitrate.mobile.ui.res.settings_pages_heading_player
import dev.nitrate.mobile.ui.res.settings_pages_heading_server_account
import dev.nitrate.mobile.ui.res.settings_pages_heading_streaming
import dev.nitrate.mobile.ui.res.settings_pages_heading_suggestions
import dev.nitrate.mobile.ui.res.settings_pages_heading_sync
import dev.nitrate.mobile.ui.res.settings_pages_heading_this_device
import dev.nitrate.mobile.ui.res.settings_pages_heading_troubleshooting
import dev.nitrate.mobile.ui.res.settings_pages_hide_spoilers
import dev.nitrate.mobile.ui.res.settings_pages_include_specials
import dev.nitrate.mobile.ui.res.settings_pages_install_automatically
import dev.nitrate.mobile.ui.res.settings_pages_install_note_asks_once
import dev.nitrate.mobile.ui.res.settings_pages_install_note_desktop
import dev.nitrate.mobile.ui.res.settings_pages_install_note_desktop_copy
import dev.nitrate.mobile.ui.res.settings_pages_install_note_quietly
import dev.nitrate.mobile.ui.res.settings_pages_keep_audio_in_sync
import dev.nitrate.mobile.ui.res.settings_pages_max_resolution
import dev.nitrate.mobile.ui.res.settings_pages_music_loudness
import dev.nitrate.mobile.ui.res.settings_pages_no_atmos
import dev.nitrate.mobile.ui.res.settings_pages_not_now
import dev.nitrate.mobile.ui.res.settings_pages_notify_blocked
import dev.nitrate.mobile.ui.res.settings_pages_notify_group_requests
import dev.nitrate.mobile.ui.res.settings_pages_notify_group_requests_detail
import dev.nitrate.mobile.ui.res.settings_pages_notify_invites
import dev.nitrate.mobile.ui.res.settings_pages_notify_invites_detail
import dev.nitrate.mobile.ui.res.settings_pages_notify_new_episodes
import dev.nitrate.mobile.ui.res.settings_pages_notify_new_episodes_detail
import dev.nitrate.mobile.ui.res.settings_pages_notify_new_seasons
import dev.nitrate.mobile.ui.res.settings_pages_notify_new_seasons_detail
import dev.nitrate.mobile.ui.res.settings_pages_notify_session_reminders
import dev.nitrate.mobile.ui.res.settings_pages_notify_session_reminders_detail
import dev.nitrate.mobile.ui.res.settings_pages_on_details_pages
import dev.nitrate.mobile.ui.res.settings_pages_open_channels
import dev.nitrate.mobile.ui.res.settings_pages_picture_in_picture
import dev.nitrate.mobile.ui.res.settings_pages_primary_server
import dev.nitrate.mobile.ui.res.settings_pages_progress_on_cards
import dev.nitrate.mobile.ui.res.settings_pages_quality_away
import dev.nitrate.mobile.ui.res.settings_pages_quality_away_detail
import dev.nitrate.mobile.ui.res.settings_pages_quality_home
import dev.nitrate.mobile.ui.res.settings_pages_quality_mobile
import dev.nitrate.mobile.ui.res.settings_pages_recap_detail
import dev.nitrate.mobile.ui.res.settings_pages_recap_playlists
import dev.nitrate.mobile.ui.res.settings_pages_recap_shows
import dev.nitrate.mobile.ui.res.settings_pages_receiver_brand
import dev.nitrate.mobile.ui.res.settings_pages_receiver_brand_automatic
import dev.nitrate.mobile.ui.res.settings_pages_receiver_brand_automatic_found
import dev.nitrate.mobile.ui.res.settings_pages_receiver_brand_found
import dev.nitrate.mobile.ui.res.settings_pages_receiver_brand_other
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_enter
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_none
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_not_set
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_on_network
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_searching
import dev.nitrate.mobile.ui.res.settings_pages_receiver_model_use
import dev.nitrate.mobile.ui.res.settings_pages_remote_device
import dev.nitrate.mobile.ui.res.settings_pages_remote_none
import dev.nitrate.mobile.ui.res.settings_pages_remote_none_detail
import dev.nitrate.mobile.ui.res.settings_pages_remote_playing
import dev.nitrate.mobile.ui.res.settings_pages_remote_searching
import dev.nitrate.mobile.ui.res.settings_pages_restart
import dev.nitrate.mobile.ui.res.settings_pages_restart_confirm_text
import dev.nitrate.mobile.ui.res.settings_pages_restart_confirm_title
import dev.nitrate.mobile.ui.res.settings_pages_restart_now
import dev.nitrate.mobile.ui.res.settings_pages_restart_playing
import dev.nitrate.mobile.ui.res.settings_pages_restart_server
import dev.nitrate.mobile.ui.res.settings_pages_restart_starts_version
import dev.nitrate.mobile.ui.res.settings_pages_restarting
import dev.nitrate.mobile.ui.res.settings_pages_show_missing_episodes
import dev.nitrate.mobile.ui.res.settings_pages_shown_age_rating
import dev.nitrate.mobile.ui.res.settings_pages_shown_age_rating_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_cast
import dev.nitrate.mobile.ui.res.settings_pages_shown_community_rating
import dev.nitrate.mobile.ui.res.settings_pages_shown_community_rating_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_critic_rating
import dev.nitrate.mobile.ui.res.settings_pages_shown_critic_rating_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_end_time
import dev.nitrate.mobile.ui.res.settings_pages_shown_end_time_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_genres
import dev.nitrate.mobile.ui.res.settings_pages_shown_genres_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_logos
import dev.nitrate.mobile.ui.res.settings_pages_shown_logos_detail
import dev.nitrate.mobile.ui.res.settings_pages_shown_overviews
import dev.nitrate.mobile.ui.res.settings_pages_shown_overviews_detail
import dev.nitrate.mobile.ui.res.settings_pages_shown_quality_labels
import dev.nitrate.mobile.ui.res.settings_pages_shown_quality_labels_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_runtime
import dev.nitrate.mobile.ui.res.settings_pages_shown_runtime_example
import dev.nitrate.mobile.ui.res.settings_pages_shown_similar
import dev.nitrate.mobile.ui.res.settings_pages_shown_taglines
import dev.nitrate.mobile.ui.res.settings_pages_shown_unwatched_counts
import dev.nitrate.mobile.ui.res.settings_pages_shown_unwatched_counts_detail
import dev.nitrate.mobile.ui.res.settings_pages_shown_watched_ticks
import dev.nitrate.mobile.ui.res.settings_pages_shown_watched_ticks_detail
import dev.nitrate.mobile.ui.res.settings_pages_shown_year
import dev.nitrate.mobile.ui.res.settings_pages_sound
import dev.nitrate.mobile.ui.res.settings_pages_spot_missing_episodes
import dev.nitrate.mobile.ui.res.settings_pages_still_watching
import dev.nitrate.mobile.ui.res.settings_pages_still_watching_detail
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_background
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_colour
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_edges
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_height
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_preview
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_size
import dev.nitrate.mobile.ui.res.settings_pages_subtitle_styled
import dev.nitrate.mobile.ui.res.settings_pages_swipe_controls
import dev.nitrate.mobile.ui.res.settings_pages_swipe_controls_detail
import dev.nitrate.mobile.ui.res.settings_pages_sync_scripts_with
import dev.nitrate.mobile.ui.res.settings_pages_theme_music
import dev.nitrate.mobile.ui.res.settings_pages_theme_videos
import dev.nitrate.mobile.ui.res.settings_pages_theme_videos_detail
import dev.nitrate.mobile.ui.res.settings_pages_title_themes
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_detail
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_home
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_collections
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_collections_detail
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_playlists
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_playlists_detail
import dev.nitrate.mobile.ui.res.settings_pages_title_themes_home_detail
import dev.nitrate.mobile.ui.res.settings_pages_three_d
import dev.nitrate.mobile.ui.res.settings_pages_tone_mapping
import dev.nitrate.mobile.ui.res.settings_pages_h264_profiles
import dev.nitrate.mobile.ui.res.settings_pages_true_black
import dev.nitrate.mobile.ui.res.settings_pages_unwatched_check
import dev.nitrate.mobile.ui.res.settings_pages_unwatched_check_previous
import dev.nitrate.mobile.ui.res.settings_pages_unwatched_check_season
import dev.nitrate.mobile.ui.res.settings_pages_unwatched_check_series
import dev.nitrate.mobile.ui.res.settings_pages_up_to_date
import dev.nitrate.mobile.ui.res.settings_pages_update_available
import dev.nitrate.mobile.ui.res.settings_pages_update_channel_beta
import dev.nitrate.mobile.ui.res.settings_pages_update_channel_stable
import dev.nitrate.mobile.ui.res.settings_pages_update_downloading
import dev.nitrate.mobile.ui.res.settings_pages_update_installing
import dev.nitrate.mobile.ui.res.settings_pages_update_local_build
import dev.nitrate.mobile.ui.res.settings_pages_warning
import dev.nitrate.mobile.ui.res.settings_pages_watch_groups
import dev.nitrate.mobile.ui.res.settings_pages_whats_shown
import org.jetbrains.compose.resources.stringResource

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
    val headingSuggestions = stringResource(Res.string.settings_pages_heading_suggestions)
    val headingAudio = stringResource(Res.string.settings_pages_heading_audio)
    val headingSync = stringResource(Res.string.settings_pages_heading_sync)
    val headingPlayer = stringResource(Res.string.settings_pages_heading_player)
    val headingStreaming = stringResource(Res.string.settings_pages_heading_streaming)
    val headingPicture = stringResource(Res.string.settings_pages_heading_picture)
    val headingTroubleshooting = stringResource(Res.string.settings_pages_heading_troubleshooting)
    val headingFormats = stringResource(Res.string.settings_pages_heading_formats)
    val headingBurnIn = stringResource(Res.string.settings_pages_heading_burn_in)
    val headingServerAccount = stringResource(Res.string.settings_pages_heading_server_account)
    val headingProfile = dev.nitrate.core.settings.SettingScope.PROFILE.label(tv = false, profile).text()
    val headingAllDevices = stringResource(Res.string.settings_pages_heading_all_devices)
    val headingThisDevice = stringResource(Res.string.settings_pages_heading_this_device)
    // Formats: every format, or only those changed from Automatic.
    var changedOnly by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                // Beside the list (two-pane Settings) there's nothing to go back to.
                if (!LocalInSettingsPane.current) androidx.compose.material3.IconButton(onClick = { actions.nav.popBackStack() }) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.settings_pages_back))
                } else androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp))
                Text(stringResource(page.title), style = MaterialTheme.typography.headlineSmall)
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
                if (troubles.isNotEmpty()) heading(headingSuggestions)
                troubles.forEach { t ->
                    item {
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.settings_pages_warning, t.headline.text())) },
                            supportingContent = if (t.key.startsWith(dev.nitrate.core.playback.PlayTrouble.PICTURE)) null else { { Text(t.tally.label.text().substringBefore(" · ")) } },
                            trailingContent = {
                                androidx.compose.foundation.layout.Row {
                                    androidx.compose.material3.TextButton(onClick = { updatePlayback { dev.nitrate.core.playback.PlayTrouble.dismissed(it, t.key) } }) { Text(if (t.fix != null) stringResource(Res.string.settings_pages_not_now) else stringResource(Res.string.settings_pages_count_again)) }
                                    t.fix?.let { fix ->
                                        androidx.compose.material3.TextButton(onClick = {
                                            updatePlayback { dev.nitrate.core.playback.PlayTrouble.dismissed(fix.apply(it), t.key) }
                                        }) { Text(t.fixLabel?.text() ?: stringResource(Res.string.settings_pages_change_it)) }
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
                            Text(headingSuggestions, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
                        }
                        offers.forEach { o ->
                            ListItem(
                                headlineContent = { Text(o.headline.text()) },
                                trailingContent = { androidx.compose.material3.TextButton(onClick = { updatePlayback { dev.nitrate.core.playback.ReceiverFixes.take(it, o) } }) { Text(o.action.text()) } },
                            )
                        }
                    }
                }
                heading(headingAudio)
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.settings_pages_sound)) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SoundMode.entries.forEach { m -> FilterChip(selected = playback.soundMode == m, onClick = { updatePlayback { it.withSoundMode(m) } }, label = { Text(m.label.text()) }) }
                                }
                                if (playback.soundMode != SoundMode.NORMAL) Text(stringResource(Res.string.settings_pages_no_atmos))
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
                        headlineContent = { Text(stringResource(Res.string.settings_pages_music_loudness)) },
                        supportingContent = {
                            Column {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    dev.nitrate.core.music.Levelling.entries.forEach { l ->
                                        FilterChip(playback.levelling == l, { updatePlayback { it.copy(levelling = l) } }, label = { Text(l.label.text()) })
                                    }
                                }
                            }
                        },
                    )
                }
                heading(headingSync)
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.settings_pages_audio_sync)) },
                        supportingContent = {
                            Column {
                                Text(dev.nitrate.core.playback.AudioSync.label(playback.audioDelayMs).text())
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    dev.nitrate.core.playback.AudioSync.STEPS.forEach { d ->
                                        OutlinedButton(onClick = { updatePlayback { it.copy(audioDelayMs = dev.nitrate.core.playback.AudioSync.clamp(it.audioDelayMs + d)) } }) {
                                            Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms")
                                        }
                                    }
                                    if (playback.audioDelayMs != 0) androidx.compose.material3.TextButton(onClick = { updatePlayback { it.copy(audioDelayMs = 0) } }) { Text(stringResource(Res.string.settings_pages_audio_sync_reset)) }
                                }
                            }
                        },
                    )
                }
                item { Toggle(stringResource(Res.string.settings_pages_keep_audio_in_sync), null, playback.autoResync) { v -> updatePlayback { it.copy(autoResync = v) } } }
                // What the HDMI device or display says of itself, where this device can read its EDID (computers; some boxes).
                item {
                    val platform = c.platform
                    val report by androidx.compose.runtime.produceState<Pair<dev.nitrate.core.playback.EdidFacts, List<dev.nitrate.core.words.Words>>?>(null) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            runCatching { platform.hdmiReport()?.let { it to it.disagreements(platform.soundOutput()) + it.hdrNotes(c.capabilities.hdr) } }.getOrNull()
                        }
                    }
                    report?.let { (r, notes) ->
                        ListItem(
                            headlineContent = { Text(stringResource(Res.string.settings_pages_hdmi_report)) },
                            supportingContent = { Column { Text(r.describe().text()); notes.forEach { Text(stringResource(Res.string.settings_pages_warning, it.text()), color = accentColor()) } } },
                        )
                    }
                }
                // DTS to a receiver (only where this device passes DTS through): the whole DTS-HD
                // stream, its DTS core only, or decoded here.
                if (caps.audio["dts"]?.passthrough == true || playback.dtsOutput != dev.nitrate.core.playback.DtsOutput.PASS_THROUGH) item {
                    val all = dev.nitrate.core.playback.DtsOutput.entries
                    val o = playback.dtsOutput
                    Choice("DTS", o.label.text()) { updatePlayback { it.withDtsOutput(all[(o.ordinal + 1) % all.size]) } }
                }
                heading(headingPlayer)
                item { Toggle(stringResource(Res.string.settings_pages_background_audio), null, playback.backgroundAudio) { v -> updatePlayback { it.copy(backgroundAudio = v) } } }
                item { Toggle(stringResource(Res.string.settings_pages_picture_in_picture), null, playback.pictureInPicture) { v -> updatePlayback { it.copy(pictureInPicture = v) } } }
                item { Toggle(stringResource(Res.string.settings_pages_swipe_controls), stringResource(Res.string.settings_pages_swipe_controls_detail), playback.swipeControls) { v -> updatePlayback { it.copy(swipeControls = v) } } }
                heading(headingStreaming)
                item {
                    Choice(stringResource(Res.string.settings_pages_quality_home), formatBitrate(playback.maxBitrate).text()) {
                        val list = PlaybackSettings.BITRATES
                        updatePlayback { it.copy(maxBitrate = list[(list.indexOf(it.maxBitrate) + 1).mod(list.size)]) }
                    }
                }
                item {
                    Choice(stringResource(Res.string.settings_pages_quality_away), formatBitrate(playback.awayMaxBitrate).text(), stringResource(Res.string.settings_pages_quality_away_detail)) {
                        val list = PlaybackSettings.AWAY_BITRATES
                        updatePlayback { it.copy(awayMaxBitrate = list[(list.indexOf(it.awayMaxBitrate) + 1).mod(list.size)]) }
                    }
                }
                if (dev.nitrate.mobile.platform.hasMobileData) item {
                    Choice(stringResource(Res.string.settings_pages_quality_mobile), formatBitrate(playback.mobileMaxBitrate).text()) {
                        val list = PlaybackSettings.MOBILE_BITRATES
                        updatePlayback { it.copy(mobileMaxBitrate = list[(list.indexOf(it.mobileMaxBitrate) + 1).mod(list.size)]) }
                    }
                }
                item { Toggle(stringResource(Res.string.settings_pages_auto_lower_quality), null, playback.autoLowerQuality) { v -> updatePlayback { it.copy(autoLowerQuality = v) } } }
                item { Link(stringResource(Res.string.settings_pages_advanced), stringResource(Res.string.settings_pages_advanced_detail)) { pane?.invoke(SettingsPage.ADVANCED) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.ADVANCED.name)) } }
            }
            SettingsPage.ADVANCED -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                heading(headingPicture)
                item {
                    Toggle(stringResource(Res.string.settings_pages_convert_profile7), null, playback.convertProfile7) { v ->
                        updatePlayback { it.copy(convertProfile7 = v) }
                    }
                }
                item {
                    val t = playback.threeD
                    Choice(stringResource(Res.string.settings_pages_three_d), t.label.text()) {
                        val all = dev.nitrate.core.playback.ThreeDMode.entries
                        updatePlayback { it.copy(threeD = all[(t.ordinal + 1) % all.size]) }
                    }
                }
                item {
                    Choice(stringResource(Res.string.settings_pages_max_resolution), playback.maxResolution.label.text()) {
                        updatePlayback { it.copy(maxResolution = MaxResolution.entries[(it.maxResolution.ordinal + 1) % MaxResolution.entries.size]) }
                    }
                }
                heading(headingTroubleshooting)
                item { Toggle(stringResource(Res.string.settings_pages_allow_direct_play), null, playback.allowDirectPlay) { v -> updatePlayback { it.copy(allowDirectPlay = v) } } }
                item { Toggle(stringResource(Res.string.settings_pages_allow_direct_stream), null, playback.allowDirectStream) { v -> updatePlayback { it.copy(allowDirectStream = v) } } }
                item { Toggle(stringResource(Res.string.settings_pages_deinterlace), stringResource(Res.string.settings_pages_deinterlace_detail), playback.deinterlaceOnServer) { v -> updatePlayback { it.copy(deinterlaceOnServer = v) } } }
                item {
                    Choice(stringResource(Res.string.settings_pages_convert_size), playback.convertSize.label.text()) {
                        val all = dev.nitrate.core.playback.ConvertSize.entries
                        updatePlayback { it.copy(convertSize = all[(it.convertSize.ordinal + 1) % all.size]) }
                    }
                }
                heading(headingFormats)
                val pictureCaps = CapabilityRules.videoCodecs(caps, playback) + listOfNotNull(CapabilityRules.h264Profiles(caps, playback)) + CapabilityRules.hdrFormats(caps, playback) + listOfNotNull(dev.nitrate.core.playback.ToneMapping.capability(caps, playback))
                val audioCaps = CapabilityRules.audioCodecs(caps, playback)
                val allIds = (pictureCaps + audioCaps).map { it.id }
                val changedIds = allIds.filter { !dev.nitrate.core.playback.FormatChoices.isAutomatic(playback, it) }
                // Formats at a glance: what goes where, how many are changed, and the way back to Automatic.
                item(key = "formats-summary") { ListItem(headlineContent = { Text(dev.nitrate.core.playback.FormatChoices.summaryWords(dev.nitrate.core.playback.FormatChoices.summary(caps, playback, audioCaps.map { it.id }, allIds)).text(), style = MaterialTheme.typography.bodyMedium) }) }
                item(key = "formats-changed-only") { Toggle(stringResource(Res.string.settings_pages_formats_changed_only), null, changedOnly) { changedOnly = it } }
                if (changedIds.isNotEmpty()) item(key = "formats-all-automatic") {
                    // Two presses: the first says what the second will do.
                    var armed by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                    Choice(
                        stringResource(Res.string.settings_pages_formats_all_automatic),
                        stringResource(if (armed) Res.string.settings_pages_formats_all_automatic_confirm else Res.string.settings_pages_formats_all_automatic_go),
                        org.jetbrains.compose.resources.pluralStringResource(Res.plurals.settings_pages_formats_all_automatic_detail, changedIds.size, changedIds.size),
                    ) { if (armed) { updatePlayback { dev.nitrate.core.playback.FormatChoices.allAutomatic(it, changedIds) }; armed = false } else armed = true }
                }
                items(pictureCaps.filter { !changedOnly || it.id in changedIds }, key = { it.id }) { cap ->
                    Capability(cap, playback, updatePlayback, dev.nitrate.core.playback.Decoders.decodedBy(caps, cap.id)?.text(), caps)
                }
                items(audioCaps.filter { !changedOnly || it.id in changedIds }, key = { it.id }) { cap -> AudioFormat(cap.id, caps, playback, updatePlayback) }
            }
            SettingsPage.SUBTITLES -> {
                item { ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE) }
                item { SubtitleStyleEditor(playback.subtitleStyle) { st -> updatePlayback { it.copy(subtitleStyle = st) } } }
                // A kind this device doesn't draw: the server draws it into the picture (the TV's playback test offers it).
                heading(headingBurnIn)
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
                item { Link(stringResource(Res.string.settings_pages_whats_shown), null) { pane?.invoke(SettingsPage.SHOWN) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.SHOWN.name)) } }
                item { Link(stringResource(Res.string.settings_pages_details_pages), dev.nitrate.core.details.DetailsPreset.matching(prefs.detailsOff)?.label?.text() ?: stringResource(Res.string.settings_pages_details_pages_own)) { pane?.invoke(SettingsPage.DETAILS) ?: actions.nav.navigate(SettingsPageRoute(SettingsPage.DETAILS.name)) } }
                heading(headingServerAccount, dev.nitrate.core.settings.SettingScope.EVERYWHERE)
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
                heading(headingProfile)
                watchingSettings(prefs, updatePrefs)
                heading(headingAllDevices)
                item { Toggle(stringResource(Res.string.settings_pages_hide_spoilers), null, prefs.hideSpoilers) { v -> updatePrefs { it.copy(hideSpoilers = v) } } }
                heading(headingThisDevice)
                item { Toggle(stringResource(Res.string.settings_pages_still_watching), stringResource(Res.string.settings_pages_still_watching_detail), playback.askStillWatching) { v -> updatePlayback { it.copy(askStillWatching = v) } } }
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
                PluginBlock(plugin.name.text(), plugin.description.text(), on, { v -> scope.launch { c.plugins.setEnabled(plugin.id, v) } }) {
                    when (plugin.id) {
                        PreviousEpisodePlugin.id -> {
                            Choice(
                                stringResource(Res.string.settings_pages_unwatched_check),
                                when (previous.scope) {
                                    Scope.PREVIOUS -> stringResource(Res.string.settings_pages_unwatched_check_previous)
                                    Scope.SEASON -> stringResource(Res.string.settings_pages_unwatched_check_season)
                                    Scope.SERIES -> stringResource(Res.string.settings_pages_unwatched_check_series)
                                },
                            ) { scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(scope = Scope.entries[(it.scope.ordinal + 1) % Scope.entries.size]) } } }
                            Toggle(stringResource(Res.string.settings_pages_include_specials), null, previous.includeSpecials) { v ->
                                scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(includeSpecials = v) } }
                            }
                            Toggle(stringResource(Res.string.settings_pages_spot_missing_episodes), null, previous.detectGaps) { v ->
                                scope.launch { store.update(PreviousEpisodePlugin.id, PreviousEpisodeSettings()) { it.copy(detectGaps = v) } }
                            }
                        }
                        WritingPlugin.id -> {
                            Toggle(stringResource(Res.string.settings_pages_backup_screenplays), null, writing.backupToServer) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(backupToServer = v) } }
                            }
                            Toggle(stringResource(Res.string.settings_pages_screenplay_typing_help), stringResource(Res.string.settings_pages_screenplay_typing_help_note), writing.typingHelp) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(typingHelp = v) } }
                            }
                            Toggle(stringResource(Res.string.settings_pages_screenplay_spell_check), stringResource(Res.string.settings_pages_screenplay_spell_check_note), writing.spellCheck) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(spellCheck = v) } }
                            }
                            Choice(
                                stringResource(Res.string.settings_pages_screenplay_pdf_paper),
                                if (writing.pdfPaper == dev.nitrate.core.writing.ScreenplayPdf.Paper.A4) stringResource(Res.string.settings_pages_screenplay_pdf_paper_a4) else stringResource(Res.string.settings_pages_screenplay_pdf_paper_letter),
                            ) {
                                scope.launch {
                                    store.update(WritingPlugin.id, WritingSettings()) {
                                        it.copy(pdfPaper = dev.nitrate.core.writing.ScreenplayPdf.Paper.entries[(it.pdfPaper.ordinal + 1) % dev.nitrate.core.writing.ScreenplayPdf.Paper.entries.size])
                                    }
                                }
                            }
                            Toggle(stringResource(Res.string.settings_pages_screenplay_pdf_scene_numbers), stringResource(Res.string.settings_pages_screenplay_pdf_scene_numbers_note), writing.pdfSceneNumbers) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(pdfSceneNumbers = v) } }
                            }
                            Toggle(stringResource(Res.string.settings_pages_screenplay_pdf_continueds), stringResource(Res.string.settings_pages_screenplay_pdf_continueds_note), writing.pdfContinueds) { v ->
                                scope.launch { store.update(WritingPlugin.id, WritingSettings()) { it.copy(pdfContinueds = v) } }
                            }
                            ScriptSyncSettings(actions)
                        }
                        dev.nitrate.core.partners.WatchPartnersPlugin.ID -> if (partnersAvailable(actions)) PluginLink(stringResource(Res.string.settings_pages_watch_groups), null) {
                            actions.nav.navigate(WatchPartnersRoute)
                        } else PluginNote(stringResource(Res.string.companion_required))
                        dev.nitrate.core.channels.ChannelsPlugin.id -> {
                            val companion by c.companion.collectAsState()
                            if (companion?.features?.contains(dev.nitrate.core.channels.ChannelsPlugin.FEATURE) == true) PluginLink(stringResource(Res.string.settings_pages_open_channels), null) {
                                actions.nav.navigate(ChannelsRoute)
                            } else PluginNote(stringResource(Res.string.companion_required))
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
        trailingContent = { Chevron() },
    )
}

@Composable
internal fun PluginNote(text: String) = ListItem(headlineContent = { Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) })

/** How things look: easy mode, accent, black level, card titles. */
internal fun LazyListScope.displayLook(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    // The style first: one choice for the whole look, what's changed since listed under it.
    styleSettings(prefs, update)
    item(key = "easy") {
        // Turning Easy mode on suggests its style, once.
        var suggest by remember { mutableStateOf(false) }
        Toggle(
            stringResource(Res.string.settings_pages_easy_mode), stringResource(Res.string.settings_pages_easy_mode_detail),
            prefs.easyMode,
        ) { v -> if (easyStyleDue(prefs, v)) suggest = true; update { it.withEasyMode(v) } }
        if (suggest) EasyStyleSuggestion { take -> suggest = false; update { dev.nitrate.core.pages.StyleSuggestion.answer(it, take) } }
    }
    item(key = "theme") {
        ListItem(
            headlineContent = { Text(stringResource(Res.string.settings_pages_theme)) },
            supportingContent = {
                Column {
                    Text(stringResource(Res.string.settings_pages_theme_detail))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        dev.nitrate.core.look.AppTheme.entries.forEach { t ->
                            FilterChip(
                                selected = prefs.appTheme == t,
                                onClick = { update { it.copy(appTheme = t) } },
                                label = { Text(stringResource(themeName(t))) },
                                // Its accent on its own ground, edged with its line, so black-and-white Editorial shows too.
                                leadingIcon = {
                                    Box(
                                        Modifier.size(16.dp).clip(CircleShape).background(Color(t.tokens.ground))
                                            .border(1.dp, Color(t.tokens.line), CircleShape),
                                        contentAlignment = androidx.compose.ui.Alignment.Center,
                                    ) { Box(Modifier.size(8.dp).clip(CircleShape).background(Color(t.tokens.accent))) }
                                },
                            )
                        }
                    }
                }
            },
        )
    }
    item(key = "accent") {
        ListItem(
            headlineContent = { Text(stringResource(Res.string.settings_pages_accent_colour)) },
            supportingContent = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    AccentMode.entries.forEach { m ->
                        FilterChip(
                            selected = prefs.accent == m,
                            onClick = { update { it.copy(accent = m) } },
                            label = { Text(m.label.text()) },
                            leadingIcon = m.argb?.let { c -> { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c))) } },
                        )
                    }
                }
            },
        )
    }
    item(key = "black") { Toggle(stringResource(Res.string.settings_pages_true_black), null, prefs.trueBlack) { v -> update { it.copy(trueBlack = v) } } }
    // How Home opens: on a large title, or on its rows in large artwork (also in Home's Customize).
    item(key = "mobile-home") {
        val homes = dev.nitrate.core.pages.MobileHome.entries
        Choice(stringResource(Res.string.settings_pages_home_opens), prefs.mobileHome.label.text(), detail = prefs.mobileHome.detail.text()) {
            update { it.copy(mobileHome = homes[(it.mobileHome.ordinal + 1) % homes.size]) }
        }
    }
    item(key = "titles") {
        Choice(stringResource(Res.string.settings_pages_card_titles), prefs.cardTitles.label.text()) { update { it.copy(cardTitles = CardTitles.entries[(it.cardTitles.ordinal + 1) % CardTitles.entries.size]) } }
    }
    // A Home layout choice (it was in What's shown).
    item(key = "combine") { Toggle(stringResource(Res.string.settings_pages_combine_continue), stringResource(Res.string.settings_pages_combine_continue_detail), prefs.combineContinueNextUp) { v -> update { it.copy(combineContinueNextUp = v) } } }
    item(key = "row-titles") {
        // Every page's rows: how many titles each loads at first (`rows/RowTitles`).
        val titles = dev.nitrate.core.rows.RowTitles.of(prefs.rowTitles)
        Choice(stringResource(Res.string.settings_pages_row_titles), titles.toString(), stringResource(Res.string.settings_pages_row_titles_detail)) { update { it.copy(rowTitles = dev.nitrate.core.rows.RowTitles.next(titles)) } }
    }
}

/** What Nitrate does around what you play (display profile settings). */
internal fun LazyListScope.watchingSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    // The group's conversation in the player (it was in What's shown).
    item(key = "group_chat") { Toggle(stringResource(Res.string.settings_pages_group_chat), stringResource(Res.string.settings_pages_group_chat_detail), prefs.chatOn) { v -> update { it.copy(chatOn = v) } } }
    item(key = "credit_scenes") {
        Toggle(
            stringResource(Res.string.settings_pages_credit_scenes), null,
            prefs.creditScenes,
        ) { v -> update { it.copy(creditScenes = v) } }
    }
    item(key = "recap") {
        // Cycles Never → 3 days → 1 week → 2 weeks → 1 month.
        val choices = dev.nitrate.core.recap.RECAP_CHOICES
        val i = choices.indexOfFirst { it.first == prefs.recapAfterDays }.coerceAtLeast(0)
        Choice(stringResource(Res.string.settings_pages_recap_shows), choices[i].second, stringResource(Res.string.settings_pages_recap_detail)) { update { it.copy(recapAfterDays = choices[(i + 1) % choices.size].first) } }
    }
    item(key = "recap-playlists") {
        val choices = dev.nitrate.core.recap.RECAP_CHOICES
        val i = choices.indexOfFirst { it.first == prefs.playlistRecapAfterDays }.coerceAtLeast(0)
        Choice(stringResource(Res.string.settings_pages_recap_playlists), choices[i].second, stringResource(Res.string.settings_pages_recap_detail)) { update { it.copy(playlistRecapAfterDays = choices[(i + 1) % choices.size].first) } }
    }
    item(key = "described") {
        Toggle(
            stringResource(Res.string.settings_pages_audio_description), null,
            prefs.describedAudio,
        ) { v -> update { it.copy(describedAudio = v) } }
    }
    item(key = "theme") { Toggle(stringResource(Res.string.settings_pages_theme_music), stringResource(Res.string.settings_pages_on_details_pages), prefs.themeMusic ?: false) { v -> update { it.copy(themeMusic = v) } } }
    if (dev.nitrate.mobile.platform.playsThemeVideos) item(key = "theme-videos") {
        Toggle(stringResource(Res.string.settings_pages_theme_videos), stringResource(Res.string.settings_pages_theme_videos_detail), prefs.themeVideos) { v -> update { it.copy(themeVideos = v) } }
    }
    titleThemeSettings(prefs, update)
}

/** Title themes (display profile settings): each kind of page where a title's ClearArt stands. */
internal fun LazyListScope.titleThemeSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    item(key = "title-themes") {
        val details = dev.nitrate.core.pages.PageKeys.DETAILS
        Toggle(stringResource(Res.string.settings_pages_title_themes), stringResource(Res.string.settings_pages_title_themes_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, details)) { v ->
            update { dev.nitrate.core.themes.TitleThemes.set(it, details, v) }
        }
    }
    item(key = "title-themes-playlists") {
        val playlists = dev.nitrate.core.pages.PageKeys.PLAYLISTS
        Toggle(stringResource(Res.string.settings_pages_title_themes_playlists), stringResource(Res.string.settings_pages_title_themes_playlists_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, playlists)) { v ->
            update { dev.nitrate.core.themes.TitleThemes.set(it, playlists, v) }
        }
    }
    item(key = "title-themes-collections") {
        val collections = dev.nitrate.core.pages.PageKeys.COLLECTIONS
        Toggle(stringResource(Res.string.settings_pages_title_themes_collections), stringResource(Res.string.settings_pages_title_themes_collections_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, collections)) { v ->
            update { dev.nitrate.core.themes.TitleThemes.set(it, collections, v) }
        }
    }
    item(key = "title-themes-home") {
        val home = dev.nitrate.core.pages.PageKeys.HOME
        Toggle(stringResource(Res.string.settings_pages_title_themes_home), stringResource(Res.string.settings_pages_title_themes_home_detail), dev.nitrate.core.themes.TitleThemes.on(prefs, home)) { v ->
            update { dev.nitrate.core.themes.TitleThemes.set(it, home, v) }
        }
    }
}

/** Display → Details pages: three ready-made sets, then each part on its own, grouped by page. */
internal fun LazyListScope.detailsSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    // The look of a film's, show's, season's, collection's and playlist's page: the ready-made looks (the TV's
    // too), then each part to mix (any part changed reads "Your own"). Classic keeps the layouts below.
    item(key = "look-heading") {
        Text(stringResource(Res.string.settings_pages_look), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp))
    }
    item(key = "looks") {
        val matching = dev.nitrate.core.details.DetailsLook.matching(prefs.detailsStyle)
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                dev.nitrate.core.details.DetailsLook.entries.forEach { look ->
                    androidx.compose.material3.FilterChip(
                        selected = matching == look,
                        onClick = { update { it.copy(detailsStyle = look.style) } },
                        label = { Text(look.label.text()) },
                    )
                }
            }
            Text(matching?.detail?.text() ?: stringResource(Res.string.settings_pages_look_your_own), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (!prefs.detailsStyle.classic) {
        item(key = "look-top") {
            val tops = dev.nitrate.core.details.DetailsTop.entries.filter { it != dev.nitrate.core.details.DetailsTop.CLASSIC }
            val top = prefs.detailsStyle.top
            Choice(stringResource(Res.string.settings_pages_look_top), top.label.text(), detail = top.detail.text()) {
                update { it.copy(detailsStyle = it.detailsStyle.copy(top = tops[(tops.indexOf(top) + 1) % tops.size])) }
            }
        }
        item(key = "look-title") {
            val titles = dev.nitrate.core.details.DetailsTitleStyle.entries
            val title = prefs.detailsStyle.title
            Choice(stringResource(Res.string.settings_pages_look_title), title.label.text(), detail = title.detail.text()) {
                update { it.copy(detailsStyle = it.detailsStyle.copy(title = titles[(title.ordinal + 1) % titles.size])) }
            }
        }
        item(key = "look-resume") {
            val resumes = dev.nitrate.core.details.ResumeStyle.entries
            val resume = prefs.detailsStyle.resume
            Choice(stringResource(Res.string.settings_pages_look_play), resume.label.text(), detail = resume.detail.text()) {
                update { it.copy(detailsStyle = it.detailsStyle.copy(resume = resumes[(resume.ordinal + 1) % resumes.size])) }
            }
        }
        dev.nitrate.core.details.DetailsTouch.entries.forEach { touch ->
            item(key = "look-touch-${touch.name}") {
                Toggle(touch.label.text(), touch.detail.text(), prefs.detailsStyle.has(touch)) { update { it.copy(detailsStyle = it.detailsStyle.toggled(touch)) } }
            }
        }
    }
    // The classic page's layout: standard, centred, or with the file's facts in a panel (any theme; the TV's too).
    if (prefs.detailsStyle.classic) item(key = "details-layout") {
        val layouts = dev.nitrate.core.pages.DetailsLayout.entries
        Choice(stringResource(Res.string.settings_pages_details_layout), prefs.detailsLayout.label.text(), detail = prefs.detailsLayout.detail.text()) {
            update { it.copy(detailsLayout = layouts[(it.detailsLayout.ordinal + 1) % layouts.size]) }
        }
    }
    // How a classic show's page and any season's page are arranged (the same choices as the TV's).
    if (prefs.detailsStyle.classic) item(key = "show-layout") {
        val layouts = dev.nitrate.core.pages.ShowLayout.entries
        Choice(stringResource(Res.string.settings_pages_show_layout), prefs.showLayout.label.text(), detail = prefs.showLayout.detail.text()) {
            update { it.copy(showLayout = layouts[(it.showLayout.ordinal + 1) % layouts.size]) }
        }
    }
    item(key = "season-layout") {
        val layouts = dev.nitrate.core.pages.SeasonLayout.entries
        Choice(stringResource(Res.string.settings_pages_season_layout), prefs.seasonLayout.label.text(), detail = prefs.seasonLayout.detail.text()) {
            update { it.copy(seasonLayout = layouts[(it.seasonLayout.ordinal + 1) % layouts.size]) }
        }
    }
    // Three ready-made sets of what the page shows, then each part on its own (spoilers still apply to all of them).
    item(key = "shown-heading") {
        Text(stringResource(Res.string.settings_pages_details_shown), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp))
    }
    item(key = "details-presets") {
        val matching = dev.nitrate.core.details.DetailsPreset.matching(prefs.detailsOff)
        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.details.DetailsPreset.entries.forEach { preset ->
                androidx.compose.material3.FilterChip(
                    selected = matching == preset,
                    onClick = { update { it.copy(detailsOff = preset.off) } },
                    label = { Text(preset.label.text()) },
                )
            }
        }
    }
    dev.nitrate.core.details.DetailsPageKind.entries.forEach { kind ->
        heading(kind.label)
        dev.nitrate.core.details.DetailsPart.entries.filter { it.page == kind }.forEach { part ->
            item(key = "part-${part.name}") {
                Toggle(part.label.text(), part.detail.text(), prefs.shows(part)) { on ->
                    update { p -> p.copy(detailsOff = if (on) p.detailsOff - part else p.detailsOff + part) }
                }
            }
        }
    }
}

/** What's shown about titles on cards and pages. */
internal fun LazyListScope.shownSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val toggles: List<Triple<StringResource, StringResource?, Pair<(DisplayPrefs) -> Boolean, (DisplayPrefs, Boolean) -> DisplayPrefs>>> = listOf(
        Triple(Res.string.settings_pages_shown_community_rating, Res.string.settings_pages_shown_community_rating_example, Pair({ p -> p.communityRating }, { p, v -> p.copy(communityRating = v) })),
        Triple(Res.string.settings_pages_shown_critic_rating, Res.string.settings_pages_shown_critic_rating_example, Pair({ p -> p.criticRating }, { p, v -> p.copy(criticRating = v) })),
        Triple(Res.string.settings_pages_shown_age_rating, Res.string.settings_pages_shown_age_rating_example, Pair({ p -> p.officialRating }, { p, v -> p.copy(officialRating = v) })),
        Triple(Res.string.settings_pages_shown_year, null, Pair({ p -> p.year }, { p, v -> p.copy(year = v) })),
        Triple(Res.string.settings_pages_shown_runtime, Res.string.settings_pages_shown_runtime_example, Pair({ p -> p.runtime }, { p, v -> p.copy(runtime = v) })),
        Triple(Res.string.settings_pages_shown_end_time, Res.string.settings_pages_shown_end_time_example, Pair({ p -> p.endTime }, { p, v -> p.copy(endTime = v) })),
        Triple(Res.string.settings_pages_shown_genres, Res.string.settings_pages_shown_genres_example, Pair({ p -> p.genres }, { p, v -> p.copy(genres = v) })),
        Triple(Res.string.settings_pages_shown_overviews, Res.string.settings_pages_shown_overviews_detail, Pair({ p -> p.overview }, { p, v -> p.copy(overview = v) })),
        Triple(Res.string.settings_pages_shown_taglines, Res.string.settings_pages_on_details_pages, Pair({ p -> p.tagline }, { p, v -> p.copy(tagline = v) })),
        Triple(Res.string.settings_pages_shown_quality_labels, Res.string.settings_pages_shown_quality_labels_example, Pair({ p -> p.qualityBadges }, { p, v -> p.copy(qualityBadges = v) })),
        Triple(Res.string.settings_pages_shown_watched_ticks, Res.string.settings_pages_shown_watched_ticks_detail, Pair({ p -> p.watchedMarks }, { p, v -> p.copy(watchedMarks = v) })),
        Triple(Res.string.settings_pages_shown_unwatched_counts, Res.string.settings_pages_shown_unwatched_counts_detail, Pair({ p -> p.unwatchedCounts }, { p, v -> p.copy(unwatchedCounts = v) })),
        Triple(Res.string.settings_pages_shown_logos, Res.string.settings_pages_shown_logos_detail, Pair({ p -> p.logos }, { p, v -> p.copy(logos = v) })),
        Triple(Res.string.settings_pages_shown_cast, Res.string.settings_pages_on_details_pages, Pair({ p -> p.cast }, { p, v -> p.copy(cast = v) })),
        Triple(Res.string.settings_pages_shown_similar, Res.string.settings_pages_on_details_pages, Pair({ p -> p.similar }, { p, v -> p.copy(similar = v) })),
    )
    toggles.forEach { (label, detail, get) ->
        item(key = "pref-${label.key}") { Toggle(stringResource(label), detail?.let { stringResource(it) }, get.first(prefs)) { v -> update { get.second(it, v) } } }
    }
    item(key = "pref-progress") {
        // A bar along the card, a small circle in its corner, or nothing: three choices, so a choice, not a switch.
        Choice(stringResource(Res.string.settings_pages_progress_on_cards), prefs.progress.label.text()) {
            update { it.withProgress(dev.nitrate.core.pages.ProgressStyle.entries[(it.progress.ordinal + 1) % dev.nitrate.core.pages.ProgressStyle.entries.size]) }
        }
    }
    item(key = "pref-episode-pictures") {
        // An episode's card: its show's poster (its own picture where the show has none), or its own picture.
        Choice(stringResource(Res.string.settings_pages_episode_pictures), prefs.episodePictures.label.text(), detail = stringResource(Res.string.settings_pages_episode_pictures_detail)) {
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
                (if (cap.id == CapabilityRules.H264_422) stringResource(Res.string.settings_pages_h264_profiles)
                else if (cap.id == dev.nitrate.core.playback.ToneMapping.ID) stringResource(Res.string.settings_pages_tone_mapping) + (caps?.let { c -> dev.nitrate.core.playback.ToneMapping.leftAsHdr(c, settings) }?.let { " · " + it.text() } ?: "") else if (cap.claimed) stringResource(Res.string.settings_pages_device_supports) else stringResource(Res.string.settings_pages_device_does_not_report)) +
                    (decodedBy?.let { " · $it" } ?: "") +
                    (dev.nitrate.core.playback.PlaybackTest.measured(settings.deviceCheck, cap.id)?.let { " · ${it.text()}" } ?: "") +
                    (dev.nitrate.core.playback.FormatChoices.setByWords(settings, cap.id)?.let { "\n" + it.text() } ?: ""),
            )
        },
        trailingContent = {
            Text(
                dev.nitrate.core.playback.NitrateDecoder.label(settings, cap.id).text() + " · " + if (cap.allowed) dev.nitrate.core.playback.Decoders.playsHere(cap.id).text().removeSuffix(" play") else dev.nitrate.core.playback.Decoders.serverConverts(cap.id).text(),
                color = if (cap.allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/**
 * A sound format in Formats: its choice (Automatic, Nitrate's decoder, Decoded to PCM, Decoded to
 * PCM by Nitrate's decoder, Server converts; core `FormatChoices`), what will happen to it here on
 * Normal and with a Sound choice, and who set it.
 */
@Composable
internal fun AudioFormat(id: String, caps: dev.nitrate.core.playback.DeviceCapabilities, settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { update { s -> dev.nitrate.core.playback.FormatChoices.nextAudio(s, id, id in caps.nitrateDecodes) } },
        headlineContent = { Text(capabilityLabel(id)) },
        supportingContent = {
            Text(dev.nitrate.core.playback.FormatChoices.audioPath(caps, settings, id).text() + (dev.nitrate.core.playback.FormatChoices.setByWords(settings, id)?.let { "\n" + it.text() } ?: ""))
        },
        trailingContent = { Text(dev.nitrate.core.playback.FormatChoices.audioChoice(settings, id).label.text(), color = MaterialTheme.colorScheme.primary) },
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
    Toggle(label, if (blocked) stringResource(Res.string.settings_pages_notify_blocked) else detail, on && allowed) { want ->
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
    NotifyToggle(stringResource(Res.string.settings_pages_notify_new_episodes), stringResource(Res.string.settings_pages_notify_new_episodes_detail), on) { notifier.setEnabled(it) }
}

/** New seasons of shows followed or watched before. */
@Composable
internal fun NewSeasonsToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.seasonsEnabled.collectAsState(false)
    NotifyToggle(stringResource(Res.string.settings_pages_notify_new_seasons), stringResource(Res.string.settings_pages_notify_new_seasons_detail), on) { notifier.setSeasonsEnabled(it) }
}

/** Watch-together invites from older apps (on until switched off). */
@Composable
internal fun InvitesToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.invitesEnabled.collectAsState(false)
    NotifyToggle(stringResource(Res.string.settings_pages_notify_invites), stringResource(Res.string.settings_pages_notify_invites_detail), on) { notifier.setInvitesEnabled(it) }
}

/** Watch group requests: invites into a group and schedule changes to answer (on until switched off). */
@Composable
internal fun PartnerRequestsToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.partnerRequestsEnabled.collectAsState(false)
    NotifyToggle(stringResource(Res.string.settings_pages_notify_group_requests), stringResource(Res.string.settings_pages_notify_group_requests_detail), on) { notifier.setPartnerRequestsEnabled(it) }
}

/** Watch party reminders, 15 minutes before each group's party (on until switched off). */
@Composable
internal fun PartyRemindersToggle(actions: AppActions) {
    val notifier = actions.container.newEpisodes
    val on by notifier.partyRemindersEnabled.collectAsState(false)
    NotifyToggle(stringResource(Res.string.settings_pages_notify_session_reminders), stringResource(Res.string.settings_pages_notify_session_reminders_detail), on) { want ->
        notifier.setPartyRemindersEnabled(want)
        if (want) actions.container.refreshPartners()
    }
}

@Composable
internal fun RemoteTargets(actions: AppActions) {
    val list = rememberRemoteDevices(actions)?.let { it.getOrNull() ?: emptyList() }
    Column {
        when {
            list == null -> ListItem(headlineContent = { Text(stringResource(Res.string.settings_pages_remote_searching)) })
            list.isEmpty() -> ListItem(headlineContent = { Text(stringResource(Res.string.settings_pages_remote_none)) }, supportingContent = { Text(stringResource(Res.string.settings_pages_remote_none_detail)) })
            else -> list.forEach { t ->
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(RemoteRoute(t.id)) },
                    headlineContent = { Text(t.deviceName ?: t.client ?: stringResource(Res.string.settings_pages_remote_device)) },
                    supportingContent = { val playingNow = t.nowPlaying?.let { stringResource(Res.string.settings_pages_remote_playing, it.episodeLabel ?: it.name) }; Text(listOfNotNull(t.userName, playingNow ?: t.client).joinToString(" · ")) },
                    trailingContent = { Chevron() },
                )
            }
        }
    }
}

/** Size, colour, background, edges and position of subtitles, with a preview. */
@Composable
internal fun SubtitleStyleEditor(style: dev.nitrate.core.playback.SubtitleStyle, onChange: (dev.nitrate.core.playback.SubtitleStyle) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(90.dp).clip(MaterialTheme.shapes.medium).background(Color(0xFF2B3240)), Alignment.BottomCenter) {
            val bg = when (style.background) {
                dev.nitrate.core.playback.SubtitleBackground.NONE -> Color.Transparent
                dev.nitrate.core.playback.SubtitleBackground.SHADED -> Color(0x99000000)
                dev.nitrate.core.playback.SubtitleBackground.SOLID -> Color.Black
            }
            Text(
                stringResource(Res.string.settings_pages_subtitle_preview),
                color = Color(style.textColor),
                fontSize = (16 * style.scale).sp,
                style = MaterialTheme.typography.bodyLarge.copy(
                    shadow = if (style.edge != dev.nitrate.core.playback.SubtitleEdge.NONE) androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 2f), if (style.edge == dev.nitrate.core.playback.SubtitleEdge.OUTLINE) 2f else 6f) else null,
                ),
                modifier = Modifier.padding(bottom = (style.bottomMargin * 90).dp).background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Text(stringResource(Res.string.settings_pages_subtitle_size), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleStyle.SCALES.forEach { sc -> FilterChip(selected = style.scale == sc, onClick = { onChange(style.copy(scale = sc)) }, label = { Text("${(sc * 100).toInt()}%") }) }
        }
        Text(stringResource(Res.string.settings_pages_subtitle_colour), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleStyle.COLORS.forEach { (c, name) ->
                FilterChip(selected = style.textColor == c, onClick = { onChange(style.copy(textColor = c)) }, label = { Text(name.text()) },
                    leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c))) })
            }
        }
        Text(stringResource(Res.string.settings_pages_subtitle_background), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleBackground.entries.forEach { b -> FilterChip(selected = style.background == b, onClick = { onChange(style.copy(background = b)) }, label = { Text(b.label.text()) }) }
        }
        Text(stringResource(Res.string.settings_pages_subtitle_edges), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.SubtitleEdge.entries.forEach { e -> FilterChip(selected = style.edge == e, onClick = { onChange(style.copy(edge = e)) }, label = { Text(e.label.text()) }) }
        }
        Text(stringResource(Res.string.settings_pages_subtitle_height), style = MaterialTheme.typography.titleSmall)
        androidx.compose.material3.Slider(value = style.bottomMargin, onValueChange = { onChange(style.copy(bottomMargin = it)) }, valueRange = 0f..0.3f)
        Toggle(stringResource(Res.string.settings_pages_subtitle_in_bars), stringResource(Res.string.settings_pages_subtitle_in_bars_note), style.inBars) { onChange(style.copy(inBars = it)) }
        Text(stringResource(Res.string.settings_pages_subtitle_styled), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.nitrate.core.playback.StyledSubtitles.entries.forEach { s -> FilterChip(selected = style.styled == s, onClick = { onChange(style.copy(styled = s)) }, label = { Text(s.label.text()) }) }
        }
        // Smart styling: the default look, the typeface, and what the smart looks do with sound descriptions and names.
        Text(stringResource(Res.string.subtitle_settings_look), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                dev.nitrate.core.playback.SubtitleLook.SMART to Res.string.subtitle_look_smart,
                dev.nitrate.core.playback.SubtitleLook.FILE to Res.string.subtitle_look_file,
                dev.nitrate.core.playback.SubtitleLook.MINE to Res.string.subtitle_look_mine,
                dev.nitrate.core.playback.SubtitleLook.SMART_MINE to Res.string.subtitle_look_smart_mine,
            ).forEach { (look, name) -> FilterChip(selected = style.look == look, onClick = { onChange(style.copy(look = look)) }, label = { Text(stringResource(name)) }) }
        }
        Text(stringResource(Res.string.subtitle_settings_look_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(Res.string.subtitle_settings_font), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                dev.nitrate.core.playback.SubtitleFont.AUTO to Res.string.subtitle_font_auto,
                dev.nitrate.core.playback.SubtitleFont.SANS to Res.string.subtitle_font_sans,
                dev.nitrate.core.playback.SubtitleFont.SERIF to Res.string.subtitle_font_serif,
                dev.nitrate.core.playback.SubtitleFont.PERIOD to Res.string.subtitle_font_period,
                dev.nitrate.core.playback.SubtitleFont.TECHNICAL to Res.string.subtitle_font_technical,
                dev.nitrate.core.playback.SubtitleFont.ROUNDED to Res.string.subtitle_font_rounded,
                dev.nitrate.core.playback.SubtitleFont.CONDENSED to Res.string.subtitle_font_condensed,
                dev.nitrate.core.playback.SubtitleFont.TYPEWRITER to Res.string.subtitle_font_typewriter,
            ).forEach { (font, name) -> FilterChip(selected = style.font == font, onClick = { onChange(style.copy(font = font)) }, label = { Text(stringResource(name)) }) }
        }
        Text(stringResource(Res.string.subtitle_settings_sounds), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                dev.nitrate.core.playback.SoundDescriptions.AUTO to Res.string.subtitle_sounds_auto,
                dev.nitrate.core.playback.SoundDescriptions.SHOW to Res.string.subtitle_sounds_show,
                dev.nitrate.core.playback.SoundDescriptions.DIM to Res.string.subtitle_sounds_dim,
                dev.nitrate.core.playback.SoundDescriptions.HIDE to Res.string.subtitle_sounds_hide,
            ).forEach { (v, name) -> FilterChip(selected = style.sounds == v, onClick = { onChange(style.copy(sounds = v)) }, label = { Text(stringResource(name)) }) }
        }
        Text(stringResource(Res.string.subtitle_settings_speakers), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                dev.nitrate.core.playback.SpeakerNames.SHOW to Res.string.subtitle_speakers_show,
                dev.nitrate.core.playback.SpeakerNames.HIDE to Res.string.subtitle_speakers_hide,
            ).forEach { (v, name) -> FilterChip(selected = style.speakers == v, onClick = { onChange(style.copy(speakers = v)) }, label = { Text(stringResource(name)) }) }
        }
        Text(stringResource(Res.string.subtitle_settings_smart_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        dev.nitrate.android.update.UpdateState.Checking -> stringResource(Res.string.settings_pages_checking)
                        dev.nitrate.android.update.UpdateState.UpToDate -> stringResource(Res.string.settings_pages_up_to_date)
                        is dev.nitrate.android.update.UpdateState.Available -> stringResource(Res.string.settings_pages_update_available, s.release.title)
                        is dev.nitrate.android.update.UpdateState.Downloading -> stringResource(Res.string.settings_pages_update_downloading, (s.progress * 100).toInt())
                        is dev.nitrate.android.update.UpdateState.Installing -> stringResource(Res.string.settings_pages_update_installing)
                        else -> if (channel == dev.nitrate.core.update.UpdateChannel.NONE) stringResource(Res.string.settings_pages_update_local_build) else if (channel == dev.nitrate.core.update.UpdateChannel.BETA) stringResource(Res.string.settings_pages_update_channel_beta) else stringResource(Res.string.settings_pages_update_channel_stable)
                    },
                )
            },
            trailingContent = {
                OutlinedButton(onClick = { updater.check() }, enabled = state !is dev.nitrate.android.update.UpdateState.Checking) { Text(stringResource(Res.string.settings_pages_check_now)) }
            },
        )
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE) {
            Toggle(stringResource(Res.string.settings_pages_beta_updates), betaNote(updater.builtFor), channel == dev.nitrate.core.update.UpdateChannel.BETA) { on ->
                updater.setChannel(if (on) dev.nitrate.core.update.UpdateChannel.BETA else dev.nitrate.core.update.UpdateChannel.STABLE)
            }
        }
        Toggle(stringResource(Res.string.settings_pages_check_automatically), null, auto, updater::setAutoCheck)
        val autoInstall by updater.autoInstall.collectAsState()
        if (channel != dev.nitrate.core.update.UpdateChannel.NONE && auto) {
            Toggle(stringResource(Res.string.settings_pages_install_automatically), installNote(updater.canInstallQuietly, desktop), autoInstall, updater::setAutoInstall)
        }
    }
}

/** Under "Install updates automatically": when it happens here, or why this device still asks. */
@Composable
internal fun installNote(quietly: Boolean, desktop: Boolean): String = when {
    !quietly && desktop -> stringResource(Res.string.settings_pages_install_note_desktop_copy)
    !quietly -> stringResource(Res.string.settings_pages_install_note_asks_once)
    desktop -> stringResource(Res.string.settings_pages_install_note_desktop)
    else -> stringResource(Res.string.settings_pages_install_note_quietly)
}

/** Under "Get beta updates": what it means, and that turning it off on a beta build waits for the next stable one. */
@Composable
internal fun betaNote(builtFor: dev.nitrate.core.update.UpdateChannel): String =
    if (builtFor == dev.nitrate.core.update.UpdateChannel.BETA) stringResource(Res.string.settings_pages_beta_note_on_beta) else stringResource(Res.string.settings_pages_beta_note)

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
        Text(stringResource(Res.string.settings_pages_companion_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        ListItem(
            headlineContent = { Text(stringResource(Res.string.settings_pages_companion_version, status.running)) },
            supportingContent = { Text(if (checking) stringResource(Res.string.settings_pages_checking) else note ?: status.summary.text()) },
            trailingContent = {
                OutlinedButton(onClick = { checking = true; scope.launch { note = c.checkCompanionUpdates(); checking = false } }, enabled = !checking) { Text(stringResource(Res.string.settings_pages_check_now)) }
            },
        )
        if (status.restartNeeded) ListItem(
            headlineContent = { Text(stringResource(Res.string.settings_pages_restart_server)) },
            supportingContent = {
                Text(if (status.playing > 0) stringResource(Res.string.settings_pages_restart_playing) else stringResource(Res.string.settings_pages_restart_starts_version, status.waiting.toString()))
            },
            trailingContent = { androidx.compose.material3.Button(onClick = { confirming = true }, enabled = status.canRestart) { Text(stringResource(Res.string.settings_pages_restart_now)) } },
        )
    }
    val restartingNote = stringResource(Res.string.settings_pages_restarting)
    if (confirming) NitrateDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(Res.string.settings_pages_restart_confirm_title)) },
        text = { Text(stringResource(Res.string.settings_pages_restart_confirm_text)) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { confirming = false; scope.launch { note = c.restartForCompanionUpdate() ?: restartingNote } }) { Text(stringResource(Res.string.settings_pages_restart)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirming = false }) { Text(stringResource(Res.string.settings_pages_not_now)) } },
    )
}

/** Season lists include episodes you don't have (marked Missing, or with their air date): your server account's setting. */
@Composable
internal fun MissingEpisodesToggle(actions: AppActions) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { on = runCatching { actions.server.showsMissingEpisodes() }.getOrNull() }
    Toggle(stringResource(Res.string.settings_pages_show_missing_episodes), null, on == true) { next ->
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
        Text(stringResource(Res.string.settings_pages_sync_scripts_with), style = MaterialTheme.typography.titleSmall)
        if (!available) Text(
            stringResource(Res.string.companion_required),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    options.forEach { o ->
        Toggle("${o.account.serverName} · ${o.account.userName}", if (o.primary) stringResource(Res.string.settings_pages_primary_server) else stringResource(Res.string.settings_pages_another_server), o.on) { v ->
            shared.setSync(o.account.key, v)
            refresh++
            syncScope.launch { runCatching { shared.autoSync() } }
        }
    }
}

/**
 * Sound → Receiver brand and Receiver model: the receiver or soundbar on this sound output
 * ([dev.nitrate.core.playback.Equipment]). The brand is found where the HDMI name or the network
 * says, else chosen; the model is optional, typed or found on the network. Kept per output.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ReceiverModelLine(
    playback: PlaybackSettings,
    output: dev.nitrate.core.playback.SoundOutput,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    found: suspend () -> List<dev.nitrate.core.receiver.NetworkDevice> = { emptyList() },
) {
    val equipment = dev.nitrate.core.playback.Equipment
    var brandOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var modelOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val brand = playback.receiverBrands[output.key]
    val detected = equipment.foundReceiver(playback, output)
    val model = playback.receiverModels[output.key]
    val other = stringResource(Res.string.settings_pages_receiver_brand_other)
    fun name(b: String) = if (b == equipment.OTHER) other else b
    Column {
        Choice(
            stringResource(Res.string.settings_pages_receiver_brand),
            brand?.let { name(it) } ?: detected?.let { stringResource(Res.string.settings_pages_receiver_brand_found, it) } ?: stringResource(Res.string.settings_pages_receiver_model_not_set),
            output.label.text(),
        ) { brandOpen = true }
        Choice(stringResource(Res.string.settings_pages_receiver_model), model ?: stringResource(Res.string.settings_pages_receiver_model_not_set), output.label.text()) { modelOpen = true }
    }
    if (brandOpen) NitrateSheet(onDismissRequest = { brandOpen = false }) {
        fun choose(b: String?) {
            update { equipment.withReceiverBrand(it, output.key, b) }
            brandOpen = false
        }
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.settings_pages_receiver_brand), style = MaterialTheme.typography.titleLarge)
            ListItem(
                headlineContent = { Text(detected?.let { stringResource(Res.string.settings_pages_receiver_brand_automatic_found, it) } ?: stringResource(Res.string.settings_pages_receiver_brand_automatic)) },
                trailingContent = if (brand == null) { { Text("✓") } } else null,
                modifier = Modifier.clickable { choose(null) },
            )
            NearbyReceivers(found) { d -> update { equipment.withReceiver(it, output.key, d) }; brandOpen = false }
            (equipment.RECEIVERS + equipment.OTHER).forEach { b ->
                ListItem(
                    headlineContent = { Text(name(b)) },
                    trailingContent = if (b == brand) { { Text("✓") } } else null,
                    modifier = Modifier.clickable { choose(b) },
                )
            }
        }
    }
    if (modelOpen) NitrateSheet(onDismissRequest = { modelOpen = false }) {
        var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
        fun choose(m: String) {
            update { equipment.withReceiverModel(it, output.key, m) }
            modelOpen = false
        }
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.settings_pages_receiver_model), style = MaterialTheme.typography.titleLarge)
            androidx.compose.material3.OutlinedTextField(
                query, { query = it }, singleLine = true,
                label = { Text(stringResource(Res.string.settings_pages_receiver_model_enter)) },
                modifier = Modifier.fillMaxWidth(),
            )
            val typed = equipment.tidy(query)
            if (typed.isNotEmpty()) ListItem(headlineContent = { Text(stringResource(Res.string.settings_pages_receiver_model_use, typed)) }, modifier = Modifier.clickable { choose(typed) })
            else NearbyReceivers(found) { d -> update { equipment.withReceiver(it, output.key, d) }; modelOpen = false }
            if (model != null) ListItem(headlineContent = { Text(stringResource(Res.string.settings_pages_receiver_model_none)) }, modifier = Modifier.clickable { choose("") })
        }
    }
}

/** Receivers and soundbars announced on the home network, with their full model numbers. */
@Composable
private fun NearbyReceivers(found: suspend () -> List<dev.nitrate.core.receiver.NetworkDevice>, onChoose: (dev.nitrate.core.receiver.NetworkDevice) -> Unit) {
    val nearby by androidx.compose.runtime.produceState<List<dev.nitrate.core.receiver.NetworkDevice>?>(null) {
        value = found().filter { it.kind != dev.nitrate.core.receiver.DeviceKind.TV }
    }
    if (nearby == null) Text(stringResource(Res.string.settings_pages_receiver_model_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
    nearby.orEmpty().forEach { d ->
        ListItem(
            headlineContent = { Text(d.label) },
            supportingContent = { Text(stringResource(Res.string.settings_pages_receiver_model_on_network, d.name)) },
            modifier = Modifier.clickable { onChoose(d) },
        )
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

/** A theme's name on screen. */
internal fun themeName(theme: dev.nitrate.core.look.AppTheme): org.jetbrains.compose.resources.StringResource = when (theme) {
    dev.nitrate.core.look.AppTheme.GLASS -> Res.string.settings_theme_glass
    dev.nitrate.core.look.AppTheme.MARQUEE -> Res.string.settings_theme_marquee
    dev.nitrate.core.look.AppTheme.EDITORIAL -> Res.string.settings_theme_editorial
    dev.nitrate.core.look.AppTheme.PAPER -> Res.string.settings_theme_paper
    dev.nitrate.core.look.AppTheme.SIGNAL -> Res.string.settings_theme_signal
    dev.nitrate.core.look.AppTheme.DRENCH -> Res.string.settings_theme_drench
    dev.nitrate.core.look.AppTheme.VELVET -> Res.string.settings_theme_velvet
    dev.nitrate.core.look.AppTheme.POSTER_BOARD -> Res.string.settings_theme_poster_board
    dev.nitrate.core.look.AppTheme.ARCHIVE -> Res.string.settings_theme_archive
    dev.nitrate.core.look.AppTheme.SOFT -> Res.string.settings_theme_soft
}
