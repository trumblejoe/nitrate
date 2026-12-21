# Device tests: the checks on a real TV

Ordinary tests use a pretend server and no real decoder, remote or television. These run on the owner's Fire TV, started by the Windows PC on the same network.

## How a night goes

1. `.github/workflows/device-tests.yml` builds main when it changed (05:23 UTC) and puts four files on the fixed `device-tests` release: the TV app under its own id (`dev.nitrate.tv.check`, "Nitrate Check", signed with the public dev key), the checks (`:devicecheck`), the PC's script, and `build.json` (commit, version, SHA-256 of both apps; uploaded last).
2. The PC's scheduled task ("Nitrate device tests") runs `tools/device-tests/nitrate-device-tests.ps1` at the chosen hour, then hourly for six hours until the new build is checked; a start missed because the PC was off is made up once it's on. A build already checked leaves the TV alone.
3. It goes ahead only on the TV set up (by serial number, since an address can pass to another device) and only when nobody is using it: asleep, on its screensaver, or on its home screen untouched for ten minutes. During the run, another app coming to the front stops it and leaves the TV as it is; the build is tried again later.
4. It installs both apps, runs the checks as the test account, copies the results to the PC and puts the TV back to sleep or on its home screen.

GitHub never reaches the PC. A self-hosted runner isn't used on purpose: the repository is public, so a pull request could run its author's code on the PC, and jobs waiting for a runner are dropped after a day.

## Setting it up

On the TV: Settings → My Fire TV → Developer options → ADB debugging. On the server: an ordinary account for the checks (no administrator, letters and numbers in the name and password), able to see the libraries. Then on the PC, in PowerShell:

```powershell
irm https://github.com/trumblejoe/nitrate/releases/download/device-tests/nitrate-device-tests.ps1 -OutFile $env:TEMP\nitrate-device-tests.ps1
powershell -ExecutionPolicy Bypass -File $env:TEMP\nitrate-device-tests.ps1 -Setup
```

`-Now` runs the checks at once (whether or not the TV looks in use), `-Uninstall` removes everything. The script never updates itself; run the two lines again for a newer one. The checks update by themselves with each build, and run only on the TV.

Settings, the log and the last 30 results are in `%LOCALAPPDATA%\Nitrate device tests`; `Latest results.zip` there is what to send. The password (and the token, when results go to GitHub) can be read only by that Windows account. Results name titles in the library, so the script sends them only to a repository that is private, and refuses a public one.

## What is checked

`DeviceChecks`, one finding each (passed, look at this, failed, skipped), with pictures:

- Nitrate opens, signs in (through the real sign-in page the first time) and reaches Home.
- Home, a film, a show and a season page, one library of each kind (from the menu, with the arrows) and Settings: after every press something must have focus; something focused with no name is a warning. Slow frames are noted, and a frame of 0.7 s or more is a warning.
- Search finds the first film.
- One title for each format the library has (`Titles`: H.264 4:2:2, 10-bit H.264, VC-1, Dolby Vision, HDR10, AV1, DTS, TrueHD, Dolby Digital Plus, ASS subtitles, plain H.264), from a quarter in, 40 seconds each: it must start within a minute and the server must hear it move on. Stutter, many dropped frames, or playing only after a conversion are warnings. The report gives the decoders, the sound output and dropped frames. The first title also tries the player's controls.
- A crash or "not responding" at any point fails the check it happened in.

With the television or receiver off, the Fire TV sees no HDR and no surround output, so those plays say less than with them on.

What the player says is its own playback log, which the test build alone also writes to the device's log (`PlaybackSession.log`, tag `NitratePlayer`); tokens are taken out before it's kept. The test build never updates itself (`UpdateChannel.CHECK_SUFFIX`).

## Changing the checks

Add a `check("…")` in `DeviceChecks`; words looked for on screen go in `ScreenWords`. Pushing a change to `devicecheck/` or `tools/device-tests/` to any branch tests the script in Windows PowerShell 5.1 and 7 (`test.ps1`) and rehearses a whole run on an emulator (`rehearse.ps1`; results in the `rehearsal` artifact). The script is plain ASCII and must work in 5.1.
