# Glossary: the words Nitrate uses

One name for each thing, on every app (TV, phone and tablet, iPhone and iPad, Windows), in the Companion's
pages and in the docs. A new screen, string or message uses the term here; where an existing string doesn't,
it moves over as its screen is touched, like the rest of the strings work. Code names may differ (they are
listed so the two can be matched), and stored keys never change for a word's sake (CLAUDE.md).

The first part is the glossary. The second part, "Audit, December 2026", lists the strings that disagree
with it today and the choices still open, with the string names to change. Choices marked **Open** are the
owner's to make; until then, new work avoids both sides of them where it can.

## House style

- **British spelling**: colour, centre, favourite, licence, travelling, programme, grey. Names from elsewhere
  keep their own spelling (Labor Day, a product's name).
- **Sentence case** for everything (buttons, headings, settings, checks), except the names of Jellyfin's own
  rows, which keep Jellyfin's Title Case wherever they name that row: Continue Watching, Next Up, Recently
  Added, Recently Released, Latest, Favourites.
- **Established terms of the field and of Jellyfin** over invented plain words (CLAUDE.md "Words on screen").
- "Audio" for tracks, formats and checks; "sound" only for the Picture & Sound settings and what comes out of
  the speakers.

## Watching

| Term | Means | Not | Code |
|---|---|---|---|
| **Watched** | The user's own mark that they have seen a title, and the group's mark for the group (with the people mark) | Seen, Played, Finished | `played` (Jellyfin) |
| **Unwatched** | Not yet watched | Unplayed, Not seen | |
| **Favourite** / **Favourites** | The user's own favourites (Jellyfin's row: "Favourites") | Favorite, Liked | `favorites` |
| **Resume** | The main button for something under way | Continue, Carry on | |
| **Continue Watching** | Jellyfin's row of titles under way (also its widget and the menu preview) | Continue watching, In progress | `home/continue_watching` |
| **Next Up** | Jellyfin's row of the next episode of each show | Next up, Up next | `home/next_up` |
| **Up next** | What plays after this one: the card at the end of an episode, the listening queue | Next Up (that's the row) | `UpNext`, `PlaybackMoments.upNextAtMs` |
| **Watch order** | The order a show's episodes and placed specials play in | Viewing order | `EpisodeOrder` |
| **Recap** | "Last time" before resuming | | `RecapRoute` |

## Watching with other people

| Term | Means | Not | Code |
|---|---|---|---|
| **Watch group** | People plus the titles they keep pace on | Partners, Watch partners | `partners`, `WatchPartners` |
| **Group** / **Individual** | Whom a play counts for: the group's record, or the user's own (core `Viewing`) | Just me, For myself, Alone | `PlayOrigin.GroupCard` / `ForMyself` |
| **Group page** | One watch group's page: its titles, people and conversation | | `GroupRoute` |
| **Group Watch Session** | Watching at the same moment in different places, started at the group's session time or any time | Watch party, Party | `party` |
| **Watching in the same room** | Everyone in the group here, on one screen | | `partners_choice_in_room` |
| **Watching together** | Home's row of what the user watches with a group, and nothing else | | `home/up_next_together` |
| **Movie night** | Choosing tonight's film or show together: who's here, deal three picks, vote | Tonight (as the feature's name) | `nights` |
| **Keep pace** | A watch group's switch: spoilers hidden by the group's progress, and what the group hasn't watched waits for it | Together (as the switch's name) | `together` (stored) |
| **Browse more** | The rest of a movie night's deal | Discover | `discover`, `DiscoverModel` |
| **Invite** | Asking someone into a watch group or a Group Watch Session | Request | `invites` |
| **Request** | Asking the group to watch now, move or skip a session | Ask, Invite | `GroupAsks`, `ScheduleAsks` |
| **Chat** | The messages written while watching, and the feature | | `chat`, `notes` |
| **Conversation** | All of a group's chat about one title, on the group page | Thread (on screen) | `threads`, Companion `ChatThreads` |
| **Group notes** | Notes and moments people left on a title | | `notes`, `moments` |
| **SyncPlay** | Jellyfin's own same-moment playback, kept for compatibility; called by its Jellyfin name | Watching now together | `syncplay` |

## Accounts, people and devices

| Term | Means | Not | Code |
|---|---|---|---|
| **User** | A Jellyfin account on a server (Jellyfin's word) | Account (on screen), Profile | `StoredSession` |
| **Switch user** | The page to change user or server | Switch account | `ProfilesRoute` |
| **Display profile** | A named set of display settings for one person sharing a user | Profile alone | `DisplayProfiles` |
| **Child's profile** | A display profile with a child's limits | | `ChildLimits` |
| **Parent PIN** | The PIN that guards locked titles and children's profiles | | `parent_pin` |
| **Server** | A Jellyfin server; its addresses are "Server addresses" | | |
| **Nitrate Companion** | The server plugin; "the Companion" after the first mention | The plugin | `companion` |
| **Plugins** | Nitrate's built-in extras (Settings → About → Plugins) | | `NitratePlugin` |
| **Remote** | Using this device to control another | Control a device | `RemoteScreen` |
| **Play on…** | Sending a title to play on another device | Play on another device… | phone `RemotePlay.kt` |

## Settings, checks and reports

| Term | Means | Not | Code |
|---|---|---|---|
| **Checkup** | The list of checks with what's due | | `setup/Checkup` |
| **Playback test** | Tiny samples of each format, played to find what this device really plays | Device check (see Audit) | `PlaybackTest` |
| **Test play** | About 30 seconds of a real file through the normal path | | `TestPlayResult` |
| **How it plays** | One title's prediction and its fixes (the playback fixer) | Playback info | `PlaybackDoctor` |
| **Playback info** | The player's live figures while something plays | Info, How it plays | |
| **Passthrough timing check** | Whether audio passed through to the receiver keeps time | Sound Timing Check | `checkup_timing` |
| **Audio sync check with your phone** | The phone timing how far audio is ahead of or behind the picture | | `checkup_sync` |
| **TV & receiver check** | Clips that ask what the TV and receiver show | | `TvCheck` |
| **Check with your phone** | The phone watching and listening to the TV | | `PhoneCheck` |
| **Report** | What a device sends to the server's admin (Send a report) | Device report, Log (on screen) | core `ProblemReport` |
| **Customize** | Changing how one page looks, from the page | | `CustomizePanel` |
| **Menu stops** | The places in the TV menu | | `MenuStops` |
| **Easy mode** | Bigger text, fewer menus | | `easyMode` |
| **Packing for a trip** | Downloads planned for days away | | `trips` |

## Audit, December 2026

What disagrees with the glossary today. String names are the entries in the strings files (shared:
`app-core/.../strings_shared.xml`; phone: `mobile-ui/.../strings*.xml`; TV: `tv/src/main/res/values/strings*.xml`).

### Fix (no choice needed)

1. **Favourites spelled two ways.** "Favorites" in `pg_favorites`, `row_favorites`; "Favourites" everywhere
   else (`catalog_favorites`, `filter_favourites`, the details buttons). Make them "Favourites".
2. **Jellyfin's rows named in lower case where they mean the row.** "Continue watching" (`ambient_continue`,
   `widget_continue`, TV `menu_preview_in_progress`), "Next up" (`widget_next_up`, phone `layouts_next_up`,
   TV `menu_preview_next_up`, TV `details_rows_next_up`). The combined row is "Continue and Next Up"
   (`row_continue_and_next`), "Continue Watching and Next Up" (`approw_continue_and_next`), "Continue and Next
   Up together" (phone `settings_pages_combine_continue`) and "Continue Watching and Next Up in one row" (TV
   `pages_combine_rows`): one name, "Continue Watching and Next Up", and the setting "Continue Watching and
   Next Up in one row" on both apps.
