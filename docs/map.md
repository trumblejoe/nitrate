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

**TV.** The menu (Overlay by default; Top bar, Dial and rail styles too) has stops: Search, Home, Movie night,
Watch groups (only with the Companion and at least one group: one group opens its page, more open the list),
one stop per library, Channels, Your pages, Comic catalogs, More, Settings, Switch user, Now playing (only while
music plays), and "Customize this page" (Home, libraries and custom pages, not in easy mode). Comic catalogs, Your
pages, Switch user and the Collections and Playlists libraries start in More; with the Overlay menu, More is a
section of the pop-up and Search, Settings and Switch user sit in the profile corner. Easy mode keeps Home,
Search, Movie night, Watch groups, libraries, Settings, Switch user and More.

**Phone and tablet.** Tabs: Home, Remote (opens a device picker, not a page), Library, Downloads, Writing
(with its plugin on, not in easy mode), Settings. Search has no button in the pill: it's the magnifier on
Home's and the Library tab's top bars. From 840 dp wide the bar becomes a side rail (Search among its tabs) with each tab's sections under it
and Settings becomes two panes; from 1000 dp in landscape Home shows a hero. Windows adds keys: Ctrl+F
Search, Alt+Home Home, Ctrl+, Settings, F1 shortcuts.

**Both.** A phone used as a remote, the server's own commands and tapped notifications open Home, Search, a
library, a playlist, a details page or the player. Prompts can appear over any page: update, backup, speakers
setup, watch invite, Group Watch Session, watch request, movie night, schedule change, check with your phone.

## Features

TV and phone ways in, side by side. "Search" means Settings search finds it too.

