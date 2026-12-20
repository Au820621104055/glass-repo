<#
.SYNOPSIS
  Glass Home TV toolkit. Run it through tv.cmd in the project folder, e.g.  tv connect 192.168.1.40
  Type  tv help  for every command.
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)] [string] $Command = 'help',
    [Parameter(Position = 1)] [string] $Arg1,
    [Parameter(Position = 2)] [string] $Arg2,
    [string] $Apk,
    [switch] $DisableStock,
    [switch] $Reboot,
    [switch] $DryRun,
    [switch] $Yes,
    [int] $Settle = 120
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$Root         = Split-Path -Parent $PSScriptRoot
$DataDir      = Join-Path $Root 'tv-data'
$DeviceFile   = Join-Path $DataDir 'device.txt'
$UndoLog      = Join-Path $DataDir 'undo-log.csv'
$PlanFile     = Join-Path $DataDir 'plan.csv'
$RulesFile    = Join-Path $PSScriptRoot 'package-rules.csv'
$KeyFile      = Join-Path $DataDir 'adbkey.xml'   # this PC's private ADB key (built-in client)

$LauncherPkg  = 'com.glasshome.launcher'
$LauncherHome = "$LauncherPkg/.HomeActivity"

# Known stock home screens: switched off only by 'tv install -DisableStock', never by 'tv apply'.
$StockLaunchers = @('com.google.android.tvlauncher', 'com.google.android.apps.tv.launcherx', 'com.google.android.leanbacklauncher')

# Built-in fallback "home" activities that must stay.
$FallbackHomes = @('android', 'com.android.settings', 'com.android.tv.settings', 'com.google.android.tungsten.setupwraith')

# Never disabled by these tools, whatever a plan file says.
$NeverDisable = @(
    'android', 'com.android.systemui', 'com.android.settings', 'com.android.tv.settings', 'com.android.shell',
    'com.android.packageinstaller', 'com.google.android.packageinstaller',
    'com.android.permissioncontroller', 'com.google.android.permissioncontroller',
    'com.android.providers.settings', 'com.android.providers.media', 'com.android.providers.downloads',
    'com.android.inputdevices', 'com.android.externalstorage', 'com.android.keychain',
    'com.google.android.gms', 'com.google.android.gsf', 'com.android.vending',
    'com.google.android.tungsten.setupwraith', 'com.google.android.leanback.ime',
    'com.google.android.webview', 'com.android.webview', $LauncherPkg
)

New-Item -ItemType Directory -Force -Path $DataDir | Out-Null

# ----------------------------------------------------------------------------------------
# Output helpers
# ----------------------------------------------------------------------------------------

function Write-Step([string] $Text) { Write-Host "==> $Text" -ForegroundColor Cyan }
function Write-Ok([string] $Text)   { Write-Host "    $Text" -ForegroundColor Green }
function Write-Note([string] $Text) { Write-Host "    $Text" -ForegroundColor Yellow }
function Write-Info([string] $Text) { Write-Host "    $Text" }
function Stop-WithError([string] $Text) {
    Write-Host ''
    Write-Host "ERROR: $Text" -ForegroundColor Red
    exit 1
}

function Confirm-Action([string] $Question) {
    if ($Yes) { return $true }
    $answer = Read-Host "$Question [y/N]"
    return ($answer -match '^\s*(y|yes)\s*$')
}

function ConvertTo-Long([string] $Text) {
    $clean = ($Text -replace '[^\d\-]', '')
    $value = [long]0
    if ([long]::TryParse($clean, [ref] $value)) { return $value }
    return [long]0
}

function ConvertTo-MB([long] $Kb) { return [math]::Round($Kb / 1024.0, 1) }

# ----------------------------------------------------------------------------------------
# adb plumbing
# ----------------------------------------------------------------------------------------

