<#
.SYNOPSIS
Checks that everything is installed, switched on and showing. Takes about a minute.
.DESCRIPTION
Don't touch the remote while it runs.
#>
. "$PSScriptRoot\common.ps1"
Connect-FireTv (Get-Config)
$script:problems = 0

function Show-Result($name, $ok, $hint) {
    if ($ok) { Write-Host "  OK       $name" -ForegroundColor Green }
    else { Write-Host "  PROBLEM  $name. $hint" -ForegroundColor Red; $script:problems++ }
}
function Get-Shown { @(Invoke-FireTv "dumpsys window windows 2>/dev/null | grep -oE 'u0 (Weather|StockPrices|Headlines|InfoScreen)}' | sort -u" | ForEach-Object { $_ -replace '^u0 |\}.*$', '' }) }

Write-Step 'Checking your Fire TV'
$services = Get-Services
Show-Result 'Projectivy is installed' (Test-Installed $Projectivy) 'Run scripts\setup.ps1.'
Show-Result 'Projectivy is switched on' ($services -contains $ProjectivyService) 'Run scripts\install.ps1.'
Show-Result 'The widgets are installed' (Test-Installed $App) 'Run scripts\setup.ps1.'
Show-Result 'The widgets are switched on' ($services -contains $AppService) 'Run scripts\install.ps1.'

Show-HomeScreen
$shown = Get-Shown
foreach ($part in 'Headlines', 'StockPrices', 'Weather') { Show-Result "$part shows on the home screen" ($shown -contains $part) 'Finish the Projectivy setup on your TV, then try again.' }

Write-Host '  Waiting for the info screen...'
for ($i = 0; $i -lt 25 -and (Get-Shown) -notcontains 'InfoScreen'; $i++) { Start-Sleep 2 }
Show-Result 'The info screen appears after 30 seconds' ((Get-Shown) -contains 'InfoScreen') 'Check the internet connection on your Fire TV.'

Invoke-FireTv 'am start -a android.settings.DEVICE_INFO_SETTINGS >/dev/null 2>&1; sleep 4'
Show-Result 'Everything hides in other apps' (-not (Get-Shown)) 'Run scripts\install.ps1.'
Invoke-FireTv "am start -n $ProjectivyHome >/dev/null 2>&1"

if ($problems) { Write-Host "`n$problems problem(s) found. See docs\troubleshooting.md." -ForegroundColor Red; exit 1 }
Write-Host "`nEverything works." -ForegroundColor Green