| Feature | TV | Phone and tablet |
|---|---|---|
| **Search** | Menu stop; profile corner magnifier; Overlay header; the remote's search or mic key; phone remote | The magnifier on Home's and the Library tab's top bars; the tablet's rail; Ctrl+F; phone remote |
| **Library** | A menu stop per library (Collections and Playlists in More) | Library tab → library card |
| **Details page** | Any card; seasons; tools that list titles (health, overview, household devices); the screensaver; Android TV's home-screen channel | Any card; the tablet hero's Details; notifications; tools that list titles |
| **Person page** | Cast on details pages (cards and faces); Search → People; Details More → "More from <studio/year>". The player's Cast tab opens a person pop-up, whose "Open their page" leaves the player for it | Cast on details pages; Look's faces; Search → People; Details More → "More from …" |
| **Playlist** | Its card; "Continue your playlists"; a menu stop after "Add to the menu"; a Home section after "Pin to Home" | Its card; "Continue your playlists"; Home's section list when pinned |
| **Your pages / custom page** | Menu stop "Your pages" (in More); a stop of its own after "Add to the menu" (or via Menu stops); a Home section after "Pin to Home" | Library tab "Your pages"; pinned to Home's section list |
| **Customize a page** | Menu stop "Customize this page"; hold OK on any card | Home's pencil "Edit Home"; a row's style label → Customize; library "Customize this page" and "Edit this page"; "Edit sections"; Library tab "Arrange" |
| **Row editor** | Customize → "Edit rows"; a row's dialog → "Edit page"; Page setup → "Rows: order, hide, add" | "Edit Home"; Customize sheet; library "Edit this page" |
| **Page setup** | Settings → Display → Pages | (Inside Customize and Display) |
| **Menu stops** | Settings → Display → Menu stops; Customize → Main menu | (No menu) |
| **Movie night** | Menu stop "Movie night" | Library tab card "Movie night" or "Movie night with …"; the "asked" prompt |
| **Browse more** | Movie night → Browse more | Movie night → Browse more |
| **Watch groups list** (with "Watch something with someone" and "Invites and privacy") | Menu stop "Watch groups" (two or more groups) | Home's Watching together heading → "Group pages" (two or more) |
| **Group page** | Menu stop (one group); the list; the Viewing pill → "Group page"; hold OK on a Watching together card → "Open the group page" | Heading → "Group page" (one group); the list; the Viewing chip; long-press a Watching together card |
| **A group's buttons** (Schedule, Invite someone, Leave the group, Group Watch Session) | Its group page only (and the long-press choices, a shortcut) | Its group page only (and the long-press choices, a shortcut) |
| **Invites and privacy** (keep private, invitations to answer, the user's own waiting) | Settings → Your watching → "Watch group invites and privacy"; "Invites and privacy" on the list and on each group's page | Settings → Your watching → "Watch group invites and privacy"; Settings → Plugins; "Invites and privacy" on the list and on each group's page; the invite notification |
| **Together choices** (mark, catch up, ask, in the room) | Hold OK on a Watching together card; Details More "Watch group…" | Long-press or right-click a Watching together card; Details More "Watch group…"; group page "Watch together" |
| **Group Watch Session** | The group page; prompts; notifications | "Group Watch Session" on the group page; long-press choices; prompts; notifications |
| **Conversation** | Group page → "Open the whole conversation"; the player's Chat | Group page → "Open the whole conversation" (Home → Group pages → group → it); the player's Chat; Details "Chat" pill; More "Group notes" |
| **Channels** | Menu stop (in More; Companion and plugin) | Library tab card; Settings → Plugins → "Open Channels" |
| **Comic catalogs** | Menu stop "Comic catalogs" (in More); Settings → Your watching → "Comic catalogs" | Library tab card (when the server has catalogs, not in easy mode); Settings → Your watching → "Comic catalogs" |
| **Downloads** | (TV has none) | Downloads tab; the offline screen. Per title: Details' Download and "Download season"; a show's "Download as you watch" (its smart download rule, also in Downloads → Smart downloads) |
| **Packing for a trip** | Settings → Your watching | Downloads → "Plan a trip" / "Past trips"; Settings → Your watching |
| **Your year** (page titled "Your watching" on TV) | Settings → Your watching only | Settings → Your watching only |
| **Watch diary** | Settings → Your watching only (Companion) | Settings → Your watching only (Companion) |
| **Remote** | (TV is the controlled device) | Remote tab ("Remote for…"); Settings search "Remote"; Details "Play on…"; player More "Play on another device…"; the "Playing on" and "Casting to" bars |
| **Writing** | Settings → Your watching → Writing; the offline screen; the player's "Write" | Writing tab; the player's "Write beside the video"; the offline screen |
| **Switch user** | Menu stop "Switch user"; the account panel (Switch user, and each other user in one press); Settings "Switch user"; hold OK on Switch user → quick switch (a shortcut) | Settings "Switch user"; startup "Who's watching?" |
| **Servers** | Settings "Servers"; offline screen "Server addresses" | Settings "Servers"; offline screen "Server addresses" |
| **Picture & Sound** | Settings; Checkup's "Speakers" and audio output lines | Settings; Checkup's "Speakers" |
| **Advanced playback** | Picture & Sound → "Advanced"; What this device plays → a format | The same two |
| **Speakers** | The start-up prompt; Picture & Sound; the player's More → Speakers; Checkup "Speakers" | The prompt; Picture & Sound; Checkup |
| **Subtitle look** | Settings → Subtitles (everything); player More → "Subtitle look for this show" | The same |
| **Checkup** (every check of this device) | Settings → Tools; the dot on Settings and the avatar while checks are due | Settings → Tools |
| **Your setup** | Checkup's "Your setup" line | — |
| **What this device plays** | Checkup → More checks; Checkup "Warning: N disagree"; Your setup | Checkup → More checks; Checkup "Warning: N disagree" |
| **Checking how things play** (guide) | Checkup → More checks; each card opens the check or setting it is about | Checkup → More checks |
| **Playback test, TV & receiver check, Passthrough timing check** | Checkup parts; first-run setup | (TV only) |
| **Audio channel test** | Checkup → More checks | (TV only) |
| **Check with your phone** | Started from the phone | Checkup (with a camera and microphone); a TV's prompt |
| **How it plays** (fixer) | Details More; the player's "Out of sync? Fix it" / "Stuttering? Convert" / "Why is it converting?" | Details More; the player's Playback info → fix buttons |
| **Library playback overview** | Checkup → More checks | Checkup → More checks |
| **Server speed check, Query analyzer** | Settings → Tools only | Settings → Tools only |
| **Reports** (one "Send a report…" panel, saying what it sends) | Settings → Tools "Send a report…"; Tools "Nitrate closed unexpectedly" (after a crash) opens it; the player's More and How it plays "Send a report…" (this playback included) | The same: Tools, the crash line, the player's Info and the fixer; admins: Tools → Reports |
| **Admin tools** (Household devices, Library health, Images, Skip marks, Manage server) | Settings → Tools (admins; Images and Skip marks need the Companion) | The same |
| **Manage a title** | Details More "Manage"; collection "Manage"; Library health; Images overview | Details More "Manage"; Library health; Images overview; "Edit comic details" on a book; library "Select to edit" (bulk) |
| **Updates, Plugins, Licences** | Settings → About; "Server update waiting" (admins) | Settings → About |
| **Recap** | Before resuming, by itself only | Before resuming and in story-order playlists, by itself only |

## Audit, December 2026

### Problems to fix

Numbers stay as first listed, so a problem keeps its number when others are done (done: 1–5, 7, 9–16, 18–20).

6. **Page customization in nine places on the phone, five on TV** (Edit Home, a row's Customize, library
   "Customize this page" and "Edit this page", "Edit sections", "Arrange", Your pages, Display → What's
   shown / Details pages, Title theme). The row editor alone is "Edit rows", "Edit page", "Customize rows",
   "Rows: order, hide, add" and "Edit Home". TV's Display → Pages and Customize → This page edit the same
   things with different words, and "Sections" has two editors (Page setup's own, and Customize's
   `HomeSetupScreen`/`LibraryTabsScreen`). Fix: one name per action
   ("Customize" for the page, "Edit rows" for the row editor), one sections editor. **Open:** whether Display
   → Pages stays once Customize does everything from the page.
8. **Your year, Watch diary and Packing for a trip live only in Settings** (both; the phone also has trips in
   Downloads). They are things to look at, not settings. On TV, Your year's page is titled "Your watching",
   the name of the Settings group it sits in. **Open:** a "You" page (Your year, diary, trips, watch groups,
   downloads) reached from the profile corner on TV and from Home's avatar on the phone.
17. **iPhone's player lacks parts of the others** (from `Player.ios.kt`, not run): no Chapters, Lyrics, Write,
    Find subtitles or Play on another device were found. Fix or record each in `docs/features/ios.md`.

### Same feature, different names (one line each; the glossary holds the chosen word)

- Switch user: the line's details differ on TV ("Users · PINs" and "Other users and servers").
- Servers: "Servers" in Settings, "Server addresses" on the offline screen. Both right (the page is the
  server's addresses); the Settings line can say "Servers and addresses".
- What's shown: "What's shown" (Display) and "What is shown: ratings, year, runtime…" (Customize).
- Channels: "Channels" and "Open Channels".
- Trips: "Packing for a trip", "Plan a trip", "Past trips" (the last opens the list of every trip).
