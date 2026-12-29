<#
.SYNOPSIS
Installs or updates the widgets on your Fire TV and switches them on.
#>
. "$PSScriptRoot\common.ps1"
$apk = Join-Path $Dist 'FireTvHome.apk'
if (-not (Test-Path $apk)) { throw 'Nothing to install yet. Run scripts\build.ps1 first.' }
Connect-FireTv (Get-Config)

Write-Step 'Installing the widgets'
# Updating while the service is on can leave Fire OS using the old version's details, so it goes off first.
$others = @(Get-Services | Where-Object { $_ -ne $AppService })
Set-Services $others
Start-Sleep 3
try {
    Install-Apk $apk
    Start-Sleep 4
    if ((Test-Installed $Projectivy) -and $others -notcontains $ProjectivyService) { $others += $ProjectivyService }
} finally {
    if (Test-Installed $App) { $others += $AppService }
    Set-Services $others
}
Start-Sleep 2
if (Test-Installed $Projectivy) { Show-HomeScreen }
Write-Host 'The widgets are installed and switched on.' -ForegroundColor Green
