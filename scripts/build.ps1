<#
.SYNOPSIS
Builds dist\FireTvHome.apk from the app folder and your config.json.
#>
. "$PSScriptRoot\common.ps1"
$config = Get-Config
if (-not (Test-Path "$BuildTools\d8.bat")) { throw 'The build tools are missing. Run scripts\get-tools.ps1 first.' }

$source = Join-Path $Root 'app'
$out = Join-Path $Dist 'work'
$apk = Join-Path $Dist 'FireTvHome.apk'
$android = Join-Path $Sdk 'platforms\android-34\android.jar'
$env:JAVA_HOME = (Get-ChildItem "$Tools\jdk" -Directory)[0].FullName
$java = Join-Path $env:JAVA_HOME 'bin'

function ConvertTo-Resource($value) {
    $text = "$value" -replace '\\', '\\' -replace "'", "\'" -replace '"', '\"' -replace '^([@?])', '\$1'
    $text -replace '&', '&amp;' -replace '<', '&lt;' -replace '>', '&gt;'
}

Write-Step 'Applying your settings'
$city = Find-City $config.city
$place = (@($city.name, $city.admin1, $city.country) | Where-Object { $_ } | Select-Object -Unique) -join ', '
Write-Host "Weather for: $place"
$number = [Globalization.CultureInfo]::InvariantCulture
$lines = @('<?xml version="1.0" encoding="utf-8"?>', '<!-- Written by scripts/build.ps1 from config.json. Changes here are overwritten. -->', '<resources>')
$values = [ordered]@{
    place = $place
    latitude = ([double]$city.latitude).ToString($number)
    longitude = ([double]$city.longitude).ToString($number)
    unit = $config.temperatureUnit
    news_source = $config.news.label
    news_feed = $config.news.feed
}
foreach ($name in $values.Keys) { $lines += "    <string name=`"$name`" translatable=`"false`">$(ConvertTo-Resource $values[$name])</string>" }
$lines += '    <string-array name="stocks" translatable="false">'
foreach ($stock in $config.stocks) { $lines += "        <item>$(ConvertTo-Resource "$stock".Trim().ToUpperInvariant())</item>" }
$lines += '    </string-array>', '    <string-array name="clocks" translatable="false">'
foreach ($clock in $config.clocks) { $lines += "        <item>$(ConvertTo-Resource "$($clock.name)|$($clock.timeZone)")</item>" }
$lines += '    </string-array>', '</resources>', ''
[IO.File]::WriteAllText((Join-Path $source 'res\values\config.xml'), $lines -join "`n")

Write-Step 'Building the app'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force "$out\gen", "$out\classes" | Out-Null
Invoke-Tool 'Compiling resources' { & "$BuildTools\aapt2.exe" compile --dir "$source\res" -o "$out\res.zip" }
Invoke-Tool 'Linking resources' { & "$BuildTools\aapt2.exe" link -I $android --manifest "$source\AndroidManifest.xml" --java "$out\gen" -o "$out\app.apk" "$out\res.zip" }
$files = @(Get-ChildItem "$source\src", "$out\gen" -Recurse -Filter *.java | Select-Object -ExpandProperty FullName)
Invoke-Tool 'Compiling' { & "$java\javac.exe" -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath $android -d "$out\classes" $files }
Invoke-Tool 'Packing classes' { & "$java\jar.exe" cf "$out\classes.jar" -C "$out\classes" . }
Invoke-Tool 'Converting for Android' { & "$BuildTools\d8.bat" --release --min-api 28 --lib $android --output $out "$out\classes.jar" }
Invoke-Tool 'Packing the app' { & "$java\jar.exe" uf "$out\app.apk" -C $out classes.dex }
Invoke-Tool 'Aligning' { & "$BuildTools\zipalign.exe" -f 4 "$out\app.apk" "$out\aligned.apk" }

# Android only updates an app signed with the same key, so this file is worth keeping. It never leaves your PC.
if (-not (Test-Path $Keystore)) {
    Invoke-Tool 'Creating your signing key' { & "$java\keytool.exe" -genkeypair -keystore $Keystore -storepass android -keypass android -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Fire TV Home Widgets' }
}
Invoke-Tool 'Signing' { & "$BuildTools\apksigner.bat" sign --ks $Keystore --ks-pass pass:android --out $apk "$out\aligned.apk" }
Invoke-Tool 'Checking the signature' { & "$BuildTools\apksigner.bat" verify $apk }
Remove-Item $out, "$apk.idsig" -Recurse -Force -ErrorAction SilentlyContinue
Write-Host "Built $apk" -ForegroundColor Green
