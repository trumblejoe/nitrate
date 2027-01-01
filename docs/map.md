# Map: every way into every feature

Where each feature is reached on the TV and on the phone and tablet (whose screens also serve iPhone, iPad and
Windows), what it's called at each way in, and where the two apps or the ways in disagree. Read it before
adding a way into a feature or a new feature: the new way should use the feature's name from
`docs/glossary.md` and sit where the same kind of thing already sits on the other app.

The second half, "Audit, December 2026", lists the problems found, each with a suggested fix; choices that
change how the apps are laid out are the owner's (marked **Open**). Remove an item when it's done.

Where the code is: TV navigation is all in `tv/.../ui/RavenNavHost.kt` and `SettingsHubRoute.kt` (the menu's
stops in `home/MenuCatalog.kt`); the phone's routes in `mobile-ui/.../ui/MobileApp.kt`, its tabs in
`MainScreen.kt`, Settings in `SettingsScreen.kt`.

## The frame of each app

**TV.** The menu (Overlay by default; Top bar, Dial and rail styles too) has stops: Search, Home, Movie night,
Watch groups (only with the Companion and at least one group: one group opens its page, more open the list),
one stop per library, Channels, Your pages, Comic catalogs, More, Settings, Switch user, Now playing (only while
music plays), and "Customize this page" (just "Customize" on the Top bar; Home, libraries and custom pages, not in easy mode). Comic catalogs, Your
pages, Switch user and the Collections and Playlists libraries start in More; with the Overlay menu, More is a
line of the pop-up. Search, Settings and Switch user are stops on the Dial only: the Overlay has them in its top row, the
Top bar at its end and the rail in the profile corner (Search, and the avatar for the other two). Easy mode keeps Home,
Search, Movie night, Watch groups, libraries, Settings, Switch user and More. A page's sections (a library's
Recommended, All…; Home's pinned pages) are changed from the page's own switcher at its top left ("MOVIES /
RECOMMENDED ⌄", ▲ from the top of the page, as the phone's "Movies ⌄"), with the Top bar from the page's own stop ("Movies · All ⌄", OK), from the menu's pills under the page's
stop, or with the Channel keys.

**Phone and tablet.** Tabs: Home, Remote (opens a device picker, not a page), Library, Downloads, Writing
(with its plugin on, not in easy mode), Settings. Search has no button in the pill: it's the magnifier on
Home's and the Library tab's top bars. From 840 dp wide the bar becomes a side rail (Search among its tabs) with each tab's sections under it
and Settings becomes two panes; from 1000 dp in landscape Home shows a hero. Windows adds keys: Ctrl+F
Search, Alt+Home Home, Ctrl+, Settings, F1 shortcuts.

**Both.** A phone used as a remote, the server's own commands and tapped notifications open Home, Search, a
library, a playlist, a details page or the player. Prompts can appear over any page: update, backup, settings repaired, speakers
setup, watch invite, Live Group Session, watch request, movie night, schedule change, check with your phone.

## Features

TV and phone ways in, side by side. "Search" means Settings search finds it too.

| Feature | TV | Phone and tablet |
|---|---|---|
| **Search** (on TV, typed on the line of letters under its box) | Overlay header; the Top bar's end; profile corner magnifier (rail, Dial); the remote's search or mic key; phone remote | The magnifier on Home's and the Library tab's top bars; the tablet's rail; Ctrl+F; phone remote |
| **Library** | A menu stop per library (Collections and Playlists in More) | Library tab → library card |
| **Collections** | The Collections library: Continue, ▼ all of them by kind; a film's collection row on its page | Library tab → Collections: Continue, a row per kind, See all; the sliders for sort and missing titles |
| **A collection's order, film series and missing titles** | The line of choices under its buttons | The same, over its list; missing titles also in the Collections library's sliders |
| **Details page** | Any card (a show's from its episode in Continue Watching and Next Up: hold OK → "Go to title"); seasons; tools that list titles (health, overview, household devices); the screensaver; Android TV's home-screen channel | Any card (long-press or right-click there → "Go to title"); the tablet hero's Details; notifications; tools that list titles |
| **Home, from anywhere** | Hold Back (a shortcut; Back step by step otherwise); the menu's Home on pages with the menu; phone remote | Hold the page's Back button; Alt+Home on a keyboard; phone remote |
| **Person page** | Cast on details pages (cards and faces); Search → People; Details More → "More from <studio/year>". The player's Cast tab opens a person pop-up, whose "Open their page" leaves the player for it | Cast on details pages; Look's faces; Search → People; Details More → "More from …" |
| **Versions of a playlist** | Playlists library → a stacked tile | The same |
| **What's watched in a playlist** | The playlist's page → the "watched" line above its titles | The same |
| **Reset a playlist's watched status** | The playlist's page → More → Reset watched status | The same |
| **Watch orders** (a franchise's titles as a playlist, in the order to watch them) | Follow one: a franchise's page → Watch orders. Yours, those followed before and all of them: Playlists → Watch orders. Stop: the playlist's More → Stop following | The same (Playlists → Your watch orders) |
| **Watch orders' settings** (turning them on, recommended ones, names, missing titles, lists of your own) | Settings → Tools → Watch orders (admins, with the Companion) | The same |
| **Recommended, breaks in a playlist** | Come with the watch orders (turned on in Settings → Tools → Watch orders). A break's details: OK on its line, or on "Break: 6 days left" | The same; a tap on either |
| **Go between a playlist's own pace and its broadcast schedule** | The playlist's page → its viewing pill, which also has your groups; each has a card on Home | The same |
| **Watch a show again without losing its Watched marks** | A finished show's page → Start a rewatch, beside its viewing pill; any time from the page's More; Rewatch from here in an episode's or season's More. The pill goes between it and your own marks; Stop rewatch beside it | The same |
| **Watchlists** (your lists, and one list's titles) | The account panel → You → Watchlists; OK on the list's name above Continue Watching and Next Up | Home's avatar → You → Watchlists; a tap on the list's name above Continue Watching and Next Up when it's the one shown |
| **Put a title on a watchlist, move it to one (or back to Individual), take it off** | The title's, playlist's or collection's page → More → Add to watchlist, Move to watchlist, Remove from watchlist; hold OK on its card in Continue Watching and Next Up; the list's own page (Start again too) | The same; long-press or right-click the card |
| **Add titles to a watchlist, rename or delete it** | The list's own page; hold OK on its name above Continue Watching and Next Up | The same; long-press or right-click the name |
| **Make a watchlist, put them in order** | The account panel → You → Watchlists; hold OK on a list's name above Continue Watching and Next Up | Home's avatar → You → Watchlists; long-press or right-click a list's name |
| **Go between your own place in a title and a watchlist's** | The title's page → its viewing pill; on Home, the names above Continue Watching and Next Up | The same |
| **Follow a playlist's broadcast schedule** | The playlist's page → Schedule, among its buttons on the TV (on the Classic look, beside its viewing pill), beside its viewing pill on the phone (only where it has one to follow); the coming weeks' "Change the schedule" | The same |
| **Which title the next live session plays** (a group with several) | The group page of that title → Play this in the live session; the group page → Schedule → Titles for titles in turn or a session each | The same |
| **A group's schedule** (its pace, sessions, which titles follow their broadcast schedule; voted on) | The group page → Schedule (from a title's page shown in the group: Group page, beside the pill); starting a group | The same |
| **What comes round on it** | The playlist's date line → Coming weeks; You → Coming up; its card in Continue Watching and Next Up while something is due; the menu's Coming up stop | You → Coming up and the playlist's page as on the TV; Home's calendar button |
| **Playlist** | Its card; its card in Continue Watching and Next Up (with the playlist's name); "Continue your playlists" on the Playlists library; a menu stop after "Add to the menu"; a Home section after "Pin to Home" | Its card; its card in Continue Watching and Next Up (with the playlist's name); "Continue your playlists" on the Playlists library; Home's section list when pinned |
| **Your pages / custom page** | Menu stop "Your pages" (in More); a stop of its own after "Add to the menu" (or via Menu stops); a Home section after "Pin to Home" | Library tab "Your pages"; pinned to Home's section list |
| **Customize a page** (on the page only; Display says so) | Menu stop "Customize this page"; hold OK on any card | The sliders at the top of Home, a library or your own page (on a full list: Sort & filter → View); Settings → Display → Customize; "Edit sections"; Library tab "Arrange" (the libraries' order) |
| **Help me choose** (Customize's questions one at a time, with pictures) | Customize → "Help me choose"; first-run setup → a style → "Help me choose the rest"; a new display profile → "Help me choose"; Settings search | Customize → "Help me choose"; first-run setup and a new display profile, as on the TV; Settings → Display; Settings search |
| **One look on every row** | Customize → Rows (Every row); or one row → Fine-tune → "Use on every row…" (undone in Rows → "Each row its own", or in the changes list) | Customize → Rows; or one row → "Use this look on every row" |
| **Saved layouts** | Customize → Layout → "Save this layout as…" and "Your layouts" (Rename or delete… under them) | (No page layouts) |
| **Row editor** ("Edit rows" everywhere) | Customize → the page's own Rows ("Home only") → "Edit rows"; a row's dialog → "Edit rows"; a section's choices → "Edit rows" | Customize → "Home only" → Rows; a section's "Edit rows" in Edit sections |
| **Menu stops** | Settings → Display → Menu stops | (No menu) |
| **Movie night** | Menu stop "Movie night" | Library tab card "Movie night" or "Movie night with …"; the "asked" prompt |
| **Browse more** | Movie night → Browse more | Movie night → Browse more |
| **Watch groups list** (with "Watch something with someone" and "Invites and privacy") | Menu stop "Watch groups" (two or more groups) | Home's heading "With your groups" → "Group pages" (two or more) |
| **Group page** | Menu stop (one group); the list; the Viewing pill → "Group page"; OK on a group's name in the groups' row on Home; hold OK on a card there → "Open the group page" | Heading → "Group page" (one group); the list; the Viewing chip; tap the group's name shown in the groups' row on Home; long-press a card there → "Open the group page" |
| **Name or rename a group** | Group page → "Group options" → "Name this group" / "Rename this group" | Group page → "Name this group" / "Rename this group" |
| **A group's buttons** (Schedule, Invite someone, Add a title, Remove a title, Leave the group, Live Group Session) | Its group page ("Group options"); hold OK on its name in the groups' row on Home, a shortcut (all but Remove a title) | Its group page; long-press or right-click its name in the groups' row on Home, a shortcut (all but Remove a title) |
| **Group stats** (the group's own numbers) | Group page → This group → "Group stats" | Group page → under the titles, "Group stats" |
| **Invites and privacy** (keep private, invitations to answer, the user's own waiting) | Settings → Your watching → "Watch group invites and privacy"; "Invites and privacy" on the list and on each group's page | Settings → Your watching → "Watch group invites and privacy"; Settings → Plugins; "Invites and privacy" on the list and on each group's page; the invite notification |
| **Together choices** (mark, catch up, ask, in the room) | Hold OK on a card in the groups' row on Home; Details More "Watch group…" | Long-press or right-click a card in the groups' row on Home; Details More "Watch group…"; group page "Watch together" |
| **Live Group Session** | The group page; prompts; notifications | "Live Group Session" on the group page; long-press choices; prompts; notifications |
| **A channel live with a group** | The channels page: Individual / the group's name, then the channel; "Join Will on Comedy" there; prompts | The channels page: Individual / the group's name, then Tune in; "Join Will on Comedy" there; prompts |
| **A show started over on a channel** | The channels page: Start over…, for the viewing in the pill | The channels page: Start over…, for the viewing in the pill |
| **Conversation** | Group page → "Open the whole conversation"; the player's Chat | Group page → "Open the whole conversation" (Home → Group pages → group → it); the player's Chat; Details "Chat" pill; More "Group notes" |
| **Channels** | Menu stop (in More; Companion and plugin) | Library tab card; Settings → Plugins → "Channels" |
| **Automatic channels, on or off** (admins) | Channels, at the foot of the page | Channels, at the foot of the page |
| **Comic catalogs** | Menu stop "Comic catalogs" (in More); Settings → Your watching → "Comic catalogs" | Library tab card (when the server has catalogs, not in easy mode); Settings → Your watching → "Comic catalogs" |
| **Downloads** | (TV has none) | Downloads tab; the offline screen. Per title: Details' Download and "Download season"; a show's "Download as you watch" (its smart download rule, also in Downloads → Smart downloads) |
| **You** (Coming up, Your year, Watch diary, Packing for a trip, Watchlists, Watch groups; the phone adds Downloads) | The account panel's first line, "You" | Home's avatar, top right |
| **Coming up** | The menu's Coming up stop (the week shows as it is reached, OK opens the calendar); You; Settings search | Home's calendar button (the week drops down) → Full calendar; You; Settings search |
| **Packing for a trip** | You | Downloads → "Plan a trip" / "All trips"; You |
| **Your year** | You; Settings search | You; Settings search |
| **Watch diary** | You (Companion); Settings search | You (Companion); Settings search |
| **Remote** | (TV is the controlled device) | Remote tab ("Remote for…"); Settings search "Remote"; Details "Play on…"; player More "Play on another device…"; the "Playing on" and "Casting to" bars |
| **Writing** | Settings → Your watching → Writing; the offline screen; the player's More → Tools → "Write" | Writing tab; the player's More → Tools → "Write beside the video"; the offline screen |
| **A script's scenes, lists and map; its table read, drafts, reports and activity** | Writing → Tools (Plan, Review); the chips above each page | Writing → the Plan and Review tabs |
| **Export a script, or update it from a file** | Writing → Tools → Export, Update from file | Writing → More → Export…, Update from file |
| **Fade In Access** (Android and TV; the browser on iPhone, iPad and Windows) | Writing (opens there when signed in); the switch "Fade In" over a script; Writing → Scripts → "Fade In Access" | The same: Writing, its switch, or Scripts |
| **Bring a Fade In script into Raven** (Android and TV) | Fade In's page → "Bring into Raven" at the top; Writing → Scripts for the switch | Fade In's page → "Bring in" at the top; its copies follow by themselves (Writing → Scripts → "Keep Raven's copies up to date") |
| **Send a script to Fade In** (Android and TV) | "Send to Fade In" over a script with changes; Tools → "Send to Fade In"; Writing → Scripts → Options | "Send to Fade In" over a script with changes; More; Writing → Scripts → a script's menu |
| **Sign in to Fade In on the TV from the phone** (Android; needs the Companion) | On Fade In's sign-in page → "Use your phone" | Writing → Scripts → "Sign in to Fade In on your TV" |
| **Switch user** | Menu stop "Switch user"; the account panel (Switch user, and each other user in one press); Settings "Switch user"; hold OK on Switch user → quick switch (a shortcut) | Settings "Switch user"; startup "Who's watching?" |
| **Server addresses** | Settings "Server addresses"; offline screen "Server addresses" | Settings "Server addresses"; offline screen "Server addresses" |
| **Picture & Sound** | Settings; Checkup's audio output lines | Settings |
| **Your equipment** (connection, TV, speakers, receiver) | Picture & Sound → "Your equipment"; Checkup's "Speakers" | The same two |
| **Advanced playback** | Picture & Sound → "Advanced"; What this device plays → a format | The same two |
| **Speakers** | The start-up prompt; Picture & Sound → Your equipment; the player's More → Speakers; Checkup "Speakers" | The prompt; Picture & Sound → Your equipment; Checkup |
| **Colors** (the theme, its accent; true black) | Customize → Colors | The same |
| **Style** (the whole look) | Customize → Style; first-run setup "Choose your look" | Customize → Style (also from Settings → Display); first-run setup "Choose your look" |
| **Film, show, season and episode pages** (their look, parts, theme music) | More → "Customize this page" on one; Customize → "Film, show and episode pages"; Settings search | More → "Customize this page" on one; Customize → Information → "Film, show and episode pages"; Settings → Display; Settings search |
| **Quality** (while playing) | The player's More → Settings → "Quality"; the limits it starts from: Settings → Picture & Sound | The player's More → "Quality"; the same settings |
| **Subtitle look** | Settings → Subtitles (everything); first-run setup "Subtitles"; player More → "Subtitle look for this show" | The same |
| **Hide spoilers** | Settings → While watching; first-run setup "Hide spoilers?" | The same |
| **Checkup** (every check of this device) | Settings → Tools; the dot on Settings and the avatar while checks are due | Settings → Tools |
| **Your setup** | Checkup's "Your setup" line | — |
| **What this device plays** | Checkup → More checks; Checkup "Warning: N disagree"; Your setup | Checkup → More checks; Checkup "Warning: N disagree" |
| **Checking how things play** (guide) | Checkup → More checks; each card opens the check or setting it is about | Checkup → More checks |
| **Playback test, TV & receiver check, Passthrough timing check** | Checkup parts; first-run setup | (TV only) |
| **Audio channel test** | Checkup → More checks | (TV only) |
| **Check with your phone** | Started from the phone | Checkup (with a camera and microphone); a TV's prompt |
| **How it plays** (fixer) | Details More; the player's "Out of sync? Fix it" / "Stuttering? Convert" / "Why is it converting?" | Details More; the player's More → Playback info → fix buttons |
| **Library playback overview** | Checkup → More checks | Checkup → More checks |
| **Server speed check, Query analyzer** | Settings → Tools only | Settings → Tools only |
| **Watched marks log** (Companion `watchlog`) | Read on a phone, tablet, iPhone or Windows; "Send a report…" takes its last three days along | Settings → Tools "Watched marks log": Copy, Save to a file; "Send a report…" takes its last three days along |
| **Restore my marks** (Companion `markscopies`) | Settings → Tools "Restore my marks", or Settings search: choose a copy, see what would change, Restore | The same |
| **Off-site backup** (Companion `offsite`, admins) | Not on TV: use a phone, tablet, iPhone or Windows | Settings → Tools "Off-site backup", or Settings search: set up, Back up now, Restore… |
| **Reports** (one "Send a report…" panel, saying what it sends) | Settings → Tools "Send a report…"; Tools "Raven closed unexpectedly" (after a crash) opens it; the player's More (Tools) and How it plays "Send a report…" (this playback included) | The same: Tools, the crash line, the player's More (Tools), its Playback info and the fixer; admins: Tools → Reports |
| **Approve a device that lost its sign-in**, or let it sign back in without asking | Settings → Tools → Household devices → Signing back in (admins, with the Companion) | The same; also a prompt as the app opens, and a notification |
| **Admin tools** (Household devices, Library health, Images, Server stats with Library use and Playback, Free up space, Scheduled tasks with Unwanted tracks, Skip marks, Manage server) | Settings → Tools (admins; Images, Server stats, Free up space, the two Unwanted tracks tasks and Skip marks need the Companion; those two are also on its settings page in Jellyfin) | The same |
| **Manage a title** | Details More "Manage"; collection "Manage"; hold OK on its card in Continue Watching and Next Up; Library health; Images overview | Details More "Manage"; long-press or right-click its card in Continue Watching and Next Up; Library health; Images overview; "Edit comic details" on a book; library "Select to edit" (bulk) |
| **Updates, Plugins, Licences** | Settings → About; "Server update waiting" (admins) | Settings → About |
| **Catch up** | Before playing after a break; Details More "Catch up"; a playlist's More "Catch up" | The same |

## Audit, December 2026

### Problems to fix

All twenty are done; numbers stayed as first listed while they were worked through.

### Same feature, different names

None left: each name now reads the same everywhere (the glossary holds the chosen word).
