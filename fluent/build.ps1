param([switch]$NativeOnly)
$ErrorActionPreference='Stop'
Set-Location "$PSScriptRoot\.."
New-Item -ItemType Directory -Force .build,release | Out-Null
$python = '.\.build\fluent312\Scripts\python.exe'
if (!(Test-Path $python)) {
    if ($env:ECHODOT_PYTHON) {
        & $env:ECHODOT_PYTHON -m venv .build/fluent312
    } else {
        py -3.12 -m venv .build/fluent312
    }
    if ($LASTEXITCODE) { throw 'Python 3.12 x64 required' }
    & $python -m pip install -r fluent/requirements.txt
    if ($LASTEXITCODE) { throw 'Dependency installation failed' }
}
Push-Location fluent
try {
    windres -c 65001 -i native.rc -o ../.build/fluent.o
    if ($LASTEXITCODE) { throw 'Resources failed' }
    gcc -std=c11 -Os -s -shared -ffunction-sections '-Wl,--gc-sections' -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0A00 -DECHODOT_PREVIEW -finput-charset=UTF-8 native.c ../.build/fluent.o -o ../.build/echo_core.dll -lwinhttp -lshell32 -lcrypt32 -ladvapi32 -lcomctl32 -lgdi32 -luser32 -lversion -lwtsapi32 -lsetupapi -lbthprops -lbluetoothapis -lgdiplus -ldwmapi -lole32 -luuid -lm -lcomdlg32 -lbcrypt
    if ($LASTEXITCODE) { throw 'Native build failed' }
} finally { Pop-Location }
if ($NativeOnly) { return }
node windows/icon.mjs
if ($LASTEXITCODE) { throw 'Icon failed' }
& $python -m PyInstaller --noconfirm --windowed --onefile --name EchoDot --icon logo.ico --distpath release/Fluent --specpath .build --workpath .build/pack --add-binary "echo_core.dll:." --add-data "logo.ico:." --add-data "../android/res/drawable-nodpi/echo_suzu.png:." fluent/main.py
if ($LASTEXITCODE) { throw 'Packaging failed' }
Copy-Item -LiteralPath windows/Install.cmd -Destination release/Fluent/Install.cmd
Copy-Item -LiteralPath fluent/README.md -Destination release/Fluent/README.md
Copy-Item -LiteralPath THIRD_PARTY.md -Destination release/Fluent/THIRD_PARTY.md
New-Item -ItemType Directory -Force 'release/Fluent/licenses' | Out-Null
Copy-Item -LiteralPath 'licenses/Mindwtr.txt','licenses/PyQt-Fluent-Widgets.txt','licenses/Kelivo.txt' -Destination 'release/Fluent/licenses'
$packages = '.build/fluent312/Lib/site-packages'
foreach ($dist in Get-ChildItem $packages -Filter '*.dist-info' -Directory) {
    if ($dist.Name -match '^(pyqt|darkdetect|pywin32-)') {
        $notice = Get-ChildItem -LiteralPath $dist.FullName -Recurse -File -Filter 'LICENSE*' | Select-Object -First 1
        if ($notice) {
            $folder = New-Item -ItemType Directory -Force 'release/Fluent/licenses'
            Copy-Item -LiteralPath $notice.FullName -Destination (Join-Path $folder.FullName ($dist.BaseName+'.txt'))
        }
    }
}
Get-Item release/Fluent/EchoDot.exe | Select-Object Name,Length
