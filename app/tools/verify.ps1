<#
  Claude Home (lumen) — on-device power & smoothness check.

  Usage (phone connected with USB debugging, Claude Home installed and set as Home):
    powershell -ExecutionPolicy Bypass -File tools\verify.ps1
    powershell -ExecutionPolicy Bypass -File tools\verify.ps1 -Serial <adb-serial> -UseSeconds 30

  Checks:
    1. No alarms, jobs or wake locks registered by the package (dumpsys alarm / jobscheduler / power)
    2. No running services, no INTERNET permission
    3. Idle Home renders 0 frames (gfxinfo while you leave the phone alone)
    4. Jank percentage while you use the launcher (gfxinfo)
#>
param(
    [string]$Serial = "",
    [int]$IdleSeconds = 10,
    [int]$UseSeconds = 20,
    [switch]$ShowSurfaceUpdates
)

$ErrorActionPreference = "Stop"
$pkg = "io.github.connectan.lumen"
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe" }
if (-not (Test-Path $adb)) { throw "adb not found. Install Android SDK platform-tools." }

function Invoke-Adb {
    $pre = @(); if ($Serial) { $pre = @("-s", $Serial) }
    & $adb @pre @args
}

$results = [ordered]@{}
function Set-Result($name, $ok, $detail) {
    $results[$name] = [pscustomobject]@{ Check = $name; Result = $(if ($ok) { "PASS" } else { "FAIL" }); Detail = $detail }
}

if (-not (Invoke-Adb shell pm path $pkg)) { throw "$pkg is not installed on the device." }

Write-Host "Returning to Home..." -ForegroundColor Cyan
Invoke-Adb shell input keyevent KEYCODE_HOME | Out-Null
Start-Sleep -Seconds 2

# 1. alarms / jobs / wake locks
$alarm = @(Invoke-Adb shell dumpsys alarm | Select-String -SimpleMatch $pkg)
Set-Result "Alarms" ($alarm.Count -eq 0) "$($alarm.Count) line(s) mention $pkg"
$jobs = @(Invoke-Adb shell dumpsys jobscheduler | Select-String -SimpleMatch $pkg)
Set-Result "Jobs" ($jobs.Count -eq 0) "$($jobs.Count) line(s) mention $pkg"
$wake = @(Invoke-Adb shell dumpsys power | Select-String -SimpleMatch $pkg)
Set-Result "Wake locks" ($wake.Count -eq 0) "$($wake.Count) line(s) mention $pkg"

# 2. services / internet
$svc = (Invoke-Adb shell dumpsys activity services $pkg) -join "`n"
Set-Result "Services" ($svc -notmatch "ServiceRecord") "running services: $(([regex]::Matches($svc, 'ServiceRecord')).Count)"
$perm = @(Invoke-Adb shell dumpsys package $pkg | Select-String "android.permission.INTERNET")
Set-Result "No INTERNET" ($perm.Count -eq 0) "$($perm.Count) match(es)"

function Get-Frames {
    $g = Invoke-Adb shell dumpsys gfxinfo $pkg
    $total = 0; $jank = 0; $pct = "0%"
    foreach ($l in $g) {
        if ($l -match "Total frames rendered:\s*(\d+)") { $total = [int]$Matches[1] }
        if ($l -match "Janky frames:\s*(\d+)\s*\(([\d.]+%)\)") { $jank = [int]$Matches[1]; $pct = $Matches[2] }
    }
    [pscustomobject]@{ Total = $total; Jank = $jank; Pct = $pct; Raw = $g }
}

# 3. idle redraw
if ($ShowSurfaceUpdates) { Invoke-Adb shell service call SurfaceFlinger 1002 i32 1 | Out-Null }
Write-Host "Leave the phone on Home, untouched, for $IdleSeconds s..." -ForegroundColor Cyan
Invoke-Adb shell dumpsys gfxinfo $pkg reset | Out-Null
Start-Sleep -Seconds $IdleSeconds
$idle = Get-Frames
Set-Result "Idle redraw" ($idle.Total -eq 0) "$($idle.Total) frame(s) rendered while idle"
if ($ShowSurfaceUpdates) { Invoke-Adb shell service call SurfaceFlinger 1002 i32 0 | Out-Null }

# 4. jank while using it
Write-Host "Now use the launcher for $UseSeconds s: swipe pages, open/close the drawer, scroll it, open a folder." -ForegroundColor Cyan
Invoke-Adb shell dumpsys gfxinfo $pkg reset | Out-Null
Start-Sleep -Seconds $UseSeconds
$use = Get-Frames
$pctValue = [double]($use.Pct.TrimEnd('%'))
Set-Result "Jank" ($use.Total -gt 0 -and $pctValue -lt 5) "$($use.Jank)/$($use.Total) janky ($($use.Pct)); target < 5%"
$use.Raw | Select-String "percentile|Number Missed Vsync|Number High input latency|Number Slow UI thread|Number Slow bitmap uploads|Number Slow issue draw commands" | ForEach-Object { "  " + $_.Line.Trim() }

Write-Host ""
$results.Values | Format-Table -AutoSize
$failed = @($results.Values | Where-Object Result -eq "FAIL").Count
if ($failed -gt 0) { Write-Host "$failed check(s) failed." -ForegroundColor Red; exit 1 } else { Write-Host "All checks passed." -ForegroundColor Green }
