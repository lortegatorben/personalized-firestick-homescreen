<#
.SYNOPSIS
Removes the widgets, Projectivy and Home Redirect, and puts your Fire TV's original settings back.
.PARAMETER KeepLauncher
Removes only the widgets. Projectivy, Home Redirect and your settings stay as they are.
#>
param([switch]$KeepLauncher)
. "$PSScriptRoot\common.ps1"
Connect-FireTv (Get-Config)
$what = if ($KeepLauncher) { 'the widgets' } else { 'the widgets, Projectivy and Home Redirect, and restore your settings' }
if ((Read-Host "Remove $what? (y/n)") -notmatch '^y') { return }

$remove = @($AppService)
if (-not $KeepLauncher) { $remove += $ProjectivyService, $HomeRedirectService }

if (-not $KeepLauncher -and (Test-Installed $HomeRedirect)) {
    Write-Step 'Undoing Home Redirect'
    Invoke-FireTv "content read --uri content://$HomeRedirect/undo | sh"
}
Set-Services @(Get-Services | Where-Object { $remove -notcontains $_ })
Start-Sleep 2

$packages = if ($KeepLauncher) { @($App) } else { @($App, $HomeRedirect, $Projectivy) }
foreach ($package in $packages) {
    if (Test-Installed $package) {
        Write-Step "Removing $package"
        Invoke-FireTv "pm uninstall $package"
    }
}

if (-not $KeepLauncher) {
    Write-Step 'Restoring your settings'
    & "$PSScriptRoot\debloat.ps1" -Undo
    $backup = Get-Backup
    foreach ($setting in $backup.settings.PSObject.Properties) {
        if ($setting.Value -eq 'null') { Invoke-FireTv "settings delete $($setting.Name)" | Out-Null }
        else { Invoke-FireTv "settings put $($setting.Name) $($setting.Value)" }
    }
    $path = Get-BackupPath
    if (Test-Path $path) { Remove-Item $path }
    Write-Host "`nDone. Restart your Fire TV, then turn off ADB Debugging if you don't use it for anything else." -ForegroundColor Green
}
