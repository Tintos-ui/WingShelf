@echo off
cd /d "%~dp0"
where node >nul 2>nul || (echo Node.js is missing. & pause & exit /b 1)
echo WARNING: Password-free mode permits reachable devices on an allowed local subnet to read visible media.
choice /C YN /N /M "Use this trusted private network without a password? [Y/N] "
if not "%ERRORLEVEL%"=="1" exit /b 0
node server.mjs --test
pause
