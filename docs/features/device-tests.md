# Device tests: checks that drive the TV and phone apps

Ordinary tests use a pretend server and no real decoder, remote or television. These work the whole TV app with the remote's keys, in two places, and the phone app by touch on an emulator ("The phone app" below):

- **On an emulator, every night main has changed** (`.github/workflows/device-tests.yml`, 05:23 UTC): a fresh install signed in to `tools/live-server.sh`'s Jellyfin. It finds crashes, lost focus, pages that don't open and searches that find nothing. Nothing is needed from anyone. The test server (`tools/live-server.sh`, the live check's and the baseline profiles' too) runs without the internet: a look-up at MusicBrainz or TMDb that never answered held its scan for 100 seconds and lost a title, so each is refused at once.
- **On the owner's Fire TV, only when they start it** from the Windows PC on the same network: what an emulator can't say (the real decoders, HDR, sound through the receiver, dropped frames, speed). It uses the Raven already installed and signed in there: no other app, account or password.

GitHub never reaches the PC. A self-hosted runner isn't used on purpose: the repository is public, so a pull request could run its author's code on the PC.

## Running it on the real TV

On the TV, once: Settings → My Fire TV → Developer options → ADB debugging. Then on the PC, in PowerShell, with the television and receiver on:

```powershell
irm https://github.com/trumblejoe/raven/releases/download/device-tests/raven-device-tests.ps1 -OutFile $env:TEMP\raven-device-tests.ps1
powershell -ExecutionPolicy Bypass -File $env:TEMP\raven-device-tests.ps1
```

The first run asks for the TV's address (and, if wanted, a private GitHub repository for the results), keeps a copy of itself, and says the one line that runs the checks from then on. A run takes about a quarter of an hour. Opening another app on the TV stops it. `-Setup` asks for the TV again; `-Uninstall` takes the checks off the TV and forgets the settings.