function Find-Adb {
    $candidates = @(
        (Join-Path $PSScriptRoot 'platform-tools\adb.exe')
    )
    if ($env:ANDROID_HOME)     { $candidates += (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') }
    if ($env:ANDROID_SDK_ROOT) { $candidates += (Join-Path $env:ANDROID_SDK_ROOT 'platform-tools\adb.exe') }
    $candidates += (Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

$script:AdbExe = $null
$script:AdbMode = $null
$script:Conn = $null

# 'exe' when adb.exe is available, otherwise 'builtin' (tools\AdbLite.cs, nothing to install).
function Get-AdbMode {
    if (-not $script:AdbMode) {
        $script:AdbExe = Find-Adb
        if ($script:AdbExe) { $script:AdbMode = 'exe' } else { $script:AdbMode = 'builtin' }
    }
    return $script:AdbMode
}

function Get-Adb {
    if ((Get-AdbMode) -ne 'exe') { Stop-WithError 'adb was not found. Run:  tv setup' }
    return $script:AdbExe
}

function Get-InnerMessage($ErrorRecord) {
    $e = $ErrorRecord.Exception
    while ($e.InnerException) { $e = $e.InnerException }
    return $e.Message
}

function Get-BuiltinConnection([switch] $NoExit) {
    if ($script:Conn -and $script:Conn.IsConnected) { return $script:Conn }
    $serial = Get-Serial
    if (-not $serial) { Stop-WithError 'No TV chosen yet. Run:  tv connect <TV-IP-address>' }
    if (-not ('GlassHome.AdbLite' -as [type])) {
        Add-Type -Path (Join-Path $PSScriptRoot 'AdbLite.cs') -ReferencedAssemblies 'System.Numerics'
    }
    if (-not (Test-Path $KeyFile)) {
        [GlassHome.AdbLite]::NewPrivateKeyXml() | Set-Content -Path $KeyFile -Encoding ASCII
    }
    $tvHost = ($serial -split ':')[0]
    $port = 5555
    if ($serial -match ':(\d+)$') { $port = [int]$Matches[1] }
    $conn = [GlassHome.AdbLite]::new((Get-Content $KeyFile -Raw), 'glass-home@pc')
    try {
        $trusted = $conn.Connect($tvHost, $port, 8000)
    } catch {
        $conn.Dispose()
        if ($NoExit) { return $null }
        Stop-WithError "Can't reach the TV at ${serial}: $(Get-InnerMessage $_). Is it on, on the same Wi-Fi, with USB debugging enabled?"
    }
    if (-not $trusted) {
        Write-Note 'Look at the TV now: "Allow USB debugging?" -> tick "Always allow from this computer" -> OK.'
        if (-not $conn.WaitForApproval(180000)) {
            $conn.Dispose()
            Stop-WithError 'The TV did not approve this computer within 3 minutes. Run the command again and accept the prompt.'
        }
        Write-Ok 'This computer is now trusted by the TV.'
    }
    $script:Conn = $conn
    return $conn
}

# The subset of adb commands the toolkit uses, served by the built-in client.
function Invoke-BuiltinAdb([string[]] $AdbArgs) {
    $verb = $AdbArgs[0]
    switch ($verb) {
        'shell' {
            $cmd = ''
            if ($AdbArgs.Count -gt 1) { $cmd = ($AdbArgs[1..($AdbArgs.Count - 1)] -join ' ') }
            $timeout = 180000
            if ($cmd -match 'bg-dexopt-job|compile ') { $timeout = 3600000 }
            $conn = Get-BuiltinConnection
            try {
                $text = $conn.Run("shell:$cmd", $timeout)
            } catch {
                $conn.Dispose(); $script:Conn = $null
                return @("error: $(Get-InnerMessage $_)")
            }
            $lines = @(($text -replace "`r", '') -split "`n")
            if ($lines.Count -gt 0 -and $lines[-1] -eq '') { $lines = @($lines | Select-Object -First ($lines.Count - 1)) }
            return $lines
        }
        'reboot' {
            $conn = Get-BuiltinConnection
            try { $conn.Run('reboot:', 15000) | Out-Null } catch { }
            $conn.Dispose(); $script:Conn = $null
            return @()
        }
        'uninstall' { return @(Invoke-BuiltinAdb -AdbArgs @('shell', "pm uninstall $($AdbArgs[1])")) }
        'install' {
            # Streamed install, as 'adb install' does it: the APK goes to 'cmd package install -S'.
            $bytes = [IO.File]::ReadAllBytes($AdbArgs[-1])
            $conn = Get-BuiltinConnection
            try {
                $raw = $conn.RunWithInput("exec:cmd package install -r -S $($bytes.Length)", $bytes, 600000)
            } catch {
                $conn.Dispose(); $script:Conn = $null
                return @("error: $(Get-InnerMessage $_)")
            }
            return @((([Text.Encoding]::UTF8.GetString($raw)) -replace "`r", '') -split "`n" | Where-Object { $_ })
        }
        'push' {
            $bytes = [IO.File]::ReadAllBytes($AdbArgs[1])
            $target = $AdbArgs[2]
            $conn = Get-BuiltinConnection
            $raw = $conn.RunWithInput("exec:head -c $($bytes.Length) > $target", $bytes, 600000)
            $text = ([Text.Encoding]::UTF8.GetString($raw)).Trim()
            if ($text) { return @($text) }
            return @("pushed $($bytes.Length) bytes to $target")
        }
        default { Stop-WithError "'adb $verb' needs the full adb tool. Run  tv setup  first (downloads adb)." }
    }
}

function Get-Serial {
    if (Test-Path $DeviceFile) {
        $s = (Get-Content $DeviceFile -Raw).Trim()
        if ($s) { return $s }
    }
    return $null
}

# Runs adb and returns its output lines (stdout and stderr) as strings.
function Invoke-Adb {
    param([string[]] $AdbArgs, [switch] $NoDevice)
    if ((Get-AdbMode) -eq 'builtin') { return @(Invoke-BuiltinAdb -AdbArgs $AdbArgs) }
    $adb = Get-Adb
    $all = @()
    if (-not $NoDevice) {
        $serial = Get-Serial
        if ($serial) { $all += @('-s', $serial) }
    }
    $all += $AdbArgs
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & $adb @all 2>&1 | ForEach-Object { "$_" }
    } finally {
        $ErrorActionPreference = $previous
    }
    return @($out)
}

# Runs a command on the TV. Keep commands free of double quotes (Windows PowerShell mangles them).
function Invoke-TvShell([string] $Cmd) {
    return @(Invoke-Adb -AdbArgs @('shell', $Cmd))
}

function Get-DeviceRows {
    $rows = @()
    foreach ($line in (Invoke-Adb -NoDevice -AdbArgs @('devices'))) {
        if ($line -match '^(\S+)\s+(device|unauthorized|offline|authorizing)\s*$') {
            $rows += [pscustomobject]@{ Serial = $Matches[1]; State = $Matches[2] }
        }
    }
    return $rows
}

function Assert-Device {
    if ((Get-AdbMode) -eq 'builtin') { Get-BuiltinConnection | Out-Null; return }
    $serial = Get-Serial
    $rows = @(Get-DeviceRows)
    if ($serial) {
        $row = $rows | Where-Object { $_.Serial -eq $serial } | Select-Object -First 1
        if (-not $row -and $serial -match ':\d+$') {
            Invoke-Adb -NoDevice -AdbArgs @('connect', $serial) | Out-Null
            Start-Sleep -Seconds 1
            $row = @(Get-DeviceRows) | Where-Object { $_.Serial -eq $serial } | Select-Object -First 1
        }
        if (-not $row) { Stop-WithError "The TV ($serial) is not reachable. Is it on and on the same Wi-Fi? Try:  tv connect <TV-IP>" }
    } else {
        if ($rows.Count -eq 0) { Stop-WithError 'No TV connected. Run:  tv connect <TV-IP-address>' }
        if ($rows.Count -gt 1) { Stop-WithError 'More than one device is connected. Choose one with:  tv connect <TV-IP-address>' }
        $row = $rows[0]
    }
    switch ($row.State) {
        'device'       { return }
        'unauthorized' { Stop-WithError 'The TV is asking for permission. On the TV choose "Allow" (tick "Always allow from this computer"), then run the command again.' }
        'authorizing'  { Stop-WithError 'The TV is still authorizing this computer. Accept the prompt on the TV, then run the command again.' }
        default        { Stop-WithError "The TV is $($row.State). Run  tv connect <TV-IP>  again, or restart the TV." }
    }
}

function Get-DeviceProps {
    $props = @{}
    foreach ($line in (Invoke-TvShell 'getprop')) {
        if ($line -match '^\[([^\]]+)\]:\s*\[(.*)\]\s*$') { $props[$Matches[1]] = $Matches[2] }
    }
    return $props
}

# Extracts "package/class" component names from cmd package output.
function Get-Components($Lines) {
    $result = @()
    foreach ($line in $Lines) {
        if ($line -match '^\s*([A-Za-z][\w\.]*)/([\w\.\$]+)\s*$') { $result += "$($Matches[1])/$($Matches[2])" }
    }
    return $result
}

function Get-HomeCandidates {
    return @(Get-Components (Invoke-TvShell 'cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME'))
}

function Get-CurrentHome {
    $components = @(Get-Components (Invoke-TvShell 'cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME'))
    if ($components.Count -gt 0) { return $components[-1] }
    return $null
}

function Get-PackageList([string] $Flags) {
    $lines = Invoke-TvShell ("pm list packages $Flags").Trim()
    return @($lines | Where-Object { $_ -like 'package:*' } | ForEach-Object { $_.Substring(8).Trim() } | Sort-Object -Unique)
}

function Test-PackageInstalled([string] $Pkg) {
    return ((Invoke-TvShell "pm path $Pkg") -join ' ') -match 'package:'
}

function Get-DefaultImePackage {
    $ime = ((Invoke-TvShell 'settings get secure default_input_method') -join '').Trim()
    if ($ime -and $ime -ne 'null') { return ($ime -split '/')[0] }
    return $null
}

function Get-AccessibilityPackages {
    $value = ((Invoke-TvShell 'settings get secure enabled_accessibility_services') -join '').Trim()
    if (-not $value -or $value -eq 'null') { return @() }
    return @($value -split ':' | Where-Object { $_ } | ForEach-Object { ($_ -split '/')[0] } | Sort-Object -Unique)
}

# ----------------------------------------------------------------------------------------
# Parsers for dumpsys output
# ----------------------------------------------------------------------------------------

# Per-process memory from 'dumpsys meminfo'. Uses the "Total PSS by process" section (each
# process's fair share of shared memory); falls back to RSS only if PSS isn't printed.
function Get-ProcessMemory($Lines) {
    $kind = 'RSS'
    foreach ($line in $Lines) { if ($line -match '^\s*Total PSS by process') { $kind = 'PSS'; break } }
    $result = @()
    $inSection = $false
    foreach ($line in $Lines) {
        if (-not $inSection) {
            if ($line -match "^\s*Total $kind by process") { $inSection = $true }
            continue
        }
        if ($line -match '^\s*([\d,]+)\s*K(B)?:\s+(\S+)\s+\(pid\s+(\d+)') {
            $result += [pscustomobject]@{ Process = $Matches[3]; Kb = (ConvertTo-Long $Matches[1]) }
        } elseif ($result.Count -gt 0 -and ($line.Trim() -eq '' -or $line -match '^\s*Total ')) {
            break
        }
    }
    return $result
}

function Get-MemTotals($Lines) {
    $totals = @{}
    foreach ($line in $Lines) {
        if ($line -match '^\s*(Total|Free|Used|Lost) RAM:\s+([\d,]+)\s*K') { $totals[$Matches[1]] = ConvertTo-Long $Matches[2] }
    }
    return $totals
}

function Get-ProcMeminfo($Lines) {
    $values = @{}
    foreach ($line in $Lines) {
        if ($line -match '^(\w+):\s+(\d+)\s*kB') { $values[$Matches[1]] = [long]$Matches[2] }
    }
    return $values
}

function Get-DataPartition($Lines) {
    foreach ($line in $Lines) {
        $t = @(($line.Trim()) -split '\s+')
        if ($t.Count -ge 6 -and ($t[-1] -eq '/data' -or $t[-1] -like '/data/user*') -and $t[1] -match '^\d+$') {
            return [pscustomobject]@{ TotalKb = [long]$t[1]; UsedKb = [long]$t[2]; FreeKb = [long]$t[3] }
        }
    }
    return $null
}

# App / data / cache sizes per package from 'dumpsys diskstats'.
function Get-DiskStats($Lines) {
    $text = ($Lines -join "`n")
    $arrays = @{}
    foreach ($name in @('Package Names', 'App Sizes', 'App Data Sizes', 'Cache Sizes')) {
        $pattern = [regex]::Escape($name) + '\s*:\s*\[([^\]]*)\]'
        $m = [regex]::Match($text, $pattern)
        if ($m.Success) { $arrays[$name] = @($m.Groups[1].Value -split ',' | ForEach-Object { $_.Trim().Trim('"') }) }
        else { $arrays[$name] = @() }
    }
    $map = @{}
    $names = $arrays['Package Names']
    for ($i = 0; $i -lt $names.Count; $i++) {
        $app = 0; $data = 0; $cache = 0
        if ($i -lt $arrays['App Sizes'].Count)      { $app   = ConvertTo-Long $arrays['App Sizes'][$i] }
        if ($i -lt $arrays['App Data Sizes'].Count) { $data  = ConvertTo-Long $arrays['App Data Sizes'][$i] }
        if ($i -lt $arrays['Cache Sizes'].Count)    { $cache = ConvertTo-Long $arrays['Cache Sizes'][$i] }
        if ($names[$i]) { $map[$names[$i]] = [pscustomobject]@{ App = $app; Data = $data; Cache = $cache } }
    }
    return $map
}

function Get-GfxStats($Lines) {
    $s = [ordered]@{ Frames = $null; Janky = $null; JankyPct = $null; P50 = $null; P90 = $null; P95 = $null; P99 = $null }
    foreach ($line in $Lines) {
        if ($null -eq $s.Frames -and $line -match 'Total frames rendered:\s*(\d+)') { $s.Frames = [int]$Matches[1] }
        elseif ($null -eq $s.Janky -and $line -match 'Janky frames:\s*(\d+)\s*\(([\d\.]+)%\)') {
            $s.Janky = [int]$Matches[1]; $s.JankyPct = [double]$Matches[2]
        }
        elseif ($line -match '^\s*(50|90|95|99)th percentile:\s*(\d+)\s*ms') {
            $key = "P$($Matches[1])"
            if ($null -eq $s[$key]) { $s[$key] = [int]$Matches[2] }
        }
    }
    return $s
}

function Get-AppPssKb($Lines) {
    foreach ($line in $Lines) { if ($line -match 'TOTAL PSS:\s*([\d,]+)') { return ConvertTo-Long $Matches[1] } }
    foreach ($line in $Lines) { if ($line -match '^\s*TOTAL\s+([\d,]+)') { return ConvertTo-Long $Matches[1] } }
    return 0
}

# Maps a process name (e.g. com.google.android.gms.persistent or com.foo:remote) to a package.
function Resolve-ProcessPackage([string] $ProcessName, $KnownPackages) {
    $name = ($ProcessName -split ':')[0]
    while ($name) {
        if ($KnownPackages.ContainsKey($name)) { return $name }
        $dot = $name.LastIndexOf('.')
        if ($dot -le 0) { break }
        $name = $name.Substring(0, $dot)
    }
    return $null
}

# ----------------------------------------------------------------------------------------
# Package enable / disable with an undo log
# ----------------------------------------------------------------------------------------

function Add-UndoLog([string] $Pkg, [string] $Action, [string] $Reason, [string] $Result) {
    [pscustomobject]@{
        Time = (Get-Date -Format 's'); Package = $Pkg; Action = $Action; Reason = $Reason; Result = $Result
    } | Export-Csv -Path $UndoLog -Append -NoTypeInformation -Encoding UTF8
}

function Test-PersistentPackage([string] $Pkg) {
    return ((Invoke-TvShell "dumpsys package $Pkg | grep -m1 pkgFlags") -join ' ') -match 'PERSISTENT'
}

# Android 11 still starts PERSISTENT system apps at boot even when they are disabled. For those,
# remove the package for user 0 instead. The APK stays in the system image, and
# 'cmd package install-existing' (used by tv undo) restores it.
function Remove-TvPackageForUser([string] $Pkg, [string] $Reason) {
    if ($DryRun) { Write-Info "[dry run] would remove $Pkg for user 0 (persistent app)"; return $true }
    $out = ((Invoke-TvShell "pm uninstall -k --user 0 $Pkg") -join ' ').Trim()
    $ok = $out -match 'Success'
    if ($ok) { $result = 'ok' } else { $result = $out }
    Add-UndoLog $Pkg 'uninstalled-user' $Reason $result
    if ($ok) { Write-Ok "removed   $Pkg  (persistent app; restorable)" } else { Write-Note "FAILED    $Pkg  ($out)" }
    return $ok
}

function Disable-TvPackage([string] $Pkg, [string] $Reason) {
    if ($DryRun) { Write-Info "[dry run] would disable $Pkg"; return $true }
    $out = ((Invoke-TvShell "pm disable-user --user 0 $Pkg") -join ' ').Trim()
    $ok = $out -match 'new state:\s*disabled'
    if ($ok) { $result = 'ok' } else { $result = $out }
    Add-UndoLog $Pkg 'disabled' $Reason $result
    if ($ok) { Write-Ok "disabled  $Pkg" } else { Write-Note "FAILED    $Pkg  ($out)" }
    if ($ok -and (Test-PersistentPackage $Pkg)) { $ok = Remove-TvPackageForUser $Pkg $Reason }
    return $ok
}

# Finds packages these tools disabled that are PERSISTENT and still installed, and removes them
# for user 0 so they stop starting at boot.
function Invoke-FixPersistent {
    Assert-Device
    if (-not (Test-Path $UndoLog)) { Write-Ok 'Nothing to check.'; return }
    $latest = @{}
    foreach ($r in (Import-Csv $UndoLog)) { $latest[$r.Package] = $r }
    $installed = @{}; foreach ($p in (Get-PackageList '')) { $installed[$p] = $true }
    $found = 0
    foreach ($r in @($latest.Values | Where-Object { $_.Action -eq 'disabled' -and $_.Result -eq 'ok' })) {
        if ($installed.ContainsKey($r.Package) -and (Test-PersistentPackage $r.Package)) {
            $found++
            Remove-TvPackageForUser $r.Package $r.Reason | Out-Null
        }
    }
    if ($found -eq 0) { Write-Ok 'No disabled persistent apps left running.' }
}

function Enable-TvPackage([string] $Pkg, [string] $Reason) {
    $installed = ((Invoke-TvShell "pm list packages $Pkg") -join ' ') -match "package:$([regex]::Escape($Pkg))(\s|$)"
    if (-not $installed) {
        $restore = ((Invoke-TvShell "cmd package install-existing --user 0 $Pkg") -join ' ').Trim()
        Add-UndoLog $Pkg 'install-existing' $Reason $restore
        Write-Info "restored  $Pkg for user 0 ($restore)"
    }
    $out = ((Invoke-TvShell "pm enable --user 0 $Pkg") -join ' ').Trim()
    $ok = $out -match 'new state:\s*enabled'
    if ($ok) { $result = 'ok' } else { $result = $out }
    Add-UndoLog $Pkg 'enabled' $Reason $result
    if ($ok) { Write-Ok "enabled   $Pkg" } else { Write-Note "FAILED    $Pkg  ($out)" }
    return $ok
}

function Set-HomeApp([string] $Pkg, [string] $Component) {
    $a = (Invoke-TvShell "cmd package set-home-activity --user 0 $Component") -join ' '
    $b = (Invoke-TvShell "cmd role add-role-holder --user 0 android.app.role.HOME $Pkg") -join ' '
    if ($a.Trim()) { Write-Info "set-home-activity: $($a.Trim())" }
    if ($b.Trim()) { Write-Info "role: $($b.Trim())" }
}

# ----------------------------------------------------------------------------------------
# Commands
# ----------------------------------------------------------------------------------------

function Show-Help {
    @'
Glass Home TV toolkit

  Setup
    tv setup                      Download adb (Android platform-tools) into tools\platform-tools
    tv build                      Build the launcher APK without Android Studio (downloads a JDK,
                                  the Android SDK and Gradle into .toolchain\, asks you to accept
                                  Google's SDK licence)
    tv connect <TV-IP>            Connect to the TV over Wi-Fi and show its details
    tv info                       TV model, RAM, storage, and which app is the home screen
    tv shell "<command>"          Run a command on the TV (several: separate with  ;; )
    tv screenshot [file.png]      Save what the TV is showing (default: tv-data\screens\)

  Phase 1 - Glass launcher
    tv install                    Install Glass Home, pre-compile it, make it the home screen
    tv install -DisableStock      ...and switch off the stock home screen (reversible)
    tv restore-home               Turn the stock home screen back on and make it the default
    tv restore-home uninstall     ...and uninstall Glass Home
    tv wallpaper <photo.jpg>      Use your own photo as the (pre-blurred) wallpaper
    tv buttons [on|off]           Remote button mapping service (then: Settings > Remote buttons)

  Phase 2 - Background clean-up
    tv inventory                  Collect every package with its RAM and storage use, pre-sort it
                                  into SAFE / RISKY / KEEP / REVIEW -> tv-data\plan.csv + inventory.md
    tv apply [-DryRun]            Disable the rows marked DISABLE in tv-data\plan.csv (logged)
    tv fix-persistent             Remove (for user 0) disabled PERSISTENT apps that Android still starts
    tv undo [package]             Re-enable everything the tools disabled (or one package)
    tv tune                       Faster animations (0.5x) + clear app caches   (tv tune revert)
    tv tune dexopt                Re-optimize all apps now (5-15 min; speeds up app start)

  Phase 3 - Measure
    tv measure <label> [-Reboot]  Snapshot RAM / storage / processes, e.g.  tv measure before -Reboot
    tv compare <label1> <label2>  Before/after table, e.g.  tv compare before after
    tv bench [package]            Smoothness test: drive the home screen with the remote and report
                                  janky frames (default: Glass Home)

  Options: -Yes (don't ask), -DryRun, -Apk <file>, -Settle <seconds after reboot, default 120>
'@ | Write-Host
}

function Invoke-Setup {
    $dest = Join-Path $PSScriptRoot 'platform-tools'
    if (Test-Path (Join-Path $dest 'adb.exe')) { Write-Ok "adb is already installed: $dest"; return }
    Write-Step 'Downloading Android SDK Platform-Tools (adb) from Google'
    Write-Info 'By downloading you accept the Platform-Tools terms:'
    Write-Info 'https://developer.android.com/studio/releases/platform-tools'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    $zip = Join-Path $env:TEMP ("platform-tools-{0}.zip" -f [guid]::NewGuid())
    Invoke-WebRequest -Uri 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip -UseBasicParsing
    Expand-Archive -Path $zip -DestinationPath $PSScriptRoot -Force
    Remove-Item $zip -Force
    Write-Ok "adb installed: $dest"
    Write-Info 'Next:  tv connect <TV-IP-address>'
}

function Invoke-Connect([string] $Ip) {
    if (-not $Ip) {
        Stop-WithError 'Usage: tv connect <TV-IP-address>   (on the TV: Settings > Network & Internet > your Wi-Fi network > IP address)'
    }
    if ($Ip -notmatch ':\d+$') { $Ip = "${Ip}:5555" }
    Write-Step "Connecting to $Ip"
    if ((Get-AdbMode) -eq 'builtin') {
        Write-Info 'Using the built-in ADB client (nothing is installed on this PC).'
        Set-Content -Path $DeviceFile -Value $Ip -Encoding ASCII
        if ($script:Conn) { $script:Conn.Dispose(); $script:Conn = $null }
        Get-BuiltinConnection | Out-Null
        Write-Ok 'Connected.'
        Invoke-Info
        return
    }
    $out = @(Invoke-Adb -NoDevice -AdbArgs @('connect', $Ip))
    $out | ForEach-Object { Write-Info $_ }
    if (($out -join ' ') -notmatch 'connected to') {
        Write-Note 'Checklist on the TV:'
        Write-Note '  1. Settings > Device Preferences > About > click "Build" 7 times (enables Developer options)'
        Write-Note '  2. Settings > Device Preferences > Developer options > turn on "USB debugging"'
        Write-Note '     (and "Network debugging" / "ADB over network" if your TV lists it)'
        Write-Note '  3. TV and this PC must be on the same network'
        Stop-WithError "Could not connect to $Ip."
    }
    Set-Content -Path $DeviceFile -Value $Ip -Encoding ASCII
    $asked = $false
    for ($i = 0; $i -lt 40; $i++) {
        $row = @(Get-DeviceRows) | Where-Object { $_.Serial -eq $Ip } | Select-Object -First 1
        if ($row -and $row.State -eq 'device') { break }
        if (-not $asked) {
            Write-Note 'Look at the TV: choose "Allow" and tick "Always allow from this computer".'
            $asked = $true
        }
        Start-Sleep -Seconds 2
    }
    Assert-Device
    Write-Ok 'Connected.'
    Invoke-Info
}

function Invoke-Info {
    Assert-Device
    $p = Get-DeviceProps
    $mem = Get-ProcMeminfo (Invoke-TvShell 'cat /proc/meminfo')
    $data = Get-DataPartition (Invoke-TvShell 'df -k /data')
    $size = ((Invoke-TvShell 'wm size') -join ' ').Trim()
    $dens = ((Invoke-TvShell 'wm density') -join ' ').Trim()

    Write-Step 'TV'
    Write-Info ("Model:      {0} {1}" -f $p['ro.product.manufacturer'], $p['ro.product.model'])
    Write-Info ("Android:    {0} (SDK {1})" -f $p['ro.build.version.release'], $p['ro.build.version.sdk'])
    Write-Info ("CPU / ABI:  {0}  {1}" -f $p['ro.board.platform'], $p['ro.product.cpu.abilist'])
    Write-Info ("Screen:     {0} | {1}" -f $size, $dens)
    if ($mem.ContainsKey('MemTotal')) {
        Write-Info ("RAM:        {0} MB total, {1} MB available now" -f (ConvertTo-MB $mem['MemTotal']), (ConvertTo-MB $mem['MemAvailable']))
    }
    if ($data) {
        Write-Info ("Storage:    {0} MB used of {1} MB, {2} MB free" -f (ConvertTo-MB $data.UsedKb), (ConvertTo-MB $data.TotalKb), (ConvertTo-MB $data.FreeKb))
    }

    Write-Step 'Home screen check'
    $current = Get-CurrentHome
    $candidates = Get-HomeCandidates
    Write-Info "Apps that can be the home screen:"
    foreach ($c in $candidates) { Write-Info "  - $c" }
    if (-not $current) {
        Write-Note 'Could not read the current home screen.'
    } elseif ($current -match 'ResolverActivity') {
        Write-Info 'Default: none chosen (the TV would ask). tv install sets Glass Home as the default.'
    } else {
        Write-Info "Default: $current"
    }
}

function Resolve-ApkPath {
    if ($Apk) {
        if (-not (Test-Path $Apk)) { Stop-WithError "APK not found: $Apk" }
        return (Resolve-Path $Apk).Path
    }
    # A GitHub build downloaded as GlassHome-apk*.zip (Downloads or dist): unpack it into dist.
    $dist = Join-Path $Root 'dist'
    $zip = @(Get-ChildItem -Path (Join-Path $env:USERPROFILE 'Downloads'), $dist -Filter 'GlassHome-apk*.zip' -File -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1)
    if ($zip.Count -gt 0) {
        $existing = Join-Path $dist 'GlassHome.apk'
        if (-not (Test-Path $existing) -or (Get-Item $existing).LastWriteTime -lt $zip[0].LastWriteTime) {
            Write-Step "Unpacking $($zip[0].FullName)"
            $tmp = Join-Path $dist 'unzip-tmp'
            Expand-Archive -Path $zip[0].FullName -DestinationPath $tmp -Force
            $apkFile = Get-ChildItem $tmp -Filter '*.apk' -Recurse | Select-Object -First 1
            if ($apkFile) { Copy-Item $apkFile.FullName $existing -Force }
            Remove-Item $tmp -Recurse -Force
        }
    }
    $candidates = @(
        (Join-Path $dist 'GlassHome.apk'),
        (Join-Path $Root 'launcher\app\build\outputs\apk\release\app-release.apk')
    )
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    $anyApk = Get-ChildItem $dist -Filter '*.apk' -File -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($anyApk) { return $anyApk.FullName }
    $debugApk = Join-Path $Root 'launcher\app\build\outputs\apk\debug\app-debug.apk'
    if (Test-Path $debugApk) {
        Write-Note 'Only a DEBUG build was found. Debug Compose builds are much slower; build the release APK for real use.'
        return $debugApk
    }
    Stop-WithError 'No APK found. Download "GlassHome-apk" from your GitHub repository''s Actions tab into Downloads (or dist), then run  tv install  again.'
}

function Invoke-Install {
    Assert-Device
    $apkPath = Resolve-ApkPath
    Write-Step "Installing $apkPath"
    $out = @(Invoke-Adb -AdbArgs @('install', '-r', $apkPath))
    if (($out -join "`n") -notmatch 'Success') {
        $out | ForEach-Object { Write-Info $_ }
        Stop-WithError 'Install failed.'
    }
    Write-Ok 'Installed.'

    Write-Step 'Pre-compiling Glass Home (ahead-of-time) so it never stutters on first use'
    $compile = ((Invoke-TvShell "cmd package compile -m speed -f $LauncherPkg") -join ' ').Trim()
    if ($compile) { Write-Info $compile }
    # Lets the background picker show your photos, and the network pill show the Wi-Fi name
    # (Android only reveals it to apps with location access), without permission pop-ups.
    Invoke-TvShell "pm grant $LauncherPkg android.permission.READ_EXTERNAL_STORAGE" | Out-Null
    Invoke-TvShell "pm grant $LauncherPkg android.permission.ACCESS_FINE_LOCATION" | Out-Null
    Invoke-TvShell "pm grant $LauncherPkg android.permission.ACCESS_COARSE_LOCATION" | Out-Null
    # Usage access: lets Clean up show how much app cache there is.
    Invoke-TvShell "appops set $LauncherPkg GET_USAGE_STATS allow" | Out-Null

    Write-Step 'Making Glass Home the default home screen'
    Set-HomeApp $LauncherPkg $LauncherHome
    # Only bring Glass Home to the front if a home screen is showing: never interrupt an app.
    $resumed = ((Invoke-TvShell 'dumpsys activity activities | grep -m1 mResumedActivity') -join ' ')
    $onHome = ($resumed -match [regex]::Escape($LauncherPkg)) -or (@($StockLaunchers | Where-Object { $resumed -match [regex]::Escape($_) }).Count -gt 0)
    if ($onHome) {
        Invoke-TvShell "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $LauncherHome" | Out-Null
    } else {
        Write-Note 'An app is open on the TV, so Glass Home was updated quietly in the background.'
    }
    # TCL shows its first-time "Environment: Home / Shop" screen if the home app restarts at
    # the wrong moment. If it appeared, put Glass Home back on top (that dismisses it).
    Start-Sleep -Seconds 2
    $front = ((Invoke-TvShell 'dumpsys activity activities | grep -m1 mResumedActivity') -join ' ')
    if ($front -match 'com\.tcl\.initsetup') {
        Invoke-TvShell "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $LauncherHome" | Out-Null
        Write-Note 'TCL setup screen appeared after the update and was dismissed (Glass Home is back).'
    }

    if ($DisableStock) {
        Disable-StockLaunchers
    } else {
        $current = Get-CurrentHome
        if ($current -like "$LauncherPkg/*") {
            Write-Ok 'Glass Home is the default home screen. Press Home on the remote to check.'
        } else {
            Write-Note "The TV still prefers: $current"
            Write-Note 'Press Home on the remote. If the stock screen comes back, run:  tv install -DisableStock'
        }
        Write-Info 'Compare smoothness with the stock launcher now, before you turn it off:'
        Write-Info '  tv bench                 (Glass Home)'
        Write-Info '  tv bench <stock package> (e.g. com.google.android.tvlauncher)'
    }
}

function Disable-StockLaunchers {
    Write-Step 'Switching off the stock home screen'
    $candidates = Get-HomeCandidates
    if (-not ($candidates | Where-Object { $_ -like "$LauncherPkg/*" })) {
        Stop-WithError 'Glass Home is not installed as a home screen; refusing to switch off the stock one.'
    }
    $others = @($candidates | ForEach-Object { ($_ -split '/')[0] } | Where-Object { $_ -ne $LauncherPkg } | Sort-Object -Unique)
    $targets = @($others | Where-Object { $StockLaunchers -contains $_ })
    $unknown = @($others | Where-Object { ($StockLaunchers -notcontains $_) -and ($FallbackHomes -notcontains $_) })
    if ($unknown.Count -gt 0) {
        Write-Note ('Other home-screen apps found (left alone - ask Claude before touching them): ' + ($unknown -join ', '))
    }
    if ($targets.Count -eq 0) {
        Write-Note 'No known stock launcher is enabled. Nothing to switch off.'
    } else {
        Write-Info ('Will disable (reversible with  tv restore-home): ' + ($targets -join ', '))
        if (-not (Confirm-Action 'Continue?')) { Write-Info 'Cancelled.'; return }
        foreach ($t in $targets) {
            # Remove its Play Store updates first (frees storage); then switch it off.
            $upd = ((Invoke-TvShell "cmd package uninstall-system-updates $t") -join ' ').Trim()
            if ($upd -match 'Success') {
                Add-UndoLog $t 'uninstalled-updates' 'free storage (Play Store re-installs updates after restore)' 'ok'
                Write-Ok "removed updates of $t (storage freed)"
            }
            Disable-TvPackage $t 'stock home screen replaced by Glass Home' | Out-Null
        }
    }
    Set-HomeApp $LauncherPkg $LauncherHome
    Invoke-TvShell 'input keyevent KEYCODE_HOME' | Out-Null
    $current = Get-CurrentHome
    if ($current -like "$LauncherPkg/*") { Write-Ok 'Glass Home is now the home screen.' }
    else { Write-Note "Home still resolves to: $current  - send this to Claude." }
}

function Invoke-RestoreHome([string] $Mode) {
    Assert-Device
    Write-Step 'Turning the stock home screen back on'
    $disabled = Get-PackageList '-d'
    foreach ($p in $StockLaunchers) {
        if ($disabled -contains $p) { Enable-TvPackage $p 'restore-home' | Out-Null }
    }
    $stock = Get-HomeCandidates | Where-Object { $StockLaunchers -contains (($_ -split '/')[0]) } | Select-Object -First 1
    if ($stock) {
        Set-HomeApp (($stock -split '/')[0]) $stock
        Write-Ok "Default home screen: $stock"
    } else {
        Write-Note 'No stock launcher found among the home-screen apps.'
    }
    if ($Mode -eq 'uninstall') {
        Write-Step 'Uninstalling Glass Home'
        (Invoke-Adb -AdbArgs @('uninstall', $LauncherPkg)) | ForEach-Object { Write-Info $_ }
    }
    Invoke-TvShell 'input keyevent KEYCODE_HOME' | Out-Null
}

function Invoke-Wallpaper([string] $File) {
    if (-not $File -or -not (Test-Path $File)) { Stop-WithError 'Usage: tv wallpaper <photo.jpg | .png | .webp>   (a landscape photo looks best)' }
    Assert-Device
    $ext = [IO.Path]::GetExtension($File).ToLowerInvariant()
    if (@('.jpg', '.jpeg', '.png', '.webp') -notcontains $ext) { Stop-WithError 'Use a .jpg, .png or .webp photo.' }
    if ($ext -eq '.jpeg') { $ext = '.jpg' }
    # Keep the photo's own (simplified) name, so several photos can live side by side.
    $base = ([IO.Path]::GetFileNameWithoutExtension($File)).ToLowerInvariant() -replace '[^a-z0-9]+', '-'
    $base = $base.Trim('-')
    if (-not $base) { $base = 'photo' }
    # Open Glass Home once so its folder exists, then drop the photo into it.
    Invoke-TvShell "am start -n $LauncherHome" | Out-Null
    Start-Sleep -Seconds 2
    $dir = "/sdcard/Android/data/$LauncherPkg/files"
    Invoke-TvShell "mkdir -p $dir" | Out-Null
    Write-Step 'Sending the photo to the TV'
    (Invoke-Adb -AdbArgs @('push', (Resolve-Path $File).Path, "$dir/$base$ext")) | ForEach-Object { Write-Info $_ }
    Invoke-TvShell "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $LauncherHome" | Out-Null
    Write-Ok 'Done. Glass Home blurs it once and selects it. Change it any time: sidebar > Wallpaper.'
}

# Turns Glass Home's remote-button service (Settings > Remote buttons) on or off.
function Invoke-Buttons([string] $Mode) {
    Assert-Device
    $component = "$LauncherPkg/com.glasshome.launcher.keys.ButtonMapperService"
    $short = "$LauncherPkg/.keys.ButtonMapperService"
    $current = ((Invoke-TvShell 'settings get secure enabled_accessibility_services') -join '').Trim()
    $list = @()
    if ($current -and $current -ne 'null') { $list = @($current -split ':' | Where-Object { $_ }) }
    $list = @($list | Where-Object { $_ -ne $component -and $_ -ne $short })
    if ($Mode -ne 'off') { $list += $component }
    $value = $list -join ':'
    if ($value) {
        Invoke-TvShell "settings put secure enabled_accessibility_services $value" | Out-Null
        Invoke-TvShell 'settings put secure accessibility_enabled 1' | Out-Null
    } else {
        Invoke-TvShell 'settings delete secure enabled_accessibility_services' | Out-Null
        Invoke-TvShell 'settings put secure accessibility_enabled 0' | Out-Null
    }
    if ($Mode -eq 'off') { Write-Ok 'Remote button mapping is off.' }
    else { Write-Ok 'Remote button mapping is on. Map buttons in Glass Home: Settings > Remote buttons.' }
}

function Invoke-Screenshot([string] $OutFile) {
    Assert-Device
    $dir = Join-Path $DataDir 'screens'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    if (-not $OutFile) { $OutFile = Join-Path $dir ("tv-{0}.png" -f (Get-Date -Format 'yyyyMMdd-HHmmss')) }
    if ((Get-AdbMode) -eq 'builtin') {
        $bytes = (Get-BuiltinConnection).RunBytes('exec:screencap -p', 60000)
        # MediaTek TVs print driver messages before the image: skip to the PNG signature.
        $start = -1
        for ($i = 0; $i -lt [Math]::Min($bytes.Length - 8, 8192); $i++) {
            if ($bytes[$i] -eq 0x89 -and $bytes[$i + 1] -eq 0x50 -and $bytes[$i + 2] -eq 0x4E -and $bytes[$i + 3] -eq 0x47) { $start = $i; break }
        }
        if ($start -lt 0) { Stop-WithError ('No image came back: ' + [Text.Encoding]::ASCII.GetString($bytes, 0, [Math]::Min($bytes.Length, 300))) }
        $png = New-Object byte[] ($bytes.Length - $start)
        [Array]::Copy($bytes, $start, $png, 0, $png.Length)
        [IO.File]::WriteAllBytes($OutFile, $png)
    } else {
        $serial = Get-Serial
        $target = ''
        if ($serial) { $target = "-s $serial" }
        cmd /c "`"$(Get-Adb)`" $target exec-out screencap -p > `"$OutFile`""
    }
    Write-Ok ("Screenshot: {0} ({1} KB)" -f $OutFile, [math]::Round((Get-Item $OutFile).Length / 1KB))
}

# ---- Phase 2 ---------------------------------------------------------------------------

function Import-Rules {
    $exact = @{}
    $wild = @()
    foreach ($r in (Import-Csv $RulesFile)) {
        if (-not $r.Pattern -or $r.Pattern.StartsWith('#')) { continue }
        if ($r.Pattern.Contains('*')) { $wild += $r } else { $exact[$r.Pattern] = $r }
    }
    return @{ Exact = $exact; Wild = $wild }
}

function Get-Rule($Rules, [string] $Pkg) {
    if ($Rules.Exact.ContainsKey($Pkg)) { return $Rules.Exact[$Pkg] }
    foreach ($r in $Rules.Wild) { if ($Pkg -like $r.Pattern) { return $r } }
    return [pscustomobject]@{ Pattern = ''; Verdict = 'REVIEW'; Reason = 'Not in the rule list - ask Claude to review it' }
}

function Invoke-Inventory {
    Assert-Device
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $rawDir = Join-Path $DataDir "inventory-$stamp"
    New-Item -ItemType Directory -Force -Path $rawDir | Out-Null

    Write-Step 'Reading the package lists'
    $all = Get-PackageList ''
    $system = @{}; foreach ($p in (Get-PackageList '-s')) { $system[$p] = $true }
    $disabled = @{}; foreach ($p in (Get-PackageList '-d')) { $disabled[$p] = $true }
    $known = @{}; foreach ($p in $all) { $known[$p] = $true }
    $paths = @{}
    foreach ($line in (Invoke-TvShell 'pm list packages -f')) {
        if ($line -match '^package:(.+\.apk)=([\w\.]+)\s*$') { $paths[$Matches[2]] = $Matches[1] }
    }
    $visible = @{}
    foreach ($cat in @('android.intent.category.LEANBACK_LAUNCHER', 'android.intent.category.LAUNCHER')) {
        foreach ($c in (Get-Components (Invoke-TvShell "cmd package query-activities --brief -a android.intent.action.MAIN -c $cat"))) {
            $visible[($c -split '/')[0]] = $true
        }
    }
    $homePkgs = @{}; foreach ($c in (Get-HomeCandidates)) { $homePkgs[($c -split '/')[0]] = $true }
    $imePkg = Get-DefaultImePackage
    $a11y = Get-AccessibilityPackages

    Write-Step 'Measuring memory (dumpsys meminfo)'
    $memRaw = Invoke-TvShell 'dumpsys meminfo'
    $memRaw | Set-Content (Join-Path $rawDir 'meminfo.txt') -Encoding UTF8
    $ramByPkg = @{}
    $unattributed = @()
    foreach ($proc in (Get-ProcessMemory $memRaw)) {
        $pkg = Resolve-ProcessPackage $proc.Process $known
        if ($pkg) { $ramByPkg[$pkg] = [long]$ramByPkg[$pkg] + $proc.Kb } else { $unattributed += $proc }
    }

    Write-Step 'Reading app sizes (dumpsys diskstats)'
    $diskRaw = Invoke-TvShell 'dumpsys diskstats'
    $diskRaw | Set-Content (Join-Path $rawDir 'diskstats.txt') -Encoding UTF8
    $sizes = Get-DiskStats $diskRaw

    $props = Get-DeviceProps
    $procMem = Get-ProcMeminfo (Invoke-TvShell 'cat /proc/meminfo')
    $data = Get-DataPartition (Invoke-TvShell 'df -k /data')

    Write-Step 'Sorting packages (tools\package-rules.csv)'
    $rules = Import-Rules
    $rows = foreach ($p in $all) {
        $rule = Get-Rule $rules $p
        $verdict = $rule.Verdict
        $reason = $rule.Reason
        if (-not $rule.Pattern -and -not $system.ContainsKey($p)) {
            $verdict = 'SAFE'; $reason = 'App you installed - remove it only if you no longer use it'
        }
        if ($p -eq $imePkg) { $verdict = 'KEEP'; $reason = 'Your active keyboard' }
        elseif ($a11y -contains $p) { $verdict = 'KEEP'; $reason = 'Active accessibility service' }
        elseif ($homePkgs.ContainsKey($p) -and $verdict -eq 'SAFE') { $verdict = 'RISKY'; $reason = "Can act as a home screen. $reason" }
        $isVisible = $visible.ContainsKey($p)
        $isDisabled = $disabled.ContainsKey($p)
        $sizeMb = 0.0
        if ($sizes.ContainsKey($p)) {
            $s = $sizes[$p]
            $sizeMb = [math]::Round(($s.App + $s.Data + $s.Cache) / 1MB, 1)
        }
        $action = ''
        # Pre-select only background components that are SAFE. Apps with an icon are your call.
        if ($verdict -eq 'SAFE' -and -not $isVisible -and -not $isDisabled) { $action = 'DISABLE' }
        $kind = 'user'
        if ($system.ContainsKey($p)) { $kind = 'system' }
        $visibleText = 'no'
        if ($isVisible) { $visibleText = 'yes' }
        $stateText = 'enabled'
        if ($isDisabled) { $stateText = 'disabled' }
        [pscustomobject]@{
            Package = $p
            Verdict = $verdict
            Action  = $action
            RamMB   = (ConvertTo-MB ([long]$ramByPkg[$p]))
            SizeMB  = $sizeMb
            Kind    = $kind
            HasIcon = $visibleText
            State   = $stateText
            Path    = $paths[$p]
            Reason  = $reason
        }
    }
    $order = @{ 'REVIEW' = 0; 'SAFE' = 1; 'RISKY' = 2; 'KEEP' = 3 }
    $rows = @($rows | Sort-Object @{ Expression = { $order[$_.Verdict] } }, @{ Expression = { $_.RamMB }; Descending = $true }, Package)

    if (Test-Path $PlanFile) {
        $backup = Join-Path $DataDir "plan-$stamp.bak.csv"
        Move-Item $PlanFile $backup -Force
        Write-Info "Previous plan saved as $backup"
    }
    $rows | Export-Csv -Path $PlanFile -NoTypeInformation -Encoding UTF8

    # Report for Claude.
    $md = New-Object System.Text.StringBuilder
    [void]$md.AppendLine("# TV package inventory ($(Get-Date -Format 'yyyy-MM-dd HH:mm'))")
    [void]$md.AppendLine('')
    [void]$md.AppendLine("- TV: $($props['ro.product.manufacturer']) $($props['ro.product.model']), Android $($props['ro.build.version.release']), platform $($props['ro.board.platform']), ABI $($props['ro.product.cpu.abilist'])")
    if ($procMem.ContainsKey('MemTotal')) {
        [void]$md.AppendLine("- RAM: $(ConvertTo-MB $procMem['MemTotal']) MB total, $(ConvertTo-MB $procMem['MemAvailable']) MB available")
    }
    if ($data) { [void]$md.AppendLine("- Storage /data: $(ConvertTo-MB $data.UsedKb) MB used, $(ConvertTo-MB $data.FreeKb) MB free") }
    [void]$md.AppendLine("- Packages: $($rows.Count) ($(@($rows | Where-Object { $_.State -eq 'disabled' }).Count) already disabled). Keyboard: $imePkg")
    [void]$md.AppendLine('')
    [void]$md.AppendLine('Ask Claude: "Review tv-data/plan.csv. Classify every REVIEW row as SAFE, RISKY or KEEP, and fill in Action."')
    [void]$md.AppendLine('')
    [void]$md.AppendLine('## Top 25 RAM users')
    [void]$md.AppendLine('| Package | RAM MB | Verdict | Reason |')
    [void]$md.AppendLine('|---|---:|---|---|')
    foreach ($r in ($rows | Where-Object { $_.RamMB -gt 0 } | Sort-Object RamMB -Descending | Select-Object -First 25)) {
        [void]$md.AppendLine("| $($r.Package) | $($r.RamMB) | $($r.Verdict) | $($r.Reason) |")
    }
    if ($unattributed.Count -gt 0) {
        [void]$md.AppendLine('')
        [void]$md.AppendLine('Processes not matched to a package: ' + (($unattributed | Sort-Object Kb -Descending | Select-Object -First 12 | ForEach-Object { "$($_.Process) $(ConvertTo-MB $_.Kb) MB" }) -join '; '))
    }
    foreach ($v in @('REVIEW', 'SAFE', 'RISKY')) {
        $subset = @($rows | Where-Object { $_.Verdict -eq $v })
        [void]$md.AppendLine('')
        [void]$md.AppendLine("## $v ($($subset.Count))")
        [void]$md.AppendLine('| Package | Action | RAM MB | Size MB | Kind | Icon | State | Path |')
        [void]$md.AppendLine('|---|---|---:|---:|---|---|---|---|')
        foreach ($r in $subset) {
            [void]$md.AppendLine("| $($r.Package) | $($r.Action) | $($r.RamMB) | $($r.SizeMB) | $($r.Kind) | $($r.HasIcon) | $($r.State) | $($r.Path) |")
        }
    }
    [void]$md.AppendLine('')
    [void]$md.AppendLine("KEEP: $(@($rows | Where-Object { $_.Verdict -eq 'KEEP' }).Count) packages (core system - not listed).")
    $reportPath = Join-Path $DataDir 'inventory.md'
    $md.ToString() | Set-Content $reportPath -Encoding UTF8
    Copy-Item $reportPath (Join-Path $rawDir 'inventory.md')

    Write-Step 'Summary'
    foreach ($v in @('REVIEW', 'SAFE', 'RISKY', 'KEEP')) {
        $subset = @($rows | Where-Object { $_.Verdict -eq $v })
        $ram = ($subset | Measure-Object RamMB -Sum).Sum
        Write-Info ("{0,-7} {1,4} packages   {2,7} MB RAM in use" -f $v, $subset.Count, [math]::Round([double]$ram, 1))
    }
    $pre = @($rows | Where-Object { $_.Action -eq 'DISABLE' })
    Write-Info ''
    Write-Info "$($pre.Count) background packages are pre-marked DISABLE in the plan."
    Write-Info "Plan:   $PlanFile"
    Write-Info "Report: $reportPath"
    Write-Info ''
    Write-Info 'Next: ask Claude to review the REVIEW rows, check Action in plan.csv, then run  tv apply -DryRun'
}

function Invoke-Apply([string] $PlanPath) {
    Assert-Device
    if (-not $PlanPath) { $PlanPath = $PlanFile }
    if (-not (Test-Path $PlanPath)) { Stop-WithError 'No plan found. Run  tv inventory  first.' }
    $marked = @(Import-Csv $PlanPath | Where-Object { $_.Action -match '^\s*disable\s*$' })
    if ($marked.Count -eq 0) { Write-Ok 'Nothing is marked DISABLE in the plan.'; return }

    $imePkg = Get-DefaultImePackage
    $current = Get-CurrentHome
    $homePkg = $null
    if ($current) { $homePkg = ($current -split '/')[0] }
    $disabledNow = @{}; foreach ($p in (Get-PackageList '-d')) { $disabledNow[$p] = $true }

    $todo = @()
    foreach ($row in $marked) {
        $p = $row.Package.Trim()
        $skip = $null
        if ($NeverDisable -contains $p) { $skip = 'protected core package' }
        elseif ($p -eq $imePkg) { $skip = 'your active keyboard' }
        elseif ($row.Verdict -eq 'KEEP') { $skip = 'marked KEEP - change Verdict if you are sure' }
        elseif (($StockLaunchers -contains $p) -or ($p -eq $homePkg)) { $skip = 'home screen - use  tv install -DisableStock' }
        elseif ($disabledNow.ContainsKey($p)) { $skip = 'already disabled' }
        if ($skip) { Write-Note "skip  $p  ($skip)"; continue }
        $todo += $row
    }
    if ($todo.Count -eq 0) { Write-Ok 'Nothing left to do.'; return }

    Write-Step "Will disable $($todo.Count) packages (reversible with  tv undo)"
    foreach ($r in $todo) { Write-Info ("{0,-6} {1,6} MB  {2}" -f $r.Verdict, $r.RamMB, $r.Package) }
    $risky = @($todo | Where-Object { $_.Verdict -ne 'SAFE' })
    if ($risky.Count -gt 0) {
        Write-Note ("$($risky.Count) of them are not marked SAFE: " + (($risky | ForEach-Object { $_.Package }) -join ', '))
    }
    if (-not $DryRun -and -not (Confirm-Action 'Disable these now?')) { Write-Info 'Cancelled.'; return }

    # Ambient Mode (backdrop) is usually the screensaver: switch to the basic one first.
    $backdrop = 'com.google.android.backdrop'
    if ($todo | Where-Object { $_.Package -eq $backdrop }) {
        $saver = ((Invoke-TvShell 'settings get secure screensaver_components') -join '').Trim()
        if ($saver -like "$backdrop/*") {
            $basic = 'com.android.dreams.basic/com.android.dreams.basic.Colors'
            if ($DryRun) { Write-Info "[dry run] would switch the screensaver to $basic" }
            else {
                Invoke-TvShell "settings put secure screensaver_components $basic" | Out-Null
                Add-UndoLog 'setting:secure/screensaver_components' 'set' $saver 'ok'
                Write-Ok "screensaver -> basic colours (was Ambient Mode)"
            }
        }
    }

    $ok = 0
    foreach ($r in $todo) { if (Disable-TvPackage $r.Package $r.Reason) { $ok++ } }
    if ($DryRun) { Write-Ok 'Dry run only: nothing was changed.'; return }
    Write-Ok "$ok of $($todo.Count) disabled. Log: $UndoLog"
    Write-Info 'Use the TV for a while (YouTube, voice, casting, inputs). If anything is missing:  tv undo <package>'
    Write-Info 'Then measure:  tv measure after -Reboot   and   tv compare before after'
}

# Disables one package with the same protections as 'tv apply' (logged; 'tv undo <pkg>' reverts).
function Invoke-DisableOne([string] $Pkg) {
    if (-not $Pkg) { Stop-WithError 'Usage: tv disable <package>' }
    Assert-Device
    $imePkg = Get-DefaultImePackage
    $current = Get-CurrentHome
    $homePkg = $null
    if ($current) { $homePkg = ($current -split '/')[0] }
    if ($NeverDisable -contains $Pkg) { Stop-WithError "$Pkg is a protected core package." }
    if ($Pkg -eq $imePkg) { Stop-WithError "$Pkg is your active keyboard." }
    if ($Pkg -eq $homePkg) { Stop-WithError "$Pkg is the current home screen." }
    if (-not (Test-PackageInstalled $Pkg)) { Stop-WithError "$Pkg is not installed." }
    Disable-TvPackage $Pkg 'disabled on request (tv disable)' | Out-Null
}

function Invoke-Undo([string] $Pkg) {
    Assert-Device
    if ($Pkg) {
        $targets = @($Pkg)
    } else {
        if (-not (Test-Path $UndoLog)) { Write-Ok 'Nothing to undo.'; return }
        $latest = @{}
        foreach ($r in (Import-Csv $UndoLog)) { $latest[$r.Package] = $r }
        $targets = @($latest.Values | Where-Object { ($_.Action -eq 'disabled' -or $_.Action -eq 'uninstalled-user') -and $_.Result -eq 'ok' } | ForEach-Object { $_.Package })
        # Settings the tools changed (stored as 'setting:<namespace>/<key>', old value in Reason).
        foreach ($s in @($latest.Values | Where-Object { $_.Package -like 'setting:*' -and $_.Action -eq 'set' })) {
            $parts = $s.Package.Substring(8) -split '/', 2
            if ($s.Reason -and $s.Reason -ne 'null') { Invoke-TvShell "settings put $($parts[0]) $($parts[1]) $($s.Reason)" | Out-Null }
            else { Invoke-TvShell "settings delete $($parts[0]) $($parts[1])" | Out-Null }
            Add-UndoLog $s.Package 'restored' $s.Reason 'ok'
            Write-Ok "restored  $($parts[1]) = $($s.Reason)"
        }
    }
    if ($targets.Count -eq 0) { Write-Ok 'Nothing to undo.'; return }
    Write-Step "Re-enabling $($targets.Count) packages"
    foreach ($t in $targets) { Enable-TvPackage $t 'undo' | Out-Null }
}

function Invoke-Tune([string] $Mode) {
    Assert-Device
    $backup = Join-Path $DataDir 'tune-backup.csv'
    $keys = @('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale')

    if ($Mode -eq 'revert') {
        if (-not (Test-Path $backup)) { Stop-WithError 'No tune backup found.' }
        Write-Step 'Restoring animation settings'
        foreach ($r in (Import-Csv $backup)) {
            if ($r.Value -eq 'null' -or -not $r.Value) { Invoke-TvShell "settings delete global $($r.Key)" | Out-Null }
            else { Invoke-TvShell "settings put global $($r.Key) $($r.Value)" | Out-Null }
            Write-Ok "$($r.Key) = $($r.Value)"
        }
        Remove-Item $backup -Force
        return
    }

    if ($Mode -eq 'dexopt') {
        Write-Step 'Re-optimizing installed apps. This can take 5-15 minutes; the TV may be slow meanwhile.'
        (Invoke-TvShell 'cmd package bg-dexopt-job') | ForEach-Object { Write-Info $_ }
        Write-Ok 'Done.'
        return
    }

    Write-Step 'Animations at 0.5x (menus feel snappier)'
    if (-not (Test-Path $backup)) {
        $saved = foreach ($k in $keys) {
            [pscustomobject]@{ Key = $k; Value = ((Invoke-TvShell "settings get global $k") -join '').Trim() }
        }
        $saved | Export-Csv -Path $backup -NoTypeInformation -Encoding UTF8
    }
    foreach ($k in $keys) { Invoke-TvShell "settings put global $k 0.5" | Out-Null; Write-Ok "$k = 0.5" }

    Write-Step 'Clearing app caches (apps rebuild what they need)'
    $before = Get-DataPartition (Invoke-TvShell 'df -k /data')
    Invoke-TvShell 'pm trim-caches 999G' | Out-Null
    $after = Get-DataPartition (Invoke-TvShell 'df -k /data')
    if ($before -and $after) {
        Write-Ok ("Free storage: {0} MB -> {1} MB" -f (ConvertTo-MB $before.FreeKb), (ConvertTo-MB $after.FreeKb))
    }
    Write-Info 'Undo the animation change with:  tv tune revert'
}

# ---- Phase 3 ---------------------------------------------------------------------------

function Restart-TvAndWait {
    Write-Step 'Rebooting the TV for a fair measurement'
    Invoke-Adb -AdbArgs @('reboot') | Out-Null
    Start-Sleep -Seconds 20
    $serial = Get-Serial
    $deadline = (Get-Date).AddMinutes(6)
    $booted = $false
    while ((Get-Date) -lt $deadline) {
        $flag = ''
        if ((Get-AdbMode) -eq 'builtin') {
            $conn = Get-BuiltinConnection -NoExit
            if ($conn) {
                try { $flag = $conn.Run('shell:getprop sys.boot_completed', 10000).Trim() }
                catch { $conn.Dispose(); $script:Conn = $null }
            }
        } else {
            if ($serial -and $serial -match ':\d+$') { Invoke-Adb -NoDevice -AdbArgs @('connect', $serial) | Out-Null }
            $flag = ((Invoke-TvShell 'getprop sys.boot_completed') -join '').Trim()
        }
        if ($flag -eq '1') { $booted = $true; break }
        Start-Sleep -Seconds 5
    }
    if (-not $booted) { Stop-WithError 'The TV did not come back within 6 minutes. Run  tv connect <TV-IP>  when it is on.' }
    Write-Step "Booted. Waiting $Settle s for start-up apps to settle"
    Start-Sleep -Seconds $Settle
}

function Invoke-Measure([string] $Label) {
    if (-not $Label) { Stop-WithError 'Usage: tv measure <label> [-Reboot]    e.g.  tv measure before -Reboot' }
    if ($Label -notmatch '^[\w\-]+$') { Stop-WithError 'Use only letters, digits, - and _ in the label.' }
    Assert-Device
    if ($Reboot) { Restart-TvAndWait }

    $dir = Join-Path $DataDir "snapshots\$Label"
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    Write-Step "Snapshot '$Label'"

    $mem = Invoke-TvShell 'dumpsys meminfo'
    $proc = Invoke-TvShell 'cat /proc/meminfo'
    $df = Invoke-TvShell 'df -k /data'
    $mem | Set-Content (Join-Path $dir 'meminfo.txt') -Encoding UTF8
    $proc | Set-Content (Join-Path $dir 'proc-meminfo.txt') -Encoding UTF8
    $df | Set-Content (Join-Path $dir 'df.txt') -Encoding UTF8

    $totals = Get-MemTotals $mem
    $pm = Get-ProcMeminfo $proc
    $data = Get-DataPartition $df
    $processes = @(Get-ProcessMemory $mem | Sort-Object Kb -Descending)
    $props = Get-DeviceProps

    $swapUsed = 0
    if ($pm.ContainsKey('SwapTotal')) { $swapUsed = $pm['SwapTotal'] - $pm['SwapFree'] }
    $summary = [pscustomobject]@{
        Label             = $Label
        Time              = (Get-Date -Format 's')
        Model             = "$($props['ro.product.manufacturer']) $($props['ro.product.model'])"
        Rebooted          = [bool]$Reboot
        MemTotalMB        = ConvertTo-MB $pm['MemTotal']
        MemAvailableMB    = ConvertTo-MB $pm['MemAvailable']
        MemFreeMB         = ConvertTo-MB $pm['MemFree']
        CachedMB          = ConvertTo-MB $pm['Cached']
        SwapUsedMB        = ConvertTo-MB $swapUsed
        UsedRamMB         = ConvertTo-MB $totals['Used']
        FreeRamMB         = ConvertTo-MB $totals['Free']
        LostRamMB         = ConvertTo-MB $totals['Lost']
        ProcessCount      = $processes.Count
        DataFreeMB        = $(if ($data) { ConvertTo-MB $data.FreeKb } else { $null })
        DataUsedMB        = $(if ($data) { ConvertTo-MB $data.UsedKb } else { $null })
        PackagesInstalled = @(Get-PackageList '').Count
        PackagesDisabled  = @(Get-PackageList '-d').Count
        Processes         = @($processes | ForEach-Object { [pscustomobject]@{ Process = $_.Process; MB = (ConvertTo-MB $_.Kb) } })
    }
    $summary | ConvertTo-Json -Depth 4 | Set-Content (Join-Path $dir 'summary.json') -Encoding UTF8

    Write-Info ("RAM available: {0} MB of {1} MB   (used {2} MB, swap used {3} MB)" -f $summary.MemAvailableMB, $summary.MemTotalMB, $summary.UsedRamMB, $summary.SwapUsedMB)
    Write-Info ("Processes:     {0}" -f $summary.ProcessCount)
    Write-Info ("Storage free:  {0} MB" -f $summary.DataFreeMB)
    Write-Info 'Top 10 processes:'
    foreach ($p in ($summary.Processes | Select-Object -First 10)) { Write-Info ("  {0,7} MB  {1}" -f $p.MB, $p.Process) }
    Write-Ok "Saved to $dir"
    if (-not $Reboot) { Write-Note 'Tip: add -Reboot for comparable numbers (same fresh start each time).' }
}

function Invoke-Compare([string] $A, [string] $B) {
    if (-not $A -or -not $B) { Stop-WithError 'Usage: tv compare <label1> <label2>    e.g.  tv compare before after' }
    $fa = Join-Path $DataDir "snapshots\$A\summary.json"
    $fb = Join-Path $DataDir "snapshots\$B\summary.json"
    foreach ($f in @($fa, $fb)) { if (-not (Test-Path $f)) { Stop-WithError "Snapshot not found: $f" } }
    $sa = Get-Content $fa -Raw | ConvertFrom-Json
    $sb = Get-Content $fb -Raw | ConvertFrom-Json

    Write-Step "$A  ->  $B"
    $metrics = @(
        @('RAM available (MB)', 'MemAvailableMB', 'higher'),
        @('RAM used (MB)', 'UsedRamMB', 'lower'),
        @('Free RAM (MB)', 'FreeRamMB', 'higher'),
        @('Swap used (MB)', 'SwapUsedMB', 'lower'),
        @('Running processes', 'ProcessCount', 'lower'),
        @('Storage free (MB)', 'DataFreeMB', 'higher'),
        @('Disabled packages', 'PackagesDisabled', 'info')
    )
    Write-Host ("    {0,-22} {1,10} {2,10} {3,10}" -f 'Metric', $A, $B, 'Change')
    foreach ($m in $metrics) {
        $va = $sa.($m[1]); $vb = $sb.($m[1])
        if ($null -eq $va -or $null -eq $vb) { continue }
        $delta = [math]::Round(([double]$vb - [double]$va), 1)
        $color = 'Gray'
        if ($m[2] -eq 'higher' -and $delta -gt 0) { $color = 'Green' }
        if ($m[2] -eq 'higher' -and $delta -lt 0) { $color = 'Red' }
        if ($m[2] -eq 'lower' -and $delta -lt 0) { $color = 'Green' }
        if ($m[2] -eq 'lower' -and $delta -gt 0) { $color = 'Red' }
        $sign = ''
        if ($delta -gt 0) { $sign = '+' }
        Write-Host ("    {0,-22} {1,10} {2,10} {3,10}" -f $m[0], $va, $vb, "$sign$delta") -ForegroundColor $color
    }

    $pa = @{}; foreach ($p in $sa.Processes) { $pa[$p.Process] = [double]$p.MB }
    $pb = @{}; foreach ($p in $sb.Processes) { $pb[$p.Process] = [double]$p.MB }
    $gone = @($pa.Keys | Where-Object { -not $pb.ContainsKey($_) } | Sort-Object { -$pa[$_] } | Select-Object -First 15)
    $new = @($pb.Keys | Where-Object { -not $pa.ContainsKey($_) } | Sort-Object { -$pb[$_] } | Select-Object -First 15)
    if ($gone.Count -gt 0) {
        Write-Step 'No longer running'
        foreach ($g in $gone) { Write-Host ("    {0,7} MB  {1}" -f $pa[$g], $g) -ForegroundColor Green }
    }
    if ($new.Count -gt 0) {
        Write-Step 'Newly running'
        foreach ($n in $new) { Write-Host ("    {0,7} MB  {1}" -f $pb[$n], $n) -ForegroundColor Yellow }
    }
    if (-not ($sa.Rebooted -and $sb.Rebooted)) { Write-Note 'For a fair comparison take both snapshots with -Reboot.' }
}

function Invoke-Bench([string] $Pkg) {
    if (-not $Pkg) { $Pkg = $LauncherPkg }
    Assert-Device
    $component = Get-HomeCandidates | Where-Object { $_ -like "$Pkg/*" } | Select-Object -First 1
    if (-not $component) { Stop-WithError "$Pkg is not an installed (enabled) home screen. Home screens: $((Get-HomeCandidates) -join ', ')" }

    Write-Step "Opening $component"
    Invoke-TvShell "am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $component" | Out-Null
    Start-Sleep -Seconds 4
    Invoke-TvShell "dumpsys gfxinfo $Pkg reset" | Out-Null

    Write-Step 'Driving the remote: fast sweeps along the row, plus up/down (about 15 s)'
    for ($round = 0; $round -lt 3; $round++) {
        Invoke-TvShell 'input keyevent 22 22 22 22 22 22' | Out-Null
        Start-Sleep -Milliseconds 700
        Invoke-TvShell 'input keyevent 21 21 21 21 21 21' | Out-Null
        Start-Sleep -Milliseconds 700
    }
    Invoke-TvShell 'input keyevent 19 20 19 20' | Out-Null
    Start-Sleep -Seconds 1

    $gfx = Invoke-TvShell "dumpsys gfxinfo $Pkg"
    $mem = Invoke-TvShell "dumpsys meminfo $Pkg"
    $benchDir = Join-Path $DataDir 'bench'
    New-Item -ItemType Directory -Force -Path $benchDir | Out-Null
    $file = Join-Path $benchDir ("{0}-{1}.txt" -f $Pkg, (Get-Date -Format 'yyyyMMdd-HHmmss'))
    (@('### gfxinfo') + $gfx + @('', '### meminfo') + $mem) | Set-Content $file -Encoding UTF8

    $s = Get-GfxStats $gfx
    $pss = Get-AppPssKb $mem
    Write-Step "Result for $Pkg"
    Write-Info ("Frames rendered:  {0}" -f $s.Frames)
    Write-Info ("Janky frames:     {0} ({1}%)   lower is smoother" -f $s.Janky, $s.JankyPct)
    Write-Info ("Frame time:       50th {0} ms | 90th {1} ms | 95th {2} ms | 99th {3} ms   (16 ms = 60 fps)" -f $s.P50, $s.P90, $s.P95, $s.P99)
    Write-Info ("Launcher RAM:     {0} MB (PSS)" -f (ConvertTo-MB $pss))
    Write-Ok "Raw output: $file"
    Invoke-TvShell 'input keyevent KEYCODE_HOME' | Out-Null
}

# ---- Build without Android Studio ------------------------------------------------------

function Get-JdkMajor([string] $JdkHome) {
    $release = Join-Path $JdkHome 'release'
    if (-not (Test-Path $release)) { return 0 }
    $line = Get-Content $release | Where-Object { $_ -match '^JAVA_VERSION=' } | Select-Object -First 1
    if ($line -match 'JAVA_VERSION="?(\d+)') { return [int]$Matches[1] }
    return 0
}

function Find-BuildJdk([string] $Toolchain) {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME.TrimEnd('\') }
    $candidates += 'C:\Program Files\Android\Android Studio\jbr'
    $candidates += (Join-Path $env:LOCALAPPDATA 'Programs\Android Studio\jbr')
    if (Test-Path $Toolchain) {
        $candidates += @(Get-ChildItem $Toolchain -Directory -Filter 'jdk*' | ForEach-Object { $_.FullName })
    }
    foreach ($c in $candidates) {
        $major = Get-JdkMajor $c
        # Gradle 8.11 runs on Java 17-23.
        if ($major -ge 17 -and $major -le 23 -and (Test-Path (Join-Path $c 'bin\java.exe'))) { return $c }
    }
    return $null
}

function Save-Download([string] $Url, [string] $Target) {
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    Write-Info "Downloading $Url"
    Invoke-WebRequest -Uri $Url -OutFile $Target -UseBasicParsing
}

# Security software (e.g. an EDR agent) can briefly lock freshly unpacked files, so Gradle's final
# "move temporary workspace into place" rename fails with AccessDenied. The unpacked copy is
# complete, so once the scan is done we do that rename ourselves and let Gradle continue.
function Repair-GradleWorkspaces([string] $GradleHome) {
    $fixed = 0
    $roots = @(Get-ChildItem (Join-Path $GradleHome 'caches') -Directory -ErrorAction SilentlyContinue |
        ForEach-Object { Join-Path $_.FullName 'transforms' } | Where-Object { Test-Path $_ })
    foreach ($root in $roots) {
        $groups = Get-ChildItem $root -Directory | Where-Object { $_.Name -match '^[0-9a-f]{32}-[0-9a-f\-]{36}$' } |
            Group-Object { $_.Name.Substring(0, 32) }
        foreach ($g in $groups) {
            $final = Join-Path $root $g.Name
            if (-not (Test-Path $final)) {
                $candidate = $g.Group | Where-Object { Test-Path (Join-Path $_.FullName 'results.bin') } |
                    Sort-Object LastWriteTime -Descending | Select-Object -First 1
                if ($candidate) {
                    try { Rename-Item -Path $candidate.FullName -NewName $g.Name -ErrorAction Stop; $fixed++ } catch { }
                }
            }
            foreach ($left in $g.Group) {
                if (Test-Path $left.FullName) { Remove-Item $left.FullName -Recurse -Force -ErrorAction SilentlyContinue }
            }
        }
    }
    return $fixed
}

function Invoke-Build {
    $tc = Join-Path $Root '.toolchain'
    New-Item -ItemType Directory -Force -Path $tc | Out-Null
    # Keep every cache and settings folder inside .toolchain (nothing in the user profile).
    $env:GRADLE_USER_HOME = Join-Path $tc 'gradle-home'
    $env:ANDROID_USER_HOME = Join-Path $tc 'android-user-home'
    New-Item -ItemType Directory -Force -Path $env:ANDROID_USER_HOME | Out-Null

    # 1. A JDK that Gradle 8.11 accepts (17-23). Java 24+ is too new for it.
    $jdk = Find-BuildJdk $tc
    if (-not $jdk) {
        Write-Step 'Downloading Eclipse Temurin JDK 21 (build only; your Java stays as it is)'
        $zip = Join-Path $tc 'jdk21.zip'
        Save-Download 'https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse' $zip
        $tmp = Join-Path $tc 'jdk-extract'
        Expand-Archive $zip -DestinationPath $tmp -Force
        $inner = Get-ChildItem $tmp -Directory | Select-Object -First 1
        Move-Item $inner.FullName (Join-Path $tc 'jdk21') -Force
        Remove-Item $tmp -Recurse -Force; Remove-Item $zip -Force
        $jdk = Join-Path $tc 'jdk21'
    }
    Write-Ok "JDK: $jdk"
    $env:JAVA_HOME = $jdk

    # 2. Android SDK (reuse an existing one if present).
    $sdk = $null
    foreach ($c in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'), (Join-Path $tc 'android-sdk'))) {
        if ($c -and (Test-Path (Join-Path $c 'platforms'))) { $sdk = $c; break }
    }
    if (-not $sdk) { $sdk = Join-Path $tc 'android-sdk' }
    $sdkManager = Join-Path $sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
    if (-not (Test-Path (Join-Path $sdk 'platforms\android-35'))) {
        if (-not (Test-Path $sdkManager)) {
            Write-Step 'Downloading Android SDK command-line tools'
            $zip = Join-Path $tc 'cmdline-tools.zip'
            Save-Download 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' $zip
            $tmp = Join-Path $tc 'cmdline-extract'
            Expand-Archive $zip -DestinationPath $tmp -Force
            New-Item -ItemType Directory -Force -Path (Join-Path $sdk 'cmdline-tools') | Out-Null
            Move-Item (Join-Path $tmp 'cmdline-tools') (Join-Path $sdk 'cmdline-tools\latest') -Force
            Remove-Item $tmp -Recurse -Force; Remove-Item $zip -Force
        }
        if ($Yes) {
            Write-Step 'Accepting the Android SDK licences (approved with -Yes)'
            & (Join-Path $PSScriptRoot 'sdk-licenses.ps1') -Java (Join-Path $jdk 'bin\java.exe') -Sdk $sdk | Out-Null
        } else {
            Write-Step 'Android SDK licences: read them and answer y to accept (required by Google)'
            & $sdkManager "--sdk_root=$sdk" --licenses
        }
        Write-Step 'Installing SDK packages (platform 35, build-tools)'
        & $sdkManager "--sdk_root=$sdk" 'platforms;android-35' 'build-tools;34.0.0' | Out-Host
        if ($LASTEXITCODE -ne 0) { Stop-WithError 'sdkmanager failed.' }
    }
    Write-Ok "Android SDK: $sdk"
    $env:ANDROID_HOME = $sdk

    # 3. Gradle.
    $gradleVersion = '8.11.1'
    $gradle = Join-Path $tc "gradle-$gradleVersion\bin\gradle.bat"
    if (-not (Test-Path $gradle)) {
        Write-Step "Downloading Gradle $gradleVersion"
        $zip = Join-Path $tc 'gradle.zip'
        Save-Download "https://services.gradle.org/distributions/gradle-$gradleVersion-bin.zip" $zip
        Expand-Archive $zip -DestinationPath $tc -Force
        Remove-Item $zip -Force
    }

    # 4. Build.
    $project = Join-Path $Root 'launcher'
    $escaped = $sdk.Replace('\', '\\').Replace(':', '\:')
    Set-Content -Path (Join-Path $project 'local.properties') -Value "sdk.dir=$escaped" -Encoding ASCII
    Write-Step 'Building the release APK (first build downloads libraries; takes a few minutes)'
    # One worker keeps file locking predictable; the app is small, so it costs little time.
    $built = $false
    for ($attempt = 1; $attempt -le 8; $attempt++) {
        & $gradle -p $project --no-daemon --console=plain --max-workers=1 assembleRelease
        if ($LASTEXITCODE -eq 0) { $built = $true; break }
        Start-Sleep -Seconds 5
        $fixed = Repair-GradleWorkspaces $env:GRADLE_USER_HOME
        if ($fixed -eq 0) { break }
        Write-Note "Security software held $fixed unpacked library folder(s); moved them into place. Retrying ($attempt)..."
    }
    if (-not $built) { Stop-WithError 'Build failed - send the error above to Claude.' }

    $apkOut = Join-Path $project 'app\build\outputs\apk\release\app-release.apk'
    $dist = Join-Path $Root 'dist'
    New-Item -ItemType Directory -Force -Path $dist | Out-Null
    Copy-Item $apkOut (Join-Path $dist 'GlassHome.apk') -Force
    Write-Ok ("APK: {0} ({1} KB)" -f (Join-Path $dist 'GlassHome.apk'), [math]::Round((Get-Item $apkOut).Length / 1KB))
    Write-Info 'Next:  tv install'
}

# ----------------------------------------------------------------------------------------
# Dispatch
# ----------------------------------------------------------------------------------------

switch ($Command.ToLowerInvariant()) {
    'help'         { Show-Help }
    'setup'        { Invoke-Setup }
    'build'        { Invoke-Build }
    'connect'      { Invoke-Connect $Arg1 }
    'info'         { Invoke-Info }
    'install'      { Invoke-Install }
    'restore-home' { Invoke-RestoreHome $Arg1 }
    'wallpaper'    { Invoke-Wallpaper $Arg1 }
    'inventory'    { Invoke-Inventory }
    'apply'        { Invoke-Apply $Arg1 }
    'undo'         { Invoke-Undo $Arg1 }
    'disable'      { Invoke-DisableOne $Arg1 }
    'tune'         { Invoke-Tune $Arg1 }
    'measure'      { Invoke-Measure $Arg1 }
    'compare'      { Invoke-Compare $Arg1 $Arg2 }
    'bench'        { Invoke-Bench $Arg1 }
    'fix-persistent' { Invoke-FixPersistent }
    'screenshot'   { Invoke-Screenshot $Arg1 }
    'buttons'      { Invoke-Buttons $Arg1 }
    'shell'        {
        Assert-Device
        # Several commands may be separated with ' ;; ' and run one after another.
        foreach ($c in ($Arg1 -split '\s*;;\s*')) {
            if ($c) { Write-Host "### $c" -ForegroundColor Cyan; Invoke-TvShell $c | ForEach-Object { Write-Host $_ } }
        }
    }
    default        { Write-Host "Unknown command: $Command"; Show-Help; exit 1 }
}
