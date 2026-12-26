# Build the disk fixture separately. No release DLL, profile or app directory is used.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$run = Join-Path $root ('.build\chat-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run | Out-Null
Push-Location "$root\fluent"
try {
    & windres -c 65001 -i native.rc -o "$run\fixture.o"
    if ($LASTEXITCODE) { throw 'Resources failed' }
    & gcc -std=c11 -Os -s -shared -ffunction-sections '-Wl,--gc-sections' -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0A00 -DECHODOT_PREVIEW -DECHODOT_DASH_DISK_TEST -finput-charset=UTF-8 native.c "$run\fixture.o" -o "$run\echo_core.dll" -lwinhttp -lshell32 -lcrypt32 -ladvapi32 -lcomctl32 -lgdi32 -luser32 -lversion -lwtsapi32 -lsetupapi -lbthprops -lbluetoothapis -lgdiplus -ldwmapi -lole32 -luuid -lm -lcomdlg32 -lbcrypt
    if ($LASTEXITCODE) { throw 'Fixture compilation failed' }
    Set-Location -LiteralPath $run
    foreach ($step in 'write','resume','check','history','history-reopen') {
        & "$root\.build\fluent312\Scripts\python.exe" -B "$root\fluent\test_chat.py" $step
        if ($LASTEXITCODE) { throw "Chat $step failed in $run" }
    }
    Write-Output "PASS $run"
} finally { Pop-Location }
