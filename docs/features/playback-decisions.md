# How a file comes to play

How Raven and the Jellyfin server decide how a video plays on a device: what the device says it can do, what Raven tells the server, what the server does, what the player does with it, and what happens when any of that turns out to be wrong. This is the most important path in the client and the easiest to break, so it is written down here as a whole. `playback.md` has the detail of each part; this page is the map.

Read CLAUDE.md first: its playback rules (nothing learned from failures, checks only find and offer, playback settings per device) apply throughout.

## The parties

| Party | What it does | Where |
| --- | --- | --- |
| The device | Reports its decoders, display and sound output. The report can be wrong. | Android: `core-android/playback/DeviceProbe`. iOS and Windows: `ios.md`, `windows.md` |
| Raven's rules | Turn the report and the user's choices into limits. | core `playback/CapabilityRules` |
| The device profile | Those limits written in Jellyfin's terms and sent with every play. | core `jellyfin/DeviceProfile.kt` (`JellyfinDeviceProfile.create`) |
| The server | Compares the file with the profile, then plays it as it is, repackages it, or converts part or all of it. | Jellyfin's `PlaybackInfo` |
| The player | Picks a decoder for what arrives, plays it, and recovers when a decoder fails. | core-android `playback/PlaybackSession` |
| The checks and records | Find out what the report got wrong and offer a fix. | `TvCheck`, `PlaybackTest`, `PlayTrouble`, `DevicePlays`, `PlaybackDoctor` (`diagnostics.md`) |

## The order things play in

For each part of a file (picture, sound), the first of these that can take it plays it:

1. **Direct play**: the file as it is, decoded by the device's **hardware** decoder.
2. The device's own **software** decoder (Android's `c2.android.*`), mostly for sound.
3. **Raven's decoder**: FFmpeg built into the app (`:ffmpeg-decoder`). For the picture it handles H.264 (including 10-bit, 4:2:2 and 4:4:4), MPEG-2, MPEG-4 Part 2, VC-1, VP9 and AV1, up to 1080p, progressive and SDR. For sound it handles DTS, TrueHD, ALAC, MP2 and multichannel Opus.
4. **Repackaging**: the server copies the streams into another container, unchanged.
5. **Partial conversion**: the server converts only the sound or only the picture, and copies the other part untouched.
6. **Full conversion**: the server converts both.

Each step costs more than the one before it: a conversion loads the server and can lose quality. Raven always aims for the earliest step that plays smoothly.

## From Play to the first picture

Every answer the player waits for in turn is a trip to the server the viewer sits through, so what can be asked together is, and nothing is asked twice:

