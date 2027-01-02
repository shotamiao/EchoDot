param([string]$Sdk = $env:ANDROID_HOME, [switch]$Preview, [switch]$Glass, [string]$SigningDirectory, [switch]$Trial)
if ($Trial -and ($Preview -or $Glass)) { throw 'Choose either Trial or Preview' }
if ($Glass) { $Preview = $true }
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
if (!$Sdk) { $Sdk = "$PWD\.build\sdk" }
$Sdk = (Resolve-Path $Sdk).Path
$tools = "$Sdk\build-tools\36.0.0"
$api = "$Sdk\platforms\android-36\android.jar"
if (!(Test-Path $tools)) { $tools = "$Sdk\android-16" }
if (!(Test-Path $api)) { $api = "$Sdk\android-36\android.jar" }
if (!(Test-Path $api) -or !(Test-Path "$tools\aapt2.exe")) { throw 'Need Android SDK platform 36 and build-tools 36.0.0' }
function Invoke-AndroidTool([string]$tool) {
    & $tool @args
    if ($LASTEXITCODE) { throw "$tool exited $LASTEXITCODE" }
}
$out = "$PWD\.build\android"
$release = "$PWD\release"
$private = "$PWD\.local"
if ($Preview -or $Trial) {
    $out = if ($Trial) { "$out-trial" } else { "$out-preview" }
    $version = (Get-Content -LiteralPath "$PWD\VERSION" -Raw -Encoding utf8).Trim()
    if ($version -notmatch '^\d+\.\d+$') { throw 'Invalid release version' }
    $release = "$release\v$version"
    $private = "$private\device-power"
    if ($Glass) {
        $out = "$PWD\.build\android-glass"
        $release = "$PWD\release\v$version"
    }
}
if ($SigningDirectory) {
    $private = (Resolve-Path -LiteralPath $SigningDirectory).Path
    if (!(Test-Path "$private\android.p12") -or !(Test-Path "$private\android-password.txt")) { throw 'Missing signing pair' }
}
if ($Trial -and (!(Test-Path -LiteralPath "$private\android.p12") -or !(Test-Path -LiteralPath "$private\android-password.txt"))) {
    throw 'Trial builds must reuse the existing signing pair'
}
node studio/build.mjs
if ($LASTEXITCODE) { throw 'Studio build failed' }
# A fresh classes directory prevents stale inner classes after UI changes.
$classes = "$out\classes-$([Guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Path $classes,"$out\gen","$out\dex",$private,$release -Force | Out-Null
$apk = if ($Trial) { "$release\EchoDot-v$version-Android.apk" } else { "$release\EchoDot.apk" }
Invoke-AndroidTool "$tools\aapt2.exe" compile --dir android\res -o "$out\resources.zip"
$manifest = 'android\AndroidManifest.xml'
if ($Preview -or $Trial) {
    $xml = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $manifest).Path)
    $id = if ($Trial) { 'me.echodot.presence.trial' } else { 'me.echodot.presence.preview' }
    $label = if ($Trial) { 'EchoDot ' + [char]0x8bd5 + [char]0x7528 + [char]0x7248 } else { "EchoDot v$version" }
    $xml = $xml.Replace('package="me.echodot.presence"', ('package="' + $id + '"')).Replace('android:name=".', 'android:name="me.echodot.presence.').Replace('me.echodot.presence.update', "$id.update").Replace('android:label="EchoDot"', ('android:label="' + $label + '"'))
    if (!$xml.Contains('package="' + $id + '"') -or !$xml.Contains("$id.update")) { throw 'Unexpected APK package or update provider' }
    $manifest = "$out\AndroidManifest.xml"
    [IO.File]::WriteAllText($manifest, $xml)
}
Invoke-AndroidTool "$tools\aapt2.exe" link -o "$out\base.apk" --manifest $manifest -I $api --custom-package me.echodot.presence --java "$out\gen" "$out\resources.zip"
$sources = Get-ChildItem -Path android\src,"$out\gen" -Recurse -Filter *.java | Select-Object -ExpandProperty FullName
Invoke-AndroidTool javac -encoding UTF-8 -source 8 -target 8 '-Xlint:-options' -bootclasspath "$api;$tools\core-lambda-stubs.jar" -d $classes @sources
Invoke-AndroidTool jar cf "$out\app.jar" -C $classes .
[IO.File]::WriteAllText("$out\classpath.txt", $classes)
Invoke-AndroidTool java -cp "$tools\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $api --output "$out\dex" "$out\app.jar"
# Retain attribution with the APK as well as in source distributions.
$notices = "$out\notices-$([Guid]::NewGuid().ToString('N'))"
New-Item -ItemType Directory -Path "$notices\assets\licenses" -Force | Out-Null
Copy-Item -LiteralPath 'LICENSE','THIRD_PARTY.md' -Destination "$notices\assets"
foreach ($notice in @('Mindwtr','super-productivity','TimetableView','ActualBudget','whph','kizitonwose-calendar','react-activity-calendar','escape-string-regexp','pixy','Kelivo','Lucide')) {
    Copy-Item -LiteralPath "licenses\$notice.txt" -Destination "$notices\assets\licenses"
}
Invoke-AndroidTool jar uf "$out\base.apk" -C "$out\dex" classes.dex -C $notices assets
Invoke-AndroidTool "$tools\zipalign.exe" -f 4 "$out\base.apk" "$out\aligned.apk"
$keystore = "$private\android.p12"
$pwFile = "$private\android-password.txt"
if (!(Test-Path $keystore)) {
    $bytes = New-Object byte[] 24
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [IO.File]::WriteAllText($pwFile, [Convert]::ToBase64String($bytes))
    Invoke-AndroidTool keytool -genkeypair -storetype PKCS12 -keystore $keystore '-storepass:file' $pwFile '-keypass:file' $pwFile -alias echodot -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=EchoDot Personal'
}
Invoke-AndroidTool java -jar "$tools\lib\apksigner.jar" sign --ks $keystore --ks-pass "file:$pwFile" --v4-signing-enabled false --out $apk "$out\aligned.apk"
Invoke-AndroidTool java -jar "$tools\lib\apksigner.jar" verify --verbose $apk
Invoke-AndroidTool "$tools\zipalign.exe" -c 4 $apk
Get-Item $apk | Select-Object Name,Length
