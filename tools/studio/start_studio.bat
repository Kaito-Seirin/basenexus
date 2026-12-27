@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

title BaseNexus Web Studio (127.0.0.1:8780)
echo ==================================================
echo   BaseNexus Web Studio Server
echo   URL: http://127.0.0.1:8780/
echo   Close this window or press Ctrl+C to stop.
echo ==================================================

where py >nul 2>nul
if %ERRORLEVEL% EQU 0 (
    py -3 server.py
    goto :done
)

where python >nul 2>nul
if %ERRORLEVEL% EQU 0 (
    python server.py
    goto :done
)

echo [ERROR] Python 3 was not found in PATH (tried "py -3" and "python").
pause
exit /b 1

:done
if %ERRORLEVEL% NEQ 0 (
    echo [INFO] Studio server exited with code %ERRORLEVEL%.
    pause
)
endlocal
