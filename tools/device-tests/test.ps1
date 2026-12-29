# Tests raven-device-tests.ps1 without a TV: adb, the questions and the server are stood in for.
# Runs in Windows PowerShell 5.1 and PowerShell 7 (.github/workflows/device-tests.yml runs both).
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) "raven-device-tests-$PID"
$from = Join-Path $work 'build'
New-Item -ItemType Directory -Force -Path $from | Out-Null
. (Join-Path $PSScriptRoot 'raven-device-tests.ps1') -Load -Source $from -Folder (Join-Path $work 'app data')
New-Item -ItemType Directory -Force -Path $Folder | Out-Null
$windows = $env:OS -eq 'Windows_NT'

$script:failures = 0
function Assert-Equal($Want, $Got, [string]$What) {
    if ("$Want" -eq "$Got") { Write-Host "ok    $What" } else { $script:failures++; Write-Host "FAIL  $What`n      wanted: $Want`n      got:    $Got" }
}
function Assert-Throws([scriptblock]$Body, [string]$Pattern, [string]$What) {
    $said = ''; try { & $Body | Out-Null } catch { $said = $_.Exception.Message }
    if ($said -match $Pattern) { Write-Host "ok    $What" } else { $script:failures++; Write-Host "FAIL  $What (said: $said)" }
}

# The folder from before the app was called Raven.
$kept = $Folder
$earlier = Join-Path $work 'Nitrate device tests'
New-Item -ItemType Directory -Force -Path (Join-Path $earlier 'results') | Out-Null
Set-Content -LiteralPath (Join-Path $earlier 'config.json') -Value 'mine'
Set-Content -LiteralPath (Join-Path $earlier 'nitrate-device-tests.ps1') -Value 'old'
$Folder = Join-Path $work 'Raven device tests'
Move-Earlier $earlier
Assert-Equal 'mine' (Get-Content -LiteralPath (Join-Path $Folder 'config.json')) 'the settings from before come along'
Assert-Equal $false (Test-Path -LiteralPath $earlier) 'and their folder is gone'
Assert-Equal $false (Test-Path -LiteralPath (Join-Path $Folder 'nitrate-device-tests.ps1')) 'with the old script'
$Folder = $kept

# The real way of running a program: output, exit code, and the time limit.
$script:Device = ''
$script:AdbPath = (Get-Command git).Source
Assert-Equal $true ((Invoke-Adb '--version').Text -match '^git version') 'a program''s output is read'
Assert-Equal $true ((Invoke-Adb 'no-such-command').Code -ne 0) 'an error on its error stream is no exception'
$script:AdbPath = $(if ($windows) { (Get-Command ping).Source } else { (Get-Command sleep).Source })
$started = Get-Date
Assert-Equal -1 (Invoke-Adb $(if ($windows) { '-n 30 127.0.0.1' } else { '30' }) 1).Code 'a program that hangs is ended'
Assert-Equal $true (((Get-Date) - $started).TotalSeconds -lt 15) 'and soon'

# From here a TV made of answers.
$script:said = @()
$script:tv = @{}
function Reset-Tv { $script:said = @(); $script:tv = @{ state = 'device'; serial = 'G0AA'; wake = 'Asleep'; dev = '2026-12-20 10:00:00'; release = ''; finished = $true; outcome = 'PASSED'; check = 'Film page'; install = 'Success' } }
function Invoke-Adb([string]$Arguments, [int]$Limit = 60, [switch]$NoDevice) {
    $script:said += $Arguments
    $text = switch -Regex ($Arguments) {
        '^get-state' { $script:tv.state; break }
        'ro.serialno' { $script:tv.serial; break }
        'ro.product.model' { 'AFTKRT'; break }
        'dumpsys power' { "  mWakefulness=$($script:tv.wake)"; break }
        'dumpsys package dev\.nitrate\.tv\.dev$' { if ($script:tv.dev) { "    lastUpdateTime=$($script:tv.dev)" }; break }
        'dumpsys package dev\.nitrate\.tv$' { if ($script:tv.release) { "    lastUpdateTime=$($script:tv.release)" } else { 'Unable to find package' }; break }
        '^install' { $script:tv.install; if ($script:tv.install -ne 'Success') { $script:tv.install = 'Success' }; break }
        '^pull' {
            $to = [regex]::Match($Arguments, '"(.+)"').Groups[1].Value
            if ($script:tv.outcome) {
                @{ finished = $script:tv.finished; about = @{ Nitrate = '0.1.7'; Device = 'Amazon AFTKRT' }; findings = @(@{ check = 'Opens'; outcome = 'PASSED'; detail = '' }, @{ check = $script:tv.check; outcome = $script:tv.outcome; detail = 'x' }) } |
                    ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $to 'report.json') -Encoding UTF8
            }
            break
        }
        default { '' }
    }
    [pscustomobject]@{ Code = 0; Text = "$text" }
}
function Start-Sleep { }
function Said([string]$Pattern) { @($script:said | Where-Object { $_ -match $Pattern }).Count }
function LastLine { (Get-Content -LiteralPath (Join-Path $Folder 'log.txt') | Select-Object -Last 1) }

function New-Build {
    'tests' | Set-Content (Join-Path $from 'device-check-tests.apk')
    @{ commit = 'aaaaaaaaaa'; files = @{ 'device-check-tests.apk' = (Get-FileHash (Join-Path $from 'device-check-tests.apk') -Algorithm SHA256).Hash.ToLower() } } |
        ConvertTo-Json | Set-Content (Join-Path $from 'build.json') -Encoding UTF8
}

