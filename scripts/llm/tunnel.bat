@echo off
title LabCore Model Tunnel
color 0A
setlocal

set SERVER=henu-cs-spark-2@10.12.37.157
set LOCALPORT=11434
set CHECKFILE=%TEMP%\labcore_tunnel_check.txt

echo ============================================================
echo   LabCore Local Model Tunnel v1.1
echo   Maps the school server LLM to local port %LOCALPORT%
echo ============================================================
echo.

rem ---------- environment check ----------
where ssh >nul 2>nul
if errorlevel 1 (
    color 0C
    echo [ERROR] ssh not found. Install OpenSSH Client:
    echo         Settings - Apps - Optional Features - OpenSSH Client
    pause
    exit /b 1
)

where curl >nul 2>nul
if errorlevel 1 (
    color 0C
    echo [ERROR] curl not found. Please install curl first.
    pause
    exit /b 1
)

netstat -ano | findstr ":%LOCALPORT% " | findstr "LISTENING" >nul
if not errorlevel 1 (
    color 0E
    echo [WARN] Port %LOCALPORT% is already in use.
    echo        Close the old tunnel window first, then run this again.
    pause
    exit /b 1
)

echo [OK] ssh / curl ready, port %LOCALPORT% is free.
echo.
echo [INFO] Next it will ask for the server password.
echo        (Nothing shows on screen while typing - that is normal)
echo        If no error appears after typing it, the tunnel is UP.
echo        KEEP THIS WINDOW OPEN. Closing it = tunnel down.
echo.

rem ---------- main loop: connect + auto reconnect ----------
:mainloop
echo [%date% %time%] Connecting to %SERVER% ...
start "" /b ssh -o StrictHostKeyChecking=no -o ServerAliveInterval=30 -o ServerAliveCountMax=3 -o ExitOnForwardFailure=yes -N -L %LOCALPORT%:127.0.0.1:11434 %SERVER%

set /a TRIES=0
:waitcheck
timeout /t 3 /nobreak >nul
set /a TRIES+=1
curl -s -m 3 http://localhost:%LOCALPORT%/api/version > "%CHECKFILE%" 2>nul
findstr /c:"version" "%CHECKFILE%" >nul
if not errorlevel 1 (
    color 0A
    echo.
    echo ============================================================
    echo   [SUCCESS] Tunnel is UP! Local port %LOCALPORT% -^> server LLM
    echo   Now start LabCore and use the AI assistant.
    echo   DO NOT close this window. Auto-reconnects if dropped.
    echo ============================================================
    echo.
    goto monitor
)
if %TRIES% geq 20 (
    color 0C
    echo [FAILED] Tunnel not established in 60 seconds. Common causes:
    echo          1. Wrong password (case sensitive)
    echo          2. Not on campus network / VPN
    echo          3. Server unreachable
    echo          Retrying automatically...
    taskkill /f /im ssh.exe >nul 2>nul
    timeout /t 5 /nobreak >nul
    goto mainloop
)
echo [WAIT] Establishing tunnel... (%TRIES%/20)
goto waitcheck

:monitor
timeout /t 10 /nobreak >nul
curl -s -m 5 http://localhost:%LOCALPORT%/api/version > "%CHECKFILE%" 2>nul
findstr /c:"version" "%CHECKFILE%" >nul
if not errorlevel 1 goto monitor

color 0E
echo [%date% %time%] [DISCONNECTED] Tunnel dropped! Reconnecting (password needed)...
taskkill /f /im ssh.exe >nul 2>nul
timeout /t 3 /nobreak >nul
color 0A
goto mainloop