1. **Play is pressed**: a dark page opens at once (`RollingOn.open`, both apps, for whatever opens the video player here: `PlayTargets.opensPlayer`), black with no words on it, and the player takes its place without a fade. The checks wait until that page has been drawn once (`RollingOn.shown`, one frame): done sooner, they put the player in its place unseen, and the page Play was pressed on stayed while the player was built. While the checks run, the player's first questions are already asked (app-core `PlayAhead`, begun once the title is known and unlocked): steps 3 and 4 below and step 5 (`PlayAhead.how`; where the iPhone goes on to mpv, that asks once more itself, used only when it was asked for exactly what the player would ask: the same tracks, version, quality and, for a conversion, place; never for a live channel, which asking would start on the server). The player takes each answer once, for the same title and account and within 30 seconds; anything else is asked afresh. The playback log says how long before the player opened Play was pressed, and what it waited for since, each with its time (`PlayAhead.waited`: the page and title, each check by its id, the user's answer to a question, the look for something to catch up on, pre-rolls); the checks run side by side, so their times overlap.
2. **The checks**: the guards (`PluginRegistry.checkBeforePlay`) look at the title side by side; the first in order with a question still decides. The show's episodes, which picking what plays, the missed-episode check and Catch up all need, come from one asking (`MediaServer.episodesForPlay`: kept half a minute at most, let go as soon as anything watched changes; the player's Up Next takes it too, as it opens; everything else reads `allEpisodes` afresh). The watch group check asks the Companion only about the title playing (`partnersPlaying`, `GET /Raven/Partners/Playing/{itemId}`, feature `groupplaying`, `PartnerHub.GroupsPlaying`: the groups whose schedule could ask, with just the titles that hold it): the whole list of groups (`partners()`) reads every episode of every title of every group with a schedule, and what each member can open, which held every play up for about six seconds. Its steps are timed in the playback log ("watch-partners (its groups)"). With a Companion from before that it reads the whole list, then only the group titles that hold what's played (`WatchPartnersPlugin.holding`): what each title is comes in one answer, other shows and films are ruled out by it, a playlist or collection by what it lists (`titleEntries`), all side by side; read whole one after another, a group's big playlist held every play up for seconds, whatever was playing. Whether the Companion is there comes from what's known (`companionOffers`, five minutes).
3. **The title**, with its file from the same answer (`itemToPlay`), and alongside it where the device is and the quality for that (`qualityFor`).
4. **What the tracks are chosen by**, together: the show's original language, the Companion's subtitle readings and the account's languages (`AppContainer.decideTracks`, 3 seconds each at most).
5. **How to play it** (`resolvePlayback`), then the TV's refresh-rate switch (only with Match frame rate at Always), then the file itself. A title resumed where it was left starts on the last full frame before that place, up to 12 seconds earlier (files played as they are; core-android `FullFrameStart`; Windows and the iPhone's mpv: `hr-seek` off for the start alone, with an exact seek after all when that frame is further back, `LibMpvPlayer.keepResume`; Apple's player does so by itself): a decoder can only begin at a full frame, and decoding on to the exact place without showing it takes a slow box seconds. A place that was asked for (a chapter, a group's own resume point, a stretch) and every seek stay exact. The playback log's "First picture … ms after opening" says where the wait went: the server's answers, the refresh rate and setting up, opening the file, decoding and buffering, and how long a picture that was ready waited for the app to show it. For its first 8 seconds the log also notes each time the app's main thread was held up for 200 ms or more (`watchForHoldUps`): nothing is drawn meanwhile. Answers from the server are therefore read into models away from the thread that asked (core `jellyfin/Dto.kt` `unpacked`, which every client's `decode` goes by; `AnswersReadAsideTest`).

`PlayStartTest` fails when a new question joins the queue instead of going alongside, or when the player asks again for anything that was asked ahead.

## Stage 1: what the device reports

`DeviceProbe.probe` (Android) reads `MediaCodecList` once per app run and builds `DeviceCapabilities`. The display's HDR kinds, its size and what the sound output takes untouched are checked each time they're asked for (`DeviceProbe.current`, `OutputReading`), so Fire TV's Dynamic Range setting or another receiver counts from the next play, without restarting Raven; while HDMI drops for a refresh rate change, the last reading stands, and a mode Raven switched to never counts as the display's size. For each video codec (`VideoCodecCaps`) it records:

- the decoder's name, and whether it is hardware;
- the largest picture it takes;
- whether it takes 10-bit (`tenBit`);
- its highest level, and the frame rates it claims at 4K and 1080p;
- the profiles it lacks (`missingProfiles`, from `CHECKED_PROFILES`: H.264 4:2:2 and 4:4:4, HEVC Range Extensions).

Where Raven's decoder fills a gap, the probe says so:

- `softwareTenBit`: the hardware decodes only 8-bit H.264, and Raven's decoder takes 10-bit.
- `softwareProfiles`: Raven's decoder takes H.264 profiles the hardware lacks.
- A codec with no decoder on the device at all is reported as Raven's decoder alone, up to 1080p.

For sound, the probe records each format's decoder and whether HDMI takes it untouched (passthrough). For the display it records HDR types and Dolby Vision profiles.

