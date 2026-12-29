package dev.raven.core.settings

import dev.raven.core.words.Words
import dev.raven.core.words.words
/**
 * Where a setting lives: a page of Settings (each app opens it its own way: TV routes, the phone's
 * `SettingsPage`s and routes). [path] is how it reads in a search result ("Display › Effects").
 */
enum class SettingsPlace(val path: Words) {
SOUND(words("splace_sound")),
SOUND_EQUIPMENT(words("splace_sound_equipment")),
SOUND_ADVANCED(words("splace_sound_advanced")),
SUBTITLES(words("splace_subtitles")),
DISPLAY(words("splace_display")),
DISPLAY_SHOWN(words("splace_display_shown")),
DISPLAY_DETAILS(words("splace_display_details")),
DISPLAY_EFFECTS(words("splace_display_effects")),
/** The TV's: Customize, on Home or on a film's or show's page ([CUSTOMIZE_TITLES]), opened where the setting is. */
CUSTOMIZE(words("splace_customize")),
CUSTOMIZE_GUIDE(words("splace_customize")),
CUSTOMIZE_STYLE(words("splace_customize_style")),
CUSTOMIZE_STYLE_FINE(words("splace_customize_style_fine")),
CUSTOMIZE_LAYOUT(words("splace_customize_layout")),
CUSTOMIZE_LAYOUT_FINE(words("splace_customize_layout_fine")),
CUSTOMIZE_ROWS(words("splace_customize_rows")),
CUSTOMIZE_ROWS_FINE(words("splace_customize_rows_fine")),
CUSTOMIZE_INFORMATION_FINE(words("splace_customize_information_fine")),
CUSTOMIZE_ATMOSPHERE(words("splace_customize_atmosphere")),
CUSTOMIZE_TITLES(words("splace_customize_titles")),
CUSTOMIZE_TITLES_PARTS(words("splace_customize_titles_parts")),
MENU_STOPS(words("splace_menu_stops")),
DISPLAY_PROFILE(words("splace_display_profile")),
WATCHING(words("splace_watching")),
BEFORE_IT_PLAYS(words("splace_before_it_plays")),
NOTIFICATIONS(words("splace_notifications")),
PROFILES(words("splace_profiles")),
FAMILY(words("splace_family")),
SERVERS(words("splace_servers")),
SERVER_SETTINGS(words("splace_server_settings")),
BACKUP(words("splace_backup")),
SETUP(words("splace_setup")),
STATS(words("splace_stats")),
DIARY(words("splace_diary")),
COMING_UP(words("splace_coming_up")),
TRIPS(words("splace_trips")),
PARTNERS(words("splace_partners")),
CATALOGS(words("splace_catalogs")),
REMOTE(words("splace_remote")),
CHECKUP(words("splace_checkup")),
DEVICE_PLAYS(words("splace_device_plays")),
GUIDE(words("splace_guide")),
PLAYBACK_TEST(words("splace_playback_test")),
AUDIO_TEST(words("splace_audio_test")),
TV_CHECK(words("splace_tv_check")),
SOUND_TIMING(words("splace_sound_timing")),
PHONE_CHECK(words("splace_phone_check")),
OVERVIEW(words("splace_overview")),
SPEED_CHECK(words("splace_speed_check")),
QUERY_ANALYZER(words("splace_query_analyzer")),
HOUSEHOLD(words("splace_household")),
WATCH_ORDERS(words("splace_watch_orders")),
HEALTH(words("splace_health")),
IMAGES(words("splace_images")),
SPACE(words("splace_space")),
SCHEDULED_TASKS(words("splace_scheduled_tasks")),
SERVER_STATS(words("splace_server_stats")),
SKIP_MARKS(words("splace_skip_marks")),
MANAGE_SERVER(words("splace_manage_server")),
UPDATES(words("splace_updates")),
PLUGINS(words("splace_plugins")),
LICENCES(words("splace_licences")),
/** The TV's only: its Appstore copy needs the policy in the app. */
PRIVACY(words("splace_privacy")),
}

/** Which app has a setting. */
enum class SettingsOn { BOTH, TV, PHONE }

/**
 * One searchable setting: its name as the page shows it, where it is, and other words people might
 * type for it ([words]: what it's about, older names, the formats it covers).
 */
data class SettingEntry(
    val title: Words,
    val place: SettingsPlace,
    val words: Words = Words.NONE,
    val on: SettingsOn = SettingsOn.BOTH,
    val adminOnly: Boolean = false,
    /** Where the TV has it, when that isn't where the phone does. */
    val tvPlace: SettingsPlace? = null,
)

