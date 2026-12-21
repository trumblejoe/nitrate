# Map: every way into every feature

Where each feature is reached on the TV and on the phone and tablet (whose screens also serve iPhone, iPad and
Windows), what it's called at each way in, and where the two apps or the ways in disagree. Read it before
adding a way into a feature or a new feature: the new way should use the feature's name from
`docs/glossary.md` and sit where the same kind of thing already sits on the other app.

The second half, "Audit, December 2026", lists the problems found, each with a suggested fix; choices that
change how the apps are laid out are the owner's (marked **Open**). Remove an item when it's done.

Where the code is: TV navigation is all in `tv/.../ui/NitrateNavHost.kt` and `SettingsHubRoute.kt` (the menu's
stops in `home/MenuCatalog.kt`); the phone's routes in `mobile-ui/.../ui/MobileApp.kt`, its tabs in
`MainScreen.kt`, Settings in `SettingsScreen.kt`.

## The frame of each app

**TV.** The menu (Overlay by default; Top bar, Dial and rail styles too) has stops: Search, Home, Tonight,
Watch groups (only with the Companion and at least one group: one group opens its page, more open the list),
one stop per library, Channels, Your pages, Comics, More, Settings, Switch user, Now playing (only while
music plays), and "Customize this page" (Home, libraries and custom pages, not in easy mode). Comics, Your
pages, Switch user and the Collections and Playlists libraries start in More; with the Overlay menu, More is a
section of the pop-up and Search, Settings and Switch user sit in the profile corner. Easy mode keeps Home,
Search, Tonight, Watch groups, libraries, Settings, Switch user and More.

**Phone and tablet.** Tabs: Home, Remote (opens a device picker, not a page), Library, Downloads, Writing
(with its plugin on, not in easy mode), Settings. Search is a tab with no button in the bar: it's the
magnifier on Home's top bar. From 840 dp wide the bar becomes a side rail with each tab's sections under it
and Settings becomes two panes; from 1000 dp in landscape Home shows a hero. Windows adds keys: Ctrl+F
Search, Alt+Home Home, Ctrl+, Settings, F1 shortcuts.

**Both.** A phone used as a remote, the server's own commands and tapped notifications open Home, Search, a
library, a playlist, a details page or the player. Prompts can appear over any page: update, backup, speakers
setup, watch invite, Group Watch Session, watch request, movie night, schedule change, check with your phone.

## Features

TV and phone ways in, side by side. "Search" means Settings search finds it too.

