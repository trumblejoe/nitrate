package dev.nitrate.devicecheck

/**
 * The words the checks look for on Nitrate's screens, by the name of their entry in the TV app's
 * strings files. ScreenWordsTest fails when one is reworded there, so a changed screen is noticed in
 * Build and not on the TV. (Read from here because the shrunk app has no resource names.)
 */
object ScreenWords {
    val entries = mapOf(
        "connect_screen_title" to "Connect to your Jellyfin server",
        "connect_screen_address_placeholder" to "e.g. 192.168.1.20:8096 or jellyfin.example.com",
        "connect_screen_connect" to "Connect",
        "login_screen_title" to "Sign in",
        "login_screen_username" to "Username",
        "login_screen_password" to "Password",
        "profiles_whos_watching" to "Who's watching?",
        "first_run_getting_ready" to "Getting ready…",
        "first_run_skip_rest" to "Skip the rest",
        "first_run_your_setup" to "Your setup",
        "first_run_later" to "Later",
        "first_run_start_watching" to "Start watching",
        "menu_stop_settings" to "Settings",
        "profile_corner_settings" to "Settings",
        "menu_popup_search" to "Search",
        "menu_popup_more" to "More",
        "player_controls_play" to "Play",
        "player_controls_pause" to "Pause",
        "player_controls_position" to "Position",
        "player_screen_audio" to "Audio",
        "player_screen_subtitles" to "Subtitles",
        "up_next_card_play_now" to "Play now",
        "player_screen_info" to "Info",
        "playback_info_panel_title" to "Playback info",
        "player_screen_more" to "More",
        "more_sheet_tab_settings" to "Settings",
    )

    val connect = entries.getValue("connect_screen_title")
    val address = entries.getValue("connect_screen_address_placeholder")
    val connectButton = entries.getValue("connect_screen_connect")
    val signIn = entries.getValue("login_screen_title")
    val username = entries.getValue("login_screen_username")
    val password = entries.getValue("login_screen_password")
    val whosWatching = entries.getValue("profiles_whos_watching")
    val gettingReady = entries.getValue("first_run_getting_ready")
    val skipRest = entries.getValue("first_run_skip_rest")
    val yourSetup = entries.getValue("first_run_your_setup")
    val later = entries.getValue("first_run_later")
    val startWatching = entries.getValue("first_run_start_watching")
    val settings = entries.getValue("menu_stop_settings")
    val search = entries.getValue("menu_popup_search")
    val more = entries.getValue("menu_popup_more")
    val play = entries.getValue("player_controls_play")
    val pause = entries.getValue("player_controls_pause")
    val position = entries.getValue("player_controls_position")
    val audio = entries.getValue("player_screen_audio")
    val subtitles = entries.getValue("player_screen_subtitles")
    val playNow = entries.getValue("up_next_card_play_now")
    val info = entries.getValue("player_screen_info")
    val infoOpen = entries.getValue("playback_info_panel_title")
    val playerMore = entries.getValue("player_screen_more")
    val moreOpen = entries.getValue("more_sheet_tab_settings")
}
