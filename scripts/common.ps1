# Shared helpers for the other scripts. Not meant to be run directly.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$Root = Split-Path $PSScriptRoot
$Tools = Join-Path $Root '.tools'
$Dist = Join-Path $Root 'dist'
$Sdk = Join-Path $Tools 'sdk'
$BuildTools = Join-Path $Sdk 'build-tools\34.0.0'
$Adb = Join-Path $Tools 'platform-tools\adb.exe'
$Keystore = Join-Path $Root 'signing.keystore'

$App = 'io.github.lortegatorben.firetvhome'
$AppService = "$App/$App.OverlayService"
$Projectivy = 'com.spocky.projengmenu'
$ProjectivyHome = "$Projectivy/.ui.home.MainActivity"
$ProjectivyService = "$Projectivy/$Projectivy.services.ProjectivyAccessibilityService"
$HomeRedirect = 'app.homeredirect.tv'
$HomeRedirectService = "$HomeRedirect/$HomeRedirect.RedirectService"

# Settings that setup changes. Their original values are saved first, so uninstall can put them back.
$ChangedSettings = @(
    'secure screensaver_enabled', 'secure screensaver_activate_on_sleep', 'secure screensaver_activate_on_dock',
    'system screen_off_timeout', 'secure sleep_timeout'
)

function Write-Step($text) { Write-Host "`n==> $text" -ForegroundColor Cyan }

# Runs a program, and shows what it printed only if it fails.
function Invoke-Tool($name, [scriptblock]$command) {
    $ErrorActionPreference = 'Continue'
    $output = & $command 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "$name failed:`n$($output -join "`n")" }
}

function Get-Config {
    $path = Join-Path $Root 'config.json'
    if (-not (Test-Path $path)) {
        Copy-Item (Join-Path $Root 'config.example.json') $path
        throw "I created config.json for you. Open it, fill in your Fire TV's IP address and your city, then run this again."
    }
    try { $config = Get-Content $path -Raw -Encoding UTF8 | ConvertFrom-Json }
    catch { throw "config.json isn't valid JSON. Check for a missing comma or quote. $($_.Exception.Message)" }
    if (@($config.stocks).Count -lt 1 -or @($config.stocks).Count -gt 3) { throw 'config.json: list 1 to 3 stocks.' }
    if (@($config.clocks).Count -lt 1 -or @($config.clocks).Count -gt 3) { throw 'config.json: list 1 to 3 clocks.' }
    if ($config.temperatureUnit -notin 'fahrenheit', 'celsius') { throw 'config.json: temperatureUnit must be fahrenheit or celsius.' }
    if ("$($config.news.feed)" -notmatch '^https://') { throw 'config.json: the news feed must start with https://' }
    if (-not ($config.sleepAfterHours -ge 0.1 -and $config.sleepAfterHours -le 24)) { throw 'config.json: sleepAfterHours must be between 0.1 and 24.' }
    $config
}

# Finds a city such as "Portland" or "Portland, Oregon".
function Find-City($text) {
    $parts = "$text" -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ }
    if (-not $parts) { throw 'config.json: fill in your city.' }
    $name = [Uri]::EscapeDataString(@($parts)[0])
    $found = @((Invoke-RestMethod "https://geocoding-api.open-meteo.com/v1/search?name=$name&count=50&language=en&format=json").results)
    foreach ($part in @($parts) | Select-Object -Skip 1) {
        $found = @($found | Where-Object { $part -in $_.admin1, $_.country, $_.country_code })
    }
    if (-not $found -or -not $found[0]) { throw "config.json: I couldn't find '$text'. Try the city alone, or 'City, State' or 'City, Country' in full." }
    $found[0]
}

function Connect-FireTv($config) {
    if (-not (Test-Path $Adb)) { throw 'ADB is missing. Run scripts\get-tools.ps1 first.' }
    $script:Device = if ("$($config.fireTvIp)" -match ':\d+$') { $config.fireTvIp } else { "$($config.fireTvIp):5555" }
    $ErrorActionPreference = 'Continue'
    & $Adb connect $Device 2>&1 | Out-Null
    $asked = $false
    for ($i = 0; $i -lt 45; $i++) {
        $state = (& $Adb devices 2>$null | Where-Object { $_ -like "$Device*" }) -replace '.*\t', ''
        if ($state -eq 'device') { return }
        if ($state -eq 'unauthorized' -and -not $asked) {
            Write-Host "Look at your TV: tick 'Always allow from this computer', then select OK." -ForegroundColor Yellow
            $asked = $true
        }
        if (-not $state) { & $Adb connect $Device 2>&1 | Out-Null }
        Start-Sleep 2
    }
    throw "Couldn't connect to $Device. Check the IP address, that ADB Debugging is on, and that both devices are on the same network."
}

# Runs a command on the Fire TV.
function Invoke-FireTv($command) {
    $ErrorActionPreference = 'Continue'
    & $Adb -s $Device shell $command
}

function Test-Installed($package) { [bool](Invoke-FireTv "pm path $package") }

function Install-Apk($path) {
    $ErrorActionPreference = 'Continue'
    $output = (& $Adb -s $Device install -r $path 2>&1 | ForEach-Object { "$_" }) -join "`n"
    if ($output -match 'UPDATE_INCOMPATIBLE') {
        throw "The installed copy was signed with a different key. Remove it with scripts\uninstall.ps1, then try again."
    }
    if ($LASTEXITCODE -ne 0 -or $output -notmatch 'Success') { throw "Install failed:`n$output" }
}

function Get-Services {
    $value = "$(Invoke-FireTv 'settings get secure enabled_accessibility_services')".Trim()
    if ($value -and $value -ne 'null') { @($value -split ':' | Where-Object { $_ }) } else { @() }
}

# Other apps' services are kept. An empty list has to be deleted rather than set.
function Set-Services([string[]]$services) {
    $list = @($services | Where-Object { $_ } | Select-Object -Unique)
    if ($list.Count) { Invoke-FireTv "settings put secure enabled_accessibility_services $($list -join ':'); settings put secure accessibility_enabled 1" }
    else { Invoke-FireTv 'settings delete secure enabled_accessibility_services' | Out-Null }
}

function Get-BackupPath {
    $serial = "$(Invoke-FireTv 'getprop ro.serialno')".Trim()
    Join-Path $Root "backup\$serial.json"
}

function Get-Backup {
    $path = Get-BackupPath
    if (Test-Path $path) { Get-Content $path -Raw -Encoding UTF8 | ConvertFrom-Json }
    else { [pscustomobject]@{ settings = [pscustomobject]@{}; disabledPackages = @() } }
}

function Save-Backup($backup) {
    $path = Get-BackupPath
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    [IO.File]::WriteAllText($path, ($backup | ConvertTo-Json -Depth 5))
}

# Remembers a setting's original value once, however many times setup runs.
function Backup-Settings([string[]]$names) {
    $backup = Get-Backup
    foreach ($name in $names) {
        if (-not $backup.settings.PSObject.Properties[$name]) {
            $backup.settings | Add-Member $name "$(Invoke-FireTv "settings get $name")".Trim()
        }
    }
    Save-Backup $backup
}

# The widgets learn that the home screen is open when it appears, so leave it and come back.
function Show-HomeScreen {
    Invoke-FireTv "am start -a android.settings.DEVICE_INFO_SETTINGS >/dev/null 2>&1; sleep 3; am start -n $ProjectivyHome >/dev/null 2>&1; sleep 6"
}
