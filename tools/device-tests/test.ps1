# Tests nitrate-device-tests.ps1 without a TV: adb, the questions and the server are stood in for.
# Runs in Windows PowerShell 5.1 and PowerShell 7 (.github/workflows/device-tests.yml runs both); on
# Windows it also adds and removes the real scheduled task.
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) "nitrate-device-tests-$PID"
$from = Join-Path $work 'build'
New-Item -ItemType Directory -Force -Path $from | Out-Null
. (Join-Path $PSScriptRoot 'nitrate-device-tests.ps1') -Load -Source $from -Folder (Join-Path $work 'app data')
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
function Reset-Tv { $script:said = @(); $script:tv = @{ state = 'device'; serial = 'G0AA'; wake = 'Asleep'; ago = 5; front = 'com.amazon.tv.launcher'; finished = $true; outcome = 'PASSED'; check = 'Film page'; install = 'Success' } }
function Invoke-Adb([string]$Arguments, [int]$Limit = 60, [switch]$NoDevice) {
    $script:said += $Arguments
    $text = switch -Regex ($Arguments) {
        '^get-state' { $script:tv.state; break }
        'ro.serialno' { $script:tv.serial; break }
        'ro.product.model' { 'AFTKRT'; break }
        'dumpsys power' { "  mWakefulness=$($script:tv.wake)`n  mLastUserActivityTime=123456 ($($script:tv.ago) ms ago)"; break }
        'resolve-activity' { "priority=0 preferredOrder=0`ncom.amazon.tv.launcher/.ui.HomeActivity_vNext"; break }
        'dumpsys activity' { "    mResumedActivity: ActivityRecord{1a2 u0 $($script:tv.front)/.Main t12}"; break }
        '^install' { $script:tv.install; if ($script:tv.install -ne 'Success') { $script:tv.install = 'Success' }; break }
        '^pull' {
            $to = [regex]::Match($Arguments, '"(.+)"').Groups[1].Value
            if ($script:tv.outcome) {
                @{ finished = $script:tv.finished; about = @{}; findings = @(@{ check = 'Opens'; outcome = 'PASSED'; detail = '' }, @{ check = $script:tv.check; outcome = $script:tv.outcome; detail = 'x' }) } |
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

function New-Build([string]$Commit) {
    'app' + $Commit | Set-Content (Join-Path $from 'device-check-app.apk'); 'tests' | Set-Content (Join-Path $from 'device-check-tests.apk')
    $files = @{}
    foreach ($n in 'device-check-app.apk', 'device-check-tests.apk') { $files[$n] = (Get-FileHash (Join-Path $from $n) -Algorithm SHA256).Hash.ToLower() }
    @{ commit = $Commit; version = '0.1.7-check'; files = $files } | ConvertTo-Json | Set-Content (Join-Path $from 'build.json') -Encoding UTF8
}

Reset-Tv
Assert-Throws { Start-Run } 'Not set up yet' 'nothing runs before the setup'

# The setup, answered as someone would: a wrong hour and a password with a space first.
$script:answers = New-Object System.Collections.Queue
foreach ($a in '192.168.1.50', '192.168.1.20:8096', 'tester', 'has space', '192.168.1.20:8096', 'tester', 'pass-1', '99', '4', '') { $script:answers.Enqueue($a) }
function Read-Host([string]$Prompt, [switch]$AsSecureString) {
    $a = $script:answers.Dequeue()
    if ($AsSecureString) { ConvertTo-SecureString $a -AsPlainText -Force } else { $a }
}
function Invoke-RestMethod { [pscustomobject]@{ User = [pscustomobject]@{ Policy = [pscustomobject]@{ IsAdministrator = $false } } } }
if (-not $windows) {
    function New-ScheduledTaskTrigger { [pscustomobject]@{ Repetition = 1 } }
    function New-ScheduledTaskAction { 1 }
    function New-ScheduledTaskSettingsSet { 1 }
    function Register-ScheduledTask { }
    function Unregister-ScheduledTask { }
}
Start-Setup
$config = Read-Json 'config.json'
Assert-Equal '192.168.1.50:5555' $config.tv 'the TV''s port is added'
Assert-Equal 'G0AA' $config.serial 'the TV is remembered by its serial number'
Assert-Equal 4 $config.hour 'the hour'
Assert-Equal 'pass-1' (Unprotect-Text $config.password) 'the password reads back'
if ($windows) {
    Assert-Equal $false ((Get-Content -Raw (Join-Path $Folder 'config.json')) -match 'pass-1') 'and isn''t stored as it is'
    $task = Get-ScheduledTask -TaskName $script:TaskName
    Assert-Equal 'PT1H' $task.Triggers[0].Repetition.Interval 'the task tries again each hour'
    Assert-Equal $true $task.Settings.StartWhenAvailable 'and catches up when the PC was off'
}
Assert-Equal $true (Test-Path (Join-Path $Folder 'nitrate-device-tests.ps1')) 'the script keeps its own copy'

New-Build 'aaaaaaaaaa'
Reset-Tv; $script:tv.state = 'error: device offline'; Start-Run
Assert-Equal 0 (Said '^install') 'an unreachable TV is left for later'
Reset-Tv; $script:tv.serial = 'OTHER'; Start-Run
Assert-Equal 0 (Said '^install') 'another device at the address is never touched'
Reset-Tv; $script:tv.wake = 'Awake'; $script:tv.front = 'com.netflix.ninja'; Start-Run
Assert-Equal 0 (Said '^install') 'a TV showing something is never interrupted'
Reset-Tv; $script:tv.wake = 'Awake'; Start-Run
Assert-Equal 0 (Said '^install') 'nor one whose remote was just used'
Reset-Tv; $script:tv.outcome = 'SKIPPED'; $script:tv.check = 'The run'; $script:tv.finished = $false; Start-Run
Assert-Equal 0 (Said 'KEYCODE_SLEEP|KEYCODE_HOME|force-stop') 'someone who took over the TV keeps it as it is'
Assert-Equal $true ($null -eq (Read-Json 'state.json')) 'and the build is still to be checked'

Reset-Tv; Start-Run
Assert-Equal 2 (Said '^install -r') 'both apps are installed'
Assert-Equal 1 (Said 'am instrument .*-e user tester -e password pass-1 ') 'the checks run as the test account'
Assert-Equal 1 (Said 'KEYCODE_WAKEUP') 'a sleeping TV is woken'
Assert-Equal 1 (Said 'KEYCODE_SLEEP') 'and put back to sleep'
Assert-Equal 'aaaaaaaaaa' (Read-Json 'state.json').commit 'the build counts as checked'
Assert-Equal $true (Test-Path (Join-Path $Folder 'Latest results.zip')) 'the results are zipped'
Reset-Tv; Start-Run
Assert-Equal 0 $script:said.Count 'a build already checked leaves the TV alone'

New-Build 'bbbbbbbbbb'
Reset-Tv; $script:tv.wake = 'Awake'; $script:tv.ago = 900000; $script:tv.outcome = 'FAILED'; $script:tv.install = 'Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]'; Start-Run
Assert-Equal 1 (Said '^uninstall dev\.nitrate\.tv\.check$') 'only the test app is replaced when it can''t be updated'
Assert-Equal 1 (Said 'KEYCODE_HOME') 'an idle TV goes back to its home screen'
Assert-Equal 'Film page' (Read-Json 'state.json').failed 'what failed is remembered'
Assert-Equal $true ((Get-Content -Raw (Join-Path $Folder 'log.txt')) -match '1 failed \(new: Film page\)') 'and said to be new'

New-Build 'cccccccccc'
'changed' | Set-Content (Join-Path $from 'device-check-app.apk')
Reset-Tv
Assert-Throws { Start-Run } 'checksum' 'a file that doesn''t match its checksum is refused'
Assert-Equal 0 (Said '^install') 'and never installed'
New-Build 'dddddddddd'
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
if ($windows) { Assert-Equal 0 @(Get-ScheduledTask -TaskName $script:TaskName -ErrorAction SilentlyContinue).Count 'and removes the task' }

Remove-Item -LiteralPath $work -Recurse -Force
if ($script:failures) { Write-Host "$($script:failures) failed"; exit 1 }
Write-Host 'All passed'
