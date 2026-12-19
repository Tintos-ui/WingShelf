@echo off
cd /d "%~dp0"
where node >nul 2>nul || (echo Node.js is missing. & pause & exit /b 1)
node server.mjs --test
pause
