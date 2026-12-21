<#
Runs Nitrate's checks on a Fire TV or Android TV on the home network (docs/features/device-tests.md).
On its own (every night from a scheduled task) it looks for a new test build, and when there is one and
nobody is using the TV, installs it beside the real Nitrate, runs the checks and keeps the results.

  -Setup      Asks for the TV and the test account, connects, and adds the scheduled task.
  -Now        Runs the checks at once, whether or not this build has been checked.
  -Uninstall  Removes the scheduled task, the test apps from the TV and this folder's settings.

Works in Windows PowerShell 5.1 (every Windows PC has it) and PowerShell 7. Plain ASCII on purpose:
5.1 reads a file without a byte order mark in the PC's old code page.
#>
param(
    [switch]$Setup,
    [switch]$Now,
    [switch]$Uninstall,
    # Where the test build comes from: the repository's "device-tests" release, or a folder.
    [string]$Source = 'https://github.com/trumblejoe/nitrate/releases/download/device-tests',
    [string]$Folder = '',
    [string]$Adb = '',
    # Seconds each title plays.
    [int]$Seconds = 40,
    # Only defines the functions, for test.ps1.
    [switch]$Load
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
if (-not $Folder) { $Folder = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Nitrate device tests' }
$script:AppId = 'dev.nitrate.tv.check'
$script:CheckId = 'dev.nitrate.devicecheck'
$script:TaskName = 'Nitrate device tests'
# What goes through the TV's own command line and its keyboard, unquoted.
$script:Plain = '^[A-Za-z0-9._@:/-]+$'

function Write-Line([string]$Text) {
    Write-Host $Text
    Add-Content -LiteralPath (Join-Path $Folder 'log.txt') -Value ('{0:yyyy-MM-dd HH:mm:ss}  {1}' -f (Get-Date), $Text) -Encoding UTF8
}

# Runs adb and gives its output and exit code; ends it after $Limit seconds. (Not PowerShell's own
# "& adb": 5.1 turns anything adb says on its error stream into an exception.)
function Invoke-Adb([string]$Arguments, [int]$Limit = 60, [switch]$NoDevice) {
    $start = New-Object System.Diagnostics.ProcessStartInfo
    $start.FileName = $script:AdbPath
    $start.Arguments = $(if ($NoDevice -or -not $script:Device) { $Arguments } else { "-s $($script:Device) $Arguments" })
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $process = [System.Diagnostics.Process]::Start($start)
    $out = $process.StandardOutput.ReadToEndAsync()
    $err = $process.StandardError.ReadToEndAsync()
    if (-not $process.WaitForExit($Limit * 1000)) {
        try { $process.Kill() } catch { }
        return [pscustomobject]@{ Code = -1; Text = "adb took longer than $Limit seconds" }
    }
    # adb's background server can hold the streams open after adb itself has ended.
    [void]$out.Wait(5000); [void]$err.Wait(2000)
    $text = ''
    if ($out.IsCompleted) { $text += $out.Result }
    if ($err.IsCompleted) { $text += $err.Result }
    [pscustomobject]@{ Code = $process.ExitCode; Text = $text.Trim() }
}

function Get-Shell([string]$Command, [int]$Limit = 60) { (Invoke-Adb "shell $Command" $Limit).Text }

function Get-File([string]$Name, [string]$To) {
    if ($Source -match '^https://') { Invoke-WebRequest -UseBasicParsing -Uri "$Source/$Name" -OutFile $To }
    else { Copy-Item -LiteralPath (Join-Path $Source $Name) -Destination $To -Force }
}

# The published test build: its commit, version, and each file with its SHA-256.
function Get-Build {
    $file = Join-Path $Folder 'build.json'
    Get-File 'build.json' $file
    Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json
}

function Get-BuildFile($Build, [string]$Name) {
    $file = Join-Path $Folder $Name
    $want = $Build.files.$Name
    if (-not $want) { throw "The build doesn't list $Name" }
    if ((Test-Path -LiteralPath $file) -and (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -eq $want) { return $file }
    Get-File $Name $file
    if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $want) {
        Remove-Item -LiteralPath $file -Force
        throw "$Name doesn't match its checksum (the build may be changing right now); it will be tried again"
    }
    $file
}

function Read-Json([string]$Name) {
    $file = Join-Path $Folder $Name
    if (Test-Path -LiteralPath $file) { Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json }
}

function Save-Json([string]$Name, $Value) { $Value | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $Folder $Name) -Encoding UTF8 }

# Secrets are kept so that only this Windows account on this PC can read them (DPAPI).
function Protect-Text([securestring]$Text) { ConvertFrom-SecureString $Text }
function Unprotect-Text([string]$Text) { (New-Object System.Net.NetworkCredential('', (ConvertTo-SecureString $Text))).Password }

# Connects to the TV and makes sure it's the one set up: an address can pass to another device.
function Connect-Tv([string]$Address, [string]$Serial) {
    $script:Device = $Address
    if ($Address -match ':') { [void](Invoke-Adb "connect $Address" 20 -NoDevice) }
    $state = (Invoke-Adb 'get-state' 15).Text
    if ($state -match 'unauthorized') { return 'unauthorized' }
    if ($state -notmatch '(?m)^device\s*$') { return 'unreachable' }
    $found = Get-Shell 'getprop ro.serialno'
    if ($Serial -and $found -ne $Serial) { return 'another' }
    'ready'
}

# Asleep, showing its screensaver, or on its home screen untouched for ten minutes: nobody is using it.
function Get-TvUse {
    $power = Get-Shell 'dumpsys power'
    if ($power -notmatch 'mWakefulness=(\w+)') { return 'busy' }
    if ($Matches[1] -ne 'Awake') { return 'asleep' }
    $home1 = (Get-Shell 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME') -split '\s+' | Where-Object { $_ -match '/' } | Select-Object -Last 1
    $front = Get-Shell 'dumpsys activity activities'
    if ($front -match 'ResumedActivity[:=].*? ([A-Za-z0-9_.]+)/') { $front = $Matches[1] } else { return 'busy' }
    if (-not $home1 -or $front -ne ($home1 -split '/')[0]) { return 'busy' }
    if ($power -match 'mLastUserActivityTime=\d+ \((\d+) ms ago\)' -and [long]$Matches[1] -lt 600000) { return 'busy' }
    'idle'
}

function Install-App([string]$File, [string]$Id) {
    $said = Invoke-Adb "install -r -g `"$File`"" 300
    if ($said.Text -match 'INSTALL_FAILED_(UPDATE_INCOMPATIBLE|VERSION_DOWNGRADE)') {
        # Only ever the two test apps, whose data is only the test account's.
        [void](Invoke-Adb "uninstall $Id" 60)
        $said = Invoke-Adb "install -g `"$File`"" 300
    }
    if ($said.Text -notmatch '(?m)^Success') { throw "The TV didn't take $Id`: $($said.Text)" }
}

# Runs the checks on the connected TV; gives the results folder.
function Invoke-Checks($Config, $Build, [bool]$WasAsleep) {
    Install-App (Get-BuildFile $Build 'device-check-app.apk') $script:AppId
    Install-App (Get-BuildFile $Build 'device-check-tests.apk') $script:CheckId
    if ($WasAsleep) { [void](Get-Shell 'input keyevent KEYCODE_WAKEUP'); Start-Sleep -Seconds 5 }

    $results = Join-Path (Join-Path $Folder 'results') ('{0:yyyy-MM-dd HHmmss} {1}' -f (Get-Date), $Build.version)
    # Never into an earlier run's folder: its report would be taken for this one's.
    while (Test-Path -LiteralPath $results) { $results += '+' }
    New-Item -ItemType Directory -Force -Path $results | Out-Null
    # The same folder on every run, so an old report is never taken for this one's.
    $there = "/sdcard/Android/data/$($script:CheckId)/files/run"
    [void](Get-Shell "rm -rf $there")
    $password = Unprotect-Text $Config.password
    Write-Line 'Running the checks (about half an hour)...'
    $run = Invoke-Adb "shell am instrument -w -r -e class dev.nitrate.devicecheck.DeviceChecks -e server $($Config.server) -e user $($Config.user) -e password $password -e seconds $Seconds $($script:CheckId)/androidx.test.runner.AndroidJUnitRunner" 5400
    [void](Invoke-Adb "pull $there/. `"$results`"" 300)
    $file = Join-Path $results 'report.json'
    $report = $null
    if (Test-Path -LiteralPath $file) { $report = Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json }
    $inUse = $report -and @($report.findings | Where-Object { $_.check -eq 'The run' -and $_.outcome -eq 'SKIPPED' }).Count -gt 0
    if (-not $inUse) {
        [void](Get-Shell "am force-stop $($script:CheckId)")
        [void](Get-Shell "am force-stop $($script:AppId)")
        # The TV as it was: asleep again, or on its home screen.
        [void](Get-Shell $(if ($WasAsleep) { 'input keyevent KEYCODE_SLEEP' } else { 'input keyevent KEYCODE_HOME' }))
    }
    if (-not $report) {
        $run.Text.Replace($password, '...') | Set-Content -LiteralPath (Join-Path $results 'output.txt') -Encoding UTF8
        throw "The checks left no report; what they said is in $results"
    }
    [pscustomobject]@{ Folder = $results; Report = $report; InUse = $inUse }
}

# Copies the results to the private GitHub repository chosen at setup. Never to a public one: they
# name titles in the library.
function Send-Results($Config, [string]$Results) {
    if (-not $Config.repo) { return }
    $api = "https://api.github.com/repos/$($Config.repo)"
    $headers = @{ Authorization = "Bearer $(Unprotect-Text $Config.token)"; Accept = 'application/vnd.github+json'; 'User-Agent' = 'nitrate-device-tests' }
    if (-not (Invoke-RestMethod -Uri $api -Headers $headers).private) { throw "$($Config.repo) is public, so the results stay on this PC" }
    $name = [uri]::EscapeDataString((Split-Path $Results -Leaf))
    foreach ($file in Get-ChildItem -LiteralPath $Results -File) {
        $body = @{ message = "Results: $(Split-Path $Results -Leaf)"; content = [Convert]::ToBase64String([IO.File]::ReadAllBytes($file.FullName)) } | ConvertTo-Json
        [void](Invoke-RestMethod -Method Put -Uri "$api/contents/results/$name/$([uri]::EscapeDataString($file.Name))" -Headers $headers -Body $body -ContentType 'application/json')
    }
    Write-Line "Results sent to $($Config.repo)"
}

function Start-Run {
    $config = Read-Json 'config.json'
    if (-not $config) { throw 'Not set up yet: run this with -Setup first' }
    $build = Get-Build
    $state = Read-Json 'state.json'
    if (-not $Now -and $state -and $state.commit -eq $build.commit) { return }
    switch (Connect-Tv $config.tv $config.serial) {
        'unreachable' { Write-Line "The TV at $($config.tv) can't be reached; trying again later"; return }
        'unauthorized' { Write-Line 'The TV no longer allows this PC: accept the question on the TV, or run -Setup again'; return }
        'another' { Write-Line "A different device answers at $($config.tv) now: run -Setup again with the TV's address"; return }
    }
    $use = Get-TvUse
    if ($use -eq 'busy' -and -not $Now) { Write-Line 'The TV is in use; trying again later'; return }
    Write-Line "Checking Nitrate $($build.version) ($($build.commit.Substring(0, 7)))"
    $run = Invoke-Checks $config $build ($use -eq 'asleep')
    if ($run.InUse) { Write-Line 'Someone started using the TV, so the checks stopped; trying again later'; return }

    $failed = @($run.Report.findings | Where-Object { $_.outcome -eq 'FAILED' } | ForEach-Object { $_.check })
    $before = @(); if ($state) { $before = @($state.failed) }
    $new = @($failed | Where-Object { $before -notcontains $_ })
    foreach ($f in $run.Report.findings) { if ($f.outcome -ne 'PASSED') { Write-Line "  $($f.outcome): $($f.check). $($f.detail)" } }
    Write-Line ("{0} checks, {1} failed{2}" -f @($run.Report.findings).Count, $failed.Count, $(if ($new.Count) { " (new: $($new -join '; '))" } else { '' }))
    # Told apart from a run that never got going: only a run that reached its end counts as checked.
    if ($run.Report.finished) { Save-Json 'state.json' @{ commit = $build.commit; failed = $failed } }

    $zip = Join-Path $Folder 'Latest results.zip'
    if (Test-Path -LiteralPath $zip) { Remove-Item -LiteralPath $zip -Force }
    Compress-Archive -Path (Join-Path $run.Folder '*') -DestinationPath $zip
    Write-Line "Results: $($run.Folder)"
    Write-Line "To send them: $zip"
    Get-ChildItem -LiteralPath (Join-Path $Folder 'results') -Directory | Sort-Object LastWriteTime -Descending | Select-Object -Skip 30 | Remove-Item -Recurse -Force
    try { Send-Results $config $run.Folder } catch { Write-Line "The results couldn't be sent: $($_.Exception.Message)" }
}

function Read-Answer([string]$Question, [string]$Default = '') {
    $answer = Read-Host $(if ($Default) { "$Question [$Default]" } else { $Question })
    if ($answer) { $answer.Trim() } else { $Default }
}

function Read-Plain([string]$Question, [string]$Default = '') {
    while ($true) {
        $answer = Read-Answer $Question $Default
        if ($answer -match $script:Plain) { return $answer }
        Write-Host 'Letters, numbers and . _ @ : / - only, please.'
    }
}

function Start-Setup {
    New-Item -ItemType Directory -Force -Path $Folder | Out-Null
    $old = Read-Json 'config.json'
    if (-not $old) { $old = [pscustomobject]@{ tv = ''; server = ''; user = ''; hour = 3 } }

    Write-Host "`nOn the TV: Settings > My Fire TV > Developer options > ADB debugging: On."
    Write-Host '(No Developer options? My Fire TV > About, and press OK on the Fire TV''s name seven times.)'
    Write-Host 'The address is under My Fire TV > About > Network.'
    while ($true) {
        $tv = Read-Plain 'The TV''s address, such as 192.168.1.50' ($old.tv -replace ':5555$', '')
        if ($tv -notmatch ':') { $tv = "${tv}:5555" }
        Write-Host 'Connecting. If the TV asks to allow USB debugging, tick "Always allow" and choose OK.'
        $answer = 'unreachable'
        foreach ($try in 1..20) { $answer = Connect-Tv $tv ''; if ($answer -eq 'ready') { break }; if ($answer -eq 'unreachable' -and $try -ge 4) { break }; Start-Sleep -Seconds 3 }
        if ($answer -eq 'ready') { break }
        Write-Host $(if ($answer -eq 'unauthorized') { 'The TV hasn''t allowed this PC yet.' } else { "Nothing answered at $tv. Check the address, and that ADB debugging is on." })
    }
    $serial = Get-Shell 'getprop ro.serialno'
    Write-Host "Connected to $(Get-Shell 'getprop ro.product.model')."

    Write-Host "`nThe Jellyfin account the checks use: one made for them (Dashboard > Users > +), never your own."
    while ($true) {
        $server = Read-Plain 'The server''s address as the TV reaches it, such as 192.168.1.20:8096' $old.server
        $user = Read-Plain 'The test account''s name' $old.user
        $password = Read-Host 'Its password' -AsSecureString
        $plainPassword = (New-Object System.Net.NetworkCredential('', $password)).Password
        if ($plainPassword -notmatch $script:Plain) { Write-Host 'The password needs to be letters, numbers and . _ @ : / - only, with at least one.'; continue }
        try {
            $at = $(if ($server -match '://') { $server } else { "http://$server" }).TrimEnd('/')
            $me = Invoke-RestMethod -Method Post -Uri "$at/Users/AuthenticateByName" -ContentType 'application/json' -Headers @{ Authorization = 'MediaBrowser Client="Nitrate device checks", Device="Setup", DeviceId="nitrate-device-checks-setup", Version="1"' } -Body (@{ Username = $user; Pw = $plainPassword } | ConvertTo-Json)
            if ($me.User.Policy.IsAdministrator) { Write-Host 'That account is an administrator. Please use an ordinary one, so a test can never change the server.'; continue }
            break
        } catch { Write-Host "Couldn't sign in: $($_.Exception.Message)" }
    }

    Write-Host "`nThe checks take about half an hour, wake the TV and play sound, so pick an hour nobody minds."
    Write-Host 'If waking the Fire TV turns your television on, or you want your receiver included, an hour in the day may suit better.'
    $hour = -1
    while ($hour -lt 0 -or $hour -gt 23) { $typed = Read-Answer 'Start at which hour (0-23)' "$($old.hour)"; if ($typed -match '^\d{1,2}$') { $hour = [int]$typed } }

    Write-Host "`nResults stay on this PC. They can also go to a PRIVATE GitHub repository, where Claude can read them."
    $repo = Read-Answer 'Private repository, as owner/name (Enter to skip)'
    $token = ''
    if ($repo) {
        Write-Host 'A fine-grained token for that one repository, with Contents: Read and write (github.com/settings/personal-access-tokens).'
        $token = Protect-Text (Read-Host 'Token' -AsSecureString)
    }
    Save-Json 'config.json' @{ tv = $tv; serial = $serial; server = $server; user = $user; password = (Protect-Text $password); hour = $hour; repo = $repo; token = $token }

    $here = Join-Path $Folder 'nitrate-device-tests.ps1'
    if ($PSCommandPath -ne $here) { Copy-Item -LiteralPath $PSCommandPath -Destination $here -Force }
    # Each hour from the chosen one for six hours, until the new build has been checked (the TV may be in
    # use, or away); and when the PC was off at that hour, once it's back on.
    $trigger = New-ScheduledTaskTrigger -Daily -At ([datetime]::Today.AddHours($hour))
    $trigger.Repetition = (New-ScheduledTaskTrigger -Once -At ([datetime]::Today) -RepetitionInterval (New-TimeSpan -Hours 1) -RepetitionDuration (New-TimeSpan -Hours 6)).Repetition
    $action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$here`""
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Hours 3) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -RunOnlyIfNetworkAvailable
    Register-ScheduledTask -TaskName $script:TaskName -Trigger $trigger -Action $action -Settings $settings -Description 'Checks new builds of Nitrate on the TV.' -Force | Out-Null

    Write-Host "`nDone. New builds are checked from $($hour):00. To run the checks now:"
    Write-Host "  powershell -ExecutionPolicy Bypass -File `"$here`" -Now"
}

function Start-Uninstall {
    Unregister-ScheduledTask -TaskName $script:TaskName -Confirm:$false -ErrorAction SilentlyContinue
    $config = Read-Json 'config.json'
    if ($config -and (Connect-Tv $config.tv $config.serial) -eq 'ready') {
        [void](Invoke-Adb "uninstall $($script:AppId)"); [void](Invoke-Adb "uninstall $($script:CheckId)")
        Write-Host 'The test apps are off the TV. You can turn ADB debugging off there too.'
    } else { Write-Host 'The TV couldn''t be reached: remove "Nitrate Check" and "Nitrate device checks" there yourself.' }
    foreach ($name in 'config.json', 'state.json', 'build.json', 'device-check-app.apk', 'device-check-tests.apk') { Remove-Item -LiteralPath (Join-Path $Folder $name) -Force -ErrorAction SilentlyContinue }
    Write-Host "Removed. Past results are still in $Folder."
}

# adb: the one given, else Google's own platform tools, fetched once into this folder.
function Find-Adb {
    if ($Adb) { return $Adb }
    $mine = Join-Path $Folder 'platform-tools\adb.exe'
    if (-not (Test-Path -LiteralPath $mine)) {
        Write-Host 'Fetching Android''s platform tools from Google...'
        $zip = Join-Path $Folder 'platform-tools.zip'
        Invoke-WebRequest -UseBasicParsing -Uri 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip
        Expand-Archive -LiteralPath $zip -DestinationPath $Folder -Force
        Remove-Item -LiteralPath $zip -Force
    }
    $mine
}

if ($Load) { return }
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
New-Item -ItemType Directory -Force -Path $Folder | Out-Null
# One at a time: the nightly run and one started by hand would press the same remote.
$only = New-Object System.Threading.Mutex($false, 'NitrateDeviceTests')
$mine = $false
try { $mine = $only.WaitOne(0) } catch [System.Threading.AbandonedMutexException] { $mine = $true }
if (-not $mine) { Write-Host 'The checks are running already.'; exit 0 }
try {
    $script:AdbPath = Find-Adb
    if ($Setup) { Start-Setup } elseif ($Uninstall) { Start-Uninstall } else { Start-Run }
} catch {
    Write-Line "Stopped: $($_.Exception.Message)"
    exit 1
} finally { $only.ReleaseMutex() }