**The report is a claim, not a fact.** Vendors list decoders that stutter, levels they can't sustain, and 10-bit they can't decode. Everything after this stage has to allow for that (see "When the device's report is wrong").

## Stage 2: Raven's rules

`CapabilityRules.videoLimits(caps, settings)` turns the report into one `VideoLimit` per allowed codec, then applies the user's choices. All of these choices are per device and never synced (`PlaybackSettings`):

| Setting | Stored as | Effect |
| --- | --- | --- |
| Formats: Automatic / This device / Raven's decoder / Server converts | `overrides[codec]` = none / `ALWAYS` / (`ravenDecoder`) / `NEVER` | Automatic follows the report and the checks. This device trusts the device for everything in that format. Raven's decoder sends the whole format to Raven's decoder. Server converts never plays that format as it is. |
| H.264 4:2:2 and 4:4:4 | `overrides["h264-422"]` = none / `NEVER` | Automatic lets Raven's decoder take those profiles. Server converts sends them to the server (for boxes too slow to decode them in software). |
| 10-bit only in software, or not at all | `eightBitOnly` | The hardware claimed 10-bit and failed. Only 8-bit is played as it is. |
| 10-bit allowed by test | `tenBitAllowed` | The hardware claimed 8-bit only, but the check played 10-bit. |
| The fixer's level and reference-frame limits | `codecMaxLevel`, `codecMaxRefs` | Files above them stuttered here, so they are converted. |
| Server deinterlaces | `deinterlaceOnServer` | Interlaced video is always converted. |
| Maximum resolution and bitrate, Convert at | `maxResolution`, `maxBitrate`, `convertSize` | Limits for everything, and the size of conversions. |

Software decoding is held to 1080p and progressive (`SOFTWARE_MAX_HEIGHT`), unless the codec is set to This device.

## Stage 3: the device profile sent to the server

`JellyfinDeviceProfile.create(caps, settings, convert)` writes those limits as a Jellyfin `DeviceProfile`, sent with every `PlaybackInfo` request. It has three parts that matter here:

- **Direct play profiles**: the containers, video codecs and audio codecs the device plays as they are.
- **Codec profiles**: conditions per codec, such as width, height, bit depth, range type, interlacing, profile, level, reference frames and frame rate. A file that breaks any of them is not played as it is.
- **Transcoding profiles**: what the server converts into. That is HLS in MPEG-TS on Android and Windows (fMP4 on Apple), with HEVC first and then H.264, and the sound the device takes.

`convert` names parts the server must convert for this one play (a format whose decoder just failed). It can also carry `PLAIN_CONVERSION`, described in Stage 5.

### Jellyfin behaviours the profile has to work around

These are how Jellyfin 12.4 reads a profile. Each has caused a failed or degraded play.

