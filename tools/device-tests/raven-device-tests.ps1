<#
Runs Raven's checks on a Fire TV or Android TV on the home network (docs/features/device-tests.md),
in the Raven already installed and signed in there. Started by hand, with the TV and receiver on.
The first time it asks for the TV's address; after that it just runs.

  -Setup      Asks for the TV again (another TV, or a new address).
  -Uninstall  Takes the checks off the TV and forgets the settings. Raven itself stays.

Works in Windows PowerShell 5.1 (every Windows PC has it) and PowerShell 7. Plain ASCII on purpose:
5.1 reads a file without a byte order mark in the PC's old code page.
#>
param(
    [switch]$Setup,
    [switch]$Uninstall,
    # Where the checks come from: the repository's "device-tests" release, or a folder.
    [string]$Source = 'https://github.com/trumblejoe/raven/releases/download/device-tests',
    [string]$Folder = '',
    [string]$Adb = '',
    # More arguments for the checks, as "-e name value" (the emulator's sign-in, rehearse.ps1).
    [string]$More = '',
    # Only defines the functions, for test.ps1.
    [switch]$Load
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
if (-not $Folder) { $Folder = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Raven device tests' }
$script:CheckId = 'dev.nitrate.devicecheck'
# What goes through the command line, unquoted.
$script:Plain = '^[A-Za-z0-9._:-]+$'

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

# The published checks: its commit, version, and each file with its SHA-256.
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
        throw "$Name doesn't match its checksum (they may be changing right now); please try again in a few minutes"
    }
    $file
}

function Read-Json([string]$Name) {
    $file = Join-Path $Folder $Name
    if (Test-Path -LiteralPath $file) { Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json }
}

function Save-Json([string]$Name, $Value) { $Value | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $Folder $Name) -Encoding UTF8 }

# The GitHub token, when there is one, is kept so that only this Windows account on this PC can read it (DPAPI).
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

# Raven's id on the TV: a build signed with the release key or the dev key; the newer when both are there.
function Find-Raven {
    $newest = $null; $when = ''
    foreach ($id in 'dev.nitrate.tv', 'dev.nitrate.tv.dev') {
        if ((Get-Shell "dumpsys package $id") -match 'lastUpdateTime=(\S+ \S+)' -and $Matches[1] -gt $when) { $newest = $id; $when = $Matches[1] }
    }
    if (-not $newest) { throw 'Raven isn''t installed on that TV' }
    $newest
}

function Install-App([string]$File, [string]$Id) {
    $said = Invoke-Adb "install -r -g `"$File`"" 300
    if ($said.Text -match 'INSTALL_FAILED_(UPDATE_INCOMPATIBLE|VERSION_DOWNGRADE)') {
        # Only ever the checks' own app, which keeps nothing but the last results.
        [void](Invoke-Adb "uninstall $Id" 60)
        $said = Invoke-Adb "install -g `"$File`"" 300
    }
    if ($said.Text -notmatch '(?m)^Success') { throw "The TV didn't take $Id`: $($said.Text)" }
}

# Runs the checks on the connected TV; gives the results folder.
function Invoke-Checks($Build) {
    $app = Find-Raven
    Install-App (Get-BuildFile $Build 'device-check-tests.apk') $script:CheckId
    $asleep = (Get-Shell 'dumpsys power') -match 'mWakefulness=(?!Awake)\w+'
    if ($asleep) { [void](Get-Shell 'input keyevent KEYCODE_WAKEUP'); Start-Sleep -Seconds 5 }

    $results = Join-Path (Join-Path $Folder 'results') ('{0:yyyy-MM-dd HHmmss}' -f (Get-Date))
    # Never into an earlier run's folder: its report would be taken for this one's.
    while (Test-Path -LiteralPath $results) { $results += '+' }
    New-Item -ItemType Directory -Force -Path $results | Out-Null
    # The checks keep their results in their own app's folder (Fire OS lets ADB into no other of its folders);
    # run-as reads them there, and they are copied through $there. Both emptied first, so an old report is
    # never taken for this one's.
    $there = '/data/local/tmp/nitrate-device-checks'
    [void](Get-Shell "run-as $($script:CheckId) rm -rf files/run")
    [void](Get-Shell "rm -rf $there")
    Write-Line 'Running the checks (about a quarter of an hour). Please leave the remote alone; opening another app stops them.'
    $run = Invoke-Adb "shell am instrument -w -r -e class dev.nitrate.devicecheck.DeviceChecks -e app $app $More $($script:CheckId)/androidx.test.runner.AndroidJUnitRunner" 3600
    [void](Get-Shell "mkdir -p $there")
    $copied = Get-Shell "run-as $($script:CheckId) tar -c -C files/run . | tar -x -C $there" 300
    [void](Invoke-Adb "pull $there/. `"$results`"" 300)
    [void](Get-Shell "rm -rf $there")
    $file = Join-Path $results 'report.json'
    $report = $null
    if (Test-Path -LiteralPath $file) { $report = Get-Content -LiteralPath $file -Raw -Encoding UTF8 | ConvertFrom-Json }
    $inUse = $report -and @($report.findings | Where-Object { $_.check -eq 'The run' -and $_.outcome -eq 'SKIPPED' }).Count -gt 0
    if (-not $inUse) {
        [void](Get-Shell "am force-stop $($script:CheckId)")
        # The TV as it was: asleep again, or on its home screen.
        [void](Get-Shell $(if ($asleep) { 'input keyevent KEYCODE_SLEEP' } else { 'input keyevent KEYCODE_HOME' }))
    }
    if (-not $report) {
        "$($run.Text)`n$copied" | Set-Content -LiteralPath (Join-Path $results 'output.txt') -Encoding UTF8
        throw "The checks left no report; what they said is in $results"
    }
    [pscustomobject]@{ Folder = $results; Report = $report; InUse = $inUse }
}

