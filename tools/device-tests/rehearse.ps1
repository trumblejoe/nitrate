# A whole run as the PC does it, for .github/workflows/device-tests.yml: the emulator for a TV, the test
# build from dist/, tools/live-server.sh's Jellyfin. Fails when any check failed.
$ErrorActionPreference = 'Stop'
$folder = Join-Path (Get-Location) 'rehearsal'
$script = Join-Path $PSScriptRoot 'nitrate-device-tests.ps1'
$adbPath = (Get-Command adb).Source
. $script -Load -Folder $folder -Adb $adbPath
New-Item -ItemType Directory -Force -Path $folder | Out-Null
$serial = (& $adbPath -s emulator-5554 shell getprop ro.serialno).Trim()
# The emulator reaches the runner's Jellyfin at 10.0.2.2.
Save-Json 'config.json' @{
    tv = 'emulator-5554'; serial = $serial; server = '10.0.2.2:8096'; user = 'nitrate'; hour = 3; repo = ''; token = ''
    password = (Protect-Text (ConvertTo-SecureString 'nitrate-live' -AsPlainText -Force))
}
& pwsh -NoProfile -File $script -Now -Source (Join-Path (Get-Location) 'dist') -Folder $folder -Adb $adbPath -Seconds 20
$ended = $LASTEXITCODE
& $adbPath -s emulator-5554 logcat -d -v time | Set-Content (Join-Path $folder 'logcat.txt')
$report = Get-ChildItem (Join-Path $folder 'results') -Recurse -Filter report.json | Select-Object -First 1
if ($ended -ne 0 -or -not $report) { Get-ChildItem $folder -Recurse -Filter output.txt | Get-Content; exit 1 }
Get-Content (Join-Path $report.DirectoryName 'report.md')
$read = Get-Content $report.FullName -Raw | ConvertFrom-Json
if (-not $read.finished -or @($read.findings | Where-Object { $_.outcome -eq 'FAILED' }).Count) { exit 1 }
