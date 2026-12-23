$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    node studio/build.mjs
    if ($LASTEXITCODE) { throw 'Studio build failed' }
    node windows/dashboard/build.mjs
    if ($LASTEXITCODE) { throw 'Dashboard build failed' }
    $sdk = '1.0.2903.40'
    $digest = 'EF128016DD1E51C59178C827ED5B8AA3322C57AFA8675D930F8109505542AD74'
    New-Item -Force -Type Directory -Path .build/wv | Out-Null
    if (!(Test-Path .build/webview2.zip)) {
        Invoke-WebRequest -UseBasicParsing "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$sdk/microsoft.web.webview2.$sdk.nupkg" -OutFile .build/webview2.zip
    }
    $sha = [Security.Cryptography.SHA256]::Create()
    try { $actual = [BitConverter]::ToString($sha.ComputeHash([IO.File]::ReadAllBytes("$root\.build\webview2.zip"))).Replace('-', '') }
    finally { $sha.Dispose() }
    if ($actual -ne $digest) { throw 'Unexpected WebView2 SDK file' }
    tar.exe -xf .build/webview2.zip -C .build/wv build/native/include/WebView2.h build/native/x64/WebView2Loader.dll
    if ($LASTEXITCODE) { throw 'Cannot extract verified WebView2 SDK' }
} finally { Pop-Location }