| Feature | TV | Phone and tablet |
|---|---|---|
| **Search** | Menu stop; profile corner magnifier; Overlay header; the remote's search or mic key; phone remote | Home's top bar magnifier only; Ctrl+F; phone remote |
| **Library** | A menu stop per library (Collections and Playlists in More) | Library tab → library card |
| **Details page** | Any card; seasons; tools that list titles (health, overview, household devices); the screensaver; Android TV's home-screen channel | Any card; the tablet hero's Details; notifications; tools that list titles |
| **Person page** | Search → People; Details More → "More from <studio/year>". Cast on details pages can't be opened. The player's Cast tab opens a person pop-up instead | Cast on details pages; Look's faces; Search → People; Details More → "More from …" |
| **Playlist** | Its card; "Continue your playlists"; a menu stop after "Add to the menu"; a Home section after "Pin to Home" | Its card; "Continue your playlists"; Home's section list when pinned |
| **Your pages / custom page** | Menu stop "Your pages" (in More); a stop of its own only via Menu stops; a Home section after "Add as a section of Home" | Library tab "Your pages"; pinned to Home's section list |
| **Customize a page** | Menu stop "Customize this page"; hold OK on any card | Home's pencil "Edit Home"; a row's style label → Customize; library "Customize this page" and "Edit this page"; "Edit sections"; Library tab "Arrange" |
| **Row editor** | Customize → "Edit rows"; a row's dialog → "Edit page"; Page setup → "Rows: order, hide, add" | "Edit Home"; Customize sheet; library "Edit this page" |
| **Page setup** | Settings → Display → Pages | (Inside Customize and Display) |
| **Menu stops** | Settings → Display → Menu stops; Customize → Main menu | (No menu) |
| **Movie night** | Menu stop "Tonight" (page "Tonight") | Library tab card "Tonight" or "Movie night with …" (page "Movie night"); the "asked" prompt |
| **Browse more** | Movie night → Browse more | Movie night → Browse more |
| **Watch groups list** | Menu stop "Watch groups" (two or more groups) | Home's Watching together heading → "Group pages" (two or more) |
| **Group page** | Menu stop (one group); the list; the Viewing pill → "Group page"; hold OK on a Watching together card → "Open the group page"; Settings' Watch groups → "Group page" | Heading → "Group page" (one group); the list; the Viewing chip; long-press a Watching together card; Watch groups rows |
| **Watch group settings** (invites, privacy, each group's buttons; page titled "Watch groups") | Settings → Your watching → Watch groups; the list's "Manage watch groups" (two or more groups only) | Settings → Your watching → Watch groups; Settings → Plugins → Watch groups; "Manage watch groups"; the invite notification |
| **Together choices** (mark, catch up, ask, in the room) | Hold OK on a Watching together card; Details More "Watch group…" | Long-press or right-click a Watching together card; Details More "Watch group…" (without "Open the group page"); group page "Watch together" |
| **Group Watch Session** | The group page; prompts; notifications | "Group Watch Session" on the Watch groups rows and the group page; long-press choices; prompts; notifications |
| **Conversation** | Group page → "Open the whole conversation"; the player's Chat | Group page → "Open the whole conversation" (Home → Group pages → group → it); the player's Chat; Details "Chat" pill; More "Group notes" |
| **Channels** | Menu stop (in More; Companion and plugin) | Library tab card; Settings → Plugins → "Open Channels" |
| **Comic catalogs** | Menu stop "Comics" (in More); Settings → Your watching → "Comic catalogs" | Library tab card (when the server has catalogs, not in easy mode); Search only otherwise |
| **Downloads** | (TV has none) | Downloads tab; the offline screen. Per title: Details' Download and "Download season" |
| **Packing for a trip** | Settings → Your watching | Downloads → "Plan a trip" / "Past trips"; Settings → Your watching |
| **Your year** (page titled "Your watching" on TV) | Settings → Your watching only | Settings → Your watching only |
| **Watch diary** | Settings → Your watching only (Companion) | Settings → Your watching only (Companion) |
| **Remote** | (TV is the controlled device) | Remote tab ("Remote for…"); Settings "Control a device"; Details "Play on…"; player More "Play on another device…"; the "Playing on" and "Casting to" bars |
| **Writing** | Settings → Your watching → Writing; the offline screen; the player's "Write" | Writing tab; the player's "Write beside the video"; the offline screen |
| **Switch user** | Menu stop "Switch user"; the account panel; Settings "Switch user"; hold OK on Switch user → quick switch | Settings "Switch account"; startup "Who's watching?" |
| **Servers** | Settings "Servers"; offline screen "Server addresses" | Settings "Servers"; offline screen "Server addresses" |
| **Picture & Sound** | Settings; Checkup's "Speakers" and audio output lines | Settings; Checkup's "Speakers" |
| **Advanced playback** | Settings → Tools "Advanced playback settings"; Picture & Sound → "Advanced"; What this device plays → a format | The same three |
| **Speakers** | The start-up prompt; Picture & Sound; the player's More → Speakers; Checkup "Speakers" | The prompt; Picture & Sound; Checkup |
| **Subtitle look** | Settings → Subtitles (everything); player More → "Subtitle look for this show" | The same |
| **Checkup** | Settings → Tools; the dot on Settings and the avatar while checks are due | Settings → Tools |
| **Your setup** | Picture & Sound → "Your setup"; Checkup's "Your setup" line | — |
| **What this device plays** | Settings → Tools; Checkup "Warning: N disagree"; Your setup | Settings → Tools; Checkup |
| **Checking how things play** (guide) | Settings → Tools; its cards link nowhere | Settings → Tools |
| **Playback test, Audio channel test, TV & receiver check, Sound Timing Check** | Settings → Tools; Checkup parts; first-run setup | (TV only) |
| **Check with your phone** | Started from the phone | Settings → Tools (with a camera and microphone); Checkup; a TV's prompt |
| **How it plays** (fixer) | Details More; the player's "Out of sync? Fix it" / "Stuttering? Convert" / "Why is it converting?" | Details More; the player's Playback info → fix buttons |
| **Library playback overview, Server speed check, Query analyzer** | Settings → Tools only | Settings → Tools only |
| **Reports** | Tools "Send device report"; About "Send a report to your server"; Tools "Nitrate closed unexpectedly" (after a crash); player "Send log" | The same, plus Windows' player "Send report"; admins: Tools → Reports |
| **Admin tools** (Household devices, Library health, Images, Skip marks, Manage server) | Settings → Tools (admins; Images and Skip marks need the Companion) | The same |
| **Manage a title** | Details More "Manage"; collection "Manage"; Library health; Images overview | Details More "Manage"; Library health; Images overview; "Edit comic details" on a book; library "Select to edit" (bulk) |
| **Updates, Plugins, Licences** | Settings → About; "Server update waiting" (admins) | Settings → About |
| **Recap** | Before resuming, by itself only | Before resuming and in story-order playlists, by itself only |

## Audit, December 2026

### Problems to fix

1. **Two pages called "Watch groups"** (both apps). The menu stop or Home heading opens the groups and their
   pages; Settings → Your watching → Watch groups opens invites, privacy and each group's buttons, and both
   are titled "Watch groups" (`watch_partners_screen_title`). Each group's Schedule, Invite, Leave and Group
   Watch Session buttons sit on both, worded differently, and a third time in the long-press choices. Fix:
   one Watch groups page (the list), each group's buttons only on its group page, and the settings part
   renamed for what it holds ("Invites and privacy"), reached from the list and from Settings.
2. **Below two groups, "Manage watch groups" disappears** (TV): with one group the stop opens its page, with
   none the stop is hidden, so the settings page is reached only from Settings. Fix: the group page carries
   the same link.
3. **Cast can't be opened on TV details pages** (`details/DetailsRows.kt` `PersonCard`, `details/DetailsLooks.kt`:
   `onClick = {}`). The phone opens the person page; the TV reaches it only through Search. Fix: open
   `PersonRoute`, as the phone does.
