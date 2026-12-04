# Backlog

Open work only, one line each, newest at the bottom of its section. When something is done it is removed from here (git history and the feature docs record what was done). Search it rather than reading it whole.

## To try on real devices

- Check with your phone: thresholds (HDR peak ratio, tone heard, film-motion steps) need real measurements; Android phones at 60 fps answer film motion "Not sure".
- Windows: the media overlay and media keys (`WindowsMediaControls`), picture in picture, Clearer dialogue / Night / upmix through mpv, refresh-rate matching, HDR passthrough, bitstreaming, hardware decoding, the MSI and ZIP.
- Downloads: "Shows you're watching" picking the right next parts of a show, a playlist and a watch group's title; offline plays counting for the group or playlist they were started from.
- Playback: the server keeping HDR when it converts; Nitrate's decoder before the server (VC-1 on the Fire TV); dropped-frame counts per decoder; the iPhone's decoder probe.
- Playback test's new formats: the Opus and AAC 5.1 walks' channel tap (levels per slot on real decoders, incl. a device whose own Opus decoder misplaces the centre), the phone's Opus speaker walk heard through a receiver, AV1 and VP9 HDR10 clips on decoders with and without HDR, the subtitle check's timing on a slow box (each kind drawn by Media3, libass and VobSub at the expected moments; how many 100 ms looks a line needs), HE-AAC and Dolby Vision profile 7 on real library files (converted, base layer, failed), and "Server burns it in" per kind with a real conversion.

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

## Windows, not done yet

- Code signing, the Microsoft Store (MSIX), Windows on ARM, tray notifications, Cast, following another device's playback in the media overlay, Readium for EPUBs.

## Housekeeping

- Delete the `receivers-db` branch on GitHub (this environment can't).
- Panes: a stained-glass look for the panes (leaded lines over the pictures) as an alternative to the clear front pane.
