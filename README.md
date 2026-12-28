# Nitrate

A [Jellyfin](https://jellyfin.org) client for Android TV and Android phones/tablets (iOS planned), built with Kotlin and Jetpack Compose.

> Named after nitrate film, the early film stock known for its glow on the screen.

## Status

Early, but usable end to end:

- **Sign-in:** servers on your network are found automatically, or enter an address. Pick a user tile, type a password, or use **Quick Connect** to approve the TV from your phone
- **Profiles and multiple servers:** stay signed in to several users and servers at once and switch from *Who's watching?* (TV: Home → *Switch user*; phone: Settings → *Switch account*). Lock a profile with a 4–8 digit PIN (kept on this device only), and optionally ask who's watching every time Nitrate opens. Approve another device's Quick Connect code from the phone (Settings → *Sign in another device*)
- **Live updates:** pages refresh by themselves when the server adds items or watch state changes on another device
- **New-episode notifications (phone):** switch on in Settings to hear about new episodes of shows you follow (favourites, or ones you're partway through), one notification per show; tap to open it. A separate **New seasons** switch tells you when a show you follow or have watched before gets the first episode of a new season (just "Season 3 is here", no episode names or counts); tap to open that season. Checked every few hours and right after the server adds items
- **Home:** Continue Watching, Next Up, Latest per library, and up to two *Because you watched…* rows built from what you finished most recently (unwatched titles only, no repeats between rows)
- **Library pages:** a *Recommended* tab with rows per library type, and an *All* tab to browse everything: sort (name, date added, release date, ratings, runtime, last watched; either direction), filter (watched, favourites, genres, decade, rating, 4K/HD), grid or list with details, and an A–Z bar to jump through when sorted by name. Each library remembers its choices, on every device
- **Row display settings:** every row on Home and on each library page can be Posters, Artwork, **Showcase**, **Full Showcase** (the row fills the whole screen, one title at a time over its artwork; swipe on a phone, ◀▶ on TV), **Film strip**, **Lightning split** or **Cressida**, in three sizes, saved per user and shared with the phone. Long-press a card (or use *Customize rows*) to change one
- **Showcase rows:** focused, the row fills the screen with the item's artwork, logo, details and overview, and Left/Right step through it. Optional wrap-around and backdrop rotation
- **Detail pages:** movies, episodes and series (season chips and episode row), with resume/from start, watched, favourite, cast and similar items
- **Music (TV and phone):** music libraries browse by album (square covers, same sort and filters) or artist. Album pages list the tracks with Play, Shuffle and *Instant mix*; artist pages show their albums. The player shows the album cover, and on a phone music keeps playing in the background with lock-screen controls (when background audio is on)
- **Live TV (TV and phone):** when the server has a tuner, the Live TV library opens a guide of the next three hours (move it later or earlier), what's on now per channel with progress and what's next, and recordings. Select what's airing to watch the channel; select a later programme to record it or cancel its recording (● marks scheduled ones)
- **Your lists (TV and phone):** *Add to…* on any movie, episode or show puts it in a playlist or collection, or a new one. Playlists can be reordered, trimmed, renamed and deleted (*Edit* on the playlist). Collections list their films on their page, and accounts allowed to manage collections can take films out
- **Playlists:** large tiles (stylized art when a playlist has no wide image), an optional progress count or bar, grouping by tag with a jump list, and a playlist page with a cinematic header, thumbnails, Play all and Shuffle
- **Playback:** a device profile built from the TV's real decoders, HDR formats and HDMI audio passthrough; the server picks direct play, remux or transcode. A direct-play decoder failure falls back to a transcode and is remembered for that format. Progress is reported to the server
- **Player:** D-pad controls with seek bar, audio and subtitle selection (including external subtitle files), and an Info panel showing the play method, the server's transcode reasons and the decoders in use
- **Playback settings (per TV):** bitrate and resolution caps, and an Auto / Always / Never override for every video codec, HDR format and audio codec, alongside what the TV reports and any failures learned on it
- **Playback test:** plays bundled clips (H.264, HEVC incl. 10-bit, HDR10, HLG and Dolby Vision profiles 5 and 8.1, VP9, AV1, MPEG-2; AAC, MP3, Dolby Digital/Plus, DTS, TrueHD, Opus, Vorbis, FLAC) and compares what really plays with what the TV claims, then suggests overrides. Detail pages have a **Playback info** button showing what the server would do for that item
- **Audio channel test:** walks through every speaker in stereo, 5.1 (Dolby Digital, Dolby Digital Plus, TrueHD, DTS, AAC, PCM) and 7.1 (PCM). Each speaker says its name, then plays noise, lit up on a room map; select a speaker to repeat it. It shows whether the TV passes the bitstream to your receiver or decodes it, and warns when it is downmixing
- **Plugins** (Home → Plugins), built in and switchable per TV:
  - **Watching out of order:** before an episode plays, checks that what comes before it has been watched — including specials placed before, during or after seasons, or after the finale — and spots gaps in episode or season numbering that mean something is missing from your library. Offers to play the earlier one, mark it watched, or play anyway. Looks at just the previous episode, the season, or the whole series. From a playlist or collection it covers films too (a franchise's earlier films), offers something safe to watch from the same list, and asks before shuffling in anything that's ahead of you
  - **Writing pane:** a Fountain screenplay editor for a Bluetooth keyboard, beside the video while it keeps playing (Ctrl+E or *Write* in the player; on a phone, turn it upright for video on top and room for the keyboard) or full screen from Home. Highlights scene headings, characters and more as you type, has element shortcuts (Ctrl+1–6) and video keys (Ctrl+K play/pause, Ctrl+J/L seek), autosaves, backs up to your Jellyfin account (queued and retried when offline), and imports and exports Fade In's own `.fadein` files as well as `.fountain`. An optional **computer transfer** page (off until you switch it on — Documents on TV, the ＋ menu in Writing on a phone — PIN-protected, turns itself off after 15 minutes, and on a phone also when Nitrate goes to the background) lets a browser on your network download and upload scripts
- **Your pages, your way (TV and phone):** edit Home, every library's overview page, and pages of your own: reorder, hide and rename rows, choose their look, and add rows from a filter (type, library, genres, watched state, decade, rating, 4K/HD, sort), a collection or a playlist, with a live preview. Pin your own pages to Home. Layouts follow you to every device
- **Display choices:** switch off ratings (community, critic, age), year, runtime, genres, plot overviews, taglines, quality labels (4K, HDR, Dolby Vision, Atmos, 5.1), progress bars, watched ticks, unwatched counts, logos, cast and "More like this"; hide spoilers for episodes you haven't seen; pick an accent colour or take it from artwork; true black for OLED. Per account, synced
- **Admin tools (server admins, TV and phone):** on any item, *Manage* edits metadata (titles, overview, tagline, dates, ratings, genres, tags, studios, cast and crew, episode numbering and special placement, external ids, field locks), *Identify* re-matches it against online databases, *Images* lists, deletes, finds provider artwork or uploads your own (phone), and *Refresh* rescans with options to replace images and regenerate trickplay. A *Server* screen scans libraries, runs and stops scheduled tasks with live progress, shows the activity log, lists connected devices with what they're playing (message, pause, resume, stop), and manages users (permissions such as downloads, transcoding, remote access, admin; passwords; add and delete). Intro/credits markers can't be edited: Jellyfin's API only reads them
- **Phone and tablet look:** artwork first: every row on Home and on each library's page can be *Posters*, *Artwork* (wide pictures), a *Showcase* of big swipeable artwork cards, a *Film strip* (a tilted strip of film; the frame in the gate is named below), a *Lightning split* (two titles to a card, split by a glowing bolt) or *Cressida* (half colour, half monochrome under tattoo-like linework, title up the edge, in twelve inks: Ivy, Tribal, Dragon, Constellation, Waves, Deco, Magic, Songbird, Flames, Geometry, Thorns, Circuit; the ink colour is *Smart* by default, picked per card from its artwork so it stands out without clashing, or the accent, or a colour of your own), picked from the row's own header (Home starts as showcases and artwork; library pages as posters). Screens are tinted by each title's artwork, a floating glass navigation pill, and artwork that morphs from the card you tap into its page
- **TV home screen:** what you're partway through and the next episodes appear in Android TV's *Play Next* row, and a *Nitrate* channel shows Next Up and new additions; selecting one opens or plays it in Nitrate. Kept fresh every few hours and after you watch
- **TV search and voice:** Home → *Search*, the remote's search/mic button, or *Speak* on the search page (when the TV has speech recognition); results update as you type, with recent searches and people
- **Search:** as you type, across movies, shows, episodes, collections and people, with recent searches and pages for each person
- **Player (phone and tablet):** double-tap the sides to skip 10 s (taps add up), double-tap the middle to pause, swipe up/down on the left for brightness and on the right for volume (only steady swipes away from the screen's edges count, never a flick; the level rests at 50% on the way and "Set to 50%" puts it back; Settings → Playback turns swipes off), pinch to fill the screen, and thumbnail previews while scrubbing (when the server has trickplay images). **Skip intro / recap / credits** buttons when the server marks them (media segments, e.g. from an intro-detection plugin), and an **Up Next** card with a countdown that rolls into the next episode in viewing order, specials included, also from downloads when offline
- **Playback extras (TV and phone):** speed (0.5–2×), a sleep timer (15–90 min or end of this), **night mode** (evens out loud and quiet parts; per device), subtitle timing (±0.25 s / 1 s steps), **subtitle search** through your server's subtitle plugin, and subtitle styling (size, colour, background, edge, position). Audio and subtitles you pick are **remembered** (per series, so the next episode follows; per film for movies), matched by language and track name (Commentary, Signs & Songs), and follow you to other devices. Details pages show the tracks Play will start with and let you change them first; otherwise your server's language settings decide
- **Remote control:** Nitrate shows up as a controllable device in Jellyfin. Other apps (or another Nitrate) can start, pause, seek, skip and stop playback, change volume and send messages. On a phone, *Settings → Control a device* is a remote for your TV, and *Play on another device* in the player hands what you're watching to it at the same spot
- **Watch together (SyncPlay), TV and phone:** start or join a group (Home → *Watch party* on TV, *Settings* or the player's *More* on a phone) and whatever anyone plays, pauses or seeks happens for everyone, in step with the server's clock. If someone buffers, the others wait; small drift is fixed by nudging the speed, large drift by a jump. Works with Jellyfin's own apps in the same group. Needs SyncPlay access on your account (on by default)
- **Phone extras:** picture-in-picture (also when you leave the app) and background audio with lock-screen controls
- **Smart downloads:** per show, keep the next 1–10 unwatched episodes downloaded; episodes it added are deleted once watched (here or anywhere), topped up every few hours and after you watch
- **Server-side settings (TV and phone):** Settings shows what's set for your account on the Jellyfin server rather than on the device (preferred audio and subtitle languages, subtitle mode, playback permissions and bitrate limits, Home options, account limits, server version), each marked with whether it applies in Nitrate or only in Jellyfin's own apps, and where to change it; copyable
- **Downloads (phone and tablet):** download a movie, episode or whole season as the original file or as a smaller copy your server converts (1080p, 720p, 480p or 360p, H.264 or HEVC, AAC stereo), with the size shown before you choose, and the audio and subtitles to start with (your earlier picks for the show or film, else your server's language settings). A smaller copy can have its subtitles burned in by the server, exactly as styled (Burn-In Subtitles). Downloads run in the background with a progress notification, can wait for Wi-Fi, resume after an interruption (originals), and keep their subtitles and artwork. Downloaded items play from the device even when online, and what you watch offline is sent to the server when it's back (if you didn't watch it elsewhere since)
- **Offline:** if the server can't be reached at startup, Nitrate opens an offline home with plugin pages such as Writing, and returns to normal once the server answers
- **Settings sync:** row and view settings are stored in your Jellyfin display preferences, so they follow you to other TVs

## Roadmap


## Stack

| Area | Library |
| --- | --- |
| UI | Jetpack Compose, `androidx.tv:tv-material` |
| Navigation | Navigation Compose (type-safe routes) |
| Server API | Nitrate's own multiplatform Jellyfin client ([Ktor](https://ktor.io) + kotlinx.serialization), contract-tested against Jellyfin's OpenAPI spec |
| Playback | AndroidX Media3 ExoPlayer |
| Images | Coil 3 |
| Storage | DataStore Preferences |

Build tooling: AGP 9.5, Gradle 9.9, Kotlin 2.4, JDK 17+. compileSdk 37.2, minSdk 24, targetSdk 36.

## Testing surround formats Nitrate can't bundle

The audio channel test also lists files from your own server whose title contains **Nitrate Test**. They are always played as the original file, so the real bitstream (TrueHD, E-AC-3 7.1, DTS-HD, Atmos) reaches your receiver.

- **Map-following walk-throughs:** encode the bundled master `app/src/main/assets/channeltest/71_flac.mka` (or `51_flac.mka`) with your own encoder, e.g. Dolby Media Encoder for 7.1 TrueHD or E-AC-3, and title it with *Walk* and the layout, e.g. `Nitrate Test Walk 7.1 TrueHD`. Speakers take 3-second turns in the order FL, FR, C, LFE, then RL, RR, SL, SR for 7.1 (SL, SR for 5.1), and the map lights each one.
- **Any other test file** (a receiver maker's or Dolby/DTS demo): title it `Nitrate Test …` with the layout, e.g. `Nitrate Test Atmos demo 7.1`. It plays with the output readout (bitstream or PCM and channel count), without the map following.

## Testing

```bash
./gradlew test :core:jvmTest
```

Unit tests cover the device profile, the playback-test advisor, downloads, and the Jellyfin client, which `JellyfinContractTest` checks against Jellyfin's OpenAPI spec (`tools/trim-openapi.py`). `JellyfinLiveTest` runs the client and downloads against a real server when `JELLYFIN_URL`, `JELLYFIN_USER` and `JELLYFIN_PASSWORD` are set. The test clips in `app/src/main/assets/testclips` are generated by `tools/generate-test-clips.sh`, plus `tools/generate-dolby-vision-clips.sh` for Dolby Vision (needs [dovi_tool](https://github.com/quietvoid/dovi_tool) and Dolby's [mp4muxer](https://github.com/DolbyLaboratories/dlb_mp4base); it checks the profile and that every frame carries Dolby Vision metadata), and the speaker walk-throughs in `app/src/main/assets/channeltest` by `tools/generate-channel-test.sh` (needs ffmpeg with libflite, and [dcaenc](https://gitlab.com/patrakov/dcaenc) for DTS). The latter runs `tools/check-channel-isolation.py`, which fails if any channel carries sound outside its own slot.

## Building

Requires the Android SDK (platform 37.2). Set `sdk.dir` in `local.properties` or `ANDROID_HOME`.

```bash
./gradlew assembleDebug
```

The APKs land in `tv/build/outputs/apk/debug/` and `mobile/build/outputs/apk/debug/`. Install with:

```bash
adb install -r tv/build/outputs/apk/debug/tv-debug.apk
```

Debug builds use the application IDs `dev.nitrate.tv.debug` and `dev.nitrate.app.debug`, so they sit alongside release builds.

### Audio decoder (DTS, TrueHD)

Release builds draw styled (ASS/SSA) subtitles with [libass](https://github.com/libass/libass) (ISC, with FreeType, HarfBuzz and FriBidi), in a layer over the picture with the file's own fonts, built by `tools/build-libass.sh` (needs the Android NDK and meson) and cached by `release.yml`; without it, those subtitles are drawn more simply by Media3. Details: `ass-renderer/README.md`.

Dual-layer Dolby Vision (profile 7, from UHD Blu-ray) direct plays: as Dolby Vision where the device decodes profile 7; converted to profile 8.1 while it plays (with [libdovi](https://github.com/quietvoid/dovi_tool), MIT, built by `tools/build-libdovi.sh`, needs Rust; cached by `release.yml`) where the device decodes profile 8, so it still shows as Dolby Vision; otherwise as its HDR10 base layer. 3D films (side by side or top and bottom) are shown in 2D, one eye's view at its proper shape, unless Playback settings say to leave them for a 3D screen; Blu-ray 3D (MVC) plays as its 2D picture.

Release builds include FFmpeg decoders for DTS, Dolby TrueHD, Dolby Digital (Plus) and ALAC, used only when a device can't decode them itself or pass them to the receiver, and for H.264 (including 10-bit "Hi10P"), MPEG-2, MPEG-4 Part 2 and VC-1 video up to 1080p when the device has no decoder for them (interlaced video is still converted by the server, which deinterlaces). FFmpeg is built LGPL, audio-only, by `tools/build-ffmpeg.sh` (needs the Android NDK); `release.yml` builds and caches it. Without it, everything still builds and those formats are converted by the server. Details and licences: `ffmpeg-decoder/README.md`, and Settings → Open-source licences in the apps.

## Releases

`.github/workflows/release.yml` builds signed release APKs for both apps and publishes them on the repository's Releases page:

- **Release:** push a tag such as `v0.2.0`.
- **Test build:** Actions → Release → *Run workflow*, on any branch. It is published as a pre-release named `dev-<run number>`.

Every build has a higher version code, so it installs over the previous one. On a phone, open the release on GitHub and tap the `nitrate-mobile-….apk` (allow installs from your browser when asked). On a TV, use an app such as Downloader, or `adb install -r nitrate-tv-….apk`. On Windows, run `nitrate-desktop-….msi` (it isn't code-signed yet, so SmartScreen asks first: *More info* → *Run anyway*), or unzip `nitrate-desktop-….zip` anywhere and run `Nitrate.exe`; the installed app updates itself the same way, the ZIP opens the release page (see `docs/features/windows.md`).

**Updates in the app.** After the first install, Nitrate updates itself: when it opens (at most every six hours) it checks this repository's releases for a newer build of the same kind (dev builds follow dev pre-releases, release builds follow releases), shows what's new, downloads the APK, checks it against the release's `SHA256SUMS`, and hands it to Android's installer. Android asks once to let Nitrate install apps, and may ask to confirm each update. *Check for updates* and the automatic check are in Settings (phone) and Playback settings (TV). Debug builds don't update.

### Dev builds (no setup)

Until a release key is set up, every build is signed with the public dev key in `signing/` and published as a **Nitrate Dev** pre-release. Dev builds install as their own apps (`dev.nitrate.app.dev`, `dev.nitrate.tv.dev`), update from one dev build to the next, and never clash with real releases. The key isn't secret, so only install dev builds from this repository's Releases page.

### Signing key (for real releases)

Android only updates an app with an APK signed by the same key, so releases use a key kept in the repository's secrets. Create it once on your computer (needs a JDK for `keytool`) and keep a backup: losing it means uninstalling before the next release can install.

```bash
keytool -genkeypair -keystore nitrate-release.jks -alias nitrate -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Nitrate"
```

Then add three secrets under Settings → Secrets and variables → Actions, or with the GitHub CLI:

```bash
base64 < nitrate-release.jks | tr -d '\n' | gh secret set NITRATE_KEYSTORE_BASE64 -R trumblejoe/nitrate
```

```bash
gh secret set NITRATE_KEYSTORE_PASSWORD -R trumblejoe/nitrate
```

```bash
gh secret set NITRATE_KEY_ALIAS -R trumblejoe/nitrate --body nitrate
```

`keytool` asks for one password; use it for `NITRATE_KEYSTORE_PASSWORD`. Without the secrets the workflow makes a dev build instead; local `assembleRelease` builds are signed with the debug key.

## Project layout

| Module | What it is |
| --- | --- |
| `core` | Kotlin Multiplatform (JVM + iOS): Nitrate's own models, the `MediaServer` interface and its Jellyfin client, and all platform-neutral logic (rows, playback rules and test advisor, episode order, Fountain/.fadein, transfer server, plugins). |
| `core-android` | Android implementation: HTTP engine and device identity for the Jellyfin client, on-device storage, the decoder/display probe, `PlaybackSession` (Media3), settings sync, shared view models and `AppContainer`. |
| `tv` | Android TV app (Compose for TV), application ID `dev.nitrate.tv`. |
| `desktop` | Windows app (Compose for Desktop; Linux and macOS run it too): the phone/tablet screens in a window, playing in libmpv (LGPL build). `./gradlew :desktop:run` starts it; `tools/build-libmpv-windows.sh` builds libmpv for Windows. |
| `mobile` | Android phone/tablet app (Material 3, bottom bar on phones, side rail on tablets), application ID `dev.nitrate.app`. Screens use only multiplatform-ready libraries; Android-only pieces live in its `platform` package. |

Builds: `./gradlew assembleDebug` produces `tv/build/outputs/apk/debug/tv-debug.apk` and `mobile/build/outputs/apk/debug/mobile-debug.apk`. `./gradlew :mobile:testDebugUnitTest` also renders phone and tablet screenshots against a fake server into `mobile/build/outputs/roborazzi/`.

### Toward iOS

Phase 2 (done) made `core` Kotlin Multiplatform with its own Jellyfin client, so the server code already compiles for iOS; phase 3 moves `mobile`'s screens to Compose Multiplatform with an AVPlayer/VLCKit player chosen per file. iOS builds need macOS (GitHub's macOS runners can build and upload to TestFlight).

## Notes

Nitrate is an independent client and is not affiliated with the Jellyfin project.
