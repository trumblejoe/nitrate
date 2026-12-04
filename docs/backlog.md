# Backlog

Open work only, one line each, newest at the bottom of its section. When something is done it is removed from here (git history and the feature docs record what was done). Search it rather than reading it whole.

## To try on real devices

- Check with your phone: thresholds (HDR peak ratio, tone heard, film-motion steps) need real measurements; Android phones at 60 fps answer film motion "Not sure".
- Windows: the media overlay and media keys (`WindowsMediaControls`), picture in picture, Clearer dialogue / Night / upmix through mpv, refresh-rate matching, HDR passthrough, bitstreaming, hardware decoding, the MSI and ZIP.
- Downloads: "Shows you're watching" picking the right next parts of a show, a playlist and a watch group's title; offline plays counting for the group or playlist they were started from.
- Playback: the server keeping HDR when it converts; Nitrate's decoder before the server (VC-1 on the Fire TV); dropped-frame counts per decoder; the iPhone's decoder probe.
- Playback test's new formats: the Opus and AAC 5.1 walks' channel tap (levels per slot on real decoders, incl. a device whose own Opus decoder misplaces the centre), the phone's Opus speaker walk heard through a receiver, AV1 and VP9 HDR10 clips on decoders with and without HDR, the subtitle check's timing on a slow box (each kind drawn by Media3, libass and VobSub at the expected moments; how many 100 ms looks a line needs), HE-AAC and Dolby Vision profile 7 on real library files (converted, base layer, failed), and "Server burns it in" per kind with a real conversion.
- Movie night: the TV's QR code scanned from a sofa (size, distance, the address the TV uses reaching guests' phones on the home Wi-Fi), and the guest page in phone browsers (Safari, Chrome; posters loading without signing in, the base path, the 8-second refresh).
- Movie night: "asked" and "changed" news reaching phones in time (join prompt, votes appearing on the TV), several accounts on one TV counting their own history (device tokens), and a group's pick counting as Group for the members here.
- Movie night: the deal's feel on a real library (moods from Jellyfin's genres and tags, time fit with episodes, Deal again variety, Because you watched tags), and the TV screens' focus and look (not compiled or shot in the cloud session that built them: no Android SDK there).
- Family, locked titles: the PIN pad over a remote Play from another app and over SyncPlay on a TV; "Everything for 2 hours" locking again when the TV sleeps (Android TV's own sleep, Fire TV's screensaver); Google TV's channels and Play Next dropping a title once it's locked; a new-episode notification for a locked show never coming.
- Family, across devices: two of a child's devices sharing one allowance (minutes from each added up within about a minute), time given from a parent's phone reaching the TV mid-episode, and a device that was offline all evening reporting its minutes when it's back.
- Family, bedtime: the wind-down's dimming over the player and video surfaces (HDR, tunneled playback) and the sound fading on each player (ExoPlayer volume with passthrough to a receiver may not fade: bitstreamed sound has no volume), a long film pausing at bedtime on each platform, the goodnight screen against the TV's own sleep timer and the phone's lock screen, minutes counted while the app is in the background on a phone (picture in picture).

## Ideas offered, not yet chosen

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
- Family: Home's corner on a child's profile saying the time left and tonight's bedtime ("35 min left today · Bedtime 7:30", in the proposal's mock-ups; the note ten minutes before is built).
- Family: Jellyfin's Custom rating (an admin's override) read beside the official one for the lock (needs the `CustomRating` field asked for in every list).
- Family: live TV programmes and recordings locked by their rating (channels are never locked today); the phone remote saying "Enter the PIN on the TV" when the TV asks (the TV shows its PIN pad itself).
- Family: the TV's Family page listing children on other accounts with Give more time, as the phone's does for admins; Settings' tools (test plays, sound checks) behind the parent PIN on a locked device.

## Windows, not done yet

- Code signing, the Microsoft Store (MSIX), Windows on ARM, tray notifications, Cast, following another device's playback in the media overlay, Readium for EPUBs.

## Housekeeping

- Delete the `receivers-db` branch on GitHub (this environment can't).
- Panes: a stained-glass look for the panes (leaded lines over the pictures) as an alternative to the clear front pane.
