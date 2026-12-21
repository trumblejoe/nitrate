package dev.nitrate.core.help

import dev.nitrate.core.settings.SettingsPlace
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/**
 * One part of the playback guide. [tvOnly] parts are left out on phones, [adminOnly] ones for
 * people who aren't the server's admin.
 */
data class GuideSection(
    val id: String,
    val title: Words,
    val intro: Words,
    val steps: List<Words> = emptyList(),
    val tips: List<Words> = emptyList(),
    val tvOnly: Boolean = false,
    val adminOnly: Boolean = false,
) {
    /** The check or setting this part is about, which its card opens; none for the player's and a title's parts. */
    val opens: SettingsPlace? get() = PlaybackGuide.opens[id]
}

/**
 * "Checking how things play": what each of Nitrate's playback tools is for, how to use it, and
 * what to do about the usual problems. Shown in Settings → Tools on both apps (and linked from the
 * tools themselves). Plain words: written for whoever is holding the remote.
 */
object PlaybackGuide {
    val sections: List<GuideSection> = listOf(
        GuideSection(
            "start", words("guide_which_tool_use"),
            words("guide_nitrate_plays_files_they"),
            steps = listOf(
                words("guide_something_looks_sounds_wrong"),
                words("guide_checking_one_title_before"),
                words("guide_checking_whole_library_settings"),
                words("guide_not_sure_whether_your"),
                words("guide_still_having_problems_send"),
            ),
            tips = listOf(words("guide_settings_these_tools_change")),
        ),
        GuideSection(
            "info", words("guide_while_plays_info_path"),
            words("guide_open_player_s_controls"),
            steps = listOf(
                words("guide_read_picture_from_what"),
                words("guide_sound_works_same_way"),
                words("guide_anything_amber_turned_out"),
                words("guide_if_server_converted_you"),
            ),
            tips = listOf(words("guide_app_cannot_see_hdmi")),
        ),
        GuideSection(
            "howitplays", words("guide_before_plays_how_plays"),
            words("guide_title_s_page_how"),
        ),
        GuideSection(
            "overview", words("guide_library_playback_overview"),
            words("guide_settings_tools_library_playback"),
            steps = listOf(
                words("guide_pick_library_top_all"),
                words("guide_counts_tell_you_how"),
                words("guide_open_title_see_why"),
                words("guide_test_sample_plays_one"),
                words("guide_send_server_log_saves"),
            ),
            tips = listOf(words("guide_shared_your_server_s")),
        ),
        GuideSection(
            "testplay", words("guide_test_plays"),
            words("guide_test_play_plays_about"),
            steps = listOf(
                words("guide_watch_tv_receiver_while"),
                words("guide_jumps_ahead_once_partway"),
                words("guide_afterwards_answer_questions_yes"),
                words("guide_choose_test_again_see"),
            ),
            tips = listOf(
                words("guide_smoothness_shows_how_long"),
                words("guide_when_server_converts_server"),
            ),
        ),
        GuideSection(
            "tvcheck", words("guide_tv_receiver_check"),
            words("guide_settings_tools_tv_receiver"),
            steps = listOf(
                words("guide_choose_check_them_all"),
                words("guide_picture_clips_watch_tv"),
                words("guide_sound_clips_watch_receiver"),
                words("guide_say_what_you_saw"),
            ),
            tips = listOf(words("guide_dolby_vision_clip_shows")),
            tvOnly = true,
        ),
        GuideSection(
            "avsync", words("guide_audio_sync_check_your"),
            words("guide_phone_android_iphone_settings"),
            steps = listOf(
                words("guide_open_nitrate_tv_sit"),
                words("guide_choose_start_each_format"),
                words("guide_also_listens_each_speaker"),
                words("guide_choose_save_your_tv"),
                words("guide_results_speakers_use_receiver"),
            ),
            tips = listOf(
                words("guide_tv_flashes_bright_white"),
                words("guide_dts_hd_ma_dts"),
                words("guide_nothing_camera_sees_microphone"),
            ),
        ),
        GuideSection(
            "soundtiming", words("guide_sound_timing_check"),
            words("guide_settings_tools_sound_timing"),
            steps = listOf(
                words("guide_choose_start_leave_runs"),
                words("guide_format_drifted_sent_untouched"),
                words("guide_undo_beside_result_puts"),
            ),
            tips = listOf(words("guide_cannot_hear_delay_stays")),
            tvOnly = true,
        ),
        GuideSection(
            "devicecheck", words("guide_playback_test"),
            words("guide_settings_tools_playback_test"),
            tvOnly = true,
        ),
        GuideSection(
            "washedout", words("guide_hdr_looks_washed_out"),
            words("guide_hdr_picture_badly_converted"),
            steps = listOf(
                words("guide_tone_mapped_sdr_server"),
                words("guide_if_tv_can_show"),
                words("guide_if_really_cannot_server"),
                words("guide_sent_hdr_android_reports"),
            ),
        ),
        GuideSection(
            "nohdr", words("guide_tv_never_shows_hdr"),
            words("guide_device_only_sends_hdr"),
            steps = listOf(
                words("guide_receiver_turn_enhanced_k"),
                words("guide_tv_turn_enhanced_deep"),
                words("guide_use_hdmi_cable_rated"),
                words("guide_device_set_display_s"),
                words("guide_turn_tv_receiver_then"),
            ),
        ),
        GuideSection(
            "surround", words("guide_surround_comes_out_pcm"),
            words("guide_sent_untouched_means_receiver"),
            steps = listOf(
                words("guide_info_s_why_decoded"),
                words("guide_fire_tv_set_display"),
                words("guide_receiver_set_input_s"),
                words("guide_if_only_happens_after"),
            ),
        ),
        GuideSection(
            "stutter", words("guide_stutter_judder_stopping_buffer"),
            words("guide_path_s_smoothness_refresh"),
            steps = listOf(
                words("guide_judder_uneven_motion_slow"),
                words("guide_tired_screen_going_black"),
                words("guide_stops_buffer_network_slower"),
                words("guide_too_slow_real_time"),
                words("guide_many_dropped_frames_software"),
            ),
        ),
        GuideSection(
            "admin", words("guide_server_s_admin"),
            words("guide_you_can_see_how"),
            steps = listOf(
                words("guide_settings_tools_household_devices"),
                words("guide_converted_several_devices_comes"),
                words("guide_server_side_settings_converting"),
                words("guide_logs_sent_from_devices"),
            ),
            adminOnly = true,
        ),
    )

    /** Where each part's card leads, by its id. */
    internal val opens: Map<String, SettingsPlace> = mapOf(
        "start" to SettingsPlace.CHECKUP,
        "overview" to SettingsPlace.OVERVIEW,
        "tvcheck" to SettingsPlace.TV_CHECK,
        "avsync" to SettingsPlace.PHONE_CHECK,
        "soundtiming" to SettingsPlace.SOUND_TIMING,
        "devicecheck" to SettingsPlace.PLAYBACK_TEST,
        "washedout" to SettingsPlace.TV_CHECK,
        "nohdr" to SettingsPlace.TV_CHECK,
        "surround" to SettingsPlace.SOUND,
        "stutter" to SettingsPlace.SOUND,
        "admin" to SettingsPlace.HOUSEHOLD,
    )

    /** The parts for a device: TV-only parts only on a TV, admin parts only for admins. */
    fun sectionsFor(tv: Boolean, admin: Boolean): List<GuideSection> =
        sections.filter { (tv || !it.tvOnly) && (admin || !it.adminOnly) }
}
