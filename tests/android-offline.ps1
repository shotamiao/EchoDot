param([string]$Sdk = $env:ANDROID_HOME)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
if (!$Sdk) { $Sdk = Join-Path $root '.build\sdk' }
$Sdk = (Resolve-Path -LiteralPath $Sdk).Path
$tools = Join-Path $Sdk 'build-tools\36.0.0'
if (!(Test-Path "$tools\aapt2.exe")) { $tools = Join-Path $Sdk 'android-16' }

# Run the regular build in an isolated tree, including its generated HTML,
# signing key and output. Never use a release or preview signing directory.
$stage = Join-Path $root '.build\a01'
$source = Join-Path $stage ('run-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $source | Out-Null
Copy-Item -LiteralPath "$root\android","$root\studio","$root\licenses","$root\LICENSE","$root\THIRD_PARTY.md","$root\VERSION" -Destination $source -Recurse
$path = Join-Path $source 'android\AndroidManifest.xml'
$xml = [xml][IO.File]::ReadAllText($path)
$ns = 'http://schemas.android.com/apk/res/android'
$package = 'me.echodot.presence.a01'
$original = $xml.manifest.package
if ($original -ne 'me.echodot.presence') { throw 'Check source application ID' }
$xml.manifest.package = $package
$app = $xml.manifest.application
$app.SetAttribute('label', $ns, 'EchoDot A01') | Out-Null
foreach ($entry in $app.ChildNodes) {
    if ($entry -isnot [Xml.XmlElement]) { continue }
    $name = $entry.GetAttribute('name', $ns)
    if ($name.StartsWith('.')) { $entry.SetAttribute('name', $ns, "$original$name") | Out-Null }
}
$app.provider.SetAttribute('authorities', $ns, "$package.update") | Out-Null
foreach ($permission in @($xml.manifest.'uses-permission')) {
    if ($permission.GetAttribute('name', $ns) -eq 'android.permission.INTERNET') {
        $xml.manifest.RemoveChild($permission) | Out-Null
    }
}
$xml.Save($path)

# Reuse only the test identity across builds.
$keyDir = Join-Path $stage '.local'
$options = @{}
if (Test-Path -LiteralPath $keyDir) { $options.SigningDirectory = $keyDir }
Push-Location $source
try {
    & .\android\build.ps1 -Sdk $Sdk @options | Out-Host
    $apk = Join-Path $source 'release\EchoDot.apk'
    $info = @(& "$tools\aapt2.exe" dump badging $apk)
    if ($LASTEXITCODE -or !($info -match "^package: name='me\.echodot\.presence\.a01'") -or
        !($info -match "^launchable-activity: name='me\.echodot\.presence\.MainActivity'") -or
        ($info -match 'android\.permission\.INTERNET')) { throw 'Unexpected test APK identity or permissions' }
    $tree = @(& "$tools\aapt2.exe" dump xmltree $apk --file AndroidManifest.xml)
    if ($LASTEXITCODE -or !($tree -match 'authorities.*="me\.echodot\.presence\.a01\.update"')) {
        throw 'Unexpected update provider in test APK'
    }
    & python -B "$PSScriptRoot\android_offline.py" --apk $apk
    if ($LASTEXITCODE) { throw 'Packaged offline storage test failed' }
    if (!(Test-Path -LiteralPath $keyDir)) {
        Move-Item -LiteralPath "$source\.local" -Destination $keyDir
    }
    $out = Join-Path $stage 'EchoDot-A01.apk'
    Copy-Item -LiteralPath $apk -Destination $out
    Get-FileHash -LiteralPath $out
} finally {
    Pop-Location
}
