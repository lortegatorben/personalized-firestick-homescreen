<#
.SYNOPSIS
Optional: builds Home Redirect 2.3.4 with two small changes and installs it, for a near-instant Home button.
.DESCRIPTION
Home Redirect is a separate open-source project (MIT license): https://github.com/Home-Redirect/firetv-home-redirect
The changes: holding Home for up to 1 second still counts as a tap (the original allows 0.6), and its Instant Home
option can be set up without letting the app read the system log or change system settings.
Read "Optional: a faster Home button" in docs\setup.md first.
.PARAMETER AcceptLicenses
Accepts Google's Android SDK license terms without asking.
#>
param([switch]$AcceptLicenses)
. "$PSScriptRoot\common.ps1"
$version = 'v2.3.4'
$commit = 'ca018c8b2ce08248c35a83e67269616f9b0e105c'
$config = Get-Config
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { throw 'This script needs Git: https://git-scm.com/download/win' }
& "$PSScriptRoot\get-tools.ps1" -Ndk -AcceptLicenses:$AcceptLicenses

$source = Join-Path $Tools 'home-redirect'
$out = Join-Path $Dist 'work-redirect'
$apk = Join-Path $Dist 'HomeRedirect.apk'
$android = Join-Path $Sdk 'platforms\android-30\android.jar'
$env:JAVA_HOME = (Get-ChildItem "$Tools\jdk" -Directory)[0].FullName
$java = Join-Path $env:JAVA_HOME 'bin'
$ndk = Join-Path $Sdk 'ndk\27.2.12479018\toolchains\llvm\prebuilt\windows-x86_64\bin'

function Edit-Source($file, $old, $new) {
    $path = Join-Path $source $file
    $text = [IO.File]::ReadAllText($path)
    if (([regex]::Matches($text, [regex]::Escape($old))).Count -ne 1) { throw "$file isn't what I expected, so I stopped." }
    [IO.File]::WriteAllText($path, $text.Replace($old, $new))
}

Write-Step "Downloading Home Redirect $version"
if (Test-Path $source) { Remove-Item $source -Recurse -Force }
Invoke-Tool 'Downloading' { git clone --quiet --depth 1 --branch $version https://github.com/Home-Redirect/firetv-home-redirect $source }
if ((git -C $source rev-parse HEAD) -ne $commit) { throw 'The source has changed since this project reviewed it, so I stopped.' }
Edit-Source 'native\homekeyd.c' '#define HOLD_MS 600 ' '#define HOLD_MS 1000 '
Edit-Source 'src\app\homeredirect\tv\SettingsActivity.java' 'boolean computerDone = bg && repair && logs && kept;' 'boolean computerDone = bg;'

Write-Step 'Building Home Redirect'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force "$out\gen", "$out\classes", "$out\lib\armeabi-v7a" | Out-Null
$helper = "$out\lib\armeabi-v7a\libhomekeyd.so"
Invoke-Tool 'Compiling the helper' { & "$ndk\armv7a-linux-androideabi30-clang.cmd" -O2 -static -Wall -Wextra -Werror -o $helper "$source\native\homekeyd.c" }
Invoke-Tool 'Shrinking the helper' { & "$ndk\llvm-strip.exe" $helper }
Invoke-Tool 'Compiling resources' { & "$BuildTools\aapt2.exe" compile --dir "$source\res" -o "$out\res.zip" }
Invoke-Tool 'Linking resources' { & "$BuildTools\aapt2.exe" link -I $android --manifest "$source\AndroidManifest.xml" --java "$out\gen" -o "$out\app.apk" "$out\res.zip" }
$files = @(Get-ChildItem "$source\src", "$out\gen" -Recurse -Filter *.java | Select-Object -ExpandProperty FullName)
Invoke-Tool 'Compiling' { & "$java\javac.exe" -nowarn -encoding UTF-8 -g:none -Xlint:-options -source 8 -target 8 -bootclasspath $android -d "$out\classes" $files }
Invoke-Tool 'Packing classes' { & "$java\jar.exe" cf "$out\classes.jar" -C "$out\classes" . }
Invoke-Tool 'Converting for Android' { & "$BuildTools\d8.bat" --release --min-api 23 --lib $android --output $out "$out\classes.jar" }
Invoke-Tool 'Packing the app' { & "$java\jar.exe" uf "$out\app.apk" -C $out classes.dex -C $out lib/armeabi-v7a/libhomekeyd.so }
Invoke-Tool 'Aligning' { & "$BuildTools\zipalign.exe" -f 4 "$out\app.apk" "$out\aligned.apk" }
if (-not (Test-Path $Keystore)) { throw 'Run scripts\setup.ps1 first. It creates the signing key.' }
Invoke-Tool 'Signing' { & "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --out $apk "$out\aligned.apk" }
Remove-Item $out, "$apk.idsig" -Recurse -Force -ErrorAction SilentlyContinue

Connect-FireTv $config
Write-Step 'Installing Home Redirect'
Install-Apk $apk
Invoke-FireTv "appops set $HomeRedirect SYSTEM_ALERT_WINDOW allow"
Set-Services (@(Get-Services) + $HomeRedirectService)
Start-Sleep 3
Invoke-FireTv "am start -n $HomeRedirect/.SettingsActivity >/dev/null 2>&1"
Write-Host "`nHome Redirect is open on your TV. Finish there with the steps in docs\setup.md." -ForegroundColor Green