1. **Codec rules also shape the conversion.** When Jellyfin converts, it copies the codec profile's limits into the encoder's settings: `h264-videobitdepth`, `h264-profile`, `h264-level`, sizes. If the rules allow 10-bit H.264, a 10-bit source is converted to 10-bit H.264.
2. **A profile rule is copied as the encoder's profile.** A `VideoProfile` condition is turned into the `h264-profile` URL option, even a `NotEquals` one. The "not 4:2:2" rule came back as `h264-profile=high4:2:2`.
3. **`applyConditions` are tested against the source even when converting.** Jellyfin then caps the whole conversion by the smallest size of any matching rule. This made a 10-bit 4K HEVC film convert at 1080p, because 10-bit H.264 was software-only.
4. **HEVC encoding is off by default** ("Allow encoding in HEVC format" in the server's settings). Conversions then come out as H.264, even though Raven asks for HEVC first. Server settings in Raven shows this setting.
5. **Jellyfin converts to 8-bit HEVC only.** Its encoder takes the first profile of the URL's list and turns `main10` into `main` (its code says it only converts to 8-bit HEVC for now). Where the server decodes the source on the processor (H.264 4:2:2, which Intel's chips can't decode), the frames are also made 8-bit (`format=nv12`) before the graphics chip encodes them. Nothing a client asks for changes this: `hevc-videobitdepth=10` only stops the file being copied as it is. Seen in the ffmpeg command: `-profile:v:0 main` and `format=nv12`. HDR is lost with it: an HDR10 film asked for as 10-bit HEVC with HDR10 came back 8-bit BT.709, though the playlist named Main 10 (`hvc1.2…`), so trust the video, not the playlist. The live check reads the converted video. Reported as [jellyfin#18923](https://github.com/jellyfin/jellyfin/issues/18923); the fix proposed there (#18929) covers SDR only.
6. **`api_key` query authentication is refused**: always send the Authorization header.
7. **A picture whose own bitrate Jellyfin doesn't know is never copied while the address has a `VideoBitrate`** (`CanStreamCopyVideo`). It works a missing one out as the file's bitrate less the sound's, which fails when the (often estimated) sound comes to as much as the file, so converting only the sound re-encoded an HDR10 picture to 8-bit SDR. Raven leaves the limit out where only the sound or container changes and the file is within the limit (`ConversionSize.keepPicture`).
8. **Tone mapping on the processor ignores its setting.** Without hardware acceleration, Jellyfin's own FFmpeg tone-maps HDR whether "Enable tone mapping" is on or off; on a graphics chip the setting counts (`ServerEncoders`, here and in the Companion). A distribution's FFmpeg can't tone-map at all.
9. **One address can list several streams over the same pieces.** For an HDR picture it copies, Jellyfin lists the copy (6 s pieces, or the file's own full frames) and conversions to SDR (3 s pieces) in `master.m3u8`, and keeps all their pieces under the same names, so a piece asked for from one list may hold the other's. A player that switches between them counts what's loaded wrongly: on a Fire TV it held 3 s pieces as 6 s ones, believed 51 s were loaded, asked for nothing more and stopped for good at 0:50, then again after a skip. In a report: a piece "out of turn", then each piece stamped 3 s on while asked for 6 s on, and "Paused with … loaded ahead". On Android a conversion is kept to one stream, the first the device can play (core-android `OneStream`).
10. **HDR refused by the device may be copied all the same.** Dolby Vision over HDR10 or HLG on a screen without HDR is answered as a conversion (`VideoRangeTypeNotSupported`), but as it streams `CanStreamCopyVideo` finds nothing against copying it, so the HDR copy is listed first (and behaviour 9 follows). Where no HDR is asked for, Raven adds `AllowVideoStreamCopy=false` (`ConversionSize.neverCopied`), and only the conversion is listed. Not where some HDR is asked for: the server may then take out only the Dolby Vision and copy the HDR10.

**What Jellyfin sends is checked on the video itself**, never on the address or the playlist, which can claim something else (Main 10 for an 8-bit picture): `JellyfinLiveTest.received` reads the first piece of a conversion with ffprobe. A new rule in the profile, or a new way of asking for a conversion, needs both a check of what is asked and one of what comes back. The live server converts on its processor: what a graphics chip sends is seen only in a playback report ("Received").

### How the profile handles them

- **HDR never goes to Raven's decoder**, which hands on 8-bit SDR without tone-mapping (washed-out colours): wherever that decoder would take the file (10-bit H.264, H.264 4:2:2/4:4:4, levels above the hardware's, a codec only it decodes or set to it), only SDR ranges are allowed (`VideoLimit.ravenDecodes`, `SDR_RANGES`), so the server converts and tone-maps it. The result is correct SDR, never HDR, because of behaviour 5. A download has no server to do it and still plays here, which the report's summary says.
- **Rules that hold only for playing a file as it is** carry `container = "-ts"`, so they never apply to conversions. Examples: Raven's decoder taking H.264 4:2:2, and 10-bit H.264 in software up to 1080p.
- **Rules only for conversions** carry `container = "ts"`, through `JellyfinDeviceProfile.hardwareOutput`. A conversion must suit the device's own hardware decoder, never the software one, because converting only happens when playing as it is wasn't good enough:
  - 8-bit, where only software takes 10-bit (`VideoLimit.convertEightBit`), or where the codec is sent to Raven's decoder (8-bit is lighter in software);
  - profiles the hardware decodes (H.264 High, Main and Baseline; HEVC Main), where the hardware lacks some. Where the hardware decodes 10-bit, the 10-bit profile (High 10, Main 10) leads the list, so a server that one day converts to 10-bit can; today Jellyfin makes it 8-bit anyway (behaviour 5).
- **Where the hardware decodes 10-bit**, nothing is added, and conversions may stay 10-bit.
- **A file that plays as it is never loses quality** to these rules. They only shape files the server converts anyway. Conversions are 8-bit whatever the box decodes, because Jellyfin converts to 8-bit (behaviour 5); the only way to keep 10-bit is to play the file as it is.

## Stage 4: the server's decision, and Raven's prediction

Jellyfin answers `PlaybackInfo` with a method (direct play, direct stream, transcode), its reasons (`TranscodeReasons`, such as `VideoProfileNotSupported` or `AudioCodecNotSupported`), and a URL. For a conversion, the URL's options say what the encoder is asked to make. Read them first when a conversion misbehaves, for example `VideoCodec=hevc,h264`, `h264-videobitdepth`, `h264-profile` and `MaxWidth`.

Raven also predicts that answer without asking the server (`ProfileCheck.verdict`, through `PlaybackPredictor`). The prediction is used on details pages (How it plays), the playback overview of a whole library, and the fixer. It reads the same profile the way Jellyfin does, including container-scoped rules (`ProfileCheck.forContainer`). **When Jellyfin's behaviour changes, the prediction must change with it**, or the app will predict one thing and get another. The server's own answer is always the final word.

## Stage 5: the player

`PlaybackSession` (Android) plays what the server sends:

- **Choosing the decoder.** Media3 uses the device's decoders first, falls back to another decoder when one fails to start (`setEnableDecoderFallback`), and uses Raven's FFmpeg renderers for formats the device has no decoder for. Formats in `ravenMimes` (set to Raven's decoder, or being retried with it) hide the device's decoders, so Raven's decoder takes them.
- **Dolby Vision over HDR10, HLG or SDR** is opened with the plain decoder, as the picture underneath, where the display doesn't report Dolby Vision (Media3's own rule, even with Dolby Vision on This device) or it's off in Formats (`ToneMappingVideoRenderer`). Info and the reports go by what the decoder was opened as: a report's "Video in: video/dolby-vision" is the file's format, "Video decoder opened for video/hevc" what played it.
- **Asking for every channel.** Media3 asks the device's sound decoders for all a file's channels (`max-output-channel-count`) only from Android 12. Before that, some decoders fold surround down to stereo unasked: on a Fire TV (Fire OS 8, Android 11), DTS 5.1 decoded for a Sound choice came out as stereo, which the upmixer then spread back to 5.1, so the receiver never got the LFE or the separate channels. core-android `RavenAudioRenderer` asks on every version, and reports what the decoder gave as it starts.
- **A decoder that folds surround down anyway** (core `DecoderChannels.foldedDown`: fewer channels than the file has and the way out takes, the output's own count or else the speakers set for it; nothing is counted when neither is known) hands that play to Raven's decoder from where it is (`PlaybackSession.deviceDecoded`), which keeps every channel. That's decided again on every play, and nothing is learned. Info's Handling names it ("Decoded by Raven's decoder, as this device's own gave only stereo of the 5.1"); where Raven's decoder can't take the format, it stays as it is and Info says the device gave only stereo. Sound passed through untouched is never decoded, so never checked. The playback test's "decoded here" clips find a decoder that does this ahead of time and offer Raven's decoder for that format in Formats (`diagnostics.md`), so it's chosen once rather than switched to on each play.
- **Before playing**, the TV matches the display's refresh rate to the film (`FrameRateMatcher`), and the sound output is set up for passthrough or decoding.

**When a decoder fails (`onPlayerError`):**

| What failed | What happens, for that play only (nothing is learned) |
| --- | --- |
| A part played as it is (direct play) | Retried once with Raven's decoder where it takes that format. Then the server converts just that part (`convert`), with the other part copied untouched. Anything else: the whole file is converted. |
| A server conversion, in the device's picture decoder (`retryConversion`) | Retried once with Raven's decoder where it takes what arrived. Otherwise the server converts again as plain 8-bit H.264 in the common profiles (`PLAIN_CONVERSION`: H.264 only, 8-bit, High/Main/Baseline). |
| Anything still failing | The error shows. |
| The file is missing on the server (404) | Not converted, because the server can't read it either. A missing subtitle file just drops the subtitles. |

A notice on screen says what happened each time.

**After a play** that ran long enough, `PlayTrouble` records how it went: dropped frames, audio drift, dropouts, which decoder played it, and the H.264 4:2:2 kind. Fixes are offered from that record (Stage 6). Nothing is changed by itself.

## Stage 6: finding out what the report got wrong

Checks only find and offer. They never change a setting by themselves (CLAUDE.md).

- **The TV check** (`TvCheck`, with the Companion's test clips) plays clips of each format and asks what the user saw. It offers narrow fixes: "Server converts" for one format, "10-bit only in software", "Server deinterlaces", and audio sync.
- **The device check** (`PlaybackTest`) times decoding with bundled clips. It also times the library's own hardest file for each format left to software (`/Raven/Formats/Heaviest`), including the decode groups `h264:10bit` and `h264:422` (`DecodeGroups`). A new format in the library that has never been timed is offered by the Checkup (`Checkup.newPlaybackClips`).
- **Real plays** (`PlayTrouble`) offer a fix when the same kind of file keeps stuttering, for example "H.264 4:2:2: server converts" or "10-bit H.264: 8-bit only".
- **What this device plays** (`DevicePlays`) shows, for each format: the report, what was measured, the fix offered, and any disagreement between them.
- **The fixer** (`PlaybackDoctor`, "Why is it converting?") explains one play and offers Play original, Convert this time, or Always convert here.

## When the device's report is wrong

| Wrong how | What catches it | Where it ends up |
| --- | --- | --- |
| Claims a format it can't decode | The play fails, then Raven's decoder, then the server converts that part. The TV check offers Server converts. | `overrides[codec] = NEVER` |
| Claims 10-bit it can't decode | Same as above. The check or fixer offers 10-bit only in software. | `eightBitOnly`. Conversions follow, because the base rule says 8-bit. |
| Claims a level or frame rate it can't sustain | Stutter, recorded by `PlayTrouble`. The fixer offers a limit. | `codecMaxLevel`, `codecMaxRefs` |
| Says 8-bit only, but decodes 10-bit | The check's 10-bit clip. | `tenBitAllowed`. Until then, conversions are 8-bit (slight banding, still plays). |
| Software decoding too slow for a profile (H.264 4:2:2 on a Fire TV) | The library's hardest-file timing, or real plays. | `overrides["h264-422"] = NEVER` |
| A conversion it can't decode | `retryConversion`: Raven's decoder, then plain 8-bit H.264. | Nothing stored. |

## Reading a playback report

"Send a report…" from the player (or its fixer) puts it in a problem report as "This playback", saved on the server (the Companion's Reports, else Dashboard → Logs).

It opens with **Summary of the picture** (core `playback/PlaybackSummary`), in plain words: the file, what the server did and why, what arrived, who decoded it and why, the range at each step (`file HDR10 -> received SDR -> sent on as SDR`), and dropped pictures. Its **HDR** line names the step where HDR became SDR and the reason:

- **the server**: tone-mapped because the display doesn't report that HDR or Formats refuses it, or lost because the picture was converted for another reason. With the Companion it says on what hardware, or that it wasn't tone-mapped at all.
- **this device's decoder**: asked for SDR because the display doesn't report the HDR (`ToneMapping`).
- **Raven's decoder**: it hands on 8-bit SDR pictures and doesn't tone-map, so the colours may look washed out.
- **mpv** (Windows, iOS): it tone-maps for an SDR display itself. Apple's player says nothing, so neither does the summary.

HDR that leaves the device as HDR is as far as Raven can see: the HDMI signal is the TV's to show.

Playback that jumped: the events have a "Skip … by …" line for every move somebody asked for, and "Playback leaped …" for one nobody did, with the converted stream's latest pieces after it. A piece "out of turn" was the player's wrong request; one that "holds" another part of the film was the server's wrong answer (`playback.md`, "Playback landing somewhere else by itself").

For the details, read these sections in this order:

1. **Server decision**: the method, the reasons, and the URL's encoder options (Stage 4).
2. **File streams**: what the file really is (codec, profile, bit depth, level, reference frames).
3. **Decoders in use**: who decoded each part.
4. **What this device reports**: the probe (Stage 1).
5. **What Raven allows**: the limits sent (Stage 3), including "Format choices" (what changed each one and when, Automatic again included, is under "Changes to format choices"), "10-bit allowed by test", "Conversions asked for", and "Display now".
6. **"Dropped pictures: 0" isn't proof it was smooth**: a decoder slower than about ten pictures a second has every late picture shown and none dropped (Media3 won't leave the screen still for more than a tenth of a second), so the film runs slow behind its sound. With Raven's decoder read "Keeping up" (core `PicturePace`, counted by `PictureCounts`): pictures shown and how many late, how far behind the sound, the time decoding and drawing took for each, and whether they're coded as interlaced (VC-1 decodes those one at a time). "The file stores decoding times" means VC-1 or MPEG-4 in Matroska's Windows tracks (`V_MS/VFW/FOURCC`) or AVI, which store when a picture is decoded, not shown; Media3 passes those on as display times, so pictures came late and bunched in pairs (slow-looking, behind the sound, dropped now and then) until `PictureTimes` put them in display order, as FFmpeg's demuxer does. When a picture is handed over is left to Media3 (within 30 ms of its moment) and the screen shows them in turn. Giving each one its moment on the screen, as the device's decoders' have, was tried in the betas 0.1.268 to 0.1.274 and taken out: 20 ms ahead a tenth of them never appeared on a Fire TV, two and a half refreshes ahead all did but one in four or six came unevenly, and neither VC-1 nor 10-bit H.264 looked better for it. It came back in 0.1.279 and 0.1.281 with a cushion of decoded pictures at the start, a gentler read-ahead and the decoding thread at video priority, and was taken out again: a play from the start dropped 97 pictures in a minute and a half with the menus in use, where 0.1.264 and 0.1.276 had dropped none. Drops vary widely from play to play of the same version (255, then none twice), so judge a change over several plays of one title, from the start and resumed. "On the screen" is what Android says of when they really appeared (`ScreenWatch`), the only part that shows what was seen: "handed over in time" isn't. "Came unevenly" should be a few at most, "never appeared" 0 or a few where the film's rate isn't quite the screen's, and "their moment" within a refresh; well after it is a picture behind its voices. Late pictures count towards the stutter offer as dropped ones do.
7. **"Failed to connect to surface, err -22"** in Android's log: something else still holds the screen, not a format the decoder can't take. Raven's own decoder did until it drew through a handle it closes with itself (`ScreenHold`), so "Convert this time" after it always failed in the device's HEVC and H.264 decoders and ended in Raven's.
8. **Player events**: the sequence, including "Video in" (what actually arrived, such as `avc1.7A0032`), decoder errors, and the retries. "Network: reading from byte … failed after … ms" is a connection the player lost and made again by itself; a title that starts late with one of these waited for the server.

Codec strings worth recognising: `avc1.64…` is H.264 High (8-bit), `avc1.6E…` is High 10, `avc1.7A…` is High 4:2:2, and `avc1.F4…` is High 4:4:4; `hvc1.1…` is HEVC Main (8-bit) and `hvc1.2…` is Main 10. The last two numbers of the "Video in" line are the luma and chroma bit depths.

## A worked example: The Big O on a Fire TV (December 2026)

The file was H.264 High 4:2:2 10-bit, 1440x1080, 23.976 fps. The Fire TV 4K Max's hardware decodes only 8-bit H.264 without 4:2:2.

1. **Automatic**: Raven's decoder played it with 4 threads and dropped 50–150 frames every few seconds. The box seemed too slow for 10-bit 4:2:2 in software, but most of the work turned out to be libswscale turning each picture into 8-bit 4:2:0 on one thread; `picture_convert.h` now does that with a small part of the work (to be tried on the Fire TV: `docs/backlog.md`). The fix at the time was the "H.264 4:2:2 and 4:4:4" choice set to Server converts, which the TV check and real plays now offer.
2. **Server converts, first try**: the server converted, but to H.264 High 4:2:2 10-bit again (`avc1.7A0032`), because of Jellyfin behaviours 1 and 2. The hardware decoder failed and the play ended. Two fixes followed: conversion-only rules (8-bit, hardware profiles), and the conversion retry.
3. **Then**: the server converted to 8-bit H.264 High, which the hardware decodes, and it played smoothly. If something still fails, Raven's decoder takes the conversion, or the server converts again as plain 8-bit H.264.
4. **HEVC encoding turned on in the server**: the conversion came as HEVC (`hevc_qsv`), decoded in hardware and smooth, but 8-bit (`hvc1.1…`, "8/8" in Video in). Putting Main 10 first in the list (`hevc-profile=main10,main`, `hevc-videobitdepth=10`) changed nothing: the ffmpeg command read `-profile:v:0 main` and `format=nv12` (behaviour 5). The server decoded the 4:2:2 source on the processor at about 70 fps, three times real time, after a slower first second. 8-bit HEVC is the best this server and box can give for this file; the live test checks only that Raven asks for 10-bit.

## A worked example: Battlestar Galactica on a Fire TV (December 2026)

A VC-1 and DTS-HD MA file the server gave as it is ended 11 seconds after it started buffering, with a `NullPointerException` in the player's reading and no "Video decoder" line before it, and was converted. No decoder had been asked. An MKV's index is usually at the end of the file, and the reader jumps there first; that one request got no answer in time (the player waits 8 seconds), and Media3 tried again from where it had been before the jump. `DolbyVisionProfile7`, which every video's reading passes through, now asks for the jump again.

## Tests that guard this path

- `IndexRetryTest`: a connection lost on the way to a file's index is made again there, in Media3's own player.
- `JellyfinDeviceProfileTest`: the profile for each kind of device and choice, including the conversion-only rules and the plain conversion.
- `PlaybackPredictionTest` and `ProfileCheck`: the prediction matches Jellyfin's reading, including container scoping.
- `TvCheckDecodeTest`, `PlaybackTestTest`, `PlayTroubleTest`, `DevicePlaysTest`: what the checks and records find and offer.
- `PlaybackReportTest`: the report reads in plain English.
- `JellyfinContractTest`: the profile's fields against Jellyfin's API.
- `JellyfinLiveTest` (GitHub's Live server run, against a real Jellyfin): among others, "a conversion is made for the hardware decoder" and "a re-encoded picture is made no bigger than the screen". **Jellyfin's behaviours (Stage 3) are only proven here**: when Jellyfin is upgraded, read this run first.
