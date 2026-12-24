package dev.nitrate.devicecheck

/**
 * The words the checks look for on the phone app's screens, by the name of their entry in its strings
 * files; DeviceCheckLogicTest fails when one is reworded there. (As [ScreenWords] for the TV.)
 */
object PhoneWords {
    val entries = mapOf(
        "auth_screens_connect_title" to "Connect to your Jellyfin server",
        "auth_screens_server_address" to "Server address",
        "auth_screens_username" to "Username",
        "auth_screens_password" to "Password",
        "first_run_setup_getting_ready" to "Getting ready…",
        "first_run_setup_skip_rest" to "Skip the rest",
        "main_screen_tab_home" to "Home",
        "main_screen_tab_library" to "Library",
        "main_screen_tab_settings" to "Settings",
        "main_screen_arrange" to "Arrange",
        "home_screen_search" to "Search",
        "search_screen_title" to "Search",
        "search_screen_back" to "Back",
        "settings_screen_picture_sound" to "Picture & Sound",
        "details_screen_favourite" to "Favourite",
        "player_screen_audio" to "Audio",
        "player_screen_subtitles" to "Subtitles",
        "player_overlays_play_now" to "Play now",
        "ltab_recommended" to "Recommended",
        "ltab_all" to "All",
    )

    val connect = entries.getValue("auth_screens_connect_title")
    val address = entries.getValue("auth_screens_server_address")
    val username = entries.getValue("auth_screens_username")
    val password = entries.getValue("auth_screens_password")
    val gettingReady = entries.getValue("first_run_setup_getting_ready")
    val skipRest = entries.getValue("first_run_setup_skip_rest")
    val home = entries.getValue("main_screen_tab_home")
    val library = entries.getValue("main_screen_tab_library")
    val settings = entries.getValue("main_screen_tab_settings")
    val arrange = entries.getValue("main_screen_arrange")
    val search = entries.getValue("home_screen_search")
    val back = entries.getValue("search_screen_back")
    val pictureSound = entries.getValue("settings_screen_picture_sound")
    val favourite = entries.getValue("details_screen_favourite")
    val audio = entries.getValue("player_screen_audio")
    val subtitles = entries.getValue("player_screen_subtitles")
    val playNow = entries.getValue("player_overlays_play_now")
    val recommended = entries.getValue("ltab_recommended")
    val all = entries.getValue("ltab_all")
}
