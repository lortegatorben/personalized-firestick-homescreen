<#
.SYNOPSIS
Sets everything up: downloads the tools, builds the widgets and installs them with Projectivy Launcher.
.DESCRIPTION
Safe to run again, for example after changing config.json.
.PARAMETER AcceptLicenses
Accepts Google's Android SDK license terms without asking.
#>
param([switch]$AcceptLicenses)
. "$PSScriptRoot\common.ps1"

# The Projectivy version this project was tested with, from its official GitHub releases.
$projectivyUrl = 'https://github.com/spocky/miproja1/releases/download/4.74/ProjectivyLauncher-4.74-c101-xda-release.apk'
$projectivyHash = '754b13d8ed9cf12d1b42c99c0e79c41a61e4516ec36d0710ce3d8f6283e509fc'

$config = Get-Config
& "$PSScriptRoot\get-tools.ps1" -AcceptLicenses:$AcceptLicenses

Write-Step 'Connecting to your Fire TV'
Connect-FireTv $config
$model = "$(Invoke-FireTv 'getprop ro.product.model')".Trim()
$version = "$(Invoke-FireTv 'getprop ro.build.version.name')".Trim()
$api = [int]"$(Invoke-FireTv 'getprop ro.build.version.sdk')".Trim()
Write-Host "Found $model, $version"
if ($api -lt 28) { throw 'This Fire TV is too old. The widgets need Fire OS 7 or later.' }

& "$PSScriptRoot\build.ps1"

if (-not (Test-Installed $Projectivy)) {
    Write-Step 'Installing Projectivy Launcher'
    New-Item -ItemType Directory -Force $Dist | Out-Null
    $launcher = Join-Path $Dist 'Projectivy.apk'
    Invoke-WebRequest $projectivyUrl -OutFile $launcher -UseBasicParsing
    if ((Get-FileHash $launcher -Algorithm SHA256).Hash -ne $projectivyHash) {
        Remove-Item $launcher
        throw "Projectivy's download doesn't match the version this project was tested with, so I didn't install it."
    }
    Install-Apk $launcher
}

Write-Step 'Turning off the screensaver and setting the sleep timer'
Backup-Settings $ChangedSettings
$sleep = [long]($config.sleepAfterHours * 3600000)
Invoke-FireTv "settings put secure screensaver_enabled 0; settings put secure screensaver_activate_on_sleep 0; settings put secure screensaver_activate_on_dock 0; settings put system screen_off_timeout $sleep; settings put secure sleep_timeout $sleep"

& "$PSScriptRoot\install.ps1"

Write-Host "`nDone! Now finish on your TV with step 5 of docs\setup.md." -ForegroundColor Green
