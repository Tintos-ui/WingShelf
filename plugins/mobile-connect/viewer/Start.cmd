@echo off
cd /d "%~dp0"
where node >nul 2>nul || (echo Node.js is missing. & pause & exit /b 1)
if not exist config.json (
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Setup.ps1"
  if errorlevel 1 (pause & exit /b 1)
)
if not exist config.json (echo Setup is incomplete. & pause & exit /b 1)
node server.mjs
pause
