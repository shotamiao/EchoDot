# No tray app, user database, account settings, endpoint or real model.
param([switch]$BuildOnly)
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & .\windows\prepare-studio.ps1
    Push-Location windows
    try {
        node icon.mjs
        if ($LASTEXITCODE) { throw 'Icon build failed' }
        windres -c 65001 -i app.rc -o ../.build/dashboard.o
        if ($LASTEXITCODE) { throw 'Resource build failed' }
    } finally { Pop-Location }
    $stage = New-Item -ItemType Directory -Path (Join-Path .build ('dash-' + [guid]::NewGuid().ToString('N')))
    foreach ($name in 'dashboard-native','dashboard-webview') {
        $out = Join-Path $stage.FullName "$name.exe"
        gcc -std=c11 -Os -Wall -Wextra -DUNICODE -D_UNICODE -DECHODOT_PREVIEW -D_WIN32_WINNT=0x0A00 -isystem .build/wv/build/native/include -finput-charset=UTF-8 "tests/$name.c" .build/dashboard.o -o $out -lwinhttp -lshell32 -lcrypt32 -ladvapi32 -lcomctl32 -lgdi32 -luser32 -lversion -lwtsapi32 -lsetupapi -lbthprops -lbluetoothapis -lgdiplus -ldwmapi -lole32 -luuid -lm -lcomdlg32 -lbcrypt
        if ($LASTEXITCODE) { throw "Compile failed for $name" }
    }
    if ($BuildOnly) { Write-Output $stage.FullName; return }
    Push-Location $stage.FullName
    try {
        & .\dashboard-native.exe
        if ($LASTEXITCODE) { throw 'Database tests failed' }
        & .\dashboard-webview.exe
        if ($LASTEXITCODE) { throw 'WebView write failed' }
        & .\dashboard-webview.exe reopen
        if ($LASTEXITCODE) { throw 'WebView restart failed' }
    } finally { Pop-Location }
} finally { Pop-Location }
