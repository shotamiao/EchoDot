@echo off
setlocal
cd /d "%~dp0"
echo EchoDot v0.10 - Developer shotamiao - https://github.com/shotamiao/EchoDot
echo Continue only to publish the Worker and its device secrets to your Cloudflare account.
choice /C YN /M "Proceed with deployment"
if not "%errorlevel%"=="1" exit /b 0
where npm.cmd >nul 2>nul
if errorlevel 1 (
  echo Install Node.js 24 LTS from https://nodejs.org/ and reopen this file.
  pause
  exit /b 1
)
echo EchoDot - Deploy Worker to your Cloudflare account
echo Keep .dev.vars private. Do not copy it to the website.
if not exist ".\node_modules\.bin\wrangler.cmd" (
  call npm.cmd ci --no-audit --no-fund
  if errorlevel 1 goto failed
)
call npm.cmd test
if errorlevel 1 goto failed
call .\node_modules\.bin\wrangler.cmd login --config wrangler.toml
if errorlevel 1 goto failed
call npm.cmd run deploy
if errorlevel 1 goto failed
echo Copy the HTTPS address printed above. Your two device keys are in:
echo "%CD%\.dev.vars"
pause
exit /b 0
:failed
echo Deployment did not finish. Check the message above.
pause
exit /b 1