4. **The guide links to nothing** (TV `settings/GuideScreen.kt` `GuideCard`: `onClick = {}`). "Checking how
   things play" describes each tool and opens none. Fix: each card opens its tool.
5. **Diagnostics in four overlapping hubs** (both). Checkup, Your setup (TV, under Picture & Sound), What this
   device plays and the guide each list some of the same checks, and Tools holds 10–16 items mixing everyday
   checks with admin tools. Chosen (December 2026): **every check lives in Checkup only**. Checkup shows what's
   due, then every check of this device and how things play (Playback test, Audio channel test, TV & receiver
   check, Passthrough timing check, Audio sync check with your phone, Library playback overview), then "What
   this device plays", Your setup and the guide. Their lines leave Settings → Tools and Picture & Sound. Tools
   keeps Server speed check and Query analyzer (they test the server, not the device), the admins' server
   tools and reports. Settings search still finds each check by name, opening it from
   Checkup, and the guide's cards open the checks (problem 4).
6. **Page customization in nine places on the phone, five on TV** (Edit Home, a row's Customize, library
   "Customize this page" and "Edit this page", "Edit sections", "Arrange", Your pages, Display → What's
   shown / Details pages, Title theme). The row editor alone is "Edit rows", "Edit page", "Customize rows",
   "Rows: order, hide, add" and "Edit Home". TV's Display → Pages and Customize → This page edit the same
   things with different words, and "Sections" has two editors (Page setup's own, and Customize's
   `HomeSetupScreen`/`LibraryTabsScreen`, whose routes nothing navigates to). Fix: one name per action
   ("Customize" for the page, "Edit rows" for the row editor), one sections editor. **Open:** whether Display
   → Pages stays once Customize does everything from the page.
