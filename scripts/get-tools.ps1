<#
.SYNOPSIS
Downloads the official tools needed to build and install the widgets, into the .tools folder.
.DESCRIPTION
Nothing is installed on your PC. Delete the .tools folder to remove everything.
.PARAMETER Ndk
Also downloads Android's native compiler (about 2 GB), needed only by build-home-redirect.ps1.
.PARAMETER AcceptLicenses
Accepts Google's Android SDK license terms without asking.
#>
param([switch]$Ndk, [switch]$AcceptLicenses)
. "$PSScriptRoot\common.ps1"
New-Item -ItemType Directory -Force $Tools | Out-Null

function Get-Zip($url, $target, $algorithm, $checksum) {
    $zip = Join-Path $Tools 'download.zip'
    Invoke-WebRequest $url -OutFile $zip -UseBasicParsing
    if ($checksum -and (Get-FileHash $zip -Algorithm $algorithm).Hash -ne $checksum) {
        Remove-Item $zip
        throw "The download from $url is damaged or has been changed. Try again."
    }
    Expand-Archive $zip $target -Force
    Remove-Item $zip
}

if (-not (Test-Path $Adb)) {
    Write-Step 'Downloading ADB from Google'
    Get-Zip 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' $Tools
    $signature = Get-AuthenticodeSignature $Adb
    if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'Google') {
        Remove-Item "$Tools\platform-tools" -Recurse -Force
        throw "ADB isn't signed by Google, so I removed it."
    }
}

if (-not (Test-Path "$Tools\jdk\*\bin\javac.exe")) {
    Write-Step 'Downloading Java 17 from Eclipse Temurin'
    $release = Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $package = @($release)[0].binary.package
    Get-Zip $package.link "$Tools\jdk" SHA256 $package.checksum
}

$wanted = @('platforms;android-34', 'build-tools;34.0.0')
if ($Ndk) { $wanted += 'platforms;android-30', 'ndk;27.2.12479018' }
$missing = @($wanted | Where-Object { -not (Test-Path (Join-Path $Sdk ($_ -replace ';', '\'))) })
if ($missing) {
    if (-not $AcceptLicenses) {
        Write-Host "`nThe Android build tools come with Google's license terms: https://developer.android.com/studio/terms"
        if ((Read-Host 'Do you accept them? (y/n)') -notmatch '^y') { throw 'The Android build tools need those terms to be accepted.' }
    }
    if (-not (Test-Path "$Tools\cmdline-tools\bin\sdkmanager.bat")) {
        Write-Step "Downloading Google's Android SDK manager"
        [xml]$list = (Invoke-WebRequest 'https://dl.google.com/android/repository/repository2-3.xml' -UseBasicParsing).Content
        $latest = $list.SelectSingleNode("//*[local-name()='remotePackage'][@path='cmdline-tools;latest']")
        $archive = $latest.SelectNodes(".//*[local-name()='archive']") | Where-Object { $_.'host-os' -eq 'windows' } | Select-Object -First 1
        $sha1 = $archive.SelectSingleNode(".//*[local-name()='checksum']").InnerText
        Get-Zip "https://dl.google.com/android/repository/$($archive.complete.url)" $Tools SHA1 $sha1
    }
    Write-Step "Downloading $($missing -join ', ')"
    $env:JAVA_HOME = (Get-ChildItem "$Tools\jdk" -Directory)[0].FullName
    New-Item -ItemType Directory -Force $Sdk | Out-Null
    # The batch file would split these names at the semicolon, so they go in a file.
    $names = Join-Path $Tools 'packages.txt'
    [IO.File]::WriteAllText($names, $missing -join "`n")
    Invoke-Tool 'Accepting the licenses' { 1..20 | ForEach-Object { 'y' } | & "$Tools\cmdline-tools\bin\sdkmanager.bat" "--sdk_root=$Sdk" --licenses }
    Invoke-Tool 'Downloading the Android build tools' { & "$Tools\cmdline-tools\bin\sdkmanager.bat" "--sdk_root=$Sdk" "--package_file=$names" }
    Remove-Item $names
}
Write-Host "`nAll tools are ready." -ForegroundColor Green
