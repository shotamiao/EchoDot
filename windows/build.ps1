param([switch]$Preview, [switch]$Glass)
if ($Glass) { $Preview = $true }
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force -Path ..\.build, ..\release | Out-Null
$binary = '..\release\EchoDot.exe'
$options = @()
if ($Preview) {
    $version = (Get-Content -LiteralPath ..\VERSION -Raw -Encoding utf8).Trim()
    if ($version -notmatch '^\d+\.\d+$') { throw 'Invalid release version' }
    New-Item -ItemType Directory -Force -Path "..\release\v$version" | Out-Null
    $binary = "..\release\v$version\EchoDot.exe"
    $options += '-DECHODOT_PREVIEW'
}
if ($Glass) {
    New-Item -ItemType Directory -Force -Path '..\release\clients-glass' | Out-Null
    $binary = '..\release\clients-glass\EchoDot.exe'
}
node icon.mjs
if ($LASTEXITCODE) { throw 'Icon generation failed' }
windres -c 65001 -i app.rc -o ..\.build\app.o
if ($LASTEXITCODE) { throw 'Resource build failed' }
gcc @options -std=c11 -Wall -Wextra -Os -s -municode -mwindows -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0A00 -finput-charset=UTF-8 app.c ..\.build\app.o -o $binary -lwinhttp -lshell32 -lcrypt32 -ladvapi32 -lcomctl32 -lgdi32 -luser32 -lversion -lwtsapi32 -lsetupapi -lbthprops -lbluetoothapis -lgdiplus -ldwmapi -lole32 -luuid -lm
if ($LASTEXITCODE) { throw 'Compile failed' }
Get-Item $binary | Select-Object Name,Length
