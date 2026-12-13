# Backlog

Open work only, one line each, newest at the bottom of its section. When something is done it is removed from here (git history and the feature docs record what was done). Search it rather than reading it whole.

## To try on real devices
- Watch groups menu stop: on the Fire Stick, the stop appearing once groups load (and before Settings in a menu arranged earlier), the list of groups with the D-pad; on a phone, the Watching together heading's Group page(s) button.
- Watch group pages: on the Fire Stick, the conversation panel's message box and the side panel with the D-pad; on a phone, writing a message between episodes and seeing it on the other account's page (not in its playback).

- Check with your phone: thresholds (HDR peak ratio, tone heard, film-motion steps) need real measurements; Android phones at 60 fps answer film motion "Not sure".
- Windows: the media overlay and media keys (`WindowsMediaControls`), picture in picture, Clearer dialogue / Night / upmix through mpv, refresh-rate matching, HDR passthrough, bitstreaming, hardware decoding, the MSI and ZIP.
- Windows crash on playing: the two crashes on the first real PC (5 December, 0.1.150) were in Skia finishing a frame of the window (Direct3D) while playing, fixed that day (`f9162b6a` stopped freeing a frame the screen was still drawing; mpv now draws in its own window); a play on 6 December ended cleanly and none has crashed since. Confirm with a full episode on the current release: the log folder fills (nitrate.log, mpv.log), and "Nitrate closed while playing" and its Send report work after a crash, if one ever happens.
- Windows/tablets with a mouse: the card's Play on hover and right-click menus with a real mouse and touchpad (and a touch screen PC never showing the hover Play); the dark look on a real monitor.
- Downloads: "Shows you are watching" picking the right next parts of a show, a playlist and a watch group's title; offline plays counting for the group or playlist they were started from.
- Playback: the server keeping HDR when it converts; Nitrate's decoder before the server (VC-1 on the Fire TV); dropped-frame counts per decoder; the iPhone's decoder probe.
- Playback test's new formats: the Opus and AAC 5.1 walks' channel tap (levels per slot on real decoders, incl. a device whose own Opus decoder misplaces the centre), the phone's Opus speaker walk heard through a receiver, AV1 and VP9 HDR10 clips on decoders with and without HDR, the subtitle check's timing on a slow box (each kind drawn by Media3, libass and VobSub at the expected moments; how many 100 ms looks a line needs), HE-AAC and Dolby Vision profile 7 on real library files (converted, base layer, failed), and "Server burns it in" per kind with a real conversion.
- Movie night: the TV's QR code scanned from a sofa (size, distance, the address the TV uses reaching guests' phones on the home Wi-Fi), and the guest page in phone browsers (Safari, Chrome; posters loading without signing in, the base path, the 8-second refresh).
- Movie night: "asked" and "changed" news reaching phones in time (join prompt, votes appearing on the TV), several accounts on one TV counting their own history (device tokens), and a group's pick counting as Group for the members here.
- Movie night: the deal's feel on a real library (moods from Jellyfin's genres and tags, time fit with episodes, Deal again variety, Because you watched tags), and the TV screens' focus and look (not compiled or shot in the cloud session that built them: no Android SDK there).
- Family, locked titles: the PIN pad over a remote Play from another app and over SyncPlay on a TV; "Everything for 2 hours" locking again when the TV sleeps (Android TV's own sleep, Fire TV's screensaver); Google TV's channels and Play Next dropping a title once it's locked; a new-episode notification for a locked show never coming.
- Family, across devices: two of a child's devices sharing one allowance (minutes from each added up within about a minute), time given from a parent's phone reaching the TV mid-episode, and a device that was offline all evening reporting its minutes when it's back.
- Family, bedtime: the wind-down's dimming over the player and video surfaces (HDR, tunneled playback) and the sound fading on each player (ExoPlayer volume with passthrough to a receiver may not fade: bitstreamed sound has no volume), a long film pausing at bedtime on each platform, the goodnight screen against the TV's own sleep timer and the phone's lock screen, minutes counted while the app is in the background on a phone (picture in picture).
- Ways of watching on real files: the line-count thresholds telling full subtitles from signs and songs, foreign lines and hearing-impaired (`TrackKinds` FULL_SPREAD/FULL_SPOKEN/PARTIAL_OF_FULLEST/HEARING_IMPAIRED_SOUNDS) across the library's anime, Korean shows and English films; picture subtitles (PGS, VobSub) measured from their packets (`TrackMeasure.FromPackets`, the 100-byte clear threshold); real servers filling `OriginalLanguage` in Jellyfin's details (TMDB/TVDB) for shows and films; a release mixing track orders across a season coming out the same; downloads choosing the same offline; Group Watch Sessions with one person subbed and another dubbed; the Android builds, screenshot tests and the live Jellyfin check (not run where this was written).
- Listening on real files: how likely English comes out for real dialogue (accents, shouting, music under it) against lines in another language, the 15% threshold and the 0.7 s shortest line (`TrackPicking.OwnAtMost`, `ListenMinMs`), how long an episode and a film take on a typical server, the plugin loading Whisper.net and its native libraries in Jellyfin on Docker, Windows and macOS (a plain Linux Jellyfin 12.4 loads it and makes a track by listening), and the models' first download from the companion-models release (made by the first release after this change).
- Track fixes on real files: how often mkvmerge-made MKV files have padding after the track list (otherwise tags that must be added are refused); Jellyfin's rescan picking up changed tags and the new `….forced.ass/.srt` files, and naming them from the file name; the sign heuristics and the frame-text thresholds (`FrameText.MinMarks`/`MinSharp`) on real anime and live-action episodes; hearing-impaired language marks across real SDH tracks.

