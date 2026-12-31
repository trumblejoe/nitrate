# Glossary: the words Raven uses

One name for each thing, on every app (TV, phone and tablet, iPhone and iPad, Windows), in the Companion's
pages and in the docs. A new screen, string or message uses the term here; where an existing string doesn't,
it moves over as its screen is touched, like the rest of the strings work. Code names may differ (they are
listed so the two can be matched), and stored keys never change for a word's sake (CLAUDE.md).

The first part is the glossary. The second part, "Audit, December 2026", lists the strings that disagree
with it today and the choices still open, with the string names to change. Choices marked **Open** are the
owner's to make; until then, new work avoids both sides of them where it can.

## House style

- **American spelling** (the owner's choice; it was British until December 2026): color, center, favorite, license,
  traveling, program, gray, recognize. Names from elsewhere keep their own spelling, and code names and string names
  may still have the British one. Settings search finds both.
- **Sentence case** for everything (buttons, headings, settings, checks), except the names of Jellyfin's own
  rows, which keep Jellyfin's Title Case wherever they name that row: Continue Watching, Next Up, Recently
  Added, Recently Released, Latest, Favorites.
- **Established terms of the field and of Jellyfin** over invented plain words (CLAUDE.md "Words on screen").
- "Audio" for tracks, formats and checks; "sound" only for the Picture & Sound settings and what comes out of
  the speakers.

## Watching

| Term | Means | Not | Code |
|---|---|---|---|
| **Watched** | The user's own mark that they have seen a title, and the group's mark for the group (with the people mark) | Seen, Played, Finished | `played` (Jellyfin) |
| **Broadcast schedule** | A playlist (or, in a group, a show) followed with each title on its original weekday and time of year, from a year chosen; runs beside **Your own pace**, each with its own progress | Broadcast pace, Real time, Air-date mode | `BroadcastSchedule`, `startYear`, `broadcasts` |
| **Rewatch** | A show watched again with its own progress, beside the user's own Watched marks; on its page **Individual (rewatch)**, with Start a rewatch, Rewatch from here, Start the rewatch again and Stop rewatch | Replay, Second watch, Watch-through | `Rewatches`, `PlaylistRuns.rewatch` |
| **Watchlist** | A person's own set of titles for a time of day or for watching with someone at home, each title with its own place on it, apart from the person's Watched marks | Queue, Profile, Group (that's a watch group) | `Watchlist`, `WatchlistBook`, `PlaylistRuns.listed` |
| **Unwatched** | Not yet watched | Unplayed, Not seen | |
| **Favorite** / **Favorites** | The user's own favorites (Jellyfin's row: "Favorites") | Liked | `favorites` |
| **Resume** | The main button for something under way | Continue, Carry on | |
| **Continue Watching** | Jellyfin's row of titles under way (also its widget and the menu preview) | Continue watching, In progress | `home/continue_watching` |
| **In progress** | The label on a started title's card in the combined Continue Watching and Next Up row | Started, Part way | `ContinueAndNext.IN_PROGRESS` |
| **Next Up** | Jellyfin's row of the next episode of each show | Next up, Up next | `home/next_up` |
| **Up next** | What plays after this one: the card at the end of an episode, the listening queue | Next Up (that's the row) | `UpNext`, `PlaybackMoments.upNextAtMs` |
| **Watch order** | The order a show's episodes and placed specials play in; also a franchise's titles in the order to watch them, which people follow as a playlist (`WatchOrder`) | Viewing order | `EpisodeOrder` |
| **Catch up** | Pictures and lines from what was last watched, flipped through before carrying on | Recap, Last time (a **recap** is the part of an episode Skip recap skips) | `CatchUps`, `CatchUpRoute` |
| **Franchise** | A collection of films and shows that share a world | Universe, Saga | `CollectionSection.FRANCHISE` |
| **Film series** | Films that follow one another; also a run of films inside a franchise | Box set, Saga | `CollectionSection.SERIES`, `parts` |
| **Under way** | Of a collection: some of it watched, not all | Started, In progress | `ShelfCollection.underWay` |
| **Not in your library** | A collection's title the server doesn't have | Missing (except the "Show missing titles" switch), Unavailable | `isMissing` |

## Watching with other people

| Term | Means | Not | Code |
|---|---|---|---|
| **Watch group** | People plus the titles they keep pace on | Partners, Watch partners | `partners`, `WatchPartners` |
| **Group** / **Individual** | Whom a play counts for: the group's record, or the user's own (core `Viewing`) | Just me, For myself, Alone | `PlayOrigin.GroupCard` / `ForMyself` |
| **Group page** | One watch group's page: its titles, people and conversation | | `GroupRoute` |
| **Watch live** | A planned Live Group Session, wherever its time is given: be there then | Session tonight | `WatchParty.WATCH_LIVE` |
| **New episode** (New release) | A part a watch group's schedule lets out: watch it any time from then | Next part opens | `TogetherRow.release` |
| **Live Group Session** | Watching at the same moment in different places, started at the group's session time or any time | Group Watch Session, Watch party, Party | `party` |
| **Watching in the same room** | Everyone in the group here, on one screen | | `partners_choice_in_room` |
| **With your groups** | Home's row of what the user watches with a group, and nothing else, right below their own; the docs and code call it the Watching together row | Watching together, Continue Watching and Next Up with your groups (on screen) | `home/up_next_together` |
| **Movie night** | Choosing tonight's film or show together: who's here, deal three picks, vote | Tonight (as the feature's name) | `nights` |
| **Keep pace** | A watch group's switch: spoilers hidden by the group's progress, and what the group hasn't watched waits for it | Together (as the switch's name; on screen it's "Keep pace with the group", with what it does under it) | `together` (stored) |
| **Browse more** | The rest of a movie night's deal | Discover | `discover`, `DiscoverModel` |
| **Spoilers: Group's progress / My progress** | Whose progress hides a show's spoilers, for this user on all their devices | Hide spoilers by my progress only | `ownSpoilerShows` |
| **Scripts** | Writing's list of screenplays | Documents | `Mode.DOCUMENTS`, `showDocs` |
| **Invite** | Asking someone into a watch group or a Live Group Session | Request | `invites` |
| **Request** | Asking the group to watch now, move or skip a session | Ask, Invite | `GroupAsks`, `ScheduleAsks` |
| **Chat** | The messages written while watching, and the feature | | `chat`, `notes` |
| **Conversation** | All of a group's chat about one title (the group page, "Replay an earlier conversation") | Thread (on screen) | `threads`, Companion `ChatThreads` |
| **Group notes** | Notes and moments people left on a title | | `notes`, `moments` |
| **SyncPlay** | Jellyfin's own same-moment playback, kept for compatibility; called by its Jellyfin name | Watching now together | `syncplay` |

## Accounts, people and devices

| Term | Means | Not | Code |
|---|---|---|---|
| **User** | A Jellyfin account on a server (Jellyfin's word) | Account (on screen), Profile | `StoredSession` |
| **Switch user** | The page to change user or server | Switch account | `ProfilesRoute` |
| **Server addresses** | A server's local, VPN and remote addresses, and which is tried first (Settings line, page and offline screen) | Servers | `ServerAddressesRoute` |
| **Display profile** | A named set of display settings for one person sharing a user | Profile alone | `DisplayProfiles` |
| **Saved layout** | A TV page layout kept under the user's own name ("Your layouts" in Look) | Preset, Template | `SavedLayouts` |
| **Child's profile** | A display profile with a child's limits | | `ChildLimits` |
| **Parent PIN** | The PIN that guards locked titles and children's profiles | | `parent_pin` |
| **Server** | A Jellyfin server; its addresses are "Server addresses" | | |
| **Raven Companion** | The server plugin; "the Companion" after the first mention | The plugin | `companion` |
| **Plugins** | Raven's built-in extras (Settings → About → Plugins) | | `RavenPlugin` |
| **Remote** | Using this device to control another | Control a device | `RemoteScreen` |
| **Play on…** | Sending a title to play on another device | Play on another device… | phone `RemotePlay.kt` |

## Settings, checks and reports

| Term | Means | Not | Code |
|---|---|---|---|
| **Checkup** | The list of checks with what's due | | `setup/Checkup` |
| **Playback test** | Tiny samples of each format, played to find what this device really plays | Device check (see Audit) | `PlaybackTest` |
| **Test play** | About 30 seconds of a real file through the normal path | | `TestPlayResult` |
| **How it plays** | One title's prediction and its fixes (the playback fixer) | Playback info | `PlaybackDoctor` |
| **Playback info** | The player's live figures while something plays | How it plays (the TV player's compact button stays "Info") | |
| **Passthrough timing check** | Whether audio passed through to the receiver keeps time | Sound Timing Check | `checkup_timing` |
| **Audio sync check with your phone** | The phone timing how far audio is ahead of or behind the picture | | `checkup_sync` |
| **TV & receiver check** | Clips that ask what the TV and receiver show | | `TvCheck` |
| **Check with your phone** | The phone watching and listening to the TV | | `PhoneCheck` |
| **Report** | What a device sends to the server's admin: "Send a report…" everywhere, one panel that says what it sends | Device report, Log (on screen) | core `ProblemReport` |
| **Help me choose** | Customize's questions asked one at a time, with pictures to choose from | Wizard, guide | `CustomizeGuide`, `GuidedLook`, `PhoneGuide` |
| **Style** | A complete look in one choice: colors, layout, rows and menu; "Steady (Custom)" once anything it sets is changed | Look, Preset, Theme | `AppStyle` |
| **Colors** | The app's colors, with the lettering and corners that go with them (one part of a style) | Theme (still the name of theme music and theme videos) | `AppTheme` |
| **Atmosphere** | What's behind a page and moves over it: background, animated scene, character art, holiday effects | | `Atmosphere` |
| **Animated scene** | A moving scene over a page's background, such as Deep space | Page theme | `PageTheme` |
| **Character art** | The title's ClearArt standing in a page's picture | Title theme | `TitleThemes` |
| **Holiday effects** | Effects on their days: snow, fireworks; grouped as Traditional, Military Service, Non-Traditional and Dudeism | Seasonal effects, Occasions (for the switch) | `Occasion`, `OccasionGroup`, `EffectsPrefs.seasonal` |
| **Customize** | Changing how one page looks, from the page (the only place: no Settings page for it) | Page setup | `CustomizePanel` (TV), `CustomizeStage` (phone) |
| **Section switcher** | The page's name and section at its top left, which changes the section (TV: ▲ to it, ◀▶ step, OK lists them; with the Top bar it's the page's stop, "Movies · All ⌄"; phone: "Movies ⌄") | Tabs, Section label | `SectionSwitcher`, phone `SectionTitle` |
| **Edit rows** | The row editor: order, hide, rename, add | Edit page, Edit Home, Edit this page, Rows: order, hide, add | `PageEditor` |
| **Menu stops** | The places in the TV menu | | `MenuStops` |
| **Easy mode** | A shorter menu and a simpler player, with large text | | `easyMode` |
| **Text size** | How large words are: Standard, Large or Larger | | `textSize` |
| **Packing for a trip** | Downloads planned for days away | | `trips` |
| **You** | The user's own page: Coming up, Your year, Watch diary, Packing for a trip, Watchlists, Watch groups (phone: Downloads) | Your watching (for the page) | `YouScreen` |
| **Coming up** | The next four weeks, or any month ahead: episodes airing, broadcast schedules and watch groups' plans | Calendar, Upcoming | `ComingUpScreen`, `ComingUp` |
| **Free up space** | Large titles nobody has watched for a long time (admins) | Clean up, Storage | `FreeSpaceScreen`, `FreeSpace` |
| **Unwanted tracks** | Audio and subtitle tracks outside the languages an admin keeps, what removing them would do (Check for unwanted tracks, Preview), and removing them (Remove unwanted tracks, with Undo): two of the server's Scheduled tasks | Track cleaner, Strip tracks, Dry run | `UnwantedTracksScreen`, `UnwantedTracks` |
| **Server stats** | What the whole server watches, as totals with nobody named (admins) | Analytics, Statistics | `ServerStatsScreen`, `ServerStats` |
| **Library use** | The part of Server stats on how much of each library and genre gets watched (admins) | Utilisation, Library stats | `LibraryUse` |
| **Playback** (Server stats) | The part of Server stats on how files were sent and why some were converted (admins) | Transcoding stats, Server load | `PlaybackStats` |
| **Group stats** | A watch group's own numbers, for the people in it | Group analytics | `GroupStats` |

## Audit, December 2026

What disagrees with the glossary today. String names are the entries in the strings files (shared:
`app-core/.../strings_shared.xml`; phone: `mobile-ui/.../strings*.xml`; TV: `tv/src/main/res/values/strings*.xml`).

### Still to do

Done in December 2026: Favorites, Jellyfin's row names, Next Up / Up next / Next episode, sentence case,
Switch user, Watched for Seen, Individual, SyncPlay's name, Remote and Play on…, Playback info in the phone
and Windows players, Programs, Leave the group and Invite someone, Keep pace, Movie night, the Passthrough
timing check, Catalog, conversation for thread, and one "Send a report…" for every report. The TV player's compact Info button keeps its name
(`docs/features/tv-ui.md`, "Player controls and focus").

Nothing is left in this list.

### Enforcing it

`HardCodedTextTest` (or a small test beside `SharedStringsTest`) can fail on
retired words in the strings files' English: "Favorites", "Watch party", "Switch account", "Just me", "Seen"
in `partners_*`, Title Case "Sound Timing Check", lower-case "Next up" / "Continue watching". Search keywords
(`ssearch_*_find`) are exempt: they keep old words on purpose so people find settings by them.
