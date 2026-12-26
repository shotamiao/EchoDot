@echo off
setlocal
cd /d "%~dp0"
echo EchoDot Fluent - Local preview based on EchoDot v0.10 - https://github.com/shotamiao/EchoDot
echo Close EchoDot in the system tray before installing.
powershell.exe -NoProfile -NonInteractive -Command "$ErrorActionPreference='Stop'; $dir=Join-Path $env:LOCALAPPDATA 'Programs\EchoDot'; $dest=Join-Path $dir 'EchoDot.exe'; New-Item -ItemType Directory -Path $dir -Force | Out-Null; Copy-Item -LiteralPath '.\EchoDot.exe' -Destination $dest; $menu=[Environment]::GetFolderPath('Programs'); $link=(New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path $menu 'EchoDot.lnk')); $link.TargetPath=$dest; $link.WorkingDirectory=$dir; $link.Save(); Start-Process -FilePath $dest"
if errorlevel 1 (
  echo Could not install. Extract all files, close EchoDot from the system tray and try again.
  pause
  exit /b 1
)
endlocal
