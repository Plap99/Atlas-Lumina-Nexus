@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Compilar.ps1" -Minecraft 26.4 -Loader Fabric %*
set "resultado=%errorlevel%"
echo.
pause
exit /b %resultado%
