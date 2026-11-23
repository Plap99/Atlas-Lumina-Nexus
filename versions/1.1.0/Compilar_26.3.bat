@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Compilar.ps1" -Minecraft 26.3 %*
set "resultado=%errorlevel%"
echo.
pause
exit /b %resultado%
