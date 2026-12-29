<#
.SYNOPSIS
Optional: turns off some of Amazon's built-in extras and speeds up animations.
.DESCRIPTION
Nothing is deleted. Run it with -Undo, or run uninstall.ps1, to turn everything back on.
.PARAMETER Undo
Turns everything back on.
#>
param([switch]$Undo)
. "$PSScriptRoot\common.ps1"
Connect-FireTv (Get-Config)

$extras = [ordered]@{
    'com.amazon.minitv.android.app' = 'Amazon miniTV'
    'com.amazon.shoptv.client' = 'Amazon shopping'
    'com.amazon.shoptv.firetv.client' = 'Amazon shopping on Fire TV'
    'com.amazon.bueller.music' = 'Amazon Music'
    'com.amazon.spotify.mediabrowserservice' = 'Spotify through Alexa'
    'com.amazon.gamehub' = 'Game hub'
    'com.amazon.tahoe' = 'Amazon Kids'
    'com.amazon.cloud9' = 'Silk web browser'
    'com.amazon.tv.acr' = 'Content recognition'
}
$animations = @('global window_animation_scale', 'global transition_animation_scale', 'global animator_duration_scale')
$backup = Get-Backup

if ($Undo) {
    foreach ($package in @($backup.disabledPackages | Where-Object { $_ })) { Invoke-FireTv "pm enable $package" }
    $backup.disabledPackages = @()
    foreach ($name in $animations) {
        $original = $backup.settings.PSObject.Properties[$name]
        if (-not $original) { continue }
        if ($original.Value -eq 'null') { Invoke-FireTv "settings delete $name" | Out-Null } else { Invoke-FireTv "settings put $name $($original.Value)" }
        $backup.settings.PSObject.Properties.Remove($name)
    }
    Save-Backup $backup
    Write-Host 'Everything is back on.' -ForegroundColor Green
    return
}

Write-Host 'This turns off:'
$extras.Values | ForEach-Object { "  - $_" }
if ((Read-Host 'Continue? (y/n)') -notmatch '^y') { return }

Backup-Settings $animations
$backup = Get-Backup
$enabled = @(Invoke-FireTv 'pm list packages -e' | ForEach-Object { "$_".Trim() -replace '^package:', '' })
foreach ($package in $extras.Keys) {
    if ($enabled -notcontains $package) { continue }
    $result = "$(Invoke-FireTv "pm disable-user --user 0 $package 2>&1")"
    if ($result -match 'disabled-user') {
        $backup.disabledPackages = @(@($backup.disabledPackages) + $package | Where-Object { $_ } | Select-Object -Unique)
        Write-Host "  Off: $($extras[$package])"
    } else { Write-Host "  Fire OS wouldn't let me turn off $($extras[$package])" -ForegroundColor Yellow }
}
Save-Backup $backup
foreach ($name in $animations) { Invoke-FireTv "settings put $name 0.5" }
Write-Host 'Done. To turn everything back on: scripts\debloat.ps1 -Undo' -ForegroundColor Green