3. **Next Up and Up next.** "Up next" is right for the end-of-episode card and the listening queue
   (`player_overlays_up_next`, `now_playing_up_next`, `still_watching_up_next`); "Next up" for Jellyfin's row
   becomes "Next Up" (item 2). TV `details_rows_next_up` needs checking: if it means the next episode of this
   show, "Next episode" says it better than either.
4. **Title Case outside row names.** "Sound Timing Check" (`checkup_timing`, `splace_sound_timing`,
   `ssearch_sound_timing_check`, `guide_sound_timing_check`, `stiming_quoted_*`), "Default Layout"
   (`splace_display_layout`, `ssearch_default_layout`), "Full Showcase" (`rowstyle_full_showcase`). Sentence
   case (and fix 17 for the timing check's name).
5. **Switch user and Switch account.** TV says "Switch user" (`menu_stop_profiles`, `settings_hub_switch_user`,
   `profile_corner_switch_user`), the phone "Switch account" (`settings_screen_switch_account`) for the same
   page. "Switch user" on both: it is Jellyfin's word and settings search already finds it by that name.
6. **Seen for Watched.** Watch groups' standings say "Seen" / "Not seen" / "%1$s seen" / "Everyone has seen
   all of %1$s" (`partners_standing_seen`, `partners_standing_not_seen`, `partners_says_seen`,
   `partners_error_all_seen`), where the rest of the app says Watched. "Watched" / "Unwatched". ("Seen" in the
   TV & receiver check, `tv_check_seen`, means seen on the TV, and stays.)
7. **Individual said three ways.** "Individual" (`partners_viewing_individual`), "Watch individually"
   (`partners_guard_individually`), "Just me" (`partners_just_me`, the viewing pill with no groups). CLAUDE.md
   says the words come from core `Viewing`: "Individual", and the guard's choice "Watch as Individual".
