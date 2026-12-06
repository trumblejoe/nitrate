package dev.nitrate.core.settings

/**
 * Where a setting lives: a page of Settings (each app opens it its own way: TV routes, the phone's
 * `SettingsPage`s and routes). [path] is how it reads in a search result ("Display › Effects").
 */
enum class SettingsPlace(val path: String) {
    SOUND("Picture & Sound"),
    SOUND_ADVANCED("Picture & Sound › Advanced"),
    SUBTITLES("Subtitles"),
    DISPLAY("Display"),
    DISPLAY_LAYOUT("Display › Default Layout"),
    DISPLAY_SHOWN("Display › What's shown"),
    DISPLAY_DETAILS("Display › Details pages"),
    DISPLAY_EFFECTS("Display › Effects"),
    DISPLAY_PAGES("Display › Pages"),
    MENU_STOPS("Display › Menu stops"),
    DISPLAY_PROFILE("Display profile"),
    WATCHING("While watching"),
    BEFORE_IT_PLAYS("While watching › Before it plays"),
    NOTIFICATIONS("Notifications"),
    PROFILES("Account › Switch user"),
    FAMILY("Account › Family"),
    SERVERS("Account › Servers"),
    SERVER_SETTINGS("Account › Server-side settings"),
    BACKUP("Account › Device backup"),
    SETUP("Account › Set up this device again"),
    STATS("Your watching › Your year"),
    DIARY("Your watching › Watch diary"),
    TRIPS("Your watching › Packing for a trip"),
    PARTNERS("Your watching › Watch groups"),
    CATALOGS("Your watching › Comic catalogs"),
    REMOTE("Your watching › Control a device"),
    CHECKUP("Tools › Checkup"),
    DEVICE_PLAYS("Tools › What this device plays"),
    GUIDE("Tools › Checking how things play"),
    PLAYBACK_TEST("Tools › Playback test"),
    AUDIO_TEST("Tools › Audio channel test"),
    TV_CHECK("Tools › TV & receiver check"),
    SOUND_TIMING("Tools › Sound Timing Check"),
    PHONE_CHECK("Tools › Check with your phone"),
    OVERVIEW("Tools › Library playback overview"),
    SPEED_CHECK("Tools › Server speed check"),
    QUERY_ANALYZER("Tools › Query analyzer"),
    HOUSEHOLD("Tools › Household devices"),
    HEALTH("Tools › Library health"),
    IMAGES("Tools › Library images overview"),
    SKIP_MARKS("Tools › Skip marks"),
    WAYS("Tools › Starting ways of watching"),
    MANAGE_SERVER("Tools › Manage server"),
    UPDATES("About › Updates"),
    PLUGINS("About › Plugins"),
    LICENCES("About › Open-source licences"),
}

/** Which app has a setting. */
enum class SettingsOn { BOTH, TV, PHONE }

/**
 * One searchable setting: its name as the page shows it, where it is, and other words people might
 * type for it ([words]: what it's about, older names, the formats it covers).
 */