/**
 * Settings search: every setting (and settings page) by name and the words around it, for the
 * search box at the top of Settings on both apps. Keep it in step when a setting is added, renamed
 * or moved; each app maps [SettingsPlace] to its own page.
 */
object SettingsSearch {
    private val B = SettingsOn.BOTH
    private val T = SettingsOn.TV
    private val P = SettingsOn.PHONE

    val entries: List<SettingEntry> = listOf(
        // Picture & Sound
        SettingEntry(words("ssearch_picture_sound"), SettingsPlace.SOUND, words("ssearch_picture_sound_find")),
        SettingEntry(words("ssearch_sound_normal_clearer_dialogue"), SettingsPlace.SOUND, words("ssearch_sound_normal_clearer_dialogue_find")),
        SettingEntry(words("ssearch_your_equipment"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_your_equipment_find")),
        SettingEntry(words("ssearch_speakers"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_speakers_find")),
        SettingEntry(words("ssearch_music_loudness"), SettingsPlace.SOUND, words("ssearch_music_loudness_find")),
        SettingEntry(words("ssearch_audio_sync"), SettingsPlace.SOUND, words("ssearch_audio_sync_find")),
        SettingEntry(words("ssearch_keep_audio_in_sync"), SettingsPlace.SOUND, words("ssearch_keep_audio_in_sync_find")),
        SettingEntry(words("ssearch_dts"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_dts_find")),
        SettingEntry(words("ssearch_receiver_model"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_receiver_model_find")),
        SettingEntry(words("ssearch_your_setup"), SettingsPlace.CHECKUP, words("ssearch_your_setup_find"), T),
        SettingEntry(words("ssearch_what_the_tv_tells"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_what_the_tv_tells_find"), T),
        SettingEntry(words("ssearch_connected"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_connected_find"), T),
        SettingEntry(words("ssearch_tv_model"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_tv_model_find"), T),
        SettingEntry(words("ssearch_receiver_on_the_network"), SettingsPlace.SOUND_EQUIPMENT, words("ssearch_receiver_on_the_network_find"), T),
        SettingEntry(words("ssearch_match_frame_rate"), SettingsPlace.SOUND, words("ssearch_match_frame_rate_find"), T),
        SettingEntry(words("ssearch_stay_at_the_film"), SettingsPlace.SOUND, words("ssearch_stay_at_the_film_find"), T),
        SettingEntry(words("ssearch_how_refresh_rate_works"), SettingsPlace.SOUND, words("ssearch_how_refresh_rate_works_find"), T),
        SettingEntry(words("ssearch_quality_at_home"), SettingsPlace.SOUND, words("ssearch_quality_at_home_find")),
        SettingEntry(words("ssearch_quality_away_from_home"), SettingsPlace.SOUND, words("ssearch_quality_away_from_home_find")),
        SettingEntry(words("ssearch_quality_on_mobile_data"), SettingsPlace.SOUND, words("ssearch_quality_on_mobile_data_find"), P),
        SettingEntry(words("ssearch_lower_the_quality_automatically"), SettingsPlace.SOUND, words("ssearch_lower_the_quality_automatically_find")),
        SettingEntry(words("ssearch_packing_for_a_trip"), SettingsPlace.TRIPS, words("ssearch_packing_for_a_trip_find")),
        // Picture & Sound › Advanced
        SettingEntry(words("ssearch_advanced_playback_settings"), SettingsPlace.SOUND_ADVANCED, words("ssearch_advanced_playback_settings_find")),
        SettingEntry(words("ssearch_formats_automatic_this_device"), SettingsPlace.SOUND_ADVANCED, words("ssearch_formats_automatic_this_device_find")),
        SettingEntry(words("ssearch_tunneled_playback"), SettingsPlace.SOUND_ADVANCED, words("ssearch_tunneled_playback_find"), T),
        SettingEntry(words("ssearch_server_deinterlaces"), SettingsPlace.SOUND_ADVANCED, words("ssearch_server_deinterlaces_find")),
        SettingEntry(words("ssearch_server_converts_at"), SettingsPlace.SOUND_ADVANCED, words("ssearch_server_converts_at_find")),
        SettingEntry(words("ssearch_dolby_vision_profile_7"), SettingsPlace.SOUND_ADVANCED, words("ssearch_dolby_vision_profile_7_find")),
        SettingEntry(words("ssearch_3d_films"), SettingsPlace.SOUND_ADVANCED, words("ssearch_3d_films_find")),
        SettingEntry(words("ssearch_maximum_resolution"), SettingsPlace.SOUND_ADVANCED, words("ssearch_maximum_resolution_find")),
        SettingEntry(words("ssearch_allow_direct_play"), SettingsPlace.SOUND_ADVANCED, words("ssearch_allow_direct_play_find")),
        SettingEntry(words("ssearch_allow_direct_stream"), SettingsPlace.SOUND_ADVANCED, words("ssearch_allow_direct_stream_find")),
        SettingEntry(words("ssearch_lossless_and_object_audio"), SettingsPlace.SOUND_ADVANCED, words("ssearch_lossless_and_object_audio_find"), T),
        // Subtitles
        SettingEntry(words("ssearch_subtitles"), SettingsPlace.SUBTITLES, words("ssearch_subtitles_find")),
        SettingEntry(words("ssearch_subtitle_size"), SettingsPlace.SUBTITLES, words("ssearch_subtitle_size_find")),
        SettingEntry(words("ssearch_subtitle_colour"), SettingsPlace.SUBTITLES, words("ssearch_subtitle_colour_find")),
        SettingEntry(words("ssearch_subtitle_background"), SettingsPlace.SUBTITLES, words("ssearch_subtitle_background_find")),
        SettingEntry(words("ssearch_subtitle_edges"), SettingsPlace.SUBTITLES, words("ssearch_subtitle_edges_find")),
        SettingEntry(words("ssearch_subtitle_height_from_bottom"), SettingsPlace.SUBTITLES, words("ssearch_subtitle_height_from_bottom_find")),
        SettingEntry(words("ssearch_styled_subtitles_ass_ssa"), SettingsPlace.SUBTITLES, words("ssearch_styled_subtitles_ass_ssa_find")),
        SettingEntry(words("ssearch_server_burns_it_in"), SettingsPlace.SOUND_ADVANCED, words("ssearch_server_burns_it_in_find")),
        // Display
        SettingEntry(words("ssearch_display"), SettingsPlace.DISPLAY, words("ssearch_display_find")),
        SettingEntry(words("ssearch_customize"), SettingsPlace.CUSTOMIZE, words("ssearch_customize_find"), T),
        SettingEntry(words("ssearch_customize_guide"), SettingsPlace.CUSTOMIZE_GUIDE, words("ssearch_customize_guide_find"), T),
        SettingEntry(words("ssearch_style"), SettingsPlace.DISPLAY, words("ssearch_style_find"), tvPlace = SettingsPlace.CUSTOMIZE_STYLE),
        SettingEntry(words("ssearch_easy_mode"), SettingsPlace.DISPLAY, words("ssearch_easy_mode_find")),
        SettingEntry(words("ssearch_true_black"), SettingsPlace.DISPLAY, words("ssearch_true_black_find"), tvPlace = SettingsPlace.CUSTOMIZE_STYLE_FINE),
        SettingEntry(words("ssearch_screensaver"), SettingsPlace.DISPLAY, words("ssearch_screensaver_find"), T),
        SettingEntry(words("ssearch_clock"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_clock_find"), T),
        SettingEntry(words("ssearch_menu"), SettingsPlace.DISPLAY, words("ssearch_menu_find"), T),
        SettingEntry(words("ssearch_menu_stops"), SettingsPlace.MENU_STOPS, words("ssearch_menu_stops_find"), T),
        SettingEntry(words("ssearch_menu_groups"), SettingsPlace.MENU_STOPS, words("ssearch_menu_groups_find"), T),
        SettingEntry(words("ssearch_more_page"), SettingsPlace.MENU_STOPS, words("ssearch_more_page_find"), T),
        SettingEntry(words("ssearch_playlists_in_the_menu"), SettingsPlace.DISPLAY, words("ssearch_playlists_in_the_menu_find"), T),
        SettingEntry(words("ssearch_pages"), SettingsPlace.CUSTOMIZE_ROWS, words("ssearch_pages_find"), T),
        SettingEntry(words("ssearch_page_themes_and_backgrounds"), SettingsPlace.CUSTOMIZE_ATMOSPHERE, words("ssearch_page_themes_and_backgrounds_find"), T),
        SettingEntry(words("ssearch_looks_layout_presets"), SettingsPlace.CUSTOMIZE_LAYOUT, words("ssearch_looks_layout_presets_find"), T),
        SettingEntry(words("ssearch_default_layout"), SettingsPlace.CUSTOMIZE_LAYOUT, words("ssearch_default_layout_find"), T),
        SettingEntry(words("ssearch_caption_corner_and_size"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_caption_corner_and_size_find"), T),
        SettingEntry(words("ssearch_row_position_and_length"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_row_position_and_length_find"), T),
        SettingEntry(words("ssearch_focus_style"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_focus_style_find"), T),
        SettingEntry(words("ssearch_card_corners_and_spacing"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_card_corners_and_spacing_find"), T),
        SettingEntry(words("ssearch_caption_box"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_caption_box_find"), T),
        SettingEntry(words("ssearch_which_row_this_is"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_which_row_this_is_find"), T),
        SettingEntry(words("ssearch_a_z_bar"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_a_z_bar_find"), T),
        SettingEntry(words("ssearch_library_list_layout"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_library_list_layout_find"), T),
        SettingEntry(words("ssearch_up_down_along_the"), SettingsPlace.CUSTOMIZE_LAYOUT_FINE, words("ssearch_up_down_along_the_find"), T),
        SettingEntry(words("ssearch_effects"), SettingsPlace.DISPLAY_EFFECTS, words("ssearch_effects_find"), T),
        SettingEntry(words("ssearch_holiday_effects_and_their"), SettingsPlace.DISPLAY_EFFECTS, words("ssearch_holiday_effects_and_their_find"), T),
        SettingEntry(words("ssearch_reduce_motion"), SettingsPlace.DISPLAY_EFFECTS, words("ssearch_reduce_motion_find"), T),
        SettingEntry(words("ssearch_display_profile"), SettingsPlace.DISPLAY_PROFILE, words("ssearch_display_profile_find"), T),
        // What's shown
        SettingEntry(words("ssearch_what_s_shown"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_what_s_shown_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_ratings"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_ratings_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_end_time"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_end_time_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_descriptions"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_descriptions_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_cast"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_cast_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_more_like_this"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_more_like_this_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_details_pages"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_details_pages_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES),
        SettingEntry(words("ssearch_airing"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_airing_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_network_and_creators"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_network_and_creators_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_watched_so_far"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_watched_so_far_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_cast_so_far"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_cast_so_far_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_season_facts"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_season_facts_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_specials_in_their_season"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_specials_in_their_season_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_air_dates"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_air_dates_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_episode_ratings"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_episode_ratings_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_chapters"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_chapters_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_episode_credits"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_episode_credits_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_previous_and_next"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_previous_and_next_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_technical_details"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_technical_details_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_time_left"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_time_left_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_watch_history"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_watch_history_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_finish_time"), SettingsPlace.DISPLAY_DETAILS, words("ssearch_finish_time_find"), tvPlace = SettingsPlace.CUSTOMIZE_TITLES_PARTS),
        SettingEntry(words("ssearch_logos"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_logos_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_episode_pictures"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_episode_pictures_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_progress_on_cards"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_progress_on_cards_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_watched_marks"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_watched_marks_find"), tvPlace = SettingsPlace.CUSTOMIZE_INFORMATION_FINE),
        SettingEntry(words("ssearch_titles_under_cards"), SettingsPlace.DISPLAY_SHOWN, words("ssearch_titles_under_cards_find"), tvPlace = SettingsPlace.CUSTOMIZE_ROWS_FINE),
        SettingEntry(words("ssearch_in_progress_labels"), SettingsPlace.DISPLAY, words("ssearch_in_progress_labels_find"), tvPlace = SettingsPlace.CUSTOMIZE_ROWS_FINE),
        SettingEntry(words("ssearch_group_chat"), SettingsPlace.WATCHING, words("ssearch_group_chat_find")),
        // While watching
        SettingEntry(words("ssearch_while_watching"), SettingsPlace.WATCHING, words("ssearch_while_watching_find")),
        SettingEntry(words("ssearch_before_it_plays"), SettingsPlace.BEFORE_IT_PLAYS, words("ssearch_before_it_plays_find"), T),
        SettingEntry(words("ssearch_skip_to_scenes_in"), SettingsPlace.WATCHING, words("ssearch_skip_to_scenes_in_find")),
        SettingEntry(words("ssearch_last_time_recaps"), SettingsPlace.WATCHING, words("ssearch_last_time_recaps_find")),
        SettingEntry(words("ssearch_hide_spoilers"), SettingsPlace.WATCHING, words("ssearch_hide_spoilers_find")),
        SettingEntry(words("ssearch_audio_description"), SettingsPlace.WATCHING, words("ssearch_audio_description_find")),
        SettingEntry(words("ssearch_theme_music"), SettingsPlace.WATCHING, words("ssearch_theme_music_find")),
        SettingEntry(words("ssearch_theme_videos"), SettingsPlace.WATCHING, words("ssearch_theme_videos_find")),
        SettingEntry(words("ssearch_title_themes"), SettingsPlace.WATCHING, words("ssearch_title_themes_find")),
        SettingEntry(words("ssearch_still_watching"), SettingsPlace.WATCHING, words("ssearch_still_watching_find")),
        SettingEntry(words("ssearch_picture_in_picture"), SettingsPlace.WATCHING, words("ssearch_picture_in_picture_find")),
        SettingEntry(words("ssearch_show_missing_episodes"), SettingsPlace.WATCHING, words("ssearch_show_missing_episodes_find")),
        // Notifications (phone)
        SettingEntry(words("ssearch_notifications"), SettingsPlace.NOTIFICATIONS, words("ssearch_notifications_find"), P),
        SettingEntry(words("ssearch_new_episodes"), SettingsPlace.NOTIFICATIONS, words("ssearch_new_episodes_find"), P),
        SettingEntry(words("ssearch_new_seasons"), SettingsPlace.NOTIFICATIONS, words("ssearch_new_seasons_find"), P),
        SettingEntry(words("ssearch_group_watch_session_reminders"), SettingsPlace.NOTIFICATIONS, words("ssearch_group_watch_session_reminders_find"), P),
        // Account & servers
        SettingEntry(words("ssearch_switch_user"), SettingsPlace.PROFILES, words("ssearch_switch_user_find")),
        SettingEntry(words("ssearch_locked_titles"), SettingsPlace.FAMILY, words("ssearch_locked_titles_find")),
        SettingEntry(words("ssearch_parent_pin"), SettingsPlace.FAMILY, words("ssearch_parent_pin_find")),
        SettingEntry(words("ssearch_servers"), SettingsPlace.SERVERS, words("ssearch_servers_find")),
        SettingEntry(words("ssearch_server_side_settings"), SettingsPlace.SERVER_SETTINGS, words("ssearch_server_side_settings_find"), T),
        SettingEntry(words("ssearch_device_backup"), SettingsPlace.BACKUP, words("ssearch_device_backup_find")),
        SettingEntry(words("ssearch_set_up_this_device"), SettingsPlace.SETUP, words("ssearch_set_up_this_device_find")),
        // Your watching
        SettingEntry(words("ssearch_your_year"), SettingsPlace.STATS, words("ssearch_your_year_find")),
        SettingEntry(words("ssearch_watch_diary"), SettingsPlace.DIARY, words("ssearch_watch_diary_find")),
        SettingEntry(words("ssearch_coming_up"), SettingsPlace.COMING_UP, words("ssearch_coming_up_find")),
        SettingEntry(words("ssearch_watch_groups"), SettingsPlace.PARTNERS, words("ssearch_watch_groups_find")),
        SettingEntry(words("ssearch_comic_catalogs"), SettingsPlace.CATALOGS, words("ssearch_comic_catalogs_find")),
        SettingEntry(words("ssearch_control_a_device"), SettingsPlace.REMOTE, words("ssearch_control_a_device_find"), P),
        // Tools
        SettingEntry(words("ssearch_what_this_device_plays"), SettingsPlace.DEVICE_PLAYS, words("ssearch_what_this_device_plays_find")),
        SettingEntry(words("ssearch_checkup"), SettingsPlace.CHECKUP, words("ssearch_checkup_find")),
        SettingEntry(words("ssearch_checking_how_things_play"), SettingsPlace.GUIDE, words("ssearch_checking_how_things_play_find")),
        SettingEntry(words("ssearch_playback_test"), SettingsPlace.PLAYBACK_TEST, words("ssearch_playback_test_find"), T),
        SettingEntry(words("ssearch_audio_channel_test"), SettingsPlace.AUDIO_TEST, words("ssearch_audio_channel_test_find"), T),
        SettingEntry(words("ssearch_tv_receiver_check"), SettingsPlace.TV_CHECK, words("ssearch_tv_receiver_check_find"), T),
        // One page for both phone checks; their old names still find it.
        SettingEntry(words("ssearch_check_with_your_phone"), SettingsPlace.PHONE_CHECK, words("ssearch_check_with_your_phone_find"), P),
        SettingEntry(words("ssearch_sound_timing_check"), SettingsPlace.SOUND_TIMING, words("ssearch_sound_timing_check_find"), T),
        SettingEntry(words("ssearch_library_playback_overview"), SettingsPlace.OVERVIEW, words("ssearch_library_playback_overview_find")),
        SettingEntry(words("ssearch_server_speed_check"), SettingsPlace.SPEED_CHECK, words("ssearch_server_speed_check_find"), T),
        SettingEntry(words("ssearch_query_analyzer"), SettingsPlace.QUERY_ANALYZER, words("ssearch_query_analyzer_find")),
        SettingEntry(words("ssearch_watch_orders"), SettingsPlace.WATCH_ORDERS, words("ssearch_watch_orders_find"), adminOnly = true),
        SettingEntry(words("ssearch_household_devices"), SettingsPlace.HOUSEHOLD, words("ssearch_household_devices_find"), adminOnly = true),
        SettingEntry(words("ssearch_library_health"), SettingsPlace.HEALTH, words("ssearch_library_health_find"), adminOnly = true),
        SettingEntry(words("ssearch_library_images_overview"), SettingsPlace.IMAGES, words("ssearch_library_images_overview_find"), adminOnly = true),
        SettingEntry(words("ssearch_server_stats"), SettingsPlace.SERVER_STATS, words("ssearch_server_stats_find"), adminOnly = true),
        SettingEntry(words("ssearch_free_up_space"), SettingsPlace.SPACE, words("ssearch_free_up_space_find"), adminOnly = true),
        SettingEntry(words("ssearch_scheduled_tasks"), SettingsPlace.SCHEDULED_TASKS, words("ssearch_scheduled_tasks_find"), adminOnly = true),
        SettingEntry(words("ssearch_unwanted_tracks"), SettingsPlace.SCHEDULED_TASKS, words("ssearch_unwanted_tracks_find"), adminOnly = true),
        SettingEntry(words("ssearch_skip_marks"), SettingsPlace.SKIP_MARKS, words("ssearch_skip_marks_find"), adminOnly = true),
        SettingEntry(words("ssearch_manage_server"), SettingsPlace.MANAGE_SERVER, words("ssearch_manage_server_find"), adminOnly = true),
        // About
        SettingEntry(words("ssearch_updates"), SettingsPlace.UPDATES, words("ssearch_updates_find")),
        SettingEntry(words("ssearch_plugins"), SettingsPlace.PLUGINS, words("ssearch_plugins_find")),
        SettingEntry(words("ssearch_open_source_licences"), SettingsPlace.LICENCES, words("ssearch_open_source_licences_find")),
        SettingEntry(words("ssearch_privacy_policy"), SettingsPlace.PRIVACY, words("ssearch_privacy_policy_find"), T),
    )

    /**
     * The settings matching [query] on this app ([tv]), best first: every word typed must start a word
     * of the setting's name, its page or its other words; names matching come before the rest. [say] gives
     * each name, page and its other words in the app's language, so what's typed matches what's shown.
     */
    fun find(query: String, tv: Boolean, admin: Boolean = false, limit: Int = 12, say: (Words) -> String): List<SettingEntry> {
        val typed = tokens(query)
        if (typed.isEmpty()) return emptyList()
        return entries
            .filter { it.on == SettingsOn.BOTH || (it.on == SettingsOn.TV) == tv }
            .filter { admin || !it.adminOnly }
            .map { e -> e.tvPlace?.takeIf { tv }?.let { e.copy(place = it) } ?: e }
            .mapNotNull { e ->
                val title = tokens(say(e.title))
                val all = title + tokens(say(e.place.path)) + tokens(say(e.words))
                if (!typed.all { t -> all.any { it.startsWith(t) } }) return@mapNotNull null
                // Names first: how many typed words start a word of the name, then whether the name starts with the first.
                val inTitle = typed.count { t -> title.any { it.startsWith(t) } }
                val starts = if (title.firstOrNull()?.startsWith(typed.first()) == true) 1 else 0
                e to (inTitle * 10 + starts * 5 - title.size)
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(limit)
    }

    /** Every name, page and set of other words, for the apps to put in their language before searching. */
    val allWords: List<Words> by lazy { (entries.flatMap { listOf(it.title, it.words) } + SettingsPlace.entries.map { it.path }).distinct() }

    private fun tokens(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}.:]+")).map { it.trim('.', ':') }.filter { it.isNotEmpty() }
}