7. **Pinning worded two ways** (TV). A playlist has "Pin to Home" and "Add to the menu"; a custom page has
   "Add as a section of Home" and no menu button (only Display → Menu stops). Fix: both "Pin to Home" and
   "Add to the menu".
8. **Your year, Watch diary and Packing for a trip live only in Settings** (both; the phone also has trips in
   Downloads). They are things to look at, not settings. On TV, Your year's page is titled "Your watching",
   the name of the Settings group it sits in. **Open:** a "You" page (Your year, diary, trips, watch groups,
   downloads) reached from the profile corner on TV and from Home's avatar on the phone.
9. **Reports in four places** (both): "Send device report" (sends at once), "Send a report to your server"
   (a panel), the crash line, and the player's "Send log" (Windows "Send report"). Fix: one "Send a report…"
   panel everywhere, which says what it sends; the crash line opens it.
10. **Remote under five names on the phone** (glossary item 9). Fix with the words; the Settings link can go
    once the tab exists everywhere (it is the same page).
11. **Search has one button on the phone and none on the tablet's rail.** Fix: the magnifier on the rail and
    on every tab's top bar, as on TV, where it is everywhere.
12. **Comic catalogs**: TV "Comics" in the menu and "Comic catalogs" in Settings for the same page; on the
    phone, in easy mode or before a catalog exists, only Settings search finds it. Fix: "Comic catalogs" in
    both places, and a Settings link on the phone.
13. **Advanced playback in two places** (both): a Tools item and Picture & Sound → Advanced. Fix: keep the
    link under Picture & Sound, drop the Tools item (settings search still finds it).
14. **Settings opened from outside skip the tablet's two panes** (phone: `CustomizeSheet.kt`,
    `CheckupScreen.kt`, `DevicePlaysScreen.kt` open `SettingsPageRoute` directly). Fix: open through the
    Settings tab's place (`openPlace`) so it lands in the pane.
15. **Smart downloads only in the Downloads tab** (phone). "Shows you are watching" rules can't be set from the
    show's own page, which only has Download and Download season. Fix: "Download as you watch" in the show's
    download choices.
16. **The Together choices without the group page** (phone): Details More "Watch group…" opens the long-press
    choices without "Open the group page" (`groupPages` false). Fix: the same choices everywhere.
17. **iPhone's player lacks parts of the others** (from `Player.ios.kt`, not run): no Chapters, Lyrics, Write,
    Find subtitles or Play on another device were found. Fix or record each in `docs/features/ios.md`.
18. **Quick switch is a hidden gesture** (TV: hold OK on Switch user). The visible route opens the full Switch
    user page, which does the same job in more steps, so it's within the rule, but the account panel's
    list of users could switch in one press as its display profiles already do.
19. **Two different screens for a person** (TV): the person page from Search and the person pop-up in the
    player. Fine as is (the player keeps you in the film), but the pop-up should link to the person page.
20. **Dead wiring** (TV, not seen by users): `HomeScreen`'s `onSettings` and `onOpenPage` are passed and never
    called; `RowsPage`'s `editButton` is never true; `HomeSetupRoute` and `LibraryTabsRoute` are registered
    and never navigated to. Remove, or use them for item 6.

### Same feature, different names (one line each; the glossary holds the chosen word)

- Movie night: TV "Tonight" (stop and page); phone "Tonight" (card), "Movie night" (page). Movie night everywhere (glossary fix 16).
- Switch user: TV "Switch user" (details "Users · PINs" and "Other users and servers"); phone "Switch account".
- Servers: "Servers" in Settings, "Server addresses" on the offline screen. Both right (the page is the
  server's addresses); the Settings line can say "Servers and addresses".
- Advanced: "Advanced playback settings" (Tools) and "Advanced" (Picture & Sound); page title "Picture &
  Sound: Advanced".
- What's shown: "What's shown" (Display) and "What is shown: ratings, year, runtime…" (Customize).
- Channels: "Channels" and "Open Channels".
- Trips: "Packing for a trip", "Plan a trip", "Past trips" (the last opens the list of every trip).
- Leave and invite: "Leave" / "Leave the group"; "Invite someone" / "Invite".
- Playback info: Android "Playback info", Windows "Info", iPhone "How it plays".