# The setup, answered as someone would: something that isn't an address first, and no repository.
$script:answers = New-Object System.Collections.Queue
foreach ($a in 'my tv', '192.168.1.50', '') { $script:answers.Enqueue($a) }
function Read-Host([string]$Prompt, [switch]$AsSecureString) { $script:answers.Dequeue() }
Reset-Tv; Start-Setup
$config = Read-Json 'config.json'
Assert-Equal '192.168.1.50:5555' $config.tv 'the TV''s port is added'
Assert-Equal 'G0AA' $config.serial 'the TV is remembered by its serial number'
Assert-Equal $true (Test-Path (Join-Path $Folder 'raven-device-tests.ps1')) 'the script keeps its own copy'

New-Build
Reset-Tv; $script:tv.state = 'error: device offline'
Assert-Throws { Start-Run } 'can''t be reached' 'an unreachable TV is said to be'
Reset-Tv; $script:tv.serial = 'OTHER'
Assert-Throws { Start-Run } 'different device' 'another device at the address'
Assert-Equal 0 (Said '^install') 'is never touched'
Reset-Tv; $script:tv.dev = ''
Assert-Throws { Start-Run } 'isn''t installed' 'a TV without Nitrate is said to be'
Reset-Tv; $script:tv.outcome = 'SKIPPED'; $script:tv.check = 'The run'; $script:tv.finished = $false; Start-Run
Assert-Equal 0 (Said 'KEYCODE_SLEEP|KEYCODE_HOME|force-stop') 'someone who took over the TV keeps it as it is'

Reset-Tv; Start-Run
Assert-Equal 1 (Said '^install -r') 'the checks are installed'
Assert-Equal 0 (Said 'install.*dev\.nitrate\.tv') 'and Nitrate itself is left alone'
Assert-Equal 1 (Said 'am instrument .*-e app dev\.nitrate\.tv\.dev ') 'they run in the Nitrate on the TV'
Assert-Equal 1 (Said '^shell run-as dev\.nitrate\.devicecheck tar ') 'the results are read as the checks'' own app'
Assert-Equal 2 (Said '^shell rm -rf /data/local/tmp/nitrate-device-checks$') 'and no copy is left on the TV'
Assert-Equal 1 (Said 'KEYCODE_WAKEUP') 'a sleeping TV is woken'
Assert-Equal 1 (Said 'KEYCODE_SLEEP') 'and put back to sleep'
Assert-Equal $true (Test-Path (Join-Path $Folder 'Latest results.zip')) 'the results are zipped'

Reset-Tv; $script:tv.wake = 'Awake'; $script:tv.release = '2026-12-21 09:00:00'; $script:tv.outcome = 'FAILED'; $script:tv.install = 'Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]'; Start-Run
Assert-Equal 1 (Said '-e app dev\.nitrate\.tv ') 'with both kinds of Nitrate there, the newer is checked'
Assert-Equal 1 (Said '^uninstall') 'checks that can''t be updated are replaced'
Assert-Equal 1 (Said '^uninstall dev\.nitrate\.devicecheck$') 'and nothing else is'
Assert-Equal 1 (Said 'KEYCODE_HOME') 'a TV that was on goes to its home screen'
Assert-Equal 'Film page' (Read-Json 'state.json').failed 'what failed is remembered'
Assert-Equal $true ((Get-Content -Raw (Join-Path $Folder 'log.txt')) -match '1 failed \(new: Film page\)') 'and said to be new'

'changed' | Set-Content (Join-Path $from 'device-check-tests.apk')
Remove-Item (Join-Path $Folder 'device-check-tests.apk')
Reset-Tv
Assert-Throws { Start-Run } 'checksum' 'a file that doesn''t match its checksum is refused'
Assert-Equal 0 (Said '^install') 'and never installed'
New-Build
Reset-Tv; $script:tv.outcome = $null
Assert-Throws { Start-Run } 'left no report' 'a run with no report says so'

# Results only ever go to a private repository.
$script:sent = @(); $script:private = $false
function Invoke-RestMethod([string]$Uri, $Headers, [string]$Method, $Body, $ContentType) { $script:sent += "$Method $Uri"; [pscustomobject]@{ private = $script:private } }
$to = [pscustomobject]@{ repo = 'me/results'; token = (Protect-Text (ConvertTo-SecureString 't' -AsPlainText -Force)) }
$one = Get-ChildItem (Join-Path $Folder 'results') -Directory | Where-Object { Test-Path (Join-Path $_.FullName 'report.json') } | Select-Object -First 1
Assert-Throws { Send-Results $to $one.FullName } 'is public' 'a public repository is refused'
Assert-Equal 1 $script:sent.Count 'with nothing sent'
$script:private = $true; $script:sent = @(); Send-Results $to $one.FullName
Assert-Equal 1 (@($script:sent | Where-Object { $_ -like 'Put *report.json' }).Count) 'a private one gets the report'

Reset-Tv; Start-Uninstall
Assert-Equal $false (Test-Path (Join-Path $Folder 'config.json')) 'uninstalling forgets the settings'

Remove-Item -LiteralPath $work -Recurse -Force
if ($script:failures) { Write-Host "$($script:failures) failed"; exit 1 }
Write-Host 'All passed'
