@echo off
setlocal
cd /d "%~dp0"

if not exist .env.local (
  echo Missing .env.local. Add your Supabase URL and public key first.
  pause
  exit /b 1
)

if not exist node_modules (
  echo Installing app dependencies. This may take a minute...
  call npm install
  if errorlevel 1 (
    echo Dependency installation failed.
    pause
    exit /b 1
  )
)

echo Starting LabKit Express...
echo A separate server window will stay open while you use the app.
start "LabKit Express server" cmd /k "cd /d ""%~dp0"" && npm run dev -- --host 127.0.0.1 --port 5173 --strictPort"

echo Waiting for the app to start...
for /L %%i in (1,1,20) do (
  powershell -NoProfile -Command "try { Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:5173' -TimeoutSec 1 | Out-Null; exit 0 } catch { exit 1 }" >nul 2>&1
  if not errorlevel 1 goto ready
  timeout /t 1 /nobreak >nul
)

echo The app did not start. Check the LabKit Express server window for an error.
pause
exit /b 1

:ready
start "" http://127.0.0.1:5173
exit /b 0