## Ideas offered, not yet chosen
- Watch group pages: an older thread's conversation on the page.
- Watch group pages: on the Fire Stick, reacting and replying from the whole conversation; on a phone, a reply and a reaction seen from the other account.
- Windows keyboard on a real PC: Backspace and Alt+Left going back (Esc in the window, as the mouse's back button), the first arrow with nothing focused (the window's own onKeyEvent), and the arrows through every page (library grids, details, Settings); and that letters typed into Search land there (a test's key presses don't type).
- In-player chat beside the picture: on the Fire Stick, the smaller picture snapping in and out as the column opens and closes (a SurfaceView), focus through the column and its messages with the D-pad, and the column opening again on the next episode; on a phone, turning it upright and sideways with the chat open (the video view is rebuilt as the split changes), the keyboard over the pane, and on an iPhone and in Windows the same pane.

- Requests through Jellyseerr / Overseerr (search shows "Request", a "Your requests" row; the Companion holds the address).
- Photos and home videos: timeline, slideshow, photos as the screensaver.
- Apple TV (tvOS) app from the shared code.
- Trakt sync in the app, per person.
- Android film-motion measurement through the camera's high-speed mode.
- The TV asking a phone to check when Nitrate isn't open on it (a notification through the Companion).
- TV sections as one switcher at the page's top corner ("Films / Recommended", ◀▶ to step, OK for a list) instead of in the menu (direction B of the sections redesign).
- TV sections as menu stops of their own ("Films · All"), libraries made groups automatically (direction C of the sections redesign).
- In-task tabs (phone Live TV, Manage item, Server admin, the writing story tabs, the page editor's row builder) looked at with the same eye as page sections.
- Movie night: a background notification for "asked" on phones with the app closed (like watch group requests), the queue playing on by itself after the winner (Up Next from tonight's queue), guests seeing the night's posters blurred like spoilers when an account here hides spoilers, and a Companion "room fit" score from everyone here's diary ratings (anonymous).
- Family: live TV programmes and recordings locked by their rating (channels are never locked today).
- Family: the TV's Family page listing children on other accounts with Give more time, as the phone's does for admins; Settings' tools (test plays, sound checks) behind the parent PIN on a locked device.
- Second subtitles over the main ones' top lines on iPhone (Apple's player draws the main subtitles) and on the PC in the plain looks (mpv draws the track as it is): move the second line below a main line placed at the top there too.
- Forced tracks: where an episode has translations burned into the picture for some foreign lines, leave out the foreign lines without one as untranslated on purpose (offered, not chosen: it would drop lines on releases that burn in some translations and put others in a subtitle track).

## Windows, not done yet

- Code signing, the Microsoft Store (MSIX), Windows on ARM, notifications while the PC app is closed (a startup task, or Windows' own scheduled task), casting from the PC tried with a real Chromecast (and Windows Firewall's first-use question for finding them), following another device's playback in the media overlay, Readium for EPUBs.
- An Appearance choice (Dark / Follow Windows / Light) for those who want the desktop light; it's always dark for now (the light look works, phones and tablets follow the system).
- A right-click menu for every card (Play from the start, Mark watched, Add to a list, Go to the show), as the TV's details More has; today a right-click opens only what a long press already opens (Watching together cards, playlist entries).

## Housekeeping

- Translation-ready text, what's left: everything the apps show from the Companion is coded now; the Companion's own pages in Jellyfin's dashboard (`configPage.html`, with the logic settings' labels from `SettingsController`, and the sign-in pages `SsoController` draws) are English throughout, a separate piece if they're ever translated; the listening shell's reasons (`Hosting/Listening.PrepareAsync`, the shell's contract) are matched by their English in `TrackFixer.ListeningSaid`; a made track's `Evidence` counts (kept, never shown) are keyed by the English reasons; language names beyond the 18 common ones in `languageName` show their code.
- English still built in shared code: numbers in sizes, dates and frame rates are written the English way (no locale number format).

- Delete the `receivers-db` branch on GitHub (this environment can't).
- Panes: a stained-glass look for the panes (leaded lines over the pictures) as an alternative to the clear front pane.
- iOS problem reports: MetricKit's crash and hang diagnostics (`MXDiagnosticPayload`) added to Send report, as Android adds logcat.
- TV: a Reports list for admins (the phone's Settings → Admin → Reports), reading the Companion's `/Nitrate/Reports`.
- Try on a real Windows PC: a report's "This PC" (PowerShell's graphics driver, displays, sound devices) and "Windows' records" (event log entries, `Report.wer` files) after a real crash.
- Offer a memory dump after a native crash on Windows (WER `LocalDumps` for Nitrate.exe), saved for the person to send by hand, never sent automatically (too big and too personal).
- Release key: add NITRATE_KEYSTORE_* secrets so stable and beta are signed privately under the plain app ids and the "Nitrate" Windows product (one reinstall from the .dev apps and "Nitrate Dev", then betas switch on and off as now).
- Try on the 4-screen AMD PC: the own-window player's overlay window (controls showing, following moves, full screen, picture in picture and other screens, keys and focus after Alt+Tab, no crash on Play).
- Smart subtitle styling on real devices: libass with the bundled typefaces on a low-end TV, the line kinds on real SRT tracks (Game of Thrones Dothraki, Psycho-Pass signs), the accent colour from real artwork, the iPhone overlay's sizes beside Apple's own subtitles, signs typeset on real signs (the thresholds in `PictureText`: cell density, contrast, the 40% low-writing limit) and how long the picture reading takes per episode on the household server.
- Smart subtitle styling, not built: keeping subtitles off faces (needs a face-finding model on the Companion), typesetting the plain sign lines of styled (ASS) files, and typesetting on the iPhone (Apple's player draws every line one way).
- Smart subtitle styling in mpv on iPhone (`MpvSubtitleOptions` and `sub-add` as on Windows) and bundled typefaces for the iPhone overlay.
- Fansub practice on real shows: the cut threshold (0.32) on dark or fast scenes, how long the cut reading takes on the household server, the perspective turn on real signs (calibrated only on libass's own drawing), and tracking through camera shake.
- Typesetting, limits found: tilting up or down (`\frx`) can't be read from the lettering (under 5% change at 25 degrees); a curved sign split by a wide word gap is read as its longest word, so the translation sits under that word; script and handwritten lettering is read as sans or serif; the clip is upright, not turned with a slanted sign.
- Themes: look at all ten on Windows (the new typefaces, Paper light on a real monitor); the TV was reviewed on a Fire TV Stick.
- Themes: try Drench on a real TV: the ease re-themes the whole page for 700 ms after focus rests; if it stutters on low-end boxes, ease fewer steps or only the backdrop.
- Try the phone's show and season page arrangements on a real phone and on Windows (Timeline's strip and season bar by touch and mouse, the tabs, the grid on a tablet).
- Subtitles in the black bars: try smart and fansub (libass) tracks on a real TV with a scope film (plain text and PGS tried on the Fire Stick), on a phone held upright, and on Windows; and give the iPhone's Apple player the setting (its lines are drawn over the whole screen, so off isn't honoured there yet).
- Subtitles in the black bars: a smart (libass) line on its own sits as low as two lines would; centring it needs per-event margins (one-line and multi-line styles in the smart script, their `MarginV` set from the bar through `ass_set_style_overrides`).
- Subtitles in the black bars: try a scope film encoded 16:9 on Windows once the Companion has measured it (plain, smart and fansub tracks); without the Companion, Windows and the iPhone's mpv could check frames as Android does (mpv's `screenshot-raw`), and the iPhone's mpv could centre a line on its own (its plain text has one margin).
- TV player's Info overlay draws slowly (Fire TV 4K Max, 0.1.193 report: 131 of 388 frames over 100 ms while Info was open, worst 991 ms): find what it recomposes each tick.
- TV Home draws late most of the time even at 60 Hz (Fire TV 4K Max, 0.1.193 report: 735 of 948 frames late, typical 48 ms, worst 1.8 s): find the expensive frames (art, row reveal, effects).