data class SettingEntry(
    val title: String,
    val place: SettingsPlace,
    val words: String = "",
    val on: SettingsOn = SettingsOn.BOTH,
    val adminOnly: Boolean = false,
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
        SettingEntry("Picture & Sound", SettingsPlace.SOUND, "audio video playback quality"),
        SettingEntry("Sound: Normal, Clearer dialogue, Night", SettingsPlace.SOUND, "night mode dialogue boost voices quiet loud compress"),
        SettingEntry("Speakers", SettingsPlace.SOUND, "upmix stereo surround 5.1 7.1 receiver soundbar keep stereo layout"),
        SettingEntry("Music loudness", SettingsPlace.SOUND, "levelling normalization volume album songs"),
        SettingEntry("Audio sync", SettingsPlace.SOUND, "delay lip sync lag offset out of step"),
        SettingEntry("Keep audio in sync", SettingsPlace.SOUND, "line up drift drifting out of sync resync re-sync passthrough receiver dts lip"),
        SettingEntry("DTS", SettingsPlace.SOUND, "dts-hd dts:x core passthrough receiver decode drift out of sync master audio"),
        SettingEntry("Receiver model", SettingsPlace.SOUND, "receiver soundbar avr amplifier model denon marantz yamaha sony sonos samsung lg"),
        SettingEntry("Your setup", SettingsPlace.SOUND, "setup summary picture hdr sound verdict working nothing to fix 4k lossless receiver tv straight in test", T),
        SettingEntry("What the TV tells the box", SettingsPlace.SOUND, "edid hdmi report sheet hdr10 display capabilities compare receiver tv straight", T),
        SettingEntry("Connected", SettingsPlace.SOUND, "wiring hdmi arc earc how it's connected plugged into receiver tv soundbar passthrough chain", T),
        SettingEntry("TV model", SettingsPlace.SOUND, "television tv model lg samsung sony tcl hisense oled qled panel display", T),
        SettingEntry("Receiver on the network", SettingsPlace.SOUND, "denon marantz yamaha onkyo pioneer integra avr amplifier what it plays signal format network", T),
        SettingEntry("Match frame rate", SettingsPlace.SOUND, "refresh rate judder 24p 23.976 hz display mode", T),
        SettingEntry("Stay at the film's rate", SettingsPlace.SOUND, "refresh rate hold keep afterwards", T),
        SettingEntry("How refresh rate works", SettingsPlace.SOUND, "refresh rate judder black screen", T),
        SettingEntry("Quality at home", SettingsPlace.SOUND, "maximum bitrate quality limit network buffering convert"),
        SettingEntry("Quality away from home", SettingsPlace.SOUND, "travel travelling hotel slow internet vpn remote bitrate auto speed buffering"),
        SettingEntry("Quality on mobile data", SettingsPlace.SOUND, "cellular 4g 5g lte hotspot metered data plan bitrate auto", P),
        SettingEntry("Lower the quality automatically", SettingsPlace.SOUND, "buffering stalls keeps buffering slow travel hotel"),
        SettingEntry("Packing for a trip", SettingsPlace.TRIPS, "travel travelling holiday vacation offline downloads plan pack flight hotel"),
        // Picture & Sound › Advanced
        SettingEntry("Advanced playback settings", SettingsPlace.SOUND_ADVANCED, "troubleshooting formats fixes"),
        SettingEntry("Formats (Automatic / This device / Server converts)", SettingsPlace.SOUND_ADVANCED, "codecs hevc av1 h264 vc-1 vc1 mpeg-2 hdr hdr10 dolby vision override capabilities always convert software decoding tone mapping tonemap hdr to sdr"),
        SettingEntry("Tunneled playback", SettingsPlace.SOUND_ADVANCED, "tunneling tunnel", T),
        SettingEntry("Server deinterlaces", SettingsPlace.SOUND_ADVANCED, "interlaced deinterlace 1080i combing comb"),
        SettingEntry("Server converts at", SettingsPlace.SOUND_ADVANCED, "conversion size transcode resolution 4k 1080p 720p downscale server load"),
        SettingEntry("Dolby Vision profile 7 as 8.1", SettingsPlace.SOUND_ADVANCED, "dv uhd blu-ray fel mel convert"),
        SettingEntry("3D films", SettingsPlace.SOUND_ADVANCED, "side by side top and bottom mvc"),
        SettingEntry("Maximum resolution", SettingsPlace.SOUND_ADVANCED, "4k 1080p limit height"),
        SettingEntry("Allow direct play", SettingsPlace.SOUND_ADVANCED, "transcode convert"),
        SettingEntry("Allow direct stream", SettingsPlace.SOUND_ADVANCED, "remux repackage"),
        SettingEntry("Lossless and object audio", SettingsPlace.SOUND_ADVANCED, "truehd dts-hd dts:x atmos passthrough bitstream", T),
        // Subtitles
        SettingEntry("Subtitles", SettingsPlace.SUBTITLES, "captions cc"),
        SettingEntry("Subtitle size", SettingsPlace.SUBTITLES, "text size bigger smaller captions"),
        SettingEntry("Subtitle colour", SettingsPlace.SUBTITLES, "color yellow white captions"),
        SettingEntry("Subtitle background", SettingsPlace.SUBTITLES, "box shadow captions"),
        SettingEntry("Subtitle edges", SettingsPlace.SUBTITLES, "outline drop shadow captions"),
        SettingEntry("Subtitle height from bottom", SettingsPlace.SUBTITLES, "position raise captions"),
        SettingEntry("Styled subtitles (ASS/SSA)", SettingsPlace.SUBTITLES, "anime fonts karaoke signs libass"),
        SettingEntry("Server burns it in", SettingsPlace.SUBTITLES, "subtitles burn burned PGS VobSub DVD Blu-ray SRT WebVTT ASS not drawn missing"),
        // Display
        SettingEntry("Display", SettingsPlace.DISPLAY, "look appearance"),
        SettingEntry("Easy mode", SettingsPlace.DISPLAY, "simple bigger text accessibility elderly"),
        SettingEntry("True black", SettingsPlace.DISPLAY, "oled dark background"),
        SettingEntry("Screensaver", SettingsPlace.DISPLAY, "ambient idle minutes", T),
        SettingEntry("Clock", SettingsPlace.DISPLAY, "time", T),
        SettingEntry("Menu", SettingsPlace.DISPLAY, "rail bar dial overlay pop-up popup placement fade in black menu side", T),
        SettingEntry("Menu stops", SettingsPlace.MENU_STOPS, "menu items order comics channels radial dial hide hidden", T),
        SettingEntry("Menu groups", SettingsPlace.MENU_STOPS, "group libraries together anime kids folder split rename", T),
        SettingEntry("More page", SettingsPlace.MENU_STOPS, "more stops out of the menu collections playlists switch user", T),
        SettingEntry("Playlists in the menu or on Home", SettingsPlace.DISPLAY_PAGES, "pin playlist home tab menu stop unpin", T),
        SettingEntry("Pages", SettingsPlace.DISPLAY_PAGES, "home rows library tabs page themes backgrounds custom pages edit", T),
        SettingEntry("Page themes and backgrounds", SettingsPlace.DISPLAY_PAGES, "theme scene background gradient colour roses poetry", T),
        SettingEntry("Looks (layout presets)", SettingsPlace.DISPLAY_LAYOUT, "preset cinematic classic compact minimal style", T),
        SettingEntry("Default Layout", SettingsPlace.DISPLAY_LAYOUT, "every page layout for every page arrangement full art rows one at a time stacked", T),
        SettingEntry("Caption corner and size", SettingsPlace.DISPLAY_LAYOUT, "caption title position compact minimal logo", T),
        SettingEntry("Row position and length", SettingsPlace.DISPLAY_LAYOUT, "bottom top left right column part way", T),
        SettingEntry("Tab style", SettingsPlace.DISPLAY_LAYOUT, "tabs chips underline pill neon marquee film strip", T),
        SettingEntry("Focus style", SettingsPlace.DISPLAY_LAYOUT, "grow outline glow lift highlight", T),
        SettingEntry("Card corners and spacing", SettingsPlace.DISPLAY_LAYOUT, "rounded square tight roomy gap", T),
        SettingEntry("Caption box", SettingsPlace.DISPLAY_LAYOUT, "contrast readable dark box", T),
        SettingEntry("Which row this is", SettingsPlace.DISPLAY_LAYOUT, "row marker 3 / 9", T),
        SettingEntry("A–Z bar", SettingsPlace.DISPLAY_LAYOUT, "letters alphabet jump", T),
        SettingEntry("Stationary title details", SettingsPlace.DISPLAY_LAYOUT, "library list all tab grid fixed scrolling posters details logo description top layout", T),
        SettingEntry("Up/Down along the row", SettingsPlace.DISPLAY_LAYOUT, "d-pad navigation full art", T),
        SettingEntry("Effects", SettingsPlace.DISPLAY_EFFECTS, "animations themes reduce motion amount card effects", T),
        SettingEntry("Holiday effects and their dates", SettingsPlace.DISPLAY_EFFECTS, "occasions seasonal christmas halloween easter thanksgiving new year festivus dates", T),
        SettingEntry("Reduce motion", SettingsPlace.DISPLAY_EFFECTS, "still animations", T),
        SettingEntry("Display profile", SettingsPlace.DISPLAY_PROFILE, "profiles tv phone tablet import radial menu", T),
        // What's shown
        SettingEntry("What's shown", SettingsPlace.DISPLAY_SHOWN, "ratings badges facts"),
        SettingEntry("Ratings", SettingsPlace.DISPLAY_SHOWN, "stars critic score age rating"),
        SettingEntry("End time", SettingsPlace.DISPLAY_SHOWN, "ends at finish clock runtime"),
        SettingEntry("Descriptions", SettingsPlace.DISPLAY_SHOWN, "overview plot tagline"),
        SettingEntry("Cast", SettingsPlace.DISPLAY_SHOWN, "actors people crew"),
        SettingEntry("More like this", SettingsPlace.DISPLAY_SHOWN, "similar recommendations"),
        SettingEntry("Details pages", SettingsPlace.DISPLAY_DETAILS, "minimal standard everything show season episode page"),
        SettingEntry("Airing", SettingsPlace.DISPLAY_DETAILS, "continuing ended next episode air day time"),
        SettingEntry("Network and creators", SettingsPlace.DISPLAY_DETAILS, "studio channel created by"),
        SettingEntry("Watched so far", SettingsPlace.DISPLAY_DETAILS, "show progress bar count"),
        SettingEntry("Cast so far", SettingsPlace.DISPLAY_DETAILS, "spoilers actors met"),
        SettingEntry("Season facts", SettingsPlace.DISPLAY_DETAILS, "years episodes runtime"),
        SettingEntry("Specials in their season", SettingsPlace.DISPLAY_DETAILS, "special episodes aired"),
        SettingEntry("Air dates", SettingsPlace.DISPLAY_DETAILS, "aired premiere date episode"),
        SettingEntry("Episode ratings", SettingsPlace.DISPLAY_DETAILS, "stars score episode"),
        SettingEntry("Chapters", SettingsPlace.DISPLAY_DETAILS, "chapter scenes play from"),
        SettingEntry("Episode credits", SettingsPlace.DISPLAY_DETAILS, "director writer guest stars"),
        SettingEntry("Previous and next", SettingsPlace.DISPLAY_DETAILS, "episode neighbours before after"),
        SettingEntry("Technical details", SettingsPlace.DISPLAY_DETAILS, "codec resolution hdr audio file size bitrate subtitles"),
        SettingEntry("Time left", SettingsPlace.DISPLAY_DETAILS, "remaining hours"),
        SettingEntry("Watch history", SettingsPlace.DISPLAY_DETAILS, "play count last watched"),
        SettingEntry("Finish time", SettingsPlace.DISPLAY_DETAILS, "ends at end time"),
        SettingEntry("Logos", SettingsPlace.DISPLAY_SHOWN, "title art clearlogo"),
        SettingEntry("Episode pictures", SettingsPlace.DISPLAY_SHOWN, "episode card poster show series screenshot still thumbnail image picture spoiler"),
        SettingEntry("Progress on cards", SettingsPlace.DISPLAY_SHOWN, "bar circle none progress"),
        SettingEntry("Watched marks", SettingsPlace.DISPLAY_SHOWN, "tick check played"),
        SettingEntry("Titles under cards", SettingsPlace.DISPLAY_SHOWN, "names labels"),
        SettingEntry("Continue Watching and Next Up as one row", SettingsPlace.DISPLAY, "combine merge home rows"),
        SettingEntry("Group chat", SettingsPlace.WATCHING, "chat watch group conversation messages player"),
        // While watching
        SettingEntry("While watching", SettingsPlace.WATCHING, "player"),
        SettingEntry("Before it plays", SettingsPlace.BEFORE_IT_PLAYS, "pre-rolls intros trailers cinema mode verses", T),
        SettingEntry("Skip to scenes in the credits", SettingsPlace.WATCHING, "stinger post credits mid credits"),
        SettingEntry("\"Last time\" recaps", SettingsPlace.WATCHING, "recap previously catch up days"),
        SettingEntry("Hide spoilers", SettingsPlace.WATCHING, "blur stills unwatched episodes descriptions"),
        SettingEntry("Audio description", SettingsPlace.WATCHING, "described audio blind narration"),
        SettingEntry("Theme music", SettingsPlace.WATCHING, "theme songs details pages"),
        SettingEntry("\"Still watching?\"", SettingsPlace.WATCHING, "are you still watching sleep autoplay"),
        SettingEntry("Picture-in-picture", SettingsPlace.WATCHING, "pip small window"),
        SettingEntry("Show missing episodes", SettingsPlace.WATCHING, "virtual unaired seasons"),
        // Notifications (phone)
        SettingEntry("Notifications", SettingsPlace.NOTIFICATIONS, "alerts", P),
        SettingEntry("New episodes", SettingsPlace.NOTIFICATIONS, "notify followed shows", P),
        SettingEntry("New seasons", SettingsPlace.NOTIFICATIONS, "notify season premiere", P),
        SettingEntry("Group Watch Session reminders", SettingsPlace.NOTIFICATIONS, "notify watch group party session together postpone tonight", P),
        // Account & servers
        SettingEntry("Switch user", SettingsPlace.PROFILES, "account profile pin who's watching users"),
        SettingEntry("Locked titles", SettingsPlace.FAMILY, "parental lock age rating mature grown-up adult kids children child pg-13 rated hide"),
        SettingEntry("Parent PIN", SettingsPlace.FAMILY, "parental pin family kids children unlock grown-up"),
        SettingEntry("Servers", SettingsPlace.SERVERS, "address url vpn local remote primary connection"),
        SettingEntry("Server-side settings", SettingsPlace.SERVER_SETTINGS, "languages audio language subtitle language permissions jellyfin account", T),
        SettingEntry("Device backup", SettingsPlace.BACKUP, "restore copy settings another device"),
        SettingEntry("Set up this device again", SettingsPlace.SETUP, "first run setup welcome start over speakers copy settings menu tidy"),
        // Your watching
        SettingEntry("Your year", SettingsPlace.STATS, "stats statistics wrapped top shows genres"),
        SettingEntry("Watch diary", SettingsPlace.DIARY, "letterboxd ratings notes log"),
        SettingEntry("Watch groups", SettingsPlace.PARTNERS, "partners together schedule privacy private account watch party group watch session watch now together titles setup"),
        SettingEntry("Comic catalogs", SettingsPlace.CATALOGS, "opds komga kavita calibre clu books"),
        SettingEntry("Control a device", SettingsPlace.REMOTE, "remote tv play on cast", P),
        // Tools
        SettingEntry("What this device plays", SettingsPlace.DEVICE_PLAYS, "reported capabilities android hdmi report edid formats disagree overview what plays codecs hdr sound passthrough"),
        SettingEntry("Checkup", SettingsPlace.CHECKUP, "checks tests run again what to run new since setup undo put back sound picture timing"),
        SettingEntry("Checking how things play", SettingsPlace.GUIDE, "guide help hdr surround stutter troubleshooting"),
        SettingEntry("Playback test", SettingsPlace.PLAYBACK_TEST, "device check samples decoder", T),
        SettingEntry("Audio channel test", SettingsPlace.AUDIO_TEST, "speakers voice each channel surround", T),
        SettingEntry("TV & receiver check", SettingsPlace.TV_CHECK, "hdr dolby vision atmos clips receiver shows", T),
        // One page for both phone checks; their old names still find it.
        SettingEntry("Check with your phone", SettingsPlace.PHONE_CHECK, "audio sync check lip sync out of sync delay phone watches the tv check camera microphone receiver sound hdr highlights black level crushed judder film motion 3:2 refresh measure", P),
        SettingEntry("Sound Timing Check", SettingsPlace.SOUND_TIMING, "drift out of sync lip sync passthrough receiver dts truehd dolby wobble", T),
        SettingEntry("Library playback overview", SettingsPlace.OVERVIEW, "converted transcoded titles test play"),
        SettingEntry("Server speed check", SettingsPlace.SPEED_CHECK, "slow network latency watched unwatched plugins", T),
        SettingEntry("Query analyzer", SettingsPlace.QUERY_ANALYZER, "requests slow server load"),
        SettingEntry("Household devices", SettingsPlace.HOUSEHOLD, "admin devices reports", adminOnly = true),
        SettingEntry("Library health", SettingsPlace.HEALTH, "missing artwork duplicates metadata", adminOnly = true),
        SettingEntry("Library images overview", SettingsPlace.IMAGES, "images pictures artwork posters backdrops logos missing small size space storage disk", adminOnly = true),
        SettingEntry("Skip marks", SettingsPlace.SKIP_MARKS, "skip intro credits outro recap segments detection found missing episodes companion", adminOnly = true),
        SettingEntry("Starting ways of watching", SettingsPlace.WAYS, "subtitles dub dubbed subbed original audio language anime household recommended signs songs companion", adminOnly = true),
        SettingEntry("Manage server", SettingsPlace.MANAGE_SERVER, "libraries tasks users activity admin dashboard", adminOnly = true),
        // About
        SettingEntry("Updates", SettingsPlace.UPDATES, "version new release update"),
        SettingEntry("Plugins", SettingsPlace.PLUGINS, "extras channels partners writing"),
        SettingEntry("Open-source licences", SettingsPlace.LICENCES, "licenses credits ffmpeg"),
    )

    /**
     * The settings matching [query] on this app ([tv]), best first: every word typed must start a word
     * of the setting's name, its page or its other words; names matching come before the rest.
     */
    fun find(query: String, tv: Boolean, admin: Boolean = false, limit: Int = 12): List<SettingEntry> {
        val typed = words(query)
        if (typed.isEmpty()) return emptyList()
        return entries
            .filter { it.on == SettingsOn.BOTH || (it.on == SettingsOn.TV) == tv }
            .filter { admin || !it.adminOnly }
            .mapNotNull { e ->
                val title = words(e.title)
                val all = title + words(e.place.path) + words(e.words)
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

    private fun words(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}.:]+")).map { it.trim('.', ':') }.filter { it.isNotEmpty() }
}
