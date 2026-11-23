@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Compilar.ps1" -Minecraft Todas -Loader Todos %*
set "resultado=%errorlevel%"
echo.
pause
exit /b %resultado%
