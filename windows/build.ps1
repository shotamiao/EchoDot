$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force -Path ..\.build, ..\release | Out-Null
node icon.mjs
if ($LASTEXITCODE) { throw 'Icon generation failed' }
windres -c 65001 -i app.rc -o ..\.build\app.o
if ($LASTEXITCODE) { throw 'Resource build failed' }
gcc -std=c11 -Wall -Wextra -Os -s -municode -mwindows -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0A00 -finput-charset=UTF-8 app.c ..\.build\app.o -o ..\release\EchoDot.exe -lwinhttp -lshell32 -lcrypt32 -ladvapi32 -lcomctl32 -lgdi32 -luser32 -lversion -lwtsapi32
if ($LASTEXITCODE) { throw 'Compile failed' }
Get-Item ..\release\EchoDot.exe | Select-Object Name,Length