What it does (`tools/device-tests/raven-device-tests.ps1`): connects to the TV set up (by serial number, since an address can pass to another device), finds Raven's id there (`dev.raven.tv` or, signed with the dev key, `dev.raven.tv.dev`; the newer when both), installs only the checks' own small app (`dev.raven.devicecheck`, from the fixed `device-tests` release, its SHA-256 checked against `build.json`), wakes the TV if it was asleep, runs, copies the results (from the app's own folder with `run-as`, as Fire OS keeps ADB out of `Android/data`), and puts the TV back to sleep or on its home screen. It says what failed that didn't fail the time before.

The settings, the log and the last 30 results are in `%LOCALAPPDATA%\Raven device tests`; `Latest results.zip` there is what to send. (A folder from before, `Nitrate device tests`, is moved there the first time.) Results name titles in the library, so the script sends them only to a repository that is private, and refuses a public one.

## Raven's side: the door

Each app has a small content provider, `DeviceCheckDoor` (`content://<app id>.devicecheck/…`), over core-android's `CheckDoor`: it gives the checks titles to open and play and says what the player is doing; the TV's also starts a test play and says how it went. It asks for `android.permission.DUMP`, which the ADB shell has and ordinary apps can't get, and never gives out the sign-in. A Raven from before the door can't be checked: the run says to update it.

- `about`: the version, and whether anyone is signed in.
- `titles`: a film, a show, its season and its first episode in watch order, the libraries, and one title for each kind of file (core `CheckTitles`).
- `play?id=` (TV): the playback overview's test play (half a minute, with a jump ahead). It is never reported to the server, so watched marks, resume points and watch groups stay as they are. The player closes only once the result is kept (`TestPlayEnd`): closing at the end of the stretch could lose it on a slow device.
- `player`: the player on screen now: the title, whether it is playing, whether it was paused (waiting for data is neither), the position, and the chosen audio and subtitle tracks.
- `played?id=` (TV): the player's log, and the result.

## What is checked

`DeviceChecks`, one finding each (passed, look at this, failed, skipped), with pictures:

- Raven opens and reaches Home (on the emulator, through the real sign-in page and setup).
- Home, a film, a show and a season page, one library of each kind (from the menu, with the arrows) and Settings: after every press something must have focus; something focused with no name is a warning. Slow frames are noted, and a frame of 0.7 s or more is a warning. The menu may be a list or a bar along the top, with libraries in groups ("Movies" in "Anime" is Anime Movies); a bar is left with Down, as Back on Home closes Raven. A page not found in the menu is a warning on the owner's TV, where the menu may be arranged differently, and a failure on the emulator.
- Search finds the first film.
- A test play of one title for each kind of file the library has (H.264 4:2:2, 10-bit H.264, VC-1, Dolby Vision, HDR10, AV1, DTS, TrueHD, Dolby Digital Plus, ASS subtitles, plain H.264). Not playing is a failure; playing differently from Raven's prediction is a warning. The report gives the decoders, the sound output and dropped frames.
- On the emulator only, the player's controls (`PlayerKeys`), on real plays from the test show's first episode into its second: OK brings the controls back without pausing and they hide by themselves; Pause and Play; the seek bar's 30 seconds ahead and 10 back; Up Next appears with focus on Play now, and OK plays the next episode; another audio track and another subtitle chosen, with focus back on the button and playback going on; Back closes the list, then hides the controls, then leaves. Each key's effect is read from the player (the door's `player`), not only from the screen. On a slow emulator the controls can hide (5 seconds) before the test's OK arrives, which then only brings them back: that OK is pressed again, three times at most, and only when the keys were that far apart. One failing skips the rest, as each goes on from the one before.
- A crash or "not responding" at any point fails the check it happened in.

With the television or receiver off, the Fire TV sees no HDR and no surround output, so those plays say less. The player's controls aren't checked on the owner's TV: that takes real plays, which would count as watched there.

On the emulator only, the TV's home screen must have titles from Raven (the Play Next row and its channel).

## The apps' code

Before the emulators start, and in every release before it is published, `tools/verify-apps.sh` has Android's own verifier check every class of both release apps (a few seconds, once the verifier is taken from an Android system image; it runs on any x86-64 Linux with root, no emulator). R8, which shrinks release apps, can write code Android refuses: 0.1.323-beta closed when Writing opened (`VerifyError`; the screen was one function of more than 255 registers), and its UDP sockets failed without a word, so it found no servers or receivers on the network. Debug builds and the tests aren't shrunk and never show this. The names it gives are the shrunk ones: `mobile/build/outputs/mapping/release/mapping.txt` of the same build says what they are. What R8 has to leave as written is in each app's `proguard-rules.pro`.

## The phone app

`PhoneChecks`, on a Pixel 6 emulator in the same workflow (job `phone`, results in the `phone-results` artifact), each night main has changed. It plays for real, so it is never run on anyone's own phone or server. A crash or "not responding" fails the check it happened in, and a frame of 0.7 s or more while moving is a warning, as on the TV. The emulator draws through ANGLE (`-gpu swangle_indirect`): with `swiftshader_indirect` it crashed in SwiftShader's own drawing code as the player turned back upright (seen with gdb: about one run in six, none in more than 220 with ANGLE). The TV's emulator draws through ANGLE too, since with SwiftShader it went away whole on Home. Its screen is made 720 x 1600 at 280 dpi (`rehearse-phone.sh`; the same 411 dp layout, fewer pixels to draw without a graphics card). Taps go straight to Android's `InputManager` (`Touch.touches`), never `UiDevice.click`: UiAutomation waits before every press and lift, on a slow emulator long enough to make some taps long presses, which the player leaves alone, and double taps two single ones. What is typed is read back and typed again when it was lost (`Touch.typeHere`: the field can be open before its keyboard is). While a video plays, the player's button is pressed until it has worked, four times at most (`PhonePlayer.press`; each further press is logged as "Again: ..."), as the controls hide after 5 seconds and one look at the screen can take longer. The test library's films are 4:2:0 (`live-library.sh`), as real ones are, so they play directly; as 4:4:4 the server converted every one beside the emulator, and playback fell behind. If the emulator itself dies partway, the artifact says what happened around it: `logcat.txt` (written as it goes), `machine.txt` (memory and the largest processes every 10 seconds) and `kernel.txt` (whether Linux killed it or it crashed). When it stopped answering with no check failed and no crash of Raven until then, the job starts everything afresh once (a new phone and a new server; the first try's records are in `first-try/`); a failed check always fails the job, and so does a second freeze.

- Raven opens, and reaches Home through the real sign-in page and setup.
- Home, moved down and back up, then held sideways and upright again.
- A film, a show and a season page; the film and show libraries with their full lists, and the music library; Settings and its Picture & Sound page; a search that finds the first film.
- Left for the phone's home screen and opened again, it is where it was.
- The player (`PhonePlayer`), from the test show's first episode into its second: it turns sideways; the controls hide by themselves and a tap brings them back without pausing; Pause and Play; a double tap skips 10 seconds ahead or back; a tap on the seek bar goes there; Up Next appears and Play now plays the next episode; another audio track and another subtitle chosen, playing on; Back closes a list, then leaves, upright again.

Not checked: downloads, music and books playing, casting, the TV remote, picture-in-picture, the swipes for brightness and volume, tablets, and anything only a real phone shows (its decoders, HDR, speed). The iPhone and Windows apps share these screens but not the player, and have no run of their own.

## Changing the checks

Add a `check("…")` in `DeviceChecks`; words looked for on screen go in `ScreenWords` (a unit test compares them with the TV's strings). The phone's are in `PhoneChecks`, its words in `PhoneWords`. What finds its way through the apps (`Remote`, `Ways`, `ScreenWords`; `Touch`, `PhoneWays`, `PhoneWords`; `Screen`, `Door`) is in `devicecheck/src/shared`, which the baseline profiles compile too (`docs/ci.md`). Pushing a change to `devicecheck/`, the door or `tools/device-tests/` to any branch tests the script in Windows PowerShell 5.1 and 7 (`test.ps1`) and does a whole run on the emulator (`rehearse.ps1`; results in the `emulator-results` artifact). The `device-tests` release changes only from main, once the emulator's run has passed. The script is plain ASCII and must work in 5.1.
