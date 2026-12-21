@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start_local.ps1" -BuildBackend -TimeoutSeconds 300
set "result=%ERRORLEVEL%"
echo.
pause
exit /b %result%