# Copies the results to the private GitHub repository chosen at setup. Never to a public one: they
# name titles in the library.
function Send-Results($Config, [string]$Results) {
    if (-not $Config.repo) { return }
    $api = "https://api.github.com/repos/$($Config.repo)"
    $headers = @{ Authorization = "Bearer $(Unprotect-Text $Config.token)"; Accept = 'application/vnd.github+json'; 'User-Agent' = 'raven-device-tests' }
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
    $build = Get-Build
    $state = Read-Json 'state.json'
    switch (Connect-Tv $config.tv $config.serial) {
        'unreachable' { throw "The TV at $($config.tv) can't be reached. Is it on, with ADB debugging on? For a new address, run this with -Setup" }
        'unauthorized' { throw 'The TV hasn''t allowed this PC: accept the question on the TV, then run this again' }
        'another' { throw "A different device answers at $($config.tv) now: run this with -Setup and the TV's address" }
    }
    $run = Invoke-Checks $build
    if ($run.InUse) { Write-Line 'Another app was opened on the TV, so the checks stopped. Run this again when the TV is free.'; return }

    Write-Line "Raven $($run.Report.about.Nitrate) on $($run.Report.about.Device)"
    $failed = @($run.Report.findings | Where-Object { $_.outcome -eq 'FAILED' } | ForEach-Object { $_.check })
    $before = @(); if ($state) { $before = @($state.failed) }
    $new = @($failed | Where-Object { $before -notcontains $_ })
    foreach ($f in $run.Report.findings) { if ($f.outcome -ne 'PASSED') { Write-Line "  $($f.outcome): $($f.check). $($f.detail)" } }
    Write-Line ("{0} checks, {1} failed{2}" -f @($run.Report.findings).Count, $failed.Count, $(if ($new.Count) { " (new: $($new -join '; '))" } else { '' }))
    Save-Json 'state.json' @{ failed = $failed }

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
    $old = Read-Json 'config.json'
    if (-not $old) { $old = [pscustomobject]@{ tv = '' } }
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
    Write-Host "Connected to $(Get-Shell 'getprop ro.product.model')."
    [void](Find-Raven)

    Write-Host "`nResults stay on this PC. They can also go to a PRIVATE GitHub repository, where Claude can read them."
    $repo = Read-Answer 'Private repository, as owner/name (Enter to skip)'
    $token = ''
    if ($repo) {
        Write-Host 'A fine-grained token for that one repository, with Contents: Read and write (github.com/settings/personal-access-tokens).'
        $token = Protect-Text (Read-Host 'Token' -AsSecureString)
    }
    Save-Json 'config.json' @{ tv = $tv; serial = (Get-Shell 'getprop ro.serialno'); repo = $repo; token = $token }
    $here = Join-Path $Folder 'raven-device-tests.ps1'
    if ($PSCommandPath -ne $here) { Copy-Item -LiteralPath $PSCommandPath -Destination $here -Force }
    Write-Host "`nSet up. From now on, this line runs the checks:"
    Write-Host "  powershell -ExecutionPolicy Bypass -File `"$here`"`n"
}

function Start-Uninstall {
    $config = Read-Json 'config.json'
    if ($config -and (Connect-Tv $config.tv $config.serial) -eq 'ready') {
        [void](Invoke-Adb "uninstall $($script:CheckId)")
        Write-Host 'The checks are off the TV. You can turn ADB debugging off there too.'
    } else { Write-Host 'The TV couldn''t be reached: remove "Raven device checks" there yourself.' }
    foreach ($name in 'config.json', 'state.json', 'build.json', 'device-check-tests.apk') { Remove-Item -LiteralPath (Join-Path $Folder $name) -Force -ErrorAction SilentlyContinue }
    Write-Host "Removed. Past results are still in $Folder."
}

# The folder from before the app was called Raven, with its settings and results, moved to $Folder, unless
# that's there already. (Copied and left when it can't be moved: this may be running from it.)
function Move-Earlier([string]$From) {
    if ((Test-Path -LiteralPath $Folder) -or -not (Test-Path -LiteralPath $From)) { return }
    try { Move-Item -LiteralPath $From -Destination $Folder }
    catch { Copy-Item -LiteralPath $From -Destination $Folder -Recurse -Force }
    Remove-Item -LiteralPath (Join-Path $Folder 'nitrate-device-tests.ps1') -Force -ErrorAction SilentlyContinue
    if ($PSCommandPath) { Copy-Item -LiteralPath $PSCommandPath -Destination (Join-Path $Folder 'raven-device-tests.ps1') -Force }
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
Move-Earlier (Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Nitrate device tests')
New-Item -ItemType Directory -Force -Path $Folder | Out-Null
# One at a time: two would press the same remote.
$only = New-Object System.Threading.Mutex($false, 'RavenDeviceTests')
$mine = $false
try { $mine = $only.WaitOne(0) } catch [System.Threading.AbandonedMutexException] { $mine = $true }
if (-not $mine) { Write-Host 'The checks are running already.'; exit 0 }
try {
    $script:AdbPath = Find-Adb
    if ($Uninstall) { Start-Uninstall }
    else {
        if ($Setup -or -not (Read-Json 'config.json')) { Start-Setup }
        Start-Run
    }
} catch {
    Write-Line "Stopped: $($_.Exception.Message)"
    exit 1
} finally { $only.ReleaseMutex() }