8. **SyncPlay worded as Group Watch.** "Watching now together: %1$s" (`syncplay_joined_group`) reads like a
   Group Watch Session. "Joined the SyncPlay group %1$s".
9. **Remote worded four ways on the phone.** Tab "Remote" (`main_screen_tab_remote`), Settings "Control a
   device" (`settings_screen_control_device`, `settings_page_title_remote`, `splace_remote`), sheet "Remote
   for…" (`remote_play_remote_for`), player "Play on another device…" (`player_more_play_on_more`,
   `desktop_player_more_play_on_more`) beside the details page's "Play on…" (`details_screen_play_on`). Two
   names: "Remote" for controlling, "Play on…" for sending.
10. **Reports worded four ways.** "Send device report" (TV `settings_hub_device_report`, phone
    `settings_rows_send_report_row`), "Send a report to your server" (`problem_reports_send_title`,
    `send_report_panel_title`), "Send report" (`desktop_player_more_send_report`, `playing_marker_send_report`),
    "Send log" (`player_screen_send_log`, `player_desktop_send_log`). One "Send a report…", opening one panel
    that says what goes (see `docs/map.md`, problem 9).
11. **How it plays means two things.** Details More's "How it plays" (`details_screen_how_it_plays`) is the
    fixer; the iPhone player's More has a section of the same name for its live figures (`Player.ios.kt`).
    The player's figures are "Playback info" on Android (`player_screen_info`) and "Info" on Windows
    (`player_desktop_info`). "How it plays" for the fixer only; "Playback info" in every player.
12. **The Device check has no place called that.** Strings send people to "The device check (Settings →
    Tools)" (`doctor_device_check_settings_tools`) and report "Device check: …" (`ptest_hardest_*`,
    `overview_device_check`, `predict_device_check`), but Tools has no such item: it is part of the Playback
    test (settings search finds it there, `ssearch_playback_test_find`). Say "the Playback test's device check
    (Settings → Tools → Playback test)", or make it a Checkup part of its own name.
13. **Strays from British spelling.** "Programs" (`srv_channel_programs_start_5_10_15`, a Companion refusal:
    change the Companion's English with it), "Catalogue" (`dp_details_catalogue`, a details look) beside
    "catalog" for OPDS feeds (see Open 5).
14. **Leaving a group worded two ways.** "Leave" (Watch groups' rows) and "Leave the group" (group page);
    "Invite someone" and "Invite". The longer forms on both.

15. **"Together" means three things; the group's switch is Keep pace** (chosen December 2026). The switch
    (`partners_how_on` "Together", `partners_how_off` "Together off", `partners_together_on/off`,
    `partners_terms_together_*`, `partners_invite_terms_together_*`, `partners_schedule_note_together`,
    `partners_setup_together`, `partners_schedule_together`) becomes **Keep pace** ("Keep pace on: spoilers are
    hidden by the group's progress…"), freeing "together" for watching at the same time and Home's Watching
    together row. Its stored name and the `partners/` code keep theirs.
16. **The feature is Movie night everywhere** (chosen December 2026): the TV menu stop and page
    (`menu_stop_tonight`, TV `movie_night_title`) and the phone's Library card (`movie_night_what_to_watch`) say
    "Movie night"; "Tonight's three" and "Tonight's queue" stay inside it.

17. **Two timing checks with near-identical names** (chosen December 2026). "Sound Timing Check" (whether
    audio passed through to the receiver keeps time: `checkup_timing`, `splace_sound_timing`,
    `ssearch_sound_timing_check`, `guide_sound_timing_check`, `stiming_quoted_*`, `devplays_sound_timing`)
    becomes **Passthrough timing check**; the phone's check (`checkup_sync`, `guide_audio_sync_check_your`) is
    **Audio sync check with your phone**.

### Open (the owner's choice)

1. **Thread on screen.** "Replay an earlier thread" (`chat_pick_replay_earlier`, `chat_line_replaying_earlier`)
   is the one place users meet "thread"; the group page says "Conversation". Offered: "Replay an earlier
   conversation".
2. **Catalog or catalogue.** OPDS feeds say "catalog" in 14 strings (the OPDS specification's word); the
   details look says "Catalogue". Offered: keep "catalog" for feeds as the field's term, and rename the look
   ("Index card" or "Listing") so the two never meet.
3. **Picture & Sound.** The settings group keeps "Sound" while the rule says "audio" for tracks and formats.
   Offered: keep it (it's about the output, not tracks), and say "Audio" for everything inside that is a
   track or format.

### Enforcing it

Once the open choices are made, `HardCodedTextTest` (or a small test beside `SharedStringsTest`) can fail on
retired words in the strings files' English: "Favorites", "Watch party", "Switch account", "Just me", "Seen"
in `partners_*`, Title Case "Sound Timing Check", lower-case "Next up" / "Continue watching". Search keywords
(`ssearch_*_find`) are exempt: they keep old words on purpose so people find settings by them.
