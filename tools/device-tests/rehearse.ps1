# A whole run as the PC does it, for .github/workflows/device-tests.yml: the emulator for a TV, Raven
# from dist/ freshly installed, tools/live-server.sh's Jellyfin. Fails when any check failed.
$ErrorActionPreference = 'Stop'
$folder = Join-Path (Get-Location) 'rehearsal'
$script = Join-Path $PSScriptRoot 'raven-device-tests.ps1'
$adbPath = (Get-Command adb).Source
. $script -Load -Folder $folder -Adb $adbPath
New-Item -ItemType Directory -Force -Path $folder | Out-Null
$serial = (& $adbPath -s emulator-5554 shell getprop ro.serialno).Trim()
Save-Json 'config.json' @{ tv = 'emulator-5554'; serial = $serial; repo = ''; token = '' }
& $adbPath -s emulator-5554 install -r -g dist/raven.apk
if ($LASTEXITCODE -ne 0) { exit 1 }
# Written as it goes, so it's there even when the emulator itself goes away.
$log = Start-Process $adbPath -ArgumentList '-s emulator-5554 logcat -v time' -RedirectStandardOutput (Join-Path $folder 'logcat.txt') -PassThru
# The emulator reaches the runner's Jellyfin at 10.0.2.2. (Called here, not as another pwsh, whose command
# line would take the "-e" for a parameter.)
& $script -Source (Join-Path (Get-Location) 'dist') -Folder $folder -Adb $adbPath -More '-e server 10.0.2.2:8096 -e user raven -e password raven-live'
$ended = $LASTEXITCODE
Stop-Process -Id $log.Id -ErrorAction SilentlyContinue
$report = Get-ChildItem (Join-Path $folder 'results') -Recurse -Filter report.json | Select-Object -First 1
if ($ended -ne 0 -or -not $report) { Get-ChildItem $folder -Recurse -Filter output.txt | Get-Content; exit 1 }
Get-Content (Join-Path $report.DirectoryName 'report.md')
$read = Get-Content $report.FullName -Raw | ConvertFrom-Json
if (-not $read.finished -or @($read.findings | Where-Object { $_.outcome -eq 'FAILED' }).Count) { exit 1 }
